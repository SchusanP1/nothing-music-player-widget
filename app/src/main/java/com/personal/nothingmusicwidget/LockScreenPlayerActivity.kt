package com.personal.nothingmusicwidget

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.AlarmManager
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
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
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.MediaRoute2Info
import android.media.MediaRouter2
import android.media.session.PlaybackState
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
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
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
        val boxOutline: Boolean
    )

    private val handler = Handler(Looper.getMainLooper())
    private var imgCardBackdrop: ImageView? = null
    private var cardContainer: FrameLayout? = null
    private var clockBox: LinearLayout? = null
    private var txtClockDate: TextView? = null
    private var txtClockTime: TextView? = null
    private var txtClockThemeHint: TextView? = null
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

    private var isLyricMode = false
    private var isLandscape = false
    private var isLandscapeAlwaysOn = false
    private var landscapeContentGroup: View? = null
    private var btnLandscapeAlwaysOn: TextView? = null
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

    private lateinit var swipeDetector: GestureDetector

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_USER_PRESENT) {
                restoreOriginalScreenTimeout()
                finish()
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
            if (!isLandscape || !isLandscapeAlwaysOn) return
            val shifts = arrayOf(
                Pair(0f, 0f),
                Pair(5f, -3f),
                Pair(7f, 2f),
                Pair(3f, 6f),
                Pair(-4f, 6f),
                Pair(-7f, 1f),
                Pair(-5f, -4f),
                Pair(0f, -6f)
            )
            amoledShiftStep = (amoledShiftStep + 1) % shifts.size
            val (dxDp, dyDp) = shifts[amoledShiftStep]
            val dx = dxDp * resources.displayMetrics.density
            val dy = dyDp * resources.displayMetrics.density
            landscapeContentGroup?.animate()
                ?.translationX(dx)
                ?.translationY(dy)
                ?.setDuration(1100L)
                ?.start()
            handler.postDelayed(this, 15_000L)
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
                        updateSwipePages()
                        applyScreenTimeoutForMode()
                        maybeFetchLyrics()
                        return true
                    } else if (dx > 0 && isLyricMode) {
                        HapticHelper.tick(this@LockScreenPlayerActivity, window.decorView)
                        isLyricMode = false
                        updateSwipePages()
                        applyScreenTimeoutForMode()
                        return true
                    }
                } else if (abs(dy) > 120 && abs(dy) > abs(dx) && abs(velocityY) > 200) {
                    // Swipe up or down dismisses the lock screen player
                    HapticHelper.click(this@LockScreenPlayerActivity, window.decorView)
                    restoreOriginalScreenTimeout()
                    finish()
                    return true
                }
                return false
            }
        })

        isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        isRunning = true
        activeInstance = java.lang.ref.WeakReference(this)
        setupStrictHorizontalListener()
        if (isLandscape) {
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
            buildLandscapeLayout()
            maybeFetchLyrics()
        } else {
            WindowCompat.setDecorFitsSystemWindows(window, true)
            window.statusBarColor = Color.BLACK
            window.navigationBarColor = Color.BLACK
            WindowInsetsControllerCompat(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
            buildPortraitLayout()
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
            setStroke(dp(1), Color.parseColor("#2A2A2A"))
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
                toggleLandscapeAlwaysOn(it)
            }
        }
        btnLandscapeAlwaysOn = alwaysOnBtn
        outer.addView(alwaysOnBtn)
        applyLandscapeAlwaysOnUi(animate = false)

        setContentView(outer)
    }

    private fun toggleLandscapeAlwaysOn(anchor: View) {
        isLandscapeAlwaysOn = !isLandscapeAlwaysOn
        if (isLandscapeAlwaysOn) {
            HapticHelper.click(this, anchor)
        } else {
            HapticHelper.tick(this, anchor)
        }
        applyLandscapeAlwaysOnUi(animate = true)
        applyScreenTimeoutForMode()
    }

    private fun applyLandscapeAlwaysOnUi(animate: Boolean) {
        if (!isLandscape) {
            isLandscapeAlwaysOn = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            handler.removeCallbacks(amoledShiftRunnable)
            return
        }
        val btn = btnLandscapeAlwaysOn ?: return
        if (isLandscapeAlwaysOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            btn.text = "ALWAYS ON"
            btn.setTextColor(0x889E9EA4.toInt())
            btn.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0xFF101012.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            val tx = -dp(12).toFloat()
            val ty = -dp(10).toFloat()
            if (animate) {
                btn.animate()
                    .translationX(tx)
                    .translationY(ty)
                    .scaleX(0.80f)
                    .scaleY(0.80f)
                    .alpha(0.32f)
                    .setDuration(260L)
                    .start()
            } else {
                btn.translationX = tx
                btn.translationY = ty
                btn.scaleX = 0.80f
                btn.scaleY = 0.80f
                btn.alpha = 0.32f
            }
            handler.removeCallbacks(amoledShiftRunnable)
            handler.postDelayed(amoledShiftRunnable, 3000L)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            handler.removeCallbacks(amoledShiftRunnable)
            amoledShiftStep = 0
            btn.text = "STAY ON"
            btn.setTextColor(Color.WHITE)
            btn.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 999f
                setColor(0x33FFFFFF)
                setStroke(dp(1), 0x66FFFFFF)
            }
            if (animate) {
                btn.animate()
                    .translationX(0f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(0.92f)
                    .setDuration(240L)
                    .start()
                landscapeContentGroup?.animate()
                    ?.translationX(0f)
                    ?.translationY(0f)
                    ?.setDuration(300L)
                    ?.start()
            } else {
                btn.translationX = 0f
                btn.translationY = 0f
                btn.scaleX = 1f
                btn.scaleY = 1f
                btn.alpha = 0.92f
                landscapeContentGroup?.translationX = 0f
                landscapeContentGroup?.translationY = 0f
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
                if (ev.actionMasked == MotionEvent.ACTION_DOWN && isClockThemeEdit) {
                    val box = clockBox
                    if (box != null && (ev.y < box.top || ev.y > box.bottom)) {
                        exitClockThemeEdit()
                    }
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

        // Lock screen clock + date/day at the top (touch-and-hold + swipe left/right for themes)
        val cBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(10), dp(20), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = dp(34)
            }
        }
        clockBox = cBox
        txtClockDate = TextView(this).apply {
            textSize = 15f
            setTextColor(0xCCFFFFFF.toInt())
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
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
        cBox.addView(txtClockDate)
        cBox.addView(txtClockTime)
        cBox.addView(txtClockThemeHint)
        attachClockTouchGestures(cBox)
        outer.addView(cBox)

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
        btnPowerSaver = FrameLayout(this).apply {
            background = pillDrawable(0x2EFFFFFF)
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(26))
            setOnClickListener {
                HapticHelper.heavy(this@LockScreenPlayerActivity, it)
                togglePowerSaver()
            }
        }
        imgPowerSaver = ImageView(this).apply {
            setImageResource(R.drawable.ic_power_saver)
            layoutParams = FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER)
        }
        btnPowerSaver?.addView(imgPowerSaver)

        topRow.addView(txtOutputPill)
        topRow.addView(topSpacer)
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

        // Bottom Controls row inside card: Prev | Play/Pause | Next + Sleep Timer
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val controls = createPlaybackRow()
        controls.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        val timerBtn = createSleepTimerButton()
        timerBtn.layoutParams = LinearLayout.LayoutParams(dp(42), dp(38))

        bottomRow.addView(controls)
        bottomRow.addView(timerBtn)
        content.addView(bottomRow)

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
                bottomMargin = dp(22)
            }
            setOnClickListener {
                HapticHelper.click(this@LockScreenPlayerActivity, it)
                triggerDirectUnlock()
            }
        }
        btnUnlockRef = btnUnlock
        outer.addView(btnUnlock)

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
    }

    private fun triggerDirectUnlock() {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                restoreOriginalScreenTimeout()
                finish()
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
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
            setPadding(dp(8), dp(8), dp(8), dp(8))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        btnTimerToggle?.addView(imgTimerCenter)
        return btnTimerToggle!!
    }

    private fun showSleepTimerWheelPopup() {
        val optionsMinutes = (0..120 step 5).toList()
        val labels = optionsMinutes.map { m ->
            when {
                m == 0 -> "Off"
                m < 60 -> "$m min"
                m == 60 -> "1 hr"
                m == 120 -> "2 hr"
                else -> "1 hr ${m - 60} min"
            }
        }.toTypedArray()

        val currentMins = if (WidgetState.isTimerEnabled(this)) WidgetState.getTimerMinutes(this) else 0
        val currentIdx = optionsMinutes.indexOf(currentMins).coerceAtLeast(0)

        val picker = NumberPicker(this).apply {
            minValue = 0
            maxValue = labels.size - 1
            displayedValues = labels
            value = currentIdx
            wrapSelectorWheel = false
            isHapticFeedbackEnabled = true
            setOnValueChangedListener { view, _, _ ->
                HapticHelper.tick(this@LockScreenPlayerActivity, view)
            }
        }

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Sleep Timer")
            .setView(picker)
            .setPositiveButton("Set") { _, _ ->
                HapticHelper.click(this@LockScreenPlayerActivity, btnTimerToggle)
                val chosenMins = optionsMinutes[picker.value]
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
            }
            .setNegativeButton("Cancel", null)
            .show()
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

    override fun onResume() {
        super.onResume()
        if (!isPowerSaverActive() || isLandscape) {
            orientationListener?.enable()
        }
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if ((km != null && !km.isKeyguardLocked) || !MediaListenerService.hasPlayableMedia(this)) {
            restoreOriginalScreenTimeout()
            finish()
            return
        }
        applyScreenTimeoutForMode()
        handler.post(refreshRunnable)
    }

    override fun onPause() {
        orientationListener?.disable()
        handler.removeCallbacks(refreshRunnable)
        handler.removeCallbacks(amoledShiftRunnable)
        if (isLandscapeAlwaysOn) {
            isLandscapeAlwaysOn = false
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            applyLandscapeAlwaysOnUi(animate = false)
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
                    act.isLandscapeAlwaysOn = false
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
        if (!isLyricMode && !(isLandscape && isLandscapeAlwaysOn)) {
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

    private fun updateSwipePages() {
        if (isLyricMode) {
            normalContainer?.visibility = View.GONE
            lyricContainer?.visibility = View.VISIBLE
        } else {
            normalContainer?.visibility = View.VISIBLE
            lyricContainer?.visibility = View.GONE
        }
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
            dateFont = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD),
            timeSizeSp = 66f,
            dateSizeSp = 12f,
            timeColor = Color.WHITE,
            dateColor = Color.WHITE,
            timeLetterSpacing = 0.06f,
            dateLetterSpacing = 0.12f,
            datePattern = "EEEE · dd MMM",
            uppercaseDate = true,
            datePrefix = "",
            dateSuffix = "",
            datePillBg = true,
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
            dateSizeSp = 12.5f,
            timeColor = Color.WHITE,
            dateColor = 0xB8FFFFFF.toInt(),
            timeLetterSpacing = -0.01f,
            dateLetterSpacing = 0.10f,
            datePattern = "EEE d MMM",
            uppercaseDate = true,
            datePrefix = "[ ",
            dateSuffix = " ]",
            datePillBg = false,
            boxOutline = true
        )
    )

    private fun attachClockTouchGestures(target: LinearLayout) {
        var downX = 0f
        var downY = 0f
        var lastStepX = 0f
        var longPressed = false
        val longPressRunnable = Runnable {
            longPressed = true
            HapticHelper.heavy(this@LockScreenPlayerActivity, target)
            enterClockThemeEdit()
        }

        target.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    downX = ev.x
                    downY = ev.y
                    lastStepX = ev.x
                    longPressed = false
                    handler.removeCallbacks(longPressRunnable)
                    handler.postDelayed(longPressRunnable, 380L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val moveDist = abs(ev.x - downX) + abs(ev.y - downY)
                    if (!longPressed && moveDist > dp(12)) {
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (longPressed || isClockThemeEdit) {
                        val dxStep = ev.x - lastStepX
                        if (abs(dxStep) >= dp(44)) {
                            cycleClockTheme(if (dxStep < 0) 1 else -1)
                            lastStepX = ev.x
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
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
        txtClockDate?.text = formattedDate
        txtClockTime?.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)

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
                if (theme.datePillBg) {
                    background = pillDrawable(0x26FFFFFF)
                    setPadding(dp(12), dp(4), dp(12), dp(4))
                } else {
                    background = null
                    setPadding(0, 0, 0, 0)
                }
            }
            clockBox?.background = when {
                isClockThemeEdit -> GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(20).toFloat()
                    setColor(0x18FFFFFF)
                    setStroke(dp(1), 0x77FFFFFF)
                }
                theme.boxOutline -> GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18).toFloat()
                    setColor(Color.parseColor("#0D0D0D"))
                    setStroke(dp(1), Color.parseColor("#2A2A2A"))
                }
                else -> null
            }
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
                setStroke(dp(1), Color.parseColor(if (ecoOn) "#242424" else "#2A2A2A"))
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
