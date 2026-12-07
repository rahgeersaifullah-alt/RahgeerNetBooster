package com.rahgeer.netbooster

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Switch
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.graphics.Color
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Games {
    val list = listOf(
        "com.tencent.ig",
        "com.pubg.imobile",
        "com.dts.freefireth",
        "com.dts.freefiremax",
        "com.activision.callofduty.shooter",
        "com.garena.game.codm",
        "com.mobile.legends",
        "com.supercell.clashofclans"
    )
}

class GameWatchService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var cb: ConnectivityManager.NetworkCallback? = null
    private var lostAt = 0L
    private var lastGame = ""
    private var running = false

    private val loop = object : Runnable {
        override fun run() {
            checkGame()
            h.postDelayed(this, 4000)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") {
            stopAll()
            return START_NOT_STICKY
        }
        if (running) return START_STICKY
        running = true
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("rnb_watch", "Smart watch", NotificationManager.IMPORTANCE_LOW))
        }
        val stop = PendingIntent.getService(this, 4, Intent(this, GameWatchService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "rnb_watch")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Smart Watch is on")
            .setContentText("Watching your connection and games")
            .addAction(0, "STOP", stop)
            .setOngoing(true)
            .setSilent(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(14, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(14, n)
        }
        getSharedPreferences("rnb", MODE_PRIVATE).edit().putBoolean("watch_on", true).apply()
        register()
        h.postDelayed(loop, 4000)
        return START_STICKY
    }

    private fun register() {
        try {
            val c = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val b = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    if (lostAt == 0L) lostAt = System.currentTimeMillis()
                }

                override fun onAvailable(network: Network) {
                    if (lostAt > 0L) {
                        val d = (System.currentTimeMillis() - lostAt) / 1000
                        if (d >= 2) addLog(lostAt, d)
                        lostAt = 0L
                    }
                }
            }
            c.registerDefaultNetworkCallback(b)
            cb = b
        } catch (e: Exception) { }
    }

    private fun addLog(ts: Long, dur: Long) {
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val old = (sp.getString("connlog", "") ?: "").split("\n").filter { it.isNotBlank() }
        val all = (old + "$ts|$dur").takeLast(50)
        sp.edit().putString("connlog", all.joinToString("\n")).apply()
    }

    @Suppress("DEPRECATION")
    private fun checkGame() {
        if (!Perm.granted(this, "usage")) return
        try {
            val um = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val ev = um.queryEvents(now - 10000, now)
            val e = UsageEvents.Event()
            var pkg = ""
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) pkg = e.packageName
            }
            if (pkg.isEmpty()) return
            if (Games.list.contains(pkg)) {
                if (pkg != lastGame) {
                    lastGame = pkg
                    turbo(pkg)
                }
            } else {
                lastGame = ""
            }
        } catch (ex: Exception) { }
    }

    private fun turbo(pkg: String) {
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        if (!sp.getBoolean("auto_turbo", true)) return
        try {
            ContextCompat.startForegroundService(this, Intent(this, BoosterService::class.java))
        } catch (e: Exception) { }
        if (Settings.canDrawOverlays(this)) {
            try {
                ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
            } catch (e: Exception) { }
        }
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (a in packageManager.getInstalledApplications(0)) {
            if (a.packageName != packageName && a.packageName != pkg && (a.flags and ApplicationInfo.FLAG_SYSTEM) == 0) {
                am.killBackgroundProcesses(a.packageName)
            }
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = NotificationCompat.Builder(this, "rnb_watch")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Game detected: Turbo is on")
            .setContentText("Booster started and background apps cleared.")
            .setAutoCancel(true)
            .setSilent(true)
            .build()
        nm.notify(15, n)
    }

    @Suppress("DEPRECATION")
    private fun stopAll() {
        running = false
        h.removeCallbacksAndMessages(null)
        try {
            cb?.let { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) }
        } catch (e: Exception) { }
        cb = null
        getSharedPreferences("rnb", MODE_PRIVATE).edit().putBoolean("watch_on", false).apply()
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        try {
            cb?.let { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) }
        } catch (e: Exception) { }
        cb = null
        super.onDestroy()
    }
}

private fun durText(s: Long): String = if (s < 60) "${s}s" else "${s / 60} min ${s % 60}s"

class WatchActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val p = UI.page(this, "Smart Watch")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val on = sp.getBoolean("watch_on", false)
        p.addView(UI.text(this, "Smart Watch: ${if (on) "ON" else "OFF"}", 22f, if (on) "#1BAA4B" else "#F4F8FC", true))
        p.addView(UI.text(this, "1) When a game opens (PUBG, BGMI, Free Fire and others) it turns on the Booster and side panel and clears background apps. 2) It records every time your internet drops and how long it stayed off.", 12f, "#E7EDF4"))

        val btn = UI.button(this, if (on) "STOP SMART WATCH" else "START SMART WATCH", if (on) "#B3261E" else "#1BAA4B")
        btn.setOnClickListener {
            if (on) {
                startService(Intent(this, GameWatchService::class.java).setAction("STOP"))
            } else {
                ContextCompat.startForegroundService(this, Intent(this, GameWatchService::class.java))
            }
            Handler(Looper.getMainLooper()).postDelayed({ build() }, 800)
        }
        p.addView(btn)

        val sw = Switch(this)
        sw.text = UI.tr(this, "Auto Turbo when a game opens")
        sw.setTextColor(Color.WHITE)
        sw.isChecked = sp.getBoolean("auto_turbo", true)
        sw.setOnCheckedChangeListener { _, c -> sp.edit().putBoolean("auto_turbo", c).apply() }
        p.addView(sw)

        if (!Perm.granted(this, "usage")) {
            p.addView(UI.text(this, "Usage access is needed to know which app is open.", 13f, "#FFB020"))
            val g = UI.button(this, "GRANT USAGE ACCESS", "#087BCE")
            g.setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            p.addView(g)
        }

        p.addView(UI.text(this, "Connection log", 18f, "#24C9F5", true))
        val rows = (sp.getString("connlog", "") ?: "").split("\n").filter { it.isNotBlank() }
            .map { it.split("|") }.filter { it.size >= 2 }.takeLast(20).reversed()
        if (rows.isEmpty()) {
            p.addView(UI.text(this, "No drops recorded yet. Keep Smart Watch ON.", 13f, "#E7EDF4"))
        } else {
            val df = SimpleDateFormat("dd MMM HH:mm:ss", Locale.getDefault())
            var total = 0L
            for (r in rows) total += r[1].toLongOrNull() ?: 0L
            p.addView(UI.text(this, "Drops: ${rows.size}   Total offline: ${durText(total)}", 14f))
            for (r in rows) {
                val ts = r[0].toLongOrNull() ?: 0L
                val d = r[1].toLongOrNull() ?: 0L
                p.addView(UI.text(this, "${df.format(Date(ts))}  •  offline ${durText(d)}", 13f))
            }
            val clr = UI.button(this, "CLEAR LOG", "#0B2A4F")
            clr.setOnClickListener {
                sp.edit().remove("connlog").apply()
                build()
            }
            p.addView(clr)
        }
    }
}

class BestTimeActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Best Time To Use Net")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val rows = (sp.getString("hist", "") ?: "").split("\n").filter { it.isNotBlank() }
            .map { it.split("|") }.filter { it.size >= 5 }
        if (rows.size < 3) {
            p.addView(UI.text(this, "Run at least 3 speed tests at different times of the day. Then this screen shows which hours your internet is fastest and slowest.", 14f, "#E7EDF4"))
            val go = UI.button(this, "START SPEED TEST", "#087BCE")
            go.setOnClickListener { startActivity(Intent(this, SpeedTest2Activity::class.java)) }
            p.addView(go)
            return
        }
        val map = HashMap<Int, MutableList<Double>>()
        for (r in rows) {
            val ts = r[0].toLongOrNull() ?: continue
            val d = r[1].toDoubleOrNull() ?: continue
            val cal = Calendar.getInstance()
            cal.timeInMillis = ts
            map.getOrPut(cal.get(Calendar.HOUR_OF_DAY)) { ArrayList() }.add(d)
        }
        val avg = map.mapValues { it.value.average() }.toList().sortedBy { it.first }
        val best = avg.maxByOrNull { it.second }
        val worst = avg.minByOrNull { it.second }
        val max = avg.maxOf { it.second }.coerceAtLeast(1.0)
        if (best != null && worst != null) {
            p.addView(UI.text(this, String.format(Locale.US, "Fastest around %02d:00 (%.1f Mbps)\nSlowest around %02d:00 (%.1f Mbps)", best.first, best.second, worst.first, worst.second), 15f, "#24C9F5", true))
        }
        for ((hr, v) in avg) {
            p.addView(UI.text(this, String.format(Locale.US, "%02d:00   %.1f Mbps", hr, v), 12f))
            val bar = View(this)
            bar.background = UI.bg(this, "#24C9F5", "#24C9F5")
            val w = (UI.dp(this, 260) * v / max).toInt().coerceAtLeast(UI.dp(this, 2))
            p.addView(bar, LinearLayout.LayoutParams(w, UI.dp(this, 8)))
        }
        p.addView(UI.text(this, "Based on your own speed tests on this phone. More tests give a clearer picture.", 12f, "#E7EDF4"))
    }
}
