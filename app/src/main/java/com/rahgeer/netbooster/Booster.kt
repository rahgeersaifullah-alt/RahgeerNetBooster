package com.rahgeer.netbooster

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.widget.Switch
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale

class BoosterService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var lastRx = 0L
    private var lastTx = 0L
    private var lastT = 0L
    private var wifiLock: WifiManager.WifiLock? = null
    private val pings = ArrayList<Double>()
    @Volatile private var lastPing = -1.0
    @Volatile private var pinging = false
    private var running = false
    private var tickCount = 0
    private var lastKey = ""
    private var startedAt = 0L
    private var offTicks = 0
    private var wasOffline = false
    private var slowTicks = 0
    private var slowNotified = false

    private val loop = object : Runnable {
        override fun run() {
            update()
            h.postDelayed(this, 3000)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") {
            stopAll()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            startedAt = System.currentTimeMillis()
            getSharedPreferences("rnb", MODE_PRIVATE).edit().putBoolean("boost_on", true).apply()
            ensureChannel()
            val n = build("RAHGEER Booster is on", "Starting...", 0.0)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(11, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(11, n)
            }
            lastRx = TrafficStats.getTotalRxBytes()
            lastTx = TrafficStats.getTotalTxBytes()
            lastT = SystemClock.elapsedRealtime()
            setupLock()
            h.postDelayed(loop, 3000)
        }
        return START_STICKY
    }

    @Suppress("DEPRECATION")
    private fun setupLock() {
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        if (!sp.getBoolean("boost_lock", true)) return
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            val l = wm.createWifiLock(mode, "rnb")
            l.setReferenceCounted(false)
            l.acquire()
            wifiLock = l
        } catch (e: Exception) { }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel("rnb_boost", "Booster", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel("rnb_drop", "Connection alerts", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    private fun icon(txt: String): IconCompat {
        val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.isFakeBoldText = true
        p.textSize = if (txt.length >= 4) 46f else 60f
        c.drawText(txt, 48f, 48f + p.textSize / 3f, p)
        return IconCompat.createWithBitmap(bmp)
    }

    private fun build(title: String, text: String, mbps: Double): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, BoosterService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val t = if (mbps < 0.05) "0" else if (mbps >= 10) String.format(Locale.US, "%.0f", mbps) else String.format(Locale.US, "%.1f", mbps)
        return NotificationCompat.Builder(this, "rnb_boost")
            .setSmallIcon(icon(t))
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, "STOP", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setWhen(startedAt)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun alert(id: Int, title: String, text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = NotificationCompat.Builder(this, "rnb_drop")
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        nm.notify(id, n)
    }

    private fun checkDrop() {
        if (!getSharedPreferences("rnb", MODE_PRIVATE).getBoolean("al_drop", true)) return
        if (!UI.online(this)) {
            offTicks++
            if (offTicks >= 2 && !wasOffline) {
                wasOffline = true
                alert(21, "Internet disconnected", "Your connection dropped. Check Wi-Fi or mobile data.")
            }
        } else {
            if (wasOffline) {
                wasOffline = false
                alert(21, "Internet is back", "Connection restored.")
            }
            offTicks = 0
            if (lastPing > 400) slowTicks++ else slowTicks = 0
            if (slowTicks >= 4 && !slowNotified) {
                slowNotified = true
                alert(22, "Connection very slow", "Ping is very high. Move closer to the router or tower.")
            }
            if (slowTicks == 0) slowNotified = false
        }
    }

    private fun doPing() {
        if (pinging) return
        pinging = true
        Thread {
            try {
                val t = System.nanoTime()
                Socket().use { it.connect(InetSocketAddress("1.1.1.1", 443), 2500) }
                val ms = (System.nanoTime() - t) / 1e6
                synchronized(pings) {
                    pings.add(ms)
                    if (pings.size > 10) pings.removeAt(0)
                }
                lastPing = ms
            } catch (e: Exception) {
                lastPing = -1.0
                synchronized(pings) { pings.clear() }
            }
            pinging = false
        }.start()
    }

    private fun stability(): String {
        if (lastPing < 0) return "No internet"
        val list = synchronized(pings) { ArrayList(pings) }
        if (list.size < 3) return "Measuring"
        val jit = list.zipWithNext { a, b -> Math.abs(a - b) }.average()
        return if (jit < 15 && lastPing < 100) "Stable" else if (jit < 40) "OK" else "Unstable"
    }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val dt = ((now - lastT) / 1000.0).coerceAtLeast(0.5)
        val down = ((rx - lastRx) / dt).coerceAtLeast(0.0)
        val up = ((tx - lastTx) / dt).coerceAtLeast(0.0)
        lastRx = rx
        lastTx = tx
        lastT = now
        tickCount++
        val keep = getSharedPreferences("rnb", MODE_PRIVATE).getBoolean("boost_keep", true)
        val every = if (keep) 3 else 10
        if (tickCount % every == 1) doPing()
        checkDrop()
        val pingTxt = if (lastPing < 0) "Ping --" else String.format(Locale.US, "Ping %.0f ms", lastPing)
        val title = "⬇ ${UI.fmt(down.toLong())}/s   ⬆ ${UI.fmt(up.toLong())}/s"
        val text = "$pingTxt • ${stability()} • ${UI.netType(this)}"
        val key = "$title|$text|${String.format(Locale.US, "%.1f", down * 8 / 1e6)}"
        if (key == lastKey) return
        lastKey = key
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(11, build(title, text, down * 8 / 1e6))
    }

    @Suppress("DEPRECATION")
    private fun stopAll() {
        running = false
        h.removeCallbacksAndMessages(null)
        try { wifiLock?.release() } catch (e: Exception) { }
        wifiLock = null
        getSharedPreferences("rnb", MODE_PRIVATE).edit().putBoolean("boost_on", false).apply()
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        try { wifiLock?.release() } catch (e: Exception) { }
        super.onDestroy()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (c.getSharedPreferences("rnb", Context.MODE_PRIVATE).getBoolean("boost_on", false)) {
            try {
                ContextCompat.startForegroundService(c, Intent(c, BoosterService::class.java))
            } catch (e: Exception) { }
        }
    }
}

class BoosterActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 5)
        }
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val p = UI.page(this, "Booster")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val on = sp.getBoolean("boost_on", false)
        p.addView(UI.text(this, "Booster: ${if (on) "ON" else "OFF"}", 22f, if (on) "#1BAA4B" else "#F4F8FC", true))
        val btn = UI.button(this, if (on) "TURN OFF BOOSTER" else "TURN ON BOOSTER", if (on) "#B3261E" else "#1BAA4B")
        btn.setOnClickListener {
            if (on) {
                startService(Intent(this, BoosterService::class.java).setAction("STOP"))
            } else {
                ContextCompat.startForegroundService(this, Intent(this, BoosterService::class.java))
            }
            Handler(Looper.getMainLooper()).postDelayed({ build() }, 800)
        }
        p.addView(btn)
        p.addView(UI.text(this, "When ON, a live speed number stays in the status bar. Pull the notification down to see download, upload, ping and stability. It keeps running until you press STOP.", 13f, "#E7EDF4"))

        fun sw(label: String, key: String) {
            val s = Switch(this)
            s.text = UI.tr(this, label)
            s.setTextColor(Color.WHITE)
            s.isChecked = sp.getBoolean(key, true)
            s.setOnCheckedChangeListener { _, c -> sp.edit().putBoolean(key, c).apply() }
            p.addView(s)
        }
        sw("Keep connection active (small pings)", "boost_keep")
        sw("Wi-Fi low-latency lock", "boost_lock")
        sw("Alert when internet drops or is very slow", "al_drop")
        p.addView(UI.text(this, "After changing a switch, turn the booster off and on.", 12f, "#E7EDF4"))

        val bat = UI.button(this, "ALLOW TO RUN IN BACKGROUND", "#087BCE")
        bat.setOnClickListener { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
        p.addView(bat)
        p.addView(UI.text(this, "In that list choose All apps, find RAHGEER NET BOOSTER and select Don't optimize. This stops the phone from closing the booster.", 12f, "#E7EDF4"))
        p.addView(UI.text(this, "Honest note: the booster cannot raise your ISP speed, give one app more bandwidth than another, or fix a weak tower signal. It reduces delays and shows you live speed and stability.", 12f, "#E7EDF4"))
    }
}
