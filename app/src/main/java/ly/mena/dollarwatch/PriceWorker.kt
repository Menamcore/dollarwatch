package ly.mena.dollarwatch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.io.IOException
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL

private const val PAGE = "https://dollar-price-qp14.onrender.com/"
// Matches "دولار: 11.53" in the page title
private val PRICE = Regex("""<title>[^<]*?دولار:\s*(\d+(?:\.\d+)?)""")

class PriceWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result = try {
        val price = fetchPrice().toDouble()
        val store = Store(applicationContext)
        val previous = store.last
        store.addPrice(price)

        // Sudden move since the last reading
        if (previous > 0) {
            val change = (price - previous) / previous * 100
            if (kotlin.math.abs(change) >= store.jumpPct) {
                val title = if (change > 0) "Dollar jumped" else "Dollar dropped fast"
                notify(2, title, "$previous → $price LYD")
            }
        }

        val s = store.stats()
        if (s != null && s.n >= 5) {
            val state = when {
                price >= s.median * (1 + store.risePct / 100) -> "high"
                price <= s.median * (1 - store.dropPct / 100) -> "low"
                else -> "none"
            }
            // Only notify when the state changes
            if (state != store.alertState) {
                store.alertState = state
                val med = "%.2f".format(s.median)
                if (state == "high") notify(1, "Dollar is high", "$price vs median $med (sell signal in the simulator)")
                if (state == "low") notify(1, "Dollar is low", "$price vs median $med (buy signal in the simulator)")
            }
        }
        Result.success()
    } catch (e: Exception) {
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    }

    private fun fetchPrice(): BigDecimal {
        val conn = URL(PAGE).openConnection() as HttpURLConnection
        // Generous timeouts: onrender.com apps can be slow to wake up
        conn.connectTimeout = 60_000
        conn.readTimeout = 60_000
        conn.useCaches = false
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode}")
            val html = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val text = PRICE.find(html)?.groupValues?.get(1) ?: throw IOException("Price not found")
            return text.toBigDecimal().also { require(it.signum() > 0) }
        } finally {
            conn.disconnect()
        }
    }

    private fun notify(id: Int, title: String, text: String) {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("alerts", "Price alerts", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val manager = NotificationManagerCompat.from(ctx)
        if (!manager.areNotificationsEnabled()) return
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(ctx, "alerts")
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(id, n)
        } catch (e: SecurityException) {
            // Permission was revoked
        }
    }
}
