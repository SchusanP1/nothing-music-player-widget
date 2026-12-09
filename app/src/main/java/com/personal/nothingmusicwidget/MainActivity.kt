package com.personal.nothingmusicwidget

import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private data class TileRefs(
        val container: SquareTileView,
        val iconBg: FrameLayout,
        val icon: ImageView,
        val dot: View,
        val title: TextView,
        val subtitle: TextView
    )

    private lateinit var txtStatus: TextView
    private lateinit var tileNotif: TileRefs
    private lateinit var tileAudio: TileRefs
    private lateinit var tileBluetooth: TileRefs
    private lateinit var tileLockScreen: TileRefs
    private lateinit var tileEco: TileRefs
    private lateinit var tileExtract: TileRefs
    private lateinit var tileLyricsFolder: TileRefs
    private lateinit var tileRefresh: TileRefs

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
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContentView(R.layout.activity_main)

        txtStatus = findViewById(R.id.txt_status)
        txtStatus.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18).toFloat()
            setColor(0xFF0A0A0C.toInt())
            setStroke(dp(1), 0xFF28282F.toInt())
        }

        tileNotif = initTile(R.id.tile_notification, R.drawable.ic_grid_notif, "Notification Access") {
            HapticHelper.click(this, it)
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        tileAudio = initTile(R.id.tile_audio, R.drawable.ic_grid_audio, "Audio & Local Files") {
            HapticHelper.click(this, it)
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
                perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            } else {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            permissionLauncher.launch(perms.toTypedArray())
        }
        tileBluetooth = initTile(R.id.tile_bluetooth, R.drawable.ic_buds, "Bluetooth & Battery") {
            HapticHelper.click(this, it)
            permissionLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
        }
        tileLockScreen = initTile(R.id.tile_lockscreen, R.drawable.ic_grid_lock, "Lock Screen Player") {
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
        tileEco = initTile(R.id.tile_eco, R.drawable.ic_power_saver, "Ultra ECO Saver") {
            HapticHelper.heavy(this, it)
            UltraEcoController.toggle(this)
            refreshStatus()
        }
        tileExtract = initTile(R.id.tile_extract_lyrics, R.drawable.ic_lyrics_icon, "Extract Lyrics") {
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
        tileLyricsFolder = initTile(R.id.tile_lyrics_folder, R.drawable.ic_grid_folder, "Saved Lyrics") {
            HapticHelper.click(this, it)
            openSavedLyricsFolderDialog()
        }
        tileRefresh = initTile(R.id.tile_refresh_widget, R.drawable.ic_grid_refresh, "Refresh Widget") {
            HapticHelper.click(this, it)
            MusicWidgetProvider.updateAllWidgets(this)
            refreshStatus()
        }

        findViewById<TextView>(R.id.btn_pick_lyrics_folder).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF0D0D10.toInt())
                setStroke(dp(1), 0xFF3A3A42.toInt())
            }
            setOnClickListener {
                HapticHelper.click(this@MainActivity, it)
                folderPickerLauncher.launch(null)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        PocketMistouchController.syncState(this)
        refreshStatus()
        MusicWidgetProvider.updateAllWidgets(this)
    }

    private fun initTile(
        viewId: Int,
        iconRes: Int,
        titleText: String,
        onClick: (View) -> Unit
    ): TileRefs {
        val root = findViewById<SquareTileView>(viewId)
        root.isClickable = true
        root.isFocusable = true
        root.setPadding(dp(14), dp(14), dp(14), dp(14))
        root.setOnClickListener(onClick)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val iconBg = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF222229.toInt())
            }
        }
        val iconView = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
        }
        iconBg.addView(iconView)

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(9), dp(9))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF707078.toInt())
            }
        }

        topRow.addView(iconBg)
        topRow.addView(spacer)
        topRow.addView(dot)

        val midSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
        }

        val txtTitle = TextView(this).apply {
            text = titleText.uppercase()
            textSize = 12.5f
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.05f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }

        val txtSub = TextView(this).apply {
            text = ""
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            letterSpacing = 0.03f
            setTextColor(0xFF8C8C94.toInt())
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
            }
        }

        col.addView(topRow)
        col.addView(midSpacer)
        col.addView(txtTitle)
        col.addView(txtSub)
        root.addView(col)

        return TileRefs(root, iconBg, iconView, dot, txtTitle, txtSub)
    }

    private fun styleTile(refs: TileRefs, subtitle: String, isActive: Boolean, isNeeded: Boolean = false) {
        refs.subtitle.text = subtitle.uppercase()
        refs.container.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20).toFloat()
            setColor(
                when {
                    isActive -> 0xFF141418.toInt()
                    isNeeded -> 0xFF09090B.toInt()
                    else -> 0xFF0B0B0E.toInt()
                }
            )
            setStroke(
                dp(1),
                when {
                    isActive -> 0xCCFFFFFF.toInt()
                    isNeeded -> 0x70FFFFFF.toInt()
                    else -> 0xFF26262C.toInt()
                }
            )
        }
        refs.dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (isActive) {
                setColor(0xFFFFFFFF.toInt())
            } else if (isNeeded) {
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), 0xFFFFFFFF.toInt())
            } else {
                setColor(0xFF4C4C54.toInt())
            }
        }
        refs.iconBg.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (isActive) {
                setColor(0xFFFFFFFF.toInt())
            } else {
                setColor(0xFF17171C.toInt())
                if (isNeeded) setStroke(dp(1), 0x55FFFFFF.toInt())
            }
        }
        refs.icon.setColorFilter(if (isActive) Color.BLACK else Color.WHITE)
        refs.subtitle.setTextColor(
            when {
                isActive -> 0xFFDADAE0.toInt()
                isNeeded -> 0xFFFFFFFF.toInt()
                else -> 0xFF7E7E86.toInt()
            }
        )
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
        val overlayOk = Settings.canDrawOverlays(this)
        val lockOn = WidgetState.isLockScreenPlayerEnabled(this)
        val ecoOn = WidgetState.isEcoMode(this)
        val savedFiles = LocalLyricsFinder.listSavedLyricFiles(this)
        val safCount = contentResolver.persistedUriPermissions.count { it.isReadPermission }

        styleTile(
            tileNotif,
            if (notifOk) "GRANTED • Active" else "TAP TO GRANT",
            isActive = notifOk,
            isNeeded = !notifOk
        )
        styleTile(
            tileAudio,
            if (audioOk && storageOk) "Visualizer + Files OK" else "TAP TO GRANT",
            isActive = audioOk && storageOk,
            isNeeded = !(audioOk && storageOk)
        )
        styleTile(
            tileBluetooth,
            if (btOk) "GRANTED • Live" else "TAP TO GRANT",
            isActive = btOk,
            isNeeded = !btOk
        )
        styleTile(
            tileLockScreen,
            when {
                lockOn && overlayOk -> "ON • Ready"
                lockOn -> "Overlay Permission Needed"
                else -> "OFF • Tap to Enable"
            },
            isActive = lockOn && overlayOk,
            isNeeded = lockOn && !overlayOk
        )
        styleTile(
            tileEco,
            if (ecoOn) "ON • AMOLED + Power Cut" else "OFF • Tap to Save Battery",
            isActive = ecoOn
        )
        styleTile(
            tileExtract,
            if (lastExtractSummary.isNotBlank()) lastExtractSummary else "Scan Local + Cache",
            isActive = savedFiles.isNotEmpty()
        )
        styleTile(
            tileLyricsFolder,
            "${savedFiles.size} saved (.lrc/.txt)",
            isActive = savedFiles.isNotEmpty()
        )
        styleTile(
            tileRefresh,
            "Sync 4x2 Widget",
            isActive = false
        )

        txtStatus.text = buildString {
            appendLine("Now Playing: ${WidgetState.songTitle} — ${WidgetState.artistName}")
            appendLine("Lyrics Folder: ${savedFiles.size} saved • External SAF: $safCount")
            append("Ultra ECO: ${if (ecoOn) "ON" else "OFF"} • Online Auto-Lyrics: ON when network available")
        }
    }

    private fun extractLyricsNow() {
        lastExtractSummary = "Scanning..."
        refreshStatus()
        val appCtx = applicationContext
        thread {
            val stats = LocalLyricsFinder.extractAllOffline(appCtx)
            runOnUiThread {
                lastExtractSummary = "${stats.totalCached} ready (+${stats.newlyCached} new)"
                refreshStatus()
            }
        }
    }

    private fun showMonochromeMessageDialog(title: String, message: String, buttonText: String = "OK") {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(0xFF0A0A0C.toInt())
                setStroke(dp(1), 0xFF2E2E36.toInt())
            }
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        card.addView(TextView(this).apply {
            text = title.uppercase()
            textSize = 12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        })
        card.addView(TextView(this).apply {
            text = message
            textSize = 12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            setTextColor(0xFFD0D0D8.toInt())
            setLineSpacing(5f, 1.2f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        })
        card.addView(TextView(this).apply {
            text = buttonText.uppercase()
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.WHITE)
            }
            setPadding(dp(14), dp(11), dp(14), dp(11))
            setOnClickListener {
                HapticHelper.click(this@MainActivity, it)
                dialog.dismiss()
            }
        })

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout((resources.displayMetrics.widthPixels * 0.88f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun openSavedLyricsFolderDialog() {
        val folder = LocalLyricsFinder.getLyricsFolder(this)
        val files = LocalLyricsFinder.listSavedLyricFiles(this)
        if (files.isEmpty()) {
            showMonochromeMessageDialog(
                "Nothing Music Lyrics",
                "Folder location:\n${folder.absolutePath}\n\n" +
                    "No saved lyrics files yet. Play any song (online or with local lyrics) or tap 'EXTRACT LYRICS' to populate this folder automatically."
            )
            return
        }

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(0xFF0A0A0C.toInt())
                setStroke(dp(1), 0xFF2E2E36.toInt())
            }
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }

        card.addView(TextView(this).apply {
            text = "SAVED LYRICS (${files.size})"
            textSize = 12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        })

        val listScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.42f).toInt()
            ).apply { bottomMargin = dp(14) }
        }
        val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        files.forEach { file ->
            listCol.addView(TextView(this).apply {
                text = "${file.nameWithoutExtension}  [.${file.extension.uppercase()}]"
                textSize = 12f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                setTextColor(0xFFE8E8EE.toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(0xFF131317.toInt())
                    setStroke(dp(1), 0xFF26262E.toInt())
                }
                setPadding(dp(12), dp(11), dp(12), dp(11))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    HapticHelper.click(this@MainActivity, it)
                    dialog.dismiss()
                    showLyricFilePreview(file)
                }
            })
        }
        listScroll.addView(listCol)
        card.addView(listScroll)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        btnRow.addView(TextView(this).apply {
            text = "FOLDER PATH"
            textSize = 11f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.10f
            gravity = Gravity.CENTER
            setTextColor(0xFFD0D0D8.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF141418.toInt())
                setStroke(dp(1), 0xFF32323A.toInt())
            }
            setPadding(dp(10), dp(11), dp(10), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            setOnClickListener {
                HapticHelper.click(this@MainActivity, it)
                dialog.dismiss()
                showMonochromeMessageDialog(
                    "Nothing Music Lyrics",
                    "All downloaded & extracted lyrics are stored here:\n\n${folder.absolutePath}"
                )
            }
        })
        btnRow.addView(TextView(this).apply {
            text = "CLOSE"
            textSize = 11f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.10f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.WHITE)
            }
            setPadding(dp(10), dp(11), dp(10), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                HapticHelper.tick(this@MainActivity, it)
                dialog.dismiss()
            }
        })
        card.addView(btnRow)

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout((resources.displayMetrics.widthPixels * 0.90f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun showLyricFilePreview(file: File) {
        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrElse { "Could not read file" }
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(22).toFloat()
                setColor(0xFF0A0A0C.toInt())
                setStroke(dp(1), 0xFF2E2E36.toInt())
            }
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }
        card.addView(TextView(this).apply {
            text = file.nameWithoutExtension.uppercase()
            textSize = 12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.10f
            setTextColor(Color.WHITE)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        })
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.48f).toInt()
            ).apply { bottomMargin = dp(14) }
        }
        scroll.addView(TextView(this).apply {
            text = content
            textSize = 12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            setTextColor(0xFFE0E0E8.toInt())
            setLineSpacing(6f, 1.25f)
        })
        card.addView(scroll)
        card.addView(TextView(this).apply {
            text = "CLOSE"
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.WHITE)
            }
            setPadding(dp(14), dp(11), dp(14), dp(11))
            setOnClickListener {
                HapticHelper.tick(this@MainActivity, it)
                dialog.dismiss()
            }
        })

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout((resources.displayMetrics.widthPixels * 0.90f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
