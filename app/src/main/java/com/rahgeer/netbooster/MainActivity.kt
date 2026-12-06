package com.rahgeer.netbooster

import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var tvType: TextView
    private lateinit var tvNet: TextView
    private lateinit var tvDown: TextView
    private lateinit var tvUp: TextView
    private lateinit var tvTotal: TextView
    private var lastRx = 0L
    private var lastTx = 0L

    private fun tv(size: Float, color: String): TextView = TextView(this).apply {
        textSize = size; setTextColor(android.graphics.Color.parseColor(color)); setPadding(0, 12, 0, 12)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(48, 96, 48, 48)
            setBackgroundColor(android.graphics.Color.parseColor("#081B35")); gravity = Gravity.TOP
        }
        root.addView(tv(24f, "#24C9F5").apply { text = "RAHGEER NET BOOSTER" })
        root.addView(tv(12f, "#F4F8FC").apply { text = "SMART NETWORK • BETTER SPEED • STRONGER CONNECTION" })
        tvType = tv(18f, "#F4F8FC"); tvNet = tv(18f, "#F4F8FC")
        tvDown = tv(18f, "#F4F8FC"); tvUp = tv(18f, "#F4F8FC"); tvTotal = tv(16f, "#E7EDF4")
        listOf(tvType, tvNet, tvDown, tvUp, tvTotal).forEach { root.addView(it) }
        setContentView(root)
        lastRx = TrafficStats.getTotalRxBytes(); lastTx = TrafficStats.getTotalTxBytes()
        tick()
    }

    private fun fmt(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.2f GB".format(bytes / 1073741824.0)
        bytes >= 1L shl 20 -> "%.2f MB".format(bytes / 1048576.0)
        else -> "%.1f KB".format(bytes / 1024.0)
    }

    private fun tick() {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        tvType.text = "Network: " + when {
            caps == null -> "None"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Other"
        }
        tvNet.text = "Internet: " + if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) "Available" else "Not available"
        val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes()
        tvDown.text = "Download: ${fmt(rx - lastRx)}/s"
        tvUp.text = "Upload: ${fmt(tx - lastTx)}/s"
        tvTotal.text = "Since boot — received ${fmt(rx)} • sent ${fmt(tx)}"
        lastRx = rx; lastTx = tx
        h.postDelayed({ tick() }, 1000)
    }

    override fun onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy() }
}
