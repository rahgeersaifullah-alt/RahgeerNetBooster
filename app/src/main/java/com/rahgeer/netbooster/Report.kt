package com.rahgeer.netbooster

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun arDay(daysAgo: Int): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
    return cal.timeInMillis
}

private fun arBytes(c: Context, uid: Int, type: Int, s: Long, e: Long): Long {
    var t = 0L
    try {
        val nsm = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val st = nsm.queryDetailsForUid(type, null, s, e, uid)
        val b = NetworkStats.Bucket()
        while (st.hasNextBucket()) {
            st.getNextBucket(b)
            t += b.rxBytes + b.txBytes
        }
        st.close()
    } catch (ex: Exception) { }
    return t
}

class AppReportActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        showList()
    }

    private fun showList() {
        val p = UI.page(this, "App Report")
        if (!Perm.granted(this, "usage")) {
            p.addView(UI.text(this, "Usage access is needed. Press the button, turn on RAHGEER NET BOOSTER, then return.", 14f))
            val g = UI.button(this, "GRANT USAGE ACCESS", "#087BCE")
            g.setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            p.addView(g)
            return
        }
        val info = UI.text(this, "Loading...", 13f, "#E7EDF4")
        p.addView(info)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        p.addView(list)
        Thread {
            val map = HashMap<Int, Long>()
            val start = arDay(6)
            val end = System.currentTimeMillis()
            val nsm = getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            for (type in listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
                try {
                    val st = nsm.querySummary(type, null, start, end)
                    val b = NetworkStats.Bucket()
                    while (st.hasNextBucket()) {
                        st.getNextBucket(b)
                        map[b.uid] = (map[b.uid] ?: 0L) + b.rxBytes + b.txBytes
                    }
                    st.close()
                } catch (e: Exception) { }
            }
            val rows = map.entries.filter { it.value > 0 }.sortedByDescending { it.value }.take(30)
            val pm = packageManager
            runOnUiThread {
                info.text = "Tap an app to see its last 7 days (Android system statistics)."
                for ((uid, total) in rows) {
                    val pkg = pm.getPackagesForUid(uid)?.firstOrNull()
                    var name = pkg ?: "System ID $uid"
                    try {
                        if (pkg != null) name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                    } catch (e: Exception) { }
                    val card = UI.card(this)
                    card.addView(UI.text(this, name, 15f, "#24C9F5", true))
                    card.addView(UI.text(this, "7 days: ${UI.fmt(total)}", 13f))
                    card.setOnClickListener { showDetail(uid, name) }
                    list.addView(card)
                }
            }
        }.start()
    }

    private fun showDetail(uid: Int, name: String) {
        val p = UI.page(this, name)
        val back = UI.button(this, "BACK TO LIST", "#0B2A4F")
        back.setOnClickListener { showList() }
        p.addView(back)
        val info = UI.text(this, "Loading...", 13f, "#E7EDF4")
        p.addView(info)
        Thread {
            val now = System.currentTimeMillis()
            val df = SimpleDateFormat("EEE dd MMM", Locale.getDefault())
            val rows = ArrayList<Triple<String, Long, Long>>()
            for (i in 6 downTo 0) {
                val s = arDay(i)
                val e = if (i == 0) now else arDay(i - 1)
                rows.add(Triple(df.format(Date(s)),
                    arBytes(this, uid, ConnectivityManager.TYPE_WIFI, s, e),
                    arBytes(this, uid, ConnectivityManager.TYPE_MOBILE, s, e)))
            }
            val max = rows.maxOf { it.second + it.third }.coerceAtLeast(1L)
            val tw = rows.sumOf { it.second }
            val tm = rows.sumOf { it.third }
            runOnUiThread {
                info.text = "Total ${UI.fmt(tw + tm)}   Wi-Fi ${UI.fmt(tw)}   Mobile ${UI.fmt(tm)}"
                for (r in rows) {
                    p.addView(UI.text(this, "${r.first}: Wi-Fi ${UI.fmt(r.second)} • Mobile ${UI.fmt(r.third)}", 12f))
                    val bar = View(this)
                    bar.background = UI.bg(this, "#24C9F5", "#24C9F5")
                    val w = (UI.dp(this, 260) * (r.second + r.third) / max).toInt().coerceAtLeast(UI.dp(this, 2))
                    p.addView(bar, LinearLayout.LayoutParams(w, UI.dp(this, 10)))
                }
            }
        }.start()
    }
}

class BoostTile : TileService() {
    override fun onStartListening() {
        refresh()
    }

    override fun onClick() {
        val on = getSharedPreferences("rnb", Context.MODE_PRIVATE).getBoolean("boost_on", false)
        try {
            if (on) {
                startService(Intent(this, BoosterService::class.java).setAction("STOP"))
            } else {
                ContextCompat.startForegroundService(this, Intent(this, BoosterService::class.java))
            }
        } catch (e: Exception) { }
        Handler(Looper.getMainLooper()).postDelayed({ refresh() }, 700)
    }

    private fun refresh() {
        val t = qsTile ?: return
        val on = getSharedPreferences("rnb", Context.MODE_PRIVATE).getBoolean("boost_on", false)
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Net Booster"
        t.updateTile()
    }
}
