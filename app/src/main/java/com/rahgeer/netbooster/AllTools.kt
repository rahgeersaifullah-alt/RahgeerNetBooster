package com.rahgeer.netbooster

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

class AllToolsActivity : AppCompatActivity() {
    private fun section(root: LinearLayout, title: String, list: List<Pair<String, Class<*>>>) {
        root.addView(UI.text(this, title, 16f, "#24C9F5", true).apply {
            setPadding(UI.dp(this@AllToolsActivity, 4), UI.dp(this@AllToolsActivity, 16), 0, UI.dp(this@AllToolsActivity, 2))
        })
        var i = 0
        while (i < list.size) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for (k in 0..1) {
                if (i + k < list.size) {
                    val item = list[i + k]
                    val bt = UI.button(this, item.first, "#087BCE")
                    bt.textSize = 12f
                    bt.minHeight = UI.dp(this, 56)
                    bt.setOnClickListener { startActivity(Intent(this, item.second)) }
                    val lp = LinearLayout.LayoutParams(0, -2, 1f)
                    lp.setMargins(UI.dp(this, 3), UI.dp(this, 3), UI.dp(this, 3), UI.dp(this, 3))
                    row.addView(bt, lp)
                } else {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
            }
            root.addView(row)
            i += 2
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "All Tools")
        section(p, "Game & Boost", listOf(
            "🚀 GAME TURBO" to GameTurboActivity::class.java,
            "🎮 GAME MODE (PING)" to GameActivity::class.java,
            "👁 SMART WATCH" to WatchActivity::class.java,
            "🪟 SIDE PANEL" to SideActivity::class.java,
            "⚡ BOOSTER (ALWAYS ON)" to BoosterActivity::class.java,
            "📊 FLOATING SPEED METER" to FloatMeterActivity::class.java,
            "👆 AUTO CLICKER" to ClickerActivity::class.java
        ))
        section(p, "Network Tools", listOf(
            "🌍 NETWORK INFO" to NetInfoActivity::class.java,
            "📡 PING TOOL" to PingToolActivity::class.java,
            "📶 WI-FI SCANNER" to WifiScanActivity::class.java,
            "🔎 SITE CHECK" to SiteCheckActivity::class.java,
            "🕒 BEST TIME" to BestTimeActivity::class.java,
            "📈 APP REPORT (7 DAYS)" to AppReportActivity::class.java,
            "🧬 DNS AUTO-APPLY" to DnsApplyActivity::class.java
        ))
        section(p, "Data & Control", listOf(
            "🧱 APP FIREWALL" to FirewallActivity::class.java,
            "💾 DATA SAVER" to DataSaverActivity::class.java,
            "🔔 SMART ALERTS" to AlertsActivity::class.java,
            "📄 PDF REPORT" to PdfReportActivity::class.java
        ))
        section(p, "Phone", listOf(
            "🔋 BATTERY" to BatteryActivity::class.java,
            "⏰ NET & HOTSPOT TIMER" to ScheduleActivity::class.java,
            "🤖 AUTO TOGGLE" to AutoActivity::class.java,
            "📱 PHONE HEALTH & TESTS" to PhoneActivity::class.java,
            "🧹 BOOST & CLEAN" to BoostActivity::class.java,
            "🔑 SETUP / PERMISSIONS" to SetupActivity::class.java
        ))
        section(p, "App", listOf(
            "⚙ SETTINGS" to SettingsActivity::class.java,
            "👤 ABOUT" to AboutActivity::class.java
        ))
    }
}
