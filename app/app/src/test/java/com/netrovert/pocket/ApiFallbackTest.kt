package com.netrovert.pocket

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Runs the real Api against the live server with real DNS and TLS failures (needs internet). */
class ApiFallbackTest {
    private val live = "https://96-30-198-115.sslip.io/pocket/api"
    @Before fun reset() { Api.preferred = 0; Api.retryPrimaryAt = 0 }

    @Test fun unresolvableName_fallsBackToSslip() = runBlocking {
        Api.bases = listOf("https://pocket-not-in-dns.netroverthq.invalid/pocket/api", live)
        val r = Api.get("/health"); assertEquals(200, r.code); assertTrue(r.body.optBoolean("ok")); assertEquals(1, Api.preferred)
    }

    @Test fun certificateForWrongName_fallsBack() = runBlocking {   // what DNS-set-but-no-cert-yet looks like: handshake fails hostname check
        Api.bases = listOf("https://96.30.198.115/pocket/api", live)
        val r = Api.get("/health"); assertEquals(200, r.code); assertEquals(1, Api.preferred)
    }

    @Test fun primaryWorks_noFallbackUsed() = runBlocking {
        Api.bases = listOf(live, "https://pocket-not-in-dns.netroverthq.invalid/pocket/api")
        val r = Api.get("/health"); assertEquals(200, r.code); assertEquals(0, Api.preferred)
    }

    @Test fun httpErrorFromPrimary_isNotRetriedElsewhere() = runBlocking {
        Api.bases = listOf(live, "https://pocket-not-in-dns.netroverthq.invalid/pocket/api")
        val r = Api.get("/nope"); assertEquals(404, r.code); assertEquals(0, Api.preferred)
    }

    @Test fun bothDown_reportsOffline() = runBlocking {
        Api.bases = listOf("https://a.netroverthq.invalid/x", "https://b.netroverthq.invalid/x")
        val r = Api.get("/health"); assertEquals(0, r.code); assertTrue(r.message.contains("offline"))
    }

    @Test fun postIsNeverReplayedAfterConnecting() = runBlocking {
        Api.bases = listOf(live, "https://96.30.198.115/pocket/api")   // second would also connect-fail; we only assert the first answers a POST once
        val r = Api.post("/signout", JSONObject(), "ps2_not_a_real_token"); assertEquals(200, r.code); assertEquals(0, Api.preferred)
    }

    @Test fun staysOnFallbackInsideTheWindow_thenRetriesPrimary() = runBlocking {
        Api.bases = listOf("https://pocket-not-in-dns.netroverthq.invalid/pocket/api", live); Api.preferred = 1; Api.retryPrimaryAt = System.currentTimeMillis() + 60_000
        assertEquals(200, Api.get("/health").code); assertEquals(1, Api.preferred)      // goes straight to the working fallback
        Api.bases = listOf(live, "https://pocket-not-in-dns.netroverthq.invalid/pocket/api"); Api.preferred = 1; Api.retryPrimaryAt = System.currentTimeMillis() - 1
        assertEquals(200, Api.get("/health").code); assertEquals(0, Api.preferred)      // window over and primary is back: returns to it
    }

    @Test fun postBodyAndHeadersGoThrough() = runBlocking {   // regression: setting doOutput/Content-Type after connect() throws
        Api.bases = listOf(live)
        val r = Api.post("/auth", JSONObject().put("wallet", "x"), null)
        assertEquals(401, r.code); assertEquals("bad_wallet", r.body.optString("error"))
    }
}
