package com.personal.nothingmusicwidget

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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

    private val bgExecutor = Executors.newSingleThreadExecutor()
    @Volatile
    private var cachedTodayMinutes: Int = -1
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

    fun queryTodayScreenTimeMinutesAsync(context: Context, onReady: (Int?) -> Unit) {
        val appCtx = context.applicationContext
        if (!hasUsageStatsPermission(appCtx)) {
            onReady(null)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val cached = cachedTodayMinutes
        if (cached >= 0 && now - lastUsageQueryMs < 60_000L) {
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
                    val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs)
                    val totalMs = stats
                        ?.filter { it.lastTimeStamp >= startMs && it.packageName != "android" }
                        ?.sumOf { it.totalTimeInForeground }
                        ?: 0L
                    (totalMs / 60_000L).toInt().coerceAtLeast(0)
                }
            }.getOrDefault(-1)
            if (mins >= 0) {
                cachedTodayMinutes = mins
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
        if (!force && cachedMins >= 0 && nowElapsed - lastUsageQueryMs < 60_000L) {
            val hrFast = cachedMins / 60
            val remFast = cachedMins % 60
            val valFast = if (hrFast > 0) "${hrFast}H ${remFast}M" else "${remFast}M"
            val keyFast = "$valFast|TODAY|$aodMode|$wFast|$hFast|$accentColor"
            if (root.getTag(R.id.tag_widget_last_key) == keyFast) return
        }

        queryTodayScreenTimeMinutesAsync(context) { mins ->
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
}
