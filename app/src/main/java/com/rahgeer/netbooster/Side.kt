package com.rahgeer.netbooster

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.net.InetSocketAddress
import java.net.Socket

class SwipeService : AccessibilityService() {
    companion object {
        @Volatile
        var inst: SwipeService? = null
    }

    override fun onServiceConnected() {
        inst = this
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(i: Intent?): Boolean {
        inst = null
        return super.onUnbind(i)
    }

    fun swipeUp() {
        val dm = resources.displayMetrics
        val x = dm.widthPixels / 2f
        val p = Path()
        p.moveTo(x, dm.heightPixels * 0.75f)
        p.lineTo(x, dm.heightPixels * 0.25f)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 250))
            .build()
        dispatchGesture(g, null, null)
    }
}

class OverlayService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var box: LinearLayout? = null
    private var panel: View? = null
    private var handle: View? = null
    private var lp: WindowManager.LayoutParams? = null
    private var pingTv: TextView? = null
    private var autoTv: TextView? = null
    private var panelOpen = false
    private var left = false
    private var autoSec = 0
    private val steps = listOf(0, 15, 30, 60, 300, 600, 1200, 1800, 2400, 3000, 3600)

    private val pingLoop = object : Runnable {
        override fun run() {
            if (panelOpen) {
                Thread {
                    val ms = ping()
                    h.post { pingTv?.text = if (ms < 0) "Ping --" else "Ping ${ms.toInt()} ms" }
                }.start()
            }
            h.postDelayed(this, 2000)
        }
    }

    private val autoLoop = object : Runnable {
        override fun run() {
            if (autoSec > 0) {
                swipe()
                h.postDelayed(this, autoSec * 1000L)
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun ping(): Double {
        return try {
            val t = System.nanoTime()
            Socket().use { it.connect(InetSocketAddress("1.1.1.1", 443), 2000) }
            (System.nanoTime() - t) / 1e6
        } catch (e: Exception) {
            -1.0
        }
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") {
            shutdown()
            return START_NOT_STICKY
        }
        if (box != null) return START_STICKY
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("rnb_side", "Side panel", NotificationManager.IMPORTANCE_LOW))
        }
        val stop = PendingIntent.getService(this, 2, Intent(this, OverlayService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "rnb_side")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Side panel is on")
            .addAction(0, "STOP", stop)
            .setOngoing(true)
            .setSilent(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(12, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(12, n)
        }
        build()
        return START_STICKY
    }

    private fun addBtn(pn: LinearLayout, label: String, color: String, action: (TextView) -> Unit): TextView {
        val t = TextView(this)
        t.text = label
        t.setTextColor(Color.WHITE)
        t.textSize = 13f
        t.gravity = Gravity.CENTER
        t.setPadding(dp(10), dp(8), dp(10), dp(8))
        val g = GradientDrawable()
        g.setColor(Color.parseColor(color))
        g.cornerRadius = dp(12).toFloat()
        t.background = g
        t.setOnClickListener { action(t) }
        val p = LinearLayout.LayoutParams(-1, -2)
        p.setMargins(0, dp(3), 0, dp(3))
        pn.addView(t, p)
        return t
    }

    private fun arrange() {
        val b = box ?: return
        val pv = panel ?: return
        val hv = handle ?: return
        b.removeAllViews()
        if (left) {
            b.addView(hv, LinearLayout.LayoutParams(dp(14), dp(90)))
            b.addView(pv, LinearLayout.LayoutParams(-2, -2))
        } else {
            b.addView(pv, LinearLayout.LayoutParams(-2, -2))
            b.addView(hv, LinearLayout.LayoutParams(dp(14), dp(90)))
        }
    }

    @Suppress("DEPRECATION")
    private fun build() {
        val w = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        wm = w
        val b = LinearLayout(this)
        b.orientation = LinearLayout.HORIZONTAL
        b.gravity = Gravity.CENTER_VERTICAL

        val pn = LinearLayout(this)
        pn.orientation = LinearLayout.VERTICAL
        pn.setPadding(dp(8), dp(8), dp(8), dp(8))
        val pt = TextView(this)
        pt.text = "Ping --"
        pt.setTextColor(Color.parseColor("#24C9F5"))
        pt.textSize = 14f
        pt.gravity = Gravity.CENTER
        pn.addView(pt)
        pingTv = pt

        addBtn(pn, "🚀 BOOST", "#1BAA4B") { boost() }
        addBtn(pn, "📶 STABILIZE", "#087BCE") {
            try {
                ContextCompat.startForegroundService(this, Intent(this, BoosterService::class.java))
                Toast.makeText(this, "Stabilizer on", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) { }
        }
        addBtn(pn, "👆 AUTO CLICKER", "#087BCE") { startClicker() }
        addBtn(pn, "⬆ SWIPE UP", "#0B2A4F") { swipe() }
        autoTv = addBtn(pn, "▶ AUTO: OFF", "#0B2A4F") { cycleAuto() }
        addBtn(pn, "📱 RAHGEER", "#087BCE") { open(packageName) }
        addBtn(pn, "WhatsApp", "#0B2A4F") { open("com.whatsapp") }
        addBtn(pn, "Facebook", "#0B2A4F") { open("com.facebook.katana") }
        addBtn(pn, "Instagram", "#0B2A4F") { open("com.instagram.android") }
        addBtn(pn, "YouTube", "#0B2A4F") { open("com.google.android.youtube") }
        addBtn(pn, "🌐 Chrome", "#0B2A4F") { open("com.android.chrome") }
        addBtn(pn, "⚙ Settings", "#0B2A4F") {
            val i = Intent(Settings.ACTION_SETTINGS)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
            setOpen(false)
        }
        addBtn(pn, "✖ CLOSE", "#B3261E") { shutdown() }

        val sc = ScrollView(this)
        sc.addView(pn)
        val pg = GradientDrawable()
        pg.setColor(Color.parseColor("#F0081B35"))
        pg.cornerRadius = dp(16).toFloat()
        pg.setStroke(dp(1), Color.parseColor("#24C9F5"))
        sc.background = pg
        sc.visibility = View.GONE
        panel = sc

        val hv = View(this)
        val hg = GradientDrawable()
        hg.setColor(Color.parseColor("#CC24C9F5"))
        hg.cornerRadius = dp(7).toFloat()
        hv.background = hg
        handle = hv

        val dm = resources.displayMetrics
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val l = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        left = getSharedPreferences("rnb", MODE_PRIVATE).getBoolean("side_left", false)
        l.gravity = Gravity.TOP or (if (left) Gravity.START else Gravity.END)
        l.x = 0
        l.y = getSharedPreferences("rnb", MODE_PRIVATE).getInt("side_y", dm.heightPixels / 3)
        lp = l

        var downX = 0f
        var downY = 0f
        var startY = 0
        var moved = false
        hv.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    startY = l.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) moved = true
                    if (moved) {
                        l.y = (startY + dy).toInt().coerceIn(0, dm.heightPixels - dp(120))
                        val nowLeft = e.rawX < dm.widthPixels / 2f
                        if (nowLeft != left) {
                            left = nowLeft
                            arrange()
                            l.gravity = Gravity.TOP or (if (left) Gravity.START else Gravity.END)
                            downX = e.rawX
                            downY = e.rawY
                            startY = l.y
                        }
                        try { w.updateViewLayout(b, l) } catch (ex: Exception) { }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        setOpen(!panelOpen)
                    } else {
                        getSharedPreferences("rnb", MODE_PRIVATE).edit().putInt("side_y", l.y).putBoolean("side_left", left).apply()
                    }
                }
            }
            true
        }
        box = b
        arrange()
        try {
            w.addView(b, l)
            getSharedPreferences("rnb", MODE_PRIVATE).edit().putBoolean("side_on", true).apply()
            h.postDelayed(pingLoop, 2000)
        } catch (e: Exception) {
            Toast.makeText(this, "Allow draw over apps first", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    private fun setOpen(o: Boolean) {
        panelOpen = o
        panel?.visibility = if (o) View.VISIBLE else View.GONE
        val l = lp
        if (l != null) {
            val maxH = (resources.displayMetrics.heightPixels * 0.8f).toInt()
            panel?.layoutParams = LinearLayout.LayoutParams(-2, if (o) maxH.coerceAtMost(dp(560)) else -2)
        }
        try { wm?.updateViewLayout(box, lp) } catch (e: Exception) { }
    }

    private fun free(am: ActivityManager): Long {
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.availMem
    }

    private fun boost() {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val before = free(am)
        for (a in packageManager.getInstalledApplications(0)) {
            if (a.packageName != packageName && (a.flags and ApplicationInfo.FLAG_SYSTEM) == 0) {
                am.killBackgroundProcesses(a.packageName)
            }
        }
        h.postDelayed({
            val d = free(am) - before
            Toast.makeText(this, if (d > 0) "Freed ${UI.fmt(d)}" else "Done", Toast.LENGTH_SHORT).show()
        }, 1500)
    }

    private fun startClicker() {
        if (AutoService.inst == null) {
            Toast.makeText(this, "Enable RAHGEER Auto Toggle in Accessibility first", Toast.LENGTH_LONG).show()
        }
        try {
            ContextCompat.startForegroundService(this, Intent(this, ClickerService::class.java))
        } catch (e: Exception) { }
        setOpen(false)
    }

    private fun swipe() {
        val s = SwipeService.inst
        if (s == null) {
            Toast.makeText(this, "Turn on Accessibility: RAHGEER Swipe", Toast.LENGTH_LONG).show()
        } else {
            s.swipeUp()
        }
    }

    private fun label(s: Int): String = if (s == 0) "OFF" else if (s < 60) "${s}s" else "${s / 60} min"

    private fun cycleAuto() {
        val i = steps.indexOf(autoSec)
        autoSec = steps[(i + 1) % steps.size]
        autoTv?.text = if (autoSec == 0) "▶ AUTO: OFF" else "⏸ AUTO: ${label(autoSec)}"
        h.removeCallbacks(autoLoop)
        if (autoSec > 0) {
            if (SwipeService.inst == null) {
                Toast.makeText(this, "Turn on Accessibility: RAHGEER Swipe", Toast.LENGTH_LONG).show()
            }
            h.postDelayed(autoLoop, autoSec * 1000L)
        }
    }

    private fun open(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) {
            Toast.makeText(this, "Not installed", Toast.LENGTH_SHORT).show()
        } else {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
            setOpen(false)
        }
    }

    private fun shutdown() {
        h.removeCallbacksAndMessages(null)
        try {
            box?.let { wm?.removeView(it) }
        } catch (e: Exception) { }
        box = null
        getSharedPreferences("rnb", MODE_PRIVATE).edit().putBoolean("side_on", false).apply()
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        try {
            box?.let { wm?.removeView(it) }
        } catch (e: Exception) { }
        box = null
        super.onDestroy()
    }
}

class SideActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 9)
        }
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        val p = UI.page(this, "Side Panel")
        val canDraw = Settings.canDrawOverlays(this)
        val swipeOn = SwipeService.inst != null
        p.addView(UI.text(this, "A thin bar stays over any app. Drag it up or down, and drop it on the left or right edge. Tap it to open Boost, ping, Auto Clicker, quick apps and reel swipe. AUTO time: 15s, 30s, 1, 5, 10, 20, 30, 40, 50, 60 min.", 13f, "#E7EDF4"))
        p.addView(UI.text(this, "Draw over apps: ${if (canDraw) "ON" else "OFF"}\nReel swipe (Accessibility): ${if (swipeOn) "ON" else "OFF"}", 15f, "#24C9F5", true))

        val b1 = UI.button(this, "1. ALLOW DRAW OVER APPS", "#087BCE")
        b1.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        val b2 = UI.button(this, "2. START SIDE PANEL", "#1BAA4B")
        b2.setOnClickListener {
            if (Settings.canDrawOverlays(this)) {
                ContextCompat.startForegroundService(this, Intent(this, OverlayService::class.java))
            } else {
                Toast.makeText(this, "Do step 1 first", Toast.LENGTH_LONG).show()
            }
        }
        val b3 = UI.button(this, "3. (OPTIONAL) ENABLE REEL SWIPE", "#0B2A4F")
        b3.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        val b4 = UI.button(this, "STOP SIDE PANEL", "#B3261E")
        b4.setOnClickListener {
            startService(Intent(this, OverlayService::class.java).setAction("STOP"))
        }
        p.addView(b1)
        p.addView(b2)
        p.addView(b3)
        p.addView(b4)
        p.addView(UI.text(this, "Step 3: in Accessibility settings open Downloaded apps (or Installed apps), choose RAHGEER Swipe and turn it on. This service only performs the upward swipe you ask for and does not read your screen.", 12f, "#E7EDF4"))
        p.addView(UI.text(this, "The app cannot know when a reel ends, so pick a time near your reel length.", 12f, "#E7EDF4"))
    }
}
