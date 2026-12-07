package com.netrovert.pocket

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException
import kotlin.coroutines.resume

/** What went wrong, so we can tell DNS from TLS from a timeout instead of calling everything "offline". */
enum class Kind(val tag: String) { NONE(""), NO_NETWORK("offline"), DNS("dns"), CONNECT("connect"), TLS("tls"), TIMEOUT("timeout"), IO("io") }

class ApiResult(val code: Int, val body: JSONObject, val kind: Kind = Kind.NONE) {
    val ok get() = code in 200..299
    val message: String get() = body.optString("message").ifBlank {
        when {
            code == 0 && kind == Kind.NO_NETWORK -> "You look offline. Check your connection and try again."
            code == 0 -> "Can't reach Netro Pocket right now. Try again in a moment (${kind.tag})."
            code == 429 -> "Too many tries. Wait a minute and try again."
            code in 502..504 -> "Netro Pocket is busy for a moment. Try again shortly."
            else -> "Something went wrong. Try again."
        }
    }
}

object Net {
    @Volatile var appContext: Context? = null
    /** True when the phone has any network that claims internet access. Only then is "offline" the honest word. */
    fun hasNetwork(): Boolean {
        val cm = appContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val n = cm.activeNetwork ?: return false
        return cm.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
}

/**
 * Resolves with the phone's own DNS first, but never depends on it for our two hostnames: if the resolver is slow, filtered,
 * caches a stale NXDOMAIN, or answers with 0.0.0.0 or a private address, we use the server's fixed address instead.
 * The connection is still made to the real hostname (SNI + certificate + hostname check), so a wrong address simply fails TLS.
 */
class PocketDns(
    private val pins: Map<String, List<InetAddress>>,
    private val system: (String) -> List<InetAddress> = { Dns.SYSTEM.lookup(it) },
    private val timeoutMs: Long = 4000,
) : Dns {
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "pocket-dns").apply { isDaemon = true } }
    private val pinnedUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile var lastFallbackHost: String? = null

    fun pinFirst(host: String, forMs: Long = 10 * 60_000L) { if (pins.containsKey(host)) pinnedUntil[host] = System.currentTimeMillis() + forMs }

    override fun lookup(hostname: String): List<InetAddress> {
        val pin = pins[hostname] ?: return system(hostname)
        if ((pinnedUntil[hostname] ?: 0L) > System.currentTimeMillis()) return pin
        val got = try { pool.submit<List<InetAddress>> { system(hostname) }.get(timeoutMs, TimeUnit.MILLISECONDS).filter { usable(it) } }
                  catch (e: Exception) { emptyList() }
        if (got.isEmpty()) lastFallbackHost = hostname
        return got + pin.filter { p -> got.none { it.hostAddress == p.hostAddress } }   // the fixed address is also the last resort if the others refuse to connect
    }

    companion object {
        fun usable(a: InetAddress) = !(a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress)
        fun default() = PocketDns(mapOf(
            "pocket.netroverthq.com" to listOf(InetAddress.getByAddress("pocket.netroverthq.com", byteArrayOf(96, 30, 198.toByte(), 115))),
            "96-30-198-115.sslip.io" to listOf(InetAddress.getByAddress("96-30-198-115.sslip.io", byteArrayOf(96, 30, 198.toByte(), 115)))))
    }
}

/** Talks only to our own backend, over HTTPS only. The CoinGecko key and the RPC endpoint live on the server, never in the app. */
object Api {
    /** Primary first. The sslip.io name stays live server-side as a fallback. */
    @Volatile internal var bases = listOf("https://pocket.netroverthq.com/pocket/api", "https://96-30-198-115.sslip.io/pocket/api")
    @Volatile internal var preferred = 0
    @Volatile internal var retryPrimaryAt = 0L
    @Volatile internal var allowInsecureForTests = false
    @Volatile internal var dns: PocketDns = PocketDns.default()
        set(v) { field = v; rebuild() }
    private const val RETRY_PRIMARY_MS = 10 * 60_000L

    private class Sent { @Volatile var v = false }
    private val sentTracker = EventListener.Factory { _ -> object : EventListener() {
        override fun requestHeadersStart(call: Call) { call.request().tag(Sent::class.java)?.v = true }   // from here on the server may have seen it
    } }
    private fun build(pool: ConnectionPool, retry: Boolean) = OkHttpClient.Builder().dns(dns).protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(6, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(retry).followRedirects(false).followSslRedirects(false).connectionPool(pool).eventListenerFactory(sentTracker).build()
    // GET may reuse and silently retry connections. POST always gets a brand-new connection and is never retried by the library,
    // so a failure before the request was written is provable and a failure after it is never replayed.
    @Volatile private var getClient = build(ConnectionPool(4, 30, TimeUnit.SECONDS), true)
    @Volatile private var postClient = build(ConnectionPool(0, 1, TimeUnit.SECONDS), false)
    internal fun rebuild() { getClient = build(ConnectionPool(4, 30, TimeUnit.SECONDS), true); postClient = build(ConnectionPool(0, 1, TimeUnit.SECONDS), false) }

    suspend fun get(path: String, session: String? = null) = call("GET", path, null, session)
    suspend fun post(path: String, body: JSONObject, session: String? = null) = call("POST", path, body, session)

    internal fun classify(e: Throwable): Kind = when {
        e is UnknownHostException -> Kind.DNS
        e is SSLException -> Kind.TLS
        e is SocketTimeoutException && (e.message ?: "").contains("connect", true) -> Kind.CONNECT
        e is InterruptedIOException || e is TimeoutException -> Kind.TIMEOUT
        e is ConnectException || e is NoRouteToHostException -> Kind.CONNECT
        else -> Kind.IO
    }

    private suspend fun once(url: String, method: String, body: JSONObject?, session: String?): Pair<ApiResult, Boolean> {
        if (!allowInsecureForTests) require(url.startsWith("https://")) { "https only" }
        val sent = Sent()
        val rb = Request.Builder().url(url).header("Accept", "application/json").tag(Sent::class.java, sent)
        if (session != null) rb.header("Authorization", "Bearer $session")
        rb.method(method, body?.toString()?.toRequestBody("application/json".toMediaType()))
        val call = (if (method == "GET") getClient else postClient).newCall(rb.build())
        val res = suspendCancellableCoroutine<ApiResult> { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { cont.resume(ApiResult(0, JSONObject(), classify(e))) }
                override fun onResponse(call: Call, response: Response) {
                    val r = try { response.use { val txt = it.body?.string().orEmpty(); ApiResult(it.code, runCatching { JSONObject(txt) }.getOrDefault(JSONObject())) } }
                            catch (e: IOException) { ApiResult(0, JSONObject(), classify(e)) }
                    cont.resume(r)
                }
            })
        }
        return res to sent.v
    }

    private fun order() = if (preferred == 0 || System.currentTimeMillis() >= retryPrimaryAt) listOf(0, 1) else listOf(1, 0)
    private fun hostOf(base: String) = base.substringAfter("://").substringBefore("/").substringBefore(":")
    private fun finish(r: ApiResult) = if (r.code == 0 && !Net.hasNetwork()) ApiResult(0, JSONObject(), Kind.NO_NETWORK) else r

    /**
     * GET: up to 3 rounds over both hosts with short backoff, silently, before any error is shown.
     * POST: a second attempt happens only when the failure came before the request was written (DNS, TCP, TLS), never after.
     */
    private suspend fun call(method: String, path: String, body: JSONObject?, session: String?): ApiResult = withContext(Dispatchers.IO) {
        val get = method == "GET"
        val deadline = System.currentTimeMillis() + if (get) 22_000 else 26_000
        val rounds = if (get) 3 else 2
        var last = ApiResult(0, JSONObject(), Kind.IO)
        for (round in 0 until rounds) {
            if (round > 0) { if (!Net.hasNetwork()) break; delay(if (round == 1) 400L else 1200L) }
            for (i in order()) {
                if (System.currentTimeMillis() > deadline) return@withContext finish(last)
                if (i >= bases.size) continue
                val host = hostOf(bases[i])
                val (r, sent) = once(bases[i] + path, method, body, session)
                if (r.code != 0) {
                    if (get && r.code in 502..504) { last = r; continue }          // a gateway hiccup: try again, it is safe to repeat a GET
                    if (i == 0) preferred = 0 else { preferred = 1; retryPrimaryAt = System.currentTimeMillis() + RETRY_PRIMARY_MS }
                    return@withContext r
                }
                last = r
                if (r.kind == Kind.TLS || r.kind == Kind.CONNECT) dns.pinFirst(host)   // the resolver gave us something unusable: use the fixed address next time
                if (!get && sent) return@withContext finish(r)                        // it may have reached the server: never replay a POST
            }
        }
        finish(last)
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
