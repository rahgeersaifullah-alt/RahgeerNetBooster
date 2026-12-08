package com.rahgeer.netbooster

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AutoService : AccessibilityService() {
    companion object {
        @Volatile
        var inst: AutoService? = null
    }

    private val h = Handler(Looper.getMainLooper())
    private var busy = false
    private var lastRun = 0L
    private var overlay: View? = null
    private var triedInternet = false

    override fun onServiceConnected() {
        inst = this
    }

    override fun onUnbind(i: Intent?): Boolean {
        removeOverlay()
        inst = null
        return super.onUnbind(i)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || e.eventType != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) return
        if (e.packageName?.toString() != packageName) return
        if (!getSharedPreferences("rnb", MODE_PRIVATE).getBoolean("auto_tile", true)) return
        val n = e.parcelableData as? Notification
        val title = n?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val body = n?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val t = (e.text.joinToString(" ") + " " + title + " " + body).lowercase()
        when {
            t.contains("time to turn mobile data off") -> start("data", false)
            t.contains("time to turn mobile data on") -> start("data", true)
            t.contains("time to turn off the hotspot") -> start("hot", false)
            t.contains("hotspot limit reached today") -> start("hot", false)
        }
    }

    private fun ready(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        return pm.isInteractive && !km.isKeyguardLocked
    }

    private fun note(m: String) {
        val t = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date())
        getSharedPreferences("rnb", MODE_PRIVATE).edit().putString("auto_last", "$t - $m").apply()
        Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    }

    private fun finishNote(msg: String, backs: Int) {
        note(msg)
        for (i in 1..backs) {
            h.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 900L + i * 500L)
        }
        h.postDelayed({ busy = false }, 900L + backs * 500L + 600L)
    }

    private fun keys(kind: String): List<String> =
        if (kind == "hot") listOf("hotspot", "tethering") else listOf("mobile data", "cellular data")

    private fun find(root: AccessibilityNodeInfo, ks: List<String>): AccessibilityNodeInfo? {
        for (key in ks) {
            val q = ArrayDeque<AccessibilityNodeInfo>()
            q.add(root)
            var guard = 0
            while (q.isNotEmpty() && guard < 800) {
                guard++
                val n = q.removeFirst()
                val label = ((n.text?.toString() ?: "") + " " + (n.contentDescription?.toString() ?: "")).lowercase()
                if (label.contains(key) && !label.contains("saver")) return n
                for (i in 0 until n.childCount) {
                    val c = n.getChild(i)
                    if (c != null) q.add(c)
                }
            }
        }
        return null
    }

    private fun clickable(start: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var n: AccessibilityNodeInfo? = start
        var i = 0
        while (n != null && i < 6) {
            if (n.isClickable) return n
            n = n.parent
            i++
        }
        return null
    }

    private fun stateOf(start: AccessibilityNodeInfo): Boolean? {
        var n: AccessibilityNodeInfo? = start
        var depth = 0
        while (n != null && depth < 6) {
            if (n.isCheckable) return n.isChecked
            var d = ""
            if (Build.VERSION.SDK_INT >= 30) d += " " + (n.stateDescription?.toString() ?: "")
            d += " " + (n.contentDescription?.toString() ?: "")
            d = d.lowercase()
            if (Regex("\\boff\\b").containsMatchIn(d)) return false
            if (Regex("\\bon\\b").containsMatchIn(d)) return true
            if (n.isClickable) break
            n = n.parent
            depth++
        }
        return null
    }

    private fun tryClick(root: AccessibilityNodeInfo, kind: String, wantOn: Boolean): String? {
        val node = find(root, keys(kind)) ?: return null
        val name = if (kind == "hot") "Hotspot" else "Mobile data"
        val cur = stateOf(node)
        if (cur != null && cur == wantOn) return "$name is already ${if (wantOn) "ON" else "OFF"}"
        val c = clickable(node) ?: return "$name tile found but cannot be pressed"
        val ok = c.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return if (!ok) "Could not press the $name tile"
        else if (cur == null) "Pressed the $name tile (state unknown, please check)"
        else "$name turned ${if (wantOn) "ON" else "OFF"}"
    }

    private fun point(kind: String, step: Int): Pair<Float, Float>? {
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val k = "tap_${kind}_$step"
        if (!sp.contains("${k}_x")) return null
        return Pair(sp.getFloat("${k}_x", 0f), sp.getFloat("${k}_y", 0f))
    }

    fun clearPoints(kind: String) {
        getSharedPreferences("rnb", MODE_PRIVATE).edit()
            .remove("tap_${kind}_1_x").remove("tap_${kind}_1_y")
            .remove("tap_${kind}_2_x").remove("tap_${kind}_2_y").apply()
    }

    private fun tap(x: Float, y: Float) {
        val p = Path()
        p.moveTo(x, y)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 80))
            .build()
        dispatchGesture(g, null, null)
    }

    fun start(kind: String, wantOn: Boolean) {
        val now = System.currentTimeMillis()
        if (busy || now - lastRun < 15000) return
        if (!ready()) {
            note("Screen is off or locked. Tap the notification instead.")
            return
        }
        busy = true
        lastRun = now
        triedInternet = false
        if (point(kind, 1) != null) {
            tapMode(kind)
        } else {
            performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            attempt(kind, wantOn, 0)
        }
    }

    private fun tapMode(kind: String) {
        val p1 = point(kind, 1) ?: return
        val p2 = point(kind, 2)
        val name = if (kind == "hot") "Hotspot" else "Mobile data"
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        h.postDelayed({
            tap(p1.first, p1.second)
            if (p2 != null) {
                h.postDelayed({
                    tap(p2.first, p2.second)
                    finishNote("Pressed the saved points for $name", 2)
                }, 1300)
            } else {
                finishNote("Pressed the saved point for $name", 1)
            }
        }, 1300)
    }

    private fun attempt(kind: String, wantOn: Boolean, n: Int) {
        h.postDelayed({
            var res: String? = null
            try {
                val root = rootInActiveWindow
                if (root != null) res = tryClick(root, kind, wantOn)
                if (res == null && root != null && kind == "data" && n >= 3 && !triedInternet) {
                    val inode = find(root, listOf("internet"))
                    val c = if (inode != null) clickable(inode) else null
                    if (c != null) {
                        triedInternet = true
                        c.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        h.postDelayed({ internetStep(wantOn) }, 1300)
                        return@postDelayed
                    }
                }
            } catch (e: Exception) { }
            if (res == null && n < 6) {
                attempt(kind, wantOn, n + 1)
            } else {
                finishNote(res ?: "Tile not found. Use SET TAP POINT instead.", 1)
            }
        }, if (n == 0) 1100L else 600L)
    }

    private fun internetStep(wantOn: Boolean) {
        var res = "Internet panel opened but the Mobile data switch was not found."
        try {
            val root = rootInActiveWindow
            if (root != null) {
                val node = find(root, listOf("mobile data", "cellular data"))
                if (node != null) {
                    val cur = stateOf(node)
                    if (cur != null && cur == wantOn) {
                        res = "Mobile data is already ${if (wantOn) "ON" else "OFF"}"
                    } else {
                        val c = clickable(node)
                        res = if (c != null && c.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                            "Mobile data switch pressed" else "Could not press the Mobile data switch"
                    }
                }
            }
        } catch (e: Exception) { }
        finishNote(res, 2)
    }

    fun scan() {
        if (busy) return
        busy = true
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        h.postDelayed({
            val sb = StringBuilder()
            var cnt = 0
            try {
                val root = rootInActiveWindow
                if (root != null) {
                    val q = ArrayDeque<AccessibilityNodeInfo>()
                    q.add(root)
                    var guard = 0
                    while (q.isNotEmpty() && guard < 500 && cnt < 80) {
                        guard++
                        val n = q.removeFirst()
                        val label = ((n.text?.toString() ?: "") + " " + (n.contentDescription?.toString() ?: "")).trim()
                        if (label.isNotEmpty()) {
                            sb.append(label.take(45)).append(if (n.isClickable) "  [tap]" else "").append("\n")
                            cnt++
                        }
                        for (i in 0 until n.childCount) {
                            val c = n.getChild(i)
                            if (c != null) q.add(c)
                        }
                    }
                }
            } catch (e: Exception) { }
            getSharedPreferences("rnb", MODE_PRIVATE).edit().putString("auto_scan", sb.toString()).apply()
            finishNote("Scan done: $cnt items found", 1)
        }, 1500)
    }

    fun calibrate(kind: String, step: Int) {
        if (busy) return
        val p1 = if (step == 2) point(kind, 1) else null
        if (step == 2 && p1 == null) {
            Toast.makeText(this, "Save point 1 first", Toast.LENGTH_LONG).show()
            return
        }
        busy = true
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        h.postDelayed({
            if (p1 != null) {
                tap(p1.first, p1.second)
                h.postDelayed({ showMarker(kind, step) }, 1300)
            } else {
                showMarker(kind, step)
            }
        }, 1300)
    }

    private fun chip(text: String, color: String, d: Float): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextColor(Color.WHITE)
        t.textSize = 14f
        t.gravity = Gravity.CENTER
        t.setPadding((16 * d).toInt(), (10 * d).toInt(), (16 * d).toInt(), (10 * d).toInt())
        val g = GradientDrawable()
        g.setColor(Color.parseColor(color))
        g.cornerRadius = 12 * d
        t.background = g
        return t
    }

    private fun showMarker(kind: String, step: Int) {
        removeOverlay()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = resources.displayMetrics
        val d = dm.density
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL

        val marker = TextView(this)
        marker.text = "◎"
        marker.textSize = 30f
        marker.gravity = Gravity.CENTER
        marker.setTextColor(Color.WHITE)
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(Color.parseColor("#AA087BCE"))
        g.setStroke((2 * d).toInt(), Color.WHITE)
        marker.background = g
        box.addView(marker, LinearLayout.LayoutParams((72 * d).toInt(), (72 * d).toInt()))

        val info = TextView(this)
        info.text = "Drag the circle onto the tile, then press SAVE"
        info.setTextColor(Color.WHITE)
        info.textSize = 12f
        info.setBackgroundColor(Color.parseColor("#CC081B35"))
        info.setPadding((8 * d).toInt(), (4 * d).toInt(), (8 * d).toInt(), (4 * d).toInt())
        box.addView(info)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val save = chip("SAVE", "#1BAA4B", d)
        val cancel = chip("CANCEL", "#B3261E", d)
        row.addView(save)
        row.addView(cancel)
        box.addView(row)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dm.widthPixels / 2 - (90 * d).toInt()
        lp.y = dm.heightPixels / 4

        var dx = 0f
        var dy = 0f
        var sx = 0
        var sy = 0
        marker.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    dx = e.rawX
                    dy = e.rawY
                    sx = lp.x
                    sy = lp.y
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = (sx + (e.rawX - dx)).toInt()
                    lp.y = (sy + (e.rawY - dy)).toInt()
                    try { wm.updateViewLayout(box, lp) } catch (ex: Exception) { }
                }
            }
            true
        }
        save.setOnClickListener {
            val loc = IntArray(2)
            marker.getLocationOnScreen(loc)
            val cx = loc[0] + marker.width / 2f
            val cy = loc[1] + marker.height / 2f
            getSharedPreferences("rnb", MODE_PRIVATE).edit()
                .putFloat("tap_${kind}_${step}_x", cx)
                .putFloat("tap_${kind}_${step}_y", cy).apply()
            removeOverlay()
            finishNote("Saved point $step for ${if (kind == "hot") "Hotspot" else "Mobile data"}", if (step == 2) 2 else 1)
        }
        cancel.setOnClickListener {
            removeOverlay()
            finishNote("Cancelled", if (step == 2) 2 else 1)
        }
        try {
            wm.addView(box, lp)
            overlay = box
        } catch (e: Exception) {
            finishNote("Could not show the marker", 1)
        }
    }

    private fun removeOverlay() {
        val v = overlay ?: return
        try {
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v)
        } catch (e: Exception) { }
        overlay = null
    }
}

class AutoActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun need(): AutoService? {
        val s = AutoService.inst
        if (s == null) Toast.makeText(this, "Enable the service first (step 1)", Toast.LENGTH_LONG).show()
        return s
    }

    private fun pointsCard(p: LinearLayout, kind: String, title: String) {
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val c = UI.card(this)
        val s1 = sp.contains("tap_${kind}_1_x")
        val s2 = sp.contains("tap_${kind}_2_x")
        c.addView(UI.text(this, title, 15f, "#24C9F5", true))
        c.addView(UI.text(this, "Point 1: ${if (s1) "saved ✅" else "not set"}     Point 2: ${if (s2) "saved ✅" else "not set"}", 12f))
        val b1 = UI.button(this, "✋ SET POINT 1 (the tile)", "#087BCE")
        b1.setOnClickListener { need()?.calibrate(kind, 1) }
        val b2 = UI.button(this, "SET POINT 2 (optional)", "#0B2A4F")
        b2.setOnClickListener { need()?.calibrate(kind, 2) }
        val b3 = UI.button(this, "CLEAR POINTS", "#B3261E")
        b3.setOnClickListener {
            AutoService.inst?.clearPoints(kind)
            sp.edit().remove("tap_${kind}_1_x").remove("tap_${kind}_1_y").remove("tap_${kind}_2_x").remove("tap_${kind}_2_y").apply()
            build()
        }
        c.addView(b1)
        c.addView(b2)
        c.addView(b3)
        p.addView(c)
    }

    private fun build() {
        val p = UI.page(this, "Auto Toggle")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val on = AutoService.inst != null
        p.addView(UI.text(this, "At your timer times the app opens the top panel and presses the Mobile data or Hotspot tile for you. Works only when the screen is on and unlocked; otherwise the normal notification appears.", 13f, "#E7EDF4"))
        p.addView(UI.text(this, "Service: ${if (on) "ON" else "OFF"}", 18f, if (on) "#1BAA4B" else "#FFB020", true))

        val b1 = UI.button(this, "1. ENABLE RAHGEER AUTO TOGGLE", "#087BCE")
        b1.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        p.addView(b1)
        p.addView(UI.text(this, "In Accessibility open Downloaded apps (or Installed services), choose RAHGEER Auto Toggle and turn it ON. If the switch is greyed out: Settings > Apps > RAHGEER NET BOOSTER > three dots (top right) > Allow restricted settings.", 12f, "#E7EDF4"))

        val sw = Switch(this)
        sw.text = "2. Press tiles automatically at timer time"
        sw.setTextColor(Color.WHITE)
        sw.isChecked = sp.getBoolean("auto_tile", true)
        sw.setOnCheckedChangeListener { _, c -> sp.edit().putBoolean("auto_tile", c).apply() }
        p.addView(sw)

        p.addView(UI.text(this, "3. Tap points (use this if the tile is not found by name)", 15f, "#24C9F5", true))
        p.addView(UI.text(this, "Press SET POINT 1. The top panel opens with a circle on top. Drag the circle onto the tile and press SAVE. If your phone has an Internet tile that opens a small window with a Mobile data switch, also save that switch as POINT 2.", 12f, "#E7EDF4"))
        pointsCard(p, "data", "Mobile data")
        pointsCard(p, "hot", "Hotspot")

        val t = UI.button(this, "⏰ OPEN NET & HOTSPOT TIMER", "#1BAA4B")
        t.setOnClickListener { startActivity(Intent(this, ScheduleActivity::class.java)) }
        p.addView(t)

        p.addView(UI.text(this, "Test (screen must be on)", 16f, "#24C9F5", true))
        val t1 = UI.button(this, "TEST: MOBILE DATA OFF", "#B3261E")
        t1.setOnClickListener { need()?.start("data", false) }
        val t2 = UI.button(this, "TEST: MOBILE DATA ON", "#0B2A4F")
        t2.setOnClickListener { need()?.start("data", true) }
        val t3 = UI.button(this, "TEST: HOTSPOT OFF", "#B3261E")
        t3.setOnClickListener { need()?.start("hot", false) }
        p.addView(t1)
        p.addView(t2)
        p.addView(t3)

        val sc = UI.button(this, "🔍 SCAN QUICK SETTINGS (SHOW NAMES)", "#0B2A4F")
        sc.setOnClickListener { need()?.scan() }
        p.addView(sc)
        val scan = sp.getString("auto_scan", "") ?: ""
        if (scan.isNotEmpty()) {
            p.addView(UI.text(this, "Found in the panel:", 14f, "#24C9F5", true))
            p.addView(UI.text(this, scan, 11f))
        }

        p.addView(UI.text(this, "Last result", 16f, "#24C9F5", true))
        p.addView(UI.text(this, sp.getString("auto_last", "No run yet.") ?: "", 13f))
        p.addView(UI.text(this, "Privacy: this service looks only at the top panel when a timer runs or when you press a button here. It sends nothing anywhere.", 11f, "#E7EDF4"))
    }
}
