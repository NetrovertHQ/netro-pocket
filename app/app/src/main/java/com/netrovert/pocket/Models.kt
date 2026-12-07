package com.netrovert.pocket

import org.json.JSONArray
import org.json.JSONObject

data class Tiles(val cash: Double, val start: Double, val openBags: Int, val plAll: Double, val pl7d: Double,
                 val closed: Int, val wins: Int, val winRate: Int?, val buys7d: Int)
data class AlertRow(val label: String, val n: Int, val winRate: Int?, val avgPct: Double, val tag: String?)
data class Trade(val symbol: String, val pct: Double, val pl: Double)
data class Position(val token: String, val symbol: String, val chain: String, val cost: Double, val qty: Double,
                    val entryPx: Double?, val price: Double?, val change24: Double?, val value: Double?, val pnl: Double?, val pct: Double?)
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
            it.d("entry_px"), it.d("price"), it.d("change_24h"), it.d("value"), it.d("pnl"), it.d("pct"))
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
