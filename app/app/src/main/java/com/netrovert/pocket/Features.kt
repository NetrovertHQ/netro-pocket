package com.netrovert.pocket

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

// ======================= 1.4.0 models =======================
data class ChartData(val points: List<Pair<Long, Double>>, val changePct: Double?, val empty: Boolean, val at: Long = System.currentTimeMillis(), val candles: List<Candle> = emptyList())/** 1.4.1: one candle. [flat] = an empty interval the server filled (open = high = low = close), drawn as a thin tick. */
data class Candle(val ts: Long, val open: Double, val high: Double, val low: Double, val close: Double) {
    val flat get() = open == high && high == low && low == close
    val up get() = close >= open
}
data class TopTrader(val address: String, val realized: Double?, val unrealized: Double?, val buys: Int, val sells: Int,
                     val boughtUsd: Double?, val soldUsd: Double?, val likelyBot: Boolean)
data class TradersData(val available: Boolean, val traders: List<TopTrader>, val at: Long = System.currentTimeMillis())
data class TTrade(val side: String, val mint: String, val symbol: String, val qty: Double?, val price: Double?, val usd: Double, val ts: Long)
data class TraderView(val address: String, val source: String, val syncing: Boolean, val buys: List<TTrade>, val notable: List<TTrade>,
                      val focus: List<TTrade>, val message: String?)
data class Holding(val mint: String, val symbol: String, val name: String, val qty: Double, val price: Double?, val value: Double?,
                   val change24: Double?, val tag: String?, val imageUrl: String? = null)
data class WeekTrade(val symbol: String, val pl: Double, val pct: Double?)
/** Weekly snapshot. pct = realized profit from sells in the last 7 days / what those sold tokens cost (average cost). */
data class Week(val from: Long, val realized: Double, val cost: Double, val pct: Double?, val closes: Int, val best: WeekTrade?,
                val worst: WeekTrade?, val definition: String)

private fun JSONObject.n(k: String): Double? = if (!has(k) || isNull(k)) null else optDouble(k).takeIf { !it.isNaN() }
private fun JSONArray?.list(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
private fun JSONObject.s(k: String): String? = if (!has(k) || isNull(k)) null else optString(k).takeIf { it.isNotBlank() }

/**
 * 1.4.1 candles. Uses "candles" ([ts, open, high, low, close]) when the server sends them. The live 1.4.0 server only sends
 * "points" ([ts, close]), so each close becomes a candle from the previous close (open = previous close, high/low = the two),
 * and an unchanged close becomes a flat candle.
 */
fun parseCandles(j: JSONObject): List<Candle> {
    val c = j.optJSONArray("candles")
    if (c != null && c.length() > 0) return (0 until c.length()).mapNotNull { i ->
        c.optJSONArray(i)?.takeIf { it.length() >= 5 }?.let { p ->
            val v = (1..4).map { p.optDouble(it) }
            if (v.any { it.isNaN() }) null else Candle(p.optLong(0), v[0], maxOf(v[1], v[0], v[3]), minOf(v[2], v[0], v[3]), v[3])
        }
    }
    val pts = j.optJSONArray("points").let { a -> if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
        a.optJSONArray(i)?.let { p -> val v = p.optDouble(1); if (v.isNaN()) null else p.optLong(0) to v } } }
    return pts.mapIndexed { i, (t, close) ->
        val open = if (i == 0) close else pts[i - 1].second
        Candle(t, open, maxOf(open, close), minOf(open, close), close)
    }
}

fun parseChart(j: JSONObject) = ChartData(
    j.optJSONArray("points").let { a -> if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
        a.optJSONArray(i)?.let { p -> val v = p.optDouble(1); if (v.isNaN()) null else p.optLong(0) to v } } },
    j.n("change_pct"), j.optBoolean("empty"), candles = parseCandles(j))

fun parseTraders(j: JSONObject) = TradersData(j.optBoolean("available"), j.optJSONArray("traders").list().map {
    TopTrader(it.optString("address"), it.n("realized"), it.n("unrealized"), it.optInt("buys"), it.optInt("sells"), it.n("bought_usd"), it.n("sold_usd"), it.optBoolean("likely_bot"))
})

private fun trades(a: JSONArray?) = a.list().map {
    TTrade(it.optString("side"), it.optString("mint"), it.s("symbol") ?: it.optString("mint").take(4) + "…", it.n("qty"), it.n("price"), it.n("usd") ?: 0.0, it.optLong("ts"))
}
fun parseTrader(j: JSONObject) = TraderView(j.optString("address"), j.optString("source"), j.optBoolean("syncing"), trades(j.optJSONArray("buys")),
    trades(j.optJSONArray("notable")), trades(j.optJSONArray("focus")), j.s("message"))

fun parseHoldings(j: JSONObject) = j.optJSONArray("holdings").list().map {
    Holding(it.optString("mint"), it.s("symbol") ?: "?", it.optString("name"), it.n("qty") ?: 0.0, it.n("price"), it.n("value"), it.n("change_24h"), it.s("tag"), logoUrl(it))
}

fun parseWeek(o: JSONObject?): Week? {
    if (o == null || !o.has("realized")) return null
    fun t(x: JSONObject?) = x?.let { WeekTrade(it.optString("symbol", "?"), it.n("pl") ?: 0.0, it.n("pct")) }
    return Week(o.optLong("from"), o.n("realized") ?: 0.0, o.n("cost") ?: 0.0, o.n("pct"), o.optInt("closes"), t(o.optJSONObject("best")), t(o.optJSONObject("worst")),
        o.optString("definition").ifBlank { "Realized profit from your sells in the last 7 days, divided by what those tokens cost you." })
}

/** The "why it moved" line is only worth a row when it says something. */
fun usefulWhy(line: String?): String? = line?.trim()?.takeIf { it.isNotBlank() && !it.startsWith("No clear reason", ignoreCase = true) }

val CHART_TFS = listOf("30s", "1m", "5m", "15m")
fun chartWindow(tf: String) = when (tf) { "30s" -> "last 30 min"; "1m" -> "last hour"; "5m" -> "last 5 hours"; else -> "last 15 hours" }
private fun chartTtl(tf: String) = when (tf) { "30s" -> 15_000L; "1m" -> 30_000L; "5m" -> 60_000L; else -> 120_000L }

data class TokenRef(val mint: String, val symbol: String, val price: Double?, val change24: Double?, val watched: Boolean)
data class TraderRef(val t: TopTrader, val mint: String, val symbol: String)
enum class BPhase { Edit, Checking, Preview, Buying, Done, Failed }
data class BuyState(val mint: String, val symbol: String, val chain: String, val usd: String, val note: String, val phase: BPhase,
                    val text: String? = null, val pid: String? = null)

fun usdText(x: Double) = if (x >= 10) "%.0f".format(x) else "%.2f".format(x).trimEnd('0').trimEnd('.')

// ======================= 1.4.0 state (owned by the ViewModel) =======================
class Extras(private val vm: AppViewModel) {
    private val scope get() = vm.viewModelScope
    private val sess get() = vm.store.session
    private fun now() = System.currentTimeMillis()
    private fun signedOut(r: ApiResult): Boolean { if (r.code == 401) { vm.signOut(); vm.error = r.message; return true }; return false }

    // ---- chart preview ----
    var chartTf by mutableStateOf("1m")
    var charts by mutableStateOf<Map<String, ChartData>>(emptyMap()); private set
    var chartErr by mutableStateOf<Map<String, String>>(emptyMap()); private set
    private val chartLoading = mutableSetOf<String>()
    fun loadChart(mint: String, tf: String) {
        val k = "$mint|$tf"; val c = charts[k]
        if (c != null && now() - c.at < chartTtl(tf)) return
        if (!chartLoading.add(k)) return
        scope.launch {
            try {
                val r = Api.get("/chart?mint=$mint&tf=$tf", sess)
                if (signedOut(r)) return@launch
                if (r.ok) { charts = charts + (k to parseChart(r.body)); chartErr = chartErr - k } else chartErr = chartErr + (k to r.message)
            } finally { chartLoading.remove(k) }
        }
    }

    // ---- token sheet (watched token, wallet bag or holding) ----
    var token by mutableStateOf<TokenRef?>(null); private set
    fun openToken(t: TokenRef) {
        token = t; trader = null; traderView = null
        loadChart(t.mint, chartTf); loadTraders(t.mint)
        if (kotlin.math.abs(t.change24 ?: 0.0) >= vm.threshold) loadWhy(listOf(t.mint))
    }
    fun closeToken() { token = null; closeTrader() }

    // ---- top traders ----
    var traders by mutableStateOf<Map<String, TradersData>>(emptyMap()); private set
    var tradersErr by mutableStateOf<Map<String, String>>(emptyMap()); private set
    fun loadTraders(mint: String) {
        val c = traders[mint]
        if (c != null && now() - c.at < 10 * 60_000L) return
        scope.launch {
            val r = Api.get("/traders?mint=$mint", sess)
            if (signedOut(r)) return@launch
            if (r.ok) { traders = traders + (mint to parseTraders(r.body)); tradersErr = tradersErr - mint } else tradersErr = tradersErr + (mint to r.message)
        }
    }
    var trader by mutableStateOf<TraderRef?>(null); private set
    var traderView by mutableStateOf<TraderView?>(null); private set
    var traderErr by mutableStateOf<String?>(null); private set
    private var traderJob: Job? = null
    fun openTrader(ref: TraderRef) {
        trader = ref; traderView = null; traderErr = null
        traderJob?.cancel()
        traderJob = scope.launch {
            repeat(5) {
                val r = Api.get("/trader?address=${ref.t.address}&mint=${ref.mint}", sess)
                if (trader != ref) return@launch
                if (signedOut(r)) return@launch
                if (!r.ok) { traderErr = r.message; return@launch }
                val v = parseTrader(r.body); traderView = v
                if (!v.syncing) return@launch
                delay(8000)
            }
        }
    }
    fun closeTrader() { trader = null; traderJob?.cancel() }

    // ---- holdings (tokenized stocks tagged) ----
    var holdings by mutableStateOf<List<Holding>>(emptyList()); private set
    fun loadHoldings() {
        scope.launch { val r = Api.get("/holdings", sess); if (r.ok) holdings = parseHoldings(r.body) }
    }
    fun tagFor(mint: String) = holdings.firstOrNull { it.mint == mint }?.tag

    // ---- why it moved ----
    var why by mutableStateOf<Map<String, String>>(emptyMap()); private set
    private val whyAt = mutableMapOf<String, Long>()
    fun loadWhy(mints: List<String>) {
        val todo = mints.distinct().filter { now() - (whyAt[it] ?: 0L) > 15 * 60_000L }.take(6)
        if (todo.isEmpty()) return
        todo.forEach { whyAt[it] = now() }
        scope.launch {
            for (m in todo) {
                val r = Api.get("/why?mint=$m", sess)
                if (!r.ok) { whyAt.remove(m); continue }
                val line = usefulWhy(r.body.s("line"))
                why = if (line != null) why + (m to line) else why - m
            }
        }
    }
    /** At most about 6 lookups per refresh: only watched tokens and wallet bags that moved past the alert threshold (24h). */
    fun refreshWhy() {
        val th = vm.threshold.toDouble()
        val c = vm.quotes.values.filter { kotlin.math.abs(it.change24 ?: 0.0) >= th }.map { it.mint } +
                (vm.wallet?.open ?: emptyList()).filter { kotlin.math.abs(it.change24 ?: 0.0) >= th }.map { it.mint }
        loadWhy(c)
    }
    fun whyFor(mint: String, change24: Double?) = if (kotlin.math.abs(change24 ?: 0.0) >= vm.threshold) why[mint] else null

    // ---- dev watch (alerts on Telegram via the bot's devwatch, linked accounts only) ----
    var devWatched by mutableStateOf<Set<String>>(emptySet()); private set
    var devEnabled by mutableStateOf(true); private set
    var devBusy by mutableStateOf<String?>(null); private set
    var devMsg by mutableStateOf<Pair<String, String>?>(null); private set
    fun loadDev() {
        if (!vm.linked) { devWatched = emptySet(); return }
        scope.launch {
            val r = Api.get("/devwatches", sess)
            if (r.ok) {
                val a = r.body.optJSONArray("mints")
                devWatched = if (a == null) emptySet() else (0 until a.length()).map { a.optString(it) }.toSet()
                devEnabled = r.body.optBoolean("on", true)
            }
        }
    }
    fun setDev(mint: String, on: Boolean) {
        if (devBusy != null) return
        devBusy = mint; devMsg = null
        scope.launch {
            try {
                val r = Api.post("/devwatch", JSONObject().put("token", mint).put("on", on), sess)
                if (signedOut(r)) return@launch
                val b = r.body
                if (r.ok && b.optBoolean("ok")) devWatched = if (on) devWatched + mint else devWatched - mint
                else if (r.ok && !on) devWatched = devWatched - mint
                devMsg = mint to (b.s("text") ?: r.message)
            } finally { devBusy = null }
        }
    }

    // ---- practice bag: sell, take-profit, stop-loss (all through the bot's own practice code) ----
    var bagKey by mutableStateOf<String?>(null); private set
    var bagSnap by mutableStateOf<Position?>(null); private set
    var bagBusy by mutableStateOf(false); private set
    var bagMsg by mutableStateOf<String?>(null); private set
    var bagOk by mutableStateOf(true); private set
    var sellAsk by mutableStateOf<Int?>(null)
    fun openBag(p: Position) { bagKey = p.key; bagSnap = p; bagMsg = null; sellAsk = null }
    fun closeBag() { if (!bagBusy) { bagKey = null; bagSnap = null; sellAsk = null } }
    fun currentBag(): Position? = bagKey?.let { k -> vm.me?.positions?.firstOrNull { it.key == k } }
    private fun bagCall(path: String, body: JSONObject) {
        if (bagBusy) return
        bagBusy = true; bagMsg = null
        scope.launch {
            try {
                val r = Api.post(path, body, sess)
                if (signedOut(r)) return@launch
                val b = r.body
                bagOk = r.ok && b.optBoolean("ok")
                bagMsg = b.s("text") ?: r.message
                sellAsk = null
                if (r.ok) vm.reloadMe()
            } finally { bagBusy = false }
        }
    }
    fun sell(p: Position, pct: Int) = bagCall("/practice/sell", JSONObject().put("token", p.key).put("pct", pct))
    fun setTp(p: Position, v: Int?) = bagCall("/practice/tpsl", JSONObject().put("token", p.key).put("kind", "tp").put("value", v ?: "off"))
    fun setSl(p: Position, v: Int?) = bagCall("/practice/tpsl", JSONObject().put("token", p.key).put("kind", "sl").put("value", v ?: "off"))

    // ---- copy this trade (practice only: the bot's buy_request preview, then confirm) ----
    var buy by mutableStateOf<BuyState?>(null); private set
    fun openBuy(mint: String, symbol: String, chain: String, usd: Double?, note: String) {
        token = null; closeTrader(); bagKey = null; bagSnap = null
        val start = usd?.takeIf { it >= 1 }?.let { minOf(it, maxCash()) }?.takeIf { it >= 1 }
        buy = BuyState(mint, symbol.trimStart('$'), chain.ifBlank { "solana" }.lowercase(), usdText(start ?: 25.0), note, BPhase.Edit)
    }
    private fun maxCash() = vm.me?.tiles?.cash?.takeIf { it >= 1 } ?: 100000.0
    fun editBuyUsd(v: String) {
        val b = buy ?: return
        if (b.phase == BPhase.Checking || b.phase == BPhase.Buying) return
        if (b.phase == BPhase.Preview) cancelPending(b)
        buy = b.copy(usd = v.filter { it.isDigit() || it == '.' }.take(9), phase = BPhase.Edit, text = null, pid = null)
    }
    fun previewBuy() {
        val b = buy ?: return
        val usd = b.usd.toDoubleOrNull()
        if (usd == null || usd < 1) { buy = b.copy(phase = BPhase.Failed, text = "Enter an amount of at least 1 dollar."); return }
        buy = b.copy(phase = BPhase.Checking, text = null, pid = null)
        scope.launch {
            val r = Api.post("/practice/buy", JSONObject().put("token", b.mint).put("usd", usd).put("chain", b.chain), sess)
            if (buy?.mint != b.mint) return@launch
            if (signedOut(r)) return@launch
            val body = r.body; val pid = body.s("pid")
            buy = if (r.ok && body.optBoolean("ok") && pid != null) b.copy(phase = BPhase.Preview, text = body.s("text"), pid = pid)
                  else b.copy(phase = BPhase.Failed, text = body.s("text") ?: r.message)
        }
    }
    fun confirmBuy() {
        val b = buy ?: return
        val pid = b.pid ?: return
        if (b.phase != BPhase.Preview) return
        buy = b.copy(phase = BPhase.Buying)
        scope.launch {
            val r = Api.post("/practice/confirm", JSONObject().put("pid", pid).put("confirm", true), sess)
            if (signedOut(r)) return@launch
            val ok = r.ok && r.body.optBoolean("ok")
            buy = b.copy(phase = if (ok) BPhase.Done else BPhase.Failed, text = r.body.s("text") ?: r.message, pid = null)
            if (r.ok) vm.reloadMe()
        }
    }
    private fun cancelPending(b: BuyState) {
        val pid = b.pid ?: return
        val s = sess
        scope.launch { Api.post("/practice/confirm", JSONObject().put("pid", pid).put("confirm", false), s) }
    }
    fun closeBuy() {
        val b = buy ?: return
        if (b.phase == BPhase.Buying) return
        if (b.phase == BPhase.Preview) cancelPending(b)
        buy = null
    }

    // ---- weekly snapshot card ----
    private val prefs get() = vm.getApplication<android.app.Application>().getSharedPreferences("pocket", Context.MODE_PRIVATE)
    var weekHidden by mutableStateOf(prefs.getLong("week_hidden", 0L)); private set
    fun hideWeek(w: Week) { weekHidden = w.from / (7 * 86400L); prefs.edit().putLong("week_hidden", weekHidden).apply() }
    fun weekVisible(w: Week?) = w != null && w.closes > 0 && w.from / (7 * 86400L) != weekHidden

    fun refreshAll() { loadHoldings(); loadDev() }
    fun reset() { holdings = emptyList(); devWatched = emptySet(); why = emptyMap(); whyAt.clear(); token = null; closeTrader(); bagKey = null; buy = null }
}

// ======================= share cards (one image, fox-ear mark, no third-party library) =======================
object ShareCard {
    private const val BG = 0xFF0D0E11.toInt(); private const val CARD = 0xFF16181D.toInt(); private const val TEXT = 0xFFF2F2F3.toInt()
    private const val MUTED = 0xFF8B8F98.toInt(); private const val ORANGE = 0xFFE47223.toInt()
    private const val GREEN = 0xFF3DDC97.toInt(); private const val RED = 0xFFFF6B6B.toInt()

    /** tone: 1 = profit (green), -1 = loss (red), 0 = neutral. Returns false if nothing could share it. */
    fun share(ctx: Context, kicker: String, big: String, sub: String, foot: String, tone: Int): Boolean = runCatching {
        val f = render(ctx, kicker, big, sub, foot, tone)
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".share", f)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, "your wallet's trades, live in your pocket. Netro Pocket")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    }.getOrDefault(false)

    fun render(ctx: Context, kicker: String, big: String, sub: String, foot: String, tone: Int): File {
        val w = 1080; val h = 1080
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(BG)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = CARD; c.drawRoundRect(RectF(60f, 60f, 1020f, 1020f), 56f, 56f, p)
        ContextCompat.getDrawable(ctx, R.drawable.logo_mark)?.let { it.setBounds(120, 120, 120 + 138, 120 + 100); it.draw(c) }   // fox-ear mark
        fun txt(s: String, x: Float, y: Float, size: Float, color: Int, bold: Boolean = false, maxW: Float = 840f) {
            p.typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL); p.color = color; p.textSize = size
            while (p.measureText(s) > maxW && p.textSize > 20f) p.textSize -= 4f
            c.drawText(s, x, y, p)
        }
        txt("Netro Pocket", 290f, 190f, 54f, TEXT, true)
        txt(kicker, 120f, 400f, 46f, MUTED)
        txt(big, 120f, 590f, 170f, when { tone > 0 -> GREEN; tone < 0 -> RED; else -> TEXT }, true)
        txt(sub, 120f, 690f, 46f, TEXT)
        // footer (how the number is defined), wrapped to at most 3 lines
        p.typeface = Typeface.DEFAULT; p.textSize = 30f; p.color = MUTED
        var rest = foot; var y = 810f; var lines = 0
        while (rest.isNotBlank() && lines < 3) {
            var n = p.breakText(rest, true, 840f, null)
            if (n < rest.length) rest.lastIndexOf(' ', n).takeIf { it > 0 }?.let { n = it }
            c.drawText(rest.substring(0, n).trim(), 120f, y, p); rest = rest.substring(n).trim(); y += 42f; lines++
        }
        txt("your wallet's trades, live in your pocket", 120f, 960f, 34f, ORANGE)
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val f = File(dir, "netro-pocket-${System.currentTimeMillis()}.png")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return f
    }
}
