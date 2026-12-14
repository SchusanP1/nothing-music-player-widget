package com.personal.nothingmusicwidget

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shared persistence and rendering configuration for lock-screen elements, visibility toggles,
 * freeform normalized positions, scale factors, and Nothing OS clock themes so the live
 * LockScreenPreviewActivity studio and LockScreenPlayerActivity render identically.
 */
object LockLayoutConfig {

    private const val PREFS = "nothing_lock_layout_prefs"

    const val ELEM_CLOCK = "clock"
    const val ELEM_MINI_CLOCK = "mini_clock"
    const val ELEM_WIDGET_CALENDAR = "widget_calendar"
    const val ELEM_WIDGET_MONTH_CALENDAR = "widget_month_calendar"
    const val ELEM_WIDGET_SCREENTIME = "widget_screentime"
    const val ELEM_WIDGET_DAY_PROGRESS = "widget_day_progress"
    const val ELEM_WIDGET_BATTERY_RING = "widget_battery_ring"
    const val ELEM_WIDGET_COMPASS = "widget_compass"
    const val ELEM_WIDGET_FLAPPY = "widget_flappy"
    const val ELEM_WIDGET_SNAKE = "widget_snake"
    const val ELEM_CARD = "card"
    const val ELEM_TIMER = "elem_timer"
    const val ELEM_ECO = "elem_eco"
    const val ELEM_STAY_ON = "stay_on"
    const val ELEM_WIDGET_1 = "widget_1"
    const val ELEM_WIDGET_2 = "widget_2"
    const val ELEM_UNLOCK = "unlock"
    const val ELEM_BATTERY = "battery"
    const val ELEM_TORCH = "torch"
    const val ELEM_MUTE = "mute"
    const val ELEM_LANDSCAPE_LYRICS = "landscape_lyrics"

    // Virtual IDs for adjusting brightness/AOD/visibility of card inner icons in Studio
    const val INNER_TIMER = "inner_timer"
    const val INNER_ECO = "inner_eco"
    const val INNER_OUTPUT = "inner_output"

    const val SHAPE_AUTO = 0
    const val SHAPE_SQUARE = 1
    const val SHAPE_WIDE = 2
    const val SHAPE_TALL = 3

    const val STANDARD_WIDGET_DP = 164

    private const val KEY_SHOW_TIMER = "card_show_timer"
    private const val KEY_SHOW_ECO = "card_show_eco"
    private const val KEY_SHOW_OUTPUT = "card_show_output"
    private const val KEY_ALPHA_TIMER = "card_alpha_timer"
    private const val KEY_ALPHA_ECO = "card_alpha_eco"
    private const val KEY_ALPHA_OUTPUT = "card_alpha_output"
    private const val KEY_AOD_TIMER = "card_aod_timer"
    private const val KEY_AOD_ECO = "card_aod_eco"
    private const val KEY_AOD_OUTPUT = "card_aod_output"
    private const val KEY_COLOR_TIMER = "card_color_timer"
    private const val KEY_COLOR_ECO = "card_color_eco"
    private const val KEY_COLOR_OUTPUT = "card_color_output"

    // Curated aesthetic matte & monochrome palette (plus signature Nothing Red)
    val COLOR_SWATCHES = listOf(
        Color.WHITE,
        0xFFEAE6DF.toInt(), // Warm Bone
        0xFF9898A2.toInt(), // Muted Silver
        0xFFD71921.toInt(), // Nothing Red
        0xFFC86458.toInt(), // Matte Terracotta
        0xFFD19A58.toInt(), // Ochre Sand
        0xFFC4B08B.toInt(), // Desert Taupe
        0xFF7CA385.toInt(), // Sage Moss
        0xFF5D9694.toInt(), // Eucalyptus Teal
        0xFF7393B3.toInt(), // Slate Mist
        0xFF7C80AD.toInt(), // Dusk Indigo
        0xFF9F88AE.toInt(), // Dusty Lavender
        0xFFB37988.toInt()  // Muted Mauve
    )

    fun contrastIconColor(bgColor: Int): Int {
        val lum = (0.299 * Color.red(bgColor) +
            0.587 * Color.green(bgColor) +
            0.114 * Color.blue(bgColor)) / 255.0
        return if (lum > 0.56) Color.BLACK else Color.WHITE
    }

    @Volatile
    var configGeneration: Long = 1L
        private set

    private val elementCache = HashMap<String, ElementLayout>(16)
    @Volatile
    private var innerTogglesCache: CardInnerToggles? = null
    private val dateFormatCache = HashMap<String, SimpleDateFormat>(16)

    data class ElementLayout(
        val enabled: Boolean = true,
        val hasCustomPos: Boolean = false,
        val fracX: Float = 0.5f,
        val fracY: Float = 0.5f,
        val scale: Float = 1.0f,
        val alpha: Float = 1.0f,
        val widgetShape: Int = SHAPE_AUTO,
        val aodMode: Boolean = false,
        val widthDp: Int = 0,
        val heightDp: Int = 0,
        val accentColor: Int = Color.WHITE
    )

    data class CardInnerToggles(
        val showSleepTimer: Boolean = true,
        val showPowerSaver: Boolean = true,
        val showOutputPill: Boolean = true,
        val timerAlpha: Float = 1.0f,
        val ecoAlpha: Float = 1.0f,
        val outputAlpha: Float = 1.0f,
        val timerAod: Boolean = false,
        val ecoAod: Boolean = false,
        val outputAod: Boolean = false,
        val timerColor: Int = Color.WHITE,
        val ecoColor: Int = Color.WHITE,
        val outputColor: Int = Color.WHITE
    )

    data class ClockThemeSpec(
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
        val stackedTime: Boolean = false,
        val dotTime: Boolean = false,
        val dotDate: Boolean = false,
        val hollowDots: Boolean = false
    )

    val ALL_ELEMENTS = listOf(
        ELEM_CLOCK,
        ELEM_MINI_CLOCK,
        ELEM_WIDGET_CALENDAR,
        ELEM_WIDGET_MONTH_CALENDAR,
        ELEM_WIDGET_SCREENTIME,
        ELEM_WIDGET_DAY_PROGRESS,
        ELEM_WIDGET_BATTERY_RING,
        ELEM_WIDGET_COMPASS,
        ELEM_WIDGET_FLAPPY,
        ELEM_WIDGET_SNAKE,
        ELEM_CARD,
        ELEM_TIMER,
        ELEM_ECO,
        ELEM_STAY_ON,
        ELEM_TORCH,
        ELEM_MUTE,
        ELEM_LANDSCAPE_LYRICS,
        ELEM_WIDGET_1,
        ELEM_WIDGET_2,
        ELEM_UNLOCK,
        ELEM_BATTERY
    )

    fun displayName(id: String): String = when (id) {
        ELEM_CLOCK -> "DEFAULT NOTHING CLOCK & DATE"
        ELEM_MINI_CLOCK -> "NOTHING CLOCK WIDGET"
        ELEM_WIDGET_CALENDAR -> "NOTHING CALENDAR WIDGET"
        ELEM_WIDGET_MONTH_CALENDAR -> "NOTHING MONTH CALENDAR"
        ELEM_WIDGET_SCREENTIME -> "NOTHING SCREEN TIME WIDGET"
        ELEM_WIDGET_DAY_PROGRESS -> "NOTHING DAY PROGRESS"
        ELEM_WIDGET_BATTERY_RING -> "NOTHING BATTERY WIDGET"
        ELEM_WIDGET_COMPASS -> "NOTHING COMPASS WIDGET"
        ELEM_WIDGET_FLAPPY -> "GAME: FLAPPY DOT"
        ELEM_WIDGET_SNAKE -> "GAME: SNAKE DOT"
        ELEM_CARD -> "MUSIC PLAYER CARD"
        ELEM_TIMER -> "SLEEP TIMER BUTTON"
        ELEM_ECO -> "BATTERY SAVER BUTTON"
        ELEM_STAY_ON -> "STAY ON BUTTON"
        ELEM_TORCH -> "TORCH BUTTON"
        ELEM_MUTE -> "MUTE BUTTON"
        ELEM_LANDSCAPE_LYRICS -> "TILT LYRICS BUTTON"
        ELEM_WIDGET_1 -> "CUSTOM WIDGET 1"
        ELEM_WIDGET_2 -> "CUSTOM WIDGET 2"
        ELEM_UNLOCK -> "FINGERPRINT GLOW"
        ELEM_BATTERY -> "BATTERY %"
        INNER_TIMER -> "CARD: SLEEP TIMER ICON"
        INNER_ECO -> "CARD: BATTERY SAVER ICON"
        INNER_OUTPUT -> "CARD: OUTPUT ROUTE PILL"
        else -> id.uppercase()
    }

    fun isInnerId(id: String): Boolean =
        id == INNER_OUTPUT

    fun isBuiltInBoxWidgetId(id: String): Boolean =
        id == ELEM_MINI_CLOCK ||
            id == ELEM_WIDGET_CALENDAR ||
            id == ELEM_WIDGET_MONTH_CALENDAR ||
            id == ELEM_WIDGET_SCREENTIME ||
            id == ELEM_WIDGET_DAY_PROGRESS ||
            id == ELEM_WIDGET_BATTERY_RING ||
            id == ELEM_WIDGET_COMPASS ||
            id == ELEM_WIDGET_FLAPPY ||
            id == ELEM_WIDGET_SNAKE

    fun defaultElementLayout(id: String): ElementLayout =
        ElementLayout(enabled = !isBuiltInBoxWidgetId(id))

    fun isResizableWidgetId(id: String): Boolean =
        isBuiltInBoxWidgetId(id) ||
            id == ELEM_WIDGET_1 ||
            id == ELEM_WIDGET_2

    fun shapeLabel(shape: Int): String = when (shape) {
        SHAPE_SQUARE -> "SIZE: SQ"
        SHAPE_WIDE -> "SIZE: WIDE"
        SHAPE_TALL -> "SIZE: TALL"
        else -> "SIZE: AUTO"
    }

    fun getElement(context: Context, id: String): ElementLayout {
        elementCache[id]?.let { return it }
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val defaultEnabled = when (id) {
            ELEM_ECO -> sp.getBoolean(KEY_SHOW_ECO, true)
            ELEM_TIMER -> sp.getBoolean(KEY_SHOW_TIMER, true)
            else -> !isBuiltInBoxWidgetId(id)
        }
        val defaultAlpha = when (id) {
            ELEM_ECO -> sp.getFloat(KEY_ALPHA_ECO, 1.0f)
            ELEM_TIMER -> sp.getFloat(KEY_ALPHA_TIMER, 1.0f)
            else -> 1.0f
        }
        val defaultAod = when (id) {
            ELEM_ECO -> sp.getBoolean(KEY_AOD_ECO, false)
            ELEM_TIMER -> sp.getBoolean(KEY_AOD_TIMER, false)
            else -> false
        }
        val defaultColor = when (id) {
            ELEM_ECO -> sp.getInt(KEY_COLOR_ECO, Color.WHITE)
            ELEM_TIMER -> sp.getInt(KEY_COLOR_TIMER, Color.WHITE)
            else -> Color.WHITE
        }
        val loaded = ElementLayout(
            enabled = sp.getBoolean("${id}_enabled", defaultEnabled),
            hasCustomPos = sp.getBoolean("${id}_custom", false),
            fracX = sp.getFloat("${id}_fx", 0.5f).coerceIn(0f, 1f),
            fracY = sp.getFloat("${id}_fy", 0.5f).coerceIn(0f, 1f),
            scale = sp.getFloat("${id}_scale", 1.0f).coerceIn(0.55f, 1.50f),
            alpha = sp.getFloat("${id}_alpha", defaultAlpha).coerceIn(0.05f, 1.0f),
            widgetShape = sp.getInt("${id}_wshape", SHAPE_AUTO).coerceIn(0, 3),
            aodMode = sp.getBoolean("${id}_aod", defaultAod),
            widthDp = sp.getInt("${id}_wdp", 0).coerceIn(0, 420),
            heightDp = sp.getInt("${id}_hdp", 0).coerceIn(0, 420),
            accentColor = sp.getInt("${id}_color", defaultColor)
        )
        elementCache[id] = loaded
        return loaded
    }

    fun saveElement(context: Context, id: String, cfg: ElementLayout) {
        val clean = cfg.copy(
            fracX = cfg.fracX.coerceIn(0f, 1f),
            fracY = cfg.fracY.coerceIn(0f, 1f),
            scale = cfg.scale.coerceIn(0.55f, 1.50f),
            alpha = cfg.alpha.coerceIn(0.05f, 1.0f),
            widgetShape = cfg.widgetShape.coerceIn(0, 3),
            widthDp = cfg.widthDp.coerceIn(0, 420),
            heightDp = cfg.heightDp.coerceIn(0, 420)
        )
        elementCache[id] = clean
        configGeneration++
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("${id}_enabled", clean.enabled)
            .putBoolean("${id}_custom", clean.hasCustomPos)
            .putFloat("${id}_fx", clean.fracX)
            .putFloat("${id}_fy", clean.fracY)
            .putFloat("${id}_scale", clean.scale)
            .putFloat("${id}_alpha", clean.alpha)
            .putInt("${id}_wshape", clean.widgetShape)
            .putBoolean("${id}_aod", clean.aodMode)
            .putInt("${id}_wdp", clean.widthDp)
            .putInt("${id}_hdp", clean.heightDp)
            .putInt("${id}_color", clean.accentColor)
            .commit()
    }

    fun getCardInnerToggles(context: Context): CardInnerToggles {
        innerTogglesCache?.let { return it }
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val loaded = CardInnerToggles(
            showSleepTimer = sp.getBoolean(KEY_SHOW_TIMER, true),
            showPowerSaver = sp.getBoolean(KEY_SHOW_ECO, true),
            showOutputPill = sp.getBoolean(KEY_SHOW_OUTPUT, true),
            timerAlpha = sp.getFloat(KEY_ALPHA_TIMER, 1.0f).coerceIn(0.05f, 1.0f),
            ecoAlpha = sp.getFloat(KEY_ALPHA_ECO, 1.0f).coerceIn(0.05f, 1.0f),
            outputAlpha = sp.getFloat(KEY_ALPHA_OUTPUT, 1.0f).coerceIn(0.05f, 1.0f),
            timerAod = sp.getBoolean(KEY_AOD_TIMER, false),
            ecoAod = sp.getBoolean(KEY_AOD_ECO, false),
            outputAod = sp.getBoolean(KEY_AOD_OUTPUT, false),
            timerColor = sp.getInt(KEY_COLOR_TIMER, Color.WHITE),
            ecoColor = sp.getInt(KEY_COLOR_ECO, Color.WHITE),
            outputColor = sp.getInt(KEY_COLOR_OUTPUT, Color.WHITE)
        )
        innerTogglesCache = loaded
        return loaded
    }

    fun saveCardInnerToggles(context: Context, toggles: CardInnerToggles) {
        val clean = toggles.copy(
            timerAlpha = toggles.timerAlpha.coerceIn(0.05f, 1.0f),
            ecoAlpha = toggles.ecoAlpha.coerceIn(0.05f, 1.0f),
            outputAlpha = toggles.outputAlpha.coerceIn(0.05f, 1.0f)
        )
        innerTogglesCache = clean
        configGeneration++
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_TIMER, clean.showSleepTimer)
            .putBoolean(KEY_SHOW_ECO, clean.showPowerSaver)
            .putBoolean(KEY_SHOW_OUTPUT, clean.showOutputPill)
            .putFloat(KEY_ALPHA_TIMER, clean.timerAlpha)
            .putFloat(KEY_ALPHA_ECO, clean.ecoAlpha)
            .putFloat(KEY_ALPHA_OUTPUT, clean.outputAlpha)
            .putBoolean(KEY_AOD_TIMER, clean.timerAod)
            .putBoolean(KEY_AOD_ECO, clean.ecoAod)
            .putBoolean(KEY_AOD_OUTPUT, clean.outputAod)
            .putInt(KEY_COLOR_TIMER, clean.timerColor)
            .putInt(KEY_COLOR_ECO, clean.ecoColor)
            .putInt(KEY_COLOR_OUTPUT, clean.outputColor)
            .commit()
    }

    fun resetAll(context: Context) {
        elementCache.clear()
        innerTogglesCache = null
        configGeneration++
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    fun applyElementPositionAndScale(
        view: View,
        cfg: ElementLayout,
        parentW: Int,
        parentH: Int,
        padH: Int,
        padTop: Int,
        padBottom: Int
    ) {
        view.scaleX = cfg.scale
        view.scaleY = cfg.scale
        view.alpha = cfg.alpha.coerceIn(0.05f, 1.0f)
        if (!cfg.hasCustomPos || parentW <= 0 || parentH <= 0) return

        val lpExisting = view.layoutParams as? FrameLayout.LayoutParams
        var targetW = lpExisting?.width?.takeIf { it > 0 } ?: view.measuredWidth.takeIf { it > 0 } ?: view.width
        var targetH = lpExisting?.height?.takeIf { it > 0 } ?: view.measuredHeight.takeIf { it > 0 } ?: view.height
        if (targetW <= 0 || targetH <= 0) {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(parentW, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(parentH, View.MeasureSpec.AT_MOST)
            )
            targetW = view.measuredWidth
            targetH = view.measuredHeight
        }
        if (targetW <= 0 || targetH <= 0) return

        // Account for visual scale overflow around center pivot so scaled elements never clip off-screen
        val halfOverflowX = (((targetW * cfg.scale) - targetW) * 0.5f).coerceAtLeast(0f).toInt()
        val halfOverflowY = (((targetH * cfg.scale) - targetH) * 0.5f).coerceAtLeast(0f).toInt()
        val minLeft = padH + halfOverflowX
        val minTop = padTop + halfOverflowY
        val maxLeft = (parentW - padH - halfOverflowX - targetW).coerceAtLeast(minLeft)
        val maxTop = (parentH - padBottom - halfOverflowY - targetH).coerceAtLeast(minTop)
        val availW = (maxLeft - minLeft).coerceAtLeast(0)
        val availH = (maxTop - minTop).coerceAtLeast(0)
        val targetLeft = minLeft + (cfg.fracX.coerceIn(0f, 1f) * availW).toInt()
        val targetTop = minTop + (cfg.fracY.coerceIn(0f, 1f) * availH).toInt()

        val lp = lpExisting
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
        view.layoutParams = lp
    }

    private val cachedClockThemes: List<ClockThemeSpec> by lazy { listOf(
        ClockThemeSpec(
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
            dateSuffix = ""
        ),
        ClockThemeSpec(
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
            dateSuffix = ""
        ),
        ClockThemeSpec(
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
            dateSuffix = ""
        ),
        ClockThemeSpec(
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
            dateSuffix = ""
        ),
        ClockThemeSpec(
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
            dateSuffix = ""
        ),
        ClockThemeSpec(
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
            dateSuffix = " ]"
        ),
        ClockThemeSpec(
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
            dotTime = true
        ),
        ClockThemeSpec(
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
            dotTime = true
        ),
        ClockThemeSpec(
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
            stackedTime = true,
            dotTime = true
        ),
        ClockThemeSpec(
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
            dotTime = true,
            hollowDots = true
        ),
        ClockThemeSpec(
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
            dotTime = true,
            dotDate = true
        ),
        ClockThemeSpec(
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
            dotTime = true,
            hollowDots = true
        ),
        ClockThemeSpec(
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
            stackedTime = true,
            dotTime = true,
            dotDate = true
        ),
        ClockThemeSpec(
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
            stackedTime = false
        ),
        ClockThemeSpec(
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
            stackedTime = true
        ),
        ClockThemeSpec(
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
            dateSuffix = ""
        )
    ) }

    fun clockThemes(): List<ClockThemeSpec> = cachedClockThemes

    private fun cachedFormat(pattern: String, now: Date): String {
        val loc = Locale.getDefault()
        val key = "${loc.toLanguageTag()}|$pattern"
        val fmt = synchronized(dateFormatCache) {
            dateFormatCache.getOrPut(key) { SimpleDateFormat(pattern, loc) }
        }
        return synchronized(fmt) { fmt.format(now) }
    }

    fun renderClockViews(
        context: Context,
        themeIndex: Int,
        now: Date,
        lastKey: String,
        lastAppliedTheme: Int,
        imgDateDots: ImageView?,
        txtDate: TextView?,
        imgTimeDots: ImageView?,
        txtTime: TextView?,
        accentColor: Int = Color.WHITE
    ): Pair<String, Int> {
        val themes = clockThemes()
        val idx = themeIndex.mod(themes.size)
        val theme = themes[idx]
        val customTint = (accentColor != Color.WHITE)
        val effectiveTimeColor = if (customTint) accentColor else theme.timeColor
        val effectiveDateColor = if (customTint) {
            Color.argb(205, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        } else {
            theme.dateColor
        }

        val timeSingle = cachedFormat("HH:mm", now)
        val rawDate = cachedFormat(theme.datePattern, now)
        val formattedDate = "${theme.datePrefix}${if (theme.uppercaseDate) rawDate.uppercase(Locale.getDefault()) else rawDate}${theme.dateSuffix}"
        val clockKey = "$idx|$timeSingle|$formattedDate|$accentColor"
        if (lastKey == clockKey && lastAppliedTheme == idx) {
            return clockKey to idx
        }

        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()
        val hourText = timeSingle.substring(0, 2)
        val minText = timeSingle.substring(3, 5)

        if (theme.dotDate) {
            imgDateDots?.visibility = View.VISIBLE
            txtDate?.visibility = View.GONE
        } else {
            imgDateDots?.visibility = View.GONE
            txtDate?.visibility = View.VISIBLE
            txtDate?.text = formattedDate
        }

        if (theme.dotTime) {
            imgTimeDots?.visibility = View.VISIBLE
            txtTime?.visibility = View.GONE
        } else {
            imgTimeDots?.visibility = View.GONE
            txtTime?.visibility = View.VISIBLE
            txtTime?.text = if (theme.stackedTime) "$hourText\n$minText" else timeSingle
            txtTime?.setLineSpacing(0f, if (theme.stackedTime) 0.84f else 1.0f)
        }

        if (lastKey != clockKey) {
            if (theme.dotTime) {
                val lines = if (theme.stackedTime) listOf(hourText, minText) else listOf(timeSingle)
                val rowH = if (theme.stackedTime) dp(62) else dp(86)
                val gap = if (theme.stackedTime) dp(8) else 0
                val lp = imgTimeDots?.layoutParams as? LinearLayout.LayoutParams
                val targetH = if (theme.stackedTime) dp(132) else dp(86)
                if (lp == null || lp.height != targetH) {
                    imgTimeDots?.layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        targetH
                    ).apply { topMargin = dp(2) }
                }
                imgTimeDots?.setImageBitmap(
                    DotMatrixRenderer.renderDotMatrixClockLines(
                        lines = lines,
                        rowHeightPx = rowH,
                        color = effectiveTimeColor,
                        squareDots = false,
                        hollowRing = theme.hollowDots,
                        lineGapPx = gap
                    )
                )
            }
            if (theme.dotDate) {
                imgDateDots?.setImageBitmap(
                    DotMatrixRenderer.renderDotMatrixClockLines(
                        lines = listOf(formattedDate),
                        rowHeightPx = dp(19),
                        color = effectiveDateColor,
                        squareDots = false,
                        hollowRing = false
                    )
                )
            }
        }

        txtTime?.apply {
            if (lastAppliedTheme != idx) {
                typeface = theme.timeFont
                textSize = theme.timeSizeSp
                letterSpacing = theme.timeLetterSpacing
            }
            setTextColor(effectiveTimeColor)
        }
        txtDate?.apply {
            if (lastAppliedTheme != idx) {
                typeface = theme.dateFont
                textSize = theme.dateSizeSp
                letterSpacing = theme.dateLetterSpacing
                background = null
                setPadding(0, 0, 0, 0)
            }
            setTextColor(effectiveDateColor)
        }
        return clockKey to idx
    }
}
