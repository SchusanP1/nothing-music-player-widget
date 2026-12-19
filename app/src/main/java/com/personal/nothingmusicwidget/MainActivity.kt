package com.personal.nothingmusicwidget

import android.Manifest
import android.app.Dialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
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
    private lateinit var tileLockWidget1: TileRefs
    private lateinit var tileLockWidget2: TileRefs
    private lateinit var tileStayOnBrightness: TileRefs

    private var lastExtractSummary: String = ""
    private var cachedSavedCount: Int = 0
    private var cachedSafCount: Int = 0
    private var cachedSlot1Label: String? = null
    private var cachedSlot2Label: String? = null
    private val monoBoldTypeface: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
    private val monoNormalTypeface: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL) }
    private val statusBgExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private lateinit var lockWidgetHost: AppWidgetHost
    private var pendingWidgetSlot: Int = -1
    private var pendingWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pendingProviderInfo: AppWidgetProviderInfo? = null

    private val bindWidgetLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val slot = pendingWidgetSlot
        val widgetId = pendingWidgetId
        val info = pendingProviderInfo
        if (res.resultCode == RESULT_OK && slot in 0..1 && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val resolvedInfo = info ?: AppWidgetManager.getInstance(this).getAppWidgetInfo(widgetId)
            proceedAfterWidgetBound(slot, widgetId, resolvedInfo)
        } else {
            if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { lockWidgetHost.deleteAppWidgetId(widgetId) }
            }
            resetPendingWidget()
            refreshStatus()
        }
    }

    private val systemPickWidgetLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val slot = pendingWidgetSlot
        val dataId = res.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: pendingWidgetId
        if (res.resultCode == RESULT_OK && slot in 0..1 && dataId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(dataId)
            proceedAfterWidgetBound(slot, dataId, info)
        } else {
            if (pendingWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { lockWidgetHost.deleteAppWidgetId(pendingWidgetId) }
            }
            resetPendingWidget()
            refreshStatus()
        }
    }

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
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContentView(R.layout.activity_main)
        val scrollRoot = findViewById<View>(R.id.main_scroll_root)
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(scrollRoot) { v, insets ->
            val bars = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(
                dp(16) + bars.left,
                dp(16) + bars.top,
                dp(16) + bars.right,
                dp(16) + bars.bottom
            )
            insets
        }
        androidx.core.view.ViewCompat.requestApplyInsets(scrollRoot)
        lockWidgetHost = LockWidgetHost.createHost(this)

        txtStatus = findViewById(R.id.txt_status)
        txtStatus.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(18).toFloat()
            setColor(0xFF0A0A0C.toInt())
            setStroke(dp(1), 0xFF28282F.toInt())
        }

        findViewById<TextView>(R.id.btn_end_app).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF141418.toInt())
                setStroke(dp(1), 0x88FF4B4B.toInt())
            }
            setOnClickListener {
                HapticHelper.heavy(this@MainActivity, it)
                MediaListenerService.enterEndedStandby(this@MainActivity)
                finishAffinity()
                finishAndRemoveTask()
                moveTaskToBack(true)
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    android.os.Process.killProcess(android.os.Process.myPid())
                    kotlin.system.exitProcess(0)
                }, 150L)
            }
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
        tileLockWidget1 = initTile(R.id.tile_lock_widget_1, R.drawable.ic_grid_widget, "Lock Widget 1") {
            HapticHelper.click(this, it)
            openLockWidgetPickerDialog(0)
        }
        tileLockWidget2 = initTile(R.id.tile_lock_widget_2, R.drawable.ic_grid_widget, "Lock Widget 2") {
            HapticHelper.click(this, it)
            openLockWidgetPickerDialog(1)
        }
        tileStayOnBrightness = initTile(R.id.tile_stay_on_brightness, R.drawable.ic_power_saver, "Stay-On Brightness") {
            HapticHelper.click(this, it)
            showStayOnBrightnessDropdown(it)
        }

        findViewById<TextView>(R.id.btn_open_lock_preview).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.WHITE)
            }
            setOnClickListener {
                HapticHelper.click(this@MainActivity, it)
                startActivity(Intent(this@MainActivity, LockScreenPreviewActivity::class.java))
            }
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
        refreshStatus()
        statusBgExecutor.execute {
            MusicWidgetProvider.updateAllWidgets(applicationContext)
        }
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
            typeface = monoBoldTypeface
            letterSpacing = 0.05f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }

        val txtSub = TextView(this).apply {
            text = ""
            textSize = 10.5f
            typeface = monoNormalTypeface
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

        applyTilesAndStatus(
            notifOk = notifOk,
            audioOk = audioOk,
            btOk = btOk,
            storageOk = storageOk,
            overlayOk = overlayOk,
            lockOn = lockOn,
            ecoOn = ecoOn,
            savedCount = cachedSavedCount,
            safCount = cachedSafCount,
            slot1Label = cachedSlot1Label,
            slot2Label = cachedSlot2Label
        )

        val appCtx = applicationContext
        statusBgExecutor.execute {
            val savedCount = LocalLyricsFinder.listSavedLyricFiles(appCtx).size
            val safCount = contentResolver.persistedUriPermissions.count { it.isReadPermission }
            val slot1Label = LockWidgetHost.getSlotDisplayLabel(appCtx, 0)
            val slot2Label = LockWidgetHost.getSlotDisplayLabel(appCtx, 1)
            cachedSavedCount = savedCount
            cachedSafCount = safCount
            cachedSlot1Label = slot1Label
            cachedSlot2Label = slot2Label
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    applyTilesAndStatus(
                        notifOk = notifOk,
                        audioOk = audioOk,
                        btOk = btOk,
                        storageOk = storageOk,
                        overlayOk = overlayOk,
                        lockOn = lockOn,
                        ecoOn = ecoOn,
                        savedCount = savedCount,
                        safCount = safCount,
                        slot1Label = slot1Label,
                        slot2Label = slot2Label
                    )
                }
            }
        }
    }

    private fun applyTilesAndStatus(
        notifOk: Boolean,
        audioOk: Boolean,
        btOk: Boolean,
        storageOk: Boolean,
        overlayOk: Boolean,
        lockOn: Boolean,
        ecoOn: Boolean,
        savedCount: Int,
        safCount: Int,
        slot1Label: String?,
        slot2Label: String?
    ) {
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
            isActive = savedCount > 0
        )
        styleTile(
            tileLyricsFolder,
            "$savedCount saved (.lrc/.txt)",
            isActive = savedCount > 0
        )
        styleTile(
            tileRefresh,
            "Sync 4x2 Widget",
            isActive = false
        )
        styleTile(
            tileLockWidget1,
            if (slot1Label != null) "ON • $slot1Label" else "Tap to Add Nothing Widget",
            isActive = slot1Label != null
        )
        styleTile(
            tileLockWidget2,
            if (slot2Label != null) "ON • $slot2Label" else "Optional • 2nd Slot",
            isActive = slot2Label != null
        )
        val bMode = WidgetState.getStayOnBrightnessMode(this)
        styleTile(
            tileStayOnBrightness,
            when (bMode) {
                WidgetState.STAY_ON_BRIGHTNESS_AUTO_SENSOR -> "AUTO • Light Sensor"
                WidgetState.STAY_ON_BRIGHTNESS_DONT_DIM -> "NO DIM • Keep Bright"
                else -> "DIMMER • Max Battery"
            },
            isActive = bMode != WidgetState.STAY_ON_BRIGHTNESS_DIMMER
        )

        txtStatus.text = buildString {
            appendLine("Now Playing: ${WidgetState.songTitle} — ${WidgetState.artistName}")
            appendLine("Lyrics Folder: $savedCount saved • External SAF: $safCount")
            append("Ultra ECO: ${if (ecoOn) "ON" else "OFF"} • Online Auto-Lyrics: ON when network available")
            if (WidgetState.isEndedUntilMusicPlays(this@MainActivity)) {
                append(" • Standby until music plays")
            }
        }
    }

    private fun showStayOnBrightnessDropdown(anchor: View) {
        val popup = android.widget.PopupMenu(this, anchor)
        val current = WidgetState.getStayOnBrightnessMode(this)
        val labels = listOf(
            "Keep Dimmer (Max Battery)",
            "Auto (Phone Brightness Sensor)",
            "Don't Dim (Keep Normal)"
        )
        labels.forEachIndexed { idx, label ->
            val prefix = if (idx == current) "● " else "○ "
            popup.menu.add(0, idx, idx, "$prefix$label")
        }
        popup.setOnMenuItemClickListener { item ->
            HapticHelper.tick(this, anchor)
            WidgetState.setStayOnBrightnessMode(this, item.itemId)
            refreshStatus()
            true
        }
        popup.show()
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

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CONFIGURE_WIDGET) {
            val slot = pendingWidgetSlot
            val widgetId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
            if (resultCode == RESULT_OK && slot in 0..1 && widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                LockWidgetHost.setSlotWidgetId(this, slot, widgetId)
            } else if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { lockWidgetHost.deleteAppWidgetId(widgetId) }
            }
            resetPendingWidget()
            refreshStatus()
        }
    }

    private fun resetPendingWidget() {
        pendingWidgetSlot = -1
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        pendingProviderInfo = null
    }

    private fun bindSelectedProvider(slot: Int, info: AppWidgetProviderInfo) {
        val awm = AppWidgetManager.getInstance(this)
        val newId = lockWidgetHost.allocateAppWidgetId()
        pendingWidgetSlot = slot
        pendingWidgetId = newId
        pendingProviderInfo = info
        val allowed = runCatching {
            awm.bindAppWidgetIdIfAllowed(newId, info.profile, info.provider, null)
        }.getOrElse {
            runCatching { awm.bindAppWidgetIdIfAllowed(newId, info.provider) }.getOrDefault(false)
        }
        if (allowed) {
            proceedAfterWidgetBound(slot, newId, info)
        } else {
            val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, newId)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            }
            bindWidgetLauncher.launch(intent)
        }
    }

    private fun proceedAfterWidgetBound(slot: Int, widgetId: Int, info: AppWidgetProviderInfo?) {
        val cfg = info?.configure
        if (cfg != null) {
            runCatching {
                lockWidgetHost.startAppWidgetConfigureActivityForResult(
                    this,
                    widgetId,
                    0,
                    REQ_CONFIGURE_WIDGET,
                    null
                )
            }.onFailure {
                LockWidgetHost.setSlotWidgetId(this, slot, widgetId)
                resetPendingWidget()
                refreshStatus()
            }
        } else {
            LockWidgetHost.setSlotWidgetId(this, slot, widgetId)
            resetPendingWidget()
            refreshStatus()
        }
    }

    private fun openLockWidgetPickerDialog(slot: Int) {
        val curLabel = LockWidgetHost.getSlotDisplayLabel(this, slot)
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
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }

        card.addView(TextView(this).apply {
            text = if (curLabel != null) "SLOT ${slot + 1} • $curLabel" else "ADD LOCK WIDGET (SLOT ${slot + 1})"
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            setTextColor(Color.WHITE)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) }
        })
        card.addView(TextView(this).apply {
            text = "Built-in Nothing Clock / Calendar / Screen Time widgets are available inside Preview Studio -> ITEMS. Pick an Android/Nothing OS widget below:"
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            setTextColor(0xFF8C8C94.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.46f).toInt()
            ).apply { bottomMargin = dp(12) }
        }
        val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listCol.addView(TextView(this).apply {
            text = "LOADING WIDGETS..."
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            setTextColor(0xFF9A9AA2.toInt())
            setPadding(dp(8), dp(16), dp(8), dp(16))
        })
        scroll.addView(listCol)
        card.addView(scroll)

        LockWidgetHost.loadAvailableWidgetsAsync(this) { entries ->
            if (!dialog.isShowing) return@loadAvailableWidgetsAsync
            listCol.removeAllViews()
            if (entries.isEmpty()) {
                listCol.addView(TextView(this).apply {
                    text = "No external widgets found. Tap SYSTEM PICKER below to browse."
                    textSize = 11.5f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                    setTextColor(0xFF9A9AA2.toInt())
                    setPadding(dp(8), dp(16), dp(8), dp(16))
                })
            } else {
                var addedNothingHeader = false
                var addedOtherHeader = false
                entries.forEach { entry ->
                    if (entry.isNothingApp && !addedNothingHeader) {
                        addedNothingHeader = true
                        listCol.addView(sectionHeaderView("NOTHING OS WIDGETS"))
                    } else if (!entry.isNothingApp && !addedOtherHeader) {
                        addedOtherHeader = true
                        listCol.addView(sectionHeaderView("OTHER ANDROID WIDGETS"))
                    }
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadius = dp(14).toFloat()
                            setColor(0xFF131317.toInt())
                            setStroke(dp(1), if (entry.isNothingApp) 0x55FFFFFF else 0xFF25252D.toInt())
                        }
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(8) }
                        setOnClickListener {
                            HapticHelper.click(this@MainActivity, it)
                            dialog.dismiss()
                            bindSelectedProvider(slot, entry.info)
                        }
                    }
                    val iconImg = ImageView(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(12) }
                    }
                    val densityDpi = resources.displayMetrics.densityDpi
                    val pkg = entry.info.provider.packageName
                    val pInfo = entry.info
                    kotlin.concurrent.thread {
                        val dr = runCatching { pInfo.loadIcon(applicationContext, densityDpi) }.getOrNull()
                            ?: runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()
                        if (dr != null) {
                            iconImg.post { iconImg.setImageDrawable(dr) }
                        }
                    }
                    val txtCol = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    txtCol.addView(TextView(this).apply {
                        text = entry.label
                        textSize = 12.5f
                        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                        setTextColor(Color.WHITE)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    txtCol.addView(TextView(this).apply {
                        text = "${entry.appName.uppercase()} • ${entry.info.minWidth}x${entry.info.minHeight}dp"
                        textSize = 10f
                        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                        setTextColor(0xFF8C8C94.toInt())
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    row.addView(iconImg)
                    row.addView(txtCol)
                    listCol.addView(row)
                }
            }
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        if (curLabel != null) {
            btnRow.addView(TextView(this).apply {
                text = "REMOVE"
                textSize = 10.5f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                letterSpacing = 0.08f
                gravity = Gravity.CENTER
                setTextColor(0xFFD0D0D8.toInt())
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(0xFF141418.toInt())
                    setStroke(dp(1), 0xFF32323A.toInt())
                }
                setPadding(dp(8), dp(11), dp(8), dp(11))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(6)
                }
                setOnClickListener {
                    HapticHelper.click(this@MainActivity, it)
                    LockWidgetHost.clearSlot(this@MainActivity, slot)
                    dialog.dismiss()
                    refreshStatus()
                }
            })
        }
        btnRow.addView(TextView(this).apply {
            text = "SYSTEM PICKER"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(0xFFD0D0D8.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF141418.toInt())
                setStroke(dp(1), 0xFF32323A.toInt())
            }
            setPadding(dp(8), dp(11), dp(8), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                HapticHelper.click(this@MainActivity, it)
                dialog.dismiss()
                val newId = lockWidgetHost.allocateAppWidgetId()
                pendingWidgetSlot = slot
                pendingWidgetId = newId
                pendingProviderInfo = null
                val pickIntent = Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, newId)
                }
                systemPickWidgetLauncher.launch(pickIntent)
            }
        })
        btnRow.addView(TextView(this).apply {
            text = "CLOSE"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.WHITE)
            }
            setPadding(dp(8), dp(11), dp(8), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f)
            setOnClickListener {
                HapticHelper.tick(this@MainActivity, it)
                dialog.dismiss()
            }
        })
        card.addView(btnRow)

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout((resources.displayMetrics.widthPixels * 0.92f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun sectionHeaderView(title: String): TextView {
        return TextView(this).apply {
            text = title
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            setTextColor(0xFF9898A2.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(4)
                bottomMargin = dp(6)
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_CONFIGURE_WIDGET = 7102
    }
}
