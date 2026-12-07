package com.rahgeer.netbooster

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

object UI {
    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun lang(c: Context): String =
        c.getSharedPreferences("rnb", Context.MODE_PRIVATE).getString("lang", "en") ?: "en"

    fun tr(c: Context, s: String): String = if (lang(c) == "ur") Tr.t(s) else s

    fun hook(root: View, c: Context) {
        if (lang(c) != "ur") return
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        root.viewTreeObserver.addOnGlobalLayoutListener { walk(root) }
    }

    private fun walk(v: View) {
        if (v is TextView && v !is EditText) {
            val s = v.text.toString()
            val t = Tr.t(s)
            if (t != s) v.text = t
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
    }

    private fun darker(hex: String): Int {
        val c = Color.parseColor(hex)
        return Color.rgb((Color.red(c) * 0.72f).toInt(), (Color.green(c) * 0.72f).toInt(), (Color.blue(c) * 0.72f).toInt())
    }

    fun bg(c: Context, fill: String, stroke: String): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.parseColor(fill), darker(fill))).apply {
            setStroke(dp(c, 1), Color.parseColor(stroke))
            cornerRadius = dp(c, 18).toFloat()
        }

    fun text(c: Context, s: String, size: Float, color: String = "#F4F8FC", bold: Boolean = false): TextView =
        TextView(c).apply {
            text = tr(c, s)
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(c, 4), 0, dp(c, 4))
        }

    fun card(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = bg(c, "#0E3260", "#087BCE")
        setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12))
        elevation = dp(c, 4).toFloat()
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(c, 8), 0, dp(c, 8)) }
    }

    fun button(c: Context, label: String, color: String): Button = Button(c).apply {
        text = tr(c, label)
        setTextColor(Color.WHITE)
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        isAllCaps = false
        elevation = dp(c, 3).toFloat()
        background = bg(c, color, "#24C9F5")
    }

    fun page(a: Activity, title: String): LinearLayout {
        val sv = ScrollView(a).apply { setBackgroundColor(Color.parseColor("#061426")) }
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(a, 16), dp(a, 40), dp(a, 16), dp(a, 16))
        }
        root.addView(text(a, title, 24f, "#24C9F5", true))
        sv.addView(root)
        a.setContentView(sv)
        hook(sv, a)
        return root
    }

    fun fmt(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.2f GB".format(bytes / 1073741824.0)
        bytes >= 1L shl 20 -> "%.2f MB".format(bytes / 1048576.0)
        else -> "%.1f KB".format(bytes / 1024.0)
    }

    fun netType(c: Context): String {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "None"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Other"
        }
    }

    fun online(c: Context): Boolean {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        return caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
}
