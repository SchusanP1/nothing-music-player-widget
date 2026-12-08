package com.personal.nothingmusicwidget

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class OutputPickerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Official Android 14+ (API 34+) System Output Switcher ("Speakers and displays")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                val router = MediaRouter2.getInstance(this)
                if (router.showSystemOutputSwitcher()) {
                    finish()
                    return
                }
            } catch (_: Exception) {
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            setBackgroundColor(0xFF161616.toInt())
        }

        val title = TextView(this).apply {
            text = "SOUND OUTPUT"
            textSize = 16f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 0, 0, 24)
        }
        root.addView(title)

        val audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter {
                it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            .distinctBy { it.productName?.toString() ?: it.type.toString() }

        for (dev in outputs) {
            val label = when (dev.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone Speaker"
                else -> dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Audio Device"
            }
            val row = TextView(this).apply {
                text = "• $label"
                textSize = 14f
                setTextColor(0xFFE0E0E0.toInt())
                setPadding(16, 18, 16, 18)
            }
            root.addView(row)
        }

        val btnSoundPanel = Button(this).apply {
            text = "Open System Sound / Output Panel"
            setOnClickListener {
                try {
                    startActivity(Intent(Settings.Panel.ACTION_VOLUME))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_SOUND_SETTINGS))
                }
                finish()
            }
        }
        root.addView(btnSoundPanel)

        val btnBt = Button(this).apply {
            text = "Open Bluetooth Devices"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                finish()
            }
        }
        root.addView(btnBt)

        setContentView(root)
    }
}
