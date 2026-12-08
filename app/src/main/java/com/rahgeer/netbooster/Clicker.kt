package com.rahgeer.netbooster

import android.accessibilityservice.GestureDescription
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class CkAct(
    var type: Int,
    var x: Float,
    var y: Float,
    var x2: Float,
    var y2: Float,
    var clicks: Int = 1,
    var waitMs: Long = 1000L
)

object Ck {
    fun load(c: Context): ArrayList<CkAct> {
        val out = ArrayList<CkAct>()
        val s = c.getSharedPreferences("rnb", Context.MODE_PRIVATE).getString("ck_acts", "") ?: ""
        for (p in s.split(";")) {
            val f = p.split(",")
            if (f.size >= 5) {
                try {
                    val a = CkAct(f[0].toInt(), f[1].toFloat(), f[2].toFloat(), f[3].toFloat(), f[4].toFloat())
                    if (f.size >= 7) {
                        a.clicks = f[5].toInt()
                        a.waitMs = f[6].toLong()
                    } else {
                        a.waitMs = if (a.type == 1) 1500L else 1000L
                    }
                    out.add(a)
                } catch (e: Exception) { }
            }
        }
        return out
    }

    fun save(c: Context, list: List<CkAct>) {
        c.getSharedPreferences("rnb", Context.MODE_PRIVATE).edit()
            .putString("ck_acts", list.joinToString(";") { "${it.type},${it.x},${it.y},${it.x2},${it.y2},${it.clicks},${it.waitMs}" })
            .apply()
    }

    fun fmt(h24: Int, m: Int, is24: Boolean): String {
        if (is24) return String.format(Locale.US, "%02d:%02d", h24, m)
        val h = if (h24 % 12 == 0) 12 else h24 % 12
        return String.format(Locale.US, "%d:%02d %s", h, m, if (h24 >= 12) "PM" else "AM")
    }

    fun nextAt(h24: Int, m: Int): Long {
        val after = System.currentTimeMillis()
        val c = Calendar.getInstance()
        c.timeInMillis = after
        c.set(Calendar.HOUR_OF_DAY, h24)
        c.set(Calendar.MINUTE, m)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= after + 1000) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    private fun pi(c: Context): PendingIntent {
        val i = Intent(c, ClickerService::class.java).setAction("RUN")
        val f = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (Build.VERSION.SDK_INT >= 26) PendingIntent.getForegroundService(c, 91, i, f)
        else PendingIntent.getService(c, 91, i, f)
    }

    fun cancel(c: Context) {
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi(c))
        c.getSharedPreferences("rnb", Context.MODE_PRIVATE).edit().putBoolean("ck_timer", false).remove("ck_next").apply()
    }

    fun scheduleAt(c: Context, at: Long) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c))
        } catch (e: Exception) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c))
        }
        c.getSharedPreferences("rnb", Context.MODE_PRIVATE).edit().putBoolean("ck_timer", true).putLong("ck_next", at).apply()
    }

    fun schedule(c: Context) {
        val sp = c.getSharedPreferences("rnb", Context.MODE_PRIVATE)
        scheduleAt(c, nextAt(sp.getInt("ck_sh", 0), sp.getInt("ck_sm", 0)))
    }
}

class ClickerService : Service() {
    class Mk(val act: CkAct, val end: Boolean, val view: TextView, val lp: WindowManager.LayoutParams)

    companion object {
        @Volatile
        var inst: ClickerService? = null
    }

    private val h = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private val acts = ArrayList<CkAct>()
    private val mks = ArrayList<Mk>()
    private var panel: View? = null
    private var bubble: TextView? = null
    private var startBtn: TextView? = null
    private var running = false
    private var collapsed = false
    private var ready = false
    private var stopAt = 0L
    private var repeat = 1
    private val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        inst = this
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(m: String) {
        Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    }

    private fun prefs() = getSharedPreferences("rnb", MODE_PRIVATE)

    private fun foreground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("rnb_click", "Auto clicker", NotificationManager.IMPORTANCE_LOW))
        }
        val stop = PendingIntent.getService(this, 92, Intent(this, ClickerService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "rnb_click")
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Auto clicker is on")
            .addAction(0, "STOP", stop)
            .setOngoing(true)
            .setSilent(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(16, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(16, n)
        }
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        foreground()
        when (i?.action) {
            "STOP" -> {
                shutdown()
                return START_NOT_STICKY
            }
            "RUN" -> {
                init()
                val sp = prefs()
                if (sp.getBoolean("ck_timer", false)) {
                    collapsed = true
                    refreshUi()
                    beginRun()
                    if (sp.getBoolean("ck_daily", false)) Ck.schedule(this)
                    else sp.edit().putBoolean("ck_timer", false).remove("ck_next").apply()
                }
            }
            else -> init()
        }
        return START_STICKY
    }

    fun reload() {
        h.post {
            if (running) return@post
            acts.clear()
            acts.addAll(Ck.load(this))
            if (ready) rebuildMarkers()
        }
    }

    private fun init() {
        if (ready) return
        acts.clear()
        acts.addAll(Ck.load(this))
        if (!Settings.canDrawOverlays(this)) {
            toast("Allow draw over apps first")
            return
        }
        ready = true
        buildPanel()
        buildBubble()
        rebuildMarkers()
        prefs().edit().putBoolean("ck_on", true).apply()
    }

    private fun save() {
        Ck.save(this, acts)
    }

    private fun lp(w: Int, hh: Int): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE
        val l = WindowManager.LayoutParams(w, hh, type, baseFlags, PixelFormat.TRANSLUCENT)
        l.gravity = Gravity.TOP or Gravity.START
        return l
    }

    private fun chip(label: String, color: String, action: () -> Unit): TextView {
        val t = TextView(this)
        t.text = label
        t.setTextColor(Color.WHITE)
        t.textSize = 12f
        t.gravity = Gravity.CENTER
        t.setPadding(dp(9), dp(8), dp(9), dp(8))
        val g = GradientDrawable()
        g.setColor(Color.parseColor(color))
        g.cornerRadius = dp(10).toFloat()
        t.background = g
        t.setOnClickListener { action() }
        val p = LinearLayout.LayoutParams(-2, -2)
        p.setMargins(dp(2), dp(3), dp(2), dp(3))
        t.layoutParams = p
        return t
    }

    private fun row(): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        return r
    }

    private fun buildPanel() {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(6), dp(6), dp(6), dp(6))
        val g = GradientDrawable()
        g.setColor(Color.parseColor("#EE081B35"))
        g.cornerRadius = dp(14).toFloat()
        g.setStroke(dp(1), Color.parseColor("#24C9F5"))
        col.background = g

        val handle = TextView(this)
        handle.text = "≡  AUTO CLICKER (drag here)"
        handle.setTextColor(Color.parseColor("#24C9F5"))
        handle.textSize = 12f
        handle.gravity = Gravity.CENTER
        handle.setPadding(dp(6), dp(6), dp(6), dp(6))
        col.addView(handle)

        val r1 = row()
        val r2 = row()
        r1.addView(chip("＋ TAP", "#087BCE") { addAct(0) })
        r1.addView(chip("＋ SWIPE", "#087BCE") { addAct(1) })
        val sb = chip("▶ START", "#1BAA4B") {
            if (running) stopRun("Stopped") else h.postDelayed({ beginRun() }, 400)
        }
        startBtn = sb
        r1.addView(sb)
        r2.addView(chip("↩ UNDO", "#0B2A4F") { undo() })
        r2.addView(chip("🗑 CLEAR", "#0B2A4F") { clearAll() })
        r2.addView(chip("🙈 HIDE", "#0B2A4F") {
            syncCoords()
            save()
            collapsed = true
            refreshUi()
        })
        r2.addView(chip("⚙", "#0B2A4F") {
            startActivity(Intent(this, ClickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        })
        r2.addView(chip("✖", "#B3261E") { shutdown() })
        col.addView(r1)
        col.addView(r2)

        val l = lp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
        l.x = dp(8)
        l.y = dp(120)
        var dx = 0f
        var dy = 0f
        var sx = 0
        var sy = 0
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX
                    dy = e.rawY
                    sx = l.x
                    sy = l.y
                }
                MotionEvent.ACTION_MOVE -> {
                    l.x = (sx + e.rawX - dx).toInt()
                    l.y = (sy + e.rawY - dy).toInt()
                    try { wm.updateViewLayout(col, l) } catch (ex: Exception) { }
                }
            }
            true
        }
        try {
            wm.addView(col, l)
            panel = col
        } catch (e: Exception) {
            toast("Could not show the controller")
        }
    }

    private fun buildBubble() {
        val size = dp(46)
        val t = TextView(this)
        t.text = "👆"
        t.textSize = 20f
        t.gravity = Gravity.CENTER
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(Color.parseColor("#E6087BCE"))
        g.setStroke(dp(2), Color.WHITE)
        t.background = g
        val dm = resources.displayMetrics
        val l = lp(size, size)
        l.x = prefs().getInt("ck_bx", dm.widthPixels - size - dp(4))
        l.y = prefs().getInt("ck_by", dp(220))
        var dx = 0f
        var dy = 0f
        var sx = 0
        var sy = 0
        var moved = false
        t.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX
                    dy = e.rawY
                    sx = l.x
                    sy = l.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.abs(e.rawX - dx) > dp(6) || Math.abs(e.rawY - dy) > dp(6)) moved = true
                    if (moved) {
                        l.x = (sx + e.rawX - dx).toInt().coerceIn(0, dm.widthPixels - size)
                        l.y = (sy + e.rawY - dy).toInt().coerceIn(0, dm.heightPixels - size)
                        try { wm.updateViewLayout(t, l) } catch (ex: Exception) { }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        if (running) {
                            stopRun("Stopped")
                        } else {
                            collapsed = false
                            refreshUi()
                        }
                    } else {
                        prefs().edit().putInt("ck_bx", l.x).putInt("ck_by", l.y).apply()
                    }
                }
            }
            true
        }
        t.visibility = View.GONE
        try {
            wm.addView(t, l)
            bubble = t
        } catch (e: Exception) { }
    }

    private fun refreshUi() {
        panel?.visibility = if (collapsed) View.GONE else View.VISIBLE
        bubble?.visibility = if (collapsed) View.VISIBLE else View.GONE
        bubble?.text = if (running) "⏹" else "👆"
        startBtn?.text = if (running) "⏹ STOP" else "▶ START"
        applyMarkers()
    }

    private fun applyMarkers() {
        val show = !collapsed && !running
        for (m in mks) {
            m.view.visibility = if (show) View.VISIBLE else View.INVISIBLE
            m.lp.flags = if (show) baseFlags else baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            try { wm.updateViewLayout(m.view, m.lp) } catch (e: Exception) { }
        }
    }

    private fun marker(label: String, color: String): TextView {
        val t = TextView(this)
        t.text = label
        t.setTextColor(Color.WHITE)
        t.textSize = 14f
        t.typeface = Typeface.DEFAULT_BOLD
        t.gravity = Gravity.CENTER
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(Color.parseColor(color))
        g.setStroke(dp(2), Color.WHITE)
        t.background = g
        t.alpha = 0.85f
        return t
    }

    private fun addMarkerView(a: CkAct, end: Boolean, label: String, color: String) {
        val size = dp(52)
        val dm = resources.displayMetrics
        val v = marker(label, color)
        val l = lp(size, size)
        val cx = if (end) a.x2 else a.x
        val cy = if (end) a.y2 else a.y
        l.x = (cx - size / 2f).toInt()
        l.y = (cy - size / 2f).toInt()
        var dx = 0f
        var dy = 0f
        var sx = 0
        var sy = 0
        var t0 = 0L
        var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX
                    dy = e.rawY
                    sx = l.x
                    sy = l.y
                    t0 = System.currentTimeMillis()
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (Math.abs(e.rawX - dx) > dp(6) || Math.abs(e.rawY - dy) > dp(6)) moved = true
                    l.x = (sx + e.rawX - dx).toInt().coerceIn(-size / 2, dm.widthPixels - size / 2)
                    l.y = (sy + e.rawY - dy).toInt().coerceIn(-size / 2, dm.heightPixels - size / 2)
                    try { wm.updateViewLayout(v, l) } catch (ex: Exception) { }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && System.currentTimeMillis() - t0 > 700) {
                        deleteAct(a)
                    } else {
                        syncCoords()
                        save()
                    }
                }
            }
            true
        }
        try {
            wm.addView(v, l)
            mks.add(Mk(a, end, v, l))
        } catch (e: Exception) { }
    }

    private fun addMarkers(a: CkAct) {
        val n = acts.indexOf(a) + 1
        if (a.type == 0) {
            addMarkerView(a, false, "$n", "#087BCE")
        } else {
            addMarkerView(a, false, "${n}S", "#1BAA4B")
            addMarkerView(a, true, "${n}E", "#B3261E")
        }
    }

    private fun clearMarkerViews() {
        for (m in mks) {
            try { wm.removeView(m.view) } catch (e: Exception) { }
        }
        mks.clear()
    }

    private fun rebuildMarkers() {
        clearMarkerViews()
        for (a in acts) addMarkers(a)
        applyMarkers()
    }

    private fun syncCoords() {
        for (m in mks) {
            val size = m.lp.width
            var cx = m.lp.x + size / 2f
            var cy = m.lp.y + size / 2f
            if (m.view.width > 0 && m.view.visibility == View.VISIBLE) {
                val loc = IntArray(2)
                m.view.getLocationOnScreen(loc)
                cx = loc[0] + m.view.width / 2f
                cy = loc[1] + m.view.height / 2f
            }
            if (m.end) {
                m.act.x2 = cx
                m.act.y2 = cy
            } else {
                m.act.x = cx
                m.act.y = cy
            }
        }
    }

    private fun addAct(type: Int) {
        if (running) {
            toast("Stop first")
            return
        }
        syncCoords()
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f + (acts.size % 6) * dp(30)
        val a = CkAct(type, cx, cy, cx, cy + dp(150), 1, if (type == 1) 1500L else 1000L)
        acts.add(a)
        addMarkers(a)
        save()
        applyMarkers()
    }

    private fun deleteAct(a: CkAct) {
        if (running) return
        syncCoords()
        acts.remove(a)
        rebuildMarkers()
        save()
        toast("Point removed, numbers updated")
    }

    private fun undo() {
        if (running || acts.isEmpty()) return
        deleteAct(acts[acts.size - 1])
    }

    private fun clearAll() {
        if (running) return
        acts.clear()
        rebuildMarkers()
        save()
    }

    private fun screenReady(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return pm.isInteractive && !km.isKeyguardLocked
    }

    private fun nextStop(): Long {
        val sp = prefs()
        if (!sp.getBoolean("ck_has_stop", false)) return 0L
        return Ck.nextAt(sp.getInt("ck_eh", 0), sp.getInt("ck_em", 0))
    }

    private fun beginRun() {
        if (running) return
        syncCoords()
        if (acts.isEmpty()) {
            toast("Add at least one point first")
            return
        }
        if (AutoService.inst == null) {
            toast("Enable RAHGEER Auto Toggle in Accessibility first")
            return
        }
        if (!screenReady()) {
            toast("Screen is off or locked, so the clicker did not start")
            return
        }
        repeat = prefs().getInt("ck_repeat", 1)
        stopAt = nextStop()
        running = true
        collapsed = true
        refreshUi()
        step(0, 0)
    }

    private fun gesture(s: AutoService, x1: Float, y1: Float, x2: Float, y2: Float, dur: Long) {
        val p = Path()
        p.moveTo(x1, y1)
        if (x2 != x1 || y2 != y1) p.lineTo(x2, y2)
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build()
        s.dispatchGesture(g, null, null)
    }

    private fun step(i: Int, round: Int) {
        if (!running) return
        if (stopAt > 0 && System.currentTimeMillis() >= stopAt) {
            stopRun("Stop time reached")
            return
        }
        val s = AutoService.inst
        if (s == null) {
            stopRun("Accessibility service is off")
            return
        }
        if (i >= acts.size) {
            stopRun("Done")
            return
        }
        val a = acts[i]
        var busyMs: Long
        if (a.type == 1) {
            gesture(s, a.x, a.y, a.x2, a.y2, 350L)
            busyMs = 350L
        } else {
            val n = a.clicks.coerceIn(1, 10)
            for (k in 0 until n) {
                h.postDelayed({
                    val sv = AutoService.inst
                    if (running && sv != null) gesture(sv, a.x, a.y, a.x, a.y, 60L)
                }, 200L * k)
            }
            busyMs = 200L * (n - 1) + 60L
        }
        val wait = a.waitMs.coerceAtLeast(100L)
        var ni = i + 1
        var nr = round
        if (ni >= acts.size) {
            ni = 0
            nr++
            if (repeat > 0 && nr >= repeat) {
                h.postDelayed({ stopRun("Done") }, busyMs + wait)
                return
            }
        }
        h.postDelayed({ step(ni, nr) }, busyMs + wait)
    }

    private fun stopRun(msg: String) {
        if (!running) return
        running = false
        h.removeCallbacksAndMessages(null)
        refreshUi()
        toast(msg)
    }

    private fun shutdown() {
        running = false
        h.removeCallbacksAndMessages(null)
        clearMarkerViews()
        panel?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        bubble?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        panel = null
        bubble = null
        ready = false
        prefs().edit().putBoolean("ck_on", false).apply()
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        clearMarkerViews()
        panel?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        bubble?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        panel = null
        bubble = null
        inst = null
        super.onDestroy()
    }
}

class ClickerActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun rowOf(items: List<Pair<String, () -> Unit>>, color: String = "#0B2A4F"): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        for ((t, a) in items) {
            val b = UI.button(this, t, color)
            b.textSize = 12f
            b.setOnClickListener { a() }
            val p = LinearLayout.LayoutParams(0, -2, 1f)
            p.setMargins(UI.dp(this, 2), 0, UI.dp(this, 2), 0)
            r.addView(b, p)
        }
        return r
    }

    private fun commit(list: List<CkAct>) {
        Ck.save(this, list)
        ClickerService.inst?.reload()
        build()
    }

    private fun pointsCard(p: LinearLayout) {
        val list = Ck.load(this)
        p.addView(UI.text(this, "Points (${list.size})", 16f, "#24C9F5", true))
        if (list.isEmpty()) {
            p.addView(UI.text(this, "No points yet. Show the controller, then press ＋TAP or ＋SWIPE.", 12f, "#E7EDF4"))
            return
        }
        for ((i, a) in list.withIndex()) {
            val c = UI.card(this)
            c.addView(UI.text(this, "#${i + 1}  ${if (a.type == 1) "SWIPE" else "TAP"}", 15f, "#24C9F5", true))
            val clicks = if (a.type == 0) "Clicks: ${a.clicks}     " else ""
            c.addView(UI.text(this, clicks + String.format(Locale.US, "Wait after: %.1f s", a.waitMs / 1000.0), 13f))
            val r1 = ArrayList<Pair<String, () -> Unit>>()
            if (a.type == 0) {
                r1.add("CLICKS −" to { a.clicks = (a.clicks - 1).coerceAtLeast(1); commit(list) })
                r1.add("CLICKS +" to { a.clicks = (a.clicks + 1).coerceAtMost(10); commit(list) })
            }
            r1.add("WAIT −" to { a.waitMs = (a.waitMs - 500L).coerceAtLeast(100L); commit(list) })
            r1.add("WAIT +" to { a.waitMs = a.waitMs + 500L; commit(list) })
            c.addView(rowOf(r1))
            val r2 = ArrayList<Pair<String, () -> Unit>>()
            r2.add("▲ UP" to {
                if (i > 0) {
                    val t = list[i]
                    list[i] = list[i - 1]
                    list[i - 1] = t
                }
                commit(list)
            })
            r2.add("▼ DOWN" to {
                if (i < list.size - 1) {
                    val t = list[i]
                    list[i] = list[i + 1]
                    list[i + 1] = t
                }
                commit(list)
            })
            r2.add("✖ DELETE" to { list.removeAt(i); commit(list) })
            c.addView(rowOf(r2))
            p.addView(c)
        }
    }

    private fun pick(sp: android.content.SharedPreferences, shKey: String, smKey: String, flag: String, is24: Boolean) {
        val h0 = sp.getInt(shKey, 7)
        val m0 = sp.getInt(smKey, 0)
        TimePickerDialog(this, { _, hh, mm ->
            sp.edit().putInt(shKey, hh).putInt(smKey, mm).putBoolean(flag, true).apply()
            build()
        }, h0, m0, is24).show()
    }

    private fun inMin(minutes: Int) {
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        sp.edit().putBoolean("ck_daily", false).apply()
        Ck.scheduleAt(this, System.currentTimeMillis() + minutes * 60000L)
        Toast.makeText(this, "Timer set", Toast.LENGTH_SHORT).show()
        build()
    }

    private fun build() {
        val p = UI.page(this, "Auto Clicker")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val is24 = sp.getBoolean("ck_24h", false)

        p.addView(UI.text(this, "Taps and swipes by itself, fully offline. Do not use it inside competitive games: automation can get your account banned.", 13f, "#E7EDF4"))
        val ok1 = Settings.canDrawOverlays(this)
        val ok2 = AutoService.inst != null
        p.addView(UI.text(this, "Draw over apps: ${if (ok1) "ON" else "OFF"}\nRAHGEER Auto Toggle service: ${if (ok2) "ON" else "OFF"}", 14f, "#24C9F5", true))

        val b1 = UI.button(this, "1. ALLOW DRAW OVER APPS", "#087BCE")
        b1.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        val b2 = UI.button(this, "2. ENABLE RAHGEER AUTO TOGGLE (ACCESSIBILITY)", "#087BCE")
        b2.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        val b3 = UI.button(this, "3. SHOW CONTROLLER", "#1BAA4B")
        b3.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Do step 1 first", Toast.LENGTH_LONG).show()
            } else {
                if (AutoService.inst == null) {
                    Toast.makeText(this, "Also do step 2, or the clicks will not work", Toast.LENGTH_LONG).show()
                }
                ContextCompat.startForegroundService(this, Intent(this, ClickerService::class.java))
            }
        }
        val b4 = UI.button(this, "HIDE CONTROLLER (STOP)", "#B3261E")
        b4.setOnClickListener { startService(Intent(this, ClickerService::class.java).setAction("STOP")) }
        p.addView(b1)
        p.addView(b2)
        p.addView(b3)
        p.addView(b4)
        p.addView(UI.text(this, "Use: press ＋TAP and drag the numbered circle onto a button. ＋SWIPE gives a green S (start) and a red E (end). Long-press a circle to remove that point. START hides the circles and leaves a small 👆 button on the edge; tap it to stop or to open the controller again.", 12f, "#E7EDF4"))

        pointsCard(p)

        val c1 = UI.card(this)
        val rep = sp.getInt("ck_repeat", 1)
        c1.addView(UI.text(this, "Run the list: " + (if (rep == 0) "until stopped" else if (rep == 1) "once" else "$rep times"), 15f, "#24C9F5", true))
        c1.addView(rowOf(listOf(
            "ONCE" to { sp.edit().putInt("ck_repeat", 1).apply(); build() },
            "2×" to { sp.edit().putInt("ck_repeat", 2).apply(); build() },
            "3×" to { sp.edit().putInt("ck_repeat", 3).apply(); build() },
            "5×" to { sp.edit().putInt("ck_repeat", 5).apply(); build() },
            "∞" to { sp.edit().putInt("ck_repeat", 0).apply(); build() }
        )))
        p.addView(c1)

        val c2 = UI.card(this)
        c2.addView(UI.text(this, "Timer", 16f, "#24C9F5", true))
        val sw24 = Switch(this)
        sw24.text = "24-hour clock (off = AM/PM)"
        sw24.setTextColor(Color.WHITE)
        sw24.isChecked = is24
        sw24.setOnCheckedChangeListener { _, c -> sp.edit().putBoolean("ck_24h", c).apply(); build() }
        c2.addView(sw24)

        val hasStart = sp.getBoolean("ck_has_start", false)
        val sTxt = if (hasStart) "START AT  ${Ck.fmt(sp.getInt("ck_sh", 0), sp.getInt("ck_sm", 0), is24)}   (tap to change)" else "SET START TIME"
        val sBtn = UI.button(this, sTxt, "#087BCE")
        sBtn.setOnClickListener { pick(sp, "ck_sh", "ck_sm", "ck_has_start", is24) }
        c2.addView(sBtn)

        val hasStop = sp.getBoolean("ck_has_stop", false)
        val eTxt = if (hasStop) "STOP AT  ${Ck.fmt(sp.getInt("ck_eh", 0), sp.getInt("ck_em", 0), is24)}   (tap to change)" else "SET STOP TIME (optional)"
        val eBtn = UI.button(this, eTxt, "#0B2A4F")
        eBtn.setOnClickListener { pick(sp, "ck_eh", "ck_em", "ck_has_stop", is24) }
        c2.addView(eBtn)
        if (hasStop) {
            val clr = UI.button(this, "CLEAR STOP TIME", "#0B2A4F")
            clr.setOnClickListener { sp.edit().putBoolean("ck_has_stop", false).apply(); build() }
            c2.addView(clr)
        }

        val daily = Switch(this)
        daily.text = "Repeat every day"
        daily.setTextColor(Color.WHITE)
        daily.isChecked = sp.getBoolean("ck_daily", false)
        daily.setOnCheckedChangeListener { _, c -> sp.edit().putBoolean("ck_daily", c).apply() }
        c2.addView(daily)

        val set = UI.button(this, "SET TIMER", "#1BAA4B")
        set.setOnClickListener {
            if (!sp.getBoolean("ck_has_start", false)) {
                Toast.makeText(this, "Set the start time first", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (Ck.load(this).isEmpty()) {
                Toast.makeText(this, "Add at least one point first", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            Ck.schedule(this)
            Toast.makeText(this, "Timer set", Toast.LENGTH_SHORT).show()
            build()
        }
        val cancel = UI.button(this, "CANCEL TIMER", "#B3261E")
        cancel.setOnClickListener {
            Ck.cancel(this)
            build()
        }
        c2.addView(set)
        c2.addView(cancel)

        c2.addView(UI.text(this, "Or start after:", 12f))
        c2.addView(rowOf(listOf(
            "5 min" to { inMin(5) },
            "10 min" to { inMin(10) },
            "30 min" to { inMin(30) },
            "1 hr" to { inMin(60) },
            "2 hr" to { inMin(120) }
        )))

        val nxt = sp.getLong("ck_next", 0L)
        if (sp.getBoolean("ck_timer", false) && nxt > System.currentTimeMillis()) {
            val f = if (is24) "dd MMM, HH:mm" else "dd MMM, hh:mm a"
            c2.addView(UI.text(this, "Next start: " + SimpleDateFormat(f, Locale.getDefault()).format(Date(nxt)), 13f, "#1BAA4B", true))
        } else {
            c2.addView(UI.text(this, "No timer set.", 12f, "#E7EDF4"))
        }
        if (Build.VERSION.SDK_INT >= 31) {
            val ex = UI.button(this, "ALLOW EXACT ALARMS (for on-time start)", "#0B2A4F")
            ex.setOnClickListener {
                try {
                    startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                } catch (e: Exception) { }
            }
            c2.addView(ex)
        }
        p.addView(c2)

        p.addView(UI.text(this, "To switch mobile data off at a time: ＋SWIPE with S near the very top edge and E in the middle (this pulls the panel down), wait 1.5 s, then ＋TAP on the Mobile data tile. Keep Run = ONCE, set the time, press SET TIMER. The screen must be on and unlocked at that time.", 12f, "#E7EDF4"))
    }
}
