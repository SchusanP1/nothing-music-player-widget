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

@SuppressLint("ClickableViewAccessibility")
class FlappyDotWidgetView(
    context: Context,
    private val playable: Boolean
) : View(context) {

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

    var isGameActive: Boolean = false
        private set
    private var gameOver: Boolean = false
    private var score: Int = 0
    private var bestScore: Int = context.getSharedPreferences("nothing_lock_games_prefs", Context.MODE_PRIVATE)
        .getInt("flappy_best_score", 0)

    private var birdYFrac = 0.48f
    private var birdVy = 0f
    private data class Pipe(var xFrac: Float, val gapCenterFrac: Float, var scored: Boolean = false)
    private val pipes = mutableListOf<Pipe>()

    private val handler = Handler(Looper.getMainLooper())
    private val tickMs = 33L
    private val gameLoop = object : Runnable {
        override fun run() {
            if (!isGameActive || !isAttachedToWindow || visibility != VISIBLE) return
            stepPhysics()
            invalidate()
            handler.postDelayed(this, tickMs)
        }
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = NothingMiniWidgets.MONO_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = NothingMiniWidgets.MONO_NORMAL
        textAlign = Paint.Align.CENTER
    }
    private val rectF = RectF()
    private val clipRect = RectF()
    private val clipPath = Path()

    override fun onDetachedFromWindow() {
        stopGameLoop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) {
            stopGameLoop()
        }
    }

    fun stopToIdle() {
        stopGameLoop()
        isGameActive = false
        gameOver = false
        invalidate()
    }

    private fun stopGameLoop() {
        handler.removeCallbacks(gameLoop)
    }

    private fun startNewGame() {
        isGameActive = true
        gameOver = false
        score = 0
        birdYFrac = 0.45f
        birdVy = -0.028f
        pipes.clear()
        pipes.add(Pipe(1.10f, 0.34f + Random.nextFloat() * 0.32f))
        pipes.add(Pipe(1.68f, 0.34f + Random.nextFloat() * 0.32f))
        handler.removeCallbacks(gameLoop)
        handler.post(gameLoop)
        invalidate()
    }

    private fun stepPhysics() {
        birdVy += 0.0044f
        birdYFrac += birdVy
        val gapHalf = 0.18f
        val birdX = 0.25f

        for (p in pipes) {
            p.xFrac -= 0.020f
            if (!p.scored && p.xFrac + 0.06f < birdX) {
                p.scored = true
                score++
                HapticHelper.tick(context, this)
                if (score > bestScore) {
                    bestScore = score
                    context.getSharedPreferences("nothing_lock_games_prefs", Context.MODE_PRIVATE)
                        .edit().putInt("flappy_best_score", bestScore).apply()
                }
            }
            if (abs(p.xFrac - birdX) < 0.085f) {
                if (birdYFrac < p.gapCenterFrac - gapHalf || birdYFrac > p.gapCenterFrac + gapHalf) {
                    triggerCrash()
                    return
                }
            }
        }
        pipes.removeAll { it.xFrac < -0.15f }
        if ((pipes.lastOrNull()?.xFrac ?: 0f) < 0.72f) {
            pipes.add(Pipe(1.22f, 0.28f + Random.nextFloat() * 0.44f))
        }
        if (birdYFrac < 0.06f || birdYFrac > 0.94f) {
            triggerCrash()
        }
    }

    private fun triggerCrash() {
        stopGameLoop()
        isGameActive = false
        gameOver = true
        HapticHelper.heavy(context, this)
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!playable) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            parent?.requestDisallowInterceptTouchEvent(true)
            val d = resources.displayMetrics.density
            if (isGameActive && event.x >= width - 38f * d && event.y <= 38f * d) {
                HapticHelper.tick(context, this)
                stopToIdle()
                return true
            }
            if (!isGameActive) {
                HapticHelper.click(context, this)
                startNewGame()
            } else {
                HapticHelper.tick(context, this)
                birdVy = -0.036f
            }
            return true
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val corner = 22f * d
        rectF.set(d, d, w - d, h - d)

        bgPaint.color = if (aodMode) Color.BLACK else 0xFF121216.toInt()
        strokePaint.color = if (aodMode) 0x44FFFFFF else 0x2EFFFFFF
        strokePaint.strokeWidth = d
        canvas.drawRoundRect(rectF, corner, corner, bgPaint)

        val saveCount = canvas.save()
        clipRect.set(2f * d, 2f * d, w - 2f * d, h - 2f * d)
        clipPath.reset()
        clipPath.addRoundRect(clipRect, 20f * d, 20f * d, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val accent = if (accentColor != Color.WHITE) accentColor else 0xFFD71921.toInt()
        val minDim = min(w, h)

        if (!isGameActive) {
            // Idle or Game Over card
            fillPaint.color = accent
            canvas.drawCircle(w * 0.50f, h * 0.30f, (minDim * 0.075f).coerceIn(5f * d, 11f * d), fillPaint)

            titlePaint.color = Color.WHITE
            titlePaint.textSize = (minDim * 0.11f).coerceIn(10f * d, 15f * d)
            canvas.drawText(
                if (gameOver) "SCORE $score" else "FLAPPY DOT",
                w * 0.50f,
                h * 0.55f,
                titlePaint
            )

            subPaint.color = if (accentColor != Color.WHITE) accentColor else 0xFF9E9EA8.toInt()
            subPaint.textSize = (minDim * 0.082f).coerceIn(8.5f * d, 12f * d)
            canvas.drawText(
                if (gameOver) "TAP RETRY • BEST $bestScore" else "TAP TO PLAY • BEST $bestScore",
                w * 0.50f,
                h * 0.74f,
                subPaint
            )
            canvas.restoreToCount(saveCount)
            canvas.drawRoundRect(rectF, corner, corner, strokePaint)
            return
        }

        // Draw dotted pipes strictly clipped inside the widget bounds
        val pipeW = (w * 0.09f).coerceIn(10f * d, 20f * d)
        val gapHalf = h * 0.18f
        val innerPad = 5f * d
        fillPaint.color = if (aodMode) 0x99FFFFFF.toInt() else 0xFFDCDCE2.toInt()
        for (p in pipes) {
            val px = p.xFrac * w
            if (px + pipeW / 2f <= 0f || px - pipeW / 2f >= w) continue
            val gapCy = p.gapCenterFrac * h
            val topBottom = (gapCy - gapHalf).coerceIn(innerPad, h - innerPad)
            val botTop = (gapCy + gapHalf).coerceIn(innerPad, h - innerPad)
            if (topBottom > innerPad + 2f * d) {
                canvas.drawRoundRect(px - pipeW / 2f, innerPad, px + pipeW / 2f, topBottom, 4f * d, 4f * d, fillPaint)
            }
            if (botTop < h - innerPad - 2f * d) {
                canvas.drawRoundRect(px - pipeW / 2f, botTop, px + pipeW / 2f, h - innerPad, 4f * d, 4f * d, fillPaint)
            }
        }

        // Draw bird dot
        val birdR = (minDim * 0.055f).coerceIn(4.5f * d, 9f * d)
        fillPaint.color = accent
        canvas.drawCircle(w * 0.25f, birdYFrac * h, birdR, fillPaint)

        // Score & Exit X
        titlePaint.color = Color.WHITE
        titlePaint.textSize = (minDim * 0.12f).coerceIn(10f * d, 16f * d)
        canvas.drawText("$score", w * 0.50f, 20f * d, titlePaint)

        subPaint.color = 0xAAFFFFFF.toInt()
        subPaint.textSize = 11f * d
        canvas.drawText("✕", w - 16f * d, 18f * d, subPaint)

        canvas.restoreToCount(saveCount)
        canvas.drawRoundRect(rectF, corner, corner, strokePaint)
    }
}

@SuppressLint("ClickableViewAccessibility")
class SnakeDotWidgetView(
    context: Context,
    private val playable: Boolean
) : View(context) {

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

    var isGameActive: Boolean = false
        private set
    private var gameOver: Boolean = false
    private var score: Int = 0
    private var bestScore: Int = context.getSharedPreferences("nothing_lock_games_prefs", Context.MODE_PRIVATE)
        .getInt("snake_best_score", 0)

    private var cols = 10
    private var rows = 10
    private val snake = ArrayDeque<Pair<Int, Int>>()
    private var dirX = 1
    private var dirY = 0
    private var nextDirX = 1
    private var nextDirY = 0
    private var food = Pair(6, 5)
    private var downX = 0f
    private var downY = 0f

    private val handler = Handler(Looper.getMainLooper())
    private val tickMs = 220L
    private val gameLoop = object : Runnable {
        override fun run() {
            if (!isGameActive || !isAttachedToWindow || visibility != VISIBLE) return
            stepSnake()
            invalidate()
            handler.postDelayed(this, tickMs)
        }
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = NothingMiniWidgets.MONO_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = NothingMiniWidgets.MONO_NORMAL
        textAlign = Paint.Align.CENTER
    }
    private val rectF = RectF()
    private val clipRect = RectF()
    private val clipPath = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cell = 15f * resources.displayMetrics.density
        cols = ((w - 20f * resources.displayMetrics.density) / cell).toInt().coerceIn(7, 22)
        rows = ((h - 32f * resources.displayMetrics.density) / cell).toInt().coerceIn(6, 22)
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(gameLoop)
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) handler.removeCallbacks(gameLoop)
    }

    fun stopToIdle() {
        handler.removeCallbacks(gameLoop)
        isGameActive = false
        gameOver = false
        invalidate()
    }

    private fun startNewGame() {
        isGameActive = true
        gameOver = false
        score = 0
        val cy = (rows / 2).coerceAtLeast(1)
        val cx = (cols / 2).coerceAtLeast(2)
        snake.clear()
        snake.addLast(cx to cy)
        snake.addLast((cx - 1).coerceAtLeast(0) to cy)
        snake.addLast((cx - 2).coerceAtLeast(0) to cy)
        dirX = 1; dirY = 0
        nextDirX = 1; nextDirY = 0
        spawnFood()
        handler.removeCallbacks(gameLoop)
        handler.postDelayed(gameLoop, tickMs)
        invalidate()
    }

    private fun spawnFood() {
        for (attempt in 0 until 40) {
            val fx = Random.nextInt(cols)
            val fy = Random.nextInt(rows)
            if (snake.none { it.first == fx && it.second == fy }) {
                food = fx to fy
                return
            }
        }
    }

    private fun stepSnake() {
        dirX = nextDirX
        dirY = nextDirY
        val head = snake.firstOrNull() ?: return
        val nx = head.first + dirX
        val ny = head.second + dirY
        if (nx !in 0 until cols || ny !in 0 until rows || snake.any { it.first == nx && it.second == ny }) {
            handler.removeCallbacks(gameLoop)
            isGameActive = false
            gameOver = true
            HapticHelper.heavy(context, this)
            return
        }
        val nextHead = nx to ny
        snake.addFirst(nextHead)
        if (nextHead == food) {
            score++
            HapticHelper.tick(context, this)
            if (score > bestScore) {
                bestScore = score
                context.getSharedPreferences("nothing_lock_games_prefs", Context.MODE_PRIVATE)
                    .edit().putInt("snake_best_score", bestScore).apply()
            }
            spawnFood()
        } else {
            snake.removeLast()
        }
    }

    private fun turnToward(dx: Int, dy: Int) {
        if (dx != 0 && dirX == -dx) return
        if (dy != 0 && dirY == -dy) return
        nextDirX = dx
        nextDirY = dy
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!playable) return super.onTouchEvent(event)
        val d = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                if (isGameActive && event.x >= width - 38f * d && event.y <= 38f * d) {
                    HapticHelper.tick(context, this)
                    stopToIdle()
                    return true
                }
                if (!isGameActive) {
                    HapticHelper.click(context, this)
                    startNewGame()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isGameActive) {
                    val sdx = event.x - downX
                    val sdy = event.y - downY
                    if (abs(sdx) > 16f * d || abs(sdy) > 16f * d) {
                        if (abs(sdx) > abs(sdy)) {
                            turnToward(if (sdx > 0) 1 else -1, 0)
                        } else {
                            turnToward(0, if (sdy > 0) 1 else -1)
                        }
                        downX = event.x
                        downY = event.y
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (isGameActive) {
                    val sdx = event.x - downX
                    val sdy = event.y - downY
                    if (abs(sdx) < 12f * d && abs(sdy) < 12f * d) {
                        // Tap quadrant relative to center as an extra steering option
                        val cx = width * 0.5f
                        val cy = height * 0.5f
                        val qdx = event.x - cx
                        val qdy = event.y - cy
                        if (abs(qdx) > abs(qdy)) {
                            turnToward(if (qdx > 0) 1 else -1, 0)
                        } else {
                            turnToward(0, if (qdy > 0) 1 else -1)
                        }
                    }
                }
                return true
            }
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val d = resources.displayMetrics.density
        val corner = 22f * d
        rectF.set(d, d, w - d, h - d)

        bgPaint.color = if (aodMode) Color.BLACK else 0xFF121216.toInt()
        strokePaint.color = if (aodMode) 0x44FFFFFF else 0x2EFFFFFF
        strokePaint.strokeWidth = d
        canvas.drawRoundRect(rectF, corner, corner, bgPaint)

        val saveCount = canvas.save()
        clipRect.set(2f * d, 2f * d, w - 2f * d, h - 2f * d)
        clipPath.reset()
        clipPath.addRoundRect(clipRect, 20f * d, 20f * d, Path.Direction.CW)
        canvas.clipPath(clipPath)

        val accent = if (accentColor != Color.WHITE) accentColor else 0xFFD71921.toInt()
        val minDim = min(w, h)

        if (!isGameActive) {
            // Idle snake glyph
            dotPaint.color = Color.WHITE
            val r = (minDim * 0.036f).coerceIn(3f * d, 5.5f * d)
            val gap = r * 2.5f
            val baseX = w * 0.50f - gap
            val baseY = h * 0.30f
            for (i in 0..2) canvas.drawCircle(baseX + i * gap, baseY, r, dotPaint)
            dotPaint.color = accent
            canvas.drawCircle(baseX + 3.5f * gap, baseY, r, dotPaint)

            titlePaint.color = Color.WHITE
            titlePaint.textSize = (minDim * 0.11f).coerceIn(10f * d, 15f * d)
            canvas.drawText(
                if (gameOver) "SCORE $score" else "SNAKE DOT",
                w * 0.50f,
                h * 0.55f,
                titlePaint
            )

            subPaint.color = if (accentColor != Color.WHITE) accentColor else 0xFF9E9EA8.toInt()
            subPaint.textSize = (minDim * 0.082f).coerceIn(8.5f * d, 12f * d)
            canvas.drawText(
                if (gameOver) "TAP RETRY • BEST $bestScore" else "TAP TO PLAY • BEST $bestScore",
                w * 0.50f,
                h * 0.74f,
                subPaint
            )
            canvas.restoreToCount(saveCount)
            canvas.drawRoundRect(rectF, corner, corner, strokePaint)
            return
        }

        val padX = 10f * d
        val topY = 24f * d
        val padBot = 10f * d
        val gridW = (w - padX * 2f).coerceAtLeast(20f)
        val gridH = (h - topY - padBot).coerceAtLeast(20f)
        val cellW = gridW / cols
        val cellH = gridH / rows
        val dotR = (min(cellW, cellH) * 0.38f).coerceAtLeast(2.2f * d)

        // Subtle grid dots
        dotPaint.color = 0x1AFFFFFF
        for (ry in 0 until rows) {
            val cy = topY + (ry + 0.5f) * cellH
            for (cx in 0 until cols) {
                canvas.drawCircle(padX + (cx + 0.5f) * cellW, cy, dotR * 0.45f, dotPaint)
            }
        }

        // Food
        dotPaint.color = accent
        canvas.drawCircle(
            padX + (food.first + 0.5f) * cellW,
            topY + (food.second + 0.5f) * cellH,
            dotR * 1.05f,
            dotPaint
        )

        // Snake segments
        snake.forEachIndexed { idx, cell ->
            dotPaint.color = if (idx == 0) Color.WHITE else 0xCCFFFFFF.toInt()
            canvas.drawCircle(
                padX + (cell.first + 0.5f) * cellW,
                topY + (cell.second + 0.5f) * cellH,
                if (idx == 0) dotR * 1.1f else dotR * 0.9f,
                dotPaint
            )
        }

        // Header score & Exit X
        titlePaint.color = Color.WHITE
        titlePaint.textSize = 11f * d
        canvas.drawText("$score", w * 0.50f, 17f * d, titlePaint)
        subPaint.color = 0xAAFFFFFF.toInt()
        subPaint.textSize = 11f * d
        canvas.drawText("✕", w - 16f * d, 17f * d, subPaint)

        canvas.restoreToCount(saveCount)
        canvas.drawRoundRect(rectF, corner, corner, strokePaint)
    }
}
