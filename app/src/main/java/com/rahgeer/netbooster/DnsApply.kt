package com.rahgeer.netbooster

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class DnsApplyActivity : AppCompatActivity() {
    private val cmd = "adb shell pm grant com.rahgeer.netbooster android.permission.WRITE_SECURE_SETTINGS"

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun granted(): Boolean =
        checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED

    private fun current(): String {
        val mode = try { Settings.Global.getString(contentResolver, "private_dns_mode") } catch (e: Exception) { null } ?: "unknown"
        val host = try { Settings.Global.getString(contentResolver, "private_dns_specifier") } catch (e: Exception) { null } ?: ""
        return if (mode == "hostname") "Private DNS: $host" else "Private DNS mode: $mode"
    }

    private fun apply(mode: String, host: String?) {
        try {
            if (host != null) Settings.Global.putString(contentResolver, "private_dns_specifier", host)
            Settings.Global.putString(contentResolver, "private_dns_mode", mode)
            Toast.makeText(this, "Applied", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "The one-time permission is missing", Toast.LENGTH_LONG).show()
        }
        build()
    }

    private fun build() {
        val p = UI.page(this, "DNS Auto-Apply")
        p.addView(UI.text(this, "A faster DNS can make websites and apps start loading sooner. It does not lower game ping or raise your internet speed.", 13f, "#E7EDF4"))
        p.addView(UI.text(this, "Now: ${current()}", 14f, "#24C9F5", true))

        val find = UI.button(this, "FIND THE FASTEST DNS FIRST", "#1BAA4B")
        find.setOnClickListener { startActivity(Intent(this, SmartOptimizeActivity::class.java)) }
        p.addView(find)

        if (granted()) {
            p.addView(UI.text(this, "Permission: ON. Press a provider to apply it now.", 13f, "#1BAA4B", true))
            val list = listOf(
                "Cloudflare (one.one.one.one)" to "one.one.one.one",
                "Google (dns.google)" to "dns.google",
                "Quad9 (dns.quad9.net)" to "dns.quad9.net",
                "AdGuard (dns.adguard-dns.com)" to "dns.adguard-dns.com"
            )
            for ((label, host) in list) {
                val b = UI.button(this, "APPLY  $label", "#087BCE")
                b.setOnClickListener { apply("hostname", host) }
                p.addView(b)
            }
            val auto = UI.button(this, "AUTOMATIC (phone default)", "#0B2A4F")
            auto.setOnClickListener { apply("opportunistic", null) }
            val off = UI.button(this, "TURN PRIVATE DNS OFF", "#B3261E")
            off.setOnClickListener { apply("off", null) }
            p.addView(auto)
            p.addView(off)
        } else {
            p.addView(UI.text(this, "Permission: not given yet. Android lets an app change DNS only after a one-time permission that is given from a computer:", 13f, "#FFB020"))
            p.addView(UI.text(this, "1) On the phone turn on Developer options and USB debugging.\n2) Connect the phone to a computer with adb installed.\n3) Run this command once:", 12f, "#E7EDF4"))
            p.addView(UI.text(this, cmd, 12f, "#24C9F5", true))
            val copy = UI.button(this, "COPY THE COMMAND", "#087BCE")
            copy.setOnClickListener {
                (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("cmd", cmd))
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
            }
            p.addView(copy)
            p.addView(UI.text(this, "Without a computer, set it by hand: Settings > search Private DNS > Private DNS provider hostname > type the name (for example dns.google) > Save.", 12f, "#E7EDF4"))
            val open = UI.button(this, "OPEN NETWORK SETTINGS", "#0B2A4F")
            open.setOnClickListener {
                try {
                    startActivity(Intent("android.settings.PRIVATE_DNS_SETTINGS"))
                } catch (e: Exception) {
                    startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                }
            }
            p.addView(open)
        }
    }
}
