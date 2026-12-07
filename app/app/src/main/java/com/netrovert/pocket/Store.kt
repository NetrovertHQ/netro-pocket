package com.netrovert.pocket

import android.content.Context
import org.json.JSONObject

/** Small on-device store. Holds the server session (not a wallet key: the app never sees keys). */
class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("pocket", Context.MODE_PRIVATE)

    var session: String?
        get() = p.getString("session", null)
        set(v) = p.edit().putString("session", v).apply()
    var wallet: String?
        get() = p.getString("wallet", null)
        set(v) = p.edit().putString("wallet", v).apply()
    var linked: Boolean
        get() = p.getBoolean("linked", false)
        set(v) = p.edit().putBoolean("linked", v).apply()
    var mwaToken: String?
        get() = p.getString("mwa_token", null)
        set(v) = p.edit().putString("mwa_token", v).apply()
    var lastMe: String?
        get() = p.getString("last_me", null)
        set(v) = p.edit().putString("last_me", v).apply()
    var lastWallet: String?
        get() = p.getString("last_wallet", null)
        set(v) = p.edit().putString("last_wallet", v).apply()
    var lastMarket: String?
        get() = p.getString("last_market", null)
        set(v) = p.edit().putString("last_market", v).apply()
    var notifyOn: Boolean
        get() = p.getBoolean("notify_on", false)
        set(v) = p.edit().putBoolean("notify_on", v).apply()
    var threshold: Int
        get() = p.getInt("threshold", 25)
        set(v) = p.edit().putInt("threshold", v).apply()
    var theme: String
        get() = p.getString("theme", "system") ?: "system"
        set(v) = p.edit().putString("theme", v).apply()
    var notified: JSONObject
        get() = runCatching { JSONObject(p.getString("notified", "{}")!!) }.getOrDefault(JSONObject())
        set(v) = p.edit().putString("notified", v.toString()).apply()

    fun signOut() {
        p.edit().remove("session").remove("wallet").remove("linked").remove("mwa_token").remove("last_me").remove("last_wallet").remove("notified").apply()
    }
}
