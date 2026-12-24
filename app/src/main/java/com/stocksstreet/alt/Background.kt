package com.stocksstreet.alt

import android.Manifest
import android.annotation.SuppressLint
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
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZonedDateTime
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

object Notifier {
    const val CHANNEL = "alt_updates"

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, "Price alerts and daily update", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
        }
    }

    fun canPost(ctx: Context): Boolean {
        if (!NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return true
    }

    @SuppressLint("MissingPermission")
    fun post(ctx: Context, id: Int, title: String, text: String) {
        if (!canPost(ctx)) return
        ensureChannel(ctx)
        val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_alt)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) {
            // permission revoked meanwhile
        }
    }
}

object Alerts {
    /** Fires a notification when a price crosses an alert level (once per crossing). Returns updated flags. */
    fun check(ctx: Context, list: List<Ipo>): List<Ipo> = list.map { i ->
        val c = i.cmp
        if (!i.isListed || c == null) {
            i
        } else {
            var fa = i.firedAbove
            var fb = i.firedBelow
            val a = i.alertAbove
            val b = i.alertBelow
            if (a != null) {
                if (c >= a) {
                    if (!fa) {
                        Notifier.post(ctx, i.id.hashCode(), "${i.name} is above your alert",
                            "Now ${Fmt.price(c)} (alert: above ${Fmt.price(a)}). Gain vs IPO price: ${Fmt.pct(i.cmpGain)}")
                        fa = true
                    }
                } else fa = false
            } else fa = false
            if (b != null) {
                if (c <= b) {
                    if (!fb) {
                        Notifier.post(ctx, i.id.hashCode() + 1, "${i.name} is below your alert",
                            "Now ${Fmt.price(c)} (alert: below ${Fmt.price(b)}). Gain vs IPO price: ${Fmt.pct(i.cmpGain)}")
                        fb = true
                    }
                } else fb = false
            } else fb = false
            if (fa == i.firedAbove && fb == i.firedBelow) i else i.copy(firedAbove = fa, firedBelow = fb)
        }
    }
}

object Refresher {
    /**
     * Refreshes prices of listed IPOs and checks whether not-yet-listed IPOs have started trading.
     * Listed IPOs are fetched 20 per request; whatever a batch misses is fetched one by one.
     */
    suspend fun run(list: List<Ipo>, onProgress: (Int, Int) -> Unit = { _, _ -> }): Map<String, Ipo> {
        val results = ConcurrentHashMap<String, Ipo>()
        val done = AtomicInteger(0)
        val sem = Semaphore(4)
        val batchable = list.filter { it.isListed && it.symbol.isNotBlank() }
        if (batchable.size > 1) coroutineScope {
            batchable.chunked(Yahoo.BATCH).map { part ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val got = Quotes.refreshBatch(part)
                        results.putAll(got)
                        onProgress(done.addAndGet(got.size), list.size)
                    }
                }
            }.awaitAll()
        }
        val rest = list.filter { !results.containsKey(it.id) }
        coroutineScope {
            rest.map { t ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val r = if (t.isListed) Quotes.refresh(t) else Quotes.detectListing(t)
                        if (r != null) results[t.id] = r
                        onProgress(done.incrementAndGet(), list.size)
                    }
                }
            }.awaitAll()
        }
        return results
    }

    fun merge(list: List<Ipo>, res: Map<String, Ipo>): List<Ipo> = list.map { cur ->
        val r = res[cur.id]
        if (r == null) cur else cur.copy(
            cmp = r.cmp, cmpDate = r.cmpDate, symbol = r.symbol, autoSymbol = r.autoSymbol,
            listingDate = r.listingDate, listingPrice = r.listingPrice, autoListed = r.autoListed,
            dayPct = r.dayPct
        )
    }
}

class DailyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        return try {
            val now = ZonedDateTime.now(IST)
            if (now.dayOfWeek == DayOfWeek.SATURDAY || now.dayOfWeek == DayOfWeek.SUNDAY) return Result.success()
            val store = IpoStore(applicationContext)
            val base = store.load()
            val res = Refresher.run(base)
            // Read the file again: the user may have edited something while prices were loading.
            var list = Refresher.merge(store.load(), res)
            list = Alerts.check(applicationContext, list)
            store.save(list)
            if (res.isNotEmpty()) store.lastRefresh = System.currentTimeMillis()

            // Summary only if at least one price is dated today (i.e. not a market holiday).
            val today = now.toLocalDate().toString()
            val listed = list.filter { it.isListed && it.cmpGain != null }
            if (listed.any { it.cmpDate == today }) {
                val best = listed.maxByOrNull { it.cmpGain ?: -9.0 }
                val worst = listed.minByOrNull { it.cmpGain ?: 9.0 }
                val inProfit = listed.count { (it.cmpGain ?: 0.0) > 0 }
                val newly = res.values.count { it.autoListed }
                val text = buildString {
                    if (best != null) append("Top: ${best.name} ${Fmt.pct(best.cmpGain)}. ")
                    if (worst != null) append("Weakest: ${worst.name} ${Fmt.pct(worst.cmpGain)}. ")
                    append("$inProfit of ${listed.size} are above their IPO price.")
                    if (newly > 0) append(" $newly IPO(s) detected as listed.")
                }
                Notifier.post(applicationContext, 7001, "Closing prices updated", text)
            }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}

/** True while the app is on screen; it then checks alerts itself every minute. */
object AppState {
    @Volatile var visible = false
}

/** Checks stocks that have a price alert, about every 15 minutes in market hours, while the app is closed. */
class AlertWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (AppState.visible || !alertHoursNow()) return Result.success()
        return try {
            val store = IpoStore(applicationContext)
            val targets = store.load().filter { it.isListed && it.hasAlert }
            if (targets.isEmpty()) return Result.success()
            val res = Refresher.run(targets)
            // If the app was opened meanwhile, it checks alerts itself and owns the saved data.
            if (res.isEmpty() || AppState.visible) return Result.success()
            val list = Refresher.merge(store.load(), res)
            store.save(Alerts.check(applicationContext, list))
            Result.success()
        } catch (e: Exception) {
            Result.success()   // the next run is only 15 minutes away
        }
    }
}

object Scheduler {
    private const val NAME = "alt_daily_update"
    private const val ALERTS = "alt_price_alerts"

    /** Background alert checks run only while at least one stock has an alert. 15 minutes is Android's minimum. */
    fun applyAlerts(ctx: Context, needed: Boolean) {
        val wm = WorkManager.getInstance(ctx)
        if (!needed) {
            wm.cancelUniqueWork(ALERTS)
            return
        }
        val req = PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(ALERTS, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /** Runs about 4:45 pm IST every day (weekends are skipped inside the worker). */
    fun apply(ctx: Context, enabled: Boolean, keepExisting: Boolean = false) {
        val wm = WorkManager.getInstance(ctx)
        if (!enabled) {
            wm.cancelUniqueWork(NAME)
            return
        }
        val now = ZonedDateTime.now(IST)
        var next = now.toLocalDate().atTime(16, 45).atZone(IST)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val delay = Duration.between(now, next).toMillis()
        val req = PeriodicWorkRequestBuilder<DailyWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        wm.enqueueUniquePeriodicWork(
            NAME,
            if (keepExisting) ExistingPeriodicWorkPolicy.KEEP else ExistingPeriodicWorkPolicy.UPDATE,
            req
        )
    }
}
