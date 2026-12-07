package com.rahgeer.netbooster

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object Sched {
    const val OFF = 101
    const val ON = 102
    const val HOT = 103

    fun parse(s: String): Pair<Int, Int>? {
        val t = s.trim().replace('.', ':').replace(' ', ':')
        val parts = t.split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return Pair(h, m)
    }

    private fun pi(c: Context, code: Int, kind: String): PendingIntent {
        val i = Intent(c, SchedReceiver::class.java).setAction("RNB_ALARM").putExtra("kind", kind)
        return PendingIntent.getBroadcast(c, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun setAt(c: Context, code: Int, kind: String, whenMs: Long) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val p = pi(c, code, kind)
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, p)
        } catch (e: Exception) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, p)
        }
    }

    fun cancel(c: Context, code: Int, kind: String) {
        (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pi(c, code, kind))
    }

    fun nextDaily(h: Int, m: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, h)
        cal.set(Calendar.MINUTE, m)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= System.currentTimeMillis() + 1000) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    fun rescheduleDaily(c: Context) {
        val sp = c.getSharedPreferences("rnb", Context.MODE_PRIVATE)
        for (x in listOf(Triple("off", OFF, "net_off"), Triple("on", ON, "net_on"))) {
            val en = sp.getBoolean("${x.third}_en", false)
            val p = parse(sp.getString("${x.third}_time", "") ?: "")
            if (en && p != null) setAt(c, x.second, x.first, nextDaily(p.first, p.second))
            else cancel(c, x.second, x.first)
        }
    }
}

class SchedReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED) {
            Sched.rescheduleDaily(c)
            return
        }
        val kind = i.getStringExtra("kind") ?: return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel("rnb_sched", "Timers", NotificationManager.IMPORTANCE_HIGH))
        }
        val title: String
        val text: String
        val target: Intent
        if (kind == "hot") {
            title = "Time to turn off the hotspot"
            text = "Tap here, then switch Hotspot off."
            target = Intent(Settings.ACTION_WIRELESS_SETTINGS)
        } else {
            val off = kind == "off"
            title = if (off) "Time to turn mobile data OFF" else "Time to turn mobile data ON"
            text = "Tap here, then press the Mobile data switch."
            target = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            else Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
        }
        target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(c, kind.hashCode(), target, PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, "rnb_sched")
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        nm.notify(300 + kind.length, n)
        if (kind == "hot") {
            c.getSharedPreferences("rnb", Context.MODE_PRIVATE).edit().remove("hot_end").apply()
        } else {
            Sched.rescheduleDaily(c)
        }
    }
}

class ScheduleActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        build()
    }

    private fun field(hint: String, value: String): EditText {
        val e = EditText(this)
        e.hint = hint
        e.setText(value)
        e.setTextColor(Color.WHITE)
        e.setHintTextColor(Color.GRAY)
        e.isSingleLine = true
        e.background = UI.bg(this, "#0B2A4F", "#087BCE")
        e.setPadding(UI.dp(this, 12), UI.dp(this, 10), UI.dp(this, 12), UI.dp(this, 10))
        return e
    }

    private fun build() {
        val p = UI.page(this, "Net & Hotspot Timer")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        p.addView(UI.text(this, "Android does not let apps switch mobile data or the hotspot by themselves. At your chosen time you get a notification; tap it and the right switch opens for one press.", 12f, "#E7EDF4"))

        val c1 = UI.card(this)
        c1.addView(UI.text(this, "Mobile data", 16f, "#24C9F5", true))
        val offSw = Switch(this)
        offSw.text = "Daily reminder to turn OFF"
        offSw.setTextColor(Color.WHITE)
        offSw.isChecked = sp.getBoolean("net_off_en", false)
        val offEt = field("Time like 23:30", sp.getString("net_off_time", "") ?: "")
        val onSw = Switch(this)
        onSw.text = "Daily reminder to turn ON"
        onSw.setTextColor(Color.WHITE)
        onSw.isChecked = sp.getBoolean("net_on_en", false)
        val onEt = field("Time like 07:15", sp.getString("net_on_time", "") ?: "")
        c1.addView(offSw)
        c1.addView(offEt)
        c1.addView(onSw)
        c1.addView(onEt)
        c1.addView(UI.text(this, "Write 24-hour time, for example 07:15 or 23:40. You can edit it any time and press SAVE.", 11f, "#E7EDF4"))
        val save = UI.button(this, "SAVE", "#1BAA4B")
        save.setOnClickListener {
            val po = Sched.parse(offEt.text.toString())
            val pn = Sched.parse(onEt.text.toString())
            if (offSw.isChecked && po == null || onSw.isChecked && pn == null) {
                Toast.makeText(this, "Write time like 23:30", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            sp.edit()
                .putBoolean("net_off_en", offSw.isChecked)
                .putString("net_off_time", offEt.text.toString().trim())
                .putBoolean("net_on_en", onSw.isChecked)
                .putString("net_on_time", onEt.text.toString().trim())
                .apply()
            Sched.rescheduleDaily(this)
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }
        c1.addView(save)
        val panel = UI.button(this, "OPEN MOBILE DATA SWITCH NOW", "#087BCE")
        panel.setOnClickListener {
            try {
                if (Build.VERSION.SDK_INT >= 29) startActivity(Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY))
                else startActivity(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            }
        }
        c1.addView(panel)
        p.addView(c1)

        val c2 = UI.card(this)
        c2.addView(UI.text(this, "Hotspot turn-off timer", 16f, "#24C9F5", true))
        val hrs = field("Hours (0, 1, 2...)", "0")
        val mins = field("Minutes (10, 20, 45...)", "30")
        c2.addView(hrs)
        c2.addView(mins)
        val end = sp.getLong("hot_end", 0L)
        val st = UI.text(this, if (end > System.currentTimeMillis())
            "Reminder set for " + SimpleDateFormat("dd MMM HH:mm", Locale.getDefault()).format(Date(end))
        else "No hotspot timer running.", 13f, "#24C9F5", true)
        c2.addView(st)
        val start = UI.button(this, "START TIMER", "#1BAA4B")
        start.setOnClickListener {
            val h = hrs.text.toString().trim().ifEmpty { "0" }.toIntOrNull()
            val m = mins.text.toString().trim().ifEmpty { "0" }.toIntOrNull()
            if (h == null || m == null || h < 0 || m < 0 || h * 60 + m == 0) {
                Toast.makeText(this, "Write hours and minutes as numbers", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val whenMs = System.currentTimeMillis() + (h * 60L + m) * 60000L
            Sched.setAt(this, Sched.HOT, "hot", whenMs)
            sp.edit().putLong("hot_end", whenMs).apply()
            build()
        }
        val stop = UI.button(this, "CANCEL TIMER", "#B3261E")
        stop.setOnClickListener {
            Sched.cancel(this, Sched.HOT, "hot")
            sp.edit().remove("hot_end").apply()
            build()
        }
        val hs = UI.button(this, "OPEN HOTSPOT SETTINGS", "#087BCE")
        hs.setOnClickListener { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        c2.addView(start)
        c2.addView(stop)
        c2.addView(hs)
        p.addView(c2)
        p.addView(UI.text(this, "If notifications do not arrive on time, allow the app to run in the background (Setup).", 11f, "#E7EDF4"))
    }
}

class BatteryActivity : AppCompatActivity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var tv: TextView
    private val loop = object : Runnable {
        override fun run() {
            refresh()
            h.postDelayed(this, 2000)
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Battery")
        val card = UI.card(this)
        tv = UI.text(this, "Loading...", 15f)
        card.addView(tv)
        p.addView(card)
        val use = UI.button(this, "WHICH APP USES BATTERY", "#087BCE")
        use.setOnClickListener {
            try {
                startActivity(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
        val saver = UI.button(this, "BATTERY SAVER SETTINGS", "#0B2A4F")
        saver.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
        p.addView(use)
        p.addView(saver)
        p.addView(UI.text(this, "Charging current and watts are approximate; phones report them differently. The Booster does not save battery. For real savings use Battery saver, lower the screen brightness and close apps that use the most battery.", 12f, "#E7EDF4"))
    }

    override fun onResume() {
        super.onResume()
        h.post(loop)
    }

    override fun onPause() {
        h.removeCallbacks(loop)
        super.onPause()
    }

    private fun refresh() {
        val bi = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val status = bi.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        val plugged = bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        var volt = bi.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0).toDouble()
        if (volt in 1.0..100.0) volt *= 1000.0
        val temp = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
        val health = when (bi.getIntExtra(BatteryManager.EXTRA_HEALTH, 1)) {
            2 -> "Good"
            3 -> "Overheated"
            4 -> "Dead"
            5 -> "Over voltage"
            7 -> "Cold"
            else -> "Unknown"
        }
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val src = when (plugged) {
            1 -> "AC charger"
            2 -> "USB"
            4 -> "Wireless"
            else -> "Not plugged"
        }
        val raw = try { bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) } catch (e: Exception) { 0L }
        val ma = if (Math.abs(raw) < 20000) Math.abs(raw).toDouble() else Math.abs(raw) / 1000.0
        val watts = ma / 1000.0 * (volt / 1000.0)
        val counter = try { bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) / 1000 } catch (e: Exception) { 0L }
        val remain = if (Build.VERSION.SDK_INT >= 28) {
            try { bm.computeChargeTimeRemaining() } catch (e: Exception) { -1L }
        } else -1L

        val sb = StringBuilder()
        sb.append("Battery: $level%   (left ${100 - level}% to full)\n")
        sb.append("State: ${if (status == BatteryManager.BATTERY_STATUS_FULL) "Full" else if (charging) "Charging" else "Discharging"}\n")
        sb.append("Source: $src\n")
        sb.append(String.format(Locale.US, "Voltage: %.2f V\n", volt / 1000.0))
        if (ma > 0) sb.append(String.format(Locale.US, "Current: ~%.0f mA\nPower: ~%.1f W\n", ma, watts))
        if (counter > 0) sb.append("Stored charge: ~$counter mAh\n")
        if (charging && remain > 0) {
            val mnt = remain / 60000
            sb.append("Time to full: ~${mnt / 60}h ${mnt % 60}m\n")
        }
        sb.append(String.format(Locale.US, "Temperature: %.1f °C\nHealth: %s", temp, health))
        if (temp >= 42) sb.append("\n\n⚠ The phone is hot. Stop heavy use, remove the cover and let it cool.")
        if (!charging && level <= 20) sb.append("\n\n⚠ Battery is low. Turn on Battery saver or plug in the charger.")
        if (charging && level >= 90 && status != BatteryManager.BATTERY_STATUS_FULL) sb.append("\n\nTip: unplugging near 80–90% is gentler on the battery.")
        tv.text = sb.toString()
    }
}
