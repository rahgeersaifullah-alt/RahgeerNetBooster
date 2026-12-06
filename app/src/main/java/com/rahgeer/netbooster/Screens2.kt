package com.rahgeer.netbooster

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.Calendar

@Suppress("DEPRECATION")
private fun hasUsageAccess(c: Context): Boolean {
    val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
}

private fun dayStart(daysAgo: Int): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
    return cal.timeInMillis
}

private fun deviceBytes(c: Context, type: Int, s: Long, e: Long): Long {
    return try {
        val nsm = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val b = nsm.querySummaryForDevice(type, null, s, e)
        b.rxBytes + b.txBytes
    } catch (ex: Exception) {
        0L
    }
}

private fun needAccess(a: AppCompatActivity, p: LinearLayout) {
    p.addView(UI.text(a, "Usage access is needed to read data usage. Press the button, find RAHGEER NET BOOSTER in the list and turn it on. Then come back.", 14f))
    val b = UI.button(a, "GRANT USAGE ACCESS", "#087BCE")
    b.setOnClickListener { a.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
    p.addView(b)
}

private fun sysDnsMs(): Double {
    val t = System.nanoTime()
    try { InetAddress.getByName("r${System.nanoTime()}.example.com") } catch (e: Exception) { }
    return (System.nanoTime() - t) / 1e6
}

private fun dnsMs2(server: String): Double? = try {
    val bo = ByteArrayOutputStream()
    bo.write(byteArrayOf(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
    for (part in listOf("example", "com")) {
        bo.write(part.length)
        bo.write(part.toByteArray())
    }
    bo.write(byteArrayOf(0, 0, 1, 0, 1))
    val data = bo.toByteArray()
    val s = DatagramSocket()
    s.soTimeout = 3000
    val addr = InetAddress.getByName(server)
    val t = System.nanoTime()
    s.send(DatagramPacket(data, data.size, addr, 53))
    val r = DatagramPacket(ByteArray(512), 512)
    s.receive(r)
    s.close()
    (System.nanoTime() - t) / 1e6
} catch (e: Exception) {
    null
}

class AppsUsageActivity : AppCompatActivity() {
    private var days = 7

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val p = UI.page(this, "Apps Data Usage")
        if (!hasUsageAccess(this)) {
            needAccess(this, p)
            return
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((label, d) in listOf("Today" to 0, "7 days" to 7, "30 days" to 30)) {
            val b = UI.button(this, label, if (d == days) "#087BCE" else "#0B2A4F")
            b.setOnClickListener { days = d; build() }
            row.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        p.addView(row)
        val info = UI.text(this, "Loading...", 13f, "#E7EDF4")
        p.addView(info)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        p.addView(list)
        Thread {
            val map = HashMap<Int, LongArray>()
            val start = dayStart(days)
            val end = System.currentTimeMillis()
            val nsm = getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            fun add(type: Int, off: Int) {
                try {
                    val st = nsm.querySummary(type, null, start, end)
                    val b = NetworkStats.Bucket()
                    while (st.hasNextBucket()) {
                        st.getNextBucket(b)
                        val a = map.getOrPut(b.uid) { LongArray(4) }
                        a[off] += b.rxBytes
                        a[off + 1] += b.txBytes
                    }
                    st.close()
                } catch (e: Exception) { }
            }
            add(ConnectivityManager.TYPE_WIFI, 0)
            add(ConnectivityManager.TYPE_MOBILE, 2)
            val pm = packageManager
            val rows = map.entries.sortedByDescending { it.value.sum() }.take(60)
            runOnUiThread {
                info.text = "Top apps by data (Android system statistics). Apps that share a system ID are grouped."
                for ((uid, v) in rows) {
                    val pkgs = pm.getPackagesForUid(uid)
                    var name = pkgs?.firstOrNull() ?: "System ID $uid"
                    try {
                        if (pkgs != null && pkgs.isNotEmpty()) name = pm.getApplicationLabel(pm.getApplicationInfo(pkgs[0], 0)).toString()
                    } catch (e: Exception) { }
                    val card = UI.card(this)
                    card.addView(UI.text(this, name, 15f, "#24C9F5", true))
                    card.addView(UI.text(this, "Total ${UI.fmt(v.sum())}\n⬇ ${UI.fmt(v[0] + v[2])}   ⬆ ${UI.fmt(v[1] + v[3])}\nWi-Fi ${UI.fmt(v[0] + v[1])} • Mobile ${UI.fmt(v[2] + v[3])}", 13f))
                    list.addView(card)
                }
            }
        }.start()
    }
}

class HotspotActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Hotspot Monitor")
        p.addView(UI.text(this, "Android does not let normal apps read the full list of hotspot clients or each device's data use, so this app does not invent them. Below are devices this phone can currently see (works on some phones only).", 13f, "#E7EDF4"))
        val sb = StringBuilder()
        var n = 0
        try {
            File("/proc/net/arp").readLines().drop(1).forEach { line ->
                val f = line.trim().split(Regex("\\s+"))
                if (f.size >= 6 && f[2] != "0x0") {
                    sb.append("${f[0]}   ${f[3]}   (${f[5]})\n")
                    n++
                }
            }
        } catch (e: Exception) { }
        p.addView(UI.text(this, if (n == 0) "No connected devices could be read on this phone." else "Devices seen: $n\n$sb", 15f))
        p.addView(UI.text(this, "To manage devices: open your phone's hotspot settings, set a strong password and check the connected-devices list there.", 13f, "#E7EDF4"))
        val bt = UI.button(this, "OPEN NETWORK SETTINGS", "#087BCE")
        bt.setOnClickListener { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        p.addView(bt)
    }
}

class MobileActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun build() {
        val p = UI.page(this, "Mobile Network")
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        val sb = StringBuilder()
        sb.append("Operator: ${tm.networkOperatorName.ifEmpty { "Unknown" }}\n")
        sb.append("SIM: ${tm.simOperatorName.ifEmpty { "Unknown" }}\n")
        sb.append("Mobile data in use: ${if (UI.netType(this) == "Mobile data") "Yes" else "No"}\n")
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            val gen = try {
                when (tm.networkType) {
                    1, 2, 4, 7, 11 -> "2G"
                    3, 5, 6, 8, 9, 10, 12, 14, 15 -> "3G"
                    13 -> "4G (LTE)"
                    20 -> "5G"
                    else -> "Unknown"
                }
            } catch (e: Exception) {
                "Unknown"
            }
            sb.append("Network type: $gen\n")
        }
        if (Build.VERSION.SDK_INT >= 28) {
            try { sb.append("Signal level: ${tm.signalStrength?.level}/4\n") } catch (e: Exception) { }
        }
        p.addView(UI.text(this, sb.toString(), 18f))
        if (!granted) {
            p.addView(UI.text(this, "Allow phone-state permission to see 2G/3G/4G/5G type. The app only reads the network type.", 13f, "#E7EDF4"))
            val bt = UI.button(this, "ALLOW PERMISSION", "#087BCE")
            bt.setOnClickListener {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_PHONE_STATE), 1)
            }
            p.addView(bt)
        }
    }
}

class ReportsActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val p = UI.page(this, "Data Reports")
        if (!hasUsageAccess(this)) {
            needAccess(this, p)
            return
        }
        val status = UI.text(this, "Loading...", 13f, "#E7EDF4")
        p.addView(status)
        Thread {
            val rows = ArrayList<Triple<String, Long, Long>>()
            val df = java.text.SimpleDateFormat("EEE dd MMM", java.util.Locale.getDefault())
            for (i in 6 downTo 0) {
                val s = dayStart(i)
                val e = if (i == 0) System.currentTimeMillis() else dayStart(i - 1)
                rows.add(Triple(df.format(java.util.Date(s)),
                    deviceBytes(this, ConnectivityManager.TYPE_WIFI, s, e),
                    deviceBytes(this, ConnectivityManager.TYPE_MOBILE, s, e)))
            }
            val max = rows.maxOf { it.second + it.third }.coerceAtLeast(1L)
            runOnUiThread {
                status.text = "Last 7 days (Android system statistics)"
                val csv = StringBuilder("date,wifi_bytes,mobile_bytes\n")
                for (r in rows) {
                    csv.append("${r.first},${r.second},${r.third}\n")
                    p.addView(UI.text(this, "${r.first}: Wi-Fi ${UI.fmt(r.second)} • Mobile ${UI.fmt(r.third)}", 12f))
                    val bar = View(this)
                    bar.background = UI.bg(this, "#24C9F5", "#24C9F5")
                    val w = (UI.dp(this, 260) * (r.second + r.third) / max).toInt().coerceAtLeast(UI.dp(this, 2))
                    p.addView(bar, LinearLayout.LayoutParams(w, UI.dp(this, 10)))
                }
                val bt = UI.button(this, "EXPORT / SHARE AS CSV", "#087BCE")
                bt.setOnClickListener {
                    val i = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, csv.toString())
                    }
                    startActivity(Intent.createChooser(i, "Export CSV"))
                }
                p.addView(bt)
            }
        }.start()
    }
}

class SettingsActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val p = UI.page(this, "Settings")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val limit = sp.getInt("limit_gb", 0)
        p.addView(UI.text(this, "Monthly mobile data limit: ${if (limit == 0) "not set" else "$limit GB"}", 16f))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (g in listOf(0, 1, 2, 5, 10)) {
            val b = UI.button(this, if (g == 0) "Off" else "$g GB", if (g == limit) "#087BCE" else "#0B2A4F")
            b.setOnClickListener { sp.edit().putInt("limit_gb", g).apply(); build() }
            row.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        p.addView(row)
        if (limit > 0 && hasUsageAccess(this)) {
            val cal = Calendar.getInstance()
            cal.set(Calendar.DAY_OF_MONTH, 1)
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            val used = deviceBytes(this, ConnectivityManager.TYPE_MOBILE, cal.timeInMillis, System.currentTimeMillis())
            val pct = used * 100 / (limit * 1073741824L)
            p.addView(UI.text(this, "Used this month: ${UI.fmt(used)} ($pct%)", 15f, "#24C9F5", true))
            if (pct >= 80) p.addView(UI.text(this, "Warning: you are close to your limit.", 15f, "#FFB020", true))
        }
        val b1 = UI.button(this, "USAGE ACCESS SETTINGS", "#087BCE")
        b1.setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        val b2 = UI.button(this, "APP PERMISSIONS", "#0B2A4F")
        b2.setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        p.addView(b1)
        p.addView(b2)
        p.addView(UI.text(this, "Urdu language and light/dark theme: coming in the next stage.", 13f, "#E7EDF4"))
    }
}

class SmartOptimizeActivity : AppCompatActivity() {
    private lateinit var out: TextView
    private var before: Double? = null
    private var host: String? = null

    private fun avgDns(): Double = (1..4).map { sysDnsMs() }.average()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Smart Optimize")
        out = UI.text(this, "Step 1: press ANALYZE. It checks your connection and tests 3 DNS providers.", 14f)
        val go = UI.button(this, "1. ANALYZE MY INTERNET", "#1BAA4B")
        val copy = UI.button(this, "2. COPY BEST DNS NAME", "#087BCE")
        val set = UI.button(this, "3. OPEN SETTINGS", "#0B2A4F")
        val re = UI.button(this, "4. RE-TEST AFTER CHANGE", "#0B2A4F")
        p.addView(go)
        p.addView(out)
        p.addView(copy)
        p.addView(set)
        p.addView(re)
        p.addView(UI.text(this, "After step 2, in Settings search for Private DNS, choose Private DNS provider hostname, paste the name and Save. Then come back and press step 4.\n\nA faster DNS can make sites and apps start loading sooner. It cannot raise your ISP speed.", 13f, "#E7EDF4"))

        go.setOnClickListener {
            if (!UI.online(this)) { out.text = "No working internet. Fix the connection first."; return@setOnClickListener }
            go.isEnabled = false
            out.text = "Analyzing..."
            Thread {
                val b0 = avgDns()
                before = b0
                val list = listOf(Triple("Cloudflare", "1.1.1.1", "one.one.one.one"), Triple("Google", "8.8.8.8", "dns.google"), Triple("Quad9", "9.9.9.9", "dns.quad9.net"))
                val sb = StringBuilder("Your current DNS: %.0f ms\n\n".format(b0))
                var best = -1
                var bestMs = Double.MAX_VALUE
                list.forEachIndexed { i, x ->
                    val r = (1..3).mapNotNull { dnsMs2(x.second) }
                    if (r.isEmpty()) sb.append("${x.first}: no response\n") else {
                        val a = r.average()
                        sb.append("${x.first}: %.0f ms\n".format(a))
                        if (a < bestMs) { bestMs = a; best = i }
                    }
                }
                if (best >= 0) {
                    host = list[best].third
                    sb.append("\nBest: ${list[best].first} (${list[best].third})")
                    if (bestMs >= b0) sb.append("\nYour current DNS is already as fast. Changing may not help.")
                }
                runOnUiThread { out.text = sb.toString(); go.isEnabled = true }
            }.start()
        }
        copy.setOnClickListener {
            val h = host
            if (h == null) { out.text = "Press ANALYZE first." } else {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("dns", h))
                out.text = "Copied: $h"
            }
        }
        set.setOnClickListener { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        re.setOnClickListener {
            val b0 = before
            if (b0 == null) { out.text = "Press ANALYZE first." } else {
                out.text = "Testing..."
                Thread {
                    val now = avgDns()
                    val msg = "DNS delay before: %.0f ms\nDNS delay now: %.0f ms\n".format(b0, now) +
                        if (now < b0) "Faster by %.0f ms.".format(b0 - now) else "No improvement measured."
                    runOnUiThread { out.text = msg }
                }.start()
            }
        }
    }
}

class MoreActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "More")
        val items = listOf<Pair<String, Class<*>>>(
            "Apps Data Usage" to AppsUsageActivity::class.java,
            "Hotspot Monitor" to HotspotActivity::class.java,
            "Mobile Network" to MobileActivity::class.java,
            "Data Reports" to ReportsActivity::class.java,
            "DNS Optimizer" to DnsActivity::class.java,
            "Settings" to SettingsActivity::class.java
        )
        for ((n, c) in items) {
            val bt = UI.button(this, n, "#0B2A4F")
            bt.setOnClickListener { startActivity(Intent(this, c)) }
            p.addView(bt)
        }
    }
}

class AboutActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "About")
        p.addView(UI.text(this, "RAHGEER NET BOOSTER\nVersion 0.2\n\nSMART NETWORK • BETTER SPEED • STRONGER CONNECTION", 16f))
        p.addView(UI.text(this, "Privacy: all statistics stay on your phone. The speed test contacts speed.cloudflare.com only when you press the button. No personal files, messages or contacts are read.", 13f, "#E7EDF4"))
    }
}
