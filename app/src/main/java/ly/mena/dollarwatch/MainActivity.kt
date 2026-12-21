package ly.mena.dollarwatch

import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.*
import androidx.work.*
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private lateinit var store: Store
    private lateinit var alertsTab: LinearLayout
    private lateinit var simTab: LinearLayout
    private lateinit var stats: TextView
    private lateinit var simInfo: TextView
    private lateinit var etWin: EditText
    private lateinit var etRise: EditText
    private lateinit var etDrop: EditText
    private lateinit var etJump: EditText
    private lateinit var etBuy: EditText
    private lateinit var etSell: EditText
    private val online = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED).build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)

        stats = TextView(this).apply { textSize = 18f }
        simInfo = TextView(this).apply { textSize = 18f }
        etWin = field("Hours", store.windowHours.toString())
        etRise = field("%", store.risePct.toString())
        etDrop = field("%", store.dropPct.toString())
        etJump = field("%", store.jumpPct.toString())
        etBuy = field("Dinars to spend (virtual)", "")
        etSell = field("Dollars to sell (virtual)", "")

        alertsTab = column(
            label("Window in hours (24 = day, 168 = week)"), etWin,
            label("Above median by %"), etRise,
            label("Below median by %"), etDrop,
            label("Sudden change since last check %"), etJump,
            button("Save settings") { saveSettings() },
            button("Check price now") { checkNow() },
            stats
        )
        simTab = column(
            simInfo,
            etBuy,
            button("Buy dollars") { toast(store.buy(num(etBuy))); refresh() },
            etSell,
            button("Sell dollars") { toast(store.sell(num(etSell))); refresh() },
            button("Refresh price") { checkNow() },
            button("Reset simulator") { store.resetSim(); refresh() }
        )

        val tabs = LinearLayout(this).apply {
            addView(button("Alerts") { show(false) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("Simulator") { show(true) }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val pages = FrameLayout(this).apply {
            addView(alertsTab)
            addView(simTab)
        }
        val scroll = ScrollView(this).apply { addView(pages) }
        setContentView(column(tabs, scroll).apply { setPadding(32, 120, 32, 32) })
        show(false)

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val periodic = PeriodicWorkRequestBuilder<PriceWorker>(15, TimeUnit.MINUTES)
            .setConstraints(online).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "price-check", ExistingPeriodicWorkPolicy.KEEP, periodic
        )
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun show(sim: Boolean) {
        alertsTab.visibility = if (sim) View.GONE else View.VISIBLE
        simTab.visibility = if (sim) View.VISIBLE else View.GONE
        refresh()
    }

    private fun saveSettings() {
        store.windowHours = etWin.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 168
        store.risePct = etRise.text.toString().toDoubleOrNull() ?: 3.0
        store.dropPct = etDrop.text.toString().toDoubleOrNull() ?: 3.0
        store.jumpPct = etJump.text.toString().toDoubleOrNull() ?: 2.0
        store.alertState = "none"
        toast("Saved")
        refresh()
    }

    private fun checkNow() {
        val once = OneTimeWorkRequestBuilder<PriceWorker>().setConstraints(online).build()
        WorkManager.getInstance(this).enqueue(once)
        toast("Checking…")
        // The site can be slow to wake, so refresh twice
        stats.postDelayed({ refresh() }, 6_000)
        stats.postDelayed({ refresh() }, 30_000)
    }

    private fun f(v: Double) = "%.2f".format(v)

    private fun refresh() {
        val s = store.stats()
        stats.text = if (s == null) "No readings yet. Tap Check price now."
        else "Now: ${f(store.last)}\nMedian: ${f(s.median)}\nAverage: ${f(s.avg)}\n" +
            "High: ${f(s.high)}\nLow: ${f(s.low)}\nReadings in window: ${s.n}"

        val trades = store.simLog.split("|").filter { it.isNotBlank() }.joinToString("\n")
        val value = store.simLyd + store.simUsd * store.last
        val total = if (store.last > 0 || store.simUsd == 0.0)
            "Total: ${f(value)} LYD\nProfit: ${f(value - Store.START_LYD)} LYD" else ""
        simInfo.text = "Price now: ${f(store.last)}\nDinars: ${f(store.simLyd)}\n" +
            "Dollars: ${f(store.simUsd)}\n$total\n\nRecent trades:\n$trades"
    }

    private fun num(e: EditText) = e.text.toString().toDoubleOrNull() ?: 0.0
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    private fun label(t: String) = TextView(this).apply { text = t }

    private fun button(t: String, action: () -> Unit) = Button(this).apply {
        text = t
        setOnClickListener { action() }
    }

    private fun field(hint: String, value: String) = EditText(this).apply {
        this.hint = hint
        setText(value)
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it) }
    }
}
