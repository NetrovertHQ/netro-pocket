package com.netrovert.pocket

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Every ~15 min: re-price open bags and watched tokens (CoinGecko, via our API) and nudge when one moved a lot since the last nudge. */
class MoveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        if (!store.notifyOn || store.session == null) return Result.success()
        if (!Sess.ensure(store)) { store.signOut(); return Result.success() }
        data class Bag(val key: String, val symbol: String, val pct: Double, val value: Double, val practice: Boolean)
        val bags = mutableListOf<Bag>(); val bagMints = HashSet<String>()
        val rw = Api.get("/wallet", store.session)
        if (rw.code == 0) return Result.retry()
        if (rw.ok) { store.lastWallet = rw.body.toString(); parseWallet(rw.body).open.forEach { b -> bagMints += b.mint; if (b.pct != null) bags += Bag("w:" + b.mint, b.symbol, b.pct, b.value ?: 0.0, false) } }
        if (store.linked) {
            val r = Api.get("/me", store.session)
            if (r.ok) { store.lastMe = r.body.toString(); parseMe(r.body).positions.forEach { p -> bagMints += p.token; if (p.pct != null) bags += Bag("p:" + p.token, p.symbol, p.pct, p.value ?: 0.0, true) } }
        }
        val seen = store.notified; val next = JSONObject(); val th = store.threshold
        var id = 100
        for (p in bags) {
            val pct = p.pct
            val base = if (seen.has(p.key)) seen.getDouble(p.key) else null
            if (base == null) { next.put(p.key, pct); continue }
            val moved = pct - base
            if (kotlin.math.abs(moved) >= th) {
                notify(applicationContext, id++, "${p.symbol} ${if (moved > 0) "up" else "down"} ${"%.0f".format(kotlin.math.abs(moved))} pts",
                    "Your ${if (p.practice) "practice " else ""}bag is now ${Fmt.pct(pct, 0)} (${Fmt.money(p.value)}). Live price by CoinGecko.")
                next.put(p.key, pct)
            } else next.put(p.key, base)
        }
        store.notified = next

        // Watched tokens ("Your tokens"): same 15-minute check, same switch and size. A failure here never costs the bag alerts above.
        val watch = store.watchlist
        if (watch.isEmpty()) { store.watchNotified = JSONObject() }
        else {
            val r = Api.get("/tokens?mints=" + watch.joinToString(",") { it.mint }, store.session)
            if (r.ok) {
                val round = Watch.evaluate(watch.map { it.mint }, parseTokens(r.body).quotes, store.watchNotified, th, bagMints)
                var wid = 1000
                for (a in round.alerts) notify(applicationContext, wid++, "${a.symbol} ${if (a.pct > 0) "up" else "down"} ${"%.0f".format(kotlin.math.abs(a.pct))}%",
                    "${if (a.pct > 0) "Up" else "Down"} ${"%.0f".format(kotlin.math.abs(a.pct))}% since your last alert. Now ${Fmt.price(a.price)}. Live price by CoinGecko.")
                store.watchNotified = round.next
            }
        }
        return Result.success()
    }

    companion object {
        const val CH = "moves"
        fun channel(ctx: Context) {
            if (Build.VERSION.SDK_INT >= 26) ctx.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CH, "Big moves on your bags and tokens", NotificationManager.IMPORTANCE_DEFAULT))
        }
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<MoveWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("moves", ExistingPeriodicWorkPolicy.UPDATE, req)
            WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<MoveWorker>().build())  // set the baseline now
        }
        /** One immediate run (sets baselines for newly added tokens). Only when alerts are on. */
        fun runOnce(ctx: Context) { WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<MoveWorker>().build()) }
        fun cancel(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork("moves")
        fun notify(ctx: Context, id: Int, title: String, text: String) {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat).setContentTitle(title).setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setColor(0xFFE47223.toInt()).setContentIntent(pi).setAutoCancel(true).build()
            NotificationManagerCompat.from(ctx).notify(id, n)
        }
    }
}
