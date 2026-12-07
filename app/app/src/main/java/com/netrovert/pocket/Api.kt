package com.netrovert.pocket

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

class ApiResult(val code: Int, val body: JSONObject) {
    val ok get() = code in 200..299
    val message: String get() = body.optString("message").ifBlank {
        when (code) { 0 -> "You look offline. Check your connection and pull to retry."; 429 -> "Too many tries. Wait a minute and try again."; else -> "Something went wrong. Pull to try again." }
    }
}

/** Talks only to our own backend, over HTTPS only. The CoinGecko key and the RPC endpoint live on the server, never in the app. */
object Api {
    /** Primary first. The sslip.io name stays live server-side as a fallback, so the app works before and after the DNS switch. */
    @Volatile internal var bases = listOf("https://pocket.netroverthq.com/pocket/api", "https://96-30-198-115.sslip.io/pocket/api")
    @Volatile internal var preferred = 0
    @Volatile internal var retryPrimaryAt = 0L
    private const val RETRY_PRIMARY_MS = 10 * 60_000L

    suspend fun get(path: String, session: String? = null) = call("GET", path, null, session)
    suspend fun post(path: String, body: JSONObject, session: String? = null) = call("POST", path, body, session)

    private suspend fun call(method: String, path: String, body: JSONObject?, session: String?): ApiResult = withContext(Dispatchers.IO) {
        val order = if (preferred == 0 || System.currentTimeMillis() >= retryPrimaryAt) listOf(0, 1) else listOf(1, 0)
        for ((n, i) in order.withIndex()) {
            val c = (URL(bases[i] + path).openConnection() as HttpsURLConnection)   // https only: a cleartext URL would throw here
            try {
                c.requestMethod = method; c.connectTimeout = if (n == 0 && order.size > 1) 5000 else 8000; c.readTimeout = 20000
                c.setRequestProperty("Accept", "application/json")
                if (session != null) c.setRequestProperty("Authorization", "Bearer $session")
                if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json") }   // must be set before connect()
                try { c.connect() } catch (e: IOException) { c.disconnect(); continue }   // DNS, TCP or TLS failed: nothing was sent, safe to try the other address
                if (i == 0) preferred = 0 else { preferred = 1; retryPrimaryAt = System.currentTimeMillis() + RETRY_PRIMARY_MS }
                if (body != null) c.outputStream.use { it.write(body.toString().toByteArray()) }
                val code = c.responseCode
                val txt = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
                return@withContext ApiResult(code, runCatching { JSONObject(txt) }.getOrDefault(JSONObject()))
            } catch (e: Exception) {
                return@withContext ApiResult(0, JSONObject())   // failed after connecting: never replay a request on another address
            } finally { c.disconnect() }
        }
        ApiResult(0, JSONObject())
    }
}

/** Keeps the 7-day session fresh: swaps it for a new one once it is past refreshAfter. Shared by the app and the background worker. */
object Sess {
    private val lock = Mutex()
    /** Returns false only when the server says this session is dead (sign the user out). Network trouble returns true (try again later). */
    suspend fun ensure(store: Store): Boolean = lock.withLock {
        val tok = store.session ?: return@withLock false
        val now = System.currentTimeMillis() / 1000
        if (store.sessionExp in 1..now) return@withLock false
        if (store.refreshAfter == 0L || now < store.refreshAfter) return@withLock true
        val r = Api.post("/session/refresh", JSONObject(), tok)
        when {
            r.ok -> { store.saveSession(r.body.getString("session"), r.body.optLong("expires_at"), r.body.optLong("refresh_after")); true }
            r.code == 401 -> false
            else -> true
        }
    }
}
