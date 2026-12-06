package com.rahgeer.netbooster

import android.app.AppOpsManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Switch
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import java.util.Calendar

@Suppress("DEPRECATION")
private fun a7Access(c: Context): Boolean {
    val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
}

private fun a7Device(c: Context, s: Long, e: Long): Long {
    return try {
        val nsm = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val b = nsm.querySummaryForDevice(ConnectivityManager.TYPE_MOBILE, null, s, e)
        b.rxBytes + b.txBytes
    } catch (ex: Exception) {
        0L
    }
}

private fun a7Tether(c: Context, s: Long, e: Long): Long {
    var total = 0L
    try {
        val nsm = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val st = nsm.querySummary(ConnectivityManager.TYPE_MOBILE, null, s, e)
        val b = NetworkStats.Bucket()
        while (st.hasNextBucket()) {
            st.getNextBucket(b)
            if (b.uid == NetworkStats.Bucket.UID_TETHERING) total += b.rxBytes + b.txBytes
        }
        st.close()
    } catch (ex: Exception) { }
    return total
}

private fun a7Notify(c: Context, id: Int, title: String, text: String) {
    val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    if (Build.VERSION.SDK_INT >= 26) {
        nm.createNotificationChannel(NotificationChannel("rnb_alerts", "Alerts", NotificationManager.IMPORTANCE_DEFAULT))
    }
    val n = NotificationCompat.Builder(c, "rnb_alerts")
        .setSmallIcon(android.R.drawable.stat_sys_warning)
        .setContentTitle(title)
        .setContentText(text)
        .setAutoCancel(true)
        .build()
    nm.notify(id, n)
}

private fun a7Check(c: Context) {
    if (!a7Access(c)) return
    val sp = c.getSharedPreferences("rnb", Context.MODE_PRIVATE)
    val now = System.currentTimeMillis()
    val cal = Calendar.getInstance()
    val dayKey = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.DAY_OF_YEAR)}"
    val monthKey = "${cal.get(Calendar.YEAR)}-${cal.get(Calendar.MONTH)}"
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val dayStart = cal.timeInMillis
    cal.set(Calendar.DAY_OF_MONTH, 1)
    val monthStart = cal.timeInMillis

    fun once(key: String, tag: String, level: Int): Boolean {
        val last = sp.getString("al_last_$tag", "") ?: ""
        val idx = last.lastIndexOf(':')
        val fire = if (idx < 0) true else {
            val lk = last.substring(0, idx)
            val ll = last.substring(idx + 1).toIntOrNull() ?: 0
            lk != key || ll < level
        }
        if (fire) sp.edit().putString("al_last_$tag", "$key:$level").apply()
        return fire
    }

    val limitGb = sp.getInt("limit_gb", 0)
    if (sp.getBoolean("al_month", false) && limitGb > 0) {
        val used = a7Device(c, monthStart, now)
        val pct = used * 100 / (limitGb * 1073741824L)
        val lvl = if (pct >= 100) 2 else if (pct >= 80) 1 else 0
        if (lvl > 0 && once(monthKey, "m", lvl)) {
            a7Notify(c, 1, "Mobile data limit", if (lvl == 2) "You have reached your monthly limit ($pct%)." else "You have used $pct% of your monthly limit.")
        }
    }
    val hsMb = sp.getInt("hs_limit_mb", 0)
    if (sp.getBoolean("al_hs", false) && hsMb > 0) {
        val used = a7Tether(c, dayStart, now)
        val pct = used * 100 / (hsMb * 1048576L)
        val lvl = if (pct >= 100) 2 else if (pct >= 80) 1 else 0
        if (lvl > 0 && once(dayKey, "h", lvl)) {
            a7Notify(c, 2, "Hotspot data limit", if (lvl == 2) "Hotspot limit reached today. Turn it off in phone settings." else "Hotspot is at $pct% of today's limit.")
        }
    }
    if (sp.getBoolean("al_day", false)) {
        val used = a7Device(c, dayStart, now)
        if (used >= 1073741824L && once(dayKey, "d", 1)) {
            a7Notify(c, 3, "High data use today", "You have used ${UI.fmt(used)} of mobile data today.")
        }
    }
}

class AlertJob : JobService() {
    override fun onStartJob(p: JobParameters?): Boolean {
        Thread {
            try { a7Check(this) } catch (e: Exception) { }
            jobFinished(p, false)
        }.start()
        return true
    }

    override fun onStopJob(p: JobParameters?): Boolean = false
}

class AlertsActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 3)
        }
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun reschedule() {
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        val js = getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
        val any = sp.getBoolean("al_month", false) || sp.getBoolean("al_hs", false) || sp.getBoolean("al_day", false)
        if (any) {
            js.schedule(JobInfo.Builder(7, ComponentName(this, AlertJob::class.java)).setPeriodic(15 * 60 * 1000L).build())
        } else {
            js.cancel(7)
        }
    }

    private fun build() {
        val p = UI.page(this, "Smart Alerts")
        val sp = getSharedPreferences("rnb", MODE_PRIVATE)
        p.addView(UI.text(this, "Alerts are checked about every 15 minutes, using little battery. Each alert comes once per level. The monthly limit is set in Settings; the hotspot limit is set in Hotspot Monitor.", 12f, "#E7EDF4"))
        if (!a7Access(this)) {
            p.addView(UI.text(this, "Usage access is needed for alerts.", 14f))
            val g = UI.button(this, "GRANT USAGE ACCESS", "#087BCE")
            g.setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            p.addView(g)
        }
        fun sw(label: String, key: String) {
            val s = Switch(this)
            s.text = label
            s.setTextColor(Color.WHITE)
            s.isChecked = sp.getBoolean(key, false)
            s.setOnCheckedChangeListener { _, c ->
                sp.edit().putBoolean(key, c).apply()
                reschedule()
            }
            p.addView(s)
        }
        sw("Monthly mobile data limit", "al_month")
        sw("Hotspot data limit (today)", "al_hs")
        sw("High mobile data use today (over 1 GB)", "al_day")

        val test = UI.button(this, "SEND TEST NOTIFICATION", "#087BCE")
        test.setOnClickListener { a7Notify(this, 99, "RAHGEER NET BOOSTER", "Test alert works.") }
        val now = UI.button(this, "CHECK NOW", "#0B2A4F")
        now.setOnClickListener {
            Thread { try { a7Check(this) } catch (e: Exception) { } }.start()
            Toast.makeText(this, "Checked", Toast.LENGTH_SHORT).show()
        }
        p.addView(test)
        p.addView(now)
    }
}
