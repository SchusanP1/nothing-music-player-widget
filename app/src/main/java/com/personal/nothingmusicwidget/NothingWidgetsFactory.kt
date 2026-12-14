package com.personal.nothingmusicwidget

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * Built-in responsive Nothing-style widgets (Clock, Calendar, Screen Time).
 * Each widget adapts typography, dot sizes, and optional sub-rows dynamically on resize
 * so content never clips when resized horizontally or vertically.
 */
object NothingWidgetsFactory {

    private const val SCREEN_TIME_CACHE_TTL_MS = 120_000L
    private const val SCREEN_TIME_AUTO_REFRESH_MS = 150_000L

    private val bgExecutor = Executors.newSingleThreadExecutor()
    @Volatile
    private var cachedTodayMinutes: Int = -1
    @Volatile
    private var cachedDayKey: Int = -1
    @Volatile
    private var lastUsageQueryMs: Long = 0L

    data class WidgetHolder(
        val root: LinearLayout,
        var lastKey: String = ""
    )

    fun cardBackground(aodMode: Boolean, radiusPx: Float, strokePx: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(if (aodMode) Color.BLACK else 0xFF121216.toInt())
            setStroke(strokePx.coerceAtLeast(1), if (aodMode) 0x44FFFFFF else 0x2EFFFFFF)
        }
    }

    fun hasUsageStatsPermission(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
            @Suppress("DEPRECATION")
            val mode = appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    fun queryTodayScreenTimeMinutesAsync(
        context: Context,
        forceRefresh: Boolean = false,
        onReady: (Int?) -> Unit
    ) {
        val appCtx = context.applicationContext
        if (!hasUsageStatsPermission(appCtx)) {
            onReady(null)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val calNow = Calendar.getInstance()
        val dayKey = calNow.get(Calendar.YEAR) * 1000 + calNow.get(Calendar.DAY_OF_YEAR)
        val cached = cachedTodayMinutes
        if (!forceRefresh && cached >= 0 && cachedDayKey == dayKey && now - lastUsageQueryMs < SCREEN_TIME_CACHE_TTL_MS) {
            onReady(cached)
            return
        }
        bgExecutor.execute {
            val mins = runCatching {
                val usm = appCtx.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
                if (usm == null) -1 else {
                    val cal = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }
                    val startMs = cal.timeInMillis
                    val endMs = System.currentTimeMillis()
                    // Look back 6h before midnight so sessions already open at 00:00 are captured accurately
                    val lookbackStartMs = startMs - (6L * 3600_000L)
                    val events = usm.queryEvents(lookbackStartMs, endMs)
                    val ev = UsageEvents.Event()
                    val activeComponents = HashSet<String>(16)
                    var fgSessionStart = -1L
                    var fgTotalMs = 0L

                    var isInteractive = false
                    var isKeyguard = false
                    var isOwnLockscreen = false
                    var unlockedStart = -1L
                    var unlockedTotalMs = 0L

                    val ownPkg = appCtx.packageName

                    fun syncUnlockedState(atMs: Long) {
                        val activeNow = isInteractive && !isKeyguard && !isOwnLockscreen
                        if (activeNow && unlockedStart < 0L) {
                            unlockedStart = maxOf(atMs, startMs)
                        } else if (!activeNow && unlockedStart >= 0L) {
                            val clampedStart = maxOf(unlockedStart, startMs)
                            if (atMs > clampedStart) {
                                unlockedTotalMs += (atMs - clampedStart)
                            }
                            unlockedStart = -1L
                        }
                    }

                    fun closeFgSession(atMs: Long) {
                        if (fgSessionStart >= 0L) {
                            val clampedStart = maxOf(fgSessionStart, startMs)
                            if (atMs > clampedStart) {
                                fgTotalMs += (atMs - clampedStart)
                            }
                            fgSessionStart = -1L
                        }
                        activeComponents.clear()
                    }

                    while (events != null && events.hasNextEvent()) {
                        events.getNextEvent(ev)
                        val ts = ev.timeStamp
                        if (ts > endMs) continue
                        val pkg = ev.packageName ?: continue
                        val type = ev.eventType

                        when (type) {
                            15 /* SCREEN_INTERACTIVE */ -> {
                                isInteractive = true
                                syncUnlockedState(ts)
                                continue
                            }
                            16 /* SCREEN_NON_INTERACTIVE */,
                            26 /* DEVICE_SHUTDOWN */,
                            27 /* DEVICE_STARTUP */ -> {
                                isInteractive = false
                                isOwnLockscreen = false
                                syncUnlockedState(ts)
                                closeFgSession(ts)
                                continue
                            }
                            17 /* KEYGUARD_SHOWN */ -> {
                                isKeyguard = true
                                syncUnlockedState(ts)
                                continue
                            }
                            18 /* KEYGUARD_HIDDEN */ -> {
                                isKeyguard = false
                                syncUnlockedState(ts)
                                continue
                            }
                        }

                        if (pkg == ownPkg) {
                            when (type) {
                                UsageEvents.Event.ACTIVITY_RESUMED -> {
                                    isOwnLockscreen = true
                                    syncUnlockedState(ts)
                                }
                                UsageEvents.Event.ACTIVITY_PAUSED,
                                UsageEvents.Event.ACTIVITY_STOPPED -> {
                                    isOwnLockscreen = false
                                    syncUnlockedState(ts)
                                }
                            }
                            continue
                        }

                        if (pkg == "android" || pkg == "com.android.systemui") {
                            continue
                        }

                        val compKey = "$pkg/${ev.className ?: ""}"
                        when (type) {
                            UsageEvents.Event.ACTIVITY_RESUMED -> {
                                if (!isInteractive) {
                                    isInteractive = true
                                }
                                if (isKeyguard) {
                                    isKeyguard = false
                                }
                                syncUnlockedState(ts)
                                activeComponents.add(compKey)
                                if (fgSessionStart < 0L) {
                                    fgSessionStart = maxOf(ts, startMs)
                                }
                            }
                            UsageEvents.Event.ACTIVITY_PAUSED,
                            UsageEvents.Event.ACTIVITY_STOPPED -> {
                                activeComponents.remove(compKey)
                                if (activeComponents.isEmpty() && fgSessionStart >= 0L) {
                                    val clampedStart = maxOf(fgSessionStart, startMs)
                                    if (ts > clampedStart) {
                                        fgTotalMs += (ts - clampedStart)
                                    }
                                    fgSessionStart = -1L
                                }
                            }
                        }
                    }

                    val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    val km = appCtx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    if (pm?.isInteractive == true && km?.isKeyguardLocked != true) {
                        closeFgSession(endMs)
                        isInteractive = false
                        syncUnlockedState(endMs)
                    } else {
                        activeComponents.clear()
                        unlockedStart = -1L
                    }
                    val totalMs = maxOf(fgTotalMs, unlockedTotalMs)
                    (totalMs / 60_000L).toInt().coerceAtLeast(0)
                }
            }.getOrDefault(-1)
            if (mins >= 0) {
                cachedTodayMinutes = mins
                cachedDayKey = dayKey
                lastUsageQueryMs = SystemClock.elapsedRealtime()
            }
            onReady(if (mins >= 0) mins else null)
        }
    }

    fun buildMiniClockWidget(context: Context): FrameLayout {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val root = object : FrameLayout(context) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val savedAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: Color.WHITE
                post {
                    val curAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: savedAccent
                    updateMiniClockWidget(this, Date(), tag as? Boolean ?: false, force = true, accentColor = curAccent)
                }
            }
        }.apply {
            tag = false
            setTag(R.id.tag_widget_accent, Color.WHITE)
            background = cardBackground(false, dp(22).toFloat(), dp(1))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                Gravity.TOP or Gravity.START
            ).apply {
                marginStart = dp(18)
                topMargin = dp(170)
            }
        }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val imgDots = ImageView(context).apply {
            id = View.generateViewId()
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val txtDate = TextView(context).apply {
            id = View.generateViewId()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.10f
            setTextColor(0xFFB4B4BC.toInt())
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        col.addView(imgDots)
        col.addView(txtDate)
        root.addView(col)
        root.setTag(R.id.tag_widget_holder_1, imgDots)
        root.setTag(R.id.tag_widget_holder_2, txtDate)
        return root
    }

    fun updateMiniClockWidget(
        root: View,
        now: Date,
        aodMode: Boolean,
        force: Boolean = false,
        accentColor: Int = Color.WHITE
    ) {
        val d = root.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val imgDots = root.getTag(R.id.tag_widget_holder_1) as? ImageView ?: return
        val txtDate = root.getTag(R.id.tag_widget_holder_2) as? TextView ?: return
        val w = (root.width.takeIf { it > 0 } ?: root.layoutParams?.width ?: dp(164)).coerceAtLeast(dp(84))
        val h = (root.height.takeIf { it > 0 } ?: root.layoutParams?.height ?: dp(164)).coerceAtLeast(dp(72))

        val isWide = w > h * 1.38f
        val isCompactH = h < dp(96)
        val hh = SimpleDateFormat("HH", Locale.getDefault()).format(now)
        val mm = SimpleDateFormat("mm", Locale.getDefault()).format(now)
        val dateStr = SimpleDateFormat("EEE · dd MMM", Locale.getDefault()).format(now).uppercase(Locale.getDefault())
        val key = "$hh:$mm|$dateStr|$aodMode|$w|$h|$accentColor"
        if (!force && root.getTag(R.id.tag_widget_last_key) == key) return
        root.setTag(R.id.tag_widget_last_key, key)
        root.setTag(R.id.tag_widget_accent, accentColor)
        root.tag = aodMode

        root.background = cardBackground(aodMode, dp(22).toFloat(), dp(1))
        txtDate.visibility = if (isCompactH) View.GONE else View.VISIBLE
        txtDate.text = dateStr
        val customTint = (accentColor != Color.WHITE)
        txtDate.setTextColor(
            when {
                customTint -> Color.argb(190, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                aodMode -> 0x99A0A0AA.toInt()
                else -> 0xFFB8B8C2.toInt()
            }
        )
        val dateSp = ((min(w, h) / d) * 0.068f).coerceIn(8.5f, 13f)
        txtDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, dateSp)

        val contentH = (h - dp(if (isCompactH) 20 else 44)).coerceAtLeast(dp(34))
        val lines = if (isWide) listOf("$hh:$mm") else listOf(hh, mm)
        val rowH = if (isWide) {
            contentH.coerceAtMost((w * 0.34f).toInt().coerceAtLeast(dp(26)))
        } else {
            ((contentH * 0.44f).toInt()).coerceAtMost((w * 0.36f).toInt().coerceAtLeast(dp(20)))
        }.coerceIn(dp(18), dp(64))

        val dotColor = if (customTint) accentColor else if (aodMode) 0xFFD0D0D8.toInt() else Color.WHITE
        imgDots.setImageBitmap(
            DotMatrixRenderer.renderDotMatrixClockLines(
                lines = lines,
                rowHeightPx = rowH,
                color = dotColor,
                hollowRing = aodMode,
                lineGapPx = if (isWide) 0 else (rowH * 0.12f).toInt().coerceAtLeast(dp(2))
            )
        )
    }

    fun buildCalendarWidget(context: Context): FrameLayout {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val root = object : FrameLayout(context) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val savedAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: Color.WHITE
                post {
                    val curAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: savedAccent
                    updateCalendarWidget(this, Date(), tag as? Boolean ?: false, force = true, accentColor = curAccent)
                }
            }
        }.apply {
            tag = false
            setTag(R.id.tag_widget_accent, Color.WHITE)
            background = cardBackground(false, dp(22).toFloat(), dp(1))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                Gravity.TOP or Gravity.START
            ).apply {
                marginStart = dp(18)
                topMargin = dp(350)
            }
        }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val txtHeader = TextView(context).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            maxLines = 1
        }
        val txtDayNum = TextView(context).apply {
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
        }
        val weekRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        col.addView(txtHeader)
        col.addView(txtDayNum)
        col.addView(weekRow)
        root.addView(col)
        root.setTag(R.id.tag_widget_holder_1, txtHeader)
        root.setTag(R.id.tag_widget_holder_2, txtDayNum)
        root.setTag(R.id.tag_widget_holder_3, weekRow)
        return root
    }

    fun updateCalendarWidget(
        root: View,
        now: Date,
        aodMode: Boolean,
        force: Boolean = false,
        accentColor: Int = Color.WHITE
    ) {
        val d = root.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val txtHeader = root.getTag(R.id.tag_widget_holder_1) as? TextView ?: return
        val txtDayNum = root.getTag(R.id.tag_widget_holder_2) as? TextView ?: return
        val weekRow = root.getTag(R.id.tag_widget_holder_3) as? LinearLayout ?: return
        val w = (root.width.takeIf { it > 0 } ?: root.layoutParams?.width ?: dp(168)).coerceAtLeast(dp(84))
        val h = (root.height.takeIf { it > 0 } ?: root.layoutParams?.height ?: dp(168)).coerceAtLeast(dp(72))

        val dayNum = SimpleDateFormat("d", Locale.getDefault()).format(now)
        val monthDay = SimpleDateFormat("MMM · EEE", Locale.getDefault()).format(now).uppercase(Locale.getDefault())
        val cal = Calendar.getInstance().apply { time = now }
        val dow = ((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7) // 0=Mon..6=Sun

        val key = "$dayNum|$monthDay|$dow|$aodMode|$w|$h|$accentColor"
        if (!force && root.getTag(R.id.tag_widget_last_key) == key) return
        root.setTag(R.id.tag_widget_last_key, key)
        root.setTag(R.id.tag_widget_accent, accentColor)
        root.tag = aodMode

        root.background = cardBackground(aodMode, dp(22).toFloat(), dp(1))
        val minDimDp = min(w, h) / d
        val showWeek = h >= dp(122) && w >= dp(130)
        val customTint = (accentColor != Color.WHITE)

        txtHeader.text = monthDay
        txtHeader.setTextColor(
            when {
                customTint -> accentColor
                aodMode -> 0x99B0B0B8.toInt()
                else -> 0xFFD0D0D8.toInt()
            }
        )
        txtHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, (minDimDp * 0.068f).coerceIn(8.5f, 13.5f))

        val numSp = if (showWeek) {
            (minDimDp * 0.34f).coerceIn(24f, 72f)
        } else {
            (minDimDp * 0.42f).coerceIn(22f, 76f)
        }
        txtDayNum.text = dayNum
        txtDayNum.setTextColor(if (customTint) accentColor else if (aodMode) 0xFFDADAE0.toInt() else Color.WHITE)
        txtDayNum.setTextSize(TypedValue.COMPLEX_UNIT_SP, numSp)

        weekRow.visibility = if (showWeek) View.VISIBLE else View.GONE
        if (showWeek) {
            weekRow.removeAllViews()
            val labels = arrayOf("M", "T", "W", "T", "F", "S", "S")
            val chipSp = (w / d * 0.048f).coerceIn(7.5f, 11f)
            labels.forEachIndexed { idx, ch ->
                val isToday = idx == dow
                weekRow.addView(TextView(root.context).apply {
                    text = ch
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, chipSp)
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setTextColor(
                        when {
                            isToday && aodMode -> accentColor
                            isToday -> LockLayoutConfig.contrastIconColor(accentColor)
                            aodMode -> 0x66A0A0AA.toInt()
                            else -> 0xFF7E7E88.toInt()
                        }
                    )
                    if (isToday) {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            if (aodMode) {
                                setColor(Color.TRANSPARENT)
                                setStroke(dp(1), accentColor)
                            } else {
                                setColor(accentColor)
                            }
                        }
                    }
                    layoutParams = LinearLayout.LayoutParams(0, dp(18), 1f)
                })
            }
        }
    }

    fun buildScreenTimeWidget(context: Context, interactiveSettingsOnTap: Boolean): FrameLayout {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val root = object : FrameLayout(context) {
            private val autoRefreshRunnable = object : Runnable {
                override fun run() {
                    if (!isAttachedToWindow || visibility != View.VISIBLE) return
                    val curAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: Color.WHITE
                    updateScreenTimeWidget(
                        context = context,
                        root = applyScreenTimeRef,
                        aodMode = tag as? Boolean ?: false,
                        force = true,
                        accentColor = curAccent
                    )
                    postDelayed(this, SCREEN_TIME_AUTO_REFRESH_MS)
                }
            }

            private val applyScreenTimeRef: FrameLayout
                get() = this

            override fun onAttachedToWindow() {
                super.onAttachedToWindow()
                scheduleAutoRefresh()
            }

            override fun onDetachedFromWindow() {
                removeCallbacks(autoRefreshRunnable)
                super.onDetachedFromWindow()
            }

            override fun onVisibilityChanged(changedView: View, visibility: Int) {
                super.onVisibilityChanged(changedView, visibility)
                if (visibility == View.VISIBLE) {
                    scheduleAutoRefresh()
                } else {
                    removeCallbacks(autoRefreshRunnable)
                }
            }

            private fun scheduleAutoRefresh() {
                removeCallbacks(autoRefreshRunnable)
                if (isAttachedToWindow && visibility == View.VISIBLE) {
                    postDelayed(autoRefreshRunnable, SCREEN_TIME_AUTO_REFRESH_MS)
                }
            }

            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val savedAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: Color.WHITE
                post {
                    val curAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: savedAccent
                    updateScreenTimeWidget(context, this, tag as? Boolean ?: false, force = true, accentColor = curAccent)
                }
            }
        }.apply {
            tag = false
            setTag(R.id.tag_widget_accent, Color.WHITE)
            background = cardBackground(false, dp(22).toFloat(), dp(1))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                Gravity.TOP or Gravity.START
            ).apply {
                marginStart = dp(18)
                topMargin = dp(526)
            }
            if (interactiveSettingsOnTap) {
                setOnClickListener {
                    if (!hasUsageStatsPermission(context)) {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        }
                    } else {
                        val curAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: Color.WHITE
                        updateScreenTimeWidget(context, this, tag as? Boolean ?: false, force = true, accentColor = curAccent)
                    }
                }
            }
        }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val txtTitle = TextView(context).apply {
            text = "SCREEN TIME"
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            maxLines = 1
        }
        val txtValue = TextView(context).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        val dotBarRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val txtSub = TextView(context).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        col.addView(txtTitle)
        col.addView(txtValue)
        col.addView(dotBarRow)
        col.addView(txtSub)
        root.addView(col)
        root.setTag(R.id.tag_widget_holder_1, txtTitle)
        root.setTag(R.id.tag_widget_holder_2, txtValue)
        root.setTag(R.id.tag_widget_holder_3, dotBarRow)
        root.setTag(R.id.tag_widget_holder_4, txtSub)
        return root
    }

    fun updateScreenTimeWidget(
        context: Context,
        root: View,
        aodMode: Boolean,
        force: Boolean = false,
        accentColor: Int = Color.WHITE
    ) {
        root.setTag(R.id.tag_widget_accent, accentColor)
        root.tag = aodMode
        val d = root.resources.displayMetrics.density
        fun dpFast(v: Int): Int = (v * d).toInt()
        val wFast = (root.width.takeIf { it > 0 } ?: root.layoutParams?.width ?: dpFast(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dpFast(84))
        val hFast = (root.height.takeIf { it > 0 } ?: root.layoutParams?.height ?: dpFast(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dpFast(72))
        val nowElapsed = SystemClock.elapsedRealtime()
        val cachedMins = cachedTodayMinutes
        if (!force && cachedMins >= 0 && nowElapsed - lastUsageQueryMs < SCREEN_TIME_CACHE_TTL_MS) {
            val hrFast = cachedMins / 60
            val remFast = cachedMins % 60
            val valFast = if (hrFast > 0) "${hrFast}H ${remFast}M" else "${remFast}M"
            val keyFast = "$valFast|TODAY|$aodMode|$wFast|$hFast|$accentColor"
            if (root.getTag(R.id.tag_widget_last_key) == keyFast) return
        }

        queryTodayScreenTimeMinutesAsync(context, forceRefresh = force) { mins ->
            root.post {
                val latestAccent = (root.getTag(R.id.tag_widget_accent) as? Int) ?: accentColor
                val latestAod = (root.tag as? Boolean) ?: aodMode
                fun dp(v: Int): Int = (v * d).toInt()
                val txtTitle = root.getTag(R.id.tag_widget_holder_1) as? TextView ?: return@post
                val txtValue = root.getTag(R.id.tag_widget_holder_2) as? TextView ?: return@post
                val dotBarRow = root.getTag(R.id.tag_widget_holder_3) as? LinearLayout ?: return@post
                val txtSub = root.getTag(R.id.tag_widget_holder_4) as? TextView ?: return@post

                val w = (root.width.takeIf { it > 0 } ?: root.layoutParams?.width ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dp(84))
                val h = (root.height.takeIf { it > 0 } ?: root.layoutParams?.height ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dp(72))
                val minDimDp = min(w, h) / d
                val valueStr = if (mins != null) {
                    val hr = mins / 60
                    val rem = mins % 60
                    if (hr > 0) "${hr}H ${rem}M" else "${rem}M"
                } else {
                    "ALLOW"
                }
                val subStr = if (mins != null) "TODAY" else "USAGE ACCESS"
                val key = "$valueStr|$subStr|$latestAod|$w|$h|$latestAccent"
                if (!force && root.getTag(R.id.tag_widget_last_key) == key) return@post
                root.setTag(R.id.tag_widget_last_key, key)

                val customTint = (latestAccent != Color.WHITE)
                root.background = cardBackground(latestAod, dp(22).toFloat(), dp(1))
                txtTitle.setTextColor(if (latestAod) 0x88B0B0B8.toInt() else 0xFFA4A4AE.toInt())
                txtTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, (minDimDp * 0.068f).coerceIn(8f, 12f))

                txtValue.text = valueStr
                txtValue.setTextColor(if (customTint) latestAccent else if (latestAod) 0xFFDADAE0.toInt() else Color.WHITE)
                txtValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, (minDimDp * 0.21f).coerceIn(15f, 36f))

                val showSub = h >= dp(96)
                txtSub.visibility = if (showSub) View.VISIBLE else View.GONE
                txtSub.text = subStr
                txtSub.setTextColor(if (latestAod) 0x77909098.toInt() else 0xFF8C8C96.toInt())
                txtSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, (minDimDp * 0.062f).coerceIn(7.5f, 11f))

                val showDots = h >= dp(104) && w >= dp(116)
                dotBarRow.visibility = if (showDots) View.VISIBLE else View.GONE
                if (showDots) {
                    dotBarRow.removeAllViews()
                    val dotsCount = ((w / d) / 18f).toInt().coerceIn(5, 12)
                    val filled = if (mins != null) ((mins / 360f) * dotsCount).toInt().coerceIn(1, dotsCount) else 2
                    val dotPx = dp(min(9, ((minDimDp * 0.06f).toInt().coerceAtLeast(5))))
                    for (i in 0 until dotsCount) {
                        val isLit = i < filled
                        dotBarRow.addView(View(context).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                if (latestAod) {
                                    setColor(Color.TRANSPARENT)
                                    setStroke(dp(1), if (isLit) latestAccent else 0x38FFFFFF)
                                } else {
                                    setColor(if (isLit) latestAccent else 0x30FFFFFF)
                                }
                            }
                            layoutParams = LinearLayout.LayoutParams(dotPx, dotPx).apply {
                                marginStart = dp(2)
                                marginEnd = dp(2)
                            }
                        })
                    }
                }
            }
        }
    }

    fun buildMonthCalendarWidget(context: Context): FrameLayout {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val root = object : FrameLayout(context) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val savedAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: Color.WHITE
                post {
                    val curAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: savedAccent
                    updateMonthCalendarWidget(this, Date(), tag as? Boolean ?: false, force = true, accentColor = curAccent)
                }
            }
        }.apply {
            tag = false
            setTag(R.id.tag_widget_accent, Color.WHITE)
            background = cardBackground(false, dp(22).toFloat(), dp(1))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                Gravity.TOP or Gravity.START
            ).apply {
                marginStart = dp(18)
                topMargin = dp(350)
            }
        }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val txtMonthHeader = TextView(context).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(4) }
        }
        val gridCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        col.addView(txtMonthHeader)
        col.addView(gridCol)
        root.addView(col)
        root.setTag(R.id.tag_widget_holder_1, txtMonthHeader)
        root.setTag(R.id.tag_widget_holder_2, gridCol)
        return root
    }

    fun updateMonthCalendarWidget(
        root: View,
        now: Date,
        aodMode: Boolean,
        force: Boolean = false,
        accentColor: Int = Color.WHITE
    ) {
        val d = root.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val txtMonthHeader = root.getTag(R.id.tag_widget_holder_1) as? TextView ?: return
        val gridCol = root.getTag(R.id.tag_widget_holder_2) as? LinearLayout ?: return
        val w = (root.width.takeIf { it > 0 } ?: root.layoutParams?.width ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dp(92))
        val h = (root.height.takeIf { it > 0 } ?: root.layoutParams?.height ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dp(84))

        val cal = Calendar.getInstance().apply { time = now }
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH)
        val todayDay = cal.get(Calendar.DAY_OF_MONTH)
        val headerStr = SimpleDateFormat("MMM yyyy", Locale.getDefault()).format(now).uppercase(Locale.getDefault())

        val key = "$year-$month-$todayDay|$aodMode|$w|$h|$accentColor"
        if (!force && root.getTag(R.id.tag_widget_last_key) == key) return
        root.setTag(R.id.tag_widget_last_key, key)
        root.setTag(R.id.tag_widget_accent, accentColor)
        root.tag = aodMode

        root.background = cardBackground(aodMode, dp(22).toFloat(), dp(1))
        val minDimDp = min(w, h) / d
        val customTint = (accentColor != Color.WHITE)
        val highlightColor = if (customTint) accentColor else 0xFFD71921.toInt()

        txtMonthHeader.text = headerStr
        txtMonthHeader.setTextColor(
            when {
                customTint -> accentColor
                aodMode -> 0xBBA8A8B2.toInt()
                else -> Color.WHITE
            }
        )
        txtMonthHeader.setTextSize(TypedValue.COMPLEX_UNIT_SP, (minDimDp * 0.068f).coerceIn(8f, 12.5f))

        val firstCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        val firstDow = ((firstCal.get(Calendar.DAY_OF_WEEK) + 5) % 7) // 0=Mon..6=Sun
        val daysInMonth = firstCal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val totalCells = firstDow + daysInMonth
        val weekRows = ((totalCells + 6) / 7).coerceIn(4, 6)

        gridCol.removeAllViews()
        val cellSp = (minDimDp * 0.056f).coerceIn(6.5f, 10.5f)
        val headerRow = LinearLayout(root.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val dayLabels = arrayOf("M", "T", "W", "T", "F", "S", "S")
        dayLabels.forEach { ch ->
            headerRow.addView(TextView(root.context).apply {
                text = ch
                setTextSize(TypedValue.COMPLEX_UNIT_SP, (cellSp * 0.9f).coerceAtLeast(6f))
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(if (aodMode) 0x779898A2.toInt() else 0xFF8A8A94.toInt())
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            })
        }
        gridCol.addView(headerRow)

        var dayCursor = 1
        for (r in 0 until weekRows) {
            val row = LinearLayout(root.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            }
            for (c in 0 until 7) {
                val cellIdx = r * 7 + c
                val inMonth = cellIdx >= firstDow && dayCursor <= daysInMonth
                val dNum = if (inMonth) dayCursor++ else 0
                val isToday = inMonth && dNum == todayDay
                row.addView(TextView(root.context).apply {
                    text = if (inMonth) dNum.toString() else ""
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, cellSp)
                    typeface = Typeface.create(Typeface.MONOSPACE, if (isToday) Typeface.BOLD else Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(
                        when {
                            isToday && aodMode -> highlightColor
                            isToday -> LockLayoutConfig.contrastIconColor(highlightColor)
                            aodMode -> 0x88C8C8D0.toInt()
                            else -> 0xFFE2E2EA.toInt()
                        }
                    )
                    if (isToday) {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            if (aodMode) {
                                setColor(Color.TRANSPARENT)
                                setStroke(dp(1), highlightColor)
                            } else {
                                setColor(highlightColor)
                            }
                        }
                    }
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                })
            }
            gridCol.addView(row)
        }
    }

    private class DayProgressTriangleView(context: Context) : View(context) {
        var hour12: Int = 0
        var minute: Int = 0
        var remPct: Int = 100
        var remHoursText: String = "24H LEFT"
        var aodMode: Boolean = false
        var accentColor: Int = Color.WHITE

        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        private val dotOval = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val d = resources.displayMetrics.density
            val minDim = min(w, h)
            val customTint = (accentColor != Color.WHITE)
            val activeColor = if (customTint) accentColor else Color.WHITE
            val currentColor = if (!customTint && !aodMode) 0xFFD71921.toInt() else activeColor

            val dotR = (minDim * 0.088f).coerceIn(5.5f * d, 14f * d)
            val cx = w * 0.50f
            val topY = dotR + 6f * d
            val botY = h - dotR - 6f * d
            val triH = (botY - topY).coerceAtLeast(24f * d)
            val halfW = min(w * 0.50f - dotR - 6f * d, triH * 0.62f).coerceAtLeast(18f * d)
            val midY = topY + triH * 0.50f

            // 6 dots forming a hollow triangle perimeter
            val dotXs = floatArrayOf(
                cx,
                cx + halfW * 0.54f,
                cx + halfW,
                cx,
                cx - halfW,
                cx - halfW * 0.54f
            )
            val dotYs = floatArrayOf(
                topY,
                midY,
                botY,
                botY,
                botY,
                midY
            )

            val hMod = ((hour12 % 12) + 12) % 12
            val tenMinSteps = (minute / 10).coerceIn(0, 5)
            val stepSweep = tenMinSteps * 60f

            ringPaint.strokeWidth = (1.3f * d).coerceAtLeast(1f)
            for (i in 0 until 6) {
                val sweep: Float
                val isCurrent: Boolean
                if (hMod < 6) {
                    when {
                        i < hMod -> {
                            sweep = 360f
                            isCurrent = false
                        }
                        i == hMod -> {
                            sweep = stepSweep
                            isCurrent = true
                        }
                        else -> {
                            sweep = 0f
                            isCurrent = false
                        }
                    }
                } else {
                    val emptyIdx = hMod - 6
                    when {
                        i < emptyIdx -> {
                            sweep = 0f
                            isCurrent = false
                        }
                        i == emptyIdx -> {
                            sweep = 360f - stepSweep
                            isCurrent = true
                        }
                        else -> {
                            sweep = 360f
                            isCurrent = false
                        }
                    }
                }

                val dx = dotXs[i]
                val dy = dotYs[i]
                dotOval.set(dx - dotR, dy - dotR, dx + dotR, dy + dotR)

                if (!aodMode) {
                    fillPaint.color = 0x1AFFFFFF
                    canvas.drawCircle(dx, dy, dotR, fillPaint)
                }
                ringPaint.color = if (aodMode) 0x44FFFFFF else 0x36FFFFFF
                canvas.drawCircle(dx, dy, dotR, ringPaint)

                if (sweep > 0f) {
                    fillPaint.color = if (isCurrent && !aodMode) currentColor else activeColor
                    if (sweep >= 359f) {
                        canvas.drawCircle(dx, dy, dotR, fillPaint)
                    } else {
                        canvas.drawArc(dotOval, -90f, sweep, true, fillPaint)
                    }
                }
            }

            // Remaining day displayed inside the triangle
            val textCenterY = topY + triH * 0.62f
            pctPaint.color = if (customTint) accentColor else if (aodMode) 0xFFDADAE0.toInt() else Color.WHITE
            pctPaint.textSize = (minDim * 0.165f).coerceIn(11f * d, 24f * d)
            canvas.drawText("$remPct%", cx, textCenterY, pctPaint)

            subPaint.color = if (aodMode) 0x889E9EA8.toInt() else 0xFF8E8E98.toInt()
            subPaint.textSize = (minDim * 0.068f).coerceIn(6.5f * d, 10f * d)
            canvas.drawText(remHoursText, cx, textCenterY + subPaint.textSize * 1.25f, subPaint)
        }
    }

    fun buildDayProgressWidget(context: Context): FrameLayout {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val root = object : FrameLayout(context) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val savedAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: Color.WHITE
                post {
                    val curAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: savedAccent
                    updateDayProgressWidget(this, Date(), tag as? Boolean ?: false, force = true, accentColor = curAccent)
                }
            }
        }.apply {
            tag = false
            setTag(R.id.tag_widget_accent, Color.WHITE)
            background = cardBackground(false, dp(22).toFloat(), dp(1))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                Gravity.TOP or Gravity.START
            ).apply {
                marginStart = dp(18)
                topMargin = dp(350)
            }
        }

        val triView = DayProgressTriangleView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        root.addView(triView)
        root.setTag(R.id.tag_widget_holder_1, triView)
        return root
    }

    fun updateDayProgressWidget(
        root: View,
        now: Date,
        aodMode: Boolean,
        force: Boolean = false,
        accentColor: Int = Color.WHITE
    ) {
        val d = root.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val triView = root.getTag(R.id.tag_widget_holder_1) as? DayProgressTriangleView ?: return
        val w = (root.width.takeIf { it > 0 } ?: root.layoutParams?.width ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dp(84))
        val h = (root.height.takeIf { it > 0 } ?: root.layoutParams?.height ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dp(72))

        val cal = Calendar.getInstance().apply { time = now }
        val minsPassed = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val minsLeft = (1440 - minsPassed).coerceAtLeast(0)
        val remPct = ((minsLeft / 1440f) * 100f).toInt().coerceIn(0, 100)
        val hour12 = cal.get(Calendar.HOUR)
        val minute = cal.get(Calendar.MINUTE)
        val tenMinStep = minute / 10
        val remHoursText = "${minsLeft / 60}H ${minsLeft % 60}M"

        val key = "$remPct|$hour12|$tenMinStep|$aodMode|$w|$h|$accentColor"
        if (!force && root.getTag(R.id.tag_widget_last_key) == key) return
        root.setTag(R.id.tag_widget_last_key, key)
        root.setTag(R.id.tag_widget_accent, accentColor)
        root.tag = aodMode

        root.background = cardBackground(aodMode, dp(22).toFloat(), dp(1))
        triView.hour12 = hour12
        triView.minute = minute
        triView.remPct = remPct
        triView.remHoursText = remHoursText
        triView.aodMode = aodMode
        triView.accentColor = accentColor
        triView.invalidate()
    }

    fun buildBatteryRingWidget(context: Context): FrameLayout {
        val d = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val root = object : FrameLayout(context) {
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val savedAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: Color.WHITE
                post {
                    val curAccent = (getTag(R.id.tag_widget_accent) as? Int) ?: savedAccent
                    updateBatteryRingWidget(context, this, tag as? Boolean ?: false, force = true, accentColor = curAccent)
                }
            }
        }.apply {
            tag = false
            setTag(R.id.tag_widget_accent, Color.WHITE)
            background = cardBackground(false, dp(22).toFloat(), dp(1))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = FrameLayout.LayoutParams(
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                dp(LockLayoutConfig.STANDARD_WIDGET_DP),
                Gravity.TOP or Gravity.START
            ).apply {
                marginStart = dp(18)
                topMargin = dp(350)
            }
        }

        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val txtTitle = TextView(context).apply {
            text = "BATTERY"
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            gravity = Gravity.CENTER
            maxLines = 1
        }
        val txtLevel = TextView(context).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            maxLines = 1
        }
        val dotBarRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        val txtStatus = TextView(context).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        col.addView(txtTitle)
        col.addView(txtLevel)
        col.addView(dotBarRow)
        col.addView(txtStatus)
        root.addView(col)
        root.setTag(R.id.tag_widget_holder_1, txtTitle)
        root.setTag(R.id.tag_widget_holder_2, txtLevel)
        root.setTag(R.id.tag_widget_holder_3, dotBarRow)
        root.setTag(R.id.tag_widget_holder_4, txtStatus)
        return root
    }

    fun updateBatteryRingWidget(
        context: Context,
        root: View,
        aodMode: Boolean,
        force: Boolean = false,
        accentColor: Int = Color.WHITE
    ) {
        val d = root.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val txtTitle = root.getTag(R.id.tag_widget_holder_1) as? TextView ?: return
        val txtLevel = root.getTag(R.id.tag_widget_holder_2) as? TextView ?: return
        val dotBarRow = root.getTag(R.id.tag_widget_holder_3) as? LinearLayout ?: return
        val txtStatus = root.getTag(R.id.tag_widget_holder_4) as? TextView ?: return

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val intent = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val rawLevel = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val rawScale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (rawLevel >= 0 && rawScale > 0) ((rawLevel * 100f) / rawScale).toInt().coerceIn(0, 100)
        else (bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 85).coerceIn(0, 100)
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val statusStr = when (status) {
            BatteryManager.BATTERY_STATUS_FULL -> "FULL"
            BatteryManager.BATTERY_STATUS_CHARGING -> "CHARGING"
            else -> if (pct <= 20) "LOW POWER" else "READY"
        }

        val w = (root.width.takeIf { it > 0 } ?: root.layoutParams?.width ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dp(84))
        val h = (root.height.takeIf { it > 0 } ?: root.layoutParams?.height ?: dp(LockLayoutConfig.STANDARD_WIDGET_DP)).coerceAtLeast(dp(72))

        val key = "$pct|$statusStr|$aodMode|$w|$h|$accentColor"
        if (!force && root.getTag(R.id.tag_widget_last_key) == key) return
        root.setTag(R.id.tag_widget_last_key, key)
        root.setTag(R.id.tag_widget_accent, accentColor)
        root.tag = aodMode

        root.background = cardBackground(aodMode, dp(22).toFloat(), dp(1))
        val minDimDp = min(w, h) / d
        val customTint = (accentColor != Color.WHITE)
        val activeColor = when {
            customTint -> accentColor
            pct <= 20 -> 0xFFD71921.toInt()
            isCharging -> 0xFF7CA385.toInt()
            else -> Color.WHITE
        }

        txtTitle.setTextColor(if (aodMode) 0x88B0B0B8.toInt() else 0xFFA4A4AE.toInt())
        txtTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, (minDimDp * 0.068f).coerceIn(8f, 12f))

        txtLevel.text = "$pct%"
        txtLevel.setTextColor(if (customTint || isCharging || pct <= 20) activeColor else if (aodMode) 0xFFDADAE0.toInt() else Color.WHITE)
        txtLevel.setTextSize(TypedValue.COMPLEX_UNIT_SP, (minDimDp * 0.22f).coerceIn(15f, 36f))

        val showSub = h >= dp(96)
        txtStatus.visibility = if (showSub) View.VISIBLE else View.GONE
        txtStatus.text = statusStr
        txtStatus.setTextColor(if (aodMode) 0x77909098.toInt() else 0xFF8C8C96.toInt())
        txtStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, (minDimDp * 0.062f).coerceIn(7.5f, 11f))

        val showDots = h >= dp(104) && w >= dp(116)
        dotBarRow.visibility = if (showDots) View.VISIBLE else View.GONE
        if (showDots) {
            dotBarRow.removeAllViews()
            val dotsCount = 10
            val filled = ((pct / 100f) * dotsCount).toInt().coerceIn(if (pct > 0) 1 else 0, dotsCount)
            val dotPx = dp(min(9, ((minDimDp * 0.056f).toInt().coerceAtLeast(5))))
            for (i in 0 until dotsCount) {
                val isLit = i < filled
                dotBarRow.addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        if (aodMode) {
                            setColor(Color.TRANSPARENT)
                            setStroke(dp(1), if (isLit) activeColor else 0x38FFFFFF)
                        } else {
                            setColor(if (isLit) activeColor else 0x30FFFFFF)
                        }
                    }
                    layoutParams = LinearLayout.LayoutParams(dotPx, dotPx).apply {
                        marginStart = dp(2)
                        marginEnd = dp(2)
                    }
                })
            }
        }
    }
}
