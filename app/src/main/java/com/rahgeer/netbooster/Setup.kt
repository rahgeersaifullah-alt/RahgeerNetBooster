package com.rahgeer.netbooster

import android.Manifest
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

object Perm {
    val ids = listOf("notif", "phone", "usage", "overlay", "battery", "access", "vpn")

    @Suppress("DEPRECATION")
    fun granted(c: Context, id: String): Boolean {
        return when (id) {
            "notif" -> Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(c, "android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
            "phone" -> ContextCompat.checkSelfPermission(c, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
            "usage" -> {
                val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
            }
            "overlay" -> Settings.canDrawOverlays(c)
            "battery" -> {
                val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
                pm.isIgnoringBatteryOptimizations(c.packageName)
            }
            "access" -> {
                val s = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
                s.contains(c.packageName)
            }
            "vpn" -> VpnService.prepare(c) == null
            else -> false
        }
    }

    fun count(c: Context): Int = ids.count { granted(c, it) }
}

class SetupActivity : AppCompatActivity() {
    private var pending: String? = null
    private val sp by lazy { getSharedPreferences("rnb", MODE_PRIVATE) }
    private val info = listOf(
        Triple("notif", "Notifications", "Shows live speed and alerts."),
        Triple("phone", "Phone state", "Shows 2G / 3G / 4G / 5G type."),
        Triple("usage", "Usage access", "Shows data used by each app."),
        Triple("overlay", "Draw over apps", "Needed for the side panel."),
        Triple("battery", "Run in background", "Keeps the booster from being closed."),
        Triple("access", "Reel swipe (Accessibility)", "Optional: swipes the screen up when you ask."),
        Triple("vpn", "App firewall (VPN)", "Needed to block internet for chosen apps.")
    )

    override fun onResume() {
        super.onResume()
        val p = pending
        if (p != null) {
            pending = null
            if (!Perm.granted(this, p)) sp.edit().putBoolean("skip_$p", true).apply()
        }
        build()
        if (sp.getBoolean("wiz_running", false)) {
            Handler(Looper.getMainLooper()).postDelayed({ next() }, 600)
        }
    }

    private fun build() {
        val p = UI.page(this, "Setup")
        p.addView(UI.text(this, "Press ALLOW. For some items Android shows a popup; for others it opens the exact page where you press Allow once. Android does not let any app turn these on by itself.", 12f, "#E7EDF4"))

        val all = UI.button(this, "ALLOW ALL, ONE BY ONE", "#1BAA4B")
        all.setOnClickListener {
            val e = sp.edit()
            for (x in info) e.remove("skip_${x.first}")
            e.putBoolean("wiz_running", true)
            e.apply()
            next()
        }
        val done = UI.button(this, "FINISH / SKIP THE REST", "#0B2A4F")
        done.setOnClickListener {
            sp.edit().putBoolean("wiz_running", false).apply()
            finish()
        }
        p.addView(all)
        p.addView(done)

        for (x in info) {
            val id = x.first
            val ok = Perm.granted(this, id)
            val skipped = sp.getBoolean("skip_$id", false)
            val card = UI.card(this)
            val mark = if (ok) "✅ " else if (skipped) "⏭ " else "⬜ "
            card.addView(UI.text(this, mark + x.second, 15f, "#24C9F5", true))
            card.addView(UI.text(this, x.third, 12f))
            if (!ok) {
                val b = UI.button(this, "ALLOW", "#087BCE")
                b.setOnClickListener {
                    sp.edit().remove("skip_$id").apply()
                    pending = id
                    launch(id)
                }
                card.addView(b)
            }
            p.addView(card)
        }
    }

    private fun next() {
        val x = info.firstOrNull { !Perm.granted(this, it.first) && !sp.getBoolean("skip_${it.first}", false) }
        if (x == null) {
            sp.edit().putBoolean("wiz_running", false).apply()
            Toast.makeText(this, "Setup finished", Toast.LENGTH_SHORT).show()
            return
        }
        pending = x.first
        launch(x.first)
    }

    @Suppress("DEPRECATION")
    private fun launch(id: String) {
        try {
            when (id) {
                "notif" -> {
                    if (Build.VERSION.SDK_INT >= 33) {
                        ActivityCompat.requestPermissions(this, arrayOf("android.permission.POST_NOTIFICATIONS"), 21)
                    }
                }
                "phone" -> ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_PHONE_STATE), 22)
                "usage" -> {
                    try {
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName")))
                    } catch (e: Exception) {
                        startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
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
                "access" -> {
                    Toast.makeText(this, "Choose RAHGEER Swipe and turn it on", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                "vpn" -> {
                    val i = VpnService.prepare(this)
                    if (i != null) startActivityForResult(i, 23)
                }
            }
        } catch (e: Exception) {
            pending = null
            sp.edit().putBoolean("skip_$id", true).apply()
        }
    }
}
