package com.personal.nothingmusicwidget

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Dialog
import android.app.KeyguardManager
import android.app.PendingIntent
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs

class LockScreenPlayerActivity : AppCompatActivity() {

    private data class LyricLine(val timeMs: Long, val text: String)

    private val handler = Handler(Looper.getMainLooper())
    private var imgCardBackdrop: ImageView? = null
    private var cardContainer: FrameLayout? = null
    private var clockBox: LinearLayout? = null
    private var miniClockBox: FrameLayout? = null
    private var calendarWidgetBox: FrameLayout? = null
    private var monthCalendarWidgetBox: FrameLayout? = null
    private var screenTimeWidgetBox: FrameLayout? = null
    private var dayProgressWidgetBox: FrameLayout? = null
    private var batteryRingWidgetBox: FrameLayout? = null
    private var compassWidgetBox: NothingCompassWidgetView? = null
    private var flappyWidgetBox: FlappyDotWidgetView? = null
    private var snakeWidgetBox: SnakeDotWidgetView? = null
    private var imgClockDateDots: ImageView? = null
    private var imgClockTimeDots: ImageView? = null
    private var txtClockDate: TextView? = null
    private var txtClockTime: TextView? = null
    private var txtClockThemeHint: TextView? = null
    private var lastClockKey: String = ""
    private var normalContainer: LinearLayout? = null
    private var lyricContainer: ScrollView? = null
    private var lyricLinesLayout: LinearLayout? = null
    private val lyricLineViews = mutableListOf<TextView>()
    private lateinit var txtLyrics: TextView

    private var isClockThemeEdit = false
    private var lastAppliedClockTheme = -1
    private val clockThemeAutoHideRunnable = Runnable { exitClockThemeEdit() }

    private lateinit var imgAlbum: ImageView
    private var txtSong: TextView? = null
    private var txtArtist: TextView? = null
    private var btnPlayPause: ImageView? = null
    private var seekBar: SeekBar? = null
    private var txtTimeCur: TextView? = null
    private var txtTimeTotal: TextView? = null
    private var txtOutputPill: TextView? = null

    private var btnTimerToggle: FrameLayout? = null
    private var imgTimerCenter: ImageView? = null
    private var btnPowerSaver: FrameLayout? = null
    private var imgPowerSaver: ImageView? = null
    private var lastAppliedEcoBrightness: Boolean? = null
    private var lastAppliedEcoAnim: Boolean? = null
    private var lastAppliedCardVisualKey: String = ""
    private var lastTimeCurStr: String = ""
    private var lastTimeTotalStr: String = ""
    private var lastSeekBarProgress: Int = -1
    private var lastBatteryText: String = ""
    private var isAlwaysOnAwake: Boolean = false
    private var lightSensorManager: SensorManager? = null
    private var isLightSensorListening: Boolean = false
    private var lastAutoLuxBrightness: Float = -1f
    private val lightSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_LIGHT) return
            if (!isAlwaysOn || isAlwaysOnAwake) return
            if (WidgetState.getStayOnBrightnessMode(this@LockScreenPlayerActivity) != WidgetState.STAY_ON_BRIGHTNESS_AUTO_SENSOR) return
            val lux = event.values[0].coerceAtLeast(0f)
            val mapped = when {
                lux <= 2f -> 0.012f
                lux <= 30f -> 0.03f + ((lux - 2f) / 28f) * 0.09f
                lux <= 300f -> 0.12f + ((lux - 30f) / 270f) * 0.28f
                else -> (0.40f + ((lux - 300f) / 1200f) * 0.35f).coerceAtMost(0.78f)
            }
            if (kotlin.math.abs(mapped - lastAutoLuxBrightness) >= 0.02f) {
                lastAutoLuxBrightness = mapped
                window.attributes = window.attributes.apply {
                    screenBrightness = mapped
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }
    private val alwaysOnSleepRunnable = Runnable {
        if (isAlwaysOn && isAlwaysOnAwake) {
            enterAlwaysOnStaticPicture()
        }
    }
    private var btnUnlockContainer: FrameLayout? = null
    private var btnUnlockRef: View? = null
    private var btnTorchContainer: FrameLayout? = null
    private var imgTorchIcon: ImageView? = null
    private var btnMuteContainer: FrameLayout? = null
    private var imgMuteIcon: ImageView? = null
    private var cameraManager: CameraManager? = null
    private var torchCameraId: String? = null
    private var isTorchOn: Boolean = false
    private var isTorchCallbackRegistered: Boolean = false
    private var appliedConfigGeneration: Long = -1L
    private var lastOutputRouteUi: String = ""
    private var lastUnlockBgColor: Int? = null
    private var lastTorchMuteVisualKey: String = ""

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (torchCameraId == null || cameraId == torchCameraId) {
                torchCameraId = cameraId
                isTorchOn = enabled
                handler.post { updateTorchMuteUi() }
            }
        }
    }
    private var txtBottomBattery: TextView? = null
    private var btnTimerTopContainer: View? = null
    private var lockWidgetHost: AppWidgetHost? = null
    private var widgetSlot0Container: FrameLayout? = null
    private var widgetSlot1Container: FrameLayout? = null
    private var isWidgetHostListening = false

    private var isLyricMode = false
    private var isLandscape = false
    private var isAlwaysOn = false
    private var clockTouchActive = false
    private val nothingEaseOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var outerRoot: FrameLayout? = null
    private var landscapeContentGroup: View? = null
    private var btnAlwaysOn: TextView? = null
    private var btnTiltLyrics: TextView? = null
    private var amoledShiftStep = 0

    private val tiltLyricsHideRunnable = Runnable {
        hideTiltLyricsButton(animated = true)
    }
    private var isUserSeeking = false
    private var trackDurationMs = 0L
    private var lastArtRef: Bitmap? = null
    private var lastCleanArtRef: Bitmap? = null
    private var hasRenderedArtOnce: Boolean = false
    private var lastSongUi: String = ""
    private var lastArtistUi: String = ""
    private var lastPlayUi: Boolean? = null

    private var boundController: MediaController? = null
    private var boundSessionManager: MediaSessionManager? = null
    private val directSessionCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            syncAndRenderFromController(boundController)
            MusicWidgetProvider.updateAllWidgets(this@LockScreenPlayerActivity, syncSession = false)
        }

        override fun onPlaybackStateChanged(state: PlaybackState?) {
            syncAndRenderFromController(boundController)
            MusicWidgetProvider.updateAllWidgets(this@LockScreenPlayerActivity, syncSession = false)
        }

        override fun onSessionDestroyed() {
            bindDirectMediaCallbacks()
            renderUi()
            MusicWidgetProvider.updateAllWidgets(this@LockScreenPlayerActivity, syncSession = false)
        }
    }
    private val directSessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener {
            bindDirectMediaCallbacks()
            renderUi()
            MusicWidgetProvider.updateAllWidgets(this, syncSession = false)
        }
    private val mediaActionSyncRunnable = Runnable {
        renderUi()
        MusicWidgetProvider.updateAllWidgets(this, syncSession = false)
    }
    private var lastBatteryCheckMs: Long = 0L
    private var cachedBatteryPct: Int = -1
    private var cachedBatteryCharging: Boolean = false
    private var lastRouteCheckMs: Long = 0L
    private var cachedRouteName: String = "Phone"
    private var lastLyricsKey: String = ""
    private var lastSessionLyricToken: String = ""
    private var parsedLyrics: List<LyricLine> = emptyList()
    private var plainLyricsText: String = ""
    private var lastHighlightedIndex: Int = -1

    private var unlockGlowAnimator: ObjectAnimator? = null
    private var orientationListener: OrientationEventListener? = null
    private var landscapePendingSinceMs: Long = 0L
    private var portraitPendingSinceMs: Long = 0L

    private lateinit var swipeDetector: GestureDetector

    private var isUnlockReceiverRegistered = false
    private var isLyricsReceiverRegistered = false

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT) {
                closeImmediately()
            }
        }
    }

    private val lyricsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == LocalLyricsFinder.ACTION_LYRICS_UPDATED) {
                if (isFinishing || isDestroyed || !isPhoneLocked()) {
                    closeImmediately()
                    return
                }
                if (parsedLyrics.isEmpty() && !isPowerSaverActive() && (isLyricMode || isLandscape)) {
                    lastLyricsKey = ""
                    maybeFetchLyrics()
                }
            }
        }
    }

    private fun isPhoneLocked(): Boolean {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        return km?.isKeyguardLocked == true
    }

    private fun unregisterUnlockReceivers() {
        if (isUnlockReceiverRegistered) {
            isUnlockReceiverRegistered = false
            runCatching { unregisterReceiver(unlockReceiver) }
        }
        if (isLyricsReceiverRegistered) {
            isLyricsReceiverRegistered = false
            runCatching { unregisterReceiver(lyricsReceiver) }
        }
    }

    private fun closeImmediately() {
        isRunning = false
        isLyricMode = false
        isAlwaysOnAwake = false
        if (activeInstance?.get() === this) {
            activeInstance = null
        }
        handler.removeCallbacksAndMessages(null)
        unbindDirectMediaCallbacks()
        orientationListener?.disable()
        compassWidgetBox?.deactivateToStandby()
        stopAutoBrightnessSensor()
        unlockGlowAnimator?.cancel()
        if (isWidgetHostListening) {
            runCatching { lockWidgetHost?.stopListening() }
            isWidgetHostListening = false
        }
        if (isTorchCallbackRegistered) {
            runCatching { cameraManager?.unregisterTorchCallback(torchCallback) }
            isTorchCallbackRegistered = false
        }
        unregisterUnlockReceivers()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        restoreOriginalScreenTimeout()
        runCatching { setShowWhenLocked(false) }
        if (!isFinishing && !isDestroyed) {
            finishAndRemoveTask()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
        }
    }

    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed || !isRunning || !isPhoneLocked()) {
                closeImmediately()
                return
            }
            renderUi()
            if (isFinishing || isDestroyed || !isRunning || !isPhoneLocked()) {
                closeImmediately()
                return
            }
            val staticPictureMode = (isAlwaysOn && !isAlwaysOnAwake) || (isPowerSaverActive() && !isAlwaysOnAwake)
            val delay = when {
                staticPictureMode && !isLyricMode && !isLandscape -> {
                    (60_000L - (System.currentTimeMillis() % 60_000L)).coerceIn(2_000L, 60_000L)
                }
                isPowerSaverActive() -> if (WidgetState.isPlaying) 1_000L else 10_000L
                !WidgetState.isPlaying -> 3_000L
                (isLyricMode || isLandscape) && parsedLyrics.isNotEmpty() -> 320L
                else -> 1_000L
            }
            handler.postDelayed(this, delay)
        }
    }

    private val amoledShiftRunnable = object : Runnable {
        override fun run() {
            if (!isAlwaysOn) return
            if (clockTouchActive || isClockThemeEdit) {
                handler.postDelayed(this, 5_000L)
                return
            }
            val root = outerRoot ?: return
            if (root.width <= 0 || root.height <= 0) {
                handler.postDelayed(this, 2_000L)
                return
            }

            amoledShiftStep++
            val nx = kotlin.math.sin(amoledShiftStep * 0.67).toFloat()
            val ny = kotlin.math.sin(amoledShiftStep * 1.13 + 0.9).toFloat()
            val nextShiftDelayMs = 60_000L

            if (isLandscape) {
                val grp = landscapeContentGroup ?: return
                val padX = dp(10)
                val padY = dp(12)
                val minTx = (padX - grp.left).toFloat().coerceAtMost(0f)
                val maxTx = (root.width - padX - grp.right).toFloat().coerceAtLeast(0f)
                val minTy = (padY - grp.top).toFloat().coerceAtMost(0f)
                val maxTy = (root.height - padY - grp.bottom).toFloat().coerceAtLeast(0f)
                val tx = ((nx + 1f) * 0.5f) * (maxTx - minTx) + minTx
                val ty = ((ny + 1f) * 0.5f) * (maxTy - minTy) + minTy
                grp.animate().cancel()
                grp.translationX = tx
                grp.translationY = ty
            } else {
                // Shift EVERY visible portrait element together as a single rigid group with 0-FPS instant pixel step
                val groupViews = listOfNotNull(
                    clockBox,
                    miniClockBox,
                    calendarWidgetBox,
                    monthCalendarWidgetBox,
                    screenTimeWidgetBox,
                    dayProgressWidgetBox,
                    batteryRingWidgetBox,
                    compassWidgetBox,
                    flappyWidgetBox,
                    snakeWidgetBox,
                    cardContainer,
                    btnTimerTopContainer,
                    btnPowerSaver,
                    btnTiltLyrics,
                    widgetSlot0Container,
                    widgetSlot1Container,
                    btnUnlockContainer,
                    btnTorchContainer,
                    btnMuteContainer,
                    txtBottomBattery
                )
                var grpMinTx = -dp(10).toFloat()
                var grpMaxTx = dp(10).toFloat()
                var grpMinTy = -dp(14).toFloat()
                var grpMaxTy = dp(10).toFloat()
                for (v in groupViews) {
                    if (v.visibility != View.VISIBLE || v.width <= 0 || v.height <= 0) continue
                    val overX = ((v.width * (v.scaleX - 1f)) * 0.5f).coerceAtLeast(0f)
                    val overY = ((v.height * (v.scaleY - 1f)) * 0.5f).coerceAtLeast(0f)
                    grpMinTx = maxOf(grpMinTx, dp(6).toFloat() + overX - v.left)
                    grpMaxTx = minOf(grpMaxTx, (root.width - dp(6)).toFloat() - overX - v.right)
                    grpMinTy = maxOf(grpMinTy, dp(10).toFloat() + overY - v.top)
                    grpMaxTy = minOf(grpMaxTy, (root.height - dp(6)).toFloat() - overY - v.bottom)
                }
                if (grpMinTx > grpMaxTx) {
                    grpMinTx = 0f; grpMaxTx = 0f
                }
                if (grpMinTy > grpMaxTy) {
                    grpMinTy = 0f; grpMaxTy = 0f
                }
                val groupTx = ((nx + 1f) * 0.5f) * (grpMaxTx - grpMinTx) + grpMinTx
                val groupTy = ((ny + 1f) * 0.5f) * (grpMaxTy - grpMinTy) + grpMinTy
                groupViews.forEach { target ->
                    target.animate().cancel()
                    target.translationX = groupTx
                    target.translationY = groupTy
                }
                btnAlwaysOn?.takeIf { it.visibility == View.VISIBLE }?.let { stay ->
                    stay.animate().cancel()
                    stay.translationX = (groupTx - dp(6)).coerceIn(-dp(16).toFloat(), dp(10).toFloat())
                    stay.translationY = (groupTy - dp(6)).coerceIn(-dp(18).toFloat(), dp(8).toFloat())
                }
            }
            handler.postDelayed(this, nextShiftDelayMs)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(false)

        if (WidgetState.isEndedUntilMusicPlays(this) || !isPhoneLocked()) {
            closeImmediately()
            return
        }

        try {
            ContextCompat.registerReceiver(
                this,
                unlockReceiver,
                IntentFilter(Intent.ACTION_USER_PRESENT),
                ContextCompat.RECEIVER_EXPORTED
            )
            isUnlockReceiverRegistered = true
        } catch (_: Exception) {
        }
        try {
            ContextCompat.registerReceiver(
                this,
                lyricsReceiver,
                IntentFilter(LocalLyricsFinder.ACTION_LYRICS_UPDATED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isLyricsReceiverRegistered = true
        } catch (_: Exception) {
        }

        setupTorchController()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Prevent Android edge-back gesture (left/right screen swipe) from closing the overlay
                if (!isLandscape && isLyricMode) {
                    isLyricMode = false
                    updateSwipePages(animated = true)
                    applyScreenTimeoutForMode()
                }
            }
        })

        swipeDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                val startX = e1?.x ?: return false
                val startY = e1.y
                val dx = e2.x - startX
                val dy = e2.y - startY

                if (abs(dx) > dp(42) && abs(dx) > abs(dy) * 1.15f && abs(velocityX) > 120) {
                    if (isClockThemeEdit) {
                        cycleClockTheme(if (dx < 0) 1 else -1)
                        return true
                    }
                    if (!isLandscape && dx < 0 && !isLyricMode) {
                        HapticHelper.tick(this@LockScreenPlayerActivity, window.decorView)
                        isLyricMode = true
                        updateSwipePages(animated = true)
                        applyScreenTimeoutForMode()
                        maybeFetchLyrics()
                        return true
                    } else if (!isLandscape && dx > 0 && isLyricMode) {
                        HapticHelper.tick(this@LockScreenPlayerActivity, window.decorView)
                        isLyricMode = false
                        updateSwipePages(animated = true)
                        applyScreenTimeoutForMode()
                        return true
                    }
                    // Consume horizontal swipes cleanly so app never exits
                    return true
                } else if (abs(dy) > dp(85) &&
                    abs(dy) > abs(dx) * 1.75f &&
                    abs(velocityY) > 320
                ) {
                    // Vertical swipe jumps straight to OS Enter-PIN / unlock prompt
                    HapticHelper.click(this@LockScreenPlayerActivity, window.decorView)
                    triggerDirectUnlock()
                    return true
                }
                return false
            }
        })

        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        isAlwaysOn = getSharedPreferences("lock_stay_on_prefs", Context.MODE_PRIVATE)
            .getBoolean("stay_on_enabled", false)
        isLyricMode = false
        isRunning = true
        activeInstance = java.lang.ref.WeakReference(this)
        setupStrictHorizontalListener()
        applyImmersiveSystemBars()
        if (isLandscape) {
            buildLandscapeLayout()
            maybeFetchLyrics()
        } else {
            buildPortraitLayout()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (!isPhoneLocked()) {
            closeImmediately()
            return false
        }
        if (isAlwaysOn && (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_UP)) {
            wakeAlwaysOnFromTap()
        }
        val rootH = outerRoot?.height?.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        if (ev.actionMasked == MotionEvent.ACTION_DOWN || ev.actionMasked == MotionEvent.ACTION_UP) {
            if (ev.y >= rootH - dp(56)) {
                applyImmersiveSystemBars()
                handler.postDelayed({ applyImmersiveSystemBars() }, 80L)
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun applyImmersiveSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (WidgetState.isEndedUntilMusicPlays(this) || !isPhoneLocked()) {
            closeImmediately()
            return
        }
        setShowWhenLocked(true)
        applyImmersiveSystemBars()
        handler.postDelayed({ applyImmersiveSystemBars() }, 180L)
        if (!isLandscape && appliedConfigGeneration != LockLayoutConfig.configGeneration) {
            buildPortraitLayout()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!isPhoneLocked()) {
            closeImmediately()
            return
        }
        if (hasFocus) {
            applyImmersiveSystemBars()
            handler.postDelayed({ applyImmersiveSystemBars() }, 200L)
        }
    }

    private fun pillDrawable(color: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(color)
        }
    }

    private fun cardDrawable(): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24).toFloat()
            setColor(Color.parseColor("#141414"))
        }
    }

    /**
     * Landscape mode: Full-screen smooth monochrome gradient showing Album + Title (left) and Synced Lyrics (right).
     */
    private fun buildLandscapeLayout() {
        resetMediaUiCache()
        val outer = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (swipeDetector.onTouchEvent(ev)) return true
                return super.onInterceptTouchEvent(ev)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                swipeDetector.onTouchEvent(event)
                return true
            }
        }.apply {
            setBackgroundColor(Color.BLACK)
            clipChildren = false
            clipToPadding = false
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val navVisible = insets.isVisible(android.view.WindowInsets.Type.navigationBars()) ||
                        insets.isVisible(android.view.WindowInsets.Type.statusBars())
                    if (navVisible) {
                        v.windowInsetsController?.hide(android.view.WindowInsets.Type.systemBars())
                        applyImmersiveSystemBars()
                        v.post { applyImmersiveSystemBars() }
                    }
                    return@setOnApplyWindowInsetsListener android.view.WindowInsets.CONSUMED
                }
                insets
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                addOnLayoutChangeListener { v, left, top, right, bottom, _, _, _, _ ->
                    val w = right - left
                    val h = bottom - top
                    if (w > 0 && h > 0) {
                        val bandTop = ((h - dp(200)) / 2).coerceAtLeast(0)
                        val bandBot = (bandTop + dp(200)).coerceAtMost(h)
                        v.systemGestureExclusionRects = listOf(
                            Rect(0, bandTop, dp(36).coerceAtMost(w), bandBot),
                            Rect((w - dp(36)).coerceAtLeast(0), bandTop, w, bandBot)
                        )
                    }
                }
            }
        }
        outerRoot = outer

        imgCardBackdrop = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_XY
        }
        outer.addView(imgCardBackdrop)

        val splitRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(36), dp(24), dp(36), dp(24))
        }

        val leftCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.85f).apply {
                marginEnd = dp(28)
            }
        }
        imgAlbum = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(230), dp(180))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        txtSong = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        txtArtist = TextView(this).apply {
            textSize = 13.5f
            setTextColor(0xB8FFFFFF.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        leftCol.addView(imgAlbum)
        leftCol.addView(txtSong)
        leftCol.addView(txtArtist)
        splitRow.addView(leftCol)

        lyricContainer = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.15f)
            isVerticalScrollBarEnabled = false
            clipToPadding = false
        }
        lyricLinesLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(14), dp(54), dp(14), dp(54))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        txtLyrics = TextView(this).apply {
            text = "Loading lyrics..."
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(0x66FFFFFF)
            setLineSpacing(12f, 1.25f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        lyricLinesLayout?.addView(txtLyrics)
        lyricContainer?.addView(lyricLinesLayout)
        splitRow.addView(lyricContainer)

        landscapeContentGroup = splitRow
        outer.addView(splitRow)

        val alwaysOnBtn = TextView(this).apply {
            text = "STAY ON"
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            minHeight = dp(34)
            setPadding(dp(14), dp(7), dp(14), dp(7))
            pivotX = 0f
            pivotY = 0f
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                leftMargin = dp(20)
                topMargin = dp(18)
            }
            setOnClickListener {
                toggleAlwaysOn(it)
            }
        }
        btnAlwaysOn = alwaysOnBtn
        outer.addView(alwaysOnBtn)
        applyAlwaysOnUi(animate = false)

        setContentView(outer)
    }

    private fun toggleAlwaysOn(anchor: View) {
        val next = !isAlwaysOn
        isAlwaysOn = next
        getSharedPreferences("lock_stay_on_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("stay_on_enabled", next)
            .apply()
        if (next) {
            HapticHelper.click(this, anchor)
        } else {
            HapticHelper.tick(this, anchor)
        }
        applyAlwaysOnUi(animate = true)
        applyScreenTimeoutForMode()
        lastAppliedCardVisualKey = ""
        renderUi()
    }

    private fun wakeAlwaysOnFromTap() {
        handler.removeCallbacks(alwaysOnSleepRunnable)
        handler.postDelayed(alwaysOnSleepRunnable, 5_000L)
        if (!isAlwaysOnAwake) {
            isAlwaysOnAwake = true
            lastAppliedCardVisualKey = ""
            renderUi()
            handler.removeCallbacks(refreshRunnable)
            handler.postDelayed(refreshRunnable, 1_000L)
        }
    }

    private fun enterAlwaysOnStaticPicture() {
        handler.removeCallbacks(alwaysOnSleepRunnable)
        if (isAlwaysOnAwake) {
            isAlwaysOnAwake = false
        }
        lastAppliedCardVisualKey = ""
        renderUi()
        handler.removeCallbacks(refreshRunnable)
        val toNextMinute = (60_000L - (System.currentTimeMillis() % 60_000L)).coerceIn(2_000L, 60_000L)
        handler.postDelayed(refreshRunnable, toNextMinute)
    }

    private fun startAutoBrightnessSensorIfNeeded() {
        if (!isAlwaysOn || isAlwaysOnAwake) {
            stopAutoBrightnessSensor()
            return
        }
        if (WidgetState.getStayOnBrightnessMode(this) != WidgetState.STAY_ON_BRIGHTNESS_AUTO_SENSOR) {
            stopAutoBrightnessSensor()
            return
        }
        if (isLightSensorListening) return
        val sm = lightSensorManager ?: (getSystemService(Context.SENSOR_SERVICE) as? SensorManager)
        lightSensorManager = sm
        val light = sm?.getDefaultSensor(Sensor.TYPE_LIGHT) ?: return
        if (sm.registerListener(lightSensorListener, light, 500_000)) {
            isLightSensorListening = true
        }
    }

    private fun stopAutoBrightnessSensor() {
        if (!isLightSensorListening) return
        runCatching { lightSensorManager?.unregisterListener(lightSensorListener) }
        isLightSensorListening = false
        lastAutoLuxBrightness = -1f
    }

    private fun resolveDeskTargetBrightness(): Float {
        if (isPowerSaverActive() && !(isAlwaysOn && isAlwaysOnAwake)) return 0.004f
        if (!isAlwaysOn || isAlwaysOnAwake) return -1f
        return when (WidgetState.getStayOnBrightnessMode(this)) {
            WidgetState.STAY_ON_BRIGHTNESS_AUTO_SENSOR -> {
                if (lastAutoLuxBrightness > 0f) lastAutoLuxBrightness else -1f
            }
            WidgetState.STAY_ON_BRIGHTNESS_DONT_DIM -> -1f
            else -> 0.004f
        }
    }

    private fun applyAlwaysOnUi(animate: Boolean) {
        val btn = btnAlwaysOn
        val stayBaseAlpha = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_STAY_ON).alpha
        if (isAlwaysOn) {
            isAlwaysOnAwake = false
            handler.removeCallbacks(alwaysOnSleepRunnable)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (!isLandscape) {
                orientationListener?.disable()
            }
            val minRefreshMode = display?.supportedModes?.minByOrNull { it.refreshRate }
            window.attributes = window.attributes.apply {
                screenBrightness = resolveDeskTargetBrightness()
                if (minRefreshMode != null) {
                    preferredDisplayModeId = minRefreshMode.modeId
                }
            }
            startAutoBrightnessSensorIfNeeded()
            lastAppliedEcoBrightness = true
            btn?.let {
                it.text = "ALWAYS ON"
                it.setTextColor(0x889E9EA4.toInt())
                it.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(0xFF000000.toInt())
                    setStroke(dp(1), 0x28FFFFFF)
                }
                val targetAlpha = (stayBaseAlpha * 0.55f).coerceIn(0.05f, 1f)
                val tx = if (isLandscape) -dp(12).toFloat() else -dp(6).toFloat()
                val ty = if (isLandscape) -dp(10).toFloat() else -dp(6).toFloat()
                if (animate) {
                    it.animate().cancel()
                    it.animate()
                        .translationX(tx)
                        .translationY(ty)
                        .scaleX(0.80f)
                        .scaleY(0.80f)
                        .alpha(targetAlpha)
                        .setDuration(260L)
                        .start()
                } else {
                    it.translationX = tx
                    it.translationY = ty
                    it.scaleX = 0.80f
                    it.scaleY = 0.80f
                    it.alpha = targetAlpha
                }
            }
            handler.removeCallbacks(amoledShiftRunnable)
            handler.postDelayed(amoledShiftRunnable, 1500L)
            if (!isLandscape) {
                unlockGlowAnimator?.cancel()
                btnUnlockRef?.alpha = 0.20f
            }
        } else {
            isAlwaysOnAwake = false
            stopAutoBrightnessSensor()
            handler.removeCallbacks(alwaysOnSleepRunnable)
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val landscapeLyricsEnabled = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_LANDSCAPE_LYRICS).enabled
            if (isLandscape || landscapeLyricsEnabled) {
                orientationListener?.enable()
            }
            window.attributes = window.attributes.apply {
                screenBrightness = -1f
                preferredDisplayModeId = 0
            }
            lastAppliedEcoBrightness = false
            handler.removeCallbacks(amoledShiftRunnable)
            amoledShiftStep = 0
            if (!isLandscape && !isPowerSaverActive()) {
                unlockGlowAnimator?.let { if (!it.isRunning) it.start() }
            }
            btn?.let {
                val stayCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_STAY_ON)
                it.text = "STAY ON"
                it.setTextColor(0xFF787880.toInt())
                it.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(if (stayCfg.aodMode) Color.BLACK else 0xFF0E0E11.toInt())
                    setStroke(dp(1), if (stayCfg.aodMode) 0x38FFFFFF else 0x22FFFFFF)
                }
                val targetAlpha = (stayCfg.alpha * 0.85f).coerceIn(0.05f, 1f)
                if (animate) {
                    it.animate().cancel()
                    it.animate()
                        .translationX(0f)
                        .translationY(0f)
                        .scaleX(stayCfg.scale)
                        .scaleY(stayCfg.scale)
                        .alpha(targetAlpha)
                        .setDuration(240L)
                        .start()
                } else {
                    it.translationX = 0f
                    it.translationY = 0f
                    it.scaleX = stayCfg.scale
                    it.scaleY = stayCfg.scale
                    it.alpha = targetAlpha
                }
            }
            val resetViews = if (isLandscape) {
                listOfNotNull(landscapeContentGroup)
            } else {
                listOfNotNull(
                    clockBox,
                    miniClockBox,
                    calendarWidgetBox,
                    monthCalendarWidgetBox,
                    screenTimeWidgetBox,
                    dayProgressWidgetBox,
                    batteryRingWidgetBox,
                    compassWidgetBox,
                    flappyWidgetBox,
                    snakeWidgetBox,
                    cardContainer,
                    btnTimerTopContainer,
                    btnPowerSaver,
                    btnTiltLyrics,
                    widgetSlot0Container,
                    widgetSlot1Container,
                    btnUnlockContainer,
                    btnTorchContainer,
                    btnMuteContainer,
                    txtBottomBattery
                )
            }
            resetViews.forEach { target ->
                target.animate().cancel()
                if (animate) {
                    target.animate()
                        .translationX(0f)
                        .translationY(0f)
                        .setDuration(300L)
                        .start()
                } else {
                    target.translationX = 0f
                    target.translationY = 0f
                }
            }
        }
    }

    /**
     * Portrait mode: Pure pitch-black top and bottom; only the middle ~1/3 of screen holds the B&W widget card.
     */
    private fun buildPortraitLayout() {
        resetMediaUiCache()
        val screenH = resources.displayMetrics.heightPixels
        val slot0Cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_1)
        val slot1Cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_2)
        val slot0Pair = if (slot0Cfg.enabled) LockWidgetHost.getBoundSlotPair(this, 0) else null
        val slot1Pair = if (slot1Cfg.enabled) LockWidgetHost.getBoundSlotPair(this, 1) else null
        val hasDefaultBottomWidgets =
            (slot0Pair != null && !slot0Cfg.hasCustomPos) || (slot1Pair != null && !slot1Cfg.hasCustomPos)
        val cardH = if (hasDefaultBottomWidgets) {
            (screenH * 0.31f).toInt().coerceAtLeast(dp(224))
        } else {
            (screenH * 0.36f).toInt().coerceAtLeast(dp(250))
        }

        val outer = object : FrameLayout(this) {
            private val gameHitRect = android.graphics.Rect()
            private var gameTouchActive = false

            private fun isHitVisibleWidget(v: View?, x: Float, y: Float): Boolean {
                if (v == null || v.visibility != View.VISIBLE) return false
                v.getHitRect(gameHitRect)
                return gameHitRect.contains(x.toInt(), y.toInt())
            }

            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                val box = clockBox
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    gameTouchActive = isHitVisibleWidget(compassWidgetBox, ev.x, ev.y) ||
                        isHitVisibleWidget(flappyWidgetBox, ev.x, ev.y) ||
                        isHitVisibleWidget(snakeWidgetBox, ev.x, ev.y)
                    val inClock = !gameTouchActive && box != null &&
                        ev.x >= box.left - dp(12) && ev.x <= box.right + dp(12) &&
                        ev.y >= box.top - dp(12) && ev.y <= box.bottom + dp(28)
                    clockTouchActive = inClock
                    if (isClockThemeEdit && !inClock && box != null &&
                        (ev.y > box.bottom + dp(48) || ev.y < box.top - dp(24))
                    ) {
                        exitClockThemeEdit()
                    }
                }
                if (gameTouchActive) {
                    if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                        gameTouchActive = false
                    }
                    return false
                }
                if (clockTouchActive) {
                    if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                        clockTouchActive = false
                    }
                    return false
                }
                if (swipeDetector.onTouchEvent(ev)) return true
                return super.onInterceptTouchEvent(ev)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                swipeDetector.onTouchEvent(event)
                return true
            }
        }.apply {
            setBackgroundColor(Color.BLACK)
            clipChildren = false
            clipToPadding = false
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val navVisible = insets.isVisible(android.view.WindowInsets.Type.navigationBars()) ||
                        insets.isVisible(android.view.WindowInsets.Type.statusBars())
                    if (navVisible) {
                        v.windowInsetsController?.hide(android.view.WindowInsets.Type.systemBars())
                        applyImmersiveSystemBars()
                        v.post { applyImmersiveSystemBars() }
                    }
                    return@setOnApplyWindowInsetsListener android.view.WindowInsets.CONSUMED
                }
                insets
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                addOnLayoutChangeListener { v, left, top, right, bottom, _, _, _, _ ->
                    val w = right - left
                    val h = bottom - top
                    if (w > 0 && h > 0) {
                        val bandTop = ((h - dp(200)) / 2).coerceAtLeast(0)
                        val bandBot = (bandTop + dp(200)).coerceAtMost(h)
                        v.systemGestureExclusionRects = listOf(
                            Rect(0, bandTop, dp(36).coerceAtMost(w), bandBot),
                            Rect((w - dp(36)).coerceAtLeast(0), bandTop, w, bandBot)
                        )
                    }
                }
            }
        }
        outerRoot = outer

        // Top-right Tilt-detected LYRICS button (brightness/AOD/color edited in Studio only)
        val tiltLyricsBtn = TextView(this).apply {
            text = "LYRICS"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            minHeight = dp(30)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                marginEnd = dp(16)
                topMargin = dp(18)
            }
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                hideTiltLyricsButton(animated = false)
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
        }
        btnTiltLyrics = tiltLyricsBtn

        // Top-left Always-On toggle for vertical lock screen + AMOLED burn-in protection
        val alwaysOnBtn = TextView(this).apply {
            text = "STAY ON"
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            minHeight = dp(30)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            pivotX = 0f
            pivotY = 0f
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                leftMargin = dp(16)
                topMargin = dp(18)
            }
            setOnClickListener {
                toggleAlwaysOn(it)
            }
        }
        btnAlwaysOn = alwaysOnBtn

        // Lock screen clock + date/day at the top (touch-and-hold + swipe left/right for themes)
        val cBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            minimumWidth = dp(240)
            setPadding(dp(20), dp(10), dp(20), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(46)
            }
        }
        clockBox = cBox
        imgClockDateDots = ImageView(this).apply {
            visibility = View.GONE
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(19)
            ).apply {
                bottomMargin = dp(8)
            }
        }
        txtClockDate = TextView(this).apply {
            textSize = 15f
            setTextColor(0xCCFFFFFF.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        imgClockTimeDots = ImageView(this).apply {
            visibility = View.GONE
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(86)
            ).apply {
                topMargin = dp(2)
            }
        }
        txtClockTime = TextView(this).apply {
            textSize = 74f
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            letterSpacing = -0.02f
            gravity = Gravity.CENTER
        }
        txtClockThemeHint = TextView(this).apply {
            textSize = 11f
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = pillDrawable(0x38FFFFFF)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }
        cBox.addView(imgClockDateDots)
        cBox.addView(txtClockDate)
        cBox.addView(imgClockTimeDots)
        cBox.addView(txtClockTime)
        cBox.addView(txtClockThemeHint)
        attachClockTouchGestures(cBox)
        outer.addView(cBox)

        // Optional built-in Nothing Clock, Calendar & Screen Time widgets (pre-tagged with accentColor so first frame has zero white flash)
        val miniCfgInit = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_MINI_CLOCK)
        val miniBox = NothingWidgetsFactory.buildMiniClockWidget(this).apply {
            tag = miniCfgInit.aodMode
            setTag(R.id.tag_widget_accent, miniCfgInit.accentColor)
            visibility = View.GONE
        }
        miniClockBox = miniBox
        outer.addView(miniBox)

        val calCfgInit = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_CALENDAR)
        val calBox = NothingWidgetsFactory.buildCalendarWidget(this).apply {
            tag = calCfgInit.aodMode
            setTag(R.id.tag_widget_accent, calCfgInit.accentColor)
            visibility = View.GONE
        }
        calendarWidgetBox = calBox
        outer.addView(calBox)

        val monthCalCfgInit = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_MONTH_CALENDAR)
        val monthCalBox = NothingWidgetsFactory.buildMonthCalendarWidget(this).apply {
            tag = monthCalCfgInit.aodMode
            setTag(R.id.tag_widget_accent, monthCalCfgInit.accentColor)
            visibility = View.GONE
        }
        monthCalendarWidgetBox = monthCalBox
        outer.addView(monthCalBox)

        val stCfgInit = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_SCREENTIME)
        val stBox = NothingWidgetsFactory.buildScreenTimeWidget(this, interactiveSettingsOnTap = true).apply {
            tag = stCfgInit.aodMode
            setTag(R.id.tag_widget_accent, stCfgInit.accentColor)
            visibility = View.GONE
        }
        screenTimeWidgetBox = stBox
        outer.addView(stBox)

        val dayProgCfgInit = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_DAY_PROGRESS)
        val dayProgBox = NothingWidgetsFactory.buildDayProgressWidget(this).apply {
            tag = dayProgCfgInit.aodMode
            setTag(R.id.tag_widget_accent, dayProgCfgInit.accentColor)
            visibility = View.GONE
        }
        dayProgressWidgetBox = dayProgBox
        outer.addView(dayProgBox)

        val batRingCfgInit = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_BATTERY_RING)
        val batRingBox = NothingWidgetsFactory.buildBatteryRingWidget(this).apply {
            tag = batRingCfgInit.aodMode
            setTag(R.id.tag_widget_accent, batRingCfgInit.accentColor)
            visibility = View.GONE
        }
        batteryRingWidgetBox = batRingBox
        outer.addView(batRingBox)

        val compBox = NothingCompassWidgetView(this, liveSensor = true).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP)
            )
            visibility = View.GONE
        }
        compassWidgetBox = compBox
        outer.addView(compBox)

        val flappyBox = FlappyDotWidgetView(this, playable = true).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP)
            )
            visibility = View.GONE
        }
        flappyWidgetBox = flappyBox
        outer.addView(flappyBox)

        val snakeBox = SnakeDotWidgetView(this, playable = true).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP)
            )
            visibility = View.GONE
        }
        snakeWidgetBox = snakeBox
        outer.addView(snakeBox)

        outer.addView(alwaysOnBtn)
        outer.addView(tiltLyricsBtn)
        applyAlwaysOnUi(animate = false)

        val card = FrameLayout(this).apply {
            background = cardDrawable()
            clipToOutline = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                cardH,
                Gravity.CENTER
            ).apply {
                marginStart = dp(14)
                marginEnd = dp(14)
                if (hasDefaultBottomWidgets) {
                    bottomMargin = dp(82)
                }
            }
        }
        cardContainer = card

        imgCardBackdrop = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        card.addView(imgCardBackdrop)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        // Top row inside card: Output Pill (left) + ECO Pill (right)
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        txtOutputPill = TextView(this).apply {
            text = "Phone"
            textSize = 10.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = pillDrawable(0x33FFFFFF)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                val i = Intent(this@LockScreenPlayerActivity, OutputPickerActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                startActivity(i)
            }
        }
        val topSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }
        val timerTopBtn = createSleepTimerButton().apply {
            layoutParams = FrameLayout.LayoutParams(dp(40), dp(30), Gravity.TOP or Gravity.START)
        }
        btnTimerTopContainer = timerTopBtn
        btnPowerSaver = FrameLayout(this).apply {
            background = pillDrawable(0x2EFFFFFF)
            layoutParams = FrameLayout.LayoutParams(dp(40), dp(30), Gravity.TOP or Gravity.START)
            setOnClickListener {
                if (!isPowerSaverActive()) {
                    HapticHelper.heavy(this@LockScreenPlayerActivity, it)
                }
                togglePowerSaver()
            }
        }
        imgPowerSaver = ImageView(this).apply {
            setImageResource(R.drawable.ic_power_saver)
            layoutParams = FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER)
        }
        btnPowerSaver?.addView(imgPowerSaver)

        topRow.addView(txtOutputPill)
        topRow.addView(topSpacer)
        content.addView(topRow)

        // Middle swipeable area (Normal <-> Lyrics)
        val swipeFrame = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                if (swipeDetector.onTouchEvent(ev)) return true
                return super.onInterceptTouchEvent(ev)
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                swipeDetector.onTouchEvent(event)
                return true
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(6)
            }
        }

        // NORMAL VIEW: Artwork + Song/Artist side by side
        normalContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        imgAlbum = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(120), dp(92)).apply {
                marginEnd = dp(12)
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        txtSong = TextView(this).apply {
            textSize = 15.5f
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        txtArtist = TextView(this).apply {
            textSize = 12.5f
            setTextColor(0xB8FFFFFF.toInt())
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(3) }
        }
        titleCol.addView(txtSong)
        titleCol.addView(txtArtist)
        normalContainer?.addView(imgAlbum)
        normalContainer?.addView(titleCol)
        swipeFrame.addView(normalContainer)

        // LYRIC VIEW
        lyricContainer = ScrollView(this).apply {
            visibility = View.GONE
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        lyricLinesLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(22), dp(8), dp(22))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        txtLyrics = TextView(this).apply {
            text = "Loading lyrics..."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(0x66FFFFFF)
            setLineSpacing(8f, 1.15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        lyricLinesLayout?.addView(txtLyrics)
        lyricContainer?.addView(lyricLinesLayout)
        swipeFrame.addView(lyricContainer)
        content.addView(swipeFrame)

        // Seekbar + timestamps
        seekBar = createSeekBar()
        content.addView(seekBar)

        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6)
            }
        }
        txtTimeCur = TextView(this).apply {
            textSize = 10f
            setTextColor(0xB3FFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        txtTimeTotal = TextView(this).apply {
            textSize = 10f
            gravity = Gravity.END
            setTextColor(0xB3FFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        timeRow.addView(txtTimeCur)
        timeRow.addView(txtTimeTotal)
        content.addView(timeRow)

        // Bottom Controls row inside card: Centered Prev | Play/Pause | Next (aligned vertically with fingerprint disc)
        val controls = createPlaybackRow().apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        content.addView(controls)

        card.addView(content)
        outer.addView(card)
        outer.addView(timerTopBtn)
        btnPowerSaver?.let { outer.addView(it) }

        // Optional real Nothing OS / Android widgets hosted independently so preview positions apply 1:1
        widgetSlot0Container = null
        widgetSlot1Container = null
        val activeSlots = listOfNotNull(
            slot0Pair?.let { 0 to it },
            slot1Pair?.let { 1 to it }
        )
        if (activeSlots.isNotEmpty()) {
            val host = LockWidgetHost.createHost(this)
            lockWidgetHost = host
            runCatching { host.startListening() }
            isWidgetHostListening = true

            activeSlots.forEach { (slotIdx, pair) ->
                val (widgetId, info) = pair
                val slotCfg = if (slotIdx == 0) slot0Cfg else slot1Cfg
                val hostView = runCatching { host.createView(this, widgetId, info) }.getOrNull()
                if (hostView != null) {
                    hostView.setAppWidget(widgetId, info)
                    val twoDefault = (slot0Pair != null && !slot0Cfg.hasCustomPos) &&
                        (slot1Pair != null && !slot1Cfg.hasCustomPos)
                    val (targetW, dockH) = LockWidgetHost.computeSlotSizePx(
                        context = this,
                        info = info,
                        twoSlotsDefaultSideBySide = twoDefault,
                        widgetShape = slotCfg.widgetShape,
                        customWidthDp = slotCfg.widthDp,
                        customHeightDp = slotCfg.heightDp
                    )
                    LockWidgetHost.applyHostViewSize(this, hostView, targetW, dockH)

                    val wrapper = FrameLayout(this).apply {
                        clipChildren = false
                        clipToPadding = false
                        val grav = when {
                            twoDefault && slotIdx == 0 -> Gravity.BOTTOM or Gravity.START
                            twoDefault -> Gravity.BOTTOM or Gravity.END
                            else -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        }
                        layoutParams = FrameLayout.LayoutParams(targetW, dockH, grav).apply {
                            marginStart = dp(14)
                            marginEnd = dp(14)
                            bottomMargin = dp(104)
                        }
                        addView(
                            hostView,
                            FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                        )
                    }
                    if (slotIdx == 0) widgetSlot0Container = wrapper else widgetSlot1Container = wrapper
                    outer.addView(wrapper)
                }
            }
        }

        // Borderless soft glowing gradient circle wrapped so inner animator never overrides saved alpha
        val unlockOuter = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                dp(52),
                dp(52),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(40)
            }
        }
        val btnUnlock = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x55FFFFFF, 0x18FFFFFF, 0x00000000)
            ).apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(26).toFloat()
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                triggerDirectUnlock()
            }
        }
        unlockOuter.addView(btnUnlock)
        btnUnlockContainer = unlockOuter
        btnUnlockRef = btnUnlock
        outer.addView(unlockOuter)

        // Bottom-left Torch quick button (iPhone-style press & hold to toggle)
        val torchOuter = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF16161B.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            layoutParams = FrameLayout.LayoutParams(
                dp(46),
                dp(46),
                Gravity.BOTTOM or Gravity.START
            ).apply {
                marginStart = dp(24)
                bottomMargin = dp(42)
            }
        }
        attachHoldToActivateButton(torchOuter) { toggleTorch() }
        val torchImg = ImageView(this).apply {
            setImageResource(R.drawable.ic_torch_dot)
            setColorFilter(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
        }
        torchOuter.addView(torchImg)
        btnTorchContainer = torchOuter
        imgTorchIcon = torchImg
        outer.addView(torchOuter)

        // Bottom-right Mute quick button (iPhone-style press & hold to mute/unmute)
        val muteOuter = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF16161B.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            layoutParams = FrameLayout.LayoutParams(
                dp(46),
                dp(46),
                Gravity.BOTTOM or Gravity.END
            ).apply {
                marginEnd = dp(24)
                bottomMargin = dp(42)
            }
        }
        attachHoldToActivateButton(muteOuter) { toggleMediaMute() }
        val muteImg = ImageView(this).apply {
            setImageResource(R.drawable.ic_sound_dot)
            setColorFilter(Color.WHITE)
            layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
        }
        muteOuter.addView(muteImg)
        btnMuteContainer = muteOuter
        imgMuteIcon = muteImg
        outer.addView(muteOuter)

        val batteryLabel = TextView(this).apply {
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
        txtBottomBattery = batteryLabel
        outer.addView(batteryLabel)

        unlockGlowAnimator = ObjectAnimator.ofFloat(btnUnlock, View.ALPHA, 0.20f, 0.85f).apply {
            duration = 1800L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            if (!isPowerSaverActive() && !isAlwaysOn) {
                start()
            }
        }

        setContentView(outer)
        appliedConfigGeneration = LockLayoutConfig.configGeneration
        lastAppliedCardVisualKey = ""
        lastTorchMuteVisualKey = ""
        lastUnlockBgColor = null
        lastClockKey = ""
        lastAppliedClockTheme = -1
        updateSwipePages()
        applyCustomPortraitLayout()
        outer.post { applyCustomPortraitLayout() }
    }

    private fun applyCustomPortraitLayout() {
        if (isLandscape) return
        val innerToggles = LockLayoutConfig.getCardInnerToggles(this)
        txtOutputPill?.apply {
            visibility = if (innerToggles.showOutputPill) View.VISIBLE else View.GONE
            alpha = innerToggles.outputAlpha
        }

        val root = outerRoot ?: return
        val pw = root.width
        val ph = root.height

        val pairs = listOf(
            LockLayoutConfig.ELEM_CLOCK to clockBox,
            LockLayoutConfig.ELEM_MINI_CLOCK to miniClockBox,
            LockLayoutConfig.ELEM_WIDGET_CALENDAR to calendarWidgetBox,
            LockLayoutConfig.ELEM_WIDGET_MONTH_CALENDAR to monthCalendarWidgetBox,
            LockLayoutConfig.ELEM_WIDGET_SCREENTIME to screenTimeWidgetBox,
            LockLayoutConfig.ELEM_WIDGET_DAY_PROGRESS to dayProgressWidgetBox,
            LockLayoutConfig.ELEM_WIDGET_BATTERY_RING to batteryRingWidgetBox,
            LockLayoutConfig.ELEM_WIDGET_COMPASS to compassWidgetBox,
            LockLayoutConfig.ELEM_WIDGET_FLAPPY to flappyWidgetBox,
            LockLayoutConfig.ELEM_WIDGET_SNAKE to snakeWidgetBox,
            LockLayoutConfig.ELEM_CARD to cardContainer,
            LockLayoutConfig.ELEM_TIMER to btnTimerTopContainer,
            LockLayoutConfig.ELEM_ECO to btnPowerSaver,
            LockLayoutConfig.ELEM_STAY_ON to btnAlwaysOn,
            LockLayoutConfig.ELEM_TORCH to btnTorchContainer,
            LockLayoutConfig.ELEM_MUTE to btnMuteContainer,
            LockLayoutConfig.ELEM_WIDGET_1 to widgetSlot0Container,
            LockLayoutConfig.ELEM_WIDGET_2 to widgetSlot1Container,
            LockLayoutConfig.ELEM_UNLOCK to btnUnlockContainer,
            LockLayoutConfig.ELEM_BATTERY to txtBottomBattery
        )
        pairs.forEach { (id, v) ->
            val target = v ?: return@forEach
            val cfg = LockLayoutConfig.getElement(this, id)
            if (LockLayoutConfig.isBuiltInBoxWidgetId(id) &&
                cfg.widthDp > 0 && cfg.heightDp > 0
            ) {
                val lp = target.layoutParams as? FrameLayout.LayoutParams
                if (lp != null && (lp.width != dp(cfg.widthDp) || lp.height != dp(cfg.heightDp))) {
                    lp.width = dp(cfg.widthDp)
                    lp.height = dp(cfg.heightDp)
                    target.layoutParams = lp
                }
            }
            target.visibility = if (cfg.enabled) View.VISIBLE else View.GONE
            target.alpha = cfg.alpha
            if (pw > 0 && ph > 0) {
                LockLayoutConfig.applyElementPositionAndScale(
                    view = target,
                    cfg = cfg,
                    parentW = pw,
                    parentH = ph,
                    padH = dp(8),
                    padTop = dp(10),
                    padBottom = dp(8)
                )
            }
        }
        val cardV = cardContainer
        if (cardV != null && cardV.width > 0) {
            val ecoCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_ECO)
            if (!ecoCfg.hasCustomPos) {
                btnPowerSaver?.let { eb ->
                    val lp = (eb.layoutParams as? FrameLayout.LayoutParams) ?: FrameLayout.LayoutParams(dp(40), dp(30))
                    lp.gravity = Gravity.TOP or Gravity.START
                    lp.leftMargin = (cardV.right - dp(14) - dp(40)).coerceAtLeast(0)
                    lp.topMargin = (cardV.top + dp(12)).coerceAtLeast(0)
                    lp.marginStart = lp.leftMargin
                    eb.layoutParams = lp
                }
            }
            val timerCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_TIMER)
            if (!timerCfg.hasCustomPos) {
                btnTimerTopContainer?.let { tb ->
                    val lp = (tb.layoutParams as? FrameLayout.LayoutParams) ?: FrameLayout.LayoutParams(dp(40), dp(30))
                    lp.gravity = Gravity.TOP or Gravity.START
                    lp.leftMargin = (cardV.right - dp(14) - dp(40) - dp(8) - dp(40)).coerceAtLeast(0)
                    lp.topMargin = (cardV.top + dp(12)).coerceAtLeast(0)
                    lp.marginStart = lp.leftMargin
                    tb.layoutParams = lp
                }
            }
        }
        btnTiltLyrics?.let { tb ->
            val tCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_LANDSCAPE_LYRICS)
            tb.setTextColor(tCfg.accentColor)
            tb.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(if (tCfg.aodMode) Color.BLACK else 0xFF16161B.toInt())
                setStroke(dp(1), if (tCfg.accentColor != Color.WHITE) tCfg.accentColor else 0x44FFFFFF)
            }
            tb.alpha = tCfg.alpha.coerceIn(0.05f, 1f)
            if (pw > 0 && ph > 0) {
                LockLayoutConfig.applyElementPositionAndScale(
                    view = tb,
                    cfg = tCfg,
                    parentW = pw,
                    parentH = ph,
                    padH = dp(8),
                    padTop = dp(10),
                    padBottom = dp(8)
                )
            }
        }
        lastAppliedCardVisualKey = ""
        lastTorchMuteVisualKey = ""
        lastUnlockBgColor = null
        lastClockKey = ""
        renderUi()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachHoldToActivateButton(
        btn: FrameLayout,
        holdMs: Long = 320L,
        onActivated: () -> Unit
    ) {
        var holdTriggered = false
        var downX = 0f
        var downY = 0f
        var baseScaleX = 1f
        var baseScaleY = 1f
        val longPressRunnable = Runnable {
            holdTriggered = true
            HapticHelper.heavy(this@LockScreenPlayerActivity, btn)
            btn.animate().scaleX(baseScaleX * 1.10f).scaleY(baseScaleY * 1.10f).setDuration(110L).withEndAction {
                btn.animate().scaleX(baseScaleX).scaleY(baseScaleY).setDuration(130L).start()
            }.start()
            onActivated()
        }
        btn.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    holdTriggered = false
                    downX = ev.rawX
                    downY = ev.rawY
                    baseScaleX = v.scaleX.takeIf { it > 0.2f } ?: 1f
                    baseScaleY = v.scaleY.takeIf { it > 0.2f } ?: 1f
                    HapticHelper.tick(this@LockScreenPlayerActivity, v)
                    v.animate().scaleX(baseScaleX * 0.88f).scaleY(baseScaleY * 0.88f).setDuration(110L).start()
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, holdMs)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!holdTriggered &&
                        (abs(ev.rawX - downX) > dp(18) || abs(ev.rawY - downY) > dp(18))
                    ) {
                        handler.removeCallbacks(longPressRunnable)
                        v.animate().scaleX(baseScaleX).scaleY(baseScaleY).setDuration(120L).start()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (!holdTriggered) {
                        v.animate().scaleX(baseScaleX).scaleY(baseScaleY).setDuration(140L).start()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun triggerDirectUnlock() {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km == null || !km.isKeyguardLocked) {
            closeImmediately()
            return
        }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                closeImmediately()
            }
        })
    }

    private fun createSeekBar(): SeekBar {
        return SeekBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            max = 1000
            isHapticFeedbackEnabled = false
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0x4DFFFFFF)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    isUserSeeking = true
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isUserSeeking = false
                    val controller = MediaListenerService.getActiveController(this@LockScreenPlayerActivity)
                    if (controller != null && trackDurationMs > 0L && sb != null) {
                        val targetMs = (sb.progress / 1000f * trackDurationMs).toLong()
                        controller.transportControls.seekTo(targetMs)
                    }
                }
            })
        }
    }

    private fun createPlaybackRow(): LinearLayout {
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val btnPrev = ImageView(this).apply {
            setImageResource(R.drawable.ic_prev_dot)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                val controller = MediaListenerService.getActiveController(this@LockScreenPlayerActivity)
                if (controller != null) {
                    controller.transportControls.skipToPrevious()
                    scheduleMediaActionSync()
                } else {
                    sendWidgetAction(MusicWidgetProvider.ACTION_PREV)
                    scheduleMediaActionSync()
                }
            }
        }
        btnPlayPause = ImageView(this).apply {
            setImageResource(if (WidgetState.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
            background = pillDrawable(0x38FFFFFF)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginStart = dp(14)
                marginEnd = dp(14)
            }
            setPadding(dp(12), dp(12), dp(12), dp(12))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                val controller = MediaListenerService.getActiveController(this@LockScreenPlayerActivity)
                if (controller != null) {
                    val st = controller.playbackState?.state ?: PlaybackState.STATE_NONE
                    val activePlay = st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING
                    if (activePlay) {
                        controller.transportControls.pause()
                        WidgetState.isPlaying = false
                    } else {
                        controller.transportControls.play()
                        WidgetState.isPlaying = true
                    }
                    renderUi()
                    MusicWidgetProvider.updateAllWidgets(this@LockScreenPlayerActivity, syncSession = false)
                    scheduleMediaActionSync()
                } else {
                    sendWidgetAction(MusicWidgetProvider.ACTION_PLAY_PAUSE)
                    scheduleMediaActionSync()
                }
            }
        }
        val btnNext = ImageView(this).apply {
            setImageResource(R.drawable.ic_next_dot)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                val controller = MediaListenerService.getActiveController(this@LockScreenPlayerActivity)
                if (controller != null) {
                    controller.transportControls.skipToNext()
                    scheduleMediaActionSync()
                } else {
                    sendWidgetAction(MusicWidgetProvider.ACTION_NEXT)
                    scheduleMediaActionSync()
                }
            }
        }
        controls.addView(btnPrev)
        controls.addView(btnPlayPause)
        controls.addView(btnNext)
        return controls
    }

    private fun createSleepTimerButton(): FrameLayout {
        btnTimerToggle = FrameLayout(this).apply {
            background = pillDrawable(0x33FFFFFF)
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                showSleepTimerWheelPopup()
            }
        }
        imgTimerCenter = ImageView(this).apply {
            setImageResource(R.drawable.ic_sleep_timer)
            layoutParams = FrameLayout.LayoutParams(
                dp(17),
                dp(17),
                Gravity.CENTER
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        btnTimerToggle?.addView(imgTimerCenter)
        return btnTimerToggle!!
    }

    private fun showSleepTimerWheelPopup() {
        val optionsMinutes = (0..120 step 5).toList()
        val labels = optionsMinutes.map { m ->
            when {
                m == 0 -> "OFF"
                m < 60 -> "${m.toString().padStart(2, '0')} MIN"
                m == 60 -> "1 HR"
                m == 120 -> "2 HR"
                else -> "1 HR ${m - 60} MIN"
            }
        }

        val currentMins = if (WidgetState.isTimerEnabled(this)) WidgetState.getTimerMinutes(this) else 0
        var selectedIdx = optionsMinutes.indexOf(currentMins).coerceAtLeast(0)

        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val rootCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(0xFF0A0A0C.toInt())
                setStroke(dp(1), 0xFF2E2E36.toInt())
            }
            setPadding(dp(20), dp(18), dp(20), dp(18))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
        }
        val titleView = TextView(this).apply {
            text = "SLEEP TIMER"
            textSize = 12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.16f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val txtLiveBadge = TextView(this).apply {
            text = labels[selectedIdx]
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.10f
            setTextColor(if (selectedIdx == 0) 0xFF909098.toInt() else Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF16161B.toInt())
                setStroke(dp(1), 0xFF32323A.toInt())
            }
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        headerRow.addView(titleView)
        headerRow.addView(txtLiveBadge)
        rootCard.addView(headerRow)

        val topDivider = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            ).apply {
                bottomMargin = dp(10)
            }
            setBackgroundColor(0xFF202026.toInt())
        }
        rootCard.addView(topDivider)

        val itemH = dp(46)
        val wheelH = itemH * 5
        val wheelFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                wheelH
            ).apply {
                bottomMargin = dp(14)
            }
        }

        // Pure B&W center selection highlight band
        val centerBand = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                itemH,
                Gravity.CENTER
            )
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(0x16FFFFFF)
                setStroke(dp(1), 0x80FFFFFF.toInt())
            }
        }
        wheelFrame.addView(centerBand)

        val btnSet = TextView(this).apply {
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextColor(Color.BLACK)
            background = pillDrawable(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.25f)
        }

        val itemViews = mutableListOf<TextView>()
        val wheelList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        wheelList.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(1, itemH * 2) })

        val scrollView = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        fun updateWheelVisuals(curScrollY: Int) {
            val active = ((curScrollY + itemH / 2) / itemH).coerceIn(0, labels.lastIndex)
            if (active != selectedIdx) {
                selectedIdx = active
                HapticHelper.wheelTick(this@LockScreenPlayerActivity)
            }
            txtLiveBadge.text = labels[selectedIdx]
            txtLiveBadge.setTextColor(if (selectedIdx == 0) 0xFF909098.toInt() else Color.WHITE)
            btnSet.text = if (selectedIdx == 0) "TURN OFF" else "SET ${labels[selectedIdx]}"

            itemViews.forEachIndexed { idx, tv ->
                val dist = abs(idx * itemH - curScrollY) / itemH.toFloat()
                when {
                    dist < 0.45f -> {
                        tv.setTextColor(Color.WHITE)
                        tv.textSize = 21f
                        tv.alpha = 1.0f
                    }
                    dist < 1.45f -> {
                        tv.setTextColor(0xFF9A9AA2.toInt())
                        tv.textSize = 15.5f
                        tv.alpha = 0.72f
                    }
                    else -> {
                        tv.setTextColor(0xFF4C4C54.toInt())
                        tv.textSize = 12.5f
                        tv.alpha = 0.34f
                    }
                }
            }
        }

        labels.forEachIndexed { idx, label ->
            val rowTv = TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                letterSpacing = 0.10f
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    itemH
                )
                setOnClickListener {
                    scrollView.smoothScrollTo(0, idx * itemH)
                }
            }
            itemViews.add(rowTv)
            wheelList.addView(rowTv)
        }
        wheelList.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(1, itemH * 2) })
        scrollView.addView(wheelList)

        val snapRunnable = Runnable {
            val targetIdx = ((scrollView.scrollY + itemH / 2) / itemH).coerceIn(0, labels.lastIndex)
            scrollView.smoothScrollTo(0, targetIdx * itemH)
        }
        scrollView.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            updateWheelVisuals(scrollY)
            handler.removeCallbacks(snapRunnable)
            handler.postDelayed(snapRunnable, 95L)
        }
        scrollView.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                handler.removeCallbacks(snapRunnable)
                handler.postDelayed(snapRunnable, 90L)
            }
            false
        }

        wheelFrame.addView(scrollView)
        rootCard.addView(wheelFrame)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        fun dismissSmooth() {
            rootCard.animate().cancel()
            rootCard.animate()
                .alpha(0f)
                .scaleX(0.93f)
                .scaleY(0.93f)
                .translationY(dp(14).toFloat())
                .setDuration(240L)
                .setInterpolator(nothingEaseOut)
                .withEndAction {
                    if (dialog.isShowing) dialog.dismiss()
                }
                .start()
        }

        val btnCancel = TextView(this).apply {
            text = "CANCEL"
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextColor(0xFFC4C4CC.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF141418.toInt())
                setStroke(dp(1), 0xFF303038.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
            setOnClickListener {
                HapticHelper.tick(this@LockScreenPlayerActivity, it)
                dismissSmooth()
            }
        }

        btnSet.setOnClickListener {
            HapticHelper.heavy(this@LockScreenPlayerActivity, btnTimerToggle)
            HapticHelper.wheelTick(this@LockScreenPlayerActivity)
            val chosenMins = optionsMinutes[selectedIdx]
            if (chosenMins == 0) {
                WidgetState.setTimerState(this, false, WidgetState.getTimerMinutes(this), 0L)
                SleepTimerController.cancel(this)
            } else {
                val endMs = System.currentTimeMillis() + chosenMins * 60_000L
                WidgetState.setTimerState(this, true, chosenMins, endMs)
                SleepTimerController.schedule(this, endMs)
            }
            MusicWidgetProvider.updateAllWidgets(this)
            renderUi()
            dismissSmooth()
        }

        actionRow.addView(btnCancel)
        actionRow.addView(btnSet)
        rootCard.addView(actionRow)

        dialog.setContentView(rootCard)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(dp(312), WindowManager.LayoutParams.WRAP_CONTENT)
        }
        dialog.setOnDismissListener { handler.removeCallbacks(snapRunnable) }
        rootCard.alpha = 0f
        rootCard.scaleX = 0.92f
        rootCard.scaleY = 0.92f
        rootCard.translationY = dp(18).toFloat()
        dialog.show()
        rootCard.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(340L)
            .setInterpolator(nothingEaseOut)
            .start()
        scrollView.post {
            scrollView.scrollTo(0, selectedIdx * itemH)
            updateWheelVisuals(selectedIdx * itemH)
        }
    }

    private fun showTiltLyricsButton() {
        val btn = btnTiltLyrics ?: return
        val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_LANDSCAPE_LYRICS)
        if (!cfg.enabled) return
        btn.setTextColor(cfg.accentColor)
        btn.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
            setColor(if (cfg.aodMode) Color.BLACK else 0xFF16161B.toInt())
            setStroke(dp(1), if (cfg.accentColor != Color.WHITE) cfg.accentColor else 0x44FFFFFF)
        }
        val root = outerRoot
        val pw = root?.width ?: resources.displayMetrics.widthPixels
        val ph = root?.height ?: resources.displayMetrics.heightPixels
        if (pw > 0 && ph > 0) {
            LockLayoutConfig.applyElementPositionAndScale(
                view = btn,
                cfg = cfg,
                parentW = pw,
                parentH = ph,
                padH = dp(8),
                padTop = dp(10),
                padBottom = dp(8)
            )
        }
        val targetAlpha = cfg.alpha.coerceIn(0.05f, 1f)
        btn.animate().cancel()
        if (btn.visibility != View.VISIBLE) {
            btn.alpha = 0f
            btn.visibility = View.VISIBLE
            btn.animate().alpha(targetAlpha).setDuration(180L).start()
        } else {
            btn.alpha = targetAlpha
        }
        handler.removeCallbacks(tiltLyricsHideRunnable)
        handler.postDelayed(tiltLyricsHideRunnable, 5500L)
    }

    private fun hideTiltLyricsButton(animated: Boolean) {
        handler.removeCallbacks(tiltLyricsHideRunnable)
        val btn = btnTiltLyrics ?: return
        if (btn.visibility != View.VISIBLE) return
        btn.animate().cancel()
        if (animated) {
            btn.animate()
                .alpha(0f)
                .setDuration(220L)
                .withEndAction { btn.visibility = View.GONE }
                .start()
        } else {
            btn.visibility = View.GONE
        }
    }

    private fun setupStrictHorizontalListener() {
        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(deg: Int) {
                if (deg == ORIENTATION_UNKNOWN) return
                val now = SystemClock.elapsedRealtime()
                val properlyHorizontal = deg in 72..108 || deg in 252..288
                val properlyUpright = deg <= 28 || deg >= 332

                if (properlyHorizontal && !isLandscape) {
                    portraitPendingSinceMs = 0L
                    if (landscapePendingSinceMs == 0L) {
                        landscapePendingSinceMs = now
                    } else if (now - landscapePendingSinceMs > 280L) {
                        landscapePendingSinceMs = 0L
                        runOnUiThread { showTiltLyricsButton() }
                    }
                } else if (properlyUpright && !isLandscape) {
                    landscapePendingSinceMs = 0L
                    if (portraitPendingSinceMs == 0L) {
                        portraitPendingSinceMs = now
                    } else if (now - portraitPendingSinceMs > 280L) {
                        portraitPendingSinceMs = 0L
                        runOnUiThread { hideTiltLyricsButton(animated = true) }
                    }
                } else if (properlyUpright && isLandscape) {
                    landscapePendingSinceMs = 0L
                    if (portraitPendingSinceMs == 0L) {
                        portraitPendingSinceMs = now
                    } else if (now - portraitPendingSinceMs > 300L) {
                        portraitPendingSinceMs = 0L
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    }
                } else {
                    landscapePendingSinceMs = 0L
                    portraitPendingSinceMs = 0L
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (WidgetState.isEndedUntilMusicPlays(this) || !isPhoneLocked() || !MediaListenerService.hasPlayableMedia(this)) {
            closeImmediately()
            return
        }
        applyImmersiveSystemBars()
        handler.postDelayed({ applyImmersiveSystemBars() }, 220L)
        isAlwaysOn = getSharedPreferences("lock_stay_on_prefs", Context.MODE_PRIVATE)
            .getBoolean("stay_on_enabled", false)
        val landscapeLyricsEnabled = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_LANDSCAPE_LYRICS).enabled
        if (isLandscape || (landscapeLyricsEnabled && !isPowerSaverActive() && !isAlwaysOn)) {
            orientationListener?.enable()
        } else {
            orientationListener?.disable()
        }
        setupTorchController()
        resetMediaUiCache()
        if (!isLandscape && appliedConfigGeneration != LockLayoutConfig.configGeneration) {
            buildPortraitLayout()
        } else {
            if (!isLandscape) {
                updateSwipePages(animated = false)
            }
            applyAlwaysOnUi(animate = false)
            if (lockWidgetHost != null && !isWidgetHostListening) {
                runCatching { lockWidgetHost?.startListening() }
                isWidgetHostListening = true
            }
        }
        if (isLyricMode && !isPowerSaverActive() && !isLandscape) {
            maybeFetchLyrics()
        }
        applyScreenTimeoutForMode()
        applyCustomPortraitLayout()
        bindDirectMediaCallbacks()
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        unbindDirectMediaCallbacks()
        orientationListener?.disable()
        compassWidgetBox?.deactivateToStandby()
        hideTiltLyricsButton(animated = false)
        handler.removeCallbacks(refreshRunnable)
        handler.removeCallbacks(mediaActionSyncRunnable)
        handler.removeCallbacks(amoledShiftRunnable)
        handler.removeCallbacks(alwaysOnSleepRunnable)
        handler.removeCallbacks(tiltLyricsHideRunnable)
        stopAutoBrightnessSensor()
        isAlwaysOnAwake = false
        unlockGlowAnimator?.cancel()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        restoreOriginalScreenTimeout()
        super.onPause()
        if (!isPhoneLocked()) {
            closeImmediately()
        }
    }

    override fun onStop() {
        super.onStop()
        if (isWidgetHostListening) {
            runCatching { lockWidgetHost?.stopListening() }
            isWidgetHostListening = false
        }
        if (isTorchCallbackRegistered) {
            runCatching { cameraManager?.unregisterTorchCallback(torchCallback) }
            isTorchCallbackRegistered = false
        }
        // Only close when actually unlocked: finishing while Power is turning off the screen
        // un-occludes the keyguard mid-sleep and causes Nothing OS to show the PIN screen.
        if (!isPhoneLocked()) {
            closeImmediately()
        }
    }

    override fun onDestroy() {
        isRunning = false
        if (activeInstance?.get() === this) {
            activeInstance = null
        }
        if (isWidgetHostListening) {
            runCatching { lockWidgetHost?.stopListening() }
            isWidgetHostListening = false
        }
        if (isTorchCallbackRegistered) {
            runCatching { cameraManager?.unregisterTorchCallback(torchCallback) }
            isTorchCallbackRegistered = false
        }
        orientationListener?.disable()
        compassWidgetBox?.deactivateToStandby()
        unbindDirectMediaCallbacks()
        unlockGlowAnimator?.cancel()
        handler.removeCallbacksAndMessages(null)
        stopAutoBrightnessSensor()
        isAlwaysOnAwake = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        restoreOriginalScreenTimeout()
        unregisterUnlockReceivers()
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false

        @Volatile
        private var activeInstance: java.lang.ref.WeakReference<LockScreenPlayerActivity>? = null

        fun notifyMediaChanged() {
            activeInstance?.get()?.let { act ->
                act.runOnUiThread {
                    if (act.isFinishing || act.isDestroyed || !act.isPhoneLocked()) {
                        act.closeImmediately()
                    } else {
                        act.renderUi()
                    }
                }
            }
        }

        fun closeIfRunning() {
            isRunning = false
            val act = activeInstance?.get()
            activeInstance = null
            if (act != null) {
                act.runOnUiThread {
                    act.closeImmediately()
                }
            }
        }
    }

    private fun applyScreenTimeoutForMode() {
        if (!Settings.System.canWrite(this)) return
        try {
        if (!isLyricMode && !isAlwaysOn) {
            val timeoutMs = if (WidgetState.isEcoMode(this)) 5000 else 10000
            if (WidgetState.getSavedOriginalTimeout(this) < 0) {
                val cur = Settings.System.getInt(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 30000)
                WidgetState.saveOriginalTimeout(this, cur)
            }
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, timeoutMs)
        } else {
            restoreOriginalScreenTimeout()
        }
        } catch (_: Exception) {
        }
    }

    private fun restoreOriginalScreenTimeout() {
        if (!Settings.System.canWrite(this)) return
        val orig = WidgetState.getSavedOriginalTimeout(this)
        if (orig > 0) {
            try {
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, orig)
                WidgetState.saveOriginalTimeout(this, -1)
            } catch (_: Exception) {
            }
        }
    }

    private fun updateSwipePages(animated: Boolean = false) {
        val norm = normalContainer
        val lyr = lyricContainer
        if (!animated || norm == null || lyr == null) {
            if (isLyricMode) {
                norm?.visibility = View.GONE
                lyr?.visibility = View.VISIBLE
                lyr?.alpha = 1f
                lyr?.translationX = 0f
            } else {
                norm?.visibility = View.VISIBLE
                norm?.alpha = 1f
                norm?.translationX = 0f
                lyr?.visibility = View.GONE
            }
            return
        }
        val incoming: View = if (isLyricMode) lyr else norm
        val outgoing: View = if (isLyricMode) norm else lyr
        val dir = if (isLyricMode) 1f else -1f

        outgoing.animate().cancel()
        outgoing.animate()
            .alpha(0f)
            .translationX(-dir * dp(28))
            .setDuration(240L)
            .setInterpolator(nothingEaseOut)
            .withEndAction {
                outgoing.visibility = View.GONE
                outgoing.alpha = 1f
                outgoing.translationX = 0f
            }
            .start()

        incoming.animate().cancel()
        incoming.visibility = View.VISIBLE
        incoming.alpha = 0f
        incoming.translationX = dir * dp(28)
        incoming.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(340L)
            .setInterpolator(nothingEaseOut)
            .start()
    }

    private fun attachClockTouchGestures(view: View) {
        var downRawX = 0f
        var downRawY = 0f
        var swipedThisTouch = false
        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onLongPress(e: MotionEvent) {
                HapticHelper.heavy(this@LockScreenPlayerActivity, view)
                isClockThemeEdit = true
                swipedThisTouch = true
                applyClockThemeUi()
                handler.removeCallbacks(clockThemeAutoHideRunnable)
                handler.postDelayed(clockThemeAutoHideRunnable, 6000L)
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (!isClockThemeEdit || swipedThisTouch) return false
                val startX = e1?.rawX ?: downRawX
                val dx = e2.rawX - startX
                if (abs(dx) > dp(24) && abs(velocityX) > 120f) {
                    swipedThisTouch = true
                    cycleClockTheme(if (dx < 0) 1 else -1)
                    return true
                }
                return false
            }
        })
        view.isClickable = true
        view.isLongClickable = true
        view.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    swipedThisTouch = false
                    if (isClockThemeEdit) {
                        handler.removeCallbacks(clockThemeAutoHideRunnable)
                        handler.postDelayed(clockThemeAutoHideRunnable, 6000L)
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isClockThemeEdit && !swipedThisTouch) {
                        val dx = ev.rawX - downRawX
                        val dy = ev.rawY - downRawY
                        if (abs(dx) > dp(42) && abs(dx) > abs(dy) * 1.25f) {
                            swipedThisTouch = true
                            cycleClockTheme(if (dx < 0) 1 else -1)
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    clockTouchActive = false
                }
            }
            detector.onTouchEvent(ev)
            true
        }
    }

    private fun exitClockThemeEdit() {
        if (!isClockThemeEdit) return
        isClockThemeEdit = false
        handler.removeCallbacks(clockThemeAutoHideRunnable)
        applyClockThemeUi()
    }

    private fun cycleClockTheme(delta: Int) {
        val themes = LockLayoutConfig.clockThemes()
        val cur = WidgetState.getClockTheme(this).mod(themes.size)
        val next = (cur + delta).mod(themes.size)
        WidgetState.setClockTheme(this, next)
        HapticHelper.tick(this, clockBox)
        lastAppliedClockTheme = -1
        applyClockThemeUi()
        handler.removeCallbacks(clockThemeAutoHideRunnable)
        handler.postDelayed(clockThemeAutoHideRunnable, 6000L)
    }

    private fun applyClockThemeUi(now: Date = Date()) {
        val themes = LockLayoutConfig.clockThemes()
        val idx = WidgetState.getClockTheme(this).mod(themes.size)
        val theme = themes[idx]
        val clockCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_CLOCK)
        val (k, t) = LockLayoutConfig.renderClockViews(
            context = this,
            themeIndex = idx,
            now = now,
            lastKey = lastClockKey,
            lastAppliedTheme = lastAppliedClockTheme,
            imgDateDots = imgClockDateDots,
            txtDate = txtClockDate,
            imgTimeDots = imgClockTimeDots,
            txtTime = txtClockTime,
            accentColor = clockCfg.accentColor
        )
        if (lastClockKey != k || lastAppliedClockTheme != t) {
            lastClockKey = k
            lastAppliedClockTheme = t
        }
        miniClockBox?.takeIf { it.visibility == View.VISIBLE }?.let { box ->
            val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_MINI_CLOCK)
            NothingWidgetsFactory.updateMiniClockWidget(box, now, cfg.aodMode, accentColor = cfg.accentColor)
        }
        calendarWidgetBox?.takeIf { it.visibility == View.VISIBLE }?.let { box ->
            val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_CALENDAR)
            NothingWidgetsFactory.updateCalendarWidget(box, now, cfg.aodMode, accentColor = cfg.accentColor)
        }
        monthCalendarWidgetBox?.takeIf { it.visibility == View.VISIBLE }?.let { box ->
            val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_MONTH_CALENDAR)
            NothingWidgetsFactory.updateMonthCalendarWidget(box, now, cfg.aodMode, accentColor = cfg.accentColor)
        }
        screenTimeWidgetBox?.takeIf { it.visibility == View.VISIBLE }?.let { box ->
            val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_SCREENTIME)
            NothingWidgetsFactory.updateScreenTimeWidget(this, box, cfg.aodMode, accentColor = cfg.accentColor)
        }
        dayProgressWidgetBox?.takeIf { it.visibility == View.VISIBLE }?.let { box ->
            val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_DAY_PROGRESS)
            NothingWidgetsFactory.updateDayProgressWidget(box, now, cfg.aodMode, accentColor = cfg.accentColor)
        }
        batteryRingWidgetBox?.takeIf { it.visibility == View.VISIBLE }?.let { box ->
            val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_BATTERY_RING)
            NothingWidgetsFactory.updateBatteryRingWidget(this, box, cfg.aodMode, accentColor = cfg.accentColor)
        }
        compassWidgetBox?.takeIf { it.visibility == View.VISIBLE }?.let { box ->
            val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_COMPASS)
            box.aodMode = cfg.aodMode
            box.accentColor = cfg.accentColor
        }
        flappyWidgetBox?.takeIf { it.visibility == View.VISIBLE }?.let { box ->
            val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_FLAPPY)
            box.aodMode = cfg.aodMode
            box.accentColor = cfg.accentColor
        }
        snakeWidgetBox?.takeIf { it.visibility == View.VISIBLE }?.let { box ->
            val cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_SNAKE)
            box.aodMode = cfg.aodMode
            box.accentColor = cfg.accentColor
        }
        clockBox?.background = null

        if (isClockThemeEdit) {
            txtClockThemeHint?.text = "‹  ${idx + 1}/${themes.size}  ${theme.name.uppercase(Locale.getDefault())}  ›"
            txtClockThemeHint?.visibility = View.VISIBLE
        } else {
            txtClockThemeHint?.visibility = View.GONE
        }
    }

    private fun resetMediaUiCache() {
        lastArtRef = null
        lastCleanArtRef = null
        hasRenderedArtOnce = false
        lastSongUi = ""
        lastArtistUi = ""
        lastPlayUi = null
    }

    private fun scheduleMediaActionSync() {
        handler.removeCallbacks(mediaActionSyncRunnable)
        handler.post(mediaActionSyncRunnable)
        handler.postDelayed(mediaActionSyncRunnable, 150L)
        handler.postDelayed(mediaActionSyncRunnable, 450L)
        handler.postDelayed(mediaActionSyncRunnable, 900L)
    }

    private fun syncAndRenderFromController(controller: MediaController?) {
        if (controller != null) {
            MediaListenerService.syncFromControllerSnapshot(this, controller)
        }
        renderUi()
    }

    private fun bindDirectMediaCallbacks() {
        if (!MediaListenerService.isEnabled(this)) return
        val manager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
        val component = ComponentName(this, MediaListenerService::class.java)
        if (boundSessionManager !== manager) {
            try {
                boundSessionManager?.removeOnActiveSessionsChangedListener(directSessionsListener)
            } catch (_: Exception) {
            }
            boundSessionManager = manager
            try {
                manager.addOnActiveSessionsChangedListener(directSessionsListener, component, handler)
            } catch (_: SecurityException) {
            }
        }
        val active = MediaListenerService.getActiveController(this)
        if (boundController?.sessionToken != active?.sessionToken) {
            try {
                boundController?.unregisterCallback(directSessionCallback)
            } catch (_: Exception) {
            }
            boundController = active
            if (active != null) {
                try {
                    active.registerCallback(directSessionCallback, handler)
                } catch (_: Exception) {
                }
            }
        }
        if (active != null) {
            MediaListenerService.syncFromControllerSnapshot(this, active)
        }
    }

    private fun unbindDirectMediaCallbacks() {
        try {
            boundController?.unregisterCallback(directSessionCallback)
        } catch (_: Exception) {
        }
        boundController = null
        try {
            boundSessionManager?.removeOnActiveSessionsChangedListener(directSessionsListener)
        } catch (_: Exception) {
        }
        boundSessionManager = null
    }

    private fun renderUi() {
        if (isFinishing || isDestroyed || !isPhoneLocked()) {
            closeImmediately()
            return
        }
        SleepTimerController.checkAndExpireIfDue(this)
        val controller = MediaListenerService.refreshFromActiveSession(this)
        val now = Date()
        applyClockThemeUi(now)

        if (!hasRenderedArtOnce || lastArtRef !== WidgetState.albumArt) {
            lastArtRef = WidgetState.albumArt
            imgCardBackdrop?.setImageBitmap(
                DotMatrixRenderer.renderAppleGradientBackdrop(WidgetState.albumArt, 540, 360)
            )
        }
        if (!hasRenderedArtOnce || lastCleanArtRef !== WidgetState.albumArt) {
            lastCleanArtRef = WidgetState.albumArt
            imgAlbum.setImageBitmap(DotMatrixRenderer.renderCleanRoundedArt(WidgetState.albumArt, 320, 250))
        }
        hasRenderedArtOnce = true

        if (lastSongUi != WidgetState.songTitle) {
            lastSongUi = WidgetState.songTitle
            txtSong?.text = WidgetState.songTitle
        }
        if (lastArtistUi != WidgetState.artistName) {
            lastArtistUi = WidgetState.artistName
            txtArtist?.text = WidgetState.artistName
        }
        if (lastPlayUi != WidgetState.isPlaying) {
            lastPlayUi = WidgetState.isPlaying
            btnPlayPause?.setImageResource(if (WidgetState.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        }
        val routeText = resolveActiveRouteName()
        if (lastOutputRouteUi != routeText) {
            lastOutputRouteUi = routeText
            txtOutputPill?.text = routeText
        }

        val timerOn = WidgetState.isTimerEnabled(this)
        val ecoOn = isPowerSaverActive()
        val deskSavingOn = ecoOn || (isAlwaysOn && !isAlwaysOnAwake)
        val cardCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_CARD)
        val ecoCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_ECO)
        val timerCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_TIMER)
        val innerToggles = LockLayoutConfig.getCardInnerToggles(this)
        val cardDarkMode = deskSavingOn || cardCfg.aodMode
        val cardVisualKey = "$cardDarkMode|$ecoOn|$timerOn|${cardCfg.accentColor}|${cardCfg.aodMode}|" +
            "${ecoCfg.accentColor}|${ecoCfg.aodMode}|${timerCfg.accentColor}|${timerCfg.aodMode}|" +
            "${innerToggles.outputColor}|${innerToggles.outputAod}"
        if (lastAppliedCardVisualKey != cardVisualKey) {
            lastAppliedCardVisualKey = cardVisualKey

            imgCardBackdrop?.visibility = if (cardDarkMode) View.GONE else View.VISIBLE
            imgAlbum.visibility = if (deskSavingOn) View.GONE else View.VISIBLE

            val ecoActiveBg = ecoCfg.accentColor
            btnPowerSaver?.background = when {
                ecoOn -> pillDrawable(ecoActiveBg)
                ecoCfg.aodMode -> GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(Color.BLACK)
                    setStroke(dp(1), if (ecoCfg.accentColor != Color.WHITE) ecoCfg.accentColor else 0x44FFFFFF)
                }
                else -> pillDrawable(0x2EFFFFFF)
            }
            imgPowerSaver?.setColorFilter(
                if (ecoOn) LockLayoutConfig.contrastIconColor(ecoActiveBg) else ecoCfg.accentColor
            )

            val timerActiveBg = timerCfg.accentColor
            imgTimerCenter?.setImageResource(R.drawable.ic_sleep_timer)
            imgTimerCenter?.setColorFilter(
                if (timerOn) LockLayoutConfig.contrastIconColor(timerActiveBg) else timerCfg.accentColor
            )

            // Pitch-black AMOLED card/pills for Eco or AOD mode
            cardContainer?.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(if (cardDarkMode) Color.BLACK else Color.parseColor("#141414"))
                if (cardCfg.accentColor != Color.WHITE) {
                    setStroke(dp(1), cardCfg.accentColor)
                } else if (cardCfg.aodMode && !ecoOn) {
                    setStroke(dp(1), 0x36FFFFFF)
                }
            }
            txtOutputPill?.apply {
                background = when {
                    ecoOn -> getDrawable(R.drawable.pill_eco_bg)
                    innerToggles.outputAod -> GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 999f
                        setColor(Color.BLACK)
                        setStroke(dp(1), if (innerToggles.outputColor != Color.WHITE) innerToggles.outputColor else 0x44FFFFFF)
                    }
                    else -> pillDrawable(0x33FFFFFF)
                }
                setTextColor(
                    when {
                        innerToggles.outputColor != Color.WHITE -> innerToggles.outputColor
                        cardDarkMode || innerToggles.outputAod -> 0xFF9C9C9C.toInt()
                        else -> Color.WHITE
                    }
                )
            }
            btnTimerToggle?.background = when {
                timerOn && ecoOn -> pillDrawable(if (timerActiveBg != Color.WHITE) timerActiveBg else 0xFF9E9E9E.toInt())
                timerOn -> pillDrawable(timerActiveBg)
                ecoOn || timerCfg.aodMode -> GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(Color.BLACK)
                    setStroke(dp(1), if (timerCfg.accentColor != Color.WHITE) timerCfg.accentColor else 0x44FFFFFF)
                }
                else -> pillDrawable(0x33FFFFFF)
            }
            btnPlayPause?.background = if (cardDarkMode) getDrawable(R.drawable.pill_eco_bg) else pillDrawable(0x38FFFFFF)
            seekBar?.apply {
                val fg = when {
                    cardCfg.accentColor != Color.WHITE -> cardCfg.accentColor
                    cardDarkMode -> 0xFF8C8C8C.toInt()
                    else -> Color.WHITE
                }
                progressTintList = ColorStateList.valueOf(fg)
                thumbTintList = ColorStateList.valueOf(fg)
            }
        }

        if (ecoOn && isLyricMode) {
            isLyricMode = false
            updateSwipePages()
        }
        val s0Cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_1)
        val s1Cfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_2)
        val clockCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_CLOCK)
        val miniCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_MINI_CLOCK)
        val calCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_CALENDAR)
        val monthCalCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_MONTH_CALENDAR)
        val stCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_SCREENTIME)
        val dayProgCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_DAY_PROGRESS)
        val batRingCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_BATTERY_RING)
        val compCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_COMPASS)
        val flappyCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_FLAPPY)
        val snakeCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_WIDGET_SNAKE)
        val unlockCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_UNLOCK)
        val batCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_BATTERY)
        val stayCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_STAY_ON)
        val torchCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_TORCH)
        val muteCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_MUTE)
        val ecoScale = if (ecoOn) 0.65f else 1f

        imgCardBackdrop?.visibility = if (ecoOn || cardCfg.aodMode) View.GONE else View.VISIBLE
        imgAlbum.visibility = if (ecoOn) View.GONE else View.VISIBLE
        imgAlbum.alpha = if (cardCfg.aodMode) 0.45f else 1f
        widgetSlot0Container?.visibility = if (!ecoOn && s0Cfg.enabled) View.VISIBLE else View.GONE
        widgetSlot1Container?.visibility = if (!ecoOn && s1Cfg.enabled) View.VISIBLE else View.GONE

        clockBox?.alpha = (clockCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        miniClockBox?.alpha = (miniCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        calendarWidgetBox?.alpha = (calCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        monthCalendarWidgetBox?.alpha = (monthCalCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        screenTimeWidgetBox?.alpha = (stCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        dayProgressWidgetBox?.alpha = (dayProgCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        batteryRingWidgetBox?.alpha = (batRingCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        compassWidgetBox?.alpha = (compCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        flappyWidgetBox?.alpha = (flappyCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        snakeWidgetBox?.alpha = (snakeCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        cardContainer?.alpha = (cardCfg.alpha * if (ecoOn) 0.85f else 1f).coerceIn(0.05f, 1f)
        widgetSlot0Container?.alpha = s0Cfg.alpha.coerceIn(0.05f, 1f)
        widgetSlot1Container?.alpha = s1Cfg.alpha.coerceIn(0.05f, 1f)
        btnUnlockContainer?.alpha = (unlockCfg.alpha * if (ecoOn) 0.55f else 1f).coerceIn(0.05f, 1f)
        txtBottomBattery?.alpha = (batCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        btnTorchContainer?.alpha = (torchCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        btnMuteContainer?.alpha = (muteCfg.alpha * ecoScale).coerceIn(0.05f, 1f)
        updateTorchMuteUi()
        if (!isAlwaysOn) {
            btnAlwaysOn?.alpha = (stayCfg.alpha * 0.85f).coerceIn(0.05f, 1f)
            if (stayCfg.accentColor != Color.WHITE) {
                btnAlwaysOn?.setTextColor(stayCfg.accentColor)
            }
        }
        val uColor = unlockCfg.accentColor
        if (lastUnlockBgColor != uColor) {
            lastUnlockBgColor = uColor
            btnUnlockRef?.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.argb(95, Color.red(uColor), Color.green(uColor), Color.blue(uColor)),
                    Color.argb(28, Color.red(uColor), Color.green(uColor), Color.blue(uColor)),
                    0x00000000
                )
            ).apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(26).toFloat()
            }
        }
        btnTimerTopContainer?.alpha = timerCfg.alpha.coerceIn(0.05f, 1f)
        btnPowerSaver?.alpha = ecoCfg.alpha.coerceIn(0.05f, 1f)
        txtOutputPill?.alpha = innerToggles.outputAlpha.coerceIn(0.05f, 1f)
        txtSong?.alpha = if (cardDarkMode) 0.72f else 1f
        txtArtist?.alpha = if (cardDarkMode) 0.60f else 1f
        if (lastAppliedEcoAnim != deskSavingOn) {
            lastAppliedEcoAnim = deskSavingOn
            if (deskSavingOn) {
                unlockGlowAnimator?.cancel()
                btnUnlockRef?.alpha = 0.20f
                if (!isLandscape) orientationListener?.disable()
            } else {
                unlockGlowAnimator?.start()
                val landscapeLyricsEnabled = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_LANDSCAPE_LYRICS).enabled
                if (isLandscape || landscapeLyricsEnabled) orientationListener?.enable()
            }
        }
        if (lastAppliedEcoBrightness != deskSavingOn) {
            lastAppliedEcoBrightness = deskSavingOn
            val minRefreshMode = if (deskSavingOn) display?.supportedModes?.minByOrNull { it.refreshRate } else null
            window.attributes = window.attributes.apply {
                screenBrightness = resolveDeskTargetBrightness()
                preferredDisplayModeId = minRefreshMode?.modeId ?: 0
            }
            if (deskSavingOn) startAutoBrightnessSensorIfNeeded() else stopAutoBrightnessSensor()
        }

        val duration = controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        trackDurationMs = duration
        val state = controller?.playbackState
        var pos = 0L
        if (duration > 0L && state != null) {
            pos = state.position
            if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0L) {
                val elapsed = SystemClock.elapsedRealtime() - state.lastPositionUpdateTime
                pos += (elapsed * state.playbackSpeed).toLong()
            }
            if (!isUserSeeking) {
                val nextProg = ((pos.toFloat() / duration.toFloat()) * 1000f).toInt().coerceIn(0, 1000)
                if (lastSeekBarProgress != nextProg) {
                    lastSeekBarProgress = nextProg
                    seekBar?.progress = nextProg
                }
            }
        }
        val curStr = formatTime(pos)
        if (lastTimeCurStr != curStr) {
            lastTimeCurStr = curStr
            txtTimeCur?.text = curStr
        }
        val totalStr = formatTime(duration)
        if (lastTimeTotalStr != totalStr) {
            lastTimeTotalStr = totalStr
            txtTimeTotal?.text = totalStr
        }

        txtBottomBattery?.let { batView ->
            val nowMs = SystemClock.elapsedRealtime()
            val batteryIntervalMs = if (ecoOn) 60_000L else 15_000L
            if (cachedBatteryPct < 0 || nowMs - lastBatteryCheckMs >= batteryIntervalMs) {
                lastBatteryCheckMs = nowMs
                val batIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                cachedBatteryPct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else -1
                cachedBatteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            }
            val nextBatText = if (cachedBatteryPct >= 0) "$cachedBatteryPct%" else ""
            if (lastBatteryText != nextBatText) {
                lastBatteryText = nextBatText
                batView.text = nextBatText
            }
            batView.setTextColor(
                when {
                    batCfg.accentColor != Color.WHITE -> batCfg.accentColor
                    ecoOn -> 0xFF6E6E74.toInt()
                    cachedBatteryCharging -> 0xFFD8D8E0.toInt()
                    else -> 0xFFA0A0A8.toInt()
                }
            )
        }

        if (!ecoOn && (isLyricMode || isLandscape)) {
            maybeFetchLyrics()
            updateLyricsDisplay(pos)
        }
    }

    private fun isPowerSaverActive(): Boolean {
        return WidgetState.isEcoMode(this)
    }

    private fun togglePowerSaver() {
        UltraEcoController.toggle(this)
        applyScreenTimeoutForMode()
        renderUi()
    }

    private fun resolveActiveRouteName(): String {
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastRouteCheckMs < 4000L) return cachedRouteName
        lastRouteCheckMs = nowMs
        var name = "Phone"
        try {
            val routes = MediaRouter2.getInstance(this).systemController.selectedRoutes
            if (routes.isNotEmpty()) {
                val active = routes.first()
                val id = active.id
                val rawName = active.name?.toString()?.trim().orEmpty()
                name = when {
                    id.contains("BUILTIN_SPEAKER", ignoreCase = true) ||
                        active.type == MediaRoute2Info.TYPE_BUILTIN_SPEAKER ||
                        rawName.equals("Phone", ignoreCase = true) ||
                        rawName.equals("This phone", ignoreCase = true) -> "Phone"
                    rawName.contains("OnePlus", ignoreCase = true) || rawName.contains("1+", ignoreCase = true) -> "OnePlus"
                    rawName.isNotBlank() -> rawName
                    else -> "Phone"
                }
            }
        } catch (_: Exception) {
        }
        cachedRouteName = name
        return name
    }

    private fun maybeFetchLyrics() {
        val artist = WidgetState.artistName
        val title = WidgetState.songTitle
        if (title.isBlank() || title == "Unknown Track") return
        val controller = MediaListenerService.getActiveController(this)
        val sessionToken = LocalLyricsFinder.getSessionLyricToken(controller)
        val key = "$artist|$title"
        if (key == lastLyricsKey && (sessionToken.isEmpty() || sessionToken == lastSessionLyricToken)) {
            return
        }
        lastLyricsKey = key
        lastSessionLyricToken = sessionToken
        lastHighlightedIndex = -1
        parsedLyrics = emptyList()
        plainLyricsText = ""
        showPlainOrStatusLyrics("Loading lyrics...")

        val durationSnapshot = trackDurationMs
        val appCtx = applicationContext
        thread {
            val local = LocalLyricsFinder.find(appCtx, controller, artist, title)
            if (local != null) {
                applyResolvedLyrics(key, sessionToken, local)
                return@thread
            }

            if (LocalLyricsFinder.isNetworkAvailable(appCtx)) {
                val online = LocalLyricsFinder.fetchAndSaveOnline(appCtx, artist, title, durationSnapshot)
                if (online != null) {
                    applyResolvedLyrics(key, sessionToken, online)
                } else {
                    handler.post {
                        if (key == lastLyricsKey && sessionToken == lastSessionLyricToken) {
                            showPlainOrStatusLyrics("No exact lyrics found for this track")
                        }
                    }
                }
            } else {
                handler.post {
                    if (key == lastLyricsKey && sessionToken == lastSessionLyricToken) {
                        val msg = if (!LocalLyricsFinder.hasAudioReadPermission(appCtx)) {
                            "Lyrics unavailable offline.\nGrant Audio Files permission in app to extract local lyrics."
                        } else {
                            "Lyrics unavailable offline"
                        }
                        showPlainOrStatusLyrics(msg)
                    }
                }
            }
        }
    }

    private fun applyResolvedLyrics(key: String, sessionToken: String, res: LocalLyricsFinder.Result) {
        val lines = parseLrc(res.syncedLrc)
        val fallbackPlain = cleanPlainLyrics(res.plainText.ifBlank { res.syncedLrc })
        handler.post {
            if (key == lastLyricsKey && sessionToken == lastSessionLyricToken) {
                parsedLyrics = lines
                plainLyricsText = fallbackPlain.ifBlank { "No lyrics found" }
                if (lines.isNotEmpty()) {
                    rebuildLyricLineViews(lines)
                    updateLyricsDisplay(getCurrentPlaybackPositionMs())
                } else {
                    showPlainOrStatusLyrics(plainLyricsText)
                }
            }
        }
    }

    private fun getCurrentPlaybackPositionMs(): Long {
        val state = MediaListenerService.getActiveController(this)?.playbackState ?: return 0L
        var pos = state.position
        if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0L) {
            pos += ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
        }
        return pos.coerceAtLeast(0L)
    }

    private fun showPlainOrStatusLyrics(text: String) {
        val container = lyricLinesLayout
        lyricLineViews.clear()
        if (container == null) {
            txtLyrics.text = text
            return
        }
        container.removeAllViews()
        txtLyrics.text = text
        container.addView(txtLyrics)
    }

    private fun rebuildLyricLineViews(lines: List<LyricLine>) {
        val container = lyricLinesLayout ?: return
        container.removeAllViews()
        lyricLineViews.clear()
        val baseSize = if (isLandscape) 17.5f else 13.5f
        val vPad = if (isLandscape) dp(9) else dp(6)

        for (line in lines) {
            val tv = TextView(this).apply {
                text = line.text
                textSize = baseSize
                gravity = Gravity.CENTER
                setTextColor(0x55FFFFFF)
                alpha = 0.35f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(12), vPad, dp(12), vPad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = if (isLandscape) dp(4) else dp(2)
                }
            }
            lyricLineViews.add(tv)
            container.addView(tv)
        }
    }

    private fun cleanPlainLyrics(raw: String): String {
        if (raw.isBlank()) return ""
        return LocalLyricsFinder.normalizeLyricText(raw)
            .replace(Regex("\\[(?:\\d+:)?\\d{1,3}:\\d{2}(?:[.:]\\d+)?]"), "")
            .replace(Regex("\\[(?:ti|ar|al|au|by|offset|re|ve|length):[^\\]]*]", RegexOption.IGNORE_CASE), "")
            .lines()
            .joinToString("\n") { it.trim() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun parseLrc(lrc: String): List<LyricLine> {
        if (lrc.isBlank()) return emptyList()
        val normalized = LocalLyricsFinder.normalizeLyricText(lrc)
            .replace(Regex("\\[(?:ti|ar|al|au|by|offset|re|ve|length):[^\\]]*]", RegexOption.IGNORE_CASE), "")
        val tsRegex = Regex("\\[(?:(\\d+):)?(\\d{1,3}):(\\d{2})(?:[.:](\\d+))?]")
        val matches = tsRegex.findAll(normalized).toList()
        if (matches.isEmpty()) return emptyList()

        val out = mutableListOf<LyricLine>()
        val pendingStamps = mutableListOf<Long>()
        for (i in matches.indices) {
            val m = matches[i]
            val hr = m.groupValues[1].toLongOrNull() ?: 0L
            val min = m.groupValues[2].toLongOrNull() ?: 0L
            val sec = m.groupValues[3].toLongOrNull() ?: 0L
            val sub = m.groupValues[4]
            val msPart = when {
                sub.isEmpty() -> 0L
                sub.length == 1 -> (sub.toLongOrNull() ?: 0L) * 100L
                sub.length == 2 -> (sub.toLongOrNull() ?: 0L) * 10L
                else -> sub.take(3).toLongOrNull() ?: 0L
            }
            val timeMs = ((hr * 60L + min) * 60L + sec) * 1000L + msPart
            pendingStamps.add(timeMs)

            val segStart = m.range.last + 1
            val segEnd = if (i + 1 < matches.size) matches[i + 1].range.first else normalized.length
            val chunk = normalized.substring(segStart, segEnd)
                .trim()
                .replace(Regex("\\s+"), " ")
                .trim()

            // Support stacked LRC timestamps like [00:15.00][01:20.00]Chorus line
            if (chunk.isNotEmpty()) {
                for (stamp in pendingStamps) {
                    out.add(LyricLine(stamp, chunk))
                }
                pendingStamps.clear()
            } else if (segStart < segEnd && normalized.substring(segStart, segEnd).contains('\n')) {
                pendingStamps.clear()
            }
        }
        out.sortBy { it.timeMs }
        return out
    }

    private fun updateLyricsDisplay(posMs: Long) {
        if (parsedLyrics.isNotEmpty() && lyricLineViews.size == parsedLyrics.size) {
            val idx = parsedLyrics.indexOfLast { it.timeMs <= posMs }.coerceAtLeast(0)
            if (idx != lastHighlightedIndex) {
                lastHighlightedIndex = idx
                val interp = DecelerateInterpolator()
                for (i in lyricLineViews.indices) {
                    val tv = lyricLineViews[i]
                    val dist = abs(i - idx)
                    if (i == idx) {
                        tv.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                        tv.setTextColor(Color.WHITE)
                        tv.setShadowLayer(16f, 0f, 0f, 0x88FFFFFF.toInt())
                        tv.animate().cancel()
                        tv.animate()
                            .scaleX(1.09f)
                            .scaleY(1.09f)
                            .alpha(1.0f)
                            .setDuration(300L)
                            .setInterpolator(interp)
                            .start()
                    } else {
                        tv.paint.shader = null
                        tv.setShadowLayer(0f, 0f, 0f, 0)
                        tv.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                        val targetAlpha = if (dist == 1) 0.52f else 0.24f
                        val targetScale = if (dist == 1) 1.0f else 0.95f
                        tv.animate().cancel()
                        tv.animate()
                            .scaleX(targetScale)
                            .scaleY(targetScale)
                            .alpha(targetAlpha)
                            .setDuration(260L)
                            .setInterpolator(interp)
                            .start()
                    }
                }

                val activeTv = lyricLineViews[idx]
                activeTv.post {
                    val containerH = lyricContainer?.height ?: 0
                    val y = (activeTv.top - ((containerH - activeTv.height) * 0.42f).toInt()).coerceAtLeast(0)
                    lyricContainer?.smoothScrollTo(0, y)
                }
            }

            // Live vocal sweep shimmer across the currently playing lyric sentence
            val activeTv = lyricLineViews[idx]
            val w = activeTv.width.toFloat()
            if (w > 20f) {
                val startMs = parsedLyrics[idx].timeMs
                val endMs = if (idx + 1 < parsedLyrics.size) {
                    parsedLyrics[idx + 1].timeMs
                } else {
                    trackDurationMs.coerceAtLeast(startMs + 4000L)
                }
                val dur = (endMs - startMs).coerceAtLeast(900L).toFloat()
                val progress = ((posMs - startMs).toFloat() / dur).coerceIn(0.06f, 1.0f)
                val edge = (progress + 0.14f).coerceAtMost(1.0f)
                val isRtlLine = containsRtlScript(parsedLyrics[idx].text)
                activeTv.paint.shader = LinearGradient(
                    if (isRtlLine) w else 0f,
                    0f,
                    if (isRtlLine) 0f else w,
                    0f,
                    intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0x85FFFFFF.toInt(), 0x70FFFFFF),
                    floatArrayOf(0f, progress, edge, 1f),
                    Shader.TileMode.CLAMP
                )
                activeTv.invalidate()
            }
        } else if (plainLyricsText.isNotEmpty() && txtLyrics.text != plainLyricsText) {
            showPlainOrStatusLyrics(plainLyricsText)
        }
    }

    private fun containsRtlScript(text: String): Boolean {
        for (i in 0 until text.length) {
            val dir = Character.getDirectionality(text[i])
            if (dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
                dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
            ) {
                return true
            }
        }
        return false
    }

    private fun setupTorchController() {
        val cm = getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        cameraManager = cm
        torchCameraId = runCatching {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
        if (torchCameraId != null && !isTorchCallbackRegistered) {
            runCatching {
                cm.registerTorchCallback(torchCallback, handler)
                isTorchCallbackRegistered = true
            }
        }
    }

    private fun toggleTorch() {
        val cm = cameraManager ?: (getSystemService(Context.CAMERA_SERVICE) as? CameraManager)?.also { cameraManager = it } ?: return
        val id = torchCameraId ?: runCatching {
            cm.cameraIdList.firstOrNull { cid ->
                cm.getCameraCharacteristics(cid).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()?.also { torchCameraId = it } ?: return

        val next = !isTorchOn
        runCatching {
            cm.setTorchMode(id, next)
            isTorchOn = next
            updateTorchMuteUi()
        }
    }

    private fun isAudioMuted(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        return am.isStreamMute(AudioManager.STREAM_MUSIC) ||
            am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
    }

    private fun toggleMediaMute() {
        val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        if (isAudioMuted()) {
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0) }
            if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                val restore = WidgetState.getPreMuteVolume(this).takeIf { it > 0 } ?: (maxVol / 3).coerceAtLeast(1)
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, restore.coerceIn(1, maxVol), 0) }
            }
        } else {
            if (curVol > 0) WidgetState.savePreMuteVolume(this, curVol)
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0) }
            if (!am.isStreamMute(AudioManager.STREAM_MUSIC) && am.getStreamVolume(AudioManager.STREAM_MUSIC) > 0) {
                runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0) }
            }
        }
        updateTorchMuteUi()
        MusicWidgetProvider.updateAllWidgets(this)
    }

    private fun updateTorchMuteUi() {
        val torchCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_TORCH)
        val muteCfg = LockLayoutConfig.getElement(this, LockLayoutConfig.ELEM_MUTE)
        val torchActiveColor = torchCfg.accentColor
        val muted = isAudioMuted()
        val muteActiveColor = muteCfg.accentColor
        val visualKey = "$isTorchOn|${torchCfg.aodMode}|$torchActiveColor|$muted|${muteCfg.aodMode}|$muteActiveColor"
        if (visualKey == lastTorchMuteVisualKey) return
        lastTorchMuteVisualKey = visualKey

        btnTorchContainer?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            when {
                isTorchOn -> {
                    setColor(torchActiveColor)
                }
                torchCfg.aodMode -> {
                    setColor(Color.BLACK)
                    setStroke(dp(1), if (torchActiveColor != Color.WHITE) torchActiveColor else 0x48FFFFFF)
                }
                else -> {
                    setColor(0xFF16161B.toInt())
                    setStroke(dp(1), if (torchActiveColor != Color.WHITE) torchActiveColor else 0x33FFFFFF)
                }
            }
        }
        imgTorchIcon?.setColorFilter(
            if (isTorchOn) LockLayoutConfig.contrastIconColor(torchActiveColor) else torchActiveColor
        )

        btnMuteContainer?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            when {
                muted -> {
                    setColor(muteActiveColor)
                }
                muteCfg.aodMode -> {
                    setColor(Color.BLACK)
                    setStroke(dp(1), if (muteActiveColor != Color.WHITE) muteActiveColor else 0x48FFFFFF)
                }
                else -> {
                    setColor(0xFF16161B.toInt())
                    setStroke(dp(1), if (muteActiveColor != Color.WHITE) muteActiveColor else 0x33FFFFFF)
                }
            }
        }
        imgMuteIcon?.setImageResource(if (muted) R.drawable.ic_mute_dot else R.drawable.ic_sound_dot)
        imgMuteIcon?.setColorFilter(
            if (muted) LockLayoutConfig.contrastIconColor(muteActiveColor) else muteActiveColor
        )
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return "$m:${if (s < 10) "0$s" else "$s"}"
    }

    private fun sendWidgetAction(action: String) {
        sendBroadcast(Intent(this, MusicWidgetProvider::class.java).apply { this.action = action })
    }
}
