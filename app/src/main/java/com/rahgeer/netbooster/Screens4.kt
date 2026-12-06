package com.rahgeer.netbooster

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.Calendar

@Suppress("DEPRECATION")
private fun hsAccess(c: Context): Boolean {
    val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
}

private fun hsDay(daysAgo: Int): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
    return cal.timeInMillis
}

private fun hsTether(c: Context, start: Long, end: Long): Long {
    var total = 0L
    try {
        val nsm = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val st = nsm.querySummary(ConnectivityManager.TYPE_MOBILE, null, start, end)
        val b = NetworkStats.Bucket()
        while (st.hasNextBucket()) {
            st.getNextBucket(b)
            if (b.uid == NetworkStats.Bucket.UID_TETHERING) total += b.rxBytes + b.txBytes
        }
        st.close()
    } catch (e: Exception) { }
    return total
}

class HotspotPlusActivity : AppCompatActivity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var usage: TextView
    private lateinit var devs: TextView
    private val seen = HashSet<String>()
    private var first = true
    private val loop = object : Runnable {
        override fun run() {
            refresh()
            h.postDelayed(this, 5000)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Hotspot Monitor")
        p.addView(UI.text(this, "Android does not let normal apps block a single device or limit one device's MB/speed, so this app does not pretend to. Below is what is really possible.", 13f, "#E7EDF4"))

        val c1 = UI.card(this)
        c1.addView(UI.text(this, "Hotspot data used", 15f, "#24C9F5", true))
        usage = UI.text(this, "Loading...", 14f)
        c1.addView(usage)
        p.addView(c1)

        p.addView(UI.text(this, "Hotspot data limit (alert only)", 15f, "#24C9F5", true))
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (mb in listOf(0, 500, 1024, 2048, 5120)) {
            val label = when (mb) { 0 -> "Off"; 500 -> "500MB"; else -> "${mb / 1024}GB" }
            val bt = UI.button(this, label, "#0B2A4F")
            bt.textSize = 11f
            bt.setOnClickListener {
                sp.edit().putInt("hs_limit_mb", mb).apply()
                Toast.makeText(this, "Limit: $label", Toast.LENGTH_SHORT).show()
                refresh()
            }
            row.addView(bt, LinearLayout.LayoutParams(0, -2, 1f))
        }
        p.addView(row)

        val c2 = UI.card(this)
        c2.addView(UI.text(this, "Connected devices", 15f, "#24C9F5", true))
        devs = UI.text(this, "", 14f)
        c2.addView(devs)
        c2.addView(UI.text(this, "Per-device MB is not available on Android, so none is shown. The list updates every 5 seconds while this screen is open.", 12f, "#E7EDF4"))
        p.addView(c2)

        val open = UI.button(this, "OPEN HOTSPOT SETTINGS", "#087BCE")
        open.setOnClickListener {
            try {
                startActivity(Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            }
        }
        val acc = UI.button(this, "USAGE ACCESS SETTINGS", "#0B2A4F")
        acc.setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        p.addView(open)
        p.addView(acc)

        p.addView(UI.text(this,
            "To block or limit people, use your phone's own hotspot settings. Look for: Connected devices / Manage devices / Allowed devices (block or allow), Data limit, and Turn off automatically.\n\n" +
                "To stop strangers: use a strong password (WPA2/WPA3), change it often, and turn on Allowed devices only if your phone has it.\n\n" +
                "For per-device speed or MB limits, use your router's settings (QoS / parental control).", 13f, "#E7EDF4"))
    }

    private fun refresh() {
        val sb = StringBuilder()
        var n = 0
        val now = HashSet<String>()
        try {
            File("/proc/net/arp").readLines().drop(1).forEach { line ->
                val f = line.trim().split(Regex("\\s+"))
                if (f.size >= 6 && f[2] != "0x0" && f[3] != "00:00:00:00:00:00") {
                    val isNew = !first && !seen.contains(f[3])
                    now.add(f[3])
                    sb.append("${if (isNew) "🆕 " else ""}${f[0]}   ${f[3]}   (${f[5]})\n")
                    n++
                    if (isNew) Toast.makeText(this, "New device connected: ${f[0]}", Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) { }
        seen.addAll(now)
        first = false
        devs.text = if (n == 0) "No connected devices could be read on this phone." else "Devices seen: $n\n$sb"

        if (!hsAccess(this)) {
            usage.text = "Usage access is needed. Press USAGE ACCESS SETTINGS below, turn on RAHGEER NET BOOSTER, then return."
            return
        }
        Thread {
            val end = System.currentTimeMillis()
            val t = hsTether(this, hsDay(0), end)
            val w = hsTether(this, hsDay(7), end)
            val m = hsTether(this, hsDay(30), end)
            val limMb = getSharedPreferences("rnb", MODE_PRIVATE).getInt("hs_limit_mb", 0)
            var msg = "Today: ${UI.fmt(t)}\nLast 7 days: ${UI.fmt(w)}\nLast 30 days: ${UI.fmt(m)}"
            if (limMb > 0) {
                val pct = t * 100 / (limMb * 1048576L)
                msg += "\n\nToday vs your limit: $pct%"
                if (pct >= 100) msg += "\n⚠ Limit reached. Turn the hotspot off in phone settings."
                else if (pct >= 80) msg += "\n⚠ Close to your limit."
            }
            msg += "\n\n(Total for all connected devices together.)"
            runOnUiThread { usage.text = msg }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        h.post(loop)
    }

    override fun onPause() {
        h.removeCallbacks(loop)
        super.onPause()
    }
}
