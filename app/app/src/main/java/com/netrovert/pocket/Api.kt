package com.netrovert.pocket

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ApiResult(val code: Int, val body: JSONObject) {
    val ok get() = code in 200..299
    val message: String get() = body.optString("message").ifBlank { if (code == 0) "You look offline. Check your connection and pull to retry." else "Something went wrong. Pull to try again." }
}

/** Talks only to our own backend. The CoinGecko key lives on the server, never in the app. */
object Api {
    const val BASE = "https://96-30-198-115.sslip.io/pocket/api"

    suspend fun get(path: String, session: String? = null) = call("GET", path, null, session)
    suspend fun post(path: String, body: JSONObject, session: String? = null) = call("POST", path, body, session)

    private suspend fun call(method: String, path: String, body: JSONObject?, session: String?): ApiResult = withContext(Dispatchers.IO) {
        try {
            val c = URL(BASE + path).openConnection() as HttpURLConnection
            c.requestMethod = method; c.connectTimeout = 8000; c.readTimeout = 20000
            c.setRequestProperty("Accept", "application/json")
            if (session != null) c.setRequestProperty("Authorization", "Bearer $session")
            if (body != null) {
                c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            val txt = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
            ApiResult(code, runCatching { JSONObject(txt) }.getOrDefault(JSONObject()))
        } catch (e: Exception) {
            ApiResult(0, JSONObject())
        }
    }
}
