package com.rahgeer.netbooster

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Switch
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

    override fun onServiceConnected() {
        inst = this
    }

    override fun onUnbind(i: Intent?): Boolean {
        inst = null
        return super.onUnbind(i)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || e.eventType != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) return
        if (e.packageName?.toString() != packageName) return
        if (!getSharedPreferences("rnb", MODE_PRIVATE).getBoolean("auto_tile", true)) return
        val t = e.text.joinToString(" ").lowercase()
        when {
            t.contains("time to turn mobile data off") -> start("data", false)
            t.contains("time to turn mobile data on") -> start("data", true)
            t.contains("time to turn off the hotspot") -> start("hot", false)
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

    fun start(kind: String, wantOn: Boolean) {
        val now = System.currentTimeMillis()
        if (busy || now - lastRun < 15000) return
        if (!ready()) {
            note("Screen is off or locked. Tap the notification instead.")
            return
        }
        busy = true
        lastRun = now
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        attempt(kind, wantOn, 0)
    }

    private fun attempt(kind: String, wantOn: Boolean, n: Int) {
        h.postDelayed({
            var res: String? = null
            try {
                val root = rootInActiveWindow
                if (root != null) res = tryClick(root, kind, wantOn)
            } catch (e: Exception) { }
            if (res == null && n < 6) {
                attempt(kind, wantOn, n + 1)
            } else {
                note(res ?: "Tile not found. Add the Mobile data / Hotspot tile to Quick Settings.")
                h.postDelayed({
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    busy = false
                }, 900)
            }
        }, if (n == 0) 1100L else 600L)
    }
}

class AutoActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun test(kind: String, wantOn: Boolean) {
        val s = AutoService.inst
        if (s == null) {
            Toast.makeText(this, "Enable the service first (step 1)", Toast.LENGTH_LONG).show()
        } else {
            s.start(kind, wantOn)
        }
    }

    private fun build() {
        val p = UI.page(this, "Auto Toggle")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val on = AutoService.inst != null
        p.addView(UI.text(this, "At your timer times, the app opens the top panel and presses the Mobile data or Hotspot tile for you. It works only when the screen is on and unlocked; otherwise the normal notification appears.", 13f, "#E7EDF4"))
        p.addView(UI.text(this, "Service: ${if (on) "ON" else "OFF"}", 18f, if (on) "#1BAA4B" else "#FFB020", true))

        val b1 = UI.button(this, "1. ENABLE RAHGEER AUTO TOGGLE", "#087BCE")
        b1.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        p.addView(b1)
        p.addView(UI.text(this, "In Accessibility open Downloaded apps (or Installed services), choose RAHGEER Auto Toggle and turn it ON. If the switch is greyed out: Phone Settings > Apps > RAHGEER NET BOOSTER > three dots (top right) > Allow restricted settings, then try again.", 12f, "#E7EDF4"))
        p.addView(UI.text(this, "2. Pull the top panel down, press the pencil (Edit) and keep the Mobile data and Hotspot tiles in the first page.", 12f, "#E7EDF4"))

        val sw = Switch(this)
        sw.text = "3. Press tiles automatically at timer time"
        sw.setTextColor(Color.WHITE)
        sw.isChecked = sp.getBoolean("auto_tile", true)
        sw.setOnCheckedChangeListener { _, c -> sp.edit().putBoolean("auto_tile", c).apply() }
        p.addView(sw)

        val t = UI.button(this, "OPEN NET & HOTSPOT TIMER", "#1BAA4B")
        t.setOnClickListener { startActivity(Intent(this, ScheduleActivity::class.java)) }
        p.addView(t)

        p.addView(UI.text(this, "Test (the screen must be on)", 16f, "#24C9F5", true))
        val t1 = UI.button(this, "TEST: MOBILE DATA OFF", "#B3261E")
        t1.setOnClickListener { test("data", false) }
        val t2 = UI.button(this, "TEST: MOBILE DATA ON", "#0B2A4F")
        t2.setOnClickListener { test("data", true) }
        val t3 = UI.button(this, "TEST: HOTSPOT OFF", "#B3261E")
        t3.setOnClickListener { test("hot", false) }
        p.addView(t1)
        p.addView(t2)
        p.addView(t3)

        p.addView(UI.text(this, "Last result", 16f, "#24C9F5", true))
        p.addView(UI.text(this, sp.getString("auto_last", "No run yet.") ?: "", 13f))
        p.addView(UI.text(this, "Privacy: this service reads only the Quick Settings panel when a timer runs, to find the Mobile data / Hotspot tile. It ignores everything else and sends nothing anywhere.", 11f, "#E7EDF4"))
    }
}
