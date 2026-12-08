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
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var txtStatus: TextView
    private var lastExtractSummary: String = ""

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshStatus()
        MusicWidgetProvider.updateAllWidgets(this)
    }

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            extractLyricsNow()
        } else {
            refreshStatus()
        }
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
                perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            } else {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            permissionLauncher.launch(perms.toTypedArray())
        }

        findViewById<Button>(R.id.btn_grant_bluetooth).setOnClickListener {
            permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
        }

        findViewById<Button>(R.id.btn_extract_lyrics).setOnClickListener {
            HapticHelper.click(this, it)
            if (!LocalLyricsFinder.hasAudioReadPermission(this)) {
                val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.READ_MEDIA_AUDIO
                } else {
                    Manifest.permission.READ_EXTERNAL_STORAGE
                }
                permissionLauncher.launch(arrayOf(perm))
            } else {
                extractLyricsNow()
            }
        }

        findViewById<Button>(R.id.btn_pick_lyrics_folder).setOnClickListener {
            HapticHelper.click(this, it)
            folderPickerLauncher.launch(null)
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
        val storageOk = LocalLyricsFinder.hasAudioReadPermission(this)
        val cachedCount = LocalLyricsFinder.getCachedTrackCount(this)
        val safCount = contentResolver.persistedUriPermissions.count { it.isReadPermission }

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
            appendLine("Audio Files Access (Local Lyrics): ${if (storageOk) "GRANTED" else "NEEDED"}")
            appendLine("Bluetooth Device Name & Battery: ${if (btOk) "GRANTED" else "NEEDED"}")
            appendLine("Display Over Apps (Lock Screen Player): ${if (overlayOk) "GRANTED" else "NEEDED"}")
            appendLine("Offline Lyrics Cache: $cachedCount files (SAF folders: $safCount)")
            if (lastExtractSummary.isNotBlank()) {
                appendLine("Last Extract: $lastExtractSummary")
            }
            appendLine(
                "Ultra Battery Saver: ${if (ecoOn) "ON (60Hz • Monochrome • Extra Dim • Sync/Scan/DSP Off)" else "OFF"}"
            )
            appendLine("Current Track: ${WidgetState.songTitle} — ${WidgetState.artistName}")
        }
    }

    private fun extractLyricsNow() {
        lastExtractSummary = "Scanning device audio & lyric files..."
        refreshStatus()
        val appCtx = applicationContext
        thread {
            val stats = LocalLyricsFinder.extractAllOffline(appCtx)
            runOnUiThread {
                lastExtractSummary =
                    "Scanned ${stats.scannedAudio} songs & ${stats.scannedSidecar} .lrc files (+${stats.newlyCached} newly cached)"
                refreshStatus()
            }
        }
    }
}
