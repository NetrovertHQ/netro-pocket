package com.netrovert.pocket

import android.content.Context
import org.json.JSONObject

/**
 * Small on-device store. The server session, the wallet-adapter token and cached account data are encrypted with a Keystore key (see Vault);
 * if sealing is ever impossible they are kept in memory only for this run, never written in plain text.
 * The app never sees a wallet key.
 */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("pocket", Context.MODE_PRIVATE)
    private val mem = HashMap<String, String?>()

    init {  // 1.1.x stored these in plain text. Drop them: the server no longer accepts those sessions anyway.
        p.edit().remove("session").remove("mwa_token").remove("last_me").remove("last_wallet").apply()
    }

    private fun getSecret(name: String): String? =
        if (mem.containsKey(name)) mem[name]
        else Vault.open(p.getString("enc_$name", null)).also { if (it == null) p.edit().remove("enc_$name").apply() else mem[name] = it }

    private fun putSecret(name: String, v: String?) {
        mem[name] = v
        if (v == null) { p.edit().remove("enc_$name").apply(); return }
        val s = Vault.seal(v)
        if (s != null) p.edit().putString("enc_$name", s).apply() else p.edit().remove("enc_$name").apply()
    }

    var session: String?
        get() = getSecret("session")
        set(v) = putSecret("session", v)
    /** Epoch seconds. Not secret. refreshAfter is when the app should swap the token for a fresh one. */
    var sessionExp: Long
        get() = p.getLong("session_exp", 0L)
        set(v) = p.edit().putLong("session_exp", v).apply()
    var refreshAfter: Long
        get() = p.getLong("refresh_after", 0L)
        set(v) = p.edit().putLong("refresh_after", v).apply()
    fun saveSession(token: String, expiresAt: Long, refreshAfter: Long) { session = token; sessionExp = expiresAt; this.refreshAfter = refreshAfter }

    var wallet: String?
        get() = p.getString("wallet", null)
        set(v) = p.edit().putString("wallet", v).apply()
    var linked: Boolean
        get() = p.getBoolean("linked", false)
        set(v) = p.edit().putBoolean("linked", v).apply()
    var mwaToken: String?
        get() = getSecret("mwa")
        set(v) = putSecret("mwa", v)
    var lastMe: String?
        get() = getSecret("me")
        set(v) = putSecret("me", v)
    var lastWallet: String?
        get() = getSecret("wallet_data")
        set(v) = putSecret("wallet_data", v)
    var lastMarket: String?
        get() = p.getString("last_market", null)
        set(v) = p.edit().putString("last_market", v).apply()
    var notifyOn: Boolean
        get() = p.getBoolean("notify_on", false)
        set(v) = p.edit().putBoolean("notify_on", v).apply()
    var threshold: Int
        get() = p.getInt("threshold", 25)
        set(v) = p.edit().putInt("threshold", v).apply()
    /** Watched tokens ("Your tokens"), kept per wallet on this phone. Public mint addresses only, nothing secret. */
    private fun watchKey() = "watch_" + (wallet ?: "none")
    var watchlist: List<Watched>
        get() = runCatching {
            val a = org.json.JSONArray(p.getString(watchKey(), "[]")!!)
            (0 until a.length()).map { a.getJSONObject(it) }.map { Watched(it.getString("m"), it.optString("s", "?")) }
        }.getOrDefault(emptyList())
        set(v) = p.edit().putString(watchKey(), org.json.JSONArray().also { a -> v.forEach { a.put(JSONObject().put("m", it.mint).put("s", it.symbol)) } }.toString()).apply()
    /** Price at the last alert (or first sighting) per watched mint. */
    var watchNotified: JSONObject
        get() = runCatching { JSONObject(p.getString("notified_w", "{}")!!) }.getOrDefault(JSONObject())
        set(v) = p.edit().putString("notified_w", v.toString()).apply()
    fun clearWatch() { p.edit().remove(watchKey()).remove("notified_w").apply() }

    var theme: String
        get() = p.getString("theme", "system") ?: "system"
        set(v) = p.edit().putString("theme", v).apply()
    var notified: JSONObject
        get() = runCatching { JSONObject(p.getString("notified", "{}")!!) }.getOrDefault(JSONObject())
        set(v) = p.edit().putString("notified", v.toString()).apply()

    /** Wipes every secret and cached account value (keeps theme, nudge preferences and each wallet's watched tokens). */
    fun signOut() {
        mem.clear()
        p.edit().remove("enc_session").remove("enc_mwa").remove("enc_me").remove("enc_wallet_data").remove("session_exp").remove("refresh_after")
            .remove("wallet").remove("linked").remove("last_me").remove("last_wallet").remove("notified").remove("notified_w").apply()
    }
}
