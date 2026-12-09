package com.personal.nothingmusicwidget

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.AlarmManager
import android.app.Dialog
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.MediaMetadata
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.media.session.PlaybackState
import android.os.BatteryManager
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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.sqrt

class LockScreenPlayerActivity : AppCompatActivity() {

    private data class LyricLine(val timeMs: Long, val text: String)

    private data class ClockTheme(
        val name: String,
        val timeFont: Typeface,
        val dateFont: Typeface,
        val timeSizeSp: Float,
        val dateSizeSp: Float,
        val timeColor: Int,
        val dateColor: Int,
        val timeLetterSpacing: Float,
        val dateLetterSpacing: Float,
        val datePattern: String,
        val uppercaseDate: Boolean,
        val datePrefix: String,
        val dateSuffix: String,
        val datePillBg: Boolean,
        val boxOutline: Boolean,
        val stackedTime: Boolean = false,
        val dotTime: Boolean = false,
        val dotDate: Boolean = false,
        val squareDots: Boolean = false,
        val hollowDots: Boolean = false,
        val dateInvertedPill: Boolean = false
    )

    private val handler = Handler(Looper.getMainLooper())
    private var imgCardBackdrop: ImageView? = null
    private var cardContainer: FrameLayout? = null
    private var clockBox: LinearLayout? = null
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
    private var lastAppliedCardEco: Boolean? = null
    private var lastAppliedCardTimer: Boolean? = null
    private var btnUnlockRef: View? = null
    private var txtBottomBattery: TextView? = null

    private var isLyricMode = false
    private var isLandscape = false
    private var isAlwaysOn = false
    private var isExiting = false
    private var clockTouchActive = false
    private val nothingEaseOut = PathInterpolator(0.22f, 1f, 0.36f, 1f)
    private var outerRoot: FrameLayout? = null
    private var landscapeContentGroup: View? = null
    private var btnAlwaysOn: TextView? = null
    private var amoledShiftStep = 0
    private var isUserSeeking = false
    private var trackDurationMs = 0L
    private var lastArtRef: Bitmap? = null
    private var lastLyricsKey: String = ""
    private var lastSessionLyricToken: String = ""
    private var parsedLyrics: List<LyricLine> = emptyList()
    private var plainLyricsText: String = ""
    private var lastHighlightedIndex: Int = -1

    private var unlockGlowAnimator: ObjectAnimator? = null
    private var orientationListener: OrientationEventListener? = null
    private var landscapePendingSinceMs: Long = 0L
    private var portraitPendingSinceMs: Long = 0L

    private var pocketSensorManager: SensorManager? = null
    private var gravX = 0f
    private var gravY = 0f
    private var gravZ = 0f
    private var hasGravitySample = false
    private var pocketMatchCount = 0
    private var lastWrittenMistouch: Int = -1

    private val pocketSensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
            if (!hasGravitySample) {
                gravX = event.values[0]
                gravY = event.values[1]
                gravZ = event.values[2]
                hasGravitySample = true
            } else {
                val a = 0.25f
                gravX += a * (event.values[0] - gravX)
                gravY += a * (event.values[1] - gravY)
                gravZ += a * (event.values[2] - gravZ)
            }
            val mag = sqrt(gravX * gravX + gravY * gravY + gravZ * gravZ).coerceAtLeast(1f)
            val nx = gravX / mag
            val ny = gravY / mag
            val nz = gravZ / mag

            // Strict pocket angle: never horizontal/landscape, never flat on desk,
            // only inverted top-down in pocket (ny <= -0.64) or deeply vertical (ny >= 0.82)
            val inPocketAngle = !isLandscape &&
                abs(nx) <= 0.36f &&
                abs(nz) <= 0.76f &&
                (ny <= -0.64f || (ny >= 0.82f && abs(nz) <= 0.57f))

            if (isLandscape) {
                pocketMatchCount = 0
                applyMistouchSetting(false)
                return
            }

            if (inPocketAngle) {
                if (pocketMatchCount < 2) pocketMatchCount++
                if (pocketMatchCount >= 2) {
                    applyMistouchSetting(true)
                }
            } else {
                pocketMatchCount = 0
                applyMistouchSetting(false)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private lateinit var swipeDetector: GestureDetector

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_USER_PRESENT) {
                smoothExitAndFinish(swipeDirection = 0)
            } else if (action == LocalLyricsFinder.ACTION_LYRICS_UPDATED) {
                if (parsedLyrics.isEmpty() && !isPowerSaverActive() && (isLyricMode || isLandscape)) {
                    lastLyricsKey = ""
                    maybeFetchLyrics()
                }
            }
        }
    }

    private val refreshRunnable = object : Runnable {
        override fun run() {
            renderUi()
            val delay = if (WidgetState.isEcoMode(this@LockScreenPlayerActivity)) 3000L else 240L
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
            val durationMs = 22_000L
            val lin = LinearInterpolator()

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
                grp.animate()
                    .translationX(tx)
                    .translationY(ty)
                    .setDuration(durationMs)
                    .setInterpolator(lin)
                    .start()
            } else {
                // Keep lower portrait group (card + unlock glow + battery %) strictly inside screen bounds
                val groupViews = listOfNotNull(cardContainer, btnUnlockRef, txtBottomBattery)
                var grpMinTx = -dp(8).toFloat()
                var grpMaxTx = dp(8).toFloat()
                var grpMinTy = -dp(14).toFloat()
                var grpMaxTy = dp(6).toFloat()
                for (v in groupViews) {
                    if (v.width <= 0 || v.height <= 0) continue
                    grpMinTx = maxOf(grpMinTx, (dp(6) - v.left).toFloat())
                    grpMaxTx = minOf(grpMaxTx, (root.width - dp(6) - v.right).toFloat())
                    grpMinTy = maxOf(grpMinTy, (dp(16) - v.top).toFloat())
                    grpMaxTy = minOf(grpMaxTy, (root.height - dp(6) - v.bottom).toFloat())
                }
                if (grpMinTx > grpMaxTx) {
                    grpMinTx = 0f; grpMaxTx = 0f
                }
                if (grpMinTy > grpMaxTy) {
                    grpMinTy = 0f; grpMaxTy = 0f
                }
                val cardTx = ((nx + 1f) * 0.5f) * (grpMaxTx - grpMinTx) + grpMinTx
                val cardTy = ((ny + 1f) * 0.5f) * (grpMaxTy - grpMinTy) + grpMinTy
                groupViews.forEach { target ->
                    target.animate().cancel()
                    target.animate()
                        .translationX(cardTx)
                        .translationY(cardTy)
                        .setDuration(durationMs)
                        .setInterpolator(lin)
                        .start()
                }

                // Roam top clock softly across upper screen bounds (top <-> near card, left <-> right) without leaving screen
                clockBox?.let { clk ->
                    if (clk.width > 0 && clk.height > 0) {
                        val clkMinTx = (dp(12) - clk.left).toFloat().coerceAtMost(0f)
                        val clkMaxTx = (root.width - dp(12) - clk.right).toFloat().coerceAtLeast(0f)
                        val cardTopNow = (cardContainer?.top?.toFloat() ?: (root.height * 0.34f)) + cardTy
                        val clkMinTy = (dp(48) - clk.top).toFloat().coerceAtMost(0f)
                        val clkMaxTy = (cardTopNow - dp(12) - clk.bottom).coerceAtLeast(clk.top.toFloat()) - clk.top
                        val clkNx = kotlin.math.sin(amoledShiftStep * 0.91 + 0.5).toFloat()
                        val clkNy = kotlin.math.cos(amoledShiftStep * 0.73).toFloat()
                        val cTx = ((clkNx + 1f) * 0.5f) * (clkMaxTx - clkMinTx) + clkMinTx
                        val cTy = ((clkNy + 1f) * 0.5f) * (maxOf(clkMinTy, clkMaxTy) - clkMinTy) + clkMinTy
                        clk.animate().cancel()
                        clk.animate()
                            .translationX(cTx)
                            .translationY(cTy)
                            .setDuration(durationMs)
                            .setInterpolator(lin)
                            .start()
                    }
                }
            }
            handler.postDelayed(this, durationMs)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(false)

        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km != null && !km.isKeyguardLocked) {
            restoreOriginalScreenTimeout()
            finish()
            return
        }

        try {
            val f = IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(LocalLyricsFinder.ACTION_LYRICS_UPDATED)
            }
            ContextCompat.registerReceiver(this, unlockReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (_: Exception) {
        }

        swipeDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                val startX = e1?.x ?: return false
                val dx = e2.x - startX
                val dy = e2.y - e1.y
                if (abs(dx) > 70 && abs(dx) > abs(dy) && abs(velocityX) > 150) {
                    if (isClockThemeEdit) {
                        cycleClockTheme(if (dx < 0) 1 else -1)
                        return true
                    }
                    if (dx < 0 && !isLyricMode) {
                        HapticHelper.tick(this@LockScreenPlayerActivity, window.decorView)
                        isLyricMode = true
                        updateSwipePages(animated = true)
                        applyScreenTimeoutForMode()
                        maybeFetchLyrics()
                        return true
                    } else if (dx > 0 && isLyricMode) {
                        HapticHelper.tick(this@LockScreenPlayerActivity, window.decorView)
                        isLyricMode = false
                        updateSwipePages(animated = true)
                        applyScreenTimeoutForMode()
                        return true
                    }
                } else if (abs(dy) > 120 && abs(dy) > abs(dx) && abs(velocityY) > 200) {
                    // Swipe up or down smoothly dismisses the lock screen player
                    HapticHelper.click(this@LockScreenPlayerActivity, window.decorView)
                    smoothExitAndFinish(swipeDirection = if (dy < 0) -1 else 1)
                    return true
                }
                return false
            }
        })

        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveSystemBars()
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
        playEnterAnimation(outer)
    }

    private fun playEnterAnimation(root: View) {
        if (isPowerSaverActive()) {
            root.alpha = 1f
            root.scaleX = 1f
            root.scaleY = 1f
            root.translationY = 0f
            return
        }
        root.alpha = 0f
        root.scaleX = 0.955f
        root.scaleY = 0.955f
        root.translationY = dp(18).toFloat()
        root.animate().cancel()
        root.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(420L)
            .setInterpolator(nothingEaseOut)
            .start()
    }

    private fun smoothExitAndFinish(swipeDirection: Int = 0) {
        if (isExiting || isFinishing || isDestroyed) return
        isExiting = true
        stopPocketMistouchGuard(restoreBaseline = true)
        restoreOriginalScreenTimeout()
        val root = outerRoot
        if (root == null || isPowerSaverActive()) {
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            return
        }
        val targetTransY = when {
            swipeDirection < 0 -> -dp(76).toFloat()
            swipeDirection > 0 -> dp(76).toFloat()
            else -> 0f
        }
        val targetScale = if (swipeDirection == 0) 1.055f else 0.94f
        val durationMs = if (swipeDirection == 0) 380L else 420L
        root.animate().cancel()
        root.animate()
            .alpha(0f)
            .translationY(targetTransY)
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(durationMs)
            .setInterpolator(nothingEaseOut)
            .withEndAction {
                finish()
                @Suppress("DEPRECATION")
                overridePendingTransition(0, 0)
            }
            .start()
    }

    private fun toggleAlwaysOn(anchor: View) {
        isAlwaysOn = !isAlwaysOn
        if (isAlwaysOn) {
            HapticHelper.click(this, anchor)
        } else {
            HapticHelper.tick(this, anchor)
        }
        applyAlwaysOnUi(animate = true)
        applyScreenTimeoutForMode()
    }

    private fun applyAlwaysOnUi(animate: Boolean) {
        val btn = btnAlwaysOn
        if (isAlwaysOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            btn?.let {
                it.text = "ALWAYS ON"
                it.setTextColor(0x889E9EA4.toInt())
                it.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(0xFF101012.toInt())
                    setStroke(dp(1), 0x33FFFFFF)
                }
                val tx = if (isLandscape) -dp(12).toFloat() else -dp(6).toFloat()
                val ty = if (isLandscape) -dp(10).toFloat() else -dp(6).toFloat()
                if (animate) {
                    it.animate().cancel()
                    it.animate()
                        .translationX(tx)
                        .translationY(ty)
                        .scaleX(0.80f)
                        .scaleY(0.80f)
                        .alpha(0.28f)
                        .setDuration(260L)
                        .start()
                } else {
                    it.translationX = tx
                    it.translationY = ty
                    it.scaleX = 0.80f
                    it.scaleY = 0.80f
                    it.alpha = 0.28f
                }
            }
            handler.removeCallbacks(amoledShiftRunnable)
            handler.postDelayed(amoledShiftRunnable, 1500L)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            handler.removeCallbacks(amoledShiftRunnable)
            amoledShiftStep = 0
            btn?.let {
                it.text = "STAY ON"
                it.setTextColor(0xFF787880.toInt())
                it.background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 999f
                    setColor(0xFF0E0E11.toInt())
                    setStroke(dp(1), 0x22FFFFFF)
                }
                if (animate) {
                    it.animate().cancel()
                    it.animate()
                        .translationX(0f)
                        .translationY(0f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .alpha(0.52f)
                        .setDuration(240L)
                        .start()
                } else {
                    it.translationX = 0f
                    it.translationY = 0f
                    it.scaleX = 1f
                    it.scaleY = 1f
                    it.alpha = 0.52f
                }
            }
            val resetViews = if (isLandscape) {
                listOfNotNull(landscapeContentGroup)
            } else {
                listOfNotNull(clockBox, cardContainer, btnUnlockRef, txtBottomBattery)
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
        val screenH = resources.displayMetrics.heightPixels
        val cardH = (screenH * 0.36f).toInt().coerceAtLeast(dp(250))

        val outer = object : FrameLayout(this) {
            override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
                val box = clockBox
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                    val inClock = box != null &&
                        ev.x >= box.left - dp(12) && ev.x <= box.right + dp(12) &&
                        ev.y >= box.top - dp(12) && ev.y <= box.bottom + dp(28)
                    clockTouchActive = inClock
                    if (isClockThemeEdit && !inClock && box != null &&
                        (ev.y > box.bottom + dp(48) || ev.y < box.top - dp(24))
                    ) {
                        exitClockThemeEdit()
                    }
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
        }
        outerRoot = outer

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
        outer.addView(alwaysOnBtn)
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
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(30)).apply {
                marginEnd = dp(8)
            }
        }
        btnPowerSaver = FrameLayout(this).apply {
            background = pillDrawable(0x2EFFFFFF)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(30))
            setOnClickListener {
                HapticHelper.heavy(this@LockScreenPlayerActivity, it)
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
        topRow.addView(timerTopBtn)
        topRow.addView(btnPowerSaver)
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

        // Borderless soft glowing gradient circle ~100px lower at fingerprint position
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
                dp(52),
                dp(52),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply {
                bottomMargin = dp(40)
            }
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                triggerDirectUnlock()
            }
        }
        btnUnlockRef = btnUnlock
        outer.addView(btnUnlock)

        val batteryLabel = TextView(this).apply {
            textSize = 10.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            setTextColor(0xFFA4A4AC.toInt())
            gravity = Gravity.CENTER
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

        unlockGlowAnimator = ObjectAnimator.ofFloat(btnUnlock, View.ALPHA, 0.20f, 0.90f).apply {
            duration = 1100L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            if (!isPowerSaverActive()) {
                start()
            }
        }

        setContentView(outer)
        updateSwipePages()
        playEnterAnimation(outer)
    }

    private fun triggerDirectUnlock() {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                smoothExitAndFinish(swipeDirection = 0)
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
                sendWidgetAction(MusicWidgetProvider.ACTION_PREV)
            }
        }
        btnPlayPause = ImageView(this).apply {
            setImageResource(R.drawable.ic_pause)
            background = pillDrawable(0x38FFFFFF)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply {
                marginStart = dp(14)
                marginEnd = dp(14)
            }
            setPadding(dp(12), dp(12), dp(12), dp(12))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                sendWidgetAction(MusicWidgetProvider.ACTION_PLAY_PAUSE)
            }
        }
        val btnNext = ImageView(this).apply {
            setImageResource(R.drawable.ic_next_dot)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                sendWidgetAction(MusicWidgetProvider.ACTION_NEXT)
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
            } else {
                val endMs = System.currentTimeMillis() + chosenMins * 60_000L
                WidgetState.setTimerState(this, true, chosenMins, endMs)
                val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val pi = PendingIntent.getBroadcast(
                    this,
                    99,
                    Intent(this, MusicWidgetProvider::class.java).apply {
                        action = MusicWidgetProvider.ACTION_TIMER_EXPIRED
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                alarmManager.set(AlarmManager.RTC_WAKEUP, endMs, pi)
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
                    } else if (now - landscapePendingSinceMs > 300L) {
                        landscapePendingSinceMs = 0L
                        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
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

    private fun startPocketMistouchGuard() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_SECURE_SETTINGS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val prefs = getSharedPreferences("nothing_music_widget_prefs", MODE_PRIVATE)
        if (!prefs.contains("orig_fullscreen_mistouch")) {
            val orig = try {
                Settings.Secure.getInt(contentResolver, "enable_fullscreen_mistouch_prevention", 1)
            } catch (_: Exception) {
                1
            }
            prefs.edit().putInt("orig_fullscreen_mistouch", orig).apply()
        }
        lastWrittenMistouch = -1
        pocketMatchCount = 0
        hasGravitySample = false
        // Start with mistouch prevention off while open until strict pocket angle is confirmed
        applyMistouchSetting(false)

        if (!isLandscape) {
            val sm = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            pocketSensorManager = sm
            val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accel != null) {
                sm.registerListener(pocketSensorListener, accel, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
    }

    private fun applyMistouchSetting(allowMistouch: Boolean) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_SECURE_SETTINGS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val prefs = getSharedPreferences("nothing_music_widget_prefs", MODE_PRIVATE)
        val baseline = prefs.getInt("orig_fullscreen_mistouch", 1)
        val targetVal = if (allowMistouch) baseline else 0
        if (lastWrittenMistouch == targetVal) return
        try {
            Settings.Secure.putInt(contentResolver, "enable_fullscreen_mistouch_prevention", targetVal)
            lastWrittenMistouch = targetVal
        } catch (_: Exception) {
        }
    }

    private fun stopPocketMistouchGuard(restoreBaseline: Boolean) {
        try {
            pocketSensorManager?.unregisterListener(pocketSensorListener)
        } catch (_: Exception) {
        }
        if (!restoreBaseline) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_SECURE_SETTINGS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val prefs = getSharedPreferences("nothing_music_widget_prefs", MODE_PRIVATE)
        if (prefs.contains("orig_fullscreen_mistouch")) {
            val orig = prefs.getInt("orig_fullscreen_mistouch", 1)
            try {
                Settings.Secure.putInt(contentResolver, "enable_fullscreen_mistouch_prevention", orig)
            } catch (_: Exception) {
            }
            prefs.edit().remove("orig_fullscreen_mistouch").apply()
            lastWrittenMistouch = -1
        }
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveSystemBars()
        if (!isPowerSaverActive() || isLandscape) {
            orientationListener?.enable()
        }
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if ((km != null && !km.isKeyguardLocked) || !MediaListenerService.hasPlayableMedia(this)) {
            stopPocketMistouchGuard(restoreBaseline = true)
            restoreOriginalScreenTimeout()
            finish()
            return
        }
        startPocketMistouchGuard()
        applyScreenTimeoutForMode()
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        orientationListener?.disable()
        stopPocketMistouchGuard(restoreBaseline = !isChangingConfigurations)
        handler.removeCallbacks(refreshRunnable)
        handler.removeCallbacks(amoledShiftRunnable)
        if (isAlwaysOn) {
            isAlwaysOn = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            applyAlwaysOnUi(animate = false)
        }
        restoreOriginalScreenTimeout()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        // Do NOT call finish() here: finishing while Power is turning off the screen
        // un-occludes the keyguard mid-sleep and causes Nothing OS to show the PIN screen.
    }

    override fun onDestroy() {
        isRunning = false
        if (activeInstance?.get() === this) {
            activeInstance = null
        }
        orientationListener?.disable()
        if (!isChangingConfigurations) {
            stopPocketMistouchGuard(restoreBaseline = true)
        } else {
            stopPocketMistouchGuard(restoreBaseline = false)
        }
        unlockGlowAnimator?.cancel()
        handler.removeCallbacks(clockThemeAutoHideRunnable)
        handler.removeCallbacks(amoledShiftRunnable)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        restoreOriginalScreenTimeout()
        try {
            unregisterReceiver(unlockReceiver)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    companion object {
        @Volatile
        var isRunning: Boolean = false

        @Volatile
        private var activeInstance: java.lang.ref.WeakReference<LockScreenPlayerActivity>? = null

        fun closeIfRunning() {
            activeInstance?.get()?.let { act ->
                act.runOnUiThread {
                    act.isAlwaysOn = false
                    act.stopPocketMistouchGuard(restoreBaseline = true)
                    act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    act.restoreOriginalScreenTimeout()
                    act.finish()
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

    private fun clockThemes(): List<ClockTheme> = listOf(
        ClockTheme(
            name = "Classic Serif",
            timeFont = Typeface.create(Typeface.SERIF, Typeface.BOLD),
            dateFont = Typeface.create("sans-serif-medium", Typeface.NORMAL),
            timeSizeSp = 74f,
            dateSizeSp = 15f,
            timeColor = Color.WHITE,
            dateColor = 0xCCFFFFFF.toInt(),
            timeLetterSpacing = -0.02f,
            dateLetterSpacing = 0.04f,
            datePattern = "EEE, d MMM",
            uppercaseDate = false,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false
        ),
        ClockTheme(
            name = "Nothing Mono",
            timeFont = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 66f,
            dateSizeSp = 12f,
            timeColor = Color.WHITE,
            dateColor = 0xAAFFFFFF.toInt(),
            timeLetterSpacing = 0.06f,
            dateLetterSpacing = 0.12f,
            datePattern = "EEEE · dd MMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false
        ),
        ClockTheme(
            name = "Editorial Light",
            timeFont = Typeface.create("sans-serif-thin", Typeface.NORMAL),
            dateFont = Typeface.create("sans-serif-light", Typeface.NORMAL),
            timeSizeSp = 78f,
            dateSizeSp = 16f,
            timeColor = Color.WHITE,
            dateColor = 0xD9FFFFFF.toInt(),
            timeLetterSpacing = -0.03f,
            dateLetterSpacing = 0.03f,
            datePattern = "EEEE, MMM d",
            uppercaseDate = false,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false
        ),
        ClockTheme(
            name = "Poster Bold",
            timeFont = Typeface.create("sans-serif-condensed", Typeface.BOLD),
            dateFont = Typeface.create("sans-serif-condensed", Typeface.BOLD),
            timeSizeSp = 78f,
            dateSizeSp = 13.5f,
            timeColor = Color.WHITE,
            dateColor = 0xE6FFFFFF.toInt(),
            timeLetterSpacing = -0.03f,
            dateLetterSpacing = 0.10f,
            datePattern = "EEEE / d MMMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false
        ),
        ClockTheme(
            name = "Ice Serif",
            timeFont = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC),
            dateFont = Typeface.create(Typeface.SERIF, Typeface.ITALIC),
            timeSizeSp = 72f,
            dateSizeSp = 14f,
            timeColor = 0xFFE4EEFF.toInt(),
            dateColor = 0xFF9EC0FF.toInt(),
            timeLetterSpacing = -0.01f,
            dateLetterSpacing = 0.05f,
            datePattern = "EEEE · dd.MM",
            uppercaseDate = false,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false
        ),
        ClockTheme(
            name = "Minimal Box",
            timeFont = Typeface.create("sans-serif-black", Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 70f,
            dateSizeSp = 12f,
            timeColor = Color.WHITE,
            dateColor = 0xA8FFFFFF.toInt(),
            timeLetterSpacing = -0.01f,
            dateLetterSpacing = 0.10f,
            datePattern = "EEE d MMM",
            uppercaseDate = true,
            datePrefix = "[ ",
            dateSuffix = " ]",
            datePillBg = false,
            boxOutline = false
        ),
        ClockTheme(
            name = "N-Dot 5x7",
            timeFont = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 66f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xAAFFFFFF.toInt(),
            timeLetterSpacing = 0.04f,
            dateLetterSpacing = 0.14f,
            datePattern = "EEE · dd MMM",
            uppercaseDate = true,
            datePrefix = "[ ",
            dateSuffix = " ]",
            datePillBg = false,
            boxOutline = false,
            dotTime = true
        ),
        ClockTheme(
            name = "N-Dot Pixel",
            timeFont = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 66f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xA8FFFFFF.toInt(),
            timeLetterSpacing = 0.04f,
            dateLetterSpacing = 0.14f,
            datePattern = "EEEE // dd MMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false,
            dotTime = true
        ),
        ClockTheme(
            name = "N-Dot Stacked",
            timeFont = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 64f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xA8FFFFFF.toInt(),
            timeLetterSpacing = 0.04f,
            dateLetterSpacing = 0.14f,
            datePattern = "EEE dd MMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false,
            stackedTime = true,
            dotTime = true
        ),
        ClockTheme(
            name = "N-Dot Halo",
            timeFont = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 66f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xA8FFFFFF.toInt(),
            timeLetterSpacing = 0.04f,
            dateLetterSpacing = 0.12f,
            datePattern = "EEE · dd.MM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false,
            dotTime = true,
            hollowDots = true
        ),
        ClockTheme(
            name = "N-Dot Full",
            timeFont = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 64f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xB8FFFFFF.toInt(),
            timeLetterSpacing = 0.04f,
            dateLetterSpacing = 0.12f,
            datePattern = "EEE dd MMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false,
            dotTime = true,
            dotDate = true
        ),
        ClockTheme(
            name = "N-Dot Ledger",
            timeFont = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 64f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xAAFFFFFF.toInt(),
            timeLetterSpacing = 0.04f,
            dateLetterSpacing = 0.14f,
            datePattern = "EEE · dd MMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false,
            dotTime = true,
            hollowDots = true
        ),
        ClockTheme(
            name = "N-Dot Matrix Stack",
            timeFont = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 64f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xB8FFFFFF.toInt(),
            timeLetterSpacing = 0.04f,
            dateLetterSpacing = 0.12f,
            datePattern = "EEEE dd MMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false,
            stackedTime = true,
            dotTime = true,
            dotDate = true
        ),
        ClockTheme(
            name = "Nothing Tall",
            timeFont = Typeface.create("sans-serif-condensed", Typeface.BOLD),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 82f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xA8FFFFFF.toInt(),
            timeLetterSpacing = -0.04f,
            dateLetterSpacing = 0.16f,
            datePattern = "EEE · dd.MM",
            uppercaseDate = true,
            datePrefix = "[ ",
            dateSuffix = " ]",
            datePillBg = false,
            boxOutline = false
        ),
        ClockTheme(
            name = "Nothing Stacked",
            timeFont = Typeface.create("sans-serif-thin", Typeface.NORMAL),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 54f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xA8FFFFFF.toInt(),
            timeLetterSpacing = 0.08f,
            dateLetterSpacing = 0.12f,
            datePattern = "EEEE · d MMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false,
            stackedTime = true
        ),
        ClockTheme(
            name = "Minimal Swiss",
            timeFont = Typeface.create("sans-serif-light", Typeface.NORMAL),
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            timeSizeSp = 72f,
            dateSizeSp = 11.5f,
            timeColor = Color.WHITE,
            dateColor = 0xA8FFFFFF.toInt(),
            timeLetterSpacing = 0.10f,
            dateLetterSpacing = 0.15f,
            datePattern = "EEE / d MMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = false,
            boxOutline = false
        )
    )

    private fun attachClockTouchGestures(target: LinearLayout) {
        var downRawX = 0f
        var downRawY = 0f
        var lastStepRawX = 0f
        var longPressed = false
        var steppedDuringDrag = false
        val longPressRunnable = Runnable {
            longPressed = true
            HapticHelper.heavy(this@LockScreenPlayerActivity, target)
            enterClockThemeEdit()
        }

        target.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    clockTouchActive = true
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    lastStepRawX = ev.rawX
                    longPressed = false
                    steppedDuringDrag = false
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, 380L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val moveDist = abs(ev.rawX - downRawX) + abs(ev.rawY - downRawY)
                    if (!longPressed && moveDist > dp(14)) {
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (longPressed || isClockThemeEdit) {
                        val dxStep = ev.rawX - lastStepRawX
                        if (abs(dxStep) >= dp(52)) {
                            cycleClockTheme(if (dxStep < 0) 1 else -1)
                            lastStepRawX = ev.rawX
                            steppedDuringDrag = true
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    if (ev.actionMasked == MotionEvent.ACTION_UP && isClockThemeEdit && !steppedDuringDrag) {
                        val totalDx = ev.rawX - downRawX
                        if (abs(totalDx) >= dp(26)) {
                            cycleClockTheme(if (totalDx < 0) 1 else -1)
                        }
                    }
                    clockTouchActive = false
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    true
                }
                else -> false
            }
        }
    }

    private fun enterClockThemeEdit() {
        isClockThemeEdit = true
        lastAppliedClockTheme = -1
        applyClockThemeUi()
        handler.removeCallbacks(clockThemeAutoHideRunnable)
        handler.postDelayed(clockThemeAutoHideRunnable, 6000L)
    }

    private fun exitClockThemeEdit() {
        if (!isClockThemeEdit) return
        isClockThemeEdit = false
        lastAppliedClockTheme = -1
        applyClockThemeUi()
    }

    private fun cycleClockTheme(delta: Int) {
        val themes = clockThemes()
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
        val themes = clockThemes()
        val idx = WidgetState.getClockTheme(this).mod(themes.size)
        val theme = themes[idx]

        val formattedDate = SimpleDateFormat(theme.datePattern, Locale.getDefault()).format(now).let {
            val base = if (theme.uppercaseDate) it.uppercase(Locale.getDefault()) else it
            "${theme.datePrefix}$base${theme.dateSuffix}"
        }
        val hourText = SimpleDateFormat("HH", Locale.getDefault()).format(now)
        val minText = SimpleDateFormat("mm", Locale.getDefault()).format(now)
        val timeSingle = "$hourText:$minText"

        if (theme.dotDate) {
            imgClockDateDots?.visibility = View.VISIBLE
            txtClockDate?.visibility = View.GONE
        } else {
            imgClockDateDots?.visibility = View.GONE
            txtClockDate?.visibility = View.VISIBLE
            txtClockDate?.text = formattedDate
        }

        if (theme.dotTime) {
            imgClockTimeDots?.visibility = View.VISIBLE
            txtClockTime?.visibility = View.GONE
        } else {
            imgClockTimeDots?.visibility = View.GONE
            txtClockTime?.visibility = View.VISIBLE
            txtClockTime?.text = if (theme.stackedTime) "$hourText\n$minText" else timeSingle
            txtClockTime?.setLineSpacing(0f, if (theme.stackedTime) 0.84f else 1.0f)
        }

        val clockKey = "$idx|$timeSingle|$formattedDate"
        if (lastClockKey != clockKey) {
            lastClockKey = clockKey
            if (theme.dotTime) {
                val lines = if (theme.stackedTime) listOf(hourText, minText) else listOf(timeSingle)
                val rowH = if (theme.stackedTime) dp(62) else dp(86)
                val gap = if (theme.stackedTime) dp(8) else 0
                imgClockTimeDots?.layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    if (theme.stackedTime) dp(132) else dp(86)
                ).apply { topMargin = dp(2) }
                imgClockTimeDots?.setImageBitmap(
                    DotMatrixRenderer.renderDotMatrixClockLines(
                        lines = lines,
                        rowHeightPx = rowH,
                        color = theme.timeColor,
                        squareDots = theme.squareDots,
                        hollowRing = theme.hollowDots,
                        lineGapPx = gap
                    )
                )
            }
            if (theme.dotDate) {
                imgClockDateDots?.setImageBitmap(
                    DotMatrixRenderer.renderDotMatrixClockLines(
                        lines = listOf(formattedDate),
                        rowHeightPx = dp(19),
                        color = theme.dateColor,
                        squareDots = theme.squareDots,
                        hollowRing = false
                    )
                )
            }
        }

        if (lastAppliedClockTheme != idx) {
            lastAppliedClockTheme = idx
            txtClockTime?.apply {
                typeface = theme.timeFont
                textSize = theme.timeSizeSp
                setTextColor(theme.timeColor)
                letterSpacing = theme.timeLetterSpacing
            }
            txtClockDate?.apply {
                typeface = theme.dateFont
                textSize = theme.dateSizeSp
                setTextColor(theme.dateColor)
                letterSpacing = theme.dateLetterSpacing
                background = null
                setPadding(0, 0, 0, 0)
            }
            clockBox?.background = null
        }

        if (isClockThemeEdit) {
            txtClockThemeHint?.text = "‹  ${idx + 1}/${themes.size}  ${theme.name.uppercase(Locale.getDefault())}  ›"
            txtClockThemeHint?.visibility = View.VISIBLE
        } else {
            txtClockThemeHint?.visibility = View.GONE
        }
    }

    private fun renderUi() {
        val now = Date()
        applyClockThemeUi(now)

        if (lastArtRef !== WidgetState.albumArt) {
            lastArtRef = WidgetState.albumArt
            imgCardBackdrop?.setImageBitmap(
                DotMatrixRenderer.renderAppleGradientBackdrop(WidgetState.albumArt, 720, 480)
            )
        }

        txtSong?.text = WidgetState.songTitle
        txtArtist?.text = WidgetState.artistName
        imgAlbum.setImageBitmap(DotMatrixRenderer.renderCleanRoundedArt(WidgetState.albumArt, 360, 280))
        btnPlayPause?.setImageResource(if (WidgetState.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        txtOutputPill?.text = resolveActiveRouteName()

        val timerOn = WidgetState.isTimerEnabled(this)
        val ecoOn = isPowerSaverActive()
        if (lastAppliedCardEco != ecoOn || lastAppliedCardTimer != timerOn) {
            lastAppliedCardEco = ecoOn
            lastAppliedCardTimer = timerOn

            btnPowerSaver?.background = pillDrawable(if (ecoOn) 0xFFFFFFFF.toInt() else 0x2EFFFFFF)
            imgPowerSaver?.setColorFilter(if (ecoOn) Color.BLACK else Color.WHITE)
            imgTimerCenter?.setColorFilter(if (timerOn) Color.BLACK else Color.WHITE)

            // Samsung Ultra Power Saving style: pitch-black AMOLED card/pills, muted text, 0.01f brightness, zero animations
            cardContainer?.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(if (ecoOn) Color.BLACK else Color.parseColor("#141414"))
            }
            txtOutputPill?.apply {
                background = if (ecoOn) getDrawable(R.drawable.pill_eco_bg) else pillDrawable(0x33FFFFFF)
                setTextColor(if (ecoOn) 0xFF9C9C9C.toInt() else Color.WHITE)
            }
            btnTimerToggle?.background = when {
                timerOn && ecoOn -> pillDrawable(0xFF9E9E9E.toInt())
                timerOn -> pillDrawable(0xFFFFFFFF.toInt())
                ecoOn -> getDrawable(R.drawable.pill_eco_bg)
                else -> pillDrawable(0x33FFFFFF)
            }
            btnPlayPause?.background = if (ecoOn) getDrawable(R.drawable.pill_eco_bg) else pillDrawable(0x38FFFFFF)
            seekBar?.apply {
                val fg = if (ecoOn) 0xFF8C8C8C.toInt() else Color.WHITE
                progressTintList = ColorStateList.valueOf(fg)
                thumbTintList = ColorStateList.valueOf(fg)
            }
        }
        imgTimerCenter?.setImageResource(R.drawable.ic_sleep_timer)

        if (ecoOn && isLyricMode) {
            isLyricMode = false
            updateSwipePages()
        }
        imgCardBackdrop?.visibility = if (ecoOn) View.GONE else View.VISIBLE
        imgAlbum.visibility = if (ecoOn) View.GONE else View.VISIBLE
        imgClockTimeDots?.alpha = if (ecoOn) 0.65f else 1f
        imgClockDateDots?.alpha = if (ecoOn) 0.58f else 1f
        txtClockTime?.alpha = if (ecoOn) 0.65f else 1f
        txtClockDate?.alpha = if (ecoOn) 0.58f else 1f
        txtSong?.alpha = if (ecoOn) 0.72f else 1f
        txtArtist?.alpha = if (ecoOn) 0.60f else 1f
        if (lastAppliedEcoAnim != ecoOn) {
            lastAppliedEcoAnim = ecoOn
            if (ecoOn) {
                unlockGlowAnimator?.cancel()
                btnUnlockRef?.alpha = 0.20f
                if (!isLandscape) orientationListener?.disable()
            } else {
                unlockGlowAnimator?.start()
                orientationListener?.enable()
            }
        }
        if (lastAppliedEcoBrightness != ecoOn) {
            lastAppliedEcoBrightness = ecoOn
            window.attributes = window.attributes.apply {
                screenBrightness = if (ecoOn) 0.01f else -1f
            }
        }

        val controller = MediaListenerService.getActiveController(this)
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
                seekBar?.progress = ((pos.toFloat() / duration.toFloat()) * 1000f).toInt().coerceIn(0, 1000)
            }
        }
        txtTimeCur?.text = formatTime(pos)
        txtTimeTotal?.text = formatTime(duration)

        txtBottomBattery?.let { batView ->
            val batIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = batIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val status = batIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            batView.text = if (pct >= 0) "$pct%" else ""
            batView.setTextColor(
                when {
                    ecoOn -> 0xFF6E6E74.toInt()
                    charging -> 0xFFD8D8E0.toInt()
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
        try {
            val routes = MediaRouter2.getInstance(this).systemController.selectedRoutes
            if (routes.isNotEmpty()) {
                val active = routes.first()
                val id = active.id
                val rawName = active.name?.toString()?.trim().orEmpty()
                if (id.contains("BUILTIN_SPEAKER", ignoreCase = true) ||
                    active.type == MediaRoute2Info.TYPE_BUILTIN_SPEAKER ||
                    rawName.equals("Phone", ignoreCase = true) ||
                    rawName.equals("This phone", ignoreCase = true)
                ) {
                    return "Phone"
                }
                if (rawName.contains("OnePlus", ignoreCase = true) || rawName.contains("1+", ignoreCase = true)) {
                    return "OnePlus"
                }
                if (rawName.isNotBlank()) return rawName
            }
        } catch (_: Exception) {
        }
        return "Phone"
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
                activeTv.paint.shader = LinearGradient(
                    0f,
                    0f,
                    w,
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
