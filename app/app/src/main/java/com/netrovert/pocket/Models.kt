package com.netrovert.pocket

import org.json.JSONArray
import org.json.JSONObject

data class Tiles(val cash: Double, val start: Double, val openBags: Int, val plAll: Double, val pl7d: Double,
                 val closed: Int, val wins: Int, val winRate: Int?, val buys7d: Int)
data class AlertRow(val label: String, val n: Int, val winRate: Int?, val avgPct: Double, val tag: String?)
data class Trade(val symbol: String, val pct: Double, val pl: Double)
data class Position(val token: String, val symbol: String, val chain: String, val cost: Double, val qty: Double,
                    val entryPx: Double?, val price: Double?, val change24: Double?, val value: Double?, val pnl: Double?, val pct: Double?,
                    val key: String = token, val chainId: String = "", val tp: Double? = null, val sl: Double? = null,
                    val imageUrl: String? = null)
data class Me(val hasAccount: Boolean, val name: String, val empty: String, val generated: Long, val tiles: Tiles?,
              val series: List<Pair<String, Double>>, val alerts: List<AlertRow>, val alertsEnough: Boolean,
              val best: Trade?, val worst: Trade?, val tips: List<String>, val positions: List<Position>,
              val openValue: Double, val openPnl: Double, val unpriced: Int)
data class Coin(val symbol: String, val price: Double, val change24: Double?)
data class Market(val coins: List<Coin>, val mcapChange: Double?, val mcap: Double?, val updated: Long)

private fun JSONObject.d(k: String) = if (isNull(k)) null else optDouble(k).takeIf { !it.isNaN() }
private fun JSONObject.i(k: String) = if (isNull(k) || !has(k)) null else optInt(k)
private fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

fun parseMe(j: JSONObject): Me {
    val t = j.optJSONObject("tiles")
    val tiles = t?.let { Tiles(it.d("cash") ?: 0.0, it.d("start") ?: 0.0, it.optInt("open_bags"), it.d("pl_all") ?: 0.0, it.d("pl_7d") ?: 0.0,
        it.optInt("closed"), it.optInt("wins"), it.i("win_rate"), it.optInt("buys_7d")) }
    val aw = j.optJSONObject("alerts_work")
    val bw = j.optJSONObject("best_worst")
    fun tr(o: JSONObject?) = o?.let { Trade(it.optString("symbol", "?"), it.d("pct") ?: 0.0, it.d("pl") ?: 0.0) }
    val pos = j.optJSONArray("positions").objs().map {
        Position(it.optString("token"), it.optString("symbol", "?"), it.optString("chain"), it.d("cost") ?: 0.0, it.d("qty") ?: 0.0,
            it.d("entry_px"), it.d("price"), it.d("change_24h"), it.d("value"), it.d("pnl"), it.d("pct"),
            it.optString("key").ifBlank { it.optString("token") }, it.optString("chain_id"), it.d("tp"), it.d("sl"),
            logoUrl(it))
    }.sortedWith(compareBy<Position> { it.price == null }.thenByDescending { it.value ?: it.cost })
    return Me(j.optBoolean("has_account"), j.optString("name"), j.optString("empty"), j.optLong("generated"), tiles,
        j.optJSONArray("series").objs().map { it.optString("day") to (it.d("cum") ?: 0.0) },
        aw?.optJSONArray("rows").objs().map { AlertRow(it.optString("label"), it.optInt("n"), it.i("win_rate"), it.d("avg_pct") ?: 0.0, it.optString("tag").ifBlank { null }) },
        aw?.optBoolean("enough") ?: false, tr(bw?.optJSONObject("best")), tr(bw?.optJSONObject("worst")),
        j.optJSONArray("tips")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
        pos, j.d("open_value") ?: 0.0, j.d("open_pnl") ?: 0.0, j.optInt("unpriced"))
}

fun parseMarket(j: JSONObject): Market {
    val g = j.optJSONObject("global")
    return Market(j.optJSONArray("coins").objs().mapNotNull { c -> c.d("price")?.let { Coin(c.optString("symbol"), it, c.d("change_24h")) } },
        g?.d("mcap_change_24h"), g?.d("mcap_usd"), j.optLong("updated"))
}

object Fmt {
    fun money(x: Double, sign: Boolean = false): String {
        val s = "%,.2f".format(kotlin.math.abs(x))
        return (if (x < 0) "-" else if (sign && x > 0) "+" else "") + "$" + s
    }
    fun pct(x: Double?, digits: Int = 1) = if (x == null) "–" else (if (x > 0) "+" else "") + "%.${digits}f".format(x) + "%"
    fun price(x: Double?): String {
        if (x == null) return "–"
        if (x >= 1) return "$" + "%,.2f".format(x)
        if (x <= 0) return "$0"
        val s = java.math.BigDecimal(x).round(java.math.MathContext(4)).stripTrailingZeros().toPlainString()
        return "$$s"
    }
    fun big(x: Double): String = when {
        x >= 1e12 -> "$" + "%.2f".format(x / 1e12) + "T"
        x >= 1e9 -> "$" + "%.2f".format(x / 1e9) + "B"
        else -> money(x)
    }
}

data class WTiles(val realized: Double, val unrealized: Double, val total: Double, val winRate: Int?, val wins: Int, val closed: Int,
                  val swaps: Int, val volume: Double, val openValue: Double)
data class WBag(val mint: String, val symbol: String, val qty: Double, val cost: Double, val price: Double?, val value: Double?, val pnl: Double?, val pct: Double?,
                val change24: Double? = null, val imageUrl: String? = null)
data class WTrade(val symbol: String, val pl: Double, val pct: Double)
data class WSwap(val symbol: String, val side: String, val usd: Double, val ts: Long, val mint: String = "")
data class WalletData(val wallet: String, val hasActivity: Boolean, val firstSync: Boolean, val scanned: Int, val windowDays: Int, val maxTxs: Int,
                      val tiles: WTiles?, val series: List<Pair<String, Double>>, val open: List<WBag>, val best: WTrade?, val worst: WTrade?,
                      val recent: List<WSwap>, val syncing: Boolean, val syncDone: Int, val syncTotal: Int, val syncError: String?,
                      val linked: Boolean, val generated: Long, val week: Week? = null)

fun parseWallet(j: JSONObject): WalletData {
    val t = j.optJSONObject("tiles")
    val sy = j.optJSONObject("sync") ?: JSONObject()
    fun tr(o: JSONObject?) = o?.let { WTrade(it.optString("symbol", "?"), it.optDouble("pl", 0.0), it.optDouble("pct", 0.0)) }
    fun dn(o: JSONObject, k: String) = if (o.isNull(k) || !o.has(k)) null else o.optDouble(k).takeIf { !it.isNaN() }
    return WalletData(j.optString("wallet"), j.optBoolean("has_activity"), j.optBoolean("first_sync"), j.optInt("scanned"), j.optInt("window_days", 30), j.optInt("max_txs", 300),
        t?.let { WTiles(it.optDouble("realized", 0.0), it.optDouble("unrealized", 0.0), it.optDouble("total", 0.0), if (it.isNull("win_rate")) null else it.optInt("win_rate"),
            it.optInt("wins"), it.optInt("closed"), it.optInt("swaps"), it.optDouble("volume", 0.0), it.optDouble("open_value", 0.0)) },
        j.optJSONArray("series").let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it).let { o -> o.optString("day") to o.optDouble("cum", 0.0) } } },
        j.optJSONArray("open").let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it).let { o ->
            WBag(o.optString("mint"), o.optString("symbol", "?"), o.optDouble("qty", 0.0), o.optDouble("cost", 0.0), dn(o, "price"), dn(o, "value"), dn(o, "pnl"), dn(o, "pct"), dn(o, "change_24h"), logoUrl(o)) } } },
        tr(j.optJSONObject("best")), tr(j.optJSONObject("worst")),
        j.optJSONArray("recent").let { a -> if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it).let { o -> WSwap(o.optString("symbol"), o.optString("side"), o.optDouble("usd", 0.0), o.optLong("ts"), o.optString("mint")) } } },
        sy.optBoolean("running"), sy.optInt("done"), sy.optInt("total"), sy.optString("error").ifBlank { null }.takeIf { it != "null" },
        j.optBoolean("linked"), j.optLong("generated"), parseWeek(j.optJSONObject("week")))
}

// ---------------- Watchlist ("Your tokens") ----------------
data class Watched(val mint: String, val symbol: String)
data class WatchQuote(val mint: String, val symbol: String, val name: String, val price: Double, val change24: Double?)
data class WatchResult(val quotes: List<WatchQuote>, val unknown: List<String>)

fun parseTokens(j: JSONObject): WatchResult {
    val q = j.optJSONArray("tokens").objs().mapNotNull { o ->
        o.d("price")?.takeIf { it > 0 }?.let { WatchQuote(o.optString("mint"), o.optString("symbol", "?"), o.optString("name"), it, o.d("change_24h")) }
    }
    val u = j.optJSONArray("unknown")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
    return WatchResult(q, u)
}

object Watch {
    const val MAX = 10
    private val B58 = Regex("^[1-9A-HJ-NP-Za-km-z]{32,44}$")
    fun looksLikeMint(s: String) = B58.matches(s)

    class Alert(val mint: String, val symbol: String, val pct: Double, val price: Double)
    class Round(val alerts: List<Alert>, val next: JSONObject)

    /**
     * One 15-minute check for the watched tokens. The first sighting of a token only records its price (the baseline).
     * Later, when the price is at least [threshold] percent away from the baseline, it alerts and moves the baseline to now.
     * Mints in [skip] (already an open bag, which has its own alert) never alert this round and keep their baseline.
     * A token with no quote this round keeps its old baseline. Tokens no longer watched are dropped.
     */
    fun evaluate(watched: List<String>, quotes: List<WatchQuote>, seen: JSONObject, threshold: Int, skip: Set<String>): Round {
        val next = JSONObject(); val alerts = mutableListOf<Alert>()
        val by = quotes.associateBy { it.mint }
        for (m in watched) {
            val base = if (seen.has(m)) seen.optDouble(m).takeIf { !it.isNaN() && it > 0 } else null
            val q = by[m]
            if (q == null) { if (base != null) next.put(m, base); continue }
            if (base == null) { next.put(m, q.price); continue }
            if (m in skip) { next.put(m, base); continue }
            val pct = (q.price / base - 1) * 100
            if (kotlin.math.abs(pct) >= threshold) { alerts += Alert(m, q.symbol, pct, q.price); next.put(m, q.price) } else next.put(m, base)
        }
        return Round(alerts, next)
    }
}

/** 1.4.2: the token logo URL from the server (image_url, or the older wallet "image"), https only, placeholders ignored. */
fun logoUrl(o: JSONObject): String? {
    val u = listOf("image_url", "image").mapNotNull { k -> if (o.has(k) && !o.isNull(k)) o.optString(k).takeIf { it.startsWith("https://") } else null }.firstOrNull() ?: return null
    val file = u.substringBefore('?').substringAfterLast('/')
    return if (file.contains("missing", true) || file.contains("placeholder", true)) null else u
}
