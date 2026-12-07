package com.rahgeer.netbooster

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale

class GameActivity : AppCompatActivity() {
    private val h = Handler(Looper.getMainLooper())
    private val samples = ArrayList<Double>()
    private var running = false
    private lateinit var verdict: TextView
    private lateinit var out: TextView
    private lateinit var tips: TextView

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            Thread {
                val ms = measure()
                synchronized(samples) {
                    samples.add(ms)
                    if (samples.size > 30) samples.removeAt(0)
                }
                runOnUiThread { render() }
            }.start()
            h.postDelayed(this, 1000)
        }
    }

    private fun measure(): Double {
        return try {
            val t = System.nanoTime()
            Socket().use { it.connect(InetSocketAddress("1.1.1.1", 443), 2000) }
            (System.nanoTime() - t) / 1e6
        } catch (e: Exception) {
            -1.0
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Game Mode")
        p.addView(UI.text(this, "Keeps your connection steady while you play and shows live ping, jitter and packet loss. It cannot make your ping lower than your real network allows.", 12f, "#E7EDF4"))

        val start = UI.button(this, "🎮 START GAME MODE", "#1BAA4B")
        val stop = UI.button(this, "STOP MONITOR", "#B3261E")
        start.setOnClickListener {
            try {
                ContextCompat.startForegroundService(this, Intent(this, BoosterService::class.java))
            } catch (e: Exception) { }
            if (!running) {
                running = true
                synchronized(samples) { samples.clear() }
                h.post(loop)
            }
        }
        stop.setOnClickListener {
            running = false
            h.removeCallbacks(loop)
        }
        p.addView(start)
        p.addView(stop)

        verdict = UI.text(this, "Press START GAME MODE", 20f, "#24C9F5", true)
        out = UI.text(this, "", 16f)
        tips = UI.text(this, "", 13f, "#E7EDF4")
        p.addView(verdict)
        p.addView(out)
        p.addView(tips)

        val fw = UI.button(this, "🧱 BLOCK OTHER APPS (FIREWALL)", "#087BCE")
        fw.setOnClickListener { startActivity(Intent(this, FirewallActivity::class.java)) }
        val dnd = UI.button(this, "🔕 DO NOT DISTURB SETTINGS", "#0B2A4F")
        dnd.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
        p.addView(fw)
        p.addView(dnd)
        p.addView(UI.text(this, "Tip: in App Firewall, switch ON the apps you do not need while gaming, then press APPLY. Do not block your game.", 12f, "#E7EDF4"))
    }

    private fun render() {
        val list = synchronized(samples) { ArrayList(samples) }
        if (list.isEmpty()) return
        val ok = list.filter { it >= 0 }
        val lost = list.size - ok.size
        val lossPct = lost * 100.0 / list.size
        if (ok.isEmpty()) {
            verdict.text = "No internet"
            verdict.setTextColor(Color.parseColor("#FF5A5A"))
            out.text = "Packet loss: 100%"
            tips.text = "Check Wi-Fi or mobile data."
            return
        }
        val avg = ok.average()
        val mn = ok.minOrNull() ?: 0.0
        val mx = ok.maxOrNull() ?: 0.0
        val jit = if (ok.size > 1) ok.zipWithNext { a, c -> Math.abs(a - c) }.average() else 0.0
        val last = ok.last()

        val label: String
        val color: String
        if (lossPct >= 5) {
            label = "Packet loss: game may rubber-band"
            color = "#FF5A5A"
        } else if (avg < 60 && jit < 15) {
            label = "Excellent for games"
            color = "#1BAA4B"
        } else if (avg < 100 && jit < 30) {
            label = "Good for games"
            color = "#24C9F5"
        } else {
            label = "Unstable"
            color = "#FFB020"
        }
        verdict.text = label
        verdict.setTextColor(Color.parseColor(color))
        out.text = String.format(Locale.US,
            "Ping now: %.0f ms\nAverage: %.0f ms\nBest: %.0f ms   Worst: %.0f ms\nJitter: %.1f ms\nPacket loss: %.0f%%",
            last, avg, mn, mx, jit, lossPct)

        val t = StringBuilder()
        if (jit > 30 || mx > avg * 3) t.append("• Ping is jumping: close downloads and video on other devices, and move closer to the router.\n")
        if (avg > 100) t.append("• High ping: the signal is weak or the server is far. Try another place or network.\n")
        if (lossPct >= 5) t.append("• Packets are being lost: restart the router, or switch between Wi-Fi and mobile data.\n")
        if (UI.netType(this) == "Mobile data" && (jit > 30 || avg > 100)) t.append("• On mobile data: try Wi-Fi 5 GHz if you have it.\n")
        if (t.isEmpty()) t.append("• Connection looks steady. Keep Game Mode on while you play.")
        tips.text = t.toString()
    }

    override fun onPause() {
        running = false
        h.removeCallbacks(loop)
        super.onPause()
    }
}
