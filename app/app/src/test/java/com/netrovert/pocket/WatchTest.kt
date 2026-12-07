package com.netrovert.pocket

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WatchTest {
    private val a = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
    private val b = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private fun q(m: String, p: Double) = WatchQuote(m, if (m == a) "BONK" else "USDC", "", p, null)

    @Test fun firstSightingOnlySetsBaseline() {
        val r = Watch.evaluate(listOf(a, b), listOf(q(a, 1.0), q(b, 2.0)), JSONObject(), 15, emptySet())
        assertTrue(r.alerts.isEmpty()); assertEquals(1.0, r.next.getDouble(a), 0.0); assertEquals(2.0, r.next.getDouble(b), 0.0)
    }
    @Test fun movePastThresholdAlertsAndResetsBaseline() {
        val seen = JSONObject().put(a, 1.0)
        val up = Watch.evaluate(listOf(a), listOf(q(a, 1.2)), seen, 15, emptySet())
        assertEquals(1, up.alerts.size); assertEquals(20.0, up.alerts[0].pct, 1e-9); assertEquals(1.2, up.next.getDouble(a), 0.0)
        val down = Watch.evaluate(listOf(a), listOf(q(a, 0.7)), seen, 25, emptySet())
        assertEquals(1, down.alerts.size); assertEquals(-30.0, down.alerts[0].pct, 1e-9)
    }
    @Test fun smallMoveKeepsOldBaseline() {
        val r = Watch.evaluate(listOf(a), listOf(q(a, 1.1)), JSONObject().put(a, 1.0), 15, emptySet())
        assertTrue(r.alerts.isEmpty()); assertEquals(1.0, r.next.getDouble(a), 0.0)
    }
    @Test fun exactlyAtThresholdAlerts() {
        val r = Watch.evaluate(listOf(a), listOf(q(a, 1.25)), JSONObject().put(a, 1.0), 25, emptySet())
        assertEquals(1, r.alerts.size)
    }
    @Test fun openBagsDoNotDoubleAlert() {
        val r = Watch.evaluate(listOf(a), listOf(q(a, 2.0)), JSONObject().put(a, 1.0), 15, setOf(a))
        assertTrue(r.alerts.isEmpty()); assertEquals(1.0, r.next.getDouble(a), 0.0)
    }
    @Test fun missingQuoteKeepsBaselineAndRemovedTokensAreDropped() {
        val seen = JSONObject().put(a, 1.0).put(b, 2.0)
        val r = Watch.evaluate(listOf(a), emptyList(), seen, 15, emptySet())
        assertEquals(1.0, r.next.getDouble(a), 0.0); assertFalse(r.next.has(b))
    }
    @Test fun badBaselineIsTreatedAsNew() {
        val r = Watch.evaluate(listOf(a), listOf(q(a, 1.0)), JSONObject().put(a, 0.0), 15, emptySet())
        assertTrue(r.alerts.isEmpty()); assertEquals(1.0, r.next.getDouble(a), 0.0)
    }
    @Test fun mintCheck() {
        assertTrue(Watch.looksLikeMint(a)); assertTrue(Watch.looksLikeMint("So11111111111111111111111111111111111111112"))
        assertFalse(Watch.looksLikeMint("hello")); assertFalse(Watch.looksLikeMint(a + "0")); assertFalse(Watch.looksLikeMint(" $a")); assertFalse(Watch.looksLikeMint(""))
    }
    @Test fun parsesServerReply() {
        val j = JSONObject("""{"tokens":[{"mint":"$a","symbol":"BONK","name":"Bonk","price":0.00001,"change_24h":-3.2},{"mint":"$b","symbol":"USDC","name":"","price":0,"change_24h":null}],"unknown":["x"]}""")
        val r = parseTokens(j)
        assertEquals(1, r.quotes.size); assertEquals("BONK", r.quotes[0].symbol); assertEquals(-3.2, r.quotes[0].change24!!, 0.0); assertEquals(listOf("x"), r.unknown)
        assertEquals(0, parseTokens(JSONObject()).quotes.size)
    }
}
