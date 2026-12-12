package com.netrovert.pocket

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FeaturesTest {
    @Test fun chartPointsParseAndSkipBadOnes() {
        val c = parseChart(JSONObject("""{"points":[[100,1.5],[130,null],[160,2.0]],"change_pct":33.3,"empty":false}"""))
        assertEquals(listOf(100L to 1.5, 160L to 2.0), c.points); assertEquals(33.3, c.changePct!!, 1e-9); assertFalse(c.empty)
        val e = parseChart(JSONObject("""{"points":[],"empty":true}""")); assertTrue(e.empty); assertNull(e.changePct)
    }
    @Test fun tradersEmptyStateAndBotFlag() {
        assertFalse(parseTraders(JSONObject("""{"available":false,"traders":[]}""")).available)
        val t = parseTraders(JSONObject("""{"available":true,"traders":[{"address":"A","realized":12.5,"buys":9000,"sells":2000,"likely_bot":true},{"address":"B","realized":null,"buys":1,"sells":0,"likely_bot":false}]}"""))
        assertEquals(2, t.traders.size); assertTrue(t.traders[0].likelyBot); assertNull(t.traders[1].realized)
    }
    @Test fun traderViewParses() {
        val v = parseTrader(JSONObject("""{"address":"A","source":"coingecko","syncing":false,"buys":[{"side":"buy","mint":"M","symbol":"BONK","usd":50.0,"ts":10}],"notable":[],"focus":[]}"""))
        assertEquals("BONK", v.buys[0].symbol); assertEquals(50.0, v.buys[0].usd, 0.0); assertNull(v.message)
    }
    @Test fun holdingsKeepTag() {
        val h = parseHoldings(JSONObject("""{"holdings":[{"mint":"X","symbol":"TSLAx","qty":2,"price":400,"value":800,"change_24h":-1.2,"tag":"Stock"},{"mint":"Y","symbol":"JUP","qty":1,"price":1,"value":1,"tag":null}]}"""))
        assertEquals("Stock", h[0].tag); assertNull(h[1].tag)
    }
    @Test fun weekIsOptionalAndHonest() {
        assertNull(parseWeek(null))
        val w = parseWeek(JSONObject("""{"from":1,"realized":20,"cost":100,"pct":20.0,"closes":2,"best":{"symbol":"A","pl":25,"pct":50},"worst":null,"definition":"d"}"""))!!
        assertEquals(20.0, w.pct!!, 0.0); assertEquals("A", w.best!!.symbol); assertNull(w.worst); assertEquals("d", w.definition)
    }
    @Test fun positionKeyFallsBackToToken() {
        val me = parseMe(JSONObject("""{"has_account":true,"positions":[{"token":"T","symbol":"S","chain":"Solana","cost":5,"qty":1},{"token":"0xab","key":"bsc:0xab","chain_id":"bsc","cost":3,"qty":1,"tp":100,"sl":null}]}"""))
        val a = me.positions.first { it.token == "T" }; val b = me.positions.first { it.token == "0xab" }
        assertEquals("T", a.key); assertEquals("bsc:0xab", b.key); assertEquals("bsc", b.chainId); assertEquals(100.0, b.tp!!, 0.0); assertNull(b.sl)
    }
    @Test fun whyLineHidesNoReason() {
        assertNull(usefulWhy("No clear reason in the data. Nothing unusual right now.")); assertNull(usefulWhy(null))
        assertEquals("Volume is 5x normal.", usefulWhy(" Volume is 5x normal. "))
    }
    @Test fun usdPrefill() { assertEquals("25", usdText(25.0)); assertEquals("100", usdText(99.6)); assertEquals("2.5", usdText(2.5)) }
    @Test fun closeOnlyPointsBecomeCandles() {
        val c = parseChart(JSONObject("""{"points":[[100,1.0],[130,1.5],[160,1.5],[190,1.2]],"change_pct":20,"empty":false}""")).candles
        assertEquals(4, c.size)
        assertTrue(c[0].flat)
        assertEquals(Candle(130, 1.0, 1.5, 1.0, 1.5), c[1]); assertTrue(c[1].up)
        assertTrue(c[2].flat)
        assertEquals(Candle(190, 1.5, 1.5, 1.2, 1.2), c[3]); assertFalse(c[3].up)
    }
    @Test fun ohlcCandlesUsedWhenServerSendsThem() {
        val c = parseChart(JSONObject("""{"points":[[100,1.0]],"candles":[[100,1.0,1.4,0.9,1.2],[130,1.2,1.2,1.2,1.2]]}""")).candles
        assertEquals(Candle(100, 1.0, 1.4, 0.9, 1.2), c[0]); assertTrue(c[1].flat)
    }
}
