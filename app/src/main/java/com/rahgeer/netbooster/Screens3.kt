package com.rahgeer.netbooster

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.os.Vibrator
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class PhoneActivity : AppCompatActivity() {
    private var torch = false
    private var colorIdx = 0

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = UI.page(this, "Phone Health & Tests")

        fun section(title: String, body: String) {
            val c = UI.card(this)
            c.addView(UI.text(this, title, 15f, "#24C9F5", true))
            c.addView(UI.text(this, body, 13f))
            p.addView(c)
        }

        val dm = resources.displayMetrics
        section("Device",
            "Model: ${Build.MANUFACTURER} ${Build.MODEL}\nAndroid: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                "Security patch: ${Build.VERSION.SECURITY_PATCH}\nScreen: ${dm.widthPixels}x${dm.heightPixels}, ${dm.densityDpi} dpi\n" +
                "Note: Android does not let apps read the phone's purchase date.")

        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val sf = StatFs(Environment.getDataDirectory().path)
        val totalS = sf.blockCountLong * sf.blockSizeLong
        val freeS = sf.availableBlocksLong * sf.blockSizeLong
        section("Memory & Storage",
            "RAM total: ${UI.fmt(mi.totalMem)}\nRAM free now: ${UI.fmt(mi.availMem)}\n\n" +
                "Storage total: ${UI.fmt(totalS)}\nStorage used: ${UI.fmt(totalS - freeS)}\nStorage free: ${UI.fmt(freeS)}")

        val up = SystemClock.elapsedRealtime() / 1000
        section("Running time", "On since last restart: ${up / 86400} days ${(up % 86400) / 3600} hours ${(up % 3600) / 60} min")

        val bi = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (bi != null) {
            val lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val temp = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
            val health = when (bi.getIntExtra(BatteryManager.EXTRA_HEALTH, 1)) {
                2 -> "Good"
                3 -> "Overheated"
                4 -> "Dead"
                5 -> "Over voltage"
                7 -> "Cold"
                else -> "Unknown"
            }
            val charging = bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            section("Battery", "Level: $lvl%\nTemperature: $temp °C\nHealth: $health\nCharging: ${if (charging) "Yes" else "No"}")
        }

        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        fun has(t: Int) = if (sm.getDefaultSensor(t) != null) "OK" else "Not found"
        section("Sensors",
            "Accelerometer: ${has(Sensor.TYPE_ACCELEROMETER)}\nGyroscope: ${has(Sensor.TYPE_GYROSCOPE)}\n" +
                "Proximity: ${has(Sensor.TYPE_PROXIMITY)}\nLight: ${has(Sensor.TYPE_LIGHT)}\nCompass: ${has(Sensor.TYPE_MAGNETIC_FIELD)}")

        p.addView(UI.text(this, "Tests", 18f, "#24C9F5", true))

        val sp = UI.button(this, "🔊 SPEAKER TEST", "#087BCE")
        sp.setOnClickListener {
            try {
                ToneGenerator(AudioManager.STREAM_MUSIC, 80).startTone(ToneGenerator.TONE_DTMF_5, 1000)
                Toast.makeText(this, "You should hear a beep. No sound = speaker or volume problem.", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Could not play sound", Toast.LENGTH_SHORT).show()
            }
        }
        val vb = UI.button(this, "📳 VIBRATION TEST", "#087BCE")
        vb.setOnClickListener {
            try {
                (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(600)
            } catch (e: Exception) {
                Toast.makeText(this, "Vibration not available", Toast.LENGTH_SHORT).show()
            }
        }
        val fl = UI.button(this, "🔦 FLASHLIGHT TEST", "#087BCE")
        fl.setOnClickListener {
            try {
                val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
                torch = !torch
                cm.setTorchMode(cm.cameraIdList[0], torch)
            } catch (e: Exception) {
                Toast.makeText(this, "Flashlight not available", Toast.LENGTH_SHORT).show()
            }
        }
        val sc = UI.button(this, "🖥 SCREEN COLOR TEST", "#087BCE")
        val colors = listOf("#FF0000", "#00FF00", "#0000FF", "#FFFFFF", "#000000", "#081B35")
        sc.setOnClickListener {
            colorIdx = (colorIdx + 1) % colors.size
            (p.parent as View).setBackgroundColor(Color.parseColor(colors[colorIdx]))
        }
        for (x in listOf(sp, vb, fl, sc)) p.addView(x)
        p.addView(UI.text(this, "Screen test: press it repeatedly. Look for dead pixels or color patches. Last color restores the app background.", 12f, "#E7EDF4"))
    }
}
