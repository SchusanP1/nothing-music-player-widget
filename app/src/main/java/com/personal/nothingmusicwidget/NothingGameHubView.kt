package com.personal.nothingmusicwidget

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import kotlin.math.abs
import kotlin.math.min
import kotlin.random.Random

/**
 * Unified, VSync-driven (60-120fps delta-time) Nothing-aesthetic mini-game hub widget.
 * Supports 5 games:
 *   0 = FLAPPY DOT (smooth VSync delta-time)
 *   1 = SNAKE DOT (infinite wrap-around walls)
 *   2 = DINO RUN (jump over dot cacti/birds)
 *   3 = BRICK DOT (paddle brick breaker)
 *   4 = SPACE DOT (steer & auto-fire at asteroids)
 *
 * Tap-and-hold (~400ms) triggers a crisp in-widget pop-in animation and opens the
 * game switcher; swipe left/right switches games, tap launches the selected game.
 */
@SuppressLint("ClickableViewAccessibility")
open class NothingGameHubView(
    context: Context,
    private val playable: Boolean,
    defaultGame: Int,
    private val slotKey: String
) : View(context) {

    companion object {
        const val GAME_FLAPPY = 0
        const val GAME_SNAKE = 1
        const val GAME_DINO = 2
        const val GAME_BRICK = 3
        const val GAME_SPACE = 4
        private const val GAME_COUNT = 5
        private const val PREFS = "nothing_lock_games_prefs"

        private val GAME_NAMES = arrayOf(
            "FLAPPY DOT",
            "SNAKE DOT",
            "DINO RUN",
            "BRICK DOT",
            "SPACE DOT"
        )
        private val BEST_KEYS = arrayOf(
            "flappy_best_score",
            "snake_best_score",
            "dino_best_score",
            "brick_best_score",
            "space_best_score"
        )
    }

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
    private var isSwitcherMode: Boolean = false
    private var score: Int = 0

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private var currentGame: Int = prefs.getInt("selected_game_$slotKey", defaultGame)
        .coerceIn(0, GAME_COUNT - 1)
    private var bestScore: Int = prefs.getInt(BEST_KEYS[currentGame], 0)

    // Pre-allocated paints & geometry (zero per-frame allocations in onDraw)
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

    // VSync animation loop (zero-lag delta-time)
    private var loopRunning = false
    private var lastFrameMs = 0L
    private val vsyncRunnable = object : Runnable {
        override fun run() {
            if (!loopRunning || !isAttachedToWindow || visibility != VISIBLE) {
                loopRunning = false
                return
            }
            val now = SystemClock.uptimeMillis()
            val dt = if (lastFrameMs == 0L) 0.016f else ((now - lastFrameMs) / 1000f).coerceIn(0.004f, 0.045f)
            lastFrameMs = now
            if (isGameActive && !isSwitcherMode) {
                stepCurrentGame(dt, now)
            }
            invalidate()
            if (loopRunning) {
                postOnAnimation(this)
            }
        }
    }

    // Touch & Long-Press Switcher state
    private val handler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f
    private var lastMoveX = 0f
    private var lastMoveY = 0f
    private var longPressTriggered = false
    private var switcherSlideOffset = 0f
    private var isBounceAnimating = false
    private var restScaleX = 1f
    private var restScaleY = 1f
    private val autoSelectRunnable = Runnable {
        if (isSwitcherMode) {
            HapticHelper.click(context, this)
            isSwitcherMode = false
            playPopInBounce()
            invalidate()
        }
    }
    private val longPressRunnable = Runnable {
        if (!playable || !isAttachedToWindow) return@Runnable
        longPressTriggered = true
        enterSwitcherMode()
    }

    // --- 0: FLAPPY DOT state ---
    private var flappyY = 0.48f
    private var flappyVy = 0f
    private data class Pipe(var xFrac: Float, var gapCenterFrac: Float, var scored: Boolean = false)
    private val pipes = ArrayList<Pipe>(6)

    // --- 1: SNAKE DOT state (Infinite wrap-around walls) ---
    private var snakeCols = 10
    private var snakeRows = 10
    private val snake = ArrayDeque<Pair<Int, Int>>()
    private var dirX = 1
    private var dirY = 0
    private var nextDirX = 1
    private var nextDirY = 0
    private var food = Pair(6, 5)
    private var lastSnakeStepMs = 0L

    // --- 2: DINO RUN state ---
    private var dinoY = 0f // height above ground (0..1)
    private var dinoVy = 0f
    private data class Cactus(var xFrac: Float, var heightFrac: Float, var widthFrac: Float, var scored: Boolean = false)
    private val cacti = ArrayList<Cactus>(5)
    private var dinoSpeed = 0.56f

    // --- 3: BRICK DOT state ---
    private var paddleX = 0.5f
    private var paddleHalfW = 0.14f
    private var ballX = 0.5f
    private var ballY = 0.65f
    private var ballVx = 0.48f
    private var ballVy = -0.68f
    private var brickWave = 1
    private val brickCols = 6
    private val brickRows = 4
    private val bricks = IntArray(brickCols * brickRows) { 1 } // 0=gone, 1=normal, 2=armored

    // --- 4: SPACE DOT state ---
    private var shipX = 0.5f
    private data class Asteroid(var xFrac: Float, var yFrac: Float, var vxFrac: Float, var rFrac: Float, var speed: Float, var hp: Int)
    private data class Bullet(var xFrac: Float, var yFrac: Float)
    private val asteroids = ArrayList<Asteroid>(14)
    private val bullets = ArrayList<Bullet>(16)
    private var lastFireMs = 0L
    private var lastAsteroidSpawnMs = 0L
    private var dinoStepPhase = 0f
    private var spaceFlameTick = 0f
    private var snakeTurnedInGesture = false

    init {
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val r = 22f * resources.displayMetrics.density
                outline.setRoundRect(0, 0, view.width, view.height, r)
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cell = 15f * resources.displayMetrics.density
        snakeCols = ((w - 20f * resources.displayMetrics.density) / cell).toInt().coerceIn(7, 22)
        snakeRows = ((h - 32f * resources.displayMetrics.density) / cell).toInt().coerceIn(6, 22)
    }

    override fun onDetachedFromWindow() {
        stopAllLoops()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) {
            stopAllLoops()
        }
    }

    fun stopToIdle() {
        stopGameLoop()
        isGameActive = false
        gameOver = false
        isSwitcherMode = false
        invalidate()
    }

    private fun stopAllLoops() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(autoSelectRunnable)
        stopGameLoop()
    }

    private fun startGameLoop() {
        if (loopRunning) return
        loopRunning = true
        lastFrameMs = SystemClock.uptimeMillis()
        removeCallbacks(vsyncRunnable)
        postOnAnimation(vsyncRunnable)
    }

    private fun stopGameLoop() {
        loopRunning = false
        removeCallbacks(vsyncRunnable)
    }

    private fun updateBestScore(newScore: Int) {
        if (newScore > bestScore) {
            bestScore = newScore
            prefs.edit().putInt(BEST_KEYS[currentGame], bestScore).apply()
        }
    }

    private fun playPopInBounce() {
        if (!isBounceAnimating) {
            restScaleX = scaleX
            restScaleY = scaleY
        }
        isBounceAnimating = true
        val baseX = restScaleX
        val baseY = restScaleY
        animate().cancel()
        scaleX = baseX * 0.90f
        scaleY = baseY * 0.90f
        animate()
            .scaleX(baseX * 1.05f)
            .scaleY(baseY * 1.05f)
            .setDuration(130L)
            .withEndAction {
                animate()
                    .scaleX(baseX)
                    .scaleY(baseY)
                    .setDuration(110L)
                    .withEndAction {
                        isBounceAnimating = false
                    }
                    .start()
            }
            .start()
    }

    private fun enterSwitcherMode() {
        HapticHelper.heavy(context, this)
        handler.removeCallbacks(autoSelectRunnable)
        stopGameLoop()
        isGameActive = false
        gameOver = false
        isSwitcherMode = true
        switcherSlideOffset = 0f
        downX = lastMoveX
        downY = lastMoveY
        playPopInBounce()
        invalidate()
    }

    private fun switchGameBy(delta: Int) {
        currentGame = (currentGame + delta + GAME_COUNT) % GAME_COUNT
        prefs.edit().putInt("selected_game_$slotKey", currentGame).apply()
        bestScore = prefs.getInt(BEST_KEYS[currentGame], 0)
        score = 0
        gameOver = false
        HapticHelper.tick(context, this)
        val d = resources.displayMetrics.density
        switcherSlideOffset = if (delta > 0) 28f * d else -28f * d
        invalidate()
        handler.postDelayed({
            switcherSlideOffset = 0f
            invalidate()
        }, 90L)
    }

    private fun startNewGame() {
        isSwitcherMode = false
        isGameActive = true
        gameOver = false
        score = 0
        val now = SystemClock.uptimeMillis()

        when (currentGame) {
            GAME_FLAPPY -> {
                flappyY = 0.45f
                flappyVy = -0.78f
                pipes.clear()
                pipes.add(Pipe(1.08f, 0.34f + Random.nextFloat() * 0.32f))
                pipes.add(Pipe(1.66f, 0.34f + Random.nextFloat() * 0.32f))
            }
            GAME_SNAKE -> {
                val cy = (snakeRows / 2).coerceAtLeast(1)
                val cx = (snakeCols / 2).coerceAtLeast(2)
                snake.clear()
                snake.addLast(cx to cy)
                snake.addLast((cx - 1).coerceAtLeast(0) to cy)
                snake.addLast((cx - 2).coerceAtLeast(0) to cy)
                dirX = 1; dirY = 0
                nextDirX = 1; nextDirY = 0
                spawnSnakeFood()
                lastSnakeStepMs = now
            }
            GAME_DINO -> {
                dinoY = 0f
                dinoVy = 0f
                dinoSpeed = 0.56f
                cacti.clear()
                cacti.add(Cactus(1.10f, 0.14f + Random.nextFloat() * 0.08f, 0.055f))
            }
            GAME_BRICK -> {
                paddleX = 0.5f
                paddleHalfW = 0.14f
                brickWave = 1
                ballX = 0.5f
                ballY = 0.72f
                ballVx = if (Random.nextBoolean()) 0.48f else -0.48f
                ballVy = -0.68f
                resetBrickWave(1)
            }
            GAME_SPACE -> {
                shipX = 0.5f
                asteroids.clear()
                bullets.clear()
                lastFireMs = now
                lastAsteroidSpawnMs = now
                asteroids.add(Asteroid(0.25f + Random.nextFloat() * 0.5f, 0.10f, 0f, 0.055f, 0.30f, 1))
            }
        }
        startGameLoop()
        invalidate()
    }

    private fun triggerCrash() {
        stopGameLoop()
        isGameActive = false
        gameOver = true
        HapticHelper.heavy(context, this)
        invalidate()
    }

    private fun stepCurrentGame(dt: Float, now: Long) {
        when (currentGame) {
            GAME_FLAPPY -> stepFlappy(dt)
            GAME_SNAKE -> {
                if (now - lastSnakeStepMs >= 145L) {
                    lastSnakeStepMs = now
                    stepSnake()
                }
            }
            GAME_DINO -> stepDino(dt)
            GAME_BRICK -> stepBrick(dt)
            GAME_SPACE -> stepSpace(dt, now)
        }
    }

    private fun stepFlappy(dt: Float) {
        flappyVy += 2.35f * dt
        flappyY += flappyVy * dt
        val gapHalf = 0.18f
        val birdX = 0.25f
        val pipeSpeed = 0.44f + (score * 0.008f).coerceAtMost(0.16f)

        for (i in 0 until pipes.size) {
            val p = pipes[i]
            p.xFrac -= pipeSpeed * dt
            if (!p.scored && p.xFrac + 0.05f < birdX) {
                p.scored = true
                score++
                HapticHelper.tick(context, this)
                updateBestScore(score)
            }
            if (abs(p.xFrac - birdX) < 0.082f) {
                if (flappyY < p.gapCenterFrac - gapHalf || flappyY > p.gapCenterFrac + gapHalf) {
                    triggerCrash()
                    return
                }
            }
        }
        if (pipes.isNotEmpty() && pipes[0].xFrac < -0.15f) {
            pipes.removeAt(0)
        }
        if ((pipes.lastOrNull()?.xFrac ?: 0f) < 0.72f) {
            pipes.add(Pipe(1.22f, 0.27f + Random.nextFloat() * 0.46f))
        }
        if (flappyY < 0.06f || flappyY > 0.94f) {
            triggerCrash()
        }
    }

    private fun spawnSnakeFood() {
        for (attempt in 0 until 45) {
            val fx = Random.nextInt(snakeCols)
            val fy = Random.nextInt(snakeRows)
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
        // Infinite wrap-around walls (Nokia-style: top<->bottom, left<->right)
        val nx = (head.first + dirX + snakeCols) % snakeCols
        val ny = (head.second + dirY + snakeRows) % snakeRows
        val willEat = (nx == food.first && ny == food.second)
        val tail = snake.lastOrNull()
        val hitSelf = snake.any { seg ->
            seg.first == nx && seg.second == ny && (willEat || seg !== tail)
        }
        if (hitSelf) {
            triggerCrash()
            return
        }
        val nextHead = nx to ny
        snake.addFirst(nextHead)
        if (willEat) {
            score++
            HapticHelper.tick(context, this)
            updateBestScore(score)
            spawnSnakeFood()
        } else {
            snake.removeLast()
        }
    }

    private fun turnSnakeToward(dx: Int, dy: Int) {
        if (dx != 0 && dirX == -dx) return
        if (dy != 0 && dirY == -dy) return
        nextDirX = dx
        nextDirY = dy
    }

    private fun stepDino(dt: Float) {
        dinoVy -= 5.20f * dt
        dinoY += dinoVy * dt
        if (dinoY < 0f) {
            dinoY = 0f
            dinoVy = 0f
        }
        dinoSpeed = (0.58f + score * 0.016f).coerceAtMost(1.05f)
        dinoStepPhase = (dinoStepPhase + dt * dinoSpeed * 18f) % 2f
        val dinoX = 0.22f
        for (i in 0 until cacti.size) {
            val c = cacti[i]
            c.xFrac -= dinoSpeed * dt
            if (!c.scored && c.xFrac + c.widthFrac < dinoX) {
                c.scored = true
                score++
                HapticHelper.tick(context, this)
                updateBestScore(score)
            }
            if (abs(c.xFrac - dinoX) < c.widthFrac * 0.85f && dinoY < c.heightFrac * 0.78f) {
                triggerCrash()
                return
            }
        }
        if (cacti.isNotEmpty() && cacti[0].xFrac < -0.15f) {
            cacti.removeAt(0)
        }
        if ((cacti.lastOrNull()?.xFrac ?: 0f) < 0.62f) {
            cacti.add(Cactus(1.12f + Random.nextFloat() * 0.24f, 0.14f + Random.nextFloat() * 0.08f, 0.052f))
        }
    }

    private fun resetBrickWave(wave: Int) {
        paddleHalfW = (0.145f - (wave - 1) * 0.014f).coerceAtLeast(0.095f)
        for (r in 0 until brickRows) {
            for (c in 0 until brickCols) {
                val idx = r * brickCols + c
                bricks[idx] = if (r == 0 || (wave >= 2 && r == 1 && (c + r) % 2 == 0)) 2 else 1
            }
        }
    }

    private fun stepBrick(dt: Float) {
        ballX += ballVx * dt
        ballY += ballVy * dt
        if (ballX < 0.05f) {
            ballX = 0.05f
            ballVx = abs(ballVx)
        } else if (ballX > 0.95f) {
            ballX = 0.95f
            ballVx = -abs(ballVx)
        }
        if (ballY < 0.12f) {
            ballY = 0.12f
            ballVy = abs(ballVy)
        }
        // Paddle bounce
        val paddleY = 0.86f
        if (ballVy > 0f && ballY >= paddleY - 0.03f && ballY <= paddleY + 0.04f && abs(ballX - paddleX) <= paddleHalfW + 0.03f) {
            ballY = paddleY - 0.03f
            val offset = ((ballX - paddleX) / paddleHalfW).coerceIn(-1f, 1f)
            val speedBoost = (1.0f + (brickWave - 1) * 0.08f).coerceAtMost(1.38f)
            ballVx = (offset * 0.72f * speedBoost).let { if (abs(it) < 0.16f) if (it >= 0) 0.20f else -0.20f else it }
            ballVy = -(0.68f * speedBoost).coerceAtMost(1.05f)
            HapticHelper.tick(context, this)
        }
        // Brick collisions
        val topBricks = 0.17f
        val brickH = 0.068f
        val brickW = 0.86f / brickCols
        var remaining = 0
        for (r in 0 until brickRows) {
            for (c in 0 until brickCols) {
                val idx = r * brickCols + c
                if (bricks[idx] <= 0) continue
                remaining++
                val bx0 = 0.07f + c * brickW
                val bx1 = bx0 + brickW - 0.015f
                val by0 = topBricks + r * brickH
                val by1 = by0 + brickH - 0.018f
                if (ballX in bx0..bx1 && ballY in by0..by1) {
                    bricks[idx]--
                    if (bricks[idx] <= 0) remaining--
                    ballVy = -ballVy
                    score += if (bricks[idx] == 1) 1 else 2
                    HapticHelper.tick(context, this)
                    updateBestScore(score)
                    break
                }
            }
        }
        if (remaining == 0) {
            brickWave++
            resetBrickWave(brickWave)
            ballVy = -abs(ballVy * 1.08f).coerceAtMost(1.05f)
        }
        if (ballY > 0.96f) {
            triggerCrash()
        }
    }

    private fun stepSpace(dt: Float, now: Long) {
        spaceFlameTick = (spaceFlameTick + dt * 24f) % 2f
        val fireInterval = (260L - score * 2L).coerceAtLeast(165L)
        if (now - lastFireMs >= fireInterval) {
            lastFireMs = now
            bullets.add(Bullet(shipX, 0.77f))
        }
        val spawnInterval = (700L - score * 14L).coerceAtLeast(240L)
        if (now - lastAsteroidSpawnMs >= spawnInterval) {
            lastAsteroidSpawnMs = now
            val isHeavy = score >= 5 && Random.nextFloat() < 0.30f
            val vx = if (score >= 3) (Random.nextFloat() - 0.5f) * (0.28f + (score * 0.01f).coerceAtMost(0.25f)) else 0f
            asteroids.add(
                Asteroid(
                    xFrac = 0.12f + Random.nextFloat() * 0.76f,
                    yFrac = 0.08f,
                    vxFrac = vx,
                    rFrac = if (isHeavy) 0.072f else 0.044f + Random.nextFloat() * 0.020f,
                    speed = (0.28f + (score * 0.010f).coerceAtMost(0.36f)) * if (isHeavy) 0.80f else 1.08f,
                    hp = if (isHeavy) 2 else 1
                )
            )
        }
        for (i in bullets.size - 1 downTo 0) {
            val b = bullets[i]
            b.yFrac -= 1.25f * dt
            if (b.yFrac < 0.08f) bullets.removeAt(i)
        }
        for (ai in asteroids.size - 1 downTo 0) {
            val a = asteroids[ai]
            a.yFrac += a.speed * dt
            a.xFrac += a.vxFrac * dt
            if (a.xFrac < 0.08f || a.xFrac > 0.92f) {
                a.vxFrac = -a.vxFrac
                a.xFrac = a.xFrac.coerceIn(0.08f, 0.92f)
            }
            var destroyed = false
            for (bi in bullets.size - 1 downTo 0) {
                val b = bullets[bi]
                if (abs(b.xFrac - a.xFrac) < a.rFrac + 0.035f && abs(b.yFrac - a.yFrac) < a.rFrac + 0.045f) {
                    bullets.removeAt(bi)
                    a.hp--
                    if (a.hp <= 0) {
                        asteroids.removeAt(ai)
                        score++
                        HapticHelper.tick(context, this)
                        updateBestScore(score)
                        destroyed = true
                    } else {
                        a.rFrac *= 0.84f
                        HapticHelper.tick(context, this)
                    }
                    break
                }
            }
            if (destroyed) continue
            if (abs(a.xFrac - shipX) < a.rFrac + 0.055f && abs(a.yFrac - 0.85f) < a.rFrac + 0.055f) {
                triggerCrash()
                return
            }
            if (a.yFrac > 0.98f) {
                asteroids.removeAt(ai)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!playable) return super.onTouchEvent(event)
        val d = resources.displayMetrics.density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                downY = event.y
                lastMoveX = event.x
                lastMoveY = event.y
                longPressTriggered = false
                snakeTurnedInGesture = false

                // Close X button when playing
                if (isGameActive && !isSwitcherMode && event.x >= width - 38f * d && event.y <= 38f * d) {
                    HapticHelper.tick(context, this)
                    stopToIdle()
                    return true
                }

                handler.removeCallbacks(autoSelectRunnable)
                handler.removeCallbacks(longPressRunnable)
                if (!isGameActive && !isSwitcherMode) {
                    handler.postDelayed(longPressRunnable, 380L)
                }

                if (isGameActive && !isSwitcherMode) {
                    when (currentGame) {
                        GAME_FLAPPY -> {
                            HapticHelper.tick(context, this)
                            flappyVy = -0.78f
                        }
                        GAME_DINO -> {
                            if (dinoY <= 0.015f) {
                                HapticHelper.tick(context, this)
                                dinoVy = 1.65f
                            } else if (dinoVy > 0f) {
                                dinoVy = -0.45f
                            }
                        }
                        GAME_BRICK -> {
                            paddleX = (event.x / width.toFloat().coerceAtLeast(1f)).coerceIn(0.14f, 0.86f)
                        }
                        GAME_SPACE -> {
                            shipX = (event.x / width.toFloat().coerceAtLeast(1f)).coerceIn(0.10f, 0.90f)
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                lastMoveX = event.x
                lastMoveY = event.y
                val dxTotal = event.x - downX
                val dyTotal = event.y - downY
                if (!longPressTriggered && (abs(dxTotal) > 12f * d || abs(dyTotal) > 12f * d)) {
                    handler.removeCallbacks(longPressRunnable)
                }

                if (isSwitcherMode) {
                    handler.removeCallbacks(autoSelectRunnable)
                    if (abs(dxTotal) > 26f * d) {
                        switchGameBy(if (dxTotal < 0f) 1 else -1)
                        downX = event.x
                        downY = event.y
                    }
                    return true
                }

                if (isGameActive) {
                    when (currentGame) {
                        GAME_SNAKE -> {
                            val sdx = event.x - lastMoveX
                            val sdy = event.y - lastMoveY
                            if (abs(sdx) > 8f * d || abs(sdy) > 8f * d) {
                                if (abs(sdx) > abs(sdy)) {
                                    turnSnakeToward(if (sdx > 0) 1 else -1, 0)
                                } else {
                                    turnSnakeToward(0, if (sdy > 0) 1 else -1)
                                }
                                snakeTurnedInGesture = true
                                lastMoveX = event.x
                                lastMoveY = event.y
                            }
                        }
                        GAME_BRICK -> {
                            paddleX = (event.x / width.toFloat().coerceAtLeast(1f)).coerceIn(0.14f, 0.86f)
                        }
                        GAME_SPACE -> {
                            shipX = (event.x / width.toFloat().coerceAtLeast(1f)).coerceIn(0.10f, 0.90f)
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                val dxTotal = event.x - downX
                val dyTotal = event.y - downY
                val isTap = abs(dxTotal) < 14f * d && abs(dyTotal) < 14f * d

                if (isSwitcherMode) {
                    handler.removeCallbacks(autoSelectRunnable)
                    if (!longPressTriggered && isTap) {
                        HapticHelper.click(context, this)
                        isSwitcherMode = false
                        playPopInBounce()
                        invalidate()
                    } else {
                        handler.postDelayed(autoSelectRunnable, 1_400L)
                    }
                    longPressTriggered = false
                    return true
                }
                if (longPressTriggered) {
                    longPressTriggered = false
                    return true
                }

                if (!isGameActive && isTap) {
                    HapticHelper.click(context, this)
                    startNewGame()
                    return true
                }

                if (isGameActive && currentGame == GAME_SNAKE && !snakeTurnedInGesture) {
                    if (!isTap) {
                        if (abs(dxTotal) > abs(dyTotal)) {
                            turnSnakeToward(if (dxTotal > 0) 1 else -1, 0)
                        } else {
                            turnSnakeToward(0, if (dyTotal > 0) 1 else -1)
                        }
                    } else {
                        val qdx = event.x - width * 0.5f
                        val qdy = event.y - height * 0.5f
                        if (abs(qdx) > abs(qdy)) {
                            turnSnakeToward(if (qdx > 0) 1 else -1, 0)
                        } else {
                            turnSnakeToward(0, if (qdy > 0) 1 else -1)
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
        strokePaint.color = if (isSwitcherMode) {
            if (accentColor != Color.WHITE) accentColor else 0xAAFFFFFF.toInt()
        } else if (aodMode) {
            0x44FFFFFF
        } else {
            0x2EFFFFFF
        }
        strokePaint.strokeWidth = if (isSwitcherMode) 1.5f * d else d
        canvas.drawRoundRect(rectF, corner, corner, bgPaint)

        val accent = if (accentColor != Color.WHITE) accentColor else 0xFFD71921.toInt()
        val minDim = min(w, h)

        if (isSwitcherMode) {
            drawSwitcherOverlay(canvas, w, h, d, minDim, accent)
            canvas.drawRoundRect(rectF, corner, corner, strokePaint)
            return
        }

        if (!isGameActive) {
            drawIdleCard(canvas, w, h, d, minDim, accent)
            canvas.drawRoundRect(rectF, corner, corner, strokePaint)
            return
        }

        when (currentGame) {
            GAME_FLAPPY -> drawFlappy(canvas, w, h, d, minDim, accent)
            GAME_SNAKE -> drawSnake(canvas, w, h, d, accent)
            GAME_DINO -> drawDino(canvas, w, h, d, minDim, accent)
            GAME_BRICK -> drawBrick(canvas, w, h, d, minDim, accent)
            GAME_SPACE -> drawSpace(canvas, w, h, d, minDim, accent)
        }

        // Shared Score & Exit X HUD
        titlePaint.color = Color.WHITE
        titlePaint.textSize = (minDim * 0.12f).coerceIn(10f * d, 16f * d)
        canvas.drawText("$score", w * 0.50f, 20f * d, titlePaint)

        subPaint.color = 0xAAFFFFFF.toInt()
        subPaint.textSize = 11f * d
        canvas.drawText("✕", w - 16f * d, 18f * d, subPaint)

        canvas.drawRoundRect(rectF, corner, corner, strokePaint)
    }

    private fun drawSwitcherOverlay(canvas: Canvas, w: Float, h: Float, d: Float, minDim: Float, accent: Int) {
        val cx = w * 0.5f + switcherSlideOffset
        subPaint.color = 0x88FFFFFF.toInt()
        subPaint.textSize = (minDim * 0.068f).coerceIn(7.5f * d, 10f * d)
        canvas.drawText("SWITCH GAME", w * 0.5f, h * 0.22f, subPaint)

        titlePaint.color = Color.WHITE
        titlePaint.textSize = (minDim * 0.11f).coerceIn(10f * d, 15f * d)
        canvas.drawText("‹  ${GAME_NAMES[currentGame]}  ›", cx, h * 0.50f, titlePaint)

        subPaint.color = accent
        subPaint.textSize = (minDim * 0.075f).coerceIn(8f * d, 11f * d)
        canvas.drawText("SWIPE ◄ ► • TAP TO PLAY", w * 0.5f, h * 0.69f, subPaint)

        // Page indicator dots
        val dotR = 3f * d
        val spacing = 10f * d
        val startX = w * 0.5f - ((GAME_COUNT - 1) * spacing) * 0.5f
        val dotY = h * 0.84f
        for (i in 0 until GAME_COUNT) {
            fillPaint.color = if (i == currentGame) accent else 0x44FFFFFF
            canvas.drawCircle(startX + i * spacing, dotY, if (i == currentGame) dotR * 1.25f else dotR, fillPaint)
        }
    }

    private fun drawIdleCard(canvas: Canvas, w: Float, h: Float, d: Float, minDim: Float, accent: Int) {
        val r = (minDim * 0.068f).coerceIn(4.5f * d, 10f * d)
        when (currentGame) {
            GAME_FLAPPY -> {
                fillPaint.color = accent
                canvas.drawCircle(w * 0.50f, h * 0.30f, r, fillPaint)
            }
            GAME_SNAKE -> {
                val sr = (minDim * 0.034f).coerceIn(3f * d, 5.2f * d)
                val gap = sr * 2.5f
                val bx = w * 0.50f - gap
                fillPaint.color = Color.WHITE
                for (i in 0..2) canvas.drawCircle(bx + i * gap, h * 0.30f, sr, fillPaint)
                fillPaint.color = accent
                canvas.drawCircle(bx + 3.5f * gap, h * 0.30f, sr, fillPaint)
            }
            GAME_DINO -> {
                fillPaint.color = Color.WHITE
                canvas.drawRoundRect(w * 0.44f, h * 0.23f, w * 0.52f, h * 0.34f, 3f * d, 3f * d, fillPaint)
                fillPaint.color = accent
                canvas.drawRoundRect(w * 0.57f, h * 0.27f, w * 0.61f, h * 0.34f, 2f * d, 2f * d, fillPaint)
            }
            GAME_BRICK -> {
                fillPaint.color = Color.WHITE
                canvas.drawRoundRect(w * 0.34f, h * 0.24f, w * 0.48f, h * 0.28f, 2f * d, 2f * d, fillPaint)
                canvas.drawRoundRect(w * 0.52f, h * 0.24f, w * 0.66f, h * 0.28f, 2f * d, 2f * d, fillPaint)
                fillPaint.color = accent
                canvas.drawCircle(w * 0.50f, h * 0.34f, r * 0.55f, fillPaint)
            }
            GAME_SPACE -> {
                fillPaint.color = accent
                canvas.drawCircle(w * 0.50f, h * 0.25f, r * 0.65f, fillPaint)
                fillPaint.color = Color.WHITE
                canvas.drawCircle(w * 0.50f, h * 0.35f, r * 0.42f, fillPaint)
            }
        }

        titlePaint.color = Color.WHITE
        titlePaint.textSize = (minDim * 0.11f).coerceIn(10f * d, 15f * d)
        canvas.drawText(
            if (gameOver) "SCORE $score" else GAME_NAMES[currentGame],
            w * 0.50f,
            h * 0.54f,
            titlePaint
        )

        subPaint.color = if (accentColor != Color.WHITE) accentColor else 0xFF9E9EA8.toInt()
        subPaint.textSize = (minDim * 0.080f).coerceIn(8f * d, 11.5f * d)
        canvas.drawText(
            if (gameOver) "TAP RETRY • BEST $bestScore" else "TAP PLAY • BEST $bestScore",
            w * 0.50f,
            h * 0.72f,
            subPaint
        )

        subPaint.color = 0x55FFFFFF
        subPaint.textSize = (minDim * 0.062f).coerceIn(6.5f * d, 9f * d)
        canvas.drawText("HOLD TO SWITCH GAMES", w * 0.50f, h * 0.87f, subPaint)
    }

    private fun drawFlappy(canvas: Canvas, w: Float, h: Float, d: Float, minDim: Float, accent: Int) {
        val pipeW = (w * 0.09f).coerceIn(10f * d, 20f * d)
        val gapHalf = h * 0.18f
        val innerPad = 5f * d
        fillPaint.color = if (aodMode) 0x99FFFFFF.toInt() else 0xFFDCDCE2.toInt()
        for (i in 0 until pipes.size) {
            val p = pipes[i]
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
        val birdR = (minDim * 0.055f).coerceIn(4.5f * d, 9f * d)
        fillPaint.color = accent
        canvas.drawCircle(w * 0.25f, flappyY * h, birdR, fillPaint)
    }

    private fun drawSnake(canvas: Canvas, w: Float, h: Float, d: Float, accent: Int) {
        val padX = 10f * d
        val topY = 24f * d
        val padBot = 10f * d
        val gridW = (w - padX * 2f).coerceAtLeast(20f)
        val gridH = (h - topY - padBot).coerceAtLeast(20f)
        val cellW = gridW / snakeCols
        val cellH = gridH / snakeRows
        val dotR = (min(cellW, cellH) * 0.38f).coerceAtLeast(2.2f * d)

        fillPaint.color = accent
        canvas.drawCircle(
            padX + (food.first + 0.5f) * cellW,
            topY + (food.second + 0.5f) * cellH,
            dotR * 1.12f,
            fillPaint
        )
        snake.forEachIndexed { idx, seg ->
            fillPaint.color = if (idx == 0) Color.WHITE else if (aodMode) 0x88FFFFFF.toInt() else 0xFFD0D0D8.toInt()
            canvas.drawCircle(
                padX + (seg.first + 0.5f) * cellW,
                topY + (seg.second + 0.5f) * cellH,
                if (idx == 0) dotR * 1.08f else dotR * 0.88f,
                fillPaint
            )
        }
    }

    private fun drawDino(canvas: Canvas, w: Float, h: Float, d: Float, minDim: Float, accent: Int) {
        val groundY = h * 0.82f
        fillPaint.color = 0x44FFFFFF
        canvas.drawRect(8f * d, groundY, w - 8f * d, groundY + 1.5f * d, fillPaint)

        // Dot-matrix T-Rex
        val s = (minDim * 0.125f).coerceIn(11f * d, 20f * d)
        val dx = w * 0.22f
        val dy = groundY - dinoY * h * 0.72f
        fillPaint.color = Color.WHITE
        // Body + tail
        canvas.drawRoundRect(dx - s * 0.42f, dy - s * 0.72f, dx + s * 0.28f, dy - s * 0.18f, 3f * d, 3f * d, fillPaint)
        // Head + snout
        canvas.drawRoundRect(dx - s * 0.12f, dy - s * 1.08f, dx + s * 0.56f, dy - s * 0.64f, 3f * d, 3f * d, fillPaint)
        // Running legs
        val legLift = if (dinoY > 0.02f) 0f else if (dinoStepPhase < 1f) s * 0.12f else -s * 0.12f
        canvas.drawRoundRect(dx - s * 0.30f, dy - s * 0.24f, dx - s * 0.10f, dy - legLift.coerceAtLeast(0f), 1.5f * d, 1.5f * d, fillPaint)
        canvas.drawRoundRect(dx + s * 0.04f, dy - s * 0.24f, dx + s * 0.24f, dy - (-legLift).coerceAtLeast(0f), 1.5f * d, 1.5f * d, fillPaint)
        // Eye dot
        fillPaint.color = accent
        canvas.drawCircle(dx + s * 0.32f, dy - s * 0.88f, (s * 0.10f).coerceAtLeast(1.8f * d), fillPaint)

        // Multi-stem Dot Cacti
        for (i in 0 until cacti.size) {
            val c = cacti[i]
            val cx = c.xFrac * w
            val cw = c.widthFrac * w
            val ch = c.heightFrac * h * 0.72f
            fillPaint.color = accent
            canvas.drawRoundRect(cx - cw * 0.36f, groundY - ch, cx + cw * 0.36f, groundY, 3f * d, 3f * d, fillPaint)
            canvas.drawRoundRect(cx - cw * 0.90f, groundY - ch * 0.68f, cx - cw * 0.36f, groundY - ch * 0.38f, 2f * d, 2f * d, fillPaint)
            canvas.drawRoundRect(cx + cw * 0.36f, groundY - ch * 0.55f, cx + cw * 0.90f, groundY - ch * 0.26f, 2f * d, 2f * d, fillPaint)
        }
    }

    private fun drawBrick(canvas: Canvas, w: Float, h: Float, d: Float, minDim: Float, accent: Int) {
        val topBricks = 0.17f * h
        val brickH = 0.068f * h
        val brickW = (0.86f * w) / brickCols
        for (r in 0 until brickRows) {
            for (c in 0 until brickCols) {
                val hp = bricks[r * brickCols + c]
                if (hp <= 0) continue
                val bx0 = 0.07f * w + c * brickW
                val bx1 = bx0 + brickW - 0.015f * w
                val by0 = topBricks + r * brickH
                val by1 = by0 + brickH - 0.018f * h
                fillPaint.color = when {
                    hp >= 2 -> accent
                    r == 0 -> accent
                    aodMode -> 0x99FFFFFF.toInt()
                    else -> 0xFFD8D8E0.toInt()
                }
                canvas.drawRoundRect(bx0, by0, bx1, by1, 3f * d, 3f * d, fillPaint)
                if (hp >= 2) {
                    fillPaint.color = Color.WHITE
                    canvas.drawCircle((bx0 + bx1) * 0.5f, (by0 + by1) * 0.5f, 1.8f * d, fillPaint)
                }
            }
        }
        val pw = (paddleHalfW * 2f) * w
        val px = paddleX * w
        val py = 0.86f * h
        fillPaint.color = Color.WHITE
        canvas.drawRoundRect(px - pw * 0.5f, py - 3f * d, px + pw * 0.5f, py + 3f * d, 3f * d, 3f * d, fillPaint)

        fillPaint.color = accent
        canvas.drawCircle(ballX * w, ballY * h, (minDim * 0.036f).coerceIn(3.5f * d, 6.5f * d), fillPaint)
    }

    private fun drawSpace(canvas: Canvas, w: Float, h: Float, d: Float, minDim: Float, accent: Int) {
        for (i in 0 until asteroids.size) {
            val a = asteroids[i]
            val ax = a.xFrac * w
            val ay = a.yFrac * h
            val ar = a.rFrac * minDim
            fillPaint.color = if (a.hp >= 2) accent else if (aodMode) 0xAAFFFFFF.toInt() else 0xFFDCDCE2.toInt()
            canvas.drawCircle(ax, ay, ar, fillPaint)
            if (a.hp >= 2) {
                fillPaint.color = Color.WHITE
                canvas.drawCircle(ax, ay, ar * 0.40f, fillPaint)
            }
        }
        fillPaint.color = accent
        for (i in 0 until bullets.size) {
            val b = bullets[i]
            canvas.drawRoundRect(b.xFrac * w - 1.4f * d, b.yFrac * h - 4f * d, b.xFrac * w + 1.4f * d, b.yFrac * h + 2f * d, 1.4f * d, 1.4f * d, fillPaint)
        }
        // Rocket ship + animated fire exhaust cones
        val sx = shipX * w
        val sy = h * 0.85f
        val sr = (minDim * 0.068f).coerceIn(6f * d, 11f * d)
        val flameLen = sr * (if (spaceFlameTick < 1f) 1.15f else 0.75f)
        // Fire cones below thrusters
        fillPaint.color = accent
        canvas.drawRoundRect(sx - sr * 0.24f, sy + sr * 0.45f, sx + sr * 0.24f, sy + sr * 0.45f + flameLen, 2f * d, 2f * d, fillPaint)
        fillPaint.color = 0xFFFFB347.toInt()
        canvas.drawCircle(sx, sy + sr * 0.65f, sr * 0.22f, fillPaint)
        // Rocket body + nose cone + fins
        fillPaint.color = Color.WHITE
        canvas.drawRoundRect(sx - sr * 0.34f, sy - sr * 0.75f, sx + sr * 0.34f, sy + sr * 0.50f, sr * 0.26f, sr * 0.26f, fillPaint)
        canvas.drawRoundRect(sx - sr * 0.68f, sy + sr * 0.05f, sx + sr * 0.68f, sy + sr * 0.45f, 2f * d, 2f * d, fillPaint)
        fillPaint.color = accent
        canvas.drawCircle(sx, sy - sr * 0.80f, sr * 0.26f, fillPaint)
    }
}
