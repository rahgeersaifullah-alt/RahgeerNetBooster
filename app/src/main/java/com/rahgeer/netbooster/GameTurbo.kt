package com.rahgeer.netbooster

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class GameTurboActivity : AppCompatActivity() {
    private val sp by lazy { getSharedPreferences("rnb", MODE_PRIVATE) }
    private var starting = false
    private val asked = HashSet<String>()

    override fun onResume() {
        super.onResume()
        if (starting) {
            Handler(Looper.getMainLooper()).postDelayed({ step() }, 500)
        } else {
            build()
        }
    }

    private fun step() {
        val need = listOf("notif", "overlay", "battery").firstOrNull { !Perm.granted(this, it) && !asked.contains(it) }
        if (need != null) {
            asked.add(need)
            launch(need)
            return
        }
        starting = false
        activate()
        build()
    }

    @Suppress("DEPRECATION")
    private fun launch(id: String) {
        try {
            when (id) {
                "notif" -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        ActivityCompat.requestPermissions(this, arrayOf("android.permission.POST_NOTIFICATIONS"), 31)
                    }
                }
                "overlay" -> startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                "battery" -> {
                    try {
                        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                    } catch (e: Exception) {
                        startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }
            }
        } catch (e: Exception) {
            step()
        }
    }

    private fun activate() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, BoosterService::class.java))
        } catch (e: Exception) { }
        if (Perm.granted(this, "overlay")) {
            try {
                ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
            } catch (e: Exception) { }
        }
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (a in packageManager.getInstalledApplications(0)) {
            if (a.packageName != packageName && (a.flags and ApplicationInfo.FLAG_SYSTEM) == 0) {
                am.killBackgroundProcesses(a.packageName)
            }
        }
        sp.edit().putBoolean("turbo_on", true).apply()
        Toast.makeText(this, "Game Turbo ON", Toast.LENGTH_SHORT).show()
    }

    private fun deactivate() {
        startService(Intent(this, BoosterService::class.java).setAction("STOP"))
        startService(Intent(this, OverlayService::class.java).setAction("STOP"))
        sp.edit().putBoolean("turbo_on", false).apply()
        Handler(Looper.getMainLooper()).postDelayed({ build() }, 600)
    }

    private fun build() {
        val p = UI.page(this, "Game Turbo")
        val on = sp.getBoolean("turbo_on", false)
        p.addView(UI.text(this, "Game Turbo: ${if (on) "ON" else "OFF"}", 22f, if (on) "#1BAA4B" else "#F4F8FC", true))

        val btn = UI.button(this, if (on) "STOP GAME TURBO" else "🚀 START GAME TURBO", if (on) "#B3261E" else "#1BAA4B")
        btn.setOnClickListener {
            if (on) {
                deactivate()
            } else {
                starting = true
                asked.clear()
                step()
            }
        }
        p.addView(btn)
        p.addView(UI.text(this, "One tap does this: asks the needed permissions (press Allow each time), turns on the Booster (keeps the connection awake, live speed in the status bar, alerts when the net drops), shows the side panel and clears background apps.", 12f, "#E7EDF4"))

        val card = UI.card(this)
        card.addView(UI.text(this, "Status", 15f, "#24C9F5", true))
        card.addView(UI.text(this, "${if (Perm.granted(this, "notif")) "✅" else "⬜"} Notifications\n" +
            "${if (Perm.granted(this, "overlay")) "✅" else "⬜"} Side panel (draw over apps)\n" +
            "${if (Perm.granted(this, "battery")) "✅" else "⬜"} Run in background\n" +
            "${if (sp.getBoolean("boost_on", false)) "✅" else "⬜"} Booster running\n" +
            "${if (sp.getBoolean("side_on", false)) "✅" else "⬜"} Side panel running", 13f))
        p.addView(card)

        p.addView(UI.text(this, "Your games", 18f, "#24C9F5", true))
        val pm = packageManager
        val games = listOf("com.tencent.ig", "com.pubg.imobile", "com.dts.freefireth", "com.dts.freefiremax",
            "com.activision.callofduty.shooter", "com.mobile.legends", "com.supercell.clashofclans")
        var n = 0
        for (g in games) {
            val li = pm.getLaunchIntentForPackage(g) ?: continue
            n++
            var name = g
            try { name = pm.getApplicationLabel(pm.getApplicationInfo(g, 0)).toString() } catch (e: Exception) { }
            val b = UI.button(this, "▶ OPEN $name", "#087BCE")
            b.setOnClickListener {
                if (!sp.getBoolean("turbo_on", false)) {
                    starting = true
                    asked.clear()
                    step()
                }
                startActivity(li)
            }
            p.addView(b)
        }
        if (n == 0) p.addView(UI.text(this, "No known game found. Open your game normally; the status bar and side panel stay on.", 12f, "#E7EDF4"))

        val dnd = UI.button(this, "🔕 DO NOT DISTURB SETTINGS", "#0B2A4F")
        dnd.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
        p.addView(dnd)
        p.addView(UI.text(this, "Honest note: this cannot raise your ISP speed or fix a weak tower. It keeps the connection steady, frees memory, and tells you when the net drops or ping is very high.", 12f, "#E7EDF4"))
    }
}
