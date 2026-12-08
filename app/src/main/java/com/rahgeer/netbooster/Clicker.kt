package com.rahgeer.netbooster

import android.accessibilityservice.GestureDescription
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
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
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.EditText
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

object Ck {
    fun parse(s: String): Pair<Int, Int>? {
        val d = s.filter { it.isDigit() }
        if (d.isEmpty() || d.length > 4) return null
        val h: Int
        val m: Int
        if (d.length <= 2) {
            h = d.toInt()
            m = 0
        } else {
            h = d.dropLast(2).toInt()
            m = d.takeLast(2).toInt()
        }
        if (h !in 1..12 || m !in 0..59) return null
        return Pair(h, m)
    }

    fun to24(h: Int, pm: Boolean): Int = if (pm) (if (h == 12) 12 else h + 12) else (if (h == 12) 0 else h)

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

    fun schedule(c: Context) {
        val sp = c.getSharedPreferences("rnb", Context.MODE_PRIVATE)
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = nextAt(sp.getInt("ck_sh", 0), sp.getInt("ck_sm", 0))
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c))
        } catch (e: Exception) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(c))
        }
        sp.edit().putBoolean("ck_timer", true).putLong("ck_next", at).apply()
    }
}

class ClickerService : Service() {
    class Act(var type: Int, var x: Float, var y: Float, var x2: Float, var y2: Float)
    class Mk(val act: Act, val end: Boolean, val view: TextView, val lp: WindowManager.LayoutParams)

    private val h = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private val acts = ArrayList<Act>()
    private val mks = ArrayList<Mk>()
    private var panel: View? = null
    private var startBtn: TextView? = null
    private var running = false
    private var stopAt = 0L
    private var interval = 1000L
    private var repeat = 0
    private var ready = false
    private val baseFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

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
                if (prefs().getBoolean("ck_timer", false)) {
                    beginRun()
                    if (prefs().getBoolean("ck_daily", false)) Ck.schedule(this)
                    else prefs().edit().putBoolean("ck_timer", false).apply()
                }
            }
            else -> init()
        }
        return START_STICKY
    }

    private fun init() {
        if (ready) return
        loadActs()
        if (!Settings.canDrawOverlays(this)) {
            toast("Allow draw over apps first")
            return
        }
        ready = true
        buildPanel()
        for (a in acts) addMarkers(a)
        prefs().edit().putBoolean("ck_on", true).apply()
    }

    private fun loadActs() {
        acts.clear()
        val s = prefs().getString("ck_acts", "") ?: ""
        for (p in s.split(";")) {
            val f = p.split(",")
            if (f.size == 5) {
                try {
                    acts.add(Act(f[0].toInt(), f[1].toFloat(), f[2].toFloat(), f[3].toFloat(), f[4].toFloat()))
                } catch (e: Exception) { }
            }
        }
    }

    private fun save() {
        prefs().edit().putString("ck_acts", acts.joinToString(";") { "${it.type},${it.x},${it.y},${it.x2},${it.y2}" }).apply()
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
        t.setPadding(dp(10), dp(8), dp(10), dp(8))
        val g = GradientDrawable()
        g.setColor(Color.parseColor(color))
        g.cornerRadius = dp(10).toFloat()
        t.background = g
        t.setOnClickListener { action() }
        val p = LinearLayout.LayoutParams(-2, -2)
        p.setMargins(dp(3), dp(3), dp(3), dp(3))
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
            if (running) stopRun() else h.postDelayed({ beginRun() }, 500)
        }
        startBtn = sb
        r1.addView(sb)
        r2.addView(chip("↩ UNDO", "#0B2A4F") { undo() })
        r2.addView(chip("🗑 CLEAR", "#0B2A4F") { clearAll() })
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

    private fun addMarkerView(a: Act, end: Boolean, label: String, color: String) {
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
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX
                    dy = e.rawY
                    sx = l.x
                    sy = l.y
                }
                MotionEvent.ACTION_MOVE -> {
                    l.x = (sx + e.rawX - dx).toInt().coerceIn(-size / 2, dm.widthPixels - size / 2)
                    l.y = (sy + e.rawY - dy).toInt().coerceIn(-size / 2, dm.heightPixels - size / 2)
                    try { wm.updateViewLayout(v, l) } catch (ex: Exception) { }
                }
                MotionEvent.ACTION_UP -> {
                    syncCoords()
                    save()
                }
            }
            true
        }
        try {
            wm.addView(v, l)
            mks.add(Mk(a, end, v, l))
        } catch (e: Exception) { }
    }

    private fun addMarkers(a: Act) {
        val n = acts.indexOf(a) + 1
        if (a.type == 0) {
            addMarkerView(a, false, "$n", "#087BCE")
        } else {
            addMarkerView(a, false, "${n}S", "#1BAA4B")
            addMarkerView(a, true, "${n}E", "#B3261E")
        }
    }

    private fun syncCoords() {
        for (m in mks) {
            val size = m.lp.width
            var cx = m.lp.x + size / 2f
            var cy = m.lp.y + size / 2f
            if (m.view.width > 0) {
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
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f + (acts.size % 6) * dp(30)
        val a = Act(type, cx, cy, cx, cy + dp(150))
        acts.add(a)
        addMarkers(a)
        save()
    }

    private fun removeMarkers(a: Act) {
        val it = mks.iterator()
        while (it.hasNext()) {
            val m = it.next()
            if (m.act === a) {
                try { wm.removeView(m.view) } catch (e: Exception) { }
                it.remove()
            }
        }
    }

    private fun undo() {
        if (running || acts.isEmpty()) return
        val a = acts.removeAt(acts.size - 1)
        removeMarkers(a)
        save()
    }

    private fun clearAll() {
        if (running) return
        for (a in ArrayList(acts)) removeMarkers(a)
        acts.clear()
        save()
    }

    private fun touchable(b: Boolean) {
        for (m in mks) {
            m.lp.flags = if (b) baseFlags else baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            m.view.alpha = if (b) 0.85f else 0.35f
            try { wm.updateViewLayout(m.view, m.lp) } catch (e: Exception) { }
        }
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
        if (!ready) init()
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
        val sp = prefs()
        interval = (sp.getFloat("ck_interval", 1.0f) * 1000f).toLong().coerceAtLeast(100L)
        repeat = sp.getInt("ck_repeat", 0)
        stopAt = nextStop()
        running = true
        touchable(false)
        startBtn?.text = "⏹ STOP"
        step(0, 0)
    }

    private fun step(i: Int, round: Int) {
        if (!running) return
        if (stopAt > 0 && System.currentTimeMillis() >= stopAt) {
            stopRun()
            return
        }
        val s = AutoService.inst
        if (s == null) {
            stopRun()
            return
        }
        val a = acts[i]
        val p = Path()
        p.moveTo(a.x, a.y)
        var dur = 60L
        if (a.type == 1) {
            p.lineTo(a.x2, a.y2)
            dur = 350L
        }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build()
        s.dispatchGesture(g, null, null)
        var ni = i + 1
        var nr = round
        if (ni >= acts.size) {
            ni = 0
            nr++
            if (repeat > 0 && nr >= repeat) {
                h.postDelayed({ stopRun() }, dur + 300)
                return
            }
        }
        h.postDelayed({ step(ni, nr) }, interval + dur)
    }

    private fun stopRun() {
        if (!running) return
        running = false
        h.removeCallbacksAndMessages(null)
        touchable(true)
        startBtn?.text = "▶ START"
        toast("Clicker stopped")
    }

    private fun shutdown() {
        running = false
        h.removeCallbacksAndMessages(null)
        for (m in mks) {
            try { wm.removeView(m.view) } catch (e: Exception) { }
        }
        mks.clear()
        panel?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        panel = null
        ready = false
        prefs().edit().putBoolean("ck_on", false).apply()
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        for (m in mks) {
            try { wm.removeView(m.view) } catch (e: Exception) { }
        }
        mks.clear()
        panel?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        panel = null
        super.onDestroy()
    }
}

class ClickerActivity : AppCompatActivity() {
    private var sPm = false
    private var ePm = false

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun field(init: String, hint: String, number: Boolean, decimal: Boolean): EditText {
        val e = EditText(this)
        e.hint = hint
        e.setText(init)
        e.setTextColor(Color.WHITE)
        e.setHintTextColor(Color.GRAY)
        e.isSingleLine = true
        if (number) {
            e.inputType = if (decimal) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL else InputType.TYPE_CLASS_NUMBER
        }
        e.background = UI.bg(this, "#0B2A4F", "#087BCE")
        e.setPadding(UI.dp(this, 12), UI.dp(this, 10), UI.dp(this, 12), UI.dp(this, 10))
        return e
    }

    private fun timeField(init: String): EditText {
        val e = field(init, "7:15", true, false)
        e.addTextChangedListener(object : TextWatcher {
            var busy = false
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (busy || s == null) return
                busy = true
                val d = s.toString().filter { it.isDigit() }.take(4)
                val f = if (d.length <= 2) d else d.dropLast(2) + ":" + d.takeLast(2)
                if (f != s.toString()) s.replace(0, s.length, f)
                busy = false
            }
        })
        return e
    }

    private fun ampmRow(p: LinearLayout, init: Boolean, onChange: (Boolean) -> Unit) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        val am = UI.button(this, "AM", "#0B2A4F")
        val pm = UI.button(this, "PM", "#0B2A4F")
        fun paint(v: Boolean) {
            am.background = UI.bg(this, if (!v) "#1BAA4B" else "#0B2A4F", "#24C9F5")
            pm.background = UI.bg(this, if (v) "#1BAA4B" else "#0B2A4F", "#24C9F5")
        }
        paint(init)
        am.setOnClickListener { paint(false); onChange(false) }
        pm.setOnClickListener { paint(true); onChange(true) }
        r.addView(am, LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(pm, LinearLayout.LayoutParams(0, -2, 1f))
        p.addView(r)
    }

    private fun build() {
        val p = UI.page(this, "Auto Clicker")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        sPm = sp.getBoolean("ck_s_pm", false)
        ePm = sp.getBoolean("ck_e_pm", false)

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
        val b4 = UI.button(this, "HIDE CONTROLLER", "#B3261E")
        b4.setOnClickListener { startService(Intent(this, ClickerService::class.java).setAction("STOP")) }
        p.addView(b1)
        p.addView(b2)
        p.addView(b3)
        p.addView(b4)
        p.addView(UI.text(this, "Use: press ＋TAP, drag the numbered circle onto a button. ＋SWIPE gives a green S (start) and a red E (end): drag them to where your finger should start and end. Then press ▶ START. Points are remembered.", 12f, "#E7EDF4"))

        val c1 = UI.card(this)
        c1.addView(UI.text(this, "Run settings", 15f, "#24C9F5", true))
        val intv = field(String.format(Locale.US, "%.1f", sp.getFloat("ck_interval", 1.0f)), "seconds", true, true)
        val rep = field(sp.getInt("ck_repeat", 0).toString(), "0", true, false)
        c1.addView(UI.text(this, "Wait between actions (seconds)", 12f))
        c1.addView(intv)
        c1.addView(UI.text(this, "Repeat the whole list (0 = until stopped)", 12f))
        c1.addView(rep)
        val save = UI.button(this, "SAVE SETTINGS", "#1BAA4B")
        save.setOnClickListener {
            val iv = (intv.text.toString().toFloatOrNull() ?: 1.0f).coerceIn(0.1f, 3600f)
            val rp = (rep.text.toString().toIntOrNull() ?: 0).coerceAtLeast(0)
            sp.edit().putFloat("ck_interval", iv).putInt("ck_repeat", rp).apply()
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }
        c1.addView(save)
        p.addView(c1)

        val c2 = UI.card(this)
        c2.addView(UI.text(this, "Timer (12-hour clock)", 15f, "#24C9F5", true))
        c2.addView(UI.text(this, "Start at (type digits, the colon appears by itself)", 12f))
        val sEt = timeField(sp.getString("ck_start_txt", "") ?: "")
        c2.addView(sEt)
        ampmRow(c2, sPm) { sPm = it }
        c2.addView(UI.text(this, "Stop at (optional)", 12f))
        val eEt = timeField(sp.getString("ck_stop_txt", "") ?: "")
        c2.addView(eEt)
        ampmRow(c2, ePm) { ePm = it }
        val daily = Switch(this)
        daily.text = "Repeat every day"
        daily.setTextColor(Color.WHITE)
        daily.isChecked = sp.getBoolean("ck_daily", false)
        c2.addView(daily)

        val set = UI.button(this, "SET TIMER", "#1BAA4B")
        set.setOnClickListener {
            val st = Ck.parse(sEt.text.toString())
            if (st == null) {
                Toast.makeText(this, "Write the start time like 7:15", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val ed = if (eEt.text.toString().isBlank()) null else Ck.parse(eEt.text.toString())
            if (eEt.text.toString().isNotBlank() && ed == null) {
                Toast.makeText(this, "Write the stop time like 7:45, or leave it empty", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val e = sp.edit()
            e.putInt("ck_sh", Ck.to24(st.first, sPm)).putInt("ck_sm", st.second)
            e.putString("ck_start_txt", sEt.text.toString()).putBoolean("ck_s_pm", sPm)
            if (ed != null) {
                e.putBoolean("ck_has_stop", true).putInt("ck_eh", Ck.to24(ed.first, ePm)).putInt("ck_em", ed.second)
                e.putString("ck_stop_txt", eEt.text.toString()).putBoolean("ck_e_pm", ePm)
            } else {
                e.putBoolean("ck_has_stop", false).putString("ck_stop_txt", "")
            }
            e.putBoolean("ck_daily", daily.isChecked).apply()
            Ck.schedule(this)
            ContextCompat.startForegroundService(this, Intent(this, ClickerService::class.java))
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
        val nxt = sp.getLong("ck_next", 0L)
        if (sp.getBoolean("ck_timer", false) && nxt > System.currentTimeMillis()) {
            c2.addView(UI.text(this, "Next start: " + SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date(nxt)), 13f, "#1BAA4B", true))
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

        p.addView(UI.text(this, "To switch mobile data off at a time: add a SWIPE (S near the very top edge, E in the middle, to pull the panel down), then a TAP on the Mobile data tile, and set the timer. The screen must be on and unlocked at that time.", 12f, "#E7EDF4"))
    }
}
