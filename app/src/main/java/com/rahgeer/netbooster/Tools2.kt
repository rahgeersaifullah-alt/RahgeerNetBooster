package com.rahgeer.netbooster

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.Locale

class NetInfoActivity : AppCompatActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Network Info")
        val card = UI.card(this)
        val tv = UI.text(this, "", 14f)
        val ip = UI.text(this, "Public IP: loading...", 14f, "#24C9F5", true)
        card.addView(tv)
        card.addView(ip)
        p.addView(card)

        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val lp = cm.getLinkProperties(cm.activeNetwork)
        val sb = StringBuilder()
        sb.append("Network: ${UI.netType(this)}\n")
        if (lp == null) {
            sb.append("No active network.\n")
        } else {
            sb.append("Interface: ${lp.interfaceName ?: "-"}\n")
            sb.append("Local IP: ${lp.linkAddresses.joinToString { it.address.hostAddress ?: "" }.ifEmpty { "-" }}\n")
            val gw = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway != null }?.gateway?.hostAddress
            sb.append("Gateway: ${gw ?: "-"}\n")
            sb.append("DNS: ${lp.dnsServers.joinToString { it.hostAddress ?: "" }.ifEmpty { "-" }}\n")
            if (Build.VERSION.SDK_INT >= 28) {
                sb.append("Private DNS: ${if (lp.isPrivateDnsActive) "ON" else "OFF"}\n")
            }
        }
        if (UI.netType(this) == "Wi-Fi") {
            try {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val i = wm.connectionInfo
                sb.append("Wi-Fi signal: ${i.rssi} dBm\nLink speed: ${i.linkSpeed} Mbps\nFrequency: ${i.frequency} MHz\n")
            } catch (e: Exception) { }
        }
        tv.text = sb.toString()

        Thread {
            val r = try {
                val c = URL("https://api.ipify.org").openConnection() as HttpURLConnection
                c.connectTimeout = 6000
                c.readTimeout = 6000
                val s = c.inputStream.bufferedReader().readText().trim()
                c.disconnect()
                s
            } catch (e: Exception) {
                "not available"
            }
            runOnUiThread { ip.text = "Public IP: $r" }
        }.start()
        p.addView(UI.text(this, "Public IP is fetched from api.ipify.org when you open this screen.", 12f, "#E7EDF4"))
    }
}

class PingToolActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Ping Tool")
        val et = EditText(this)
        et.setText("google.com")
        et.setTextColor(Color.WHITE)
        et.isSingleLine = true
        et.background = UI.bg(this, "#0B2A4F", "#087BCE")
        et.setPadding(UI.dp(this, 12), UI.dp(this, 10), UI.dp(this, 12), UI.dp(this, 10))
        val btn = UI.button(this, "START PING", "#087BCE")
        val out = UI.text(this, "Uses TCP connection time on port 443. Normal ICMP ping is not allowed for apps on Android.", 13f, "#E7EDF4")
        p.addView(et)
        p.addView(btn)
        p.addView(out)
        btn.setOnClickListener {
            val host = et.text.toString().trim().removePrefix("https://").removePrefix("http://").substringBefore("/")
            if (host.isEmpty()) {
                out.text = "Type a website name first."
                return@setOnClickListener
            }
            btn.isEnabled = false
            out.text = "Pinging..."
            Thread {
                val addr = try { InetAddress.getByName(host) } catch (e: Exception) { null }
                if (addr == null) {
                    runOnUiThread { out.text = "Cannot find $host"; btn.isEnabled = true }
                    return@Thread
                }
                val times = ArrayList<Double>()
                var lost = 0
                repeat(10) {
                    try {
                        val t = System.nanoTime()
                        Socket().use { it.connect(InetSocketAddress(addr, 443), 2000) }
                        times.add((System.nanoTime() - t) / 1e6)
                    } catch (e: Exception) {
                        lost++
                    }
                    Thread.sleep(300)
                }
                val msg = if (times.isEmpty()) {
                    "No reply from $host (packet loss 100%)"
                } else {
                    val jit = if (times.size > 1) times.zipWithNext { a, c -> Math.abs(a - c) }.average() else 0.0
                    String.format(Locale.US,
                        "%s (%s)\nBest: %.0f ms\nAverage: %.0f ms\nWorst: %.0f ms\nJitter: %.1f ms\nPacket loss: %d%%",
                        host, addr.hostAddress, times.minOrNull() ?: 0.0, times.average(), times.maxOrNull() ?: 0.0, jit, lost * 10)
                }
                runOnUiThread { out.text = msg; btn.isEnabled = true }
            }.start()
        }
    }
}

class WifiScanActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        build()
    }

    private fun chan(f: Int): Int = when {
        f == 2484 -> 14
        f in 2412..2472 -> (f - 2412) / 5 + 1
        f in 5000..5900 -> (f - 5000) / 5
        f >= 5955 -> (f - 5950) / 5
        else -> 0
    }

    private fun sec(c: String): String = when {
        c.contains("SAE") -> "WPA3"
        c.contains("WPA2") -> "WPA2"
        c.contains("WPA") -> "WPA"
        c.contains("WEP") -> "WEP"
        else -> "Open"
    }

    @Suppress("DEPRECATION")
    private fun build() {
        val p = UI.page(this, "Wi-Fi Scanner")
        val ok = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!ok) {
            p.addView(UI.text(this, "Android needs the Location permission to let apps scan nearby Wi-Fi. The app does not read your location.", 13f, "#E7EDF4"))
            val g = UI.button(this, "ALLOW", "#087BCE")
            g.setOnClickListener {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 41)
            }
            p.addView(g)
            return
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        try { wm.startScan() } catch (e: Exception) { }
        val list = try { wm.scanResults.toList() } catch (e: Exception) { emptyList() }
        val again = UI.button(this, "SCAN AGAIN", "#087BCE")
        again.setOnClickListener { build() }
        p.addView(again)
        if (list.isEmpty()) {
            p.addView(UI.text(this, "No networks found. Switch Location ON in phone settings, turn Wi-Fi ON and press SCAN AGAIN.", 13f, "#E7EDF4"))
            return
        }
        val l24 = list.filter { it.frequency < 3000 }
        val l5 = list.filter { it.frequency >= 4900 }
        val rec = StringBuilder("Networks found: ${list.size}  (2.4 GHz: ${l24.size}, 5 GHz: ${l5.size})\n")
        if (l24.isNotEmpty()) {
            val best = listOf(1, 6, 11).minByOrNull { c -> l24.count { Math.abs(chan(it.frequency) - c) <= 4 } } ?: 1
            rec.append("Least crowded 2.4 GHz channel: $best\nSet this channel in your router if your Wi-Fi is slow.\n")
        }
        if (l5.isNotEmpty()) rec.append("5 GHz is available nearby: it is usually faster and less crowded at short range.")
        val card = UI.card(this)
        card.addView(UI.text(this, rec.toString(), 13f))
        p.addView(card)
        for (r in list.sortedByDescending { it.level }.take(30)) {
            val name = if (r.SSID.isNullOrEmpty()) "(hidden)" else r.SSID
            val c = UI.card(this)
            c.addView(UI.text(this, name, 14f, "#24C9F5", true))
            c.addView(UI.text(this, "${r.level} dBm • Channel ${chan(r.frequency)} • ${if (r.frequency < 3000) "2.4" else "5/6"} GHz • ${sec(r.capabilities ?: "")}", 12f))
            p.addView(c)
        }
    }
}

class FloatMeterService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var tv: TextView? = null
    private var lastRx = 0L
    private var lastTx = 0L
    private val loop = object : Runnable {
        override fun run() {
            tick()
            h.postDelayed(this, 1000)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") {
            shutdown()
            return START_NOT_STICKY
        }
        if (tv != null) return START_STICKY
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("rnb_meter", "Speed meter", NotificationManager.IMPORTANCE_LOW))
        }
        val stop = PendingIntent.getService(this, 3, Intent(this, FloatMeterService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "rnb_meter")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Floating speed meter is on")
            .addAction(0, "STOP", stop)
            .setOngoing(true)
            .setSilent(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(13, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(13, n)
        }
        build()
        return START_STICKY
    }

    @Suppress("DEPRECATION")
    private fun build() {
        val w = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = w
        val t = TextView(this)
        t.text = "⬇ 0   ⬆ 0"
        t.textSize = 12f
        t.setTextColor(Color.WHITE)
        t.setPadding(dp(10), dp(6), dp(10), dp(6))
        val g = GradientDrawable()
        g.setColor(Color.parseColor("#CC081B35"))
        g.cornerRadius = dp(12).toFloat()
        g.setStroke(dp(1), Color.parseColor("#24C9F5"))
        t.background = g
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val l = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        l.gravity = Gravity.TOP or Gravity.START
        l.x = sp.getInt("meter_x", dp(8))
        l.y = sp.getInt("meter_y", dp(80))
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        t.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startX = l.x
                    startY = l.y
                }
                MotionEvent.ACTION_MOVE -> {
                    l.x = (startX + (e.rawX - downX)).toInt().coerceAtLeast(0)
                    l.y = (startY + (e.rawY - downY)).toInt().coerceAtLeast(0)
                    try { w.updateViewLayout(t, l) } catch (ex: Exception) { }
                }
                MotionEvent.ACTION_UP -> {
                    sp.edit().putInt("meter_x", l.x).putInt("meter_y", l.y).apply()
                }
            }
            true
        }
        try {
            w.addView(t, l)
            tv = t
            lastRx = TrafficStats.getTotalRxBytes()
            lastTx = TrafficStats.getTotalTxBytes()
            sp.edit().putBoolean("meter_on", true).apply()
            h.post(loop)
        } catch (e: Exception) {
            Toast.makeText(this, "Allow draw over apps first", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun tick() {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        tv?.text = "⬇ ${UI.fmt(rx - lastRx)}/s   ⬆ ${UI.fmt(tx - lastTx)}/s"
        lastRx = rx
        lastTx = tx
    }

    @Suppress("DEPRECATION")
    private fun shutdown() {
        h.removeCallbacksAndMessages(null)
        try { tv?.let { wm?.removeView(it) } } catch (e: Exception) { }
        tv = null
        getSharedPreferences("rnb", MODE_PRIVATE).edit().putBoolean("meter_on", false).apply()
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        try { tv?.let { wm?.removeView(it) } } catch (e: Exception) { }
        tv = null
        super.onDestroy()
    }
}

class FloatMeterActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val p = UI.page(this, "Floating Speed Meter")
        p.addView(UI.text(this, "A small box shows your live speed over every app. Drag it anywhere on the screen.", 13f, "#E7EDF4"))
        p.addView(UI.text(this, "Draw over apps: ${if (Settings.canDrawOverlays(this)) "ON" else "OFF"}", 15f, "#24C9F5", true))
        val b1 = UI.button(this, "1. ALLOW DRAW OVER APPS", "#087BCE")
        b1.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        val b2 = UI.button(this, "2. START METER", "#1BAA4B")
        b2.setOnClickListener {
            if (Settings.canDrawOverlays(this)) {
                ContextCompat.startForegroundService(this, Intent(this, FloatMeterService::class.java))
            } else {
                Toast.makeText(this, "Do step 1 first", Toast.LENGTH_LONG).show()
            }
        }
        val b3 = UI.button(this, "STOP METER", "#B3261E")
        b3.setOnClickListener { startService(Intent(this, FloatMeterService::class.java).setAction("STOP")) }
        p.addView(b1)
        p.addView(b2)
        p.addView(b3)
    }
}
