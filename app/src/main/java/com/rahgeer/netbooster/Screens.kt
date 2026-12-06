package com.rahgeer.netbooster

import android.content.Context
import android.content.Intent
import android.net.TrafficStats
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

private fun fetch(url: String, limitMs: Long): Pair<Long, Double> {
    val c = URL(url).openConnection() as HttpURLConnection
    c.connectTimeout = 8000
    c.readTimeout = 8000
    val start = System.nanoTime()
    var total = 0L
    val buf = ByteArray(65536)
    c.inputStream.use { s ->
        while (true) {
            val n = s.read(buf)
            if (n < 0) break
            total += n
            if ((System.nanoTime() - start) / 1e6 > limitMs) break
        }
    }
    c.disconnect()
    return Pair(total, (System.nanoTime() - start) / 1e9)
}

private fun pingMs(): Double {
    val t = System.nanoTime()
    fetch("https://speed.cloudflare.com/__down?bytes=0", 5000)
    return (System.nanoTime() - t) / 1e6
}

private fun dnsMs(server: String): Double? = try {
    val bo = ByteArrayOutputStream()
    bo.write(byteArrayOf(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
    for (part in listOf("example", "com")) {
        bo.write(part.length)
        bo.write(part.toByteArray())
    }
    bo.write(byteArrayOf(0, 0, 1, 0, 1))
    val data = bo.toByteArray()
    val s = DatagramSocket()
    s.soTimeout = 3000
    val addr = InetAddress.getByName(server)
    val t = System.nanoTime()
    s.send(DatagramPacket(data, data.size, addr, 53))
    val r = DatagramPacket(ByteArray(512), 512)
    s.receive(r)
    s.close()
    (System.nanoTime() - t) / 1e6
} catch (e: Exception) {
    null
}

class SpeedTestActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var out: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Speed Test")
        val btn = UI.button(this, "START SPEED TEST", "#087BCE")
        status = UI.text(this, "Press START", 16f)
        out = UI.text(this, "", 20f, "#24C9F5", true)
        btn.setOnClickListener { run(btn) }
        p.addView(btn)
        p.addView(status)
        p.addView(out)
        p.addView(UI.text(this, "Results vary with network congestion, test server distance and ISP conditions. Server: speed.cloudflare.com", 12f, "#E7EDF4"))
    }

    private fun st(s: String) = runOnUiThread { status.text = s }

    private fun run(btn: View) {
        btn.isEnabled = false
        out.text = ""
        Thread {
            try {
                st("Testing ping...")
                val pings = ArrayList<Double>()
                pingMs()
                repeat(5) { pings.add(pingMs()) }
                val ping = pings.average()
                val jitter = pings.zipWithNext { a, b -> Math.abs(a - b) }.average()
                st("Testing download...")
                val d = fetch("https://speed.cloudflare.com/__down?bytes=30000000", 8000)
                val down = d.first * 8 / d.second / 1e6
                st("Testing upload...")
                val size = 65536 * 80
                val c = URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 8000
                c.readTimeout = 15000
                c.setFixedLengthStreamingMode(size)
                val chunk = ByteArray(65536)
                val t = System.nanoTime()
                c.outputStream.use { o -> repeat(80) { o.write(chunk) } }
                c.responseCode
                val up = size * 8 / ((System.nanoTime() - t) / 1e9) / 1e6
                c.disconnect()
                val res = "Download: %.1f Mbps\nUpload: %.1f Mbps\nPing: %.0f ms\nJitter: %.1f ms".format(down, up, ping, jitter)
                runOnUiThread { out.text = res; status.text = "Done" }
            } catch (e: Exception) {
                runOnUiThread { status.text = "Test failed. Check your internet connection." }
            }
            runOnUiThread { btn.isEnabled = true }
        }.start()
    }
}

class LiveMonitorActivity : AppCompatActivity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var tv: TextView
    private var lastRx = 0L
    private var lastTx = 0L

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Live Monitor")
        tv = UI.text(this, "", 18f)
        p.addView(tv)
        p.addView(UI.text(this, "This shows total device traffic, not individual apps.", 12f, "#E7EDF4"))
        lastRx = TrafficStats.getTotalRxBytes()
        lastTx = TrafficStats.getTotalTxBytes()
        tick()
    }

    private fun tick() {
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        tv.text = "Network: ${UI.netType(this)}\nInternet: ${if (UI.online(this)) "Available" else "Not available"}\n\n" +
            "Download: ${UI.fmt(rx - lastRx)}/s\nUpload: ${UI.fmt(tx - lastTx)}/s\n\n" +
            "Total received (since boot): ${UI.fmt(rx)}\nTotal sent (since boot): ${UI.fmt(tx)}"
        lastRx = rx
        lastTx = tx
        h.postDelayed({ tick() }, 1000)
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

class WifiActivity : AppCompatActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Wi-Fi Analyzer")
        if (UI.netType(this) != "Wi-Fi") {
            p.addView(UI.text(this, "Not connected to Wi-Fi.", 18f))
            return
        }
        val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val i = wm.connectionInfo
        val rssi = i.rssi
        val quality = when {
            rssi >= -55 -> "Excellent"
            rssi >= -67 -> "Good"
            rssi >= -80 -> "Weak"
            else -> "Very weak"
        }
        p.addView(UI.text(this, "Signal: $quality\nRSSI: $rssi dBm\nLink speed: ${i.linkSpeed} Mbps\nFrequency: ${i.frequency} MHz", 18f))
        var tips = "Tips:\n• Keep the router in an open, central place.\n• Reduce walls and metal objects between you and the router."
        if (rssi < -67) tips += "\n• Your signal is weak: move closer to the router."
        tips += "\n• If slow at all times, try another Wi-Fi channel or restart the router."
        p.addView(UI.text(this, tips, 14f, "#E7EDF4"))
    }
}

class DnsActivity : AppCompatActivity() {
    private lateinit var out: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "DNS Optimizer")
        val btn = UI.button(this, "TEST DNS SPEED", "#087BCE")
        out = UI.text(this, "Cloudflare: 1.1.1.1, 1.0.0.1\nGoogle: 8.8.8.8, 8.8.4.4\nQuad9: 9.9.9.9, 149.112.112.112", 14f)
        btn.setOnClickListener { test(btn) }
        p.addView(btn)
        p.addView(out)
        val set = UI.button(this, "OPEN NETWORK SETTINGS", "#0B2A4F")
        set.setOnClickListener { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        p.addView(set)
        p.addView(UI.text(this, "To use a DNS: Settings > Network & internet > Private DNS > Private DNS provider hostname. Use one.one.one.one (Cloudflare), dns.google (Google) or dns.quad9.net (Quad9).\n\nA faster DNS can make pages start loading sooner. It does not increase your internet bandwidth.", 13f, "#E7EDF4"))
    }

    private fun test(btn: View) {
        btn.isEnabled = false
        out.text = "Testing..."
        Thread {
            val list = listOf(
                Triple("Cloudflare", "1.1.1.1", "one.one.one.one"),
                Triple("Google", "8.8.8.8", "dns.google"),
                Triple("Quad9", "9.9.9.9", "dns.quad9.net")
            )
            val sb = StringBuilder()
            var best = ""
            var bestMs = Double.MAX_VALUE
            for (x in list) {
                val r = (1..3).mapNotNull { dnsMs(x.second) }
                if (r.isEmpty()) {
                    sb.append("${x.first}: no response\n")
                } else {
                    val avg = r.average()
                    sb.append("${x.first}: %.0f ms\n".format(avg))
                    if (avg < bestMs) { bestMs = avg; best = "${x.first} (${x.third})" }
                }
            }
            if (best.isNotEmpty()) sb.append("\nFastest now: $best")
            runOnUiThread { out.text = sb.toString(); btn.isEnabled = true }
        }.start()
    }
}

class DiagnosisActivity : AppCompatActivity() {
    private lateinit var out: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Network Diagnosis")
        val btn = UI.button(this, "RUN CHECK", "#1BAA4B")
        out = UI.text(this, "Press RUN CHECK", 15f)
        btn.setOnClickListener { run(btn) }
        p.addView(btn)
        p.addView(out)
    }

    @Suppress("DEPRECATION")
    private fun run(btn: View) {
        btn.isEnabled = false
        out.text = "Checking..."
        Thread {
            val sb = StringBuilder()
            sb.append("Network: ${UI.netType(this)}\n")
            if (!UI.online(this)) {
                sb.append("\nProblem: No working internet.\nCause: No signal, no data or Wi-Fi without internet.\nSolution: Turn Airplane mode on and off. For Wi-Fi, restart the router. For mobile data, check balance and signal.\n")
            } else {
                var dnsOk = true
                val t = System.nanoTime()
                try { InetAddress.getByName("google.com") } catch (e: Exception) { dnsOk = false }
                val dns = (System.nanoTime() - t) / 1e6
                if (!dnsOk) {
                    sb.append("\nProblem: DNS not resolving.\nSolution: Set Private DNS to dns.google or one.one.one.one (see DNS Optimizer).\n")
                } else if (dns > 300) {
                    sb.append("\nProblem: Slow DNS (%.0f ms).\nSolution: Try Private DNS: one.one.one.one.\n".format(dns))
                } else sb.append("\nDNS: OK (%.0f ms)\n".format(dns))
                try {
                    pingMs()
                    val pings = (1..4).map { pingMs() }
                    val avg = pings.average()
                    val jit = pings.zipWithNext { a, c -> Math.abs(a - c) }.average()
                    sb.append("Ping: %.0f ms, Jitter: %.1f ms\n".format(avg, jit))
                    if (avg > 150) sb.append("Problem: High latency.\nCause: Weak signal or congestion.\nSolution: Move closer to router or tower, or try later.\n")
                    if (jit > 50) sb.append("Problem: Unstable connection (high jitter).\nSolution: Change location or restart the router.\n")
                } catch (e: Exception) {
                    sb.append("Problem: Could not reach test server.\nSolution: Retry in a minute.\n")
                }
                if (UI.netType(this) == "Wi-Fi") {
                    val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    val r = wm.connectionInfo.rssi
                    sb.append("Wi-Fi signal: $r dBm\n")
                    if (r < -75) sb.append("Problem: Weak Wi-Fi.\nSolution: Move closer to the router.\n")
                }
            }
            sb.append("\nPress RUN CHECK again to retest.")
            runOnUiThread { out.text = sb.toString(); btn.isEnabled = true }
        }.start()
    }
}

class SoonActivity : AppCompatActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, intent.getStringExtra("title") ?: "")
        p.addView(UI.text(this, "Coming in the next stage.", 18f))
    }
}
