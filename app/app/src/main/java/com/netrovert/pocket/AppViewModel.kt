package com.netrovert.pocket

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import android.util.Base64
import androidx.activity.ComponentActivity
import com.solanamobile.seekerconnect.DappIdentity
import com.solanamobile.seekerconnect.SeekerConnect
import com.solanamobile.seekerconnect.SeekerConnectConfig
import com.solanamobile.seekerconnect.SeekerConnectException
import com.solanamobile.seekerconnect.android.MwaSeekerLink
import com.solanamobile.seekerconnect.android.SharedPreferencesAuthorizationCache
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogState
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONObject

enum class Screen { Welcome, Link, Home }
enum class WPhase { Checking, Confirm, Blocked, Working, Done, Failed }
data class WriteOff(val pos: Position, val phase: WPhase, val livePrice: Double? = null, val message: String? = null)

@OptIn(DelicateCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    /** 1.4.0 features: chart, top traders, holdings, why it moved, dev watch, practice sell / TP-SL / copy, weekly card. */
    val x by lazy { Extras(this) }

    // Wallet: Seeker Connect, set up exactly the way Solana Mobile's kotlin-compose-minimal template sets it up
    // (the certified Seeker Wallet on a Seeker, any Mobile Wallet Adapter wallet such as Phantom or Solflare elsewhere).
    val dialogs = SeekerConnectDialogState()
    private val seekerConnect = SeekerConnect(
        SeekerConnectConfig(
            identity = DappIdentity("Netro Pocket", "https://netroverthq.com", "favicon.ico"),
            chain = "solana:mainnet",
        ),
        MwaSeekerLink(app),
        SharedPreferencesAuthorizationCache(app),
        dialogs,
    )
    /** Address of the wallet Seeker Connect is authorized for (null when not connected). */
    var walletAddress by mutableStateOf<String?>(null)
        private set

    init {
        seekerConnect.authorization
            .onEach { authorization -> walletAddress = authorization?.accounts?.firstOrNull()?.address }
            .launchIn(viewModelScope)
        viewModelScope.launch { runCatching { seekerConnect.restore() } }   // a bad stored wallet authorization must never crash the launch
    }

    var screen by mutableStateOf(if (store.session == null) Screen.Welcome else Screen.Home)
    var wallet by mutableStateOf(store.lastWallet?.let { runCatching { parseWallet(JSONObject(it)) }.getOrNull() })
    var walletError by mutableStateOf<String?>(null)
    var linked by mutableStateOf(store.linked)
    private var walletJob: Job? = null
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var linkCode by mutableStateOf("")

    var me by mutableStateOf(store.lastMe?.let { runCatching { parseMe(JSONObject(it)) }.getOrNull() })
    var meError by mutableStateOf<String?>(null)
    var refreshing by mutableStateOf(false)
    var market by mutableStateOf(store.lastMarket?.let { runCatching { parseMarket(JSONObject(it)) }.getOrNull() })
    var marketError by mutableStateOf<String?>(null)
    var notifyOn by mutableStateOf(store.notifyOn)
    var threshold by mutableStateOf(store.threshold)
    var themeChoice by mutableStateOf(ThemeChoice.from(store.theme))

    // ---- Your tokens (watchlist) ----
    var watch by mutableStateOf(store.watchlist)
    var quotes by mutableStateOf<Map<String, WatchQuote>>(emptyMap())
    var addOpen by mutableStateOf(false)
    var addInput by mutableStateOf("")
    var addFound by mutableStateOf<WatchQuote?>(null)
    var addBusy by mutableStateOf(false)
    var addError by mutableStateOf<String?>(null)

    fun openAdd() { addInput = ""; addFound = null; addError = null; addBusy = false; addOpen = true }
    fun closeAdd() { addOpen = false; addFound = null; addError = null }
    fun editAdd(v: String) { addInput = v.trim(); addFound = null; addError = null }

    /** Step 1: look the pasted address up (CoinGecko, via our API) and show the symbol and price before anything is saved. */
    fun lookUp() {
        if (addBusy) return
        val m = addInput.trim()
        when {
            watch.size >= Watch.MAX -> { addError = "You can watch up to ${Watch.MAX} tokens. Remove one to add another."; return }
            !Watch.looksLikeMint(m) -> { addError = "That doesn't look like a Solana token address."; return }
            watch.any { it.mint == m } -> { addError = "That's already on your list."; return }
        }
        addBusy = true; addError = null; addFound = null
        viewModelScope.launch {
            try {
                val r = Api.get("/tokens?mints=$m", store.session)
                if (!addOpen || addInput.trim() != m) return@launch
                when {
                    r.code == 401 -> { closeAdd(); signOut(); error = r.message }
                    !r.ok -> addError = r.message
                    else -> {
                        val q = parseTokens(r.body).quotes.firstOrNull { it.mint == m }
                        if (q == null) addError = "CoinGecko doesn't have a price for this token yet, so it can't be added."
                        else addFound = q
                    }
                }
            } finally { addBusy = false }
        }
    }

    /** Step 2: the user confirmed. Saved on this phone only. */
    fun confirmAdd() {
        val q = addFound ?: return
        if (watch.size >= Watch.MAX || watch.any { it.mint == q.mint }) { closeAdd(); return }
        watch = watch + Watched(q.mint, q.symbol); store.watchlist = watch
        quotes = quotes + (q.mint to q)
        closeAdd()
        if (notifyOn) MoveWorker.runOnce(getApplication())   // sets the starting price for the new token right away
    }

    fun removeToken(mint: String) {
        watch = watch.filter { it.mint != mint }; store.watchlist = watch
        quotes = quotes - mint
        store.watchNotified = store.watchNotified.also { it.remove(mint) }
    }

    private suspend fun loadQuotes() {
        val list = watch
        if (list.isEmpty()) return
        val r = Api.get("/tokens?mints=" + list.joinToString(",") { it.mint }, store.session)
        if (r.code == 401) { signOut(); error = r.message; return }
        if (!r.ok) return   // keep the last prices on screen
        val res = parseTokens(r.body)
        quotes = res.quotes.associateBy { it.mint }
    }

    fun setTheme(c: ThemeChoice) { themeChoice = c; store.theme = c.id }

    var writeOff by mutableStateOf<WriteOff?>(null)

    /** Step 1: ask the bot (its own price path) whether this bag still has a live price or a working pool. */
    fun startWriteOff(p: Position) {
        writeOff = WriteOff(p, WPhase.Checking)
        viewModelScope.launch {
            val r = Api.post("/bag/check", JSONObject().put("token", p.token), store.session)
            if (writeOff?.pos?.token != p.token) return@launch
            val b = r.body
            writeOff = when {
                r.code == 401 -> { writeOff = null; signOut(); error = r.message; return@launch }
                !r.ok || !b.optBoolean("ok") && b.optBoolean("gone") -> WriteOff(p, WPhase.Failed, message = if (b.optBoolean("gone")) "You don't hold that one anymore." else r.message)
                !b.optBoolean("ok") -> WriteOff(p, WPhase.Failed, message = b.optString("text").ifBlank { r.message })
                !b.optBoolean("dead") -> WriteOff(p, WPhase.Blocked, livePrice = b.optDouble("price").takeIf { !it.isNaN() })
                else -> WriteOff(p, WPhase.Confirm, livePrice = if (b.isNull("price")) null else b.optDouble("price").takeIf { !it.isNaN() && it > 0 })
            }
        }
    }

    /** Step 2: the bot runs its own /writeoff for this exact bag. No cash is added. */
    fun confirmWriteOff() {
        val w = writeOff ?: return
        if (w.phase != WPhase.Confirm) return
        writeOff = w.copy(phase = WPhase.Working)
        viewModelScope.launch {
            val r = Api.post("/bag/writeoff", JSONObject().put("token", w.pos.token), store.session)
            val ok = r.ok && r.body.optBoolean("ok")
            writeOff = if (ok) w.copy(phase = WPhase.Done, message = "Written off. Logged as a -100% trade in your history.")
                       else w.copy(phase = WPhase.Failed, message = r.body.optString("text").ifBlank { r.message })
            if (ok) { kotlinx.coroutines.delay(1100); if (writeOff?.phase == WPhase.Done) writeOff = null }
            meJob?.cancel(); refresh()
        }
    }

    fun dismissWriteOff() { writeOff = null }

    private var challenge: JSONObject? = null
    private var challengeAt = 0L
    private var meJob: Job? = null

    init {
        if (screen == Screen.Welcome) prefetchChallenge()
        if (screen == Screen.Home) refresh()
    }

    private var challengeJob: Job? = null
    /** The server accepts a challenge for 5 minutes and the wallet hand-off takes a while, so only use one up to 2.5 minutes old. */
    private fun challengeFresh() = challenge != null && System.currentTimeMillis() - challengeAt <= 150_000
    private suspend fun fetchChallenge(): ApiResult {
        val r = Api.get("/challenge")   // retries silently with backoff before it ever reports a failure
        if (r.ok) { challenge = r.body; challengeAt = System.currentTimeMillis() }
        return r
    }
    /** One fetch at a time: a tap while the start-up fetch is still running waits for it instead of racing it. */
    fun prefetchChallenge(): Job {
        challengeJob?.takeIf { it.isActive }?.let { return it }
        return viewModelScope.launch { fetchChallenge() }.also { challengeJob = it }
    }

    /**
     * Sign in = template wallet flow + our server: Seeker Connect connects the wallet and signs the one-time
     * server challenge (SIWS-bound message from /challenge), then /auth checks that signature and hands back a session.
     *
     * 1.4.0: connect and sign run in ONE Seeker Connect wallet session (transact { signMessages }), so the wallet opens once
     * and the template's "Continue in your wallet" card is raised and cleared once. 1.3.x ran connect() and signMessages()
     * as two wallet launches, which raised the card twice and could leave the second one up after the sign-in finished.
     * The signed bytes are still the server's message exactly as /challenge sent it. Runs on viewModelScope so an activity
     * recreation can't cancel it halfway; the screen only changes after the wallet interaction has settled.
     */
    fun connect(host: ComponentActivity) = viewModelScope.launch {
        if (busy) return@launch
        busy = true; error = null
        try {
            if (!challengeFresh()) {
                challengeJob?.takeIf { it.isActive }?.join()
                if (!challengeFresh()) { val r = fetchChallenge(); if (!r.ok) { error = r.message; return@launch } }
            }
            val msg = challenge!!.getString("message"); challenge = null
            val (address, signatureB64) = try {
                seekerConnect.transact(host) { auth ->
                    val address = auth.accounts.first().address
                    val signature = signMessages(listOf(address), listOf(msg.encodeToByteArray())).single()
                    address to Base64.encodeToString(signature, Base64.NO_WRAP)
                }
            } catch (e: SeekerConnectException) {
                error = walletMessage(e.code)
                // A stale or refused wallet authorization is dropped, so the next tap starts a fresh connect.
                if (e.code != SeekerConnectException.Code.CANCELLED) runCatching { seekerConnect.disconnect() }
                prefetchChallenge(); return@launch
            }
            val r = Api.post("/auth", JSONObject().put("wallet", address).put("message", msg).put("signature", signatureB64))
            if (!r.ok) { error = r.message; prefetchChallenge(); return@launch }
            store.saveSession(r.body.getString("session"), r.body.optLong("expires_at"), r.body.optLong("refresh_after")); store.wallet = address
            store.linked = r.body.optBoolean("linked"); linked = store.linked; reloadWatch()
            screen = Screen.Home; refresh()
        } finally { busy = false }
    }

    private fun walletMessage(code: SeekerConnectException.Code): String = when (code) {
        SeekerConnectException.Code.NO_WALLET_FOUND -> "No Solana wallet found on this phone. Seeker's wallet, Phantom or Solflare all work."
        SeekerConnectException.Code.CANCELLED, SeekerConnectException.Code.AUTHORIZATION_DECLINED, SeekerConnectException.Code.REQUEST_DECLINED ->
            "You cancelled in the wallet. Tap Connect to try again."
        else -> "The wallet didn't finish. Tap Connect to try again."
    }

    /** Called when the Link screen resumes: if the clipboard holds a fresh bot code, link right away. */
    fun offerClipboard(text: String?) {
        val m = text?.let { Regex("NP-[A-Z2-7]{37}").find(it.uppercase()) }?.value ?: return
        if (m == linkCode && (busy || error != null)) return
        linkCode = m; link()
    }

    fun link() = viewModelScope.launch {
        if (busy) return@launch
        val code = linkCode.trim().uppercase()
        if (!code.startsWith("NP-")) { error = "Paste the code that starts with NP- from the bot."; return@launch }
        busy = true; error = null
        try {
            val r = Api.post("/link", JSONObject().put("code", code), store.session)
            when {
                r.ok -> { store.linked = true; linked = true; linkCode = ""; screen = Screen.Home; refresh() }
                r.code == 401 -> { signOut(); error = r.message }
                else -> error = r.message
            }
        } finally { busy = false }
    }

    fun refresh(pull: Boolean = false) {
        viewModelScope.launch {
            if (!Sess.ensure(store)) { error = "Please sign in again."; signOut(); return@launch }   // also swaps in a fresh token when it is close to expiring
            loadWallet(force = pull)
            refreshMe(pull)
            x.loadHoldings()
        }
    }

    private fun refreshMe(pull: Boolean) {
        if (meJob?.isActive == true) return
        meJob = viewModelScope.launch {
            refreshing = pull; meError = null
            launch { loadMarket() }
            launch { loadQuotes(); x.refreshWhy() }
            if (linked) x.loadDev()
            if (linked) {
                val r = Api.get("/me", store.session)
                when {
                    r.ok -> { me = parseMe(r.body); store.lastMe = r.body.toString() }
                    r.code == 401 -> { signOut(); error = r.message }
                    r.code == 409 -> { store.linked = false; linked = false; me = null }
                    else -> meError = r.message
                }
            }
            kotlinx.coroutines.delay(400); refreshing = false
        }
    }

    /** Real on-chain wallet data. The server reads swaps via its own RPC and keeps syncing in the background; we poll while it runs. */
    fun loadWallet(force: Boolean = false) {
        if (walletJob?.isActive == true) return
        walletJob = viewModelScope.launch {
            walletError = null
            var first = true; var tries = 0
            while (true) {
                val r = Api.get("/wallet" + if (force && first) "?refresh=1" else "", store.session)
                first = false
                if (r.code == 401) { signOut(); error = r.message; return@launch }
                if (!r.ok) { walletError = r.message; return@launch }
                val w = parseWallet(r.body); wallet = w; store.lastWallet = r.body.toString()
                if (w.linked != linked) { linked = w.linked; store.linked = w.linked }
                if (w.firstSync && !w.syncing && (w.syncError != null || ++tries > 4)) {
                    wallet = null; walletError = "We couldn't read your wallet right now. Pull down to try again."; return@launch
                }
                if (!w.syncing && !w.firstSync) { x.refreshWhy(); return@launch }
                kotlinx.coroutines.delay(1500)
            }
        }
    }

    /** After a practice sell, TP/SL change or fake buy: reload the practice record right away. */
    fun reloadMe() { meJob?.cancel(); refreshMe(false) }

    fun openLink() { error = null; screen = Screen.Link }
    fun closeLink() { error = null; screen = Screen.Home }

    private suspend fun loadMarket() {
        val r = Api.get("/market")
        if (r.ok) { market = parseMarket(r.body); store.lastMarket = r.body.toString(); marketError = null } else marketError = r.message
    }

    fun setNotify(on: Boolean) {
        notifyOn = on; store.notifyOn = on
        if (on) { store.notified = JSONObject(); store.watchNotified = JSONObject(); MoveWorker.schedule(getApplication()) } else MoveWorker.cancel(getApplication())
    }

    fun chooseThreshold(v: Int) { threshold = v; store.threshold = v }

    fun unlink() = viewModelScope.launch {
        busy = true
        val r = Api.post("/unlink", JSONObject(), store.session)
        // The server revokes the old token on unlink and hands back a fresh one: the old token is cleared from the phone.
        if (r.ok && r.body.has("session")) store.saveSession(r.body.getString("session"), r.body.optLong("expires_at"), r.body.optLong("refresh_after"))
        else if (r.code == 401) { busy = false; signOut(); return@launch }
        store.linked = false; linked = false; store.lastMe = null; me = null; busy = false; x.reset()
    }

    /** [clearWatch] is true only when the user taps Sign out, which also forgets their watched tokens on this phone. */
    fun signOut(clearWatch: Boolean = false) {
        if (clearWatch) { store.clearWatch(); watch = emptyList() }
        quotes = emptyMap(); addOpen = false; x.reset()
        val old = store.session
        if (old != null) kotlinx.coroutines.GlobalScope.launch { Api.post("/signout", JSONObject(), old) }   // server-side revoke, best effort
        viewModelScope.launch { runCatching { seekerConnect.disconnect() } }   // forget the wallet authorization too, like the old build did
        MoveWorker.cancel(getApplication()); store.signOut(); notifyOn = false; store.notifyOn = false
        me = null; wallet = null; linked = false; screen = Screen.Welcome; prefetchChallenge()
    }

    /** Called after a sign-in so the list for that wallet shows up. */
    private fun reloadWatch() { watch = store.watchlist }
}
