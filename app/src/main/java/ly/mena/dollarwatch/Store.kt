package ly.mena.dollarwatch

import android.content.Context

class Store(ctx: Context) {
    private val p = ctx.getSharedPreferences("price", Context.MODE_PRIVATE)

    data class Stats(val avg: Double, val median: Double, val high: Double, val low: Double, val n: Int)

    private fun d(key: String, def: Double) = p.getString(key, null)?.toDoubleOrNull() ?: def
    private fun put(key: String, v: Any) = p.edit().putString(key, v.toString()).apply()

    var last: Double
        get() = d("last", 0.0)
        set(v) = put("last", v)
    var windowHours: Int
        get() = d("win", 168.0).toInt()
        set(v) = put("win", v)
    var risePct: Double
        get() = d("rise", 3.0)
        set(v) = put("rise", v)
    var dropPct: Double
        get() = d("drop", 3.0)
        set(v) = put("drop", v)
    var jumpPct: Double
        get() = d("jump", 2.0)
        set(v) = put("jump", v)
    var alertState: String
        get() = p.getString("state", "none") ?: "none"
        set(v) = put("state", v)
    var simLyd: Double
        get() = d("simLyd", START_LYD)
        set(v) = put("simLyd", v)
    var simUsd: Double
        get() = d("simUsd", 0.0)
        set(v) = put("simUsd", v)
    var simLog: String
        get() = p.getString("simLog", "") ?: ""
        set(v) = put("simLog", v)

    fun history(): List<Pair<Long, Double>> =
        (p.getString("hist", "") ?: "").split(";").mapNotNull {
            val a = it.split(",")
            val t = a.getOrNull(0)?.toLongOrNull()
            val v = a.getOrNull(1)?.toDoubleOrNull()
            if (t != null && v != null) t to v else null
        }

    fun addPrice(v: Double) {
        val h = (history() + (System.currentTimeMillis() to v)).takeLast(6000)
        p.edit().putString("hist", h.joinToString(";") { "${it.first},${it.second}" }).apply()
        last = v
    }

    fun stats(): Stats? {
        val since = System.currentTimeMillis() - windowHours * 3_600_000L
        val s = history().filter { it.first >= since }.map { it.second }.sorted()
        if (s.isEmpty()) return null
        val m = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
        return Stats(s.average(), m, s.last(), s.first(), s.size)
    }

    fun buy(lyd: Double): String {
        if (last <= 0) return "No price yet"
        if (lyd <= 0 || lyd > simLyd) return "Not enough dinars"
        simLyd -= lyd
        simUsd += lyd / last
        log("BUY %.2f USD at %.2f".format(lyd / last, last))
        return "Bought"
    }

    fun sell(usd: Double): String {
        if (last <= 0) return "No price yet"
        if (usd <= 0 || usd > simUsd) return "Not enough dollars"
        simUsd -= usd
        simLyd += usd * last
        log("SELL %.2f USD at %.2f".format(usd, last))
        return "Sold"
    }

    fun resetSim() {
        simLyd = START_LYD
        simUsd = 0.0
        simLog = ""
    }

    private fun log(line: String) {
        simLog = (listOf(line) + simLog.split("|").filter { it.isNotBlank() }).take(10).joinToString("|")
    }

    companion object { const val START_LYD = 10000.0 }
}
