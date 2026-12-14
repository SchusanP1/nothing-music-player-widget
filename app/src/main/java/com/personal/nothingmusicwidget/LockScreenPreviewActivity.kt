package com.personal.nothingmusicwidget

import android.annotation.SuppressLint
import android.app.Dialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Locale
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Date
import kotlin.math.abs

/**
 * Fullscreen interactive Nothing-style Lock Screen Studio:
 * Allows adding, removing, dragging freely, centering, resizing, cycling clock styles,
 * toggling inner card icons (including Sleep Timer / Battery Saver / Output Pill),
 * and binding/placing real Android/Nothing widgets before pressing OK to apply live.
 */
class LockScreenPreviewActivity : AppCompatActivity() {

    private lateinit var previewCanvas: FrameLayout
    private lateinit var canvaOverlay: CanvaGridOverlayView
    private lateinit var btnGridToggle: TextView
    private lateinit var studioHud: LinearLayout
    private lateinit var hudFullRow: LinearLayout
    private lateinit var hudCollapsedBtn: TextView
    private lateinit var contextBar: LinearLayout
    private lateinit var txtSelectedTitle: TextView
    private lateinit var btnModeNormal: TextView
    private lateinit var btnModeAod: TextView
    private lateinit var seekBrightness: SeekBar
    private lateinit var txtBrightnessPct: TextView
    private lateinit var btnPrevClock: TextView
    private lateinit var btnNextClock: TextView
    private lateinit var btnPickWidget: TextView
    private lateinit var btnWidgetShape: TextView
    private lateinit var btnWMinus: TextView
    private lateinit var btnWPlus: TextView
    private lateinit var btnHMinus: TextView
    private lateinit var btnHPlus: TextView
    private lateinit var btnScaleMinus: TextView
    private lateinit var btnScalePlus: TextView
    private lateinit var btnCenterX: TextView
    private lateinit var btnNudgeLeft: TextView
    private lateinit var btnNudgeUp: TextView
    private lateinit var btnNudgeDown: TextView
    private lateinit var btnNudgeRight: TextView
    private lateinit var btnRemoveElem: TextView
    private lateinit var btnMatchSize: TextView
    private lateinit var txtExtraHint: TextView
    private lateinit var btnResetHud: TextView
    private lateinit var btnUndoHud: TextView
    private var noColorSwatchView: TextView? = null
    private val colorSwatchViews = mutableListOf<Pair<Int, View>>()
    private var suppressBriSeek = false
    private var gridEnabled = true

    private data class StudioSnapshot(
        val layouts: Map<String, LockLayoutConfig.ElementLayout>,
        val innerToggles: LockLayoutConfig.CardInnerToggles,
        val clockTheme: Int,
        val selectedId: String?
    )
    private val undoStack = ArrayDeque<StudioSnapshot>()
    private val defaultLayoutParams = linkedMapOf<String, FrameLayout.LayoutParams>()

    private val elementViews = linkedMapOf<String, View>()
    private val draftLayouts = linkedMapOf<String, LockLayoutConfig.ElementLayout>()
    private lateinit var draftInnerToggles: LockLayoutConfig.CardInnerToggles
    private var draftClockTheme: Int = 0
    private var selectedId: String? = LockLayoutConfig.ELEM_CLOCK
    private var hudCollapsed = false
    private var hudDockedBottom = true
    private var hudManualOverride = false

    private var imgClockDateDots: ImageView? = null
    private var txtClockDate: TextView? = null
    private var imgClockTimeDots: ImageView? = null
    private var txtClockTime: TextView? = null
    private var lastClockKey = ""
    private var lastAppliedTheme = -1
    private var miniClockWidget: FrameLayout? = null
    private var calendarWidget: FrameLayout? = null
    private var monthCalendarWidget: FrameLayout? = null
    private var screenTimeWidget: FrameLayout? = null
    private var dayProgressWidget: FrameLayout? = null
    private var batteryRingWidget: FrameLayout? = null
    private var compassWidget: NothingCompassWidgetView? = null
    private var flappyWidget: FlappyDotWidgetView? = null
    private var snakeWidget: SnakeDotWidgetView? = null
    private var cardBackdropImg: ImageView? = null
    private var cardAlbumImg: ImageView? = null
    private var stayOnBtnRef: TextView? = null
    private var landscapeLyricsPreviewRef: TextView? = null
    private var unlockViewRef: View? = null
    private var batteryViewRef: TextView? = null
    private var torchPreviewRef: FrameLayout? = null
    private var mutePreviewRef: FrameLayout? = null

    private var timerPreviewBtn: FrameLayout? = null
    private var ecoPreviewBtn: FrameLayout? = null
    private var outputPreviewPill: TextView? = null
    private var cardPreviewContainer: FrameLayout? = null

    private var previewOrientationListener: OrientationEventListener? = null
    private var isPreviewHorizontal = false
    private var previewHorizSinceMs = 0L
    private var previewUprightSinceMs = 0L

    private var widgetHost: AppWidgetHost? = null
    private var isHostListening = false
    private var pendingSlot = -1
    private var pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var pendingProvider: AppWidgetProviderInfo? = null

    private val bindWidgetLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val slot = pendingSlot
        val wid = pendingWidgetId
        val pInfo = pendingProvider
        if (res.resultCode == RESULT_OK && slot in 0..1 && wid != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val resolved = pInfo ?: AppWidgetManager.getInstance(this).getAppWidgetInfo(wid)
            proceedAfterBind(slot, wid, resolved)
        } else {
            if (wid != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { widgetHost?.deleteAppWidgetId(wid) }
            }
            resetPendingBind()
        }
    }

    private val systemPickLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val slot = pendingSlot
        val dataId = res.data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: pendingWidgetId
        if (res.resultCode == RESULT_OK && slot in 0..1 && dataId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            val resolved = AppWidgetManager.getInstance(this).getAppWidgetInfo(dataId)
            proceedAfterBind(slot, dataId, resolved)
        } else {
            if (pendingWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { widgetHost?.deleteAppWidgetId(pendingWidgetId) }
            }
            resetPendingBind()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyImmersiveSystemBars()

        widgetHost = LockWidgetHost.createHost(this)
        runCatching { widgetHost?.startListening() }
        isHostListening = true
        draftClockTheme = WidgetState.getClockTheme(this)
        draftInnerToggles = LockLayoutConfig.getCardInnerToggles(this)
        LockLayoutConfig.ALL_ELEMENTS.forEach { id ->
            draftLayouts[id] = LockLayoutConfig.getElement(this, id)
        }

        buildUi()
        setupPreviewOrientationListener()
        refreshAllDraftViews()
    }

    private fun setupPreviewOrientationListener() {
        previewOrientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(deg: Int) {
                if (deg == ORIENTATION_UNKNOWN) return
                val now = SystemClock.elapsedRealtime()
                val properlyHorizontal = deg in 72..108 || deg in 252..288
                val properlyUpright = deg <= 28 || deg >= 332

                if (properlyHorizontal) {
                    previewUprightSinceMs = 0L
                    if (previewHorizSinceMs == 0L) {
                        previewHorizSinceMs = now
                    } else if (now - previewHorizSinceMs > 260L && !isPreviewHorizontal) {
                        previewHorizSinceMs = 0L
                        runOnUiThread {
                            isPreviewHorizontal = true
                            val enabled = draftLayouts[LockLayoutConfig.ELEM_LANDSCAPE_LYRICS]?.enabled != false
                            if (enabled) {
                                selectElement(LockLayoutConfig.ELEM_LANDSCAPE_LYRICS)
                                refreshAllDraftViews()
                            }
                        }
                    }
                } else if (properlyUpright) {
                    previewHorizSinceMs = 0L
                    if (previewUprightSinceMs == 0L) {
                        previewUprightSinceMs = now
                    } else if (now - previewUprightSinceMs > 260L && isPreviewHorizontal) {
                        previewUprightSinceMs = 0L
                        runOnUiThread {
                            isPreviewHorizontal = false
                            refreshAllDraftViews()
                        }
                    }
                } else {
                    previewHorizSinceMs = 0L
                    previewUprightSinceMs = 0L
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        previewOrientationListener?.enable()
    }

    override fun onPause() {
        previewOrientationListener?.disable()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        if (!isHostListening) {
            runCatching { widgetHost?.startListening() }
            isHostListening = true
        }
    }

    override fun onStop() {
        super.onStop()
        if (isHostListening) {
            runCatching { widgetHost?.stopListening() }
            isHostListening = false
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveSystemBars()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CONFIG_PREVIEW_WIDGET) {
            val slot = pendingSlot
            val wid = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
            if (resultCode == RESULT_OK && slot in 0..1 && wid != AppWidgetManager.INVALID_APPWIDGET_ID) {
                commitSlotWidgetInPreview(slot, wid)
            } else if (wid != AppWidgetManager.INVALID_APPWIDGET_ID) {
                runCatching { widgetHost?.deleteAppWidgetId(wid) }
            }
            resetPendingBind()
        }
    }

    private fun applyImmersiveSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            clipChildren = false
            clipToPadding = false
            setOnClickListener { selectElement(null) }
        }
        previewCanvas = root

        canvaOverlay = CanvaGridOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(canvaOverlay)

        // 1. STAY ON button
        val stayOnBtn = TextView(this).apply {
            text = "STAY ON"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            minHeight = dp(30)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setTextColor(0xFF787880.toInt())
            alpha = 0.52f
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF0E0E11.toInt())
                setStroke(dp(1), 0x22FFFFFF)
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                leftMargin = dp(16)
                topMargin = dp(18)
            }
        }
        stayOnBtnRef = stayOnBtn
        registerPreviewElement(LockLayoutConfig.ELEM_STAY_ON, stayOnBtn)
        root.addView(stayOnBtn)

        // 1B. LANDSCAPE LYRICS pill preview (visible in Studio when selected via ITEMS/cycle)
        val landscapeLyricsPreview = TextView(this).apply {
            text = "LYRICS (H)"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            minHeight = dp(30)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF16161B.toInt())
                setStroke(dp(1), 0x44FFFFFF)
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                marginEnd = dp(16)
                topMargin = dp(18)
            }
            visibility = View.GONE
        }
        landscapeLyricsPreviewRef = landscapeLyricsPreview
        registerPreviewElement(LockLayoutConfig.ELEM_LANDSCAPE_LYRICS, landscapeLyricsPreview)
        root.addView(landscapeLyricsPreview)

        // 2. CLOCK & DATE box
        val clockBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            minimumWidth = dp(240)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(48)
            }
        }
        imgClockDateDots = ImageView(this).apply {
            visibility = View.GONE
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(19)).apply {
                bottomMargin = dp(8)
            }
        }
        txtClockDate = TextView(this).apply {
            textSize = 15f
            gravity = Gravity.CENTER
        }
        imgClockTimeDots = ImageView(this).apply {
            visibility = View.GONE
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(86)).apply {
                topMargin = dp(2)
            }
        }
        txtClockTime = TextView(this).apply {
            textSize = 74f
            gravity = Gravity.CENTER
        }
        clockBox.addView(imgClockDateDots)
        clockBox.addView(txtClockDate)
        clockBox.addView(imgClockTimeDots)
        clockBox.addView(txtClockTime)
        registerPreviewElement(LockLayoutConfig.ELEM_CLOCK, clockBox)
        root.addView(clockBox)

        // 2B. Built-in Nothing Dot Clock, Calendar & Screen Time Widgets (toggleable + freely resizable W x H)
        val miniClock = NothingWidgetsFactory.buildMiniClockWidget(this)
        miniClockWidget = miniClock
        registerPreviewElement(LockLayoutConfig.ELEM_MINI_CLOCK, miniClock)
        root.addView(miniClock)

        val calWidget = NothingWidgetsFactory.buildCalendarWidget(this)
        calendarWidget = calWidget
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_CALENDAR, calWidget)
        root.addView(calWidget)

        val monthCalWidget = NothingWidgetsFactory.buildMonthCalendarWidget(this)
        monthCalendarWidget = monthCalWidget
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_MONTH_CALENDAR, monthCalWidget)
        root.addView(monthCalWidget)

        val stWidget = NothingWidgetsFactory.buildScreenTimeWidget(this, interactiveSettingsOnTap = false)
        screenTimeWidget = stWidget
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_SCREENTIME, stWidget)
        root.addView(stWidget)

        val dayProgWidget = NothingWidgetsFactory.buildDayProgressWidget(this)
        dayProgressWidget = dayProgWidget
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_DAY_PROGRESS, dayProgWidget)
        root.addView(dayProgWidget)

        val batRingWidget = NothingWidgetsFactory.buildBatteryRingWidget(this)
        batteryRingWidget = batRingWidget
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_BATTERY_RING, batRingWidget)
        root.addView(batRingWidget)

        val compWidget = NothingCompassWidgetView(this, liveSensor = false).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP)
            )
        }
        compassWidget = compWidget
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_COMPASS, compWidget)
        root.addView(compWidget)

        val flappyW = FlappyDotWidgetView(this, playable = false).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP)
            )
        }
        flappyWidget = flappyW
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_FLAPPY, flappyW)
        root.addView(flappyW)

        val snakeW = SnakeDotWidgetView(this, playable = false).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP)
            )
        }
        snakeWidget = snakeW
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_SNAKE, snakeW)
        root.addView(snakeW)

        // 3. MUSIC PLAYER CARD preview
        val cardView = buildCardPreviewView()
        cardPreviewContainer = cardView
        registerPreviewElement(LockLayoutConfig.ELEM_CARD, cardView)
        root.addView(cardView)

        // 3B. SLEEP TIMER & BATTERY SAVER buttons (freely draggable & positionable in Studio)
        val timerBtn = FrameLayout(this).apply {
            background = pillDrawable(0x33FFFFFF)
            layoutParams = FrameLayout.LayoutParams(dp(40), dp(30), Gravity.TOP or Gravity.START)
            addView(ImageView(this@LockScreenPreviewActivity).apply {
                setImageResource(R.drawable.ic_sleep_timer)
                setColorFilter(Color.WHITE)
                layoutParams = FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER)
            })
        }
        timerPreviewBtn = timerBtn
        registerPreviewElement(LockLayoutConfig.ELEM_TIMER, timerBtn)
        root.addView(timerBtn)

        val ecoBtn = FrameLayout(this).apply {
            background = pillDrawable(0x2EFFFFFF)
            layoutParams = FrameLayout.LayoutParams(dp(40), dp(30), Gravity.TOP or Gravity.START)
            addView(ImageView(this@LockScreenPreviewActivity).apply {
                setImageResource(R.drawable.ic_power_saver)
                setColorFilter(Color.WHITE)
                layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
            })
        }
        ecoPreviewBtn = ecoBtn
        registerPreviewElement(LockLayoutConfig.ELEM_ECO, ecoBtn)
        root.addView(ecoBtn)

        // 4. HOSTED WIDGET SLOTS 1 & 2 (wrapped cleanly so any tap/drag moves them smoothly)
        val widgetSlot0 = buildWidgetSlotContainer(0)
        val widgetSlot1 = buildWidgetSlotContainer(1)
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_1, widgetSlot0)
        registerPreviewElement(LockLayoutConfig.ELEM_WIDGET_2, widgetSlot1)
        root.addView(widgetSlot0)
        root.addView(widgetSlot1)

        // 5. FINGERPRINT GLOW disc
        val unlockView = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x66FFFFFF, 0x20FFFFFF, 0x00000000)
            ).apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(26).toFloat()
            }
            layoutParams = FrameLayout.LayoutParams(
                dp(52),
                dp(52),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(40)
            }
        }
        unlockViewRef = unlockView
        registerPreviewElement(LockLayoutConfig.ELEM_UNLOCK, unlockView)
        root.addView(unlockView)

        // 5B. TORCH & MUTE circular quick action buttons (bottom corners)
        val torchBtn = buildQuickCircleButtonPreview(R.drawable.ic_torch_dot, Gravity.BOTTOM or Gravity.START)
        torchPreviewRef = torchBtn
        registerPreviewElement(LockLayoutConfig.ELEM_TORCH, torchBtn)
        root.addView(torchBtn)

        val muteBtn = buildQuickCircleButtonPreview(R.drawable.ic_sound_dot, Gravity.BOTTOM or Gravity.END)
        mutePreviewRef = muteBtn
        registerPreviewElement(LockLayoutConfig.ELEM_MUTE, muteBtn)
        root.addView(muteBtn)

        // 6. BOTTOM BATTERY %
        val batteryView = TextView(this).apply {
            text = currentBatteryLabel()
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            setTextColor(0xFFA4A4AC.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(12)
            }
        }
        batteryViewRef = batteryView
        registerPreviewElement(LockLayoutConfig.ELEM_BATTERY, batteryView)
        root.addView(batteryView)

        // 7. STUDIO HUD (floating top bar + selected element toolbar)
        buildStudioHud(root)

        setContentView(root)
    }

    private fun buildQuickCircleButtonPreview(iconRes: Int, gravityFlags: Int): FrameLayout {
        return FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF16161B.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            layoutParams = FrameLayout.LayoutParams(
                dp(46),
                dp(46),
                gravityFlags
            ).apply {
                marginStart = dp(24)
                marginEnd = dp(24)
                bottomMargin = dp(42)
            }
            addView(ImageView(this@LockScreenPreviewActivity).apply {
                setImageResource(iconRes)
                setColorFilter(Color.WHITE)
                layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
            })
        }
    }

    private fun currentBatteryLabel(): String {
        val batIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 85
        return "$pct%"
    }

    private fun buildCardPreviewView(): FrameLayout {
        val screenH = resources.displayMetrics.heightPixels
        val boundWidgets = LockWidgetHost.getAllBoundSlots(this)
        val cardH = if (boundWidgets.isNotEmpty()) {
            (screenH * 0.31f).toInt().coerceAtLeast(dp(224))
        } else {
            (screenH * 0.36f).toInt().coerceAtLeast(dp(250))
        }

        val card = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(0xFF141414.toInt())
            }
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                cardH,
                Gravity.CENTER
            ).apply {
                marginStart = dp(14)
                marginEnd = dp(14)
                if (boundWidgets.isNotEmpty()) bottomMargin = dp(82)
            }
        }

        val artBackdrop = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageBitmap(DotMatrixRenderer.renderAppleGradientBackdrop(WidgetState.albumArt, 540, 360))
        }
        cardBackdropImg = artBackdrop
        card.addView(artBackdrop)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
        outputPreviewPill = TextView(this).apply {
            text = "Phone"
            textSize = 10.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = pillDrawable(0x33FFFFFF)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        val topSpacer = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        topRow.addView(outputPreviewPill)
        topRow.addView(topSpacer)
        attachInnerPillSelector(outputPreviewPill, LockLayoutConfig.INNER_OUTPUT)
        content.addView(topRow)

        val midRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(6)
            }
        }
        val albumImg = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(120), dp(92)).apply { marginEnd = dp(12) }
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(DotMatrixRenderer.renderCleanRoundedArt(WidgetState.albumArt, 320, 250))
        }
        cardAlbumImg = albumImg
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = WidgetState.songTitle.ifBlank { "Now Playing Preview" }
            textSize = 15.5f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        titleCol.addView(TextView(this).apply {
            text = WidgetState.artistName.ifBlank { "Artist Name" }
            textSize = 12.5f
            setTextColor(0xB8FFFFFF.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) }
        })
        midRow.addView(albumImg)
        midRow.addView(titleCol)
        content.addView(midRow)

        val seek = SeekBar(this).apply {
            max = 100
            progress = 38
            isEnabled = false
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0x4DFFFFFF)
        }
        content.addView(seek)

        val ctrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        ctrlRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_prev_dot)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            setPadding(dp(8), dp(8), dp(8), dp(8))
        })
        ctrlRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_play)
            background = pillDrawable(0x38FFFFFF)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginStart = dp(14)
                marginEnd = dp(14)
            }
            setPadding(dp(12), dp(12), dp(12), dp(12))
        })
        ctrlRow.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_next_dot)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            setPadding(dp(8), dp(8), dp(8), dp(8))
        })
        content.addView(ctrlRow)
        card.addView(content)
        return card
    }

    private fun buildWidgetSlotContainer(slot: Int): FrameLayout {
        // Drag-intercepting wrapper so dragging a live widget never gets swallowed by its RemoteViews
        val wrapper = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true
        }.apply {
            clipChildren = false
            clipToPadding = false
        }
        rebuildWidgetSlotLayout(wrapper, slot)
        return wrapper
    }

    private fun rebuildWidgetSlotLayout(wrapper: FrameLayout, slot: Int) {
        val elemId = if (slot == 0) LockLayoutConfig.ELEM_WIDGET_1 else LockLayoutConfig.ELEM_WIDGET_2
        val pair = LockWidgetHost.getBoundSlotPair(this, slot)
        val cfg = draftLayouts[elemId] ?: LockLayoutConfig.ElementLayout()
        val s0 = draftLayouts[LockLayoutConfig.ELEM_WIDGET_1]
        val s1 = draftLayouts[LockLayoutConfig.ELEM_WIDGET_2]
        val twoDefault = (LockWidgetHost.getBoundSlotPair(this, 0) != null && s0?.hasCustomPos != true) &&
            (LockWidgetHost.getBoundSlotPair(this, 1) != null && s1?.hasCustomPos != true)
        val (slotW, slotH) = LockWidgetHost.computeSlotSizePx(
            context = this,
            info = pair?.second,
            twoSlotsDefaultSideBySide = twoDefault,
            widgetShape = cfg.widgetShape,
            customWidthDp = cfg.widthDp,
            customHeightDp = cfg.heightDp
        )
        val existingLp = wrapper.layoutParams as? FrameLayout.LayoutParams
        val lp = existingLp?.apply {
            width = slotW
            height = slotH
        } ?: FrameLayout.LayoutParams(
            slotW,
            slotH,
            Gravity.BOTTOM or if (slot == 0) Gravity.START else Gravity.END
        ).apply {
            marginStart = dp(14)
            marginEnd = dp(14)
            bottomMargin = dp(104)
        }
        wrapper.layoutParams = lp
        populateWidgetSlotContent(wrapper, slot, slotW, slotH)
    }

    private fun populateWidgetSlotContent(wrapper: FrameLayout, slot: Int, slotW: Int, dockH: Int) {
        wrapper.removeAllViews()
        val pair = LockWidgetHost.getBoundSlotPair(this, slot)
        val host = widgetHost
        if (pair != null && host != null) {
            val (widgetId, info) = pair
            val hostView = runCatching { host.createView(this, widgetId, info) }.getOrNull()
            if (hostView != null) {
                hostView.setAppWidget(widgetId, info)
                LockWidgetHost.applyHostViewSize(this, hostView, slotW, dockH)
                hostView.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                wrapper.addView(hostView)
                return
            }
        }

        // Unbound slot placeholder inside Studio Preview (only shown if enabled & selected/previewed)
        wrapper.addView(TextView(this).apply {
            text = "+ WIDGET ${slot + 1}\n(TAP PICK)"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(0xFF9898A2.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(0xFF101014.toInt())
                setStroke(dp(1), 0x44FFFFFF, dp(5).toFloat(), dp(4).toFloat())
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        })
    }

    private fun buildStudioHud(root: FrameLayout) {
        studioHud = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            ).apply {
                topMargin = dp(12)
                marginStart = dp(10)
                marginEnd = dp(10)
            }
        }

        // Top Action Bar
        hudFullRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xE60B0B0E.toInt())
                setStroke(dp(1), 0x44FFFFFF)
            }
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }

        val btnItems = hudChip("ITEMS", filledWhite = false) {
            HapticHelper.click(this, it)
            openItemsChecklistDialog()
        }
        val btnHide = hudChip("HIDE", filledWhite = false) {
            HapticHelper.tick(this, it)
            toggleHudCollapsed(true)
        }
        btnGridToggle = hudChip("GRID", filledWhite = true) {
            HapticHelper.tick(this, it)
            gridEnabled = !gridEnabled
            styleChipSelected(btnGridToggle, gridEnabled)
            canvaOverlay.showGrid = gridEnabled && !hudCollapsed
            canvaOverlay.invalidate()
        }
        btnResetHud = hudChip("RESET", filledWhite = false) {
            HapticHelper.click(this, it)
            resetDraftToDefault()
        }
        btnUndoHud = hudChip("UNDO", filledWhite = false) {
            HapticHelper.tick(this, it)
            performUndo()
        }
        updateUndoButtonState()
        val btnCancel = hudChip("CANCEL", filledWhite = false) {
            HapticHelper.tick(this, it)
            finish()
        }
        val btnFlipHud = hudChip("↕", filledWhite = false) {
            HapticHelper.tick(this, it)
            hudManualOverride = true
            hudDockedBottom = !hudDockedBottom
            applyHudDockPosition()
        }
        val btnOk = hudChip("OK", filledWhite = true) {
            HapticHelper.heavy(this, it)
            saveAndExit()
        }

        val hudLeftScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(4)
            }
        }
        val hudLeftRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hudLeftRow.addView(btnItems)
        hudLeftRow.addView(btnGridToggle)
        hudLeftRow.addView(btnHide)
        hudLeftRow.addView(btnResetHud)
        hudLeftRow.addView(btnUndoHud)
        hudLeftRow.addView(btnCancel)
        hudLeftScroll.addView(hudLeftRow)

        hudFullRow.addView(hudLeftScroll)
        hudFullRow.addView(btnFlipHud)
        hudFullRow.addView(btnOk)
        studioHud.addView(hudFullRow)

        // Selected Item Context Bar
        contextBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor(0xE60B0B0E.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        val btnPrevItem = hudChip("‹", filledWhite = false) {
            cycleSelectedElement(-1)
        }.apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }
        val btnNextItem = hudChip("›", filledWhite = false) {
            cycleSelectedElement(1)
        }.apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }
        txtSelectedTitle = TextView(this).apply {
            text = "DRAG ANY ITEM • TAP TITLE FOR LIST"
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.06f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(2)
                marginEnd = dp(4)
            }
            setOnClickListener {
                HapticHelper.click(this@LockScreenPreviewActivity, it)
                openItemsChecklistDialog()
            }
        }
        titleRow.addView(btnPrevItem)
        titleRow.addView(btnNextItem)
        titleRow.addView(txtSelectedTitle)
        btnModeNormal = hudChip("NORMAL", filledWhite = true) {
            setSelectedAodMode(false)
        }
        btnModeAod = hudChip("AOD", filledWhite = false) {
            setSelectedAodMode(true)
        }
        val btnCloseCtx = hudChip("✕", filledWhite = false) {
            HapticHelper.tick(this, it)
            selectElement(null)
        }.apply { setPadding(dp(8), dp(3), dp(8), dp(3)) }
        titleRow.addView(btnModeNormal)
        titleRow.addView(btnModeAod)
        titleRow.addView(btnCloseCtx)

        // Per-item Brightness / Dullness control row (5% .. 100%)
        val briRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        briRow.addView(TextView(this).apply {
            text = "DIM"
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(0xFF90909A.toInt())
            minWidth = dp(28)
        })
        seekBrightness = SeekBar(this).apply {
            max = 95 // 0 -> 5%, 95 -> 100%
            progress = 95
            isHapticFeedbackEnabled = false
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0x38FFFFFF)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(6)
            }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (suppressBriSeek || !fromUser) return
                    applySelectedBrightness((5 + progress) / 100f)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    pushUndoSnapshot()
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    HapticHelper.tick(this@LockScreenPreviewActivity, sb)
                }
            })
        }
        txtBrightnessPct = TextView(this).apply {
            text = "100%"
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.WHITE)
            minWidth = dp(38)
            gravity = Gravity.END
        }
        briRow.addView(seekBrightness)
        briRow.addView(txtBrightnessPct)

        // Per-item Aesthetic Color strip (scrollable without shifting fixed controls)
        val colorOuterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(7) }
        }
        colorOuterRow.addView(TextView(this).apply {
            text = "CLR"
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(0xFF90909A.toInt())
            minWidth = dp(28)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) }
        })
        val colorScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val colorRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        colorSwatchViews.clear()
        val noColorBtn = TextView(this).apply {
            text = "⊘"
            textSize = 11f
            gravity = Gravity.CENTER
            setTextColor(0xFFD0D0D8.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF1A1A20.toInt())
                setStroke(dp(1), 0x66FFFFFF)
            }
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                marginEnd = dp(8)
            }
            setOnClickListener {
                setSelectedAccentColor(Color.WHITE, allowToggleOff = false)
            }
        }
        noColorSwatchView = noColorBtn
        colorRow.addView(noColorBtn)
        LockLayoutConfig.COLOR_SWATCHES.forEach { swatchColor ->
            val swatch = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(swatchColor)
                    setStroke(dp(1), 0x44FFFFFF)
                }
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    setSelectedAccentColor(swatchColor, allowToggleOff = true)
                }
            }
            colorSwatchViews.add(swatchColor to swatch)
            colorRow.addView(swatch)
        }
        colorScroll.addView(colorRow)
        colorOuterRow.addView(colorScroll)

        // Fixed Position / Size / Match / Remove row (buttons NEVER hide/shift across items)
        val fixedActionScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        val fixedActionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnNudgeLeft = hudChip("◀", filledWhite = false) { nudgeSelectedBy(-dp(2), 0) }
        btnNudgeUp = hudChip("▲", filledWhite = false) { nudgeSelectedBy(0, -dp(2)) }
        btnNudgeDown = hudChip("▼", filledWhite = false) { nudgeSelectedBy(0, dp(2)) }
        btnNudgeRight = hudChip("▶", filledWhite = false) { nudgeSelectedBy(dp(2), 0) }
        btnCenterX = hudChip("CTR", filledWhite = false) { centerSelectedHorizontally() }
        btnScaleMinus = hudChip("-", filledWhite = false) { adjustSelectedScale(-0.05f) }
        btnScalePlus = hudChip("+", filledWhite = false) { adjustSelectedScale(0.05f) }
        btnMatchSize = hudChip("MATCH", filledWhite = false) { openMatchSizeDialog() }
        btnRemoveElem = hudChip("REMOVE", filledWhite = false) { removeSelectedElement() }

        fixedActionRow.addView(btnNudgeLeft)
        fixedActionRow.addView(btnNudgeUp)
        fixedActionRow.addView(btnNudgeDown)
        fixedActionRow.addView(btnNudgeRight)
        fixedActionRow.addView(btnCenterX)
        fixedActionRow.addView(btnScaleMinus)
        fixedActionRow.addView(btnScalePlus)
        fixedActionRow.addView(btnMatchSize)
        fixedActionRow.addView(btnRemoveElem)
        fixedActionScroll.addView(fixedActionRow)

        // Separate fixed-height item-specific row (Clock Style / Widget W & H / Slot Pick)
        val extraScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(32)
            )
        }
        val extraRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(32)
        }
        btnPrevClock = hudChip("< STYLE", filledWhite = false) {
            cycleClockThemeInPreview(-1)
        }
        btnNextClock = hudChip("STYLE >", filledWhite = false) {
            cycleClockThemeInPreview(1)
        }
        btnPickWidget = hudChip("PICK", filledWhite = true) {
            val slot = if (selectedId == LockLayoutConfig.ELEM_WIDGET_1) 0 else 1
            openWidgetPickerForPreviewSlot(slot)
        }
        btnWidgetShape = hudChip("SIZE: AUTO", filledWhite = false) {
            cycleSelectedWidgetShape()
        }
        btnWMinus = hudChip("W-", filledWhite = false) {
            adjustSelectedWidgetBox(-16, 0)
        }
        btnWPlus = hudChip("W+", filledWhite = false) {
            adjustSelectedWidgetBox(16, 0)
        }
        btnHMinus = hudChip("H-", filledWhite = false) {
            adjustSelectedWidgetBox(0, -16)
        }
        btnHPlus = hudChip("H+", filledWhite = false) {
            adjustSelectedWidgetBox(0, 16)
        }
        txtExtraHint = TextView(this).apply {
            text = "DRAG ITEM • SNAP GUIDES ON • MATCH COPIES SIZE"
            textSize = 9f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            letterSpacing = 0.06f
            setTextColor(0xFF6E6E78.toInt())
        }

        extraRow.addView(btnPrevClock)
        extraRow.addView(btnNextClock)
        extraRow.addView(btnPickWidget)
        extraRow.addView(btnWidgetShape)
        extraRow.addView(btnWMinus)
        extraRow.addView(btnWPlus)
        extraRow.addView(btnHMinus)
        extraRow.addView(btnHPlus)
        extraRow.addView(txtExtraHint)
        extraScroll.addView(extraRow)

        contextBar.addView(titleRow)
        contextBar.addView(briRow)
        contextBar.addView(colorOuterRow)
        contextBar.addView(fixedActionScroll)
        contextBar.addView(extraScroll)
        studioHud.addView(contextBar)

        root.addView(studioHud)

        hudCollapsedBtn = TextView(this).apply {
            text = "STUDIO"
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            setTextColor(Color.BLACK)
            background = pillDrawable(Color.WHITE)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                topMargin = dp(14)
                marginEnd = dp(12)
            }
            setOnClickListener {
                HapticHelper.click(this@LockScreenPreviewActivity, it)
                toggleHudCollapsed(false)
            }
        }
        root.addView(hudCollapsedBtn)
    }

    private fun hudChip(label: String, filledWhite: Boolean, onClick: (View) -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.06f
            gravity = Gravity.CENTER
            setTextColor(if (filledWhite) Color.BLACK else 0xFFDCDCE2.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                if (filledWhite) {
                    setColor(Color.WHITE)
                } else {
                    setColor(0xFF1A1A20.toInt())
                    setStroke(dp(1), 0xFF34343C.toInt())
                }
            }
            setPadding(dp(9), dp(6), dp(9), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(4)
            }
            setOnClickListener(onClick)
        }
    }

    private fun toggleHudCollapsed(collapse: Boolean) {
        hudCollapsed = collapse
        studioHud.visibility = if (collapse) View.GONE else View.VISIBLE
        hudCollapsedBtn.visibility = if (collapse) View.VISIBLE else View.GONE
        canvaOverlay.showGrid = gridEnabled && !collapse
        if (collapse) canvaOverlay.clearGuides() else canvaOverlay.invalidate()
        refreshSelectionBorders()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachInnerPillSelector(pill: View?, innerId: String) {
        if (pill == null) return
        var downRawX = 0f
        var downRawY = 0f
        var moved = false
        pill.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && (abs(ev.rawX - downRawX) > dp(6) || abs(ev.rawY - downRawY) > dp(6))) {
                        moved = true
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        HapticHelper.tick(this, v)
                        selectElement(innerId)
                    }
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun registerPreviewElement(id: String, view: View) {
        elementViews[id] = view
        (view.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            defaultLayoutParams[id] = FrameLayout.LayoutParams(lp).apply {
                gravity = lp.gravity
                leftMargin = lp.leftMargin
                topMargin = lp.topMargin
                rightMargin = lp.rightMargin
                bottomMargin = lp.bottomMargin
                marginStart = lp.marginStart
                marginEnd = lp.marginEnd
            }
        }
        var downRawX = 0f
        var downRawY = 0f
        var startLeft = 0
        var startTop = 0
        var moved = false
        var lastSnapTag = ""

        view.setOnTouchListener { v, ev ->
            val parentW = previewCanvas.width
            val parentH = previewCanvas.height
            if (parentW <= 0 || parentH <= 0) return@setOnTouchListener true

            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    selectElement(id)
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    startLeft = v.left
                    startTop = v.top
                    moved = false
                    lastSnapTag = ""
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!moved && (abs(dx) > dp(9) || abs(dy) > dp(9))) {
                        moved = true
                        pushUndoSnapshot()
                    }
                    if (moved) {
                        if (studioHud.alpha > 0.5f) {
                            studioHud.animate().alpha(0.22f).setDuration(140L).start()
                        }
                        val cfg = draftLayouts[id] ?: LockLayoutConfig.ElementLayout()
                        val padH = dp(8)
                        val padTop = dp(10)
                        val padBot = dp(8)
                        val vw = v.width.coerceAtLeast(1)
                        val vh = v.height.coerceAtLeast(1)
                        val halfOverflowX = (((vw * cfg.scale) - vw) * 0.5f).coerceAtLeast(0f).toInt()
                        val halfOverflowY = (((vh * cfg.scale) - vh) * 0.5f).coerceAtLeast(0f).toInt()
                        val minLeft = padH + halfOverflowX
                        val maxLeft = (parentW - padH - halfOverflowX - vw).coerceAtLeast(minLeft)
                        val minTop = padTop + halfOverflowY
                        val maxTop = (parentH - padBot - halfOverflowY - vh).coerceAtLeast(minTop)

                        val rawLeft = (startLeft + dx).toInt().coerceIn(minLeft, maxLeft)
                        val rawTop = (startTop + dy).toInt().coerceIn(minTop, maxTop)

                        val snapResult = computeCanvaSnap(
                            id = id,
                            rawLeft = rawLeft,
                            rawTop = rawTop,
                            vw = vw,
                            vh = vh,
                            minLeft = minLeft,
                            maxLeft = maxLeft,
                            minTop = minTop,
                            maxTop = maxTop,
                            parentW = parentW,
                            parentH = parentH
                        )
                        val targetLeft = snapResult.left
                        val targetTop = snapResult.top
                        val snapTag = "${snapResult.guideX ?: -1f}|${snapResult.guideY ?: -1f}"
                        if (snapTag != lastSnapTag && (snapResult.guideX != null || snapResult.guideY != null)) {
                            HapticHelper.tick(this, v)
                        }
                        lastSnapTag = snapTag
                        val xDp = (targetLeft / resources.displayMetrics.density).toInt()
                        val yDp = (targetTop / resources.displayMetrics.density).toInt()
                        canvaOverlay.setActiveGuides(
                            gx = snapResult.guideX,
                            gy = snapResult.guideY,
                            label = "X:${xDp}  Y:${yDp}${snapResult.badgeSuffix}"
                        )

                        val availW = (maxLeft - minLeft).coerceAtLeast(1)
                        val availH = (maxTop - minTop).coerceAtLeast(1)
                        val fx = ((targetLeft - minLeft).toFloat() / availW.toFloat()).coerceIn(0f, 1f)
                        val fy = ((targetTop - minTop).toFloat() / availH.toFloat()).coerceIn(0f, 1f)

                        val cur = draftLayouts[id] ?: LockLayoutConfig.ElementLayout()
                        draftLayouts[id] = cur.copy(hasCustomPos = true, fracX = fx, fracY = fy)

                        val lp = (v.layoutParams as? FrameLayout.LayoutParams)
                            ?: FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.WRAP_CONTENT,
                                FrameLayout.LayoutParams.WRAP_CONTENT
                            )
                        lp.gravity = Gravity.TOP or Gravity.START
                        lp.leftMargin = targetLeft
                        lp.topMargin = targetTop
                        lp.rightMargin = 0
                        lp.bottomMargin = 0
                        lp.marginStart = targetLeft
                        lp.marginEnd = 0
                        v.layoutParams = lp
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    canvaOverlay.clearGuides()
                    studioHud.animate().alpha(1f).setDuration(160L).start()
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (!moved) {
                        HapticHelper.tick(this, v)
                    } else if (!hudManualOverride) {
                        dockHudForSelectedElement(id)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private data class CanvaSnapResult(
        val left: Int,
        val top: Int,
        val guideX: Float?,
        val guideY: Float?,
        val badgeSuffix: String
    )

    private fun computeCanvaSnap(
        id: String,
        rawLeft: Int,
        rawTop: Int,
        vw: Int,
        vh: Int,
        minLeft: Int,
        maxLeft: Int,
        minTop: Int,
        maxTop: Int,
        parentW: Int,
        parentH: Int
    ): CanvaSnapResult {
        val tol = dp(9)
        var bestLeft = rawLeft
        var bestTop = rawTop
        var bestDx = tol + 1
        var bestDy = tol + 1
        var guideX: Float? = null
        var guideY: Float? = null
        val tags = mutableListOf<String>()

        fun considerX(targetLeftVal: Int, linePos: Float, label: String) {
            val clamped = targetLeftVal.coerceIn(minLeft, maxLeft)
            val d = abs(rawLeft - clamped)
            if (d <= tol && d < bestDx) {
                bestDx = d
                bestLeft = clamped
                guideX = linePos
                if (!tags.contains(label)) tags.add(label)
            }
        }

        fun considerY(targetTopVal: Int, linePos: Float, label: String) {
            val clamped = targetTopVal.coerceIn(minTop, maxTop)
            val d = abs(rawTop - clamped)
            if (d <= tol && d < bestDy) {
                bestDy = d
                bestTop = clamped
                guideY = linePos
                if (!tags.contains(label)) tags.add(label)
            }
        }

        // 1. Canvas Center & Safe Margin Guides
        considerX(((parentW - vw) / 2f).toInt(), parentW / 2f, "CTR-X")
        considerY(((parentH - vh) / 2f).toInt(), parentH / 2f, "CTR-Y")
        considerX(dp(16), dp(16).toFloat(), "MARG")
        considerX(parentW - dp(16) - vw, (parentW - dp(16)).toFloat(), "MARG")
        considerY(dp(18), dp(18).toFloat(), "TOP")
        considerY(parentH - dp(18) - vh, (parentH - dp(18)).toFloat(), "BOT")

        // 2. Canva Smart Alignment against ALL visible sibling elements (centers, edges & mirror edges)
        elementViews.forEach { (otherId, ov) ->
            if (otherId == id || ov.visibility != View.VISIBLE || ov.width <= 0 || ov.height <= 0) return@forEach
            val oL = ov.left
            val oR = ov.right
            val oCx = (oL + oR) / 2f
            val oT = ov.top
            val oB = ov.bottom
            val oCy = (oT + oB) / 2f

            considerX((oCx - vw / 2f).toInt(), oCx, "ALIGN")
            considerX(oL, oL.toFloat(), "EDGE")
            considerX(oR - vw, oR.toFloat(), "EDGE")
            considerX(parentW - oR, (parentW - oR).toFloat(), "MIRROR")
            considerX(parentW - oL - vw, (parentW - oL).toFloat(), "MIRROR")

            considerY((oCy - vh / 2f).toInt(), oCy, "ROW")
            considerY(oT, oT.toFloat(), "TOP")
            considerY(oB - vh, oB.toFloat(), "BOT")
        }

        // 3. Snap to 12dp grid cell on axes not locked to a smart guide when GRID is ON
        if (gridEnabled) {
            val step = dp(12).coerceAtLeast(1)
            if (guideX == null) {
                bestLeft = (((rawLeft - minLeft + step / 2) / step) * step + minLeft).coerceIn(minLeft, maxLeft)
            }
            if (guideY == null) {
                bestTop = (((rawTop - minTop + step / 2) / step) * step + minTop).coerceIn(minTop, maxTop)
            }
        }

        val suffix = if (tags.isNotEmpty()) " • ${tags.take(2).joinToString("+")}" else ""
        return CanvaSnapResult(bestLeft, bestTop, guideX, guideY, suffix)
    }

    private fun nudgeSelectedBy(dxPx: Int, dyPx: Int) {
        val id = selectedId ?: return
        if (LockLayoutConfig.isInnerId(id)) return
        val v = elementViews[id] ?: return
        val cur = draftLayouts[id] ?: return
        pushUndoSnapshot()
        val pw = previewCanvas.width
        val ph = previewCanvas.height
        val vw = v.width.coerceAtLeast(1)
        val vh = v.height.coerceAtLeast(1)
        if (pw <= 0 || ph <= 0) return

        val padH = dp(8)
        val padTop = dp(10)
        val padBot = dp(8)
        val halfOverflowX = (((vw * cur.scale) - vw) * 0.5f).coerceAtLeast(0f).toInt()
        val halfOverflowY = (((vh * cur.scale) - vh) * 0.5f).coerceAtLeast(0f).toInt()
        val minLeft = padH + halfOverflowX
        val maxLeft = (pw - padH - halfOverflowX - vw).coerceAtLeast(minLeft)
        val minTop = padTop + halfOverflowY
        val maxTop = (ph - padBot - halfOverflowY - vh).coerceAtLeast(minTop)

        val targetLeft = (v.left + dxPx).coerceIn(minLeft, maxLeft)
        val targetTop = (v.top + dyPx).coerceIn(minTop, maxTop)
        val availW = (maxLeft - minLeft).coerceAtLeast(1)
        val availH = (maxTop - minTop).coerceAtLeast(1)
        val fx = ((targetLeft - minLeft).toFloat() / availW.toFloat()).coerceIn(0f, 1f)
        val fy = ((targetTop - minTop).toFloat() / availH.toFloat()).coerceIn(0f, 1f)

        draftLayouts[id] = cur.copy(hasCustomPos = true, fracX = fx, fracY = fy)
        val lp = (v.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = targetLeft
        lp.topMargin = targetTop
        lp.rightMargin = 0
        lp.bottomMargin = 0
        lp.marginStart = targetLeft
        lp.marginEnd = 0
        v.layoutParams = lp
        HapticHelper.tick(this, v)
    }

    private inner class CanvaGridOverlayView(context: android.content.Context) : View(context) {
        var showGrid = true
        private var guideX: Float? = null
        private var guideY: Float? = null
        private var labelText = ""

        private val minorGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x16FFFFFF
            strokeWidth = dp(1).toFloat()
        }
        private val axisGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x28FFFFFF
            strokeWidth = dp(1).toFloat()
            pathEffect = DashPathEffect(floatArrayOf(dp(4).toFloat(), dp(4).toFloat()), 0f)
        }
        private val smartGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE63946.toInt()
            strokeWidth = dp(1).coerceAtLeast(2).toFloat()
        }
        private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xDD0B0B0E.toInt()
        }
        private val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x66FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = dp(1).toFloat()
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10.5f * resources.displayMetrics.scaledDensity
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }

        fun setActiveGuides(gx: Float?, gy: Float?, label: String) {
            guideX = gx
            guideY = gy
            labelText = label
            invalidate()
        }

        fun clearGuides() {
            if (guideX != null || guideY != null || labelText.isNotEmpty()) {
                guideX = null
                guideY = null
                labelText = ""
                invalidate()
            }
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            if (showGrid) {
                val step = dp(24).toFloat().coerceAtLeast(12f)
                var x = step
                while (x < w) {
                    canvas.drawLine(x, 0f, x, h, minorGridPaint)
                    x += step
                }
                var y = step
                while (y < h) {
                    canvas.drawLine(0f, y, w, y, minorGridPaint)
                    y += step
                }
                // Center crosshair & side margin rails
                canvas.drawLine(w / 2f, 0f, w / 2f, h, axisGridPaint)
                canvas.drawLine(0f, h / 2f, w, h / 2f, axisGridPaint)
                val m = dp(16).toFloat()
                canvas.drawLine(m, 0f, m, h, axisGridPaint)
                canvas.drawLine(w - m, 0f, w - m, h, axisGridPaint)
            }

            guideX?.let { gx ->
                canvas.drawLine(gx, 0f, gx, h, smartGuidePaint)
            }
            guideY?.let { gy ->
                canvas.drawLine(0f, gy, w, gy, smartGuidePaint)
            }

            if (labelText.isNotEmpty()) {
                val tw = labelPaint.measureText(labelText)
                val px = dp(10).toFloat()
                val py = dp(6).toFloat()
                val boxL = (w - tw) / 2f - px
                val boxT = dp(14).toFloat()
                val boxR = boxL + tw + px * 2f
                val boxB = boxT + dp(22)
                canvas.drawRoundRect(boxL, boxT, boxR, boxB, 999f, 999f, pillBgPaint)
                canvas.drawRoundRect(boxL, boxT, boxR, boxB, 999f, 999f, pillStrokePaint)
                canvas.drawText(labelText, boxL + px, boxB - py, labelPaint)
            }
        }
    }

    private fun selectElement(id: String?) {
        selectedId = id
        applyHudDockPosition()
        landscapeLyricsPreviewRef?.visibility = if (
            (id == LockLayoutConfig.ELEM_LANDSCAPE_LYRICS || isPreviewHorizontal) &&
            draftLayouts[LockLayoutConfig.ELEM_LANDSCAPE_LYRICS]?.enabled != false
        ) View.VISIBLE else View.GONE
        refreshContextBar()
        refreshSelectionBorders()
    }

    private fun cycleSelectedElement(delta: Int) {
        val visibleIds = LockLayoutConfig.ALL_ELEMENTS.filter { draftLayouts[it]?.enabled == true } +
            listOf(LockLayoutConfig.INNER_OUTPUT)
        if (visibleIds.isEmpty()) return
        val idx = visibleIds.indexOf(selectedId)
        val nextIdx = if (idx < 0) 0 else (idx + delta).mod(visibleIds.size)
        HapticHelper.tick(this, studioHud)
        selectElement(visibleIds[nextIdx])
    }

    private fun dockHudForSelectedElement(@Suppress("UNUSED_PARAMETER") id: String?) {
        // Keep HUD anchored steadily where the user placed it so colors, DIM, and arrows never jump around
        applyHudDockPosition()
    }

    private fun applyHudDockPosition() {
        val lp = (studioHud.layoutParams as? FrameLayout.LayoutParams) ?: return
        lp.gravity = if (hudDockedBottom) Gravity.BOTTOM else Gravity.TOP
        lp.topMargin = if (hudDockedBottom) 0 else dp(12)
        lp.bottomMargin = if (hudDockedBottom) dp(18) else 0
        studioHud.layoutParams = lp
    }

    private fun refreshSelectionBorders() {
        val cardInnerHighlight = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(Color.TRANSPARENT)
            setStroke(dp(2), 0xEEFFFFFF.toInt())
        }
        outputPreviewPill?.foreground = if (!hudCollapsed && selectedId == LockLayoutConfig.INNER_OUTPUT) cardInnerHighlight else null

        elementViews.forEach { (id, v) ->
            if (!hudCollapsed && id == selectedId && v.visibility == View.VISIBLE) {
                val radiusDp = when (id) {
                    LockLayoutConfig.ELEM_CARD, LockLayoutConfig.ELEM_MINI_CLOCK,
                    LockLayoutConfig.ELEM_WIDGET_CALENDAR, LockLayoutConfig.ELEM_WIDGET_MONTH_CALENDAR,
                    LockLayoutConfig.ELEM_WIDGET_SCREENTIME, LockLayoutConfig.ELEM_WIDGET_DAY_PROGRESS,
                    LockLayoutConfig.ELEM_WIDGET_BATTERY_RING, LockLayoutConfig.ELEM_WIDGET_COMPASS,
                    LockLayoutConfig.ELEM_WIDGET_FLAPPY, LockLayoutConfig.ELEM_WIDGET_SNAKE -> 22
                    LockLayoutConfig.ELEM_WIDGET_1, LockLayoutConfig.ELEM_WIDGET_2 -> 18
                    LockLayoutConfig.ELEM_TORCH, LockLayoutConfig.ELEM_MUTE, LockLayoutConfig.ELEM_UNLOCK,
                    LockLayoutConfig.ELEM_TIMER, LockLayoutConfig.ELEM_ECO, LockLayoutConfig.ELEM_LANDSCAPE_LYRICS -> 99
                    else -> 14
                }
                v.foreground = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(radiusDp).toFloat()
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(2), 0xD8FFFFFF.toInt())
                }
            } else {
                v.foreground = null
            }
        }
    }

    private fun refreshContextBar() {
        val id = selectedId
        if (id == null) {
            contextBar.visibility = View.GONE
            return
        }
        contextBar.visibility = View.VISIBLE
        val isInner = LockLayoutConfig.isInnerId(id)
        val alphaVal = if (id == LockLayoutConfig.INNER_OUTPUT) {
            draftInnerToggles.outputAlpha
        } else {
            (draftLayouts[id]?.alpha ?: 1.0f)
        }.coerceIn(0.05f, 1.0f)

        val isAod = if (id == LockLayoutConfig.INNER_OUTPUT) {
            draftInnerToggles.outputAod
        } else {
            draftLayouts[id]?.aodMode == true
        }
        styleChipSelected(btnModeNormal, !isAod)
        styleChipSelected(btnModeAod, isAod)

        val curColor = if (id == LockLayoutConfig.INNER_OUTPUT) {
            draftInnerToggles.outputColor
        } else {
            draftLayouts[id]?.accentColor ?: Color.WHITE
        }
        val isNoColor = (curColor == Color.WHITE)
        noColorSwatchView?.apply {
            scaleX = if (isNoColor) 1.22f else 1.0f
            scaleY = if (isNoColor) 1.22f else 1.0f
            setTextColor(if (isNoColor) Color.WHITE else 0xFFB0B0BA.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF1A1A20.toInt())
                setStroke(
                    dp(if (isNoColor) 2 else 1),
                    if (isNoColor) Color.WHITE else 0x55FFFFFF
                )
            }
        }
        colorSwatchViews.forEach { (swatchColor, view) ->
            val selectedSwatch = !isNoColor && swatchColor == curColor
            view.scaleX = if (selectedSwatch) 1.24f else 1.0f
            view.scaleY = if (selectedSwatch) 1.24f else 1.0f
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(swatchColor)
                setStroke(
                    dp(if (selectedSwatch) 2 else 1),
                    if (selectedSwatch) Color.WHITE else 0x44FFFFFF
                )
            }
        }

        val briPct = (alphaVal * 100f).toInt()
        suppressBriSeek = true
        seekBrightness.progress = (briPct - 5).coerceIn(0, 95)
        suppressBriSeek = false
        txtBrightnessPct.text = "$briPct%"

        if (isInner) {
            val enabledNow = draftInnerToggles.showOutputPill
            txtSelectedTitle.text = "${LockLayoutConfig.displayName(id)} • ${if (enabledNow) "ON" else "OFF"}"
            setChipEnabled(btnScaleMinus, false)
            setChipEnabled(btnScalePlus, false)
            setChipEnabled(btnNudgeLeft, false)
            setChipEnabled(btnNudgeUp, false)
            setChipEnabled(btnNudgeDown, false)
            setChipEnabled(btnNudgeRight, false)
            setChipEnabled(btnCenterX, false)
            setChipEnabled(btnMatchSize, false)
            setChipEnabled(btnRemoveElem, true)
            btnRemoveElem.text = if (enabledNow) "HIDE ICON" else "SHOW ICON"

            btnPrevClock.visibility = View.GONE
            btnNextClock.visibility = View.GONE
            btnPickWidget.visibility = View.GONE
            btnWidgetShape.visibility = View.GONE
            btnWMinus.visibility = View.GONE
            btnWPlus.visibility = View.GONE
            btnHMinus.visibility = View.GONE
            btnHPlus.visibility = View.GONE
            txtExtraHint.visibility = View.VISIBLE
            return
        }

        setChipEnabled(btnScaleMinus, true)
        setChipEnabled(btnScalePlus, true)
        setChipEnabled(btnNudgeLeft, true)
        setChipEnabled(btnNudgeUp, true)
        setChipEnabled(btnNudgeDown, true)
        setChipEnabled(btnNudgeRight, true)
        setChipEnabled(btnCenterX, true)
        setChipEnabled(btnMatchSize, true)
        setChipEnabled(btnRemoveElem, true)
        btnRemoveElem.text = "REMOVE"

        val cfg = draftLayouts[id] ?: LockLayoutConfig.ElementLayout()
        val pct = (cfg.scale * 100).toInt()
        val clockName = if (id == LockLayoutConfig.ELEM_CLOCK) {
            val themes = LockLayoutConfig.clockThemes()
            " • ${themes[draftClockTheme.mod(themes.size)].name.uppercase()}"
        } else {
            ""
        }
        val isAnyResizableWidget = LockLayoutConfig.isResizableWidgetId(id)
        val sizeSuffix = if (isAnyResizableWidget && cfg.widthDp > 0 && cfg.heightDp > 0) {
            " • ${cfg.widthDp}×${cfg.heightDp}"
        } else {
            " • $pct%"
        }
        val modeTag = if (isAod) "AOD" else "NORMAL"
        txtSelectedTitle.text = "${LockLayoutConfig.displayName(id)}$clockName • $modeTag$sizeSuffix"

        val isClock = (id == LockLayoutConfig.ELEM_CLOCK)
        val isExternalWidget = (id == LockLayoutConfig.ELEM_WIDGET_1 || id == LockLayoutConfig.ELEM_WIDGET_2)
        btnPrevClock.visibility = if (isClock) View.VISIBLE else View.GONE
        btnNextClock.visibility = if (isClock) View.VISIBLE else View.GONE
        btnPickWidget.visibility = if (isExternalWidget) View.VISIBLE else View.GONE
        btnWidgetShape.visibility = if (isExternalWidget) View.VISIBLE else View.GONE
        btnWMinus.visibility = if (isAnyResizableWidget) View.VISIBLE else View.GONE
        btnWPlus.visibility = if (isAnyResizableWidget) View.VISIBLE else View.GONE
        btnHMinus.visibility = if (isAnyResizableWidget) View.VISIBLE else View.GONE
        btnHPlus.visibility = if (isAnyResizableWidget) View.VISIBLE else View.GONE
        txtExtraHint.visibility = if (!isClock && !isExternalWidget && !isAnyResizableWidget) View.VISIBLE else View.GONE
        if (isExternalWidget) {
            btnWidgetShape.text = if (cfg.widthDp > 0 || cfg.heightDp > 0) "SIZE: RESET" else LockLayoutConfig.shapeLabel(cfg.widgetShape)
        }
    }

    private fun setChipEnabled(chip: TextView, enabled: Boolean) {
        chip.isEnabled = enabled
        chip.isClickable = enabled
        chip.alpha = if (enabled) 1.0f else 0.26f
    }

    private fun styleChipSelected(chip: TextView, selected: Boolean) {
        chip.setTextColor(if (selected) Color.BLACK else 0xFFDCDCE2.toInt())
        chip.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            if (selected) {
                setColor(Color.WHITE)
            } else {
                setColor(0xFF1A1A20.toInt())
                setStroke(dp(1), 0xFF34343C.toInt())
            }
        }
    }

    private fun setSelectedAodMode(enableAod: Boolean) {
        val id = selectedId ?: return
        pushUndoSnapshot()
        HapticHelper.click(this, studioHud)
        if (id == LockLayoutConfig.INNER_OUTPUT) {
            val curBri = draftInnerToggles.outputAlpha
            val nextBri = if (enableAod) curBri.coerceAtMost(0.32f) else if (curBri < 0.45f) 1.0f else curBri
            draftInnerToggles = draftInnerToggles.copy(outputAod = enableAod, outputAlpha = nextBri)
        } else {
            val cur = draftLayouts[id] ?: return
            val nextBri = if (enableAod) cur.alpha.coerceAtMost(0.32f) else if (cur.alpha < 0.45f) 1.0f else cur.alpha
            draftLayouts[id] = cur.copy(aodMode = enableAod, alpha = nextBri)
        }
        refreshAllDraftViews()
    }

    private fun setSelectedAccentColor(color: Int, allowToggleOff: Boolean = true) {
        val id = selectedId ?: return
        pushUndoSnapshot()
        HapticHelper.tick(this, studioHud)
        if (id == LockLayoutConfig.INNER_OUTPUT) {
            val nextColor = if (allowToggleOff && draftInnerToggles.outputColor == color && color != Color.WHITE) {
                Color.WHITE
            } else {
                color
            }
            draftInnerToggles = draftInnerToggles.copy(outputColor = nextColor)
        } else {
            val cur = draftLayouts[id] ?: return
            val nextColor = if (allowToggleOff && cur.accentColor == color && color != Color.WHITE) {
                Color.WHITE
            } else {
                color
            }
            draftLayouts[id] = cur.copy(accentColor = nextColor)
        }
        refreshAllDraftViews()
    }

    private fun applySelectedBrightness(alpha: Float) {
        val id = selectedId ?: return
        val clamped = alpha.coerceIn(0.05f, 1.0f)
        val pct = (clamped * 100f).toInt()
        txtBrightnessPct.text = "$pct%"
        if (id == LockLayoutConfig.INNER_OUTPUT) {
            draftInnerToggles = draftInnerToggles.copy(outputAlpha = clamped)
            outputPreviewPill?.alpha = clamped
        } else {
            val cur = draftLayouts[id] ?: return
            draftLayouts[id] = cur.copy(alpha = clamped)
            elementViews[id]?.alpha = clamped
        }
    }

    private fun adjustSelectedWidgetBox(deltaWdp: Int, deltaHdp: Int) {
        val id = selectedId ?: return
        if (!LockLayoutConfig.isResizableWidgetId(id)) return
        val v = elementViews[id] ?: return
        val cur = draftLayouts[id] ?: return
        val d = resources.displayMetrics.density
        val curWdp = if (cur.widthDp > 0) cur.widthDp else ((v.width.takeIf { it > 0 } ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)) / d).toInt()
        val curHdp = if (cur.heightDp > 0) cur.heightDp else ((v.height.takeIf { it > 0 } ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)) / d).toInt()
        val maxWdp = ((resources.displayMetrics.widthPixels - dp(16)) / d).toInt().coerceAtLeast(160)
        val maxHdp = ((resources.displayMetrics.heightPixels * 0.55f) / d).toInt().coerceAtLeast(160)
        val nextWdp = (curWdp + deltaWdp).coerceIn(92, maxWdp)
        val nextHdp = (curHdp + deltaHdp).coerceIn(76, maxHdp)
        draftLayouts[id] = cur.copy(widthDp = nextWdp, heightDp = nextHdp)
        HapticHelper.tick(this, studioHud)

        if (id == LockLayoutConfig.ELEM_WIDGET_1) {
            (v as? FrameLayout)?.let { rebuildWidgetSlotLayout(it, 0) }
        } else if (id == LockLayoutConfig.ELEM_WIDGET_2) {
            (v as? FrameLayout)?.let { rebuildWidgetSlotLayout(it, 1) }
        } else {
            val lp = (v.layoutParams as? FrameLayout.LayoutParams)
                ?: FrameLayout.LayoutParams(dp(nextWdp), dp(nextHdp), Gravity.TOP or Gravity.START)
            lp.width = dp(nextWdp)
            lp.height = dp(nextHdp)
            v.layoutParams = lp
        }
        refreshAllDraftViews()
    }

    private fun cycleSelectedWidgetShape() {
        val id = selectedId ?: return
        val slot = if (id == LockLayoutConfig.ELEM_WIDGET_1) 0 else if (id == LockLayoutConfig.ELEM_WIDGET_2) 1 else return
        val cur = draftLayouts[id] ?: return
        pushUndoSnapshot()
        val nextCfg = if (cur.widthDp > 0 || cur.heightDp > 0) {
            cur.copy(widthDp = 0, heightDp = 0, widgetShape = LockLayoutConfig.SHAPE_AUTO)
        } else {
            cur.copy(widgetShape = (cur.widgetShape + 1) % 4, widthDp = 0, heightDp = 0)
        }
        draftLayouts[id] = nextCfg
        HapticHelper.click(this, studioHud)
        (elementViews[id] as? FrameLayout)?.let { wrapper ->
            rebuildWidgetSlotLayout(wrapper, slot)
        }
        refreshAllDraftViews()
    }

    private fun cycleClockThemeInPreview(delta: Int) {
        pushUndoSnapshot()
        val themes = LockLayoutConfig.clockThemes()
        draftClockTheme = (draftClockTheme + delta).mod(themes.size)
        HapticHelper.tick(this, studioHud)
        lastAppliedTheme = -1
        renderClockPreview()
        refreshContextBar()
    }

    private fun resolvedElementBoxDp(id: String): Pair<Int, Int> {
        val d = resources.displayMetrics.density
        val cfg = draftLayouts[id] ?: LockLayoutConfig.ElementLayout()
        if (cfg.widthDp > 0 && cfg.heightDp > 0) return cfg.widthDp to cfg.heightDp
        val v = elementViews[id]
        val wDp = ((v?.width?.takeIf { it > 0 } ?: v?.layoutParams?.width?.takeIf { it > 0 }
            ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)) / d).toInt()
        val hDp = ((v?.height?.takeIf { it > 0 } ?: v?.layoutParams?.height?.takeIf { it > 0 }
            ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)) / d).toInt()
        return wDp.coerceAtLeast(36) to hDp.coerceAtLeast(36)
    }

    private fun applyWidgetBoxDp(id: String, wDp: Int, hDp: Int, scale: Float) {
        val cur = draftLayouts[id] ?: return
        pushUndoSnapshot()
        draftLayouts[id] = cur.copy(
            widthDp = if (LockLayoutConfig.isResizableWidgetId(id)) wDp else 0,
            heightDp = if (LockLayoutConfig.isResizableWidgetId(id)) hDp else 0,
            scale = scale.coerceIn(0.55f, 1.50f)
        )
        val v = elementViews[id]
        if (id == LockLayoutConfig.ELEM_WIDGET_1) {
            (v as? FrameLayout)?.let { rebuildWidgetSlotLayout(it, 0) }
        } else if (id == LockLayoutConfig.ELEM_WIDGET_2) {
            (v as? FrameLayout)?.let { rebuildWidgetSlotLayout(it, 1) }
        } else if (LockLayoutConfig.isBuiltInBoxWidgetId(id) && v != null) {
            val lp = (v.layoutParams as? FrameLayout.LayoutParams)
                ?: FrameLayout.LayoutParams(dp(wDp), dp(hDp), Gravity.TOP or Gravity.START)
            lp.width = dp(wDp)
            lp.height = dp(hDp)
            v.layoutParams = lp
        }
    }

    private fun openMatchSizeDialog() {
        val id = selectedId ?: return
        if (LockLayoutConfig.isInnerId(id)) return
        val cur = draftLayouts[id] ?: return
        HapticHelper.click(this, studioHud)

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
            text = "MATCH SIZE • ${LockLayoutConfig.displayName(id)}"
            textSize = 12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.48f).toInt()
            )
        }
        val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun addMatchOption(label: String, highlight: Boolean = false, action: () -> Unit) {
            listCol.addView(TextView(this).apply {
                text = label
                textSize = 11f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setTextColor(if (highlight) Color.BLACK else Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(if (highlight) Color.WHITE else 0xFF15151A.toInt())
                    if (!highlight) setStroke(dp(1), 0xFF2A2A32.toInt())
                }
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    HapticHelper.click(this@LockScreenPreviewActivity, it)
                    dialog.dismiss()
                    action()
                    refreshAllDraftViews()
                }
            })
        }

        val quickButtons = listOf(
            LockLayoutConfig.ELEM_TORCH,
            LockLayoutConfig.ELEM_MUTE,
            LockLayoutConfig.ELEM_UNLOCK
        )
        if (id in quickButtons) {
            val pct = (cur.scale * 100).toInt()
            addMatchOption("SYNC TORCH = MUTE ($pct%)", highlight = true) {
                draftLayouts[LockLayoutConfig.ELEM_TORCH]?.let {
                    draftLayouts[LockLayoutConfig.ELEM_TORCH] = it.copy(scale = cur.scale)
                }
                draftLayouts[LockLayoutConfig.ELEM_MUTE]?.let {
                    draftLayouts[LockLayoutConfig.ELEM_MUTE] = it.copy(scale = cur.scale)
                }
            }
            addMatchOption("SYNC TORCH + MUTE + UNLOCK ($pct%)") {
                quickButtons.forEach { qid ->
                    draftLayouts[qid]?.let { draftLayouts[qid] = it.copy(scale = cur.scale) }
                }
            }
            quickButtons.filter { it != id }.forEach { otherId ->
                val other = draftLayouts[otherId] ?: return@forEach
                val oPct = (other.scale * 100).toInt()
                addMatchOption("COPY SIZE FROM ${LockLayoutConfig.displayName(otherId)} ($oPct%)") {
                    draftLayouts[id] = cur.copy(scale = other.scale)
                }
            }
            addMatchOption("RESET SIZE TO 100%") {
                draftLayouts[id] = cur.copy(scale = 1.0f)
            }
        } else if (LockLayoutConfig.isResizableWidgetId(id)) {
            val (curW, curH) = resolvedElementBoxDp(id)
            val pct = (cur.scale * 100).toInt()
            addMatchOption("APPLY ${curW}×${curH} (${pct}%) TO ALL WIDGETS", highlight = true) {
                LockLayoutConfig.ALL_ELEMENTS
                    .filter { LockLayoutConfig.isResizableWidgetId(it) && draftLayouts[it]?.enabled == true }
                    .forEach { targetId ->
                        applyWidgetBoxDp(targetId, curW, curH, cur.scale)
                    }
            }
            addMatchOption("MAKE SQUARE (${curW} × ${curW})") {
                applyWidgetBoxDp(id, curW, curW, cur.scale)
            }
            addMatchOption("STANDARD SQUARE (${LockLayoutConfig.STANDARD_WIDGET_DP} × ${LockLayoutConfig.STANDARD_WIDGET_DP})") {
                applyWidgetBoxDp(id, LockLayoutConfig.STANDARD_WIDGET_DP, LockLayoutConfig.STANDARD_WIDGET_DP, 1.0f)
            }
            LockLayoutConfig.ALL_ELEMENTS
                .filter { it != id && LockLayoutConfig.isResizableWidgetId(it) && draftLayouts[it]?.enabled == true }
                .forEach { otherId ->
                    val otherCfg = draftLayouts[otherId] ?: return@forEach
                    val (ow, oh) = resolvedElementBoxDp(otherId)
                    val oPct = (otherCfg.scale * 100).toInt()
                    addMatchOption("MATCH ${LockLayoutConfig.displayName(otherId)} (${ow}×${oh} • ${oPct}%)") {
                        applyWidgetBoxDp(id, ow, oh, otherCfg.scale)
                    }
                }
        } else {
            addMatchOption("MATCH ALL ACTIVE WIDGETS TO STANDARD SIZE", highlight = true) {
                LockLayoutConfig.ALL_ELEMENTS
                    .filter { LockLayoutConfig.isResizableWidgetId(it) && draftLayouts[it]?.enabled == true }
                    .forEach { targetId ->
                        applyWidgetBoxDp(targetId, LockLayoutConfig.STANDARD_WIDGET_DP, LockLayoutConfig.STANDARD_WIDGET_DP, 1.0f)
                    }
            }
            addMatchOption("RESET THIS ITEM SIZE (100%)") {
                draftLayouts[id] = cur.copy(scale = 1.0f)
            }
        }

        scroll.addView(listCol)
        card.addView(scroll)
        card.addView(TextView(this).apply {
            text = "CLOSE"
            textSize = 11f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.10f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF1A1A20.toInt())
                setStroke(dp(1), 0xFF34343C.toInt())
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener { dialog.dismiss() }
        })

        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.90f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun adjustSelectedScale(delta: Float) {
        val id = selectedId ?: return
        val cur = draftLayouts[id] ?: return
        pushUndoSnapshot()
        val nextScale = (cur.scale + delta).coerceIn(0.60f, 1.45f)
        draftLayouts[id] = cur.copy(scale = nextScale)
        HapticHelper.tick(this, studioHud)
        elementViews[id]?.apply {
            scaleX = nextScale
            scaleY = nextScale
        }
        refreshContextBar()
    }

    private fun centerSelectedHorizontally() {
        val id = selectedId ?: return
        val v = elementViews[id] ?: return
        val cur = draftLayouts[id] ?: return
        pushUndoSnapshot()
        val pw = previewCanvas.width
        val vw = v.width
        if (pw <= 0 || vw <= 0) return

        val padH = dp(8)
        val minLeft = padH
        val maxLeft = (pw - padH - vw).coerceAtLeast(minLeft)
        val targetLeft = ((pw - vw) / 2f).toInt().coerceIn(minLeft, maxLeft)
        val availW = (maxLeft - minLeft).coerceAtLeast(1)
        val fx = ((targetLeft - minLeft).toFloat() / availW.toFloat()).coerceIn(0f, 1f)

        val padTop = dp(10)
        val padBot = dp(8)
        val minTop = padTop
        val maxTop = (previewCanvas.height - padBot - v.height).coerceAtLeast(minTop)
        val curTop = v.top.coerceIn(minTop, maxTop)
        val availH = (maxTop - minTop).coerceAtLeast(1)
        val fy = if (cur.hasCustomPos) cur.fracY else ((curTop - minTop).toFloat() / availH.toFloat()).coerceIn(0f, 1f)

        draftLayouts[id] = cur.copy(hasCustomPos = true, fracX = fx, fracY = fy)
        val lp = (v.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = targetLeft
        lp.topMargin = curTop
        lp.rightMargin = 0
        lp.bottomMargin = 0
        lp.marginStart = targetLeft
        lp.marginEnd = 0
        v.layoutParams = lp
        HapticHelper.click(this, v)
    }

    private fun removeSelectedElement() {
        val id = selectedId ?: return
        pushUndoSnapshot()
        HapticHelper.click(this, studioHud)
        if (id == LockLayoutConfig.INNER_OUTPUT) {
            draftInnerToggles = draftInnerToggles.copy(showOutputPill = !draftInnerToggles.showOutputPill)
            refreshAllDraftViews()
            return
        }
        val cur = draftLayouts[id] ?: return
        draftLayouts[id] = cur.copy(enabled = false)
        if (id == LockLayoutConfig.ELEM_WIDGET_1) LockWidgetHost.clearSlot(this, 0)
        if (id == LockLayoutConfig.ELEM_WIDGET_2) LockWidgetHost.clearSlot(this, 1)
        refreshAllDraftViews()
        selectedId = LockLayoutConfig.ALL_ELEMENTS.firstOrNull { draftLayouts[it]?.enabled == true }
        refreshContextBar()
        refreshSelectionBorders()
    }

    private fun pushUndoSnapshot() {
        val copy = linkedMapOf<String, LockLayoutConfig.ElementLayout>()
        draftLayouts.forEach { (k, v) -> copy[k] = v }
        undoStack.addLast(
            StudioSnapshot(
                layouts = copy,
                innerToggles = draftInnerToggles,
                clockTheme = draftClockTheme,
                selectedId = selectedId
            )
        )
        if (undoStack.size > 30) {
            undoStack.removeFirst()
        }
        updateUndoButtonState()
    }

    private fun updateUndoButtonState() {
        if (!::btnUndoHud.isInitialized) return
        val canUndo = undoStack.isNotEmpty()
        btnUndoHud.isEnabled = canUndo
        btnUndoHud.isClickable = canUndo
        btnUndoHud.alpha = if (canUndo) 1.0f else 0.30f
    }

    private fun restoreDefaultLayoutParams(id: String) {
        val v = elementViews[id] ?: return
        val defLp = defaultLayoutParams[id] ?: return
        v.layoutParams = FrameLayout.LayoutParams(defLp.width, defLp.height, defLp.gravity).apply {
            leftMargin = defLp.leftMargin
            topMargin = defLp.topMargin
            rightMargin = defLp.rightMargin
            bottomMargin = defLp.bottomMargin
            marginStart = defLp.marginStart
            marginEnd = defLp.marginEnd
        }
        if (id == LockLayoutConfig.ELEM_WIDGET_1) {
            (v as? FrameLayout)?.let { rebuildWidgetSlotLayout(it, 0) }
        } else if (id == LockLayoutConfig.ELEM_WIDGET_2) {
            (v as? FrameLayout)?.let { rebuildWidgetSlotLayout(it, 1) }
        }
    }

    private fun performUndo() {
        val snap = undoStack.removeLastOrNull() ?: return
        draftLayouts.clear()
        draftLayouts.putAll(snap.layouts)
        draftInnerToggles = snap.innerToggles
        draftClockTheme = snap.clockTheme
        selectedId = snap.selectedId
        lastAppliedTheme = -1
        lastClockKey = ""
        LockLayoutConfig.ALL_ELEMENTS.forEach { id ->
            val cfg = draftLayouts[id] ?: LockLayoutConfig.defaultElementLayout(id)
            if (!cfg.hasCustomPos) {
                restoreDefaultLayoutParams(id)
            } else if (id == LockLayoutConfig.ELEM_WIDGET_1) {
                (elementViews[id] as? FrameLayout)?.let { rebuildWidgetSlotLayout(it, 0) }
            } else if (id == LockLayoutConfig.ELEM_WIDGET_2) {
                (elementViews[id] as? FrameLayout)?.let { rebuildWidgetSlotLayout(it, 1) }
            }
        }
        refreshAllDraftViews()
        refreshContextBar()
        refreshSelectionBorders()
        updateUndoButtonState()
    }

    private fun resetDraftToDefault() {
        pushUndoSnapshot()
        val targetId = selectedId
        if (targetId != null) {
            // Reset ONLY the selected button/widget/element, not the whole layout
            if (targetId == LockLayoutConfig.INNER_OUTPUT) {
                draftInnerToggles = draftInnerToggles.copy(
                    showOutputPill = true,
                    outputAlpha = 1.0f,
                    outputAod = false,
                    outputColor = Color.WHITE
                )
            } else {
                draftLayouts[targetId] = LockLayoutConfig.defaultElementLayout(targetId)
                if (targetId == LockLayoutConfig.ELEM_CLOCK) {
                    draftClockTheme = 0
                    lastAppliedTheme = -1
                    lastClockKey = ""
                }
                restoreDefaultLayoutParams(targetId)
            }
            refreshAllDraftViews()
            refreshContextBar()
            refreshSelectionBorders()
            android.widget.Toast.makeText(
                this,
                "Reset ${LockLayoutConfig.displayName(targetId)} (tap UNDO to revert)",
                android.widget.Toast.LENGTH_SHORT
            ).show()
            return
        }

        // No item selected (blank space): reset everything, keeping Undo available
        draftClockTheme = 0
        draftInnerToggles = LockLayoutConfig.CardInnerToggles()
        lastAppliedTheme = -1
        lastClockKey = ""
        LockLayoutConfig.ALL_ELEMENTS.forEach { id ->
            draftLayouts[id] = LockLayoutConfig.defaultElementLayout(id)
            restoreDefaultLayoutParams(id)
        }
        refreshAllDraftViews()
        refreshContextBar()
        refreshSelectionBorders()
        android.widget.Toast.makeText(
            this,
            "Reset everything (tap UNDO to revert)",
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    private fun saveAndExit() {
        LockLayoutConfig.ALL_ELEMENTS.forEach { id ->
            val cfg = draftLayouts[id] ?: LockLayoutConfig.ElementLayout()
            LockLayoutConfig.saveElement(this, id, cfg)
        }
        LockLayoutConfig.saveCardInnerToggles(this, draftInnerToggles)
        WidgetState.setClockTheme(this, draftClockTheme)
        finish()
    }

    private fun renderClockPreview() {
        val now = Date()
        val clockAccent = draftLayouts[LockLayoutConfig.ELEM_CLOCK]?.accentColor ?: Color.WHITE
        val (k, t) = LockLayoutConfig.renderClockViews(
            context = this,
            themeIndex = draftClockTheme,
            now = now,
            lastKey = lastClockKey,
            lastAppliedTheme = lastAppliedTheme,
            imgDateDots = imgClockDateDots,
            txtDate = txtClockDate,
            imgTimeDots = imgClockTimeDots,
            txtTime = txtClockTime,
            accentColor = clockAccent
        )
        lastClockKey = k
        lastAppliedTheme = t

        val miniCfg = draftLayouts[LockLayoutConfig.ELEM_MINI_CLOCK]
        miniClockWidget?.let {
            NothingWidgetsFactory.updateMiniClockWidget(
                it, now, miniCfg?.aodMode == true, accentColor = miniCfg?.accentColor ?: Color.WHITE
            )
        }
        val calCfg = draftLayouts[LockLayoutConfig.ELEM_WIDGET_CALENDAR]
        calendarWidget?.let {
            NothingWidgetsFactory.updateCalendarWidget(
                it, now, calCfg?.aodMode == true, accentColor = calCfg?.accentColor ?: Color.WHITE
            )
        }
        val monthCalCfg = draftLayouts[LockLayoutConfig.ELEM_WIDGET_MONTH_CALENDAR]
        monthCalendarWidget?.let {
            NothingWidgetsFactory.updateMonthCalendarWidget(
                it, now, monthCalCfg?.aodMode == true, accentColor = monthCalCfg?.accentColor ?: Color.WHITE
            )
        }
        val stCfg = draftLayouts[LockLayoutConfig.ELEM_WIDGET_SCREENTIME]
        screenTimeWidget?.let {
            NothingWidgetsFactory.updateScreenTimeWidget(
                this, it, stCfg?.aodMode == true, accentColor = stCfg?.accentColor ?: Color.WHITE
            )
        }
        val dayProgCfg = draftLayouts[LockLayoutConfig.ELEM_WIDGET_DAY_PROGRESS]
        dayProgressWidget?.let {
            NothingWidgetsFactory.updateDayProgressWidget(
                it, now, dayProgCfg?.aodMode == true, accentColor = dayProgCfg?.accentColor ?: Color.WHITE
            )
        }
        val batRingCfg = draftLayouts[LockLayoutConfig.ELEM_WIDGET_BATTERY_RING]
        batteryRingWidget?.let {
            NothingWidgetsFactory.updateBatteryRingWidget(
                this, it, batRingCfg?.aodMode == true, accentColor = batRingCfg?.accentColor ?: Color.WHITE
            )
        }
        val compassCfg = draftLayouts[LockLayoutConfig.ELEM_WIDGET_COMPASS]
        compassWidget?.let {
            it.aodMode = compassCfg?.aodMode == true
            it.accentColor = compassCfg?.accentColor ?: Color.WHITE
            it.invalidate()
        }
        val flappyCfg = draftLayouts[LockLayoutConfig.ELEM_WIDGET_FLAPPY]
        flappyWidget?.let {
            it.aodMode = flappyCfg?.aodMode == true
            it.accentColor = flappyCfg?.accentColor ?: Color.WHITE
            it.invalidate()
        }
        val snakeCfg = draftLayouts[LockLayoutConfig.ELEM_WIDGET_SNAKE]
        snakeWidget?.let {
            it.aodMode = snakeCfg?.aodMode == true
            it.accentColor = snakeCfg?.accentColor ?: Color.WHITE
            it.invalidate()
        }
    }

    private fun refreshAllDraftViews() {
        renderClockPreview()
        val cardCfg = draftLayouts[LockLayoutConfig.ELEM_CARD] ?: LockLayoutConfig.ElementLayout()
        cardPreviewContainer?.background = if (cardCfg.aodMode) {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Color.BLACK)
                setStroke(
                    dp(1),
                    if (cardCfg.accentColor != Color.WHITE) cardCfg.accentColor else 0x36FFFFFF
                )
            }
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(0xFF141414.toInt())
                if (cardCfg.accentColor != Color.WHITE) {
                    setStroke(dp(1), cardCfg.accentColor)
                }
            }
        }
        cardBackdropImg?.visibility = if (cardCfg.aodMode) View.GONE else View.VISIBLE
        cardAlbumImg?.alpha = if (cardCfg.aodMode) 0.45f else 1f

        val timerCfg = draftLayouts[LockLayoutConfig.ELEM_TIMER] ?: LockLayoutConfig.ElementLayout()
        timerPreviewBtn?.background = if (timerCfg.aodMode) {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.BLACK)
                setStroke(dp(1), if (timerCfg.accentColor != Color.WHITE) timerCfg.accentColor else 0x44FFFFFF)
            }
        } else if (timerCfg.accentColor != Color.WHITE) {
            pillDrawable(timerCfg.accentColor)
        } else {
            pillDrawable(0x33FFFFFF)
        }
        (timerPreviewBtn?.getChildAt(0) as? ImageView)?.setColorFilter(
            if (!timerCfg.aodMode && timerCfg.accentColor != Color.WHITE) {
                LockLayoutConfig.contrastIconColor(timerCfg.accentColor)
            } else {
                timerCfg.accentColor
            }
        )

        val ecoCfg = draftLayouts[LockLayoutConfig.ELEM_ECO] ?: LockLayoutConfig.ElementLayout()
        ecoPreviewBtn?.background = if (ecoCfg.aodMode) {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.BLACK)
                setStroke(dp(1), if (ecoCfg.accentColor != Color.WHITE) ecoCfg.accentColor else 0x44FFFFFF)
            }
        } else if (ecoCfg.accentColor != Color.WHITE) {
            pillDrawable(ecoCfg.accentColor)
        } else {
            pillDrawable(0x2EFFFFFF)
        }
        (ecoPreviewBtn?.getChildAt(0) as? ImageView)?.setColorFilter(
            if (!ecoCfg.aodMode && ecoCfg.accentColor != Color.WHITE) {
                LockLayoutConfig.contrastIconColor(ecoCfg.accentColor)
            } else {
                ecoCfg.accentColor
            }
        )

        outputPreviewPill?.visibility = if (draftInnerToggles.showOutputPill) View.VISIBLE else View.GONE
        outputPreviewPill?.alpha = draftInnerToggles.outputAlpha
        outputPreviewPill?.background = if (draftInnerToggles.outputAod) {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(Color.BLACK)
                setStroke(dp(1), if (draftInnerToggles.outputColor != Color.WHITE) draftInnerToggles.outputColor else 0x44FFFFFF)
            }
        } else {
            pillDrawable(0x33FFFFFF)
        }
        outputPreviewPill?.setTextColor(draftInnerToggles.outputColor)

        val torchCfg = draftLayouts[LockLayoutConfig.ELEM_TORCH] ?: LockLayoutConfig.ElementLayout()
        val torchColor = torchCfg.accentColor
        torchPreviewRef?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (torchCfg.aodMode) Color.BLACK else if (torchColor != Color.WHITE) torchColor else 0xFF16161B.toInt())
            setStroke(dp(1), if (torchColor != Color.WHITE) torchColor else if (torchCfg.aodMode) 0x48FFFFFF else 0x33FFFFFF)
        }
        (torchPreviewRef?.getChildAt(0) as? ImageView)?.setColorFilter(
            if (!torchCfg.aodMode && torchColor != Color.WHITE) LockLayoutConfig.contrastIconColor(torchColor) else torchColor
        )

        val muteCfg = draftLayouts[LockLayoutConfig.ELEM_MUTE] ?: LockLayoutConfig.ElementLayout()
        val muteColor = muteCfg.accentColor
        mutePreviewRef?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (muteCfg.aodMode) Color.BLACK else if (muteColor != Color.WHITE) muteColor else 0xFF16161B.toInt())
            setStroke(dp(1), if (muteColor != Color.WHITE) muteColor else if (muteCfg.aodMode) 0x48FFFFFF else 0x33FFFFFF)
        }
        (mutePreviewRef?.getChildAt(0) as? ImageView)?.setColorFilter(
            if (!muteCfg.aodMode && muteColor != Color.WHITE) LockLayoutConfig.contrastIconColor(muteColor) else muteColor
        )

        val stayColor = draftLayouts[LockLayoutConfig.ELEM_STAY_ON]?.accentColor ?: Color.WHITE
        stayOnBtnRef?.setTextColor(if (stayColor != Color.WHITE) stayColor else 0xFF787880.toInt())

        val landLyricsCfg = draftLayouts[LockLayoutConfig.ELEM_LANDSCAPE_LYRICS] ?: LockLayoutConfig.ElementLayout()
        landscapeLyricsPreviewRef?.apply {
            setTextColor(landLyricsCfg.accentColor)
            alpha = landLyricsCfg.alpha.coerceIn(0.05f, 1f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(if (landLyricsCfg.aodMode) Color.BLACK else 0xFF16161B.toInt())
                setStroke(dp(1), if (landLyricsCfg.accentColor != Color.WHITE) landLyricsCfg.accentColor else 0x44FFFFFF)
            }
        }

        val batColor = draftLayouts[LockLayoutConfig.ELEM_BATTERY]?.accentColor ?: Color.WHITE
        batteryViewRef?.setTextColor(if (batColor != Color.WHITE) batColor else 0xFFA4A4AC.toInt())

        val unlockColor = draftLayouts[LockLayoutConfig.ELEM_UNLOCK]?.accentColor ?: Color.WHITE
        unlockViewRef?.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(115, Color.red(unlockColor), Color.green(unlockColor), Color.blue(unlockColor)),
                Color.argb(36, Color.red(unlockColor), Color.green(unlockColor), Color.blue(unlockColor)),
                0x00000000
            )
        ).apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dp(26).toFloat()
        }

        previewCanvas.post {
            val pw = previewCanvas.width
            val ph = previewCanvas.height
            LockLayoutConfig.ALL_ELEMENTS.forEach { id ->
                val v = elementViews[id] ?: return@forEach
                val cfg = draftLayouts[id] ?: LockLayoutConfig.ElementLayout()
                if (LockLayoutConfig.isBuiltInBoxWidgetId(id) &&
                    cfg.widthDp > 0 && cfg.heightDp > 0
                ) {
                    val lp = v.layoutParams as? FrameLayout.LayoutParams
                    if (lp != null && (lp.width != dp(cfg.widthDp) || lp.height != dp(cfg.heightDp))) {
                        lp.width = dp(cfg.widthDp)
                        lp.height = dp(cfg.heightDp)
                        v.layoutParams = lp
                    }
                }
                val shouldShow = if (id == LockLayoutConfig.ELEM_LANDSCAPE_LYRICS) {
                    cfg.enabled && (selectedId == LockLayoutConfig.ELEM_LANDSCAPE_LYRICS || isPreviewHorizontal)
                } else {
                    cfg.enabled
                }
                v.visibility = if (shouldShow) View.VISIBLE else View.GONE
                LockLayoutConfig.applyElementPositionAndScale(
                    view = v,
                    cfg = cfg,
                    parentW = pw,
                    parentH = ph,
                    padH = dp(8),
                    padTop = dp(10),
                    padBottom = dp(8)
                )
            }
            val cardV = cardPreviewContainer
            if (cardV != null && cardV.width > 0) {
                val ecoDraft = draftLayouts[LockLayoutConfig.ELEM_ECO] ?: LockLayoutConfig.ElementLayout()
                if (!ecoDraft.hasCustomPos) {
                    ecoPreviewBtn?.let { eb ->
                        val lp = (eb.layoutParams as? FrameLayout.LayoutParams) ?: FrameLayout.LayoutParams(dp(40), dp(30))
                        lp.gravity = Gravity.TOP or Gravity.START
                        lp.leftMargin = (cardV.right - dp(14) - dp(40)).coerceAtLeast(0)
                        lp.topMargin = (cardV.top + dp(12)).coerceAtLeast(0)
                        lp.marginStart = lp.leftMargin
                        eb.layoutParams = lp
                    }
                }
                val timerDraft = draftLayouts[LockLayoutConfig.ELEM_TIMER] ?: LockLayoutConfig.ElementLayout()
                if (!timerDraft.hasCustomPos) {
                    timerPreviewBtn?.let { tb ->
                        val lp = (tb.layoutParams as? FrameLayout.LayoutParams) ?: FrameLayout.LayoutParams(dp(40), dp(30))
                        lp.gravity = Gravity.TOP or Gravity.START
                        lp.leftMargin = (cardV.right - dp(14) - dp(40) - dp(8) - dp(40)).coerceAtLeast(0)
                        lp.topMargin = (cardV.top + dp(12)).coerceAtLeast(0)
                        lp.marginStart = lp.leftMargin
                        tb.layoutParams = lp
                    }
                }
            }
            dockHudForSelectedElement(selectedId)
            refreshSelectionBorders()
            refreshContextBar()
        }
    }

    private fun openItemsChecklistDialog() {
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
            text = "LOCK SCREEN ITEMS & BRIGHTNESS"
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.52f).toInt()
            ).apply { bottomMargin = dp(14) }
        }
        val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun addItemRow(
            title: String,
            checked: Boolean,
            briPct: Int,
            extraBtnLabel: String? = null,
            onExtraBtn: (() -> Unit)? = null,
            onToggle: () -> Unit,
            onEdit: () -> Unit
        ) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(if (checked) 0xFF15151A.toInt() else 0xFF0E0E12.toInt())
                    setStroke(dp(1), if (checked) 0x66FFFFFF else 0xFF26262E.toInt())
                }
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            row.addView(TextView(this).apply {
                text = if (checked) "[ON]  $title\n       BRI $briPct%" else "[OFF] $title"
                textSize = 11f
                typeface = Typeface.create(Typeface.MONOSPACE, if (checked) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (checked) Color.WHITE else 0xFF8A8A94.toInt())
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    HapticHelper.tick(this@LockScreenPreviewActivity, it)
                    dialog.dismiss()
                    onToggle()
                }
            })
            if (extraBtnLabel != null && onExtraBtn != null) {
                row.addView(hudChip(extraBtnLabel, filledWhite = false) {
                    HapticHelper.tick(this@LockScreenPreviewActivity, it)
                    dialog.dismiss()
                    onExtraBtn()
                })
            }
            row.addView(hudChip("DIM/EDIT", filledWhite = checked) {
                HapticHelper.tick(this@LockScreenPreviewActivity, it)
                dialog.dismiss()
                onEdit()
            })
            listCol.addView(row)
        }

        val themes = LockLayoutConfig.clockThemes()
        val curThemeName = themes[draftClockTheme.mod(themes.size)].name.uppercase()
        LockLayoutConfig.ALL_ELEMENTS.forEach { id ->
            val cur = draftLayouts[id] ?: LockLayoutConfig.ElementLayout()
            val modeText = if (cur.aodMode) " • AOD" else ""
            val label = if (id == LockLayoutConfig.ELEM_CLOCK) {
                "${LockLayoutConfig.displayName(id)} ($curThemeName)$modeText"
            } else {
                "${LockLayoutConfig.displayName(id)}$modeText"
            }
            val extraLabel = when {
                id == LockLayoutConfig.ELEM_CLOCK -> "STYLE"
                id == LockLayoutConfig.ELEM_WIDGET_SCREENTIME && !NothingWidgetsFactory.hasUsageStatsPermission(this) -> "ALLOW"
                else -> null
            }
            val extraAction: (() -> Unit)? = when {
                id == LockLayoutConfig.ELEM_CLOCK -> { { openClockStylePickerDialog() } }
                id == LockLayoutConfig.ELEM_WIDGET_SCREENTIME && !NothingWidgetsFactory.hasUsageStatsPermission(this) -> {
                    {
                        runCatching {
                            startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
                        }
                    }
                }
                else -> null
            }

            addItemRow(
                title = label,
                checked = cur.enabled,
                briPct = (cur.alpha * 100).toInt(),
                extraBtnLabel = extraLabel,
                onExtraBtn = extraAction,
                onToggle = {
                    pushUndoSnapshot()
                    val latest = draftLayouts[id] ?: cur
                    val next = !latest.enabled
                    draftLayouts[id] = latest.copy(enabled = next)
                    if (next) selectElement(id)
                    refreshAllDraftViews()
                },
                onEdit = {
                    val latest = draftLayouts[id] ?: cur
                    if (!latest.enabled) {
                        pushUndoSnapshot()
                        draftLayouts[id] = latest.copy(enabled = true)
                    }
                    selectElement(id)
                    refreshAllDraftViews()
                }
            )
        }

        addItemRow(
            title = LockLayoutConfig.displayName(LockLayoutConfig.INNER_OUTPUT),
            checked = draftInnerToggles.showOutputPill,
            briPct = (draftInnerToggles.outputAlpha * 100).toInt(),
            onToggle = {
                pushUndoSnapshot()
                draftInnerToggles = draftInnerToggles.copy(showOutputPill = !draftInnerToggles.showOutputPill)
                refreshAllDraftViews()
            },
            onEdit = {
                draftInnerToggles = draftInnerToggles.copy(showOutputPill = true)
                selectElement(LockLayoutConfig.INNER_OUTPUT)
                refreshAllDraftViews()
            }
        )

        scroll.addView(listCol)
        card.addView(scroll)
        card.addView(TextView(this).apply {
            text = "DONE"
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = pillDrawable(Color.WHITE)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            setOnClickListener {
                HapticHelper.click(this@LockScreenPreviewActivity, it)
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

    private fun openClockStylePickerDialog() {
        val themes = LockLayoutConfig.clockThemes()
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
            text = "SELECT CLOCK STYLE"
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        })
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.48f).toInt()
            )
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        themes.forEachIndexed { idx, spec ->
            val selected = idx == draftClockTheme.mod(themes.size)
            col.addView(TextView(this).apply {
                text = "${if (selected) "● " else "○ "}${idx + 1}. ${spec.name.uppercase()}"
                textSize = 12f
                typeface = Typeface.create(Typeface.MONOSPACE, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (selected) Color.BLACK else Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(if (selected) Color.WHITE else 0xFF141418.toInt())
                    if (!selected) setStroke(dp(1), 0xFF282830.toInt())
                }
                setPadding(dp(12), dp(11), dp(12), dp(11))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    HapticHelper.tick(this@LockScreenPreviewActivity, it)
                    draftClockTheme = idx
                    val curClock = draftLayouts[LockLayoutConfig.ELEM_CLOCK] ?: LockLayoutConfig.ElementLayout()
                    draftLayouts[LockLayoutConfig.ELEM_CLOCK] = curClock.copy(enabled = true)
                    lastAppliedTheme = -1
                    dialog.dismiss()
                    selectElement(LockLayoutConfig.ELEM_CLOCK)
                    refreshAllDraftViews()
                }
            })
        }
        scroll.addView(col)
        card.addView(scroll)
        dialog.setContentView(card)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout((resources.displayMetrics.widthPixels * 0.86f).toInt(), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun openWidgetPickerForPreviewSlot(slot: Int) {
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
            text = "PICK WIDGET FOR SLOT ${slot + 1}"
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        })

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.45f).toInt()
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
            entries.forEach { entry ->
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
                        HapticHelper.click(this@LockScreenPreviewActivity, it)
                        dialog.dismiss()
                        bindPreviewSlotProvider(slot, entry.info)
                    }
                }
                val icon = ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(10) }
                }
                val densityDpi = resources.displayMetrics.densityDpi
                val pInfo = entry.info
                val pkg = pInfo.provider.packageName
                kotlin.concurrent.thread {
                    val dr = runCatching { pInfo.loadIcon(applicationContext, densityDpi) }.getOrNull()
                        ?: runCatching { packageManager.getApplicationIcon(pkg) }.getOrNull()
                    if (dr != null) {
                        icon.post { icon.setImageDrawable(dr) }
                    }
                }
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                col.addView(TextView(this).apply {
                    text = entry.label
                    textSize = 12f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                col.addView(TextView(this).apply {
                    text = "${entry.appName.uppercase()} • ${entry.info.minWidth}x${entry.info.minHeight}dp"
                    textSize = 10f
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                    setTextColor(0xFF8C8C94.toInt())
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                row.addView(icon)
                row.addView(col)
                listCol.addView(row)
            }
        }

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(TextView(this).apply {
            text = "SYSTEM PICKER"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(0xFFD0D0D8.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF141418.toInt())
                setStroke(dp(1), 0xFF32323A.toInt())
            }
            setPadding(dp(8), dp(11), dp(8), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f).apply { marginEnd = dp(8) }
            setOnClickListener {
                HapticHelper.click(this@LockScreenPreviewActivity, it)
                dialog.dismiss()
                val host = widgetHost ?: return@setOnClickListener
                val wid = host.allocateAppWidgetId()
                pendingSlot = slot
                pendingWidgetId = wid
                pendingProvider = null
                systemPickLauncher.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_PICK).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid)
                })
            }
        })
        btnRow.addView(TextView(this).apply {
            text = "CLOSE"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = pillDrawable(Color.WHITE)
            setPadding(dp(8), dp(11), dp(8), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                HapticHelper.tick(this@LockScreenPreviewActivity, it)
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

    private fun bindPreviewSlotProvider(slot: Int, info: AppWidgetProviderInfo) {
        val host = widgetHost ?: return
        val awm = AppWidgetManager.getInstance(this)
        val wid = host.allocateAppWidgetId()
        pendingSlot = slot
        pendingWidgetId = wid
        pendingProvider = info
        val allowed = runCatching {
            awm.bindAppWidgetIdIfAllowed(wid, info.profile, info.provider, null)
        }.getOrElse {
            runCatching { awm.bindAppWidgetIdIfAllowed(wid, info.provider) }.getOrDefault(false)
        }
        if (allowed) {
            proceedAfterBind(slot, wid, info)
        } else {
            bindWidgetLauncher.launch(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
            })
        }
    }

    private fun proceedAfterBind(slot: Int, widgetId: Int, info: AppWidgetProviderInfo?) {
        val cfg = info?.configure
        if (cfg != null) {
            runCatching {
                widgetHost?.startAppWidgetConfigureActivityForResult(
                    this,
                    widgetId,
                    0,
                    REQ_CONFIG_PREVIEW_WIDGET,
                    null
                )
            }.onFailure {
                commitSlotWidgetInPreview(slot, widgetId)
                resetPendingBind()
            }
        } else {
            commitSlotWidgetInPreview(slot, widgetId)
            resetPendingBind()
        }
    }

    private fun commitSlotWidgetInPreview(slot: Int, widgetId: Int) {
        LockWidgetHost.setSlotWidgetId(this, slot, widgetId)
        val id = if (slot == 0) LockLayoutConfig.ELEM_WIDGET_1 else LockLayoutConfig.ELEM_WIDGET_2
        val cur = draftLayouts[id] ?: LockLayoutConfig.ElementLayout()
        draftLayouts[id] = cur.copy(enabled = true)
        (elementViews[id] as? FrameLayout)?.let { wrapper ->
            rebuildWidgetSlotLayout(wrapper, slot)
        }
        selectElement(id)
        refreshAllDraftViews()
    }

    private fun resetPendingBind() {
        pendingSlot = -1
        pendingWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        pendingProvider = null
    }

    private fun pillDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(color)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_CONFIG_PREVIEW_WIDGET = 7204
    }
}
