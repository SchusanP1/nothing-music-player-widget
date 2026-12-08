package com.personal.nothingmusicwidget

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var txtStatus: TextView

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshStatus()
        MusicWidgetProvider.updateAllWidgets(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        txtStatus = findViewById(R.id.txt_status)

        findViewById<Button>(R.id.btn_grant_notification).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }

        findViewById<Button>(R.id.btn_grant_audio).setOnClickListener {
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            permissionLauncher.launch(perms.toTypedArray())
        }

        findViewById<Button>(R.id.btn_grant_bluetooth).setOnClickListener {
            permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
        }

        findViewById<Button>(R.id.btn_toggle_lockscreen).setOnClickListener {
            HapticHelper.click(this, it)
            val next = !WidgetState.isLockScreenPlayerEnabled(this)
            if (next && !Settings.canDrawOverlays(this)) {
                WidgetState.setLockScreenPlayerEnabled(this, true)
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } else {
                WidgetState.setLockScreenPlayerEnabled(this, next)
            }
            refreshStatus()
        }

        findViewById<Button>(R.id.btn_toggle_eco).setOnClickListener {
            HapticHelper.heavy(this, it)
            UltraEcoController.toggle(this)
            refreshStatus()
        }

        findViewById<Button>(R.id.btn_refresh_widget).setOnClickListener {
            HapticHelper.click(this, it)
            MusicWidgetProvider.updateAllWidgets(this)
            refreshStatus()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        MusicWidgetProvider.updateAllWidgets(this)
    }

    private fun refreshStatus() {
        val notifOk = MediaListenerService.isEnabled(this)
        val audioOk = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val btOk = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == PackageManager.PERMISSION_GRANTED

        val lockOn = WidgetState.isLockScreenPlayerEnabled(this)
        val ecoOn = WidgetState.isEcoMode(this)
        val overlayOk = Settings.canDrawOverlays(this)
        findViewById<Button>(R.id.btn_toggle_lockscreen).text =
            "Lock Screen Player Mode: ${if (lockOn) "ON" else "OFF"}"
        findViewById<Button>(R.id.btn_toggle_eco).text =
            "Ultra Battery Saver (ECO): ${if (ecoOn) "ON" else "OFF"}"

        txtStatus.text = buildString {
            appendLine("Notification Access (eQuilibrium Music): ${if (notifOk) "GRANTED" else "NEEDED"}")
            appendLine("Audio Visualizer (Dot-Matrix Sync): ${if (audioOk) "GRANTED" else "NEEDED"}")
            appendLine("Bluetooth Device Name & Battery: ${if (btOk) "GRANTED" else "NEEDED"}")
            appendLine("Display Over Apps (Lock Screen Player): ${if (overlayOk) "GRANTED" else "NEEDED"}")
            appendLine(
                "Ultra Battery Saver: ${if (ecoOn) "ON (60Hz • Monochrome • Extra Dim • Sync/Scan/DSP Off)" else "OFF"}"
            )
            appendLine("Current Track: ${WidgetState.songTitle} — ${WidgetState.artistName}")
        }
    }
}
