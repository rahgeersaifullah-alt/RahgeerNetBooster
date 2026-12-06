package com.rahgeer.netbooster

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

class BoostActivity : AppCompatActivity() {
    private fun freeRam(): Long {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.availMem
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    @Suppress("DEPRECATION")
    private fun build() {
        val p = UI.page(this, "Boost & Clean")
        val out = UI.text(this, "Press BOOST NOW to ask Android to stop background apps and free memory.", 14f)
        val boost = UI.button(this, "🧹 BOOST NOW", "#1BAA4B")
        val net = UI.button(this, "🚀 NET BOOST (BEST DNS)", "#087BCE")
        p.addView(boost)
        p.addView(out)
        p.addView(net)
        p.addView(UI.text(this, "Android may restart some apps by itself, so the effect is light. Net boost finds the fastest DNS; it cannot raise your ISP speed.", 12f, "#E7EDF4"))

        boost.setOnClickListener {
            boost.isEnabled = false
            val before = freeRam()
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            var n = 0
            for (a in packageManager.getInstalledApplications(0)) {
                if (a.packageName != packageName && (a.flags and ApplicationInfo.FLAG_SYSTEM) == 0) {
                    am.killBackgroundProcesses(a.packageName)
                    n++
                }
            }
            out.text = "Asked Android to stop background work of $n apps..."
            Handler(Looper.getMainLooper()).postDelayed({
                val after = freeRam()
                val diff = after - before
                out.text = "Free RAM before: ${UI.fmt(before)}\nFree RAM now: ${UI.fmt(after)}\n" +
                    if (diff > 0) "Freed about ${UI.fmt(diff)}." else "No measurable change."
                boost.isEnabled = true
            }, 2000)
        }
        net.setOnClickListener { startActivity(Intent(this, SmartOptimizeActivity::class.java)) }

        p.addView(UI.text(this, "Safety check", 18f, "#24C9F5", true))
        p.addView(UI.text(this, "Apps installed from outside Google Play. Many are safe (other app stores). Uninstall any you do not recognize.", 12f, "#E7EDF4"))
        val pm = packageManager
        var count = 0
        for (a in pm.getInstalledApplications(0)) {
            if ((a.flags and ApplicationInfo.FLAG_SYSTEM) != 0 || a.packageName == packageName) continue
            val inst = pm.getInstallerPackageName(a.packageName)
            if (inst == "com.android.vending") continue
            count++
            val card = UI.card(this)
            card.addView(UI.text(this, pm.getApplicationLabel(a).toString(), 14f, "#F4F8FC", true))
            card.addView(UI.text(this, "${a.packageName}\nSource: ${inst ?: "unknown / file install"}", 11f, "#E7EDF4"))
            val un = UI.button(this, "UNINSTALL", "#B3261E")
            un.setOnClickListener { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.packageName}"))) }
            card.addView(un)
            p.addView(card)
        }
        if (count == 0) p.addView(UI.text(this, "No such apps found.", 14f))
    }
}
