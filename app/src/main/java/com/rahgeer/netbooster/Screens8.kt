package com.rahgeer.netbooster

import android.app.AppOpsManager
import android.app.PendingIntent
import android.app.usage.NetworkStatsManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.Bundle
import android.os.Process
import android.widget.RemoteViews
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Suppress("DEPRECATION")
private fun p8Access(c: Context): Boolean {
    val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED
}

private fun p8Dev(c: Context, type: Int, s: Long, e: Long): Long {
    return try {
        val nsm = c.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val b = nsm.querySummaryForDevice(type, null, s, e)
        b.rxBytes + b.txBytes
    } catch (ex: Exception) {
        0L
    }
}

private fun p8Day(daysAgo: Int): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
    return cal.timeInMillis
}

class PdfReportActivity : AppCompatActivity() {
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "PDF Report")
        p.addView(UI.text(this, "Creates a PDF with the last 7 days of data use and your speed test history. You can then share it or save it to Drive.", 13f, "#E7EDF4"))
        val btn = UI.button(this, "CREATE & SHARE PDF", "#087BCE")
        status = UI.text(this, "", 14f)
        btn.setOnClickListener { make(btn) }
        p.addView(btn)
        p.addView(status)
    }

    private fun make(btn: android.view.View) {
        btn.isEnabled = false
        status.text = "Creating..."
        Thread {
            try {
                val lines = ArrayList<String>()
                val now = System.currentTimeMillis()
                lines.add("RAHGEER NET BOOSTER - Network Report")
                lines.add("Created: " + SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault()).format(Date(now)))
                lines.add("")
                lines.add("Last 7 days data usage (Android system statistics)")
                if (p8Access(this)) {
                    val df = SimpleDateFormat("EEE dd MMM", Locale.getDefault())
                    for (i in 6 downTo 0) {
                        val s = p8Day(i)
                        val e = if (i == 0) now else p8Day(i - 1)
                        val w = p8Dev(this, ConnectivityManager.TYPE_WIFI, s, e)
                        val m = p8Dev(this, ConnectivityManager.TYPE_MOBILE, s, e)
                        lines.add("${df.format(Date(s))}:  Wi-Fi ${UI.fmt(w)}   |   Mobile ${UI.fmt(m)}")
                    }
                } else {
                    lines.add("Usage access was not granted, so data use is not included.")
                }
                lines.add("")
                lines.add("Speed test history (newest last)")
                val hist = (getSharedPreferences("rnb", MODE_PRIVATE).getString("hist", "") ?: "")
                    .split("\n").filter { it.isNotBlank() }.map { it.split("|") }.filter { it.size >= 5 }
                if (hist.isEmpty()) lines.add("No speed tests recorded yet.")
                val df2 = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
                for (f in hist) {
                    lines.add("${df2.format(Date(f[0].toLong()))}:  Down ${f[1]} Mbps   Up ${f[2]} Mbps   Ping ${f[3]} ms   Jitter ${f[4]} ms")
                }
                lines.add("")
                lines.add("Results vary with congestion, server distance and ISP conditions.")

                val doc = PdfDocument()
                val paint = Paint()
                var pageNo = 1
                var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
                var y = 50f
                for ((i, l) in lines.withIndex()) {
                    if (y > 800f) {
                        doc.finishPage(page)
                        pageNo++
                        page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
                        y = 50f
                    }
                    paint.textSize = if (i == 0) 18f else 11f
                    paint.isFakeBoldText = i == 0
                    page.canvas.drawText(l, 40f, y, paint)
                    y += if (i == 0) 30f else 20f
                }
                doc.finishPage(page)
                val dir = File(cacheDir, "reports")
                dir.mkdirs()
                val f = File(dir, "RahgeerReport.pdf")
                FileOutputStream(f).use { doc.writeTo(it) }
                doc.close()
                val uri = FileProvider.getUriForFile(this, "$packageName.files", f)
                runOnUiThread {
                    status.text = "PDF ready."
                    val i = Intent(Intent.ACTION_SEND).apply {
                        type = "application/pdf"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(i, "Share report"))
                    btn.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Could not create the PDF."; btn.isEnabled = true }
            }
        }.start()
    }
}

class NetWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        for (id in ids) {
            val v = RemoteViews(c.packageName, R.layout.widget_net)
            val rx = TrafficStats.getTotalRxBytes()
            val tx = TrafficStats.getTotalTxBytes()
            v.setTextViewText(R.id.w_text,
                "${UI.netType(c)} • ${if (UI.online(c)) "Online" else "Offline"}\n⬇ ${UI.fmt(rx)}  ⬆ ${UI.fmt(tx)}")
            val pi = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            v.setOnClickPendingIntent(R.id.w_root, pi)
            m.updateAppWidget(id, v)
        }
    }
}
