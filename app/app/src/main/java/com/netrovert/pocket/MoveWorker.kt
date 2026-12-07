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

/** Every ~15 min: re-price open practice bags (CoinGecko, via our API) and nudge when one moved a lot since the last nudge. */
class MoveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        if (!store.notifyOn || store.session == null) return Result.success()
        val r = Api.get("/me", store.session)
        if (!r.ok) return if (r.code == 0) Result.retry() else Result.success()
        store.lastMe = r.body.toString()
        val me = parseMe(r.body)
        val seen = store.notified; val next = JSONObject(); val th = store.threshold
        var id = 100
        for (p in me.positions) {
            val pct = p.pct ?: continue
            val base = if (seen.has(p.token)) seen.getDouble(p.token) else null
            if (base == null) { next.put(p.token, pct); continue }
            val moved = pct - base
            if (kotlin.math.abs(moved) >= th) {
                notify(applicationContext, id++, "${p.symbol} ${if (moved > 0) "up" else "down"} ${"%.0f".format(kotlin.math.abs(moved))} pts",
                    "Your practice bag is now ${Fmt.pct(pct, 0)} (${Fmt.money(p.value ?: 0.0)}). Live price by CoinGecko.")
                next.put(p.token, pct)
            } else next.put(p.token, base)
        }
        store.notified = next
        return Result.success()
    }

    companion object {
        const val CH = "moves"
        fun channel(ctx: Context) {
            if (Build.VERSION.SDK_INT >= 26) ctx.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CH, "Big moves on your bags", NotificationManager.IMPORTANCE_DEFAULT))
        }
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<MoveWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("moves", ExistingPeriodicWorkPolicy.UPDATE, req)
            WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<MoveWorker>().build())  // set the baseline now
        }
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
