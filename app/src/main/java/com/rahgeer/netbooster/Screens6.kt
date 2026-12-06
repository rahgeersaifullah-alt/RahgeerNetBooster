package com.rahgeer.netbooster

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.Settings
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.Calendar
import java.util.Locale

private fun st6Fetch(url: String, limitMs: Long, cb: ((Double) -> Unit)?): Pair<Long, Double> {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 8000
    c.readTimeout = 8000
    val start = System.nanoTime()
    var total = 0L
    var lastCb = start
    val buf = ByteArray(65536)
    c.inputStream.use { s ->
        while (true) {
            val n = s.read(buf)
            if (n < 0) break
            total += n
            val now = System.nanoTime()
            if (cb != null && (now - lastCb) / 1e6 > 250) {
                lastCb = now
                cb(total * 8 / ((now - start) / 1e9) / 1e6)
            }
            if ((now - start) / 1e6 > limitMs) break
        }
    }
    c.disconnect()
    return Pair(total, (System.nanoTime() - start) / 1e9)
}

private fun ping6(): Double {
    val t = System.nanoTime()
    st6Fetch("https://speed.cloudflare.com/__down?bytes=0", 5000, null)
    return (System.nanoTime() - t) / 1e6
}

@Suppress("DEPRECATION")
private fun access6(c: Context): Boolean {
    val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
}

class GaugeView(c: Context) : View(c) {
    private var value = 0f
    private var unit = "Mbps"
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 28f
        strokeCap = Paint.Cap.ROUND
    }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 90f
        isFakeBoldText = true
    }
    private val sub = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#24C9F5")
        textAlign = Paint.Align.CENTER
        textSize = 38f
    }

    fun show(v: Float, u: String) {
        value = v
        unit = u
        invalidate()
    }

    override fun onDraw(cv: Canvas) {
        val side = minOf(width, height).toFloat() - 60f
        val l = (width - side) / 2f
        val r = RectF(l, 30f, l + side, 30f + side)
        arc.color = Color.parseColor("#0B2A4F")
        cv.drawArc(r, 150f, 240f, false, arc)
        val m = if (value > 100f) 500f else 100f
        arc.color = Color.parseColor("#24C9F5")
        cv.drawArc(r, 150f, 240f * minOf(value / m, 1f), false, arc)
        cv.drawText("%.1f".format(value), width / 2f, 30f + side / 2f + 20f, txt)
        cv.drawText(unit, width / 2f, 30f + side / 2f + 75f, sub)
    }
}

class SpeedTest2Activity : AppCompatActivity() {
    private lateinit var gauge: GaugeView
    private lateinit var status: TextView
    private lateinit var out: TextView
    private lateinit var hist: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Speed Test")
        gauge = GaugeView(this)
        p.addView(gauge, LinearLayout.LayoutParams(-1, UI.dp(this, 240)))
        val btn = UI.button(this, "START SPEED TEST", "#087BCE")
        status = UI.text(this, "Press START", 15f)
        out = UI.text(this, "", 16f, "#24C9F5", true)
        hist = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        btn.setOnClickListener { run(btn) }
        p.addView(btn)
        p.addView(status)
        p.addView(out)
        p.addView(UI.text(this, "Results vary with network congestion, test server distance and ISP conditions. Server: speed.cloudflare.com", 12f, "#E7EDF4"))
        p.addView(UI.text(this, "History", 18f, "#24C9F5", true))
        p.addView(hist)
        fillHist()
    }

    private fun st(s: String) = runOnUiThread { status.text = s }

    private fun fillHist() {
        hist.removeAllViews()
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val rows = (sp.getString("hist", "") ?: "").split("\n").filter { it.isNotBlank() }.takeLast(10).reversed()
        if (rows.isEmpty()) {
            hist.addView(UI.text(this, "No tests yet.", 13f, "#E7EDF4"))
            return
        }
        val df = java.text.SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
        val parsed = rows.map { it.split("|") }.filter { it.size >= 5 }
        val max = parsed.maxOfOrNull { it[1].toDoubleOrNull() ?: 0.0 }?.coerceAtLeast(1.0) ?: 1.0
        for (f in parsed) {
            val d = f[1].toDoubleOrNull() ?: 0.0
            hist.addView(UI.text(this, "${df.format(java.util.Date(f[0].toLong()))}: ⬇ ${f[1]}  ⬆ ${f[2]} Mbps • ${f[3]} ms", 12f))
            val bar = View(this)
            bar.background = UI.bg(this, "#24C9F5", "#24C9F5")
            val w = (UI.dp(this, 240) * d / max).toInt().coerceAtLeast(UI.dp(this, 2))
            hist.addView(bar, LinearLayout.LayoutParams(w, UI.dp(this, 8)))
        }
    }

    private fun run(btn: View) {
        btn.isEnabled = false
        out.text = ""
        Thread {
            try {
                st("Testing ping...")
                ping6()
                val pings = (1..5).map { ping6() }
                val ping = pings.average()
                val jit = pings.zipWithNext { a, c -> Math.abs(a - c) }.average()
                st("Testing download...")
                val d = st6Fetch("https://speed.cloudflare.com/__down?bytes=40000000", 8000) { m ->
                    runOnUiThread { gauge.show(m.toFloat(), "Mbps ⬇") }
                }
                val down = d.first * 8 / d.second / 1e6
                runOnUiThread { gauge.show(down.toFloat(), "Mbps ⬇") }
                st("Testing upload...")
                val size = 65536 * 80
                val c = URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 8000
                c.readTimeout = 15000
                c.setFixedLengthStreamingMode(size)
                val chunk = ByteArray(65536)
                val t = System.nanoTime()
                c.outputStream.use { o -> repeat(80) { o.write(chunk) } }
                c.responseCode
                val up = size * 8 / ((System.nanoTime() - t) / 1e9) / 1e6
                c.disconnect()
                runOnUiThread { gauge.show(up.toFloat(), "Mbps ⬆") }

                val sp = getSharedPreferences("rnb", MODE_PRIVATE)
                val old = sp.getString("hist", "") ?: ""
                val line = "${System.currentTimeMillis()}|" + String.format(Locale.US, "%.1f|%.1f|%.0f|%.1f", down, up, ping, jit)
                val all = (old.split("\n").filter { it.isNotBlank() } + line).takeLast(20)
                sp.edit().putString("hist", all.joinToString("\n")).apply()

                val video = if (down >= 25) "4K OK" else if (down >= 8) "HD OK" else if (down >= 3) "SD only" else "may buffer"
                val game = if (ping < 50 && jit < 15) "Good" else if (ping < 100) "OK" else "Laggy"
                val call = if (ping < 150 && jit < 30) "Good" else "May break up"
                val res = String.format(Locale.US, "Download: %.1f Mbps\nUpload: %.1f Mbps\nPing: %.0f ms\nJitter: %.1f ms\n\nVideo: %s\nGaming: %s\nCalls: %s", down, up, ping, jit, video, game, call)
                runOnUiThread { out.text = res; status.text = "Done"; fillHist() }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Test failed. Check your internet connection." }
            }
            runOnUiThread { btn.isEnabled = true }
        }.start()
    }
}

class SiteCheckActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Site Check")
        val et = EditText(this).apply {
            hint = "example.com"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            isSingleLine = true
            background = UI.bg(this@SiteCheckActivity, "#0B2A4F", "#087BCE")
            setPadding(UI.dp(this@SiteCheckActivity, 12), UI.dp(this@SiteCheckActivity, 10), UI.dp(this@SiteCheckActivity, 12), UI.dp(this@SiteCheckActivity, 10))
        }
        val btn = UI.button(this, "CHECK", "#087BCE")
        val out = UI.text(this, "Type a website name and press CHECK.", 15f)
        p.addView(et)
        p.addView(btn)
        p.addView(out)
        btn.setOnClickListener {
            val host = et.text.toString().trim().removePrefix("https://").removePrefix("http://").substringBefore("/")
            if (host.isEmpty()) { out.text = "Type a website name first."; return@setOnClickListener }
            out.text = "Checking..."
            Thread {
                val sb = StringBuilder()
                try {
                    val t = System.nanoTime()
                    InetAddress.getByName(host)
                    sb.append(String.format(Locale.US, "DNS: OK (%.0f ms)\n", (System.nanoTime() - t) / 1e6))
                } catch (e: Exception) {
                    sb.append("DNS: failed. The name may be wrong or DNS is blocked.\n")
                }
                try {
                    val t = System.nanoTime()
                    val c = URL("https://$host").openConnection() as HttpURLConnection
                    c.connectTimeout = 8000
                    c.readTimeout = 8000
                    val code = c.responseCode
                    c.disconnect()
                    sb.append(String.format(Locale.US, "Website: reachable (code %d, %.0f ms)", code, (System.nanoTime() - t) / 1e6))
                } catch (e: Exception) {
                    sb.append("Website: not reachable right now.")
                }
                runOnUiThread { out.text = sb.toString() }
            }.start()
        }
    }
}

class DataSaverActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val p = UI.page(this, "Data Saver")
        if (!access6(this)) {
            p.addView(UI.text(this, "Usage access is needed. Press the button, turn on RAHGEER NET BOOSTER, then return.", 14f))
            val g = UI.button(this, "GRANT USAGE ACCESS", "#087BCE")
            g.setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            p.addView(g)
            return
        }
        p.addView(UI.text(this, "Apps using data in the background in the last 7 days (approximate, from Android statistics). Open an app's settings and turn off Background data to save data.", 12f, "#E7EDF4"))
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        p.addView(list)
        Thread {
            val map = HashMap<Int, LongArray>()
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -7)
            val start = cal.timeInMillis
            val end = System.currentTimeMillis()
            val nsm = getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
            for (type in listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
                try {
                    val st = nsm.querySummary(type, null, start, end)
                    val bk = NetworkStats.Bucket()
                    while (st.hasNextBucket()) {
                        st.getNextBucket(bk)
                        val a = map.getOrPut(bk.uid) { LongArray(2) }
                        if (bk.state == NetworkStats.Bucket.STATE_FOREGROUND) a[1] += bk.rxBytes + bk.txBytes
                        else a[0] += bk.rxBytes + bk.txBytes
                    }
                    st.close()
                } catch (e: Exception) { }
            }
            val pm = packageManager
            val rows = map.entries.sortedByDescending { it.value[0] }.take(25)
            runOnUiThread {
                for ((uid, v) in rows) {
                    val pkg = pm.getPackagesForUid(uid)?.firstOrNull()
                    var name = pkg ?: "System ID $uid"
                    try { if (pkg != null) name = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { }
                    val card = UI.card(this)
                    card.addView(UI.text(this, name, 14f, "#24C9F5", true))
                    card.addView(UI.text(this, "Background ~${UI.fmt(v[0])} • Foreground ${UI.fmt(v[1])}", 12f))
                    if (pkg != null) {
                        val bt = UI.button(this, "OPEN APP SETTINGS", "#0B2A4F")
                        bt.setOnClickListener {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
                        }
                        card.addView(bt)
                    }
                    list.addView(card)
                }
            }
        }.start()
    }
}

class FirewallService : VpnService() {
    private var pfd: ParcelFileDescriptor? = null
    @Volatile private var running = false

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") {
            stopVpn()
            stopSelf()
            return START_NOT_STICKY
        }
        stopVpn()
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val blocked = sp.getStringSet("blocked", emptySet()) ?: emptySet()
        if (blocked.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val b = Builder().setSession("RAHGEER Firewall")
            .addAddress("10.8.0.2", 32).addRoute("0.0.0.0", 0)
            .addAddress("fd00::2", 128).addRoute("::", 0)
        var added = 0
        for (pkg in blocked) {
            try { b.addAllowedApplication(pkg); added++ } catch (e: Exception) { }
        }
        if (added == 0) {
            stopSelf()
            return START_NOT_STICKY
        }
        val fd = b.establish()
        if (fd == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        pfd = fd
        running = true
        sp.edit().putBoolean("fw_on", true).apply()
        Thread {
            try {
                val ins = FileInputStream(fd.fileDescriptor)
                val buf = ByteArray(32767)
                while (running) {
                    if (ins.read(buf) < 0) break
                }
            } catch (e: Exception) { }
        }.start()
        return START_STICKY
    }

    private fun stopVpn() {
        running = false
        try { pfd?.close() } catch (e: Exception) { }
        pfd = null
        getSharedPreferences("rnb", MODE_PRIVATE).edit().putBoolean("fw_on", false).apply()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }
}

class FirewallActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 77 && resultCode == RESULT_OK) {
            startService(Intent(this, FirewallService::class.java))
            Handler(Looper.getMainLooper()).postDelayed({ build() }, 800)
        }
    }

    @Suppress("DEPRECATION")
    private fun startFw() {
        val i = VpnService.prepare(this)
        if (i != null) startActivityForResult(i, 77)
        else {
            startService(Intent(this, FirewallService::class.java))
            Handler(Looper.getMainLooper()).postDelayed({ build() }, 800)
        }
    }

    private fun build() {
        val p = UI.page(this, "App Firewall")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val on = sp.getBoolean("fw_on", false)
        p.addView(UI.text(this, "Firewall: ${if (on) "ON" else "OFF"}", 18f, if (on) "#1BAA4B" else "#F4F8FC", true))
        p.addView(UI.text(this, "Switch ON next to an app = that app gets NO internet. After changing switches, press APPLY. Only the chosen apps are blocked; other apps work normally. Android shows a key icon while the firewall runs. This uses Android's VPN slot, so another VPN cannot run at the same time.", 12f, "#E7EDF4"))
        val apply = UI.button(this, "APPLY / START FIREWALL", "#1BAA4B")
        val stop = UI.button(this, "STOP FIREWALL", "#B3261E")
        apply.setOnClickListener { startFw() }
        stop.setOnClickListener {
            startService(Intent(this, FirewallService::class.java).setAction("STOP"))
            Handler(Looper.getMainLooper()).postDelayed({ build() }, 800)
        }
        p.addView(apply)
        p.addView(stop)

        val pm = packageManager
        val blocked = HashSet(sp.getStringSet("blocked", emptySet()) ?: emptySet())
        val apps = pm.getInstalledApplications(0).filter {
            it.packageName != packageName &&
                ((it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || (it.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
        }.sortedBy { pm.getApplicationLabel(it).toString().lowercase() }
        for (a in apps) {
            val sw = Switch(this)
            sw.text = pm.getApplicationLabel(a).toString()
            sw.setTextColor(Color.WHITE)
            sw.isChecked = blocked.contains(a.packageName)
            sw.setOnCheckedChangeListener { _, checked ->
                val s = HashSet(sp.getStringSet("blocked", emptySet()) ?: emptySet())
                if (checked) s.add(a.packageName) else s.remove(a.packageName)
                sp.edit().putStringSet("blocked", s).apply()
            }
            p.addView(sw)
        }
    }
}

class ToolsActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "More Tools")
        val items = listOf<Pair<String, Class<*>>>(
            "🧱 App Firewall" to FirewallActivity::class.java,
            "💾 Data Saver" to DataSaverActivity::class.java,
            "🔎 Site Check" to SiteCheckActivity::class.java,
            "▦ Apps Data Usage" to AppsUsageActivity::class.java,
            "📡 Hotspot Monitor" to HotspotActivity::class.java,
            "🗼 Mobile Network" to MobileActivity::class.java,
            "📊 Data Reports" to ReportsActivity::class.java,
            "🛡 DNS Optimizer" to DnsActivity::class.java,
            "🧹 Boost & Clean" to BoostActivity::class.java,
            "📱 Phone Health & Tests" to PhoneActivity::class.java,
            "⚙ Settings" to SettingsActivity::class.java,
            "👤 About" to AboutActivity::class.java
        )
        for ((n, c) in items) {
            val bt = UI.button(this, n, "#0B2A4F")
            bt.setOnClickListener { startActivity(Intent(this, c)) }
            p.addView(bt)
        }
    }
}
