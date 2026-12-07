package com.netrovert.pocket

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

/** Retry, fallback and no-replay rules, against local servers (plain http, test switch) plus a few live checks (need internet). */
class ApiRetryTest {
    private lateinit var a: MockWebServer
    private lateinit var b: MockWebServer
    private fun base(s: MockWebServer) = "http://${s.hostName}:${s.port}/pocket/api"
    private val ok = { MockResponse().setBody("""{"ok":true}""") }

    @Before fun up() {
        a = MockWebServer().also { it.start() }; b = MockWebServer().also { it.start() }
        Api.allowInsecureForTests = true; Api.dns = PocketDns(emptyMap()); Api.preferred = 0; Api.retryPrimaryAt = 0
        Api.bases = listOf(base(a), base(b))
    }
    @After fun down() { a.shutdown(); b.shutdown(); Api.allowInsecureForTests = false; Api.dns = PocketDns.default(); Api.bases = listOf("https://pocket.netroverthq.com/pocket/api", "https://96-30-198-115.sslip.io/pocket/api") }

    @Test fun get_silentlyRetriesAfterTwoDroppedConnections() = runBlocking {
        a.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)); a.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        b.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)); a.enqueue(ok()); b.enqueue(ok())
        val r = Api.get("/challenge"); assertEquals(200, r.code); assertEquals(Kind.NONE, r.kind)
    }
    @Test fun get_gatewayError503_isRetried() = runBlocking {
        a.enqueue(MockResponse().setResponseCode(503)); a.enqueue(ok()); b.enqueue(ok())
        assertEquals(200, Api.get("/challenge").code)
    }
    @Test fun get_404_isAnAnswer_notRetried() = runBlocking {
        a.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"nope"}"""))
        val r = Api.get("/x"); assertEquals(404, r.code); assertEquals(1, a.requestCount); assertEquals(0, b.requestCount)
    }
    @Test fun get_429_isNotRetried() = runBlocking {
        a.enqueue(MockResponse().setResponseCode(429)); val r = Api.get("/challenge"); assertEquals(429, r.code); assertEquals(1, a.requestCount); assertTrue(r.message.contains("Too many"))
    }
    @Test fun get_primaryDown_fallbackAnswers() = runBlocking {
        a.shutdown(); b.enqueue(ok()); val r = Api.get("/challenge"); assertEquals(200, r.code); assertEquals(1, Api.preferred)
    }
    @Test fun get_bothDown_reportsNotOffline_andNamesTheKind() = runBlocking {
        a.shutdown(); b.shutdown(); val r = Api.get("/challenge")
        assertEquals(0, r.code); assertEquals(Kind.CONNECT, r.kind); assertFalse(r.message.contains("offline")); assertTrue(r.message.contains("(connect)"))
    }
    @Test fun noNetwork_isTheOnlyCaseThatSaysOffline() {
        assertTrue(ApiResult(0, JSONObject(), Kind.NO_NETWORK).message.contains("offline"))
        for (k in listOf(Kind.DNS, Kind.CONNECT, Kind.TLS, Kind.TIMEOUT, Kind.IO)) assertFalse(ApiResult(0, JSONObject(), k).message.contains("offline", true))
    }
    @Test fun post_droppedAfterRequestSent_isNeverReplayed() = runBlocking {
        a.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)); b.enqueue(ok()); a.enqueue(ok())
        val r = Api.post("/auth", JSONObject().put("x", 1)); assertEquals(0, r.code)
        assertEquals(1, a.requestCount); assertEquals(0, b.requestCount)
    }
    @Test fun post_connectFailure_triesTheOtherHostExactlyOnce() = runBlocking {
        a.shutdown(); b.enqueue(ok()); val r = Api.post("/auth", JSONObject().put("x", 1)); assertEquals(200, r.code)
        assertEquals(1, b.requestCount); assertEquals("""{"x":1}""", b.takeRequest().body.readUtf8())
    }
    @Test fun post_serverError500_isNotReplayed() = runBlocking {
        a.enqueue(MockResponse().setResponseCode(500)); b.enqueue(ok()); val r = Api.post("/link", JSONObject()); assertEquals(500, r.code); assertEquals(0, b.requestCount); assertEquals(1, a.requestCount)
    }
    @Test fun post_sendsBodyHeadersAndSession() = runBlocking {
        a.enqueue(ok()); Api.post("/signout", JSONObject().put("k", "v"), "tok123"); val q = a.takeRequest()
        assertEquals("POST", q.method); assertEquals("Bearer tok123", q.getHeader("Authorization")); assertTrue(q.getHeader("Content-Type")!!.startsWith("application/json")); assertEquals("""{"k":"v"}""", q.body.readUtf8())
    }
    @Test fun post_usesAFreshConnectionEveryTime_soAStaleKeepAliveCannotFailIt() = runBlocking {
        a.enqueue(ok()); a.enqueue(ok()); Api.post("/x", JSONObject()); Api.post("/x", JSONObject())
        assertEquals(0, a.takeRequest().sequenceNumber); assertEquals(0, a.takeRequest().sequenceNumber)   // sequenceNumber 0 = first request on its connection
    }
    @Test fun classify_mapsErrors() {
        assertEquals(Kind.DNS, Api.classify(UnknownHostException())); assertEquals(Kind.TLS, Api.classify(javax.net.ssl.SSLHandshakeException("x")))
        assertEquals(Kind.TIMEOUT, Api.classify(java.net.SocketTimeoutException("timeout"))); assertEquals(Kind.CONNECT, Api.classify(java.net.ConnectException()))
        assertEquals(Kind.CONNECT, Api.classify(java.net.SocketTimeoutException("failed to connect to x after 6000ms"))); assertEquals(Kind.IO, Api.classify(java.io.IOException("x")))
    }
    @Test fun httpsOnly_isEnforced() { Api.allowInsecureForTests = false; try { runBlocking { Api.get("/x") }; fail("cleartext must be refused") } catch (e: IllegalArgumentException) {} }

    // ---- live (real DNS and TLS) ----
    private fun live() { Api.allowInsecureForTests = false; Api.bases = listOf("https://pocket.netroverthq.com/pocket/api", "https://96-30-198-115.sslip.io/pocket/api") }

    @Test fun live_dnsDead_stillConnects_withRealCertificateChecks() = runBlocking {
        live(); Api.dns = PocketDns(PocketDns.default().let { mapOf("pocket.netroverthq.com" to it.lookup("pocket.netroverthq.com").takeLast(1), "96-30-198-115.sslip.io" to it.lookup("96-30-198-115.sslip.io").takeLast(1)) }, { throw UnknownHostException("stale nxdomain") })
        val r = Api.get("/challenge"); assertEquals(200, r.code); assertTrue(r.body.has("message")); assertEquals(0, Api.preferred)
    }
    @Test fun live_resolverReturnsBlockedZeroAddress_stillConnects() = runBlocking {
        live(); val ip = PocketDns.default().lookup("pocket.netroverthq.com").last()
        Api.dns = PocketDns(mapOf("pocket.netroverthq.com" to listOf(ip), "96-30-198-115.sslip.io" to listOf(ip)), { listOf(InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0))) })
        assertEquals(200, Api.get("/market").code)
    }
    @Test fun pinnedAddress_cannotImpersonateTheServer() = runBlocking {   // a fixed address that answers with an untrusted certificate must be refused
        val held = okhttp3.tls.HeldCertificate.Builder().addSubjectAlternativeName("pocket.example").build()
        val hs = okhttp3.tls.HandshakeCertificates.Builder().heldCertificate(held).build()
        val tls = MockWebServer().also { it.useHttps(hs.sslSocketFactory(), false); it.enqueue(ok()); it.start() }
        try {
            Api.allowInsecureForTests = false
            Api.bases = listOf("https://pocket.example:${tls.port}/pocket/api"); Api.dns = PocketDns(mapOf("pocket.example" to listOf(InetAddress.getByName("127.0.0.1"))), { throw UnknownHostException() })
            val r = Api.get("/challenge"); assertEquals(0, r.code); assertEquals(Kind.TLS, r.kind); assertEquals(0, tls.requestCount)
        } finally { tls.shutdown() }
    }
    @Test fun live_ipUrl_failsCertificateHostnameCheck() = runBlocking {
        live(); Api.bases = listOf("https://96.30.198.115/pocket/api"); val r = Api.get("/challenge"); assertEquals(0, r.code); assertEquals(Kind.TLS, r.kind)
    }
    @Test fun live_authRejectsGarbage_withServerMessage() = runBlocking {
        live(); val r = Api.post("/auth", JSONObject().put("wallet", "x")); assertEquals(401, r.code); assertEquals("bad_wallet", r.body.optString("error"))
    }
}
