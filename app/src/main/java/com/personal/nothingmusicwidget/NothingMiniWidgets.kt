package com.personal.nothingmusicwidget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Built-in responsive interactive Nothing-style Lock Screen widgets:
 * 1) NothingCompassWidgetView (live magnetic heading dial)
 * 2) FlappyDotWidgetView (tap-to-play dot-matrix Flappy Bird mini-game)
 * 3) SnakeDotWidgetView (tap-to-play & swipe-to-steer dot-matrix Snake mini-game)
 */
object NothingMiniWidgets {
    private const val GAME_PREFS = "nothing_lock_games_prefs"
    private const val KEY_FLAPPY_BEST = "flappy_best_score"
    private const val KEY_SNAKE_BEST = "snake_best_score"
    val MONO_BOLD: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) }
    val MONO_NORMAL: Typeface by lazy { Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL) }
}

@SuppressLint("ClickableViewAccessibility")
class NothingCompassWidgetView(
    context: Context,
    private val liveSensor: Boolean
) : View(context), SensorEventListener {

    var aodMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }
    var accentColor: Int = Color.WHITE
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var isCompassActive: Boolean = false
        private set

    private var azimuthDeg: Float = 38f
    private var sensorManager: SensorManager? = null
    private var registered = false
    private val rotMatrix = FloatArray(9)
    private val orientAngles = FloatArray(3)
    private var touchDownX = 0f
    private var touchDownY = 0f
    private val autoSleepHandler = Handler(Looper.getMainLooper())
    private val autoSleepRunnable = Runnable { deactivateToStandby() }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = NothingMiniWidgets.MONO_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = NothingMiniWidgets.MONO_NORMAL
        textAlign = Paint.Align.CENTER
    }
    private val rectF = RectF()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        syncSensorRegistration()
    }

    override fun onDetachedFromWindow() {
        deactivateToStandby()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) {
            deactivateToStandby()
        } else {
            syncSensorRegistration()
        }
    }

    fun deactivateToStandby() {
        autoSleepHandler.removeCallbacks(autoSleepRunnable)
        val wasActive = isCompassActive
        isCompassActive = false
        unregisterSensor()
        if (wasActive) invalidate()
    }

    fun syncSensorRegistration() {
        if (!liveSensor || !isCompassActive || !isAttachedToWindow || visibility != VISIBLE) {
            unregisterSensor()
            return
        }
        if (registered) return
        val sm = sensorManager ?: (context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)
        sensorManager = sm
        val rot = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return
        registered = sm.registerListener(this, rot, SensorManager.SENSOR_DELAY_UI)
    }

    private fun unregisterSensor() {
        if (!registered) return
        runCatching { sensorManager?.unregisterListener(this) }
        registered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!isCompassActive || event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
        SensorManager.getOrientation(rotMatrix, orientAngles)
        var deg = Math.toDegrees(orientAngles[0].toDouble()).toFloat()
        if (deg < 0f) deg += 360f
        if (abs(deg - azimuthDeg) >= 1.5f) {
            azimuthDeg = deg
            invalidate()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!liveSensor) return super.onTouchEvent(event)
        val d = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                touchDownX = event.x
                touchDownY = event.y
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                if (abs(event.x - touchDownX) < 22f * d && abs(event.y - touchDownY) < 22f * d) {
                    HapticHelper.click(context, this)
                    if (isCompassActive) {
                        deactivateToStandby()
                    } else {
                        isCompassActive = true
                        autoSleepHandler.removeCallbacks(autoSleepRunnable)
                        autoSleepHandler.postDelayed(autoSleepRunnable, 25_000L)
                        syncSensorRegistration()
                        invalidate()
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return true
    }

    private fun cardinalFor(deg: Float): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return dirs[((deg + 22.5f) / 45f).toInt() % 8]
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val radiusCorner = 22f * d
        rectF.set(d, d, w - d, h - d)

        bgPaint.color = if (aodMode) Color.BLACK else 0xFF121216.toInt()
        strokePaint.color = if (aodMode) 0x44FFFFFF else 0x2EFFFFFF
        strokePaint.strokeWidth = d
        canvas.drawRoundRect(rectF, radiusCorner, radiusCorner, bgPaint)
        canvas.drawRoundRect(rectF, radiusCorner, radiusCorner, strokePaint)

        val liveLook = !liveSensor || isCompassActive
        val compact = min(w, h)
        val showBottomDeg = h >= w * 0.88f && compact >= 112f * d
        val dialCy = if (showBottomDeg) h * 0.44f else h * 0.50f
        val dialCx = w * 0.50f
        val dialR = (min(w * 0.35f, (if (showBottomDeg) h * 0.30f else h * 0.37f))).coerceAtLeast(20f * d)
        val primaryAccent = if (accentColor != Color.WHITE) accentColor else 0xFFD71921.toInt()

        // Outer dot dial
        val steps = 24
        for (i in 0 until steps) {
            val ang = Math.toRadians((i * 15.0) - azimuthDeg - 90.0)
            val px = dialCx + cos(ang).toFloat() * dialR
            val py = dialCy + sin(ang).toFloat() * dialR
            val isNorth = i == 0
            val isCardinal = i % 6 == 0
            dotPaint.color = when {
                !liveLook -> if (isCardinal) 0x55FFFFFF else 0x28FFFFFF
                isNorth -> primaryAccent
                isCardinal -> Color.WHITE
                aodMode -> 0x44FFFFFF
                else -> 0x66FFFFFF
            }
            val dotR = when {
                isNorth -> 3.0f * d
                isCardinal -> 2.1f * d
                else -> 1.2f * d
            }
            canvas.drawCircle(px, py, dotR, dotPaint)
        }

        // Fixed top heading lubber tick
        needlePaint.color = if (liveLook) primaryAccent else 0x55FFFFFF
        needlePaint.strokeWidth = 2.2f * d
        canvas.drawLine(dialCx, dialCy - dialR - 4f * d, dialCx, dialCy - dialR + 4f * d, needlePaint)

        // North needle arrow (dimmed in zero-power standby until tapped)
        val northRad = Math.toRadians(-azimuthDeg.toDouble() - 90.0)
        val tipX = dialCx + cos(northRad).toFloat() * (dialR * 0.64f)
        val tipY = dialCy + sin(northRad).toFloat() * (dialR * 0.64f)
        val tailX = dialCx - cos(northRad).toFloat() * (dialR * 0.32f)
        val tailY = dialCy - sin(northRad).toFloat() * (dialR * 0.32f)
        needlePaint.strokeWidth = 2.6f * d
        needlePaint.color = if (liveLook) primaryAccent else 0x55FFFFFF
        canvas.drawLine(dialCx, dialCy, tipX, tipY, needlePaint)
        needlePaint.color = if (!liveLook) 0x33FFFFFF else if (aodMode) 0x88FFFFFF.toInt() else Color.WHITE
        canvas.drawLine(dialCx, dialCy, tailX, tailY, needlePaint)
        dotPaint.color = if (liveLook) Color.WHITE else 0x66FFFFFF
        canvas.drawCircle(dialCx, dialCy, 2.8f * d, dotPaint)

        // Status / Heading text
        val degInt = azimuthDeg.toInt().coerceIn(0, 359)
        if (liveLook) {
            val label = "${degInt.toString().padStart(3, '0')}° ${cardinalFor(azimuthDeg)}"
            textPaint.color = if (accentColor != Color.WHITE) accentColor else Color.WHITE
            textPaint.textSize = (compact * 0.112f).coerceIn(9.5f * d, 15.5f * d)
            if (showBottomDeg) {
                canvas.drawText(label, dialCx, h - 13f * d, textPaint)
            } else {
                canvas.drawText(label, dialCx, dialCy + textPaint.textSize * 0.35f, textPaint)
            }
            if (liveSensor && isCompassActive) {
                dotPaint.color = primaryAccent
                canvas.drawCircle(w - 14f * d, 14f * d, 3.0f * d, dotPaint)
            }
        } else {
            textPaint.color = if (accentColor != Color.WHITE) Color.argb(180, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)) else 0xAAFFFFFF.toInt()
            textPaint.textSize = (compact * 0.088f).coerceIn(8.5f * d, 12f * d)
            if (showBottomDeg) {
                canvas.drawText("TAP NORTH", dialCx, h - 13f * d, textPaint)
            } else {
                canvas.drawText("TAP N", dialCx, dialCy + textPaint.textSize * 0.35f, textPaint)
            }
        }
    }
}

class FlappyDotWidgetView(
    context: Context,
    playable: Boolean
) : NothingGameHubView(context, playable, GAME_FLAPPY, "flappy")

class SnakeDotWidgetView(
    context: Context,
    playable: Boolean
) : NothingGameHubView(context, playable, GAME_SNAKE, "snake")
