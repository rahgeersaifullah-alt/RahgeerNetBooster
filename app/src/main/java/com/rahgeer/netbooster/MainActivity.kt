package com.rahgeer.netbooster

import android.content.Intent
import android.graphics.Color
import android.net.TrafficStats
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var tvStatus: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvTotal: TextView
    private lateinit var setupBtn: Button
    private var lastRx = 0L
    private var lastTx = 0L

    private fun go(cls: Class<*>) {
        startActivity(Intent(this, cls))
    }

    private fun section(root: LinearLayout, title: String, list: List<Pair<String, Class<*>>>, green: Set<Class<*>>) {
        root.addView(UI.text(this, title, 15f, "#24C9F5", true).apply { setPadding(UI.dp(this@MainActivity, 4), UI.dp(this@MainActivity, 14), 0, UI.dp(this@MainActivity, 2)) })
        var i = 0
        while (i < list.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (k in 0..1) {
                if (i + k < list.size) {
                    val item = list[i + k]
                    val bt = UI.button(this, item.first, if (green.contains(item.second)) "#1BAA4B" else "#087BCE")
                    bt.textSize = 12f
                    bt.minHeight = UI.dp(this, 56)
                    bt.setOnClickListener { go(item.second) }
                    val lp = LinearLayout.LayoutParams(0, -2, 1f)
                    lp.setMargins(UI.dp(this, 3), UI.dp(this, 3), UI.dp(this, 3), UI.dp(this, 3))
                    row.addView(bt, lp)
                } else {
                    row.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
            }
            root.addView(row)
            i += 2
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val sv = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#061426")) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(UI.dp(this@MainActivity, 12), UI.dp(this@MainActivity, 40), UI.dp(this@MainActivity, 12), UI.dp(this@MainActivity, 12))
        }
        sv.addView(root)

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = ImageView(this).apply { setImageResource(R.drawable.ic_logo) }
        head.addView(logo, LinearLayout.LayoutParams(UI.dp(this, 64), UI.dp(this, 64)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(UI.text(this, "RAHGEER NET BOOSTER", 22f, "#24C9F5", true))
        titles.addView(UI.text(this, "SMART NETWORK • BETTER SPEED • STRONGER CONNECTION", 9f))
        head.addView(titles)
        root.addView(head)

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val langBtn = UI.button(this, if (UI.lang(this) == "ur") "🌐 English" else "🌐 اردو", "#0B2A4F")
        langBtn.setOnClickListener {
            val sp = getSharedPreferences("rnb", MODE_PRIVATE)
            sp.edit().putString("lang", if (UI.lang(this) == "ur") "en" else "ur").apply()
            recreate()
        }
        setupBtn = UI.button(this, "🔑 SETUP / PERMISSIONS", "#B36B00")
        setupBtn.textSize = 12f
        setupBtn.setOnClickListener { go(SetupActivity::class.java) }
        val l1 = LinearLayout.LayoutParams(0, -2, 1f)
        l1.setMargins(0, 0, UI.dp(this, 4), 0)
        top.addView(langBtn, l1)
        top.addView(setupBtn, LinearLayout.LayoutParams(0, -2, 2f))
        root.addView(top)

        val turbo = UI.button(this, "🚀 GAME TURBO (ONE TAP)", "#1BAA4B")
        turbo.setOnClickListener { go(GameTurboActivity::class.java) }
        val tlp = LinearLayout.LayoutParams(-1, UI.dp(this, 60))
        tlp.setMargins(0, UI.dp(this, 6), 0, 0)
        root.addView(turbo, tlp)

        val card = UI.card(this)
        tvStatus = UI.text(this, "", 16f)
        tvSpeed = UI.text(this, "", 22f, "#24C9F5", true)
        card.addView(tvStatus)
        card.addView(tvSpeed)
        card.addView(UI.text(this, "Ping / Jitter: run Speed Test", 13f, "#E7EDF4"))
        root.addView(card)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val b1 = UI.button(this, "START SPEED TEST", "#087BCE")
        val b2 = UI.button(this, "SMART OPTIMIZE", "#1BAA4B")
        b1.setOnClickListener { go(SpeedTest2Activity::class.java) }
        b2.setOnClickListener { go(SmartOptimizeActivity::class.java) }
        val lp1 = LinearLayout.LayoutParams(0, -2, 1f)
        lp1.setMargins(0, 0, UI.dp(this, 4), 0)
        row.addView(b1, lp1)
        row.addView(b2, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(row)

        val items = listOf<Triple<String, String, Class<*>>>(
            Triple("🚀", "Network\nOptimizer", SmartOptimizeActivity::class.java),
            Triple("📈", "Live\nMonitor", LiveMonitorActivity::class.java),
            Triple("▦", "Apps\nData Usage", AppsUsageActivity::class.java),
            Triple("📡", "Hotspot\nMonitor", HotspotActivity::class.java),
            Triple("📶", "Wi-Fi\nAnalyzer", WifiActivity::class.java),
            Triple("🗼", "Mobile\nNetwork", MobileActivity::class.java),
            Triple("📊", "Data\nReports", ReportsActivity::class.java),
            Triple("🛡", "DNS\nOptimizer", DnsActivity::class.java),
            Triple("🌐", "Network\nDiagnosis", DiagnosisActivity::class.java),
            Triple("⚙", "Settings", SettingsActivity::class.java)
        )
        for (r in 0..1) {
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, UI.dp(this@MainActivity, 6), 0, 0)
            }
            for (k in 0..4) {
                val item = items[r * 5 + k]
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = UI.bg(this@MainActivity, "#0E3260", "#087BCE")
                    elevation = UI.dp(this@MainActivity, 3).toFloat()
                    setPadding(0, UI.dp(this@MainActivity, 12), 0, UI.dp(this@MainActivity, 12))
                }
                cell.addView(UI.text(this, item.first, 24f).apply { gravity = Gravity.CENTER })
                cell.addView(UI.text(this, item.second, 10f).apply { gravity = Gravity.CENTER })
                cell.setOnClickListener { go(item.third) }
                val lp = LinearLayout.LayoutParams(0, -2, 1f)
                lp.setMargins(UI.dp(this, 3), 0, UI.dp(this, 3), 0)
                line.addView(cell, lp)
            }
            root.addView(line)
        }

        val green = setOf<Class<*>>(BoosterActivity::class.java, GameActivity::class.java, SideActivity::class.java, WatchActivity::class.java)
        section(root, "Game & Boost", listOf(
            "🎮 GAME MODE (PING)" to GameActivity::class.java,
            "👁 SMART WATCH" to WatchActivity::class.java,
            "🪟 SIDE PANEL" to SideActivity::class.java,
            "⚡ BOOSTER (ALWAYS ON)" to BoosterActivity::class.java,
            "📊 FLOATING SPEED METER" to FloatMeterActivity::class.java
        ), green)
        section(root, "Network Tools", listOf(
            "🌍 NETWORK INFO" to NetInfoActivity::class.java,
            "📡 PING TOOL" to PingToolActivity::class.java,
            "📶 WI-FI SCANNER" to WifiScanActivity::class.java,
            "🕒 BEST TIME" to BestTimeActivity::class.java,
            "📈 APP REPORT (7 DAYS)" to AppReportActivity::class.java
        ), green)
        section(root, "Phone", listOf(
            "🔋 BATTERY" to BatteryActivity::class.java,
            "⏰ NET & HOTSPOT TIMER" to ScheduleActivity::class.java,
            "🤖 AUTO TOGGLE (NET / HOTSPOT)" to AutoActivity::class.java,
            "📱 PHONE HEALTH & TESTS" to PhoneActivity::class.java,
            "🧹 BOOST & CLEAN" to BoostActivity::class.java
        ), green)
        section(root, "More", listOf(
            "🧱 APP FIREWALL" to FirewallActivity::class.java,
            "🔔 SMART ALERTS" to AlertsActivity::class.java,
            "📄 PDF REPORT" to PdfReportActivity::class.java,
            "🧰 MORE TOOLS" to ToolsActivity::class.java
        ), green)

        val sum = UI.card(this)
        sum.addView(UI.text(this, "Network Summary", 16f, "#24C9F5", true))
        tvTotal = UI.text(this, "", 13f)
        sum.addView(tvTotal)
        val view = UI.button(this, "View Details", "#0B2A4F")
        view.setOnClickListener { go(AppsUsageActivity::class.java) }
        sum.addView(view)
        root.addView(sum)

        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val navItems = listOf("🏠\nHome", "⏱\nSpeed Test", "📶\nMonitor", "▦\nMore", "👤\nAbout")
        navItems.forEachIndexed { idx, label ->
            val t = UI.text(this, label, 11f, if (idx == 0) "#24C9F5" else "#F4F8FC").apply { gravity = Gravity.CENTER }
            t.setOnClickListener {
                when (idx) {
                    1 -> go(SpeedTest2Activity::class.java)
                    2 -> go(LiveMonitorActivity::class.java)
                    3 -> go(ToolsActivity::class.java)
                    4 -> go(AboutActivity::class.java)
                }
            }
            nav.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        }
        root.addView(nav)

        setContentView(sv)
        UI.hook(sv, this)
        lastRx = TrafficStats.getTotalRxBytes()
        lastTx = TrafficStats.getTotalTxBytes()
        tick()

        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        if (!sp.getBoolean("setup_seen", false)) {
            sp.edit().putBoolean("setup_seen", true).putBoolean("wiz_running", true).apply()
            go(SetupActivity::class.java)
        }
    }

    override fun onResume() {
        super.onResume()
        setupBtn.text = UI.tr(this, "🔑 SETUP / PERMISSIONS") + " (${Perm.count(this)}/${Perm.ids.size})"
    }

    private fun tick() {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        tvStatus.text = "Network: ${UI.netType(this)}\nInternet: ${if (UI.online(this)) "Available" else "Not available"}"
        tvSpeed.text = "⬇ ${UI.fmt(rx - lastRx)}/s   ⬆ ${UI.fmt(tx - lastTx)}/s"
        tvTotal.text = "Total Download: ${UI.fmt(rx)}\nTotal Upload: ${UI.fmt(tx)}\n(since phone boot)"
        lastRx = rx
        lastTx = tx
        h.postDelayed({ tick() }, 1000)
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
