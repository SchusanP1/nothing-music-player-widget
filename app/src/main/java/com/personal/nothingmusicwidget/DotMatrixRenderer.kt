package com.personal.nothingmusicwidget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.LruCache
import kotlin.math.min

object DotMatrixRenderer {

    private val bitmapCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }

    private val condensedBoldTypeface: Typeface by lazy {
        Typeface.create("sans-serif-condensed", Typeface.BOLD)
    }

    private val bwArtPaint: Paint by lazy {
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
    }

    private val moodyArtPaint: Paint by lazy {
        val cm = ColorMatrix().apply { setSaturation(0.45f) }
        cm.postConcat(
            ColorMatrix(
                floatArrayOf(
                    0.86f, 0f, 0f, 0f, 2f,
                    0f, 0.86f, 0f, 0f, 2f,
                    0f, 0f, 0.88f, 0f, 5f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
    }

    private val GLYPHS: Map<Char, IntArray> = mapOf(
        'A' to intArrayOf(0b01110, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001),
        'B' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10001, 0b10001, 0b11110),
        'C' to intArrayOf(0b01110, 0b10001, 0b10000, 0b10000, 0b10000, 0b10001, 0b01110),
        'D' to intArrayOf(0b11110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b11110),
        'E' to intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b11111),
        'F' to intArrayOf(0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b10000),
        'G' to intArrayOf(0b01110, 0b10001, 0b10000, 0b10111, 0b10001, 0b10001, 0b01110),
        'H' to intArrayOf(0b10001, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001),
        'I' to intArrayOf(0b01110, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110),
        'J' to intArrayOf(0b00111, 0b00010, 0b00010, 0b00010, 0b10010, 0b10010, 0b01100),
        'K' to intArrayOf(0b10001, 0b10010, 0b10100, 0b11000, 0b10100, 0b10010, 0b10001),
        'L' to intArrayOf(0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b11111),
        'M' to intArrayOf(0b10001, 0b11011, 0b10101, 0b10101, 0b10001, 0b10001, 0b10001),
        'N' to intArrayOf(0b10001, 0b11001, 0b10101, 0b10011, 0b10001, 0b10001, 0b10001),
        'O' to intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110),
        'P' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10000, 0b10000, 0b10000),
        'Q' to intArrayOf(0b01110, 0b10001, 0b10001, 0b10001, 0b10101, 0b10010, 0b01101),
        'R' to intArrayOf(0b11110, 0b10001, 0b10001, 0b11110, 0b10100, 0b10010, 0b10001),
        'S' to intArrayOf(0b01111, 0b10000, 0b10000, 0b01110, 0b00001, 0b00001, 0b11110),
        'T' to intArrayOf(0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100),
        'U' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110),
        'V' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01010, 0b00100),
        'W' to intArrayOf(0b10001, 0b10001, 0b10001, 0b10101, 0b10101, 0b11011, 0b10001),
        'X' to intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b01010, 0b10001, 0b10001),
        'Y' to intArrayOf(0b10001, 0b10001, 0b01010, 0b00100, 0b00100, 0b00100, 0b00100),
        'Z' to intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b10000, 0b11111),
        '0' to intArrayOf(0b01110, 0b10011, 0b10101, 0b10101, 0b11001, 0b10001, 0b01110),
        '1' to intArrayOf(0b00100, 0b01100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110),
        '2' to intArrayOf(0b01110, 0b10001, 0b00001, 0b00110, 0b01000, 0b10000, 0b11111),
        '3' to intArrayOf(0b11110, 0b00001, 0b00001, 0b01110, 0b00001, 0b00001, 0b11110),
        '4' to intArrayOf(0b00010, 0b00110, 0b01010, 0b10010, 0b11111, 0b00010, 0b00010),
        '5' to intArrayOf(0b11111, 0b10000, 0b11110, 0b00001, 0b00001, 0b10001, 0b01110),
        '6' to intArrayOf(0b01110, 0b10000, 0b11110, 0b10001, 0b10001, 0b10001, 0b01110),
        '7' to intArrayOf(0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b01000, 0b01000),
        '8' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01110, 0b10001, 0b10001, 0b01110),
        '9' to intArrayOf(0b01110, 0b10001, 0b10001, 0b01111, 0b00001, 0b00001, 0b01110),
        '-' to intArrayOf(0b00000, 0b00000, 0b00000, 0b11111, 0b00000, 0b00000, 0b00000),
        '&' to intArrayOf(0b01100, 0b10010, 0b10100, 0b01000, 0b10101, 0b10010, 0b01101),
        '.' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00100, 0b00100),
        '(' to intArrayOf(0b00010, 0b00100, 0b01000, 0b01000, 0b01000, 0b00100, 0b00010),
        ')' to intArrayOf(0b01000, 0b00100, 0b00010, 0b00010, 0b00010, 0b00100, 0b01000),
        '\'' to intArrayOf(0b00100, 0b00100, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000),
        '%' to intArrayOf(0b11001, 0b11010, 0b00010, 0b00100, 0b01000, 0b01011, 0b10011),
        ':' to intArrayOf(0b00000, 0b00100, 0b00100, 0b00000, 0b00100, 0b00100, 0b00000),
        '/' to intArrayOf(0b00001, 0b00010, 0b00010, 0b00100, 0b01000, 0b01000, 0b10000),
        ',' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00100, 0b00100, 0b01000),
        '·' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00100, 0b00000, 0b00000, 0b00000),
        '•' to intArrayOf(0b00000, 0b00000, 0b01100, 0b01100, 0b00000, 0b00000, 0b00000),
        '[' to intArrayOf(0b01110, 0b01000, 0b01000, 0b01000, 0b01000, 0b01000, 0b01110),
        ']' to intArrayOf(0b01110, 0b00010, 0b00010, 0b00010, 0b00010, 0b00010, 0b01110),
        ' ' to intArrayOf(0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000)
    )

    /**
     * Renders the album art card:
     * - Left & right sides: Dot-matrix halftone blur (no smooth gradient blur!)
     * - Center: Crisp square rounded-corner album art with an aesthetic moody color filter
     *   so bright/saturated covers look cohesive & cinematic.
     */
    fun renderAlbumCard(albumArt: Bitmap?, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cornerRadius = 24f

        val clipPath = Path().apply {
            addRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), cornerRadius, cornerRadius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        // Base dark canvas
        canvas.drawColor(Color.parseColor("#111111"))

        if (albumArt != null && !albumArt.isRecycled) {
            // 1. Sky + Black & White monochrome dot-matrix blur background
            drawMonochromeDotBackdrop(canvas, albumArt, width, height, cols = 28, rows = 16)

            // Top-left dark scrim for dot-matrix song readability
            val topScrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, height * 0.45f,
                    intArrayOf(0xCC0D0D0D.toInt(), 0x000D0D0D),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height * 0.45f, topScrim)

            // 2. Crisp centered slightly-rectangular album art with aesthetic moody filter
            val artH = height * 0.78f
            val artW = (artH * 1.28f).coerceAtMost(width * 0.86f)
            val left = (width - artW) / 2f
            val top = (height - artH) / 2f + 6f
            val destRect = RectF(left, top, left + artW, top + artH)

            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xAA000000.toInt()
            }
            canvas.drawRoundRect(
                RectF(left - 3f, top + 2f, left + artW + 3f, top + artH + 5f),
                14f, 14f, shadowPaint
            )

            val artClip = Path().apply {
                addRoundRect(destRect, 12f, 12f, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(artClip)

            val srcRect = centerCropRect(albumArt.width, albumArt.height, artW / artH)
            canvas.drawBitmap(albumArt, srcRect, destRect, moodyArtPaint)

            // Subtle dark aesthetic vignette over the album art
            val vignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, top, 0f, top + artH,
                    intArrayOf(0x55000000, 0x18000000, 0x48000000),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(destRect, vignette)
            canvas.restore()
        } else {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2A2A2A") }
            val step = 12f
            var y = 10f
            while (y < height) {
                var x = 10f
                while (x < width) {
                    canvas.drawCircle(x, y, 2.2f, dotPaint)
                    x += step
                }
                y += step
            }
        }

        canvas.restore()
        return out
    }

    private fun centerCropRect(w: Int, h: Int, targetAspect: Float): Rect {
        val currentAspect = w.toFloat() / h.toFloat()
        return if (currentAspect > targetAspect) {
            val cropW = (h * targetAspect).toInt().coerceAtMost(w)
            val x = (w - cropW) / 2
            Rect(x, 0, x + cropW, h)
        } else {
            val cropH = (w / targetAspect).toInt().coerceAtMost(h)
            val y = (h - cropH) / 2
            Rect(0, y, w, y + cropH)
        }
    }

    /**
     * Renders a Samsung Ultra Power Saving style pitch-black AMOLED album card.
     */
    fun renderEcoAlbumCard(width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val cornerRadius = 24f
        val rect = RectF(0.5f, 0.5f, width - 0.5f, height - 0.5f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#222222")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, fill)
        canvas.drawRoundRect(rect, cornerRadius, cornerRadius, stroke)
        val badge = renderDotMatrixText("ULTRA ECO", width - 24, 14, Color.parseColor("#6E6E6E"))
        canvas.drawBitmap(badge, 12f, height - 22f, null)
        return out
    }

    /**
     * Renders a detailed 20-column x 7-row dot-matrix equalizer/visualizer (no text).
     */
    fun renderDotVisualizer(
        bars: FloatArray,
        isPlaying: Boolean,
        width: Int,
        height: Int,
        ecoMode: Boolean = false
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val cols = bars.size.coerceAtLeast(16)
        val rows = 7
        val cellW = width.toFloat() / cols
        val cellH = height.toFloat() / rows
        val radius = (min(cellW, cellH) * 0.34f).coerceAtLeast(2.2f)

        val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (ecoMode) Color.parseColor("#7E7E7E") else Color.WHITE
        }
        val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (ecoMode) Color.parseColor("#8A8A8A") else Color.parseColor("#D71921")
        }
        val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (ecoMode) Color.parseColor("#181818") else Color.parseColor("#2E2E2E")
        }

        for (c in 0 until cols) {
            val level = if (isPlaying && !ecoMode) bars[c].coerceIn(0.08f, 1f) else 0.14f
            val litRows = (level * rows).toInt().coerceIn(1, rows)
            val cx = c * cellW + cellW / 2f

            for (r in 0 until rows) {
                val rowFromBottom = rows - 1 - r
                val cy = r * cellH + cellH / 2f
                val paint = when {
                    rowFromBottom < litRows - 1 -> activePaint
                    rowFromBottom == litRows - 1 && litRows >= rows - 1 -> peakPaint
                    rowFromBottom == litRows - 1 -> activePaint
                    else -> dimPaint
                }
                canvas.drawCircle(cx, cy, radius, paint)
            }
        }

        return out
    }

    /**
     * Renders text in Nothing 5x7 dot-matrix font.
     */
    fun renderDotMatrixText(
        text: String,
        width: Int,
        height: Int,
        color: Int = Color.parseColor("#EFEFEF")
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val clean = text.uppercase().trim().ifEmpty { "EQUILIBRIUM" }
        val rows = 7
        val dotSpacing = height.toFloat() / (rows + 1)
        val radius = (dotSpacing * 0.38f).coerceAtLeast(1.3f)
        val charAdvance = dotSpacing * 6f

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

        var cursorX = dotSpacing
        for (ch in clean) {
            if (cursorX + dotSpacing * 5f > width) break
            val glyph = GLYPHS[ch] ?: GLYPHS[' ']!!
            for (r in 0 until rows) {
                val rowBits = glyph[r]
                val cy = (r + 1) * dotSpacing
                for (col in 0 until 5) {
                    if ((rowBits shr (4 - col)) and 1 == 1) {
                        val cx = cursorX + col * dotSpacing
                        canvas.drawCircle(cx, cy, radius, paint)
                    }
                }
            }
            cursorX += charAdvance
        }

        return out
    }

    /**
     * Renders Nothing OS-style circular dot-matrix clock & date lines by sampling geometric
     * letterforms onto a dense uniform lattice of crisp circular micro-dots.
     */
    fun renderDotMatrixClockLines(
        lines: List<String>,
        rowHeightPx: Int,
        color: Int = Color.WHITE,
        @Suppress("UNUSED_PARAMETER") squareDots: Boolean = false,
        hollowRing: Boolean = false,
        lineGapPx: Int = 0
    ): Bitmap {
        val cleanLines = lines.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("00:00") }
        val cacheKey = "clk|${cleanLines.joinToString("\n")}|$rowHeightPx|$color|$hollowRing|$lineGapPx"
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val gridRows = if (rowHeightPx >= 110) 17 else 9
        val cell = (rowHeightPx.toFloat() / gridRows).coerceAtLeast(2.2f)
        val dotRadius = (cell * 0.395f).coerceAtLeast(1.1f)

        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            setColor(Color.WHITE)
            textSize = rowHeightPx * 0.98f
            typeface = condensedBoldTypeface
            letterSpacing = 0.08f
            textScaleX = 1.10f
        }
        val fm = maskPaint.fontMetrics
        val textBoundsList = cleanLines.map { line ->
            val r = Rect()
            maskPaint.getTextBounds(line, 0, line.length, r)
            val measuredW = maskPaint.measureText(line)
            Pair(r, measuredW)
        }

        val maxTextW = textBoundsList.maxOf { maxOf(it.first.width().toFloat(), it.second) }
        val cols = ((maxTextW / cell).toInt() + 4).coerceAtLeast(10)
        val bmpW = (cols * cell).toInt().coerceAtLeast(rowHeightPx)
        val bmpH = (cleanLines.size * rowHeightPx + (cleanLines.size - 1).coerceAtLeast(0) * lineGapPx)
            .coerceAtLeast(rowHeightPx)

        val out = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val outCanvas = Canvas(out)

        val litPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            setColor(color)
            if (hollowRing) {
                style = Paint.Style.STROKE
                strokeWidth = (dotRadius * 0.48f).coerceAtLeast(1.2f)
            } else {
                style = Paint.Style.FILL
            }
        }
        val dimMatrixPaint = if (hollowRing) {
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                setColor(0x1AFFFFFF)
                style = Paint.Style.FILL
            }
        } else {
            null
        }
        val drawR = if (hollowRing) dotRadius * 0.90f else dotRadius

        cleanLines.forEachIndexed { lineIdx, line ->
            val maskBmp = Bitmap.createBitmap(bmpW, rowHeightPx, Bitmap.Config.ALPHA_8)
            val maskCanvas = Canvas(maskBmp)
            val bounds = textBoundsList[lineIdx].first
            val measuredW = textBoundsList[lineIdx].second
            val startX = (bmpW - measuredW) * 0.5f
            val baselineY = (rowHeightPx - (bounds.top + bounds.bottom)) * 0.5f
            maskCanvas.drawText(line, startX, baselineY, maskPaint)

            val pixels = IntArray(bmpW * rowHeightPx)
            maskBmp.getPixels(pixels, 0, bmpW, 0, 0, bmpW, rowHeightPx)
            maskBmp.recycle()

            val topY = lineIdx * (rowHeightPx + lineGapPx).toFloat()
            val cH = cell.toInt().coerceAtLeast(1)

            for (gr in 0 until gridRows) {
                val cy = topY + (gr + 0.5f) * cell
                val pyCenter = ((gr + 0.5f) * cell).toInt().coerceIn(0, rowHeightPx - 1)
                for (gc in 0 until cols) {
                    val cx = (gc + 0.5f) * cell
                    val pxCenter = ((gc + 0.5f) * cell).toInt().coerceIn(0, bmpW - 1)

                    // Sample center + 4 surrounding micro-points within cell for crisp anti-aliased strokes
                    var maxAlpha = 0
                    val offsets = intArrayOf(0, -maxOf(1, cH / 4), maxOf(1, cH / 4))
                    for (oy in offsets) {
                        val sy = (pyCenter + oy).coerceIn(0, rowHeightPx - 1)
                        val rowOff = sy * bmpW
                        for (ox in offsets) {
                            val sx = (pxCenter + ox).coerceIn(0, bmpW - 1)
                            val a = (pixels[rowOff + sx] ushr 24) and 0xFF
                            if (a > maxAlpha) maxAlpha = a
                        }
                    }

                    if (maxAlpha >= 115) {
                        outCanvas.drawCircle(cx, cy, drawR, litPaint)
                    } else if (dimMatrixPaint != null) {
                        outCanvas.drawCircle(cx, cy, dotRadius * 0.72f, dimMatrixPaint)
                    }
                }
            }
        }

        // Reference fm silently to satisfy lint if needed
        if (fm.top > fm.bottom) return out
        bitmapCache.put(cacheKey, out)
        return out
    }

    /**
     * Renders a crisp 2-column x 12-row dot-matrix vertical volume bar.
     */
    fun renderVolumeBar(
        currentVol: Int,
        maxVol: Int,
        width: Int,
        height: Int,
        ecoMode: Boolean = false
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        val rows = 12
        val cols = 2
        val rowH = height.toFloat() / rows
        val colW = width.toFloat() / cols
        val radius = (min(colW, rowH) * 0.34f).coerceAtLeast(2.2f)

        val ratio = if (maxVol > 0) currentVol.toFloat() / maxVol.toFloat() else 0f
        val litRows = (ratio * rows + 0.4f).toInt().coerceIn(0, rows)

        val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (ecoMode) Color.parseColor("#8C8C8C") else Color.WHITE
        }
        val highPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (ecoMode) Color.parseColor("#A4A4A4") else Color.parseColor("#D71921")
        }
        val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (ecoMode) Color.parseColor("#181818") else Color.parseColor("#353535")
        }

        for (r in 0 until rows) {
            val fromBottom = rows - 1 - r
            val cy = r * rowH + rowH / 2f
            val paint = when {
                fromBottom < litRows && fromBottom >= rows - 2 -> highPaint
                fromBottom < litRows -> activePaint
                else -> dimPaint
            }
            for (c in 0 until cols) {
                val cx = c * colW + colW / 2f
                canvas.drawCircle(cx, cy, radius, paint)
            }
        }

        return out
    }

    /**
     * Sky + Black & White style monochrome dot-matrix backdrop (bright colors mapped to subtle greyscale dots).
     */
    fun drawMonochromeDotBackdrop(
        canvas: Canvas,
        albumArt: Bitmap?,
        width: Int,
        height: Int,
        cols: Int,
        rows: Int
    ) {
        canvas.drawColor(Color.parseColor("#141414"))
        val sampled = if (albumArt != null && !albumArt.isRecycled) {
            Bitmap.createScaledBitmap(albumArt, cols, rows, true)
        } else {
            null
        }
        val cellW = width.toFloat() / cols
        val cellH = height.toFloat() / rows
        val maxDotR = min(cellW, cellH) * 0.22f
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val lum = if (sampled != null) {
                    val px = sampled.getPixel(c, r)
                    (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
                } else {
                    0.25f
                }
                val cx = c * cellW + cellW / 2f
                val cy = r * cellH + cellH / 2f

                // Soft charcoal glow
                val bgShade = (20 + lum * 28).toInt().coerceIn(18, 56)
                glowPaint.color = Color.rgb(bgShade, bgShade, bgShade)
                canvas.drawRect(c * cellW, r * cellH, (c + 1) * cellW + 1f, (r + 1) * cellH + 1f, glowPaint)

                // Crisp Sky B&W white/grey dot scaled by luminance
                val dotShade = (75 + lum * 165).toInt().coerceIn(70, 240)
                dotPaint.color = Color.rgb(dotShade, dotShade, dotShade)
                val radius = (maxDotR * (0.45f + lum * 0.65f)).coerceAtLeast(1.1f)
                canvas.drawCircle(cx, cy, radius, dotPaint)
            }
        }
        sampled?.recycle()
    }

    /**
     * Smooth zero-pixelation monochrome gradient backdrop derived from the album art's luminance.
     */
    fun renderAppleGradientBackdrop(albumArt: Bitmap?, width: Int, height: Int): Bitmap {
        val artId = if (albumArt != null && !albumArt.isRecycled) System.identityHashCode(albumArt) else 0
        val cacheKey = "bg|$artId|$width|$height"
        bitmapCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)

        var topLum = 0.22f
        var midLum = 0.14f
        var botLum = 0.08f
        if (albumArt != null && !albumArt.isRecycled) {
            val tiny = Bitmap.createScaledBitmap(albumArt, 3, 3, true)
            fun lumAt(x: Int, y: Int): Float {
                val px = tiny.getPixel(x, y)
                return (0.299f * Color.red(px) + 0.587f * Color.green(px) + 0.114f * Color.blue(px)) / 255f
            }
            topLum = (0.14f + lumAt(1, 0) * 0.20f).coerceIn(0.10f, 0.36f)
            midLum = (0.10f + lumAt(1, 1) * 0.16f).coerceIn(0.08f, 0.28f)
            botLum = (0.05f + lumAt(1, 2) * 0.09f).coerceIn(0.04f, 0.16f)
            tiny.recycle()
        }

        val topGray = (topLum * 255).toInt()
        val midGray = (midLum * 255).toInt()
        val botGray = (botLum * 255).toInt()

        val baseGrad = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width * 0.35f, height.toFloat(),
                intArrayOf(
                    Color.rgb(topGray, topGray, topGray),
                    Color.rgb(midGray, midGray, midGray),
                    Color.rgb(botGray, botGray, botGray)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), baseGrad)

        // Soft radial highlight behind artwork area (zero pixelation)
        val highlight = (topGray + 18).coerceAtMost(96)
        val radial = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply {
            shader = android.graphics.RadialGradient(
                width * 0.42f,
                height * 0.38f,
                width.coerceAtLeast(height) * 0.72f,
                intArrayOf(Color.argb(95, highlight, highlight, highlight), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), radial)
        bitmapCache.put(cacheKey, out)
        return out
    }

    /**
     * Clean rounded Apple/Samsung style artwork card (no harsh outer box).
     */
    fun renderCleanRoundedArt(albumArt: Bitmap?, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
        val clip = Path().apply {
            addRoundRect(rect, 32f, 32f, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clip)
        if (albumArt != null && !albumArt.isRecycled) {
            val src = centerCropRect(albumArt.width, albumArt.height, width.toFloat() / height.toFloat())
            canvas.drawBitmap(albumArt, src, rect, bwArtPaint)
        } else {
            canvas.drawColor(Color.parseColor("#24262B"))
        }
        canvas.restore()
        return out
    }

    fun renderLockScreenBackdrop(albumArt: Bitmap?, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        drawMonochromeDotBackdrop(canvas, albumArt, width, height, cols = 22, rows = 42)
        return out
    }

    /**
     * Lock screen album card with muted color-matched dots fading into pitch black (#000000)
     * and a subtle, slightly dull dot-matrix visualizer integrated inside the bottom of the artwork.
     */
    fun renderAlbumCardWithSubtleVisualizer(
        albumArt: Bitmap?,
        bars: FloatArray,
        isPlaying: Boolean,
        width: Int,
        height: Int
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)

        if (albumArt != null && !albumArt.isRecycled) {
            val cols = 28
            val rows = 16
            val sampled = Bitmap.createScaledBitmap(albumArt, cols, rows, true)
            val cellW = width.toFloat() / cols
            val cellH = height.toFloat() / rows
            val maxDotR = min(cellW, cellH) * 0.25f
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val cxCenter = width / 2f
            val cyCenter = height / 2f

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val px = sampled.getPixel(c, r)
                    val cx = c * cellW + cellW / 2f
                    val cy = r * cellH + cellH / 2f
                    val dx = (cx - cxCenter) / (width * 0.5f)
                    val dy = (cy - cyCenter) / (height * 0.5f)
                    val dist = kotlin.math.sqrt(dx * dx + dy * dy).coerceIn(0f, 1.2f)
                    val fade = (1f - dist * 0.78f).coerceIn(0.08f, 1f)

                    // Muted color-matched dots blending into pitch black
                    val rCol = (Color.red(px) * 0.55f * fade).toInt().coerceIn(0, 255)
                    val gCol = (Color.green(px) * 0.55f * fade).toInt().coerceIn(0, 255)
                    val bCol = (Color.blue(px) * 0.55f * fade).toInt().coerceIn(0, 255)
                    dotPaint.color = Color.rgb(rCol, gCol, bCol)
                    canvas.drawCircle(cx, cy, maxDotR * (0.5f + 0.5f * fade), dotPaint)
                }
            }
            sampled.recycle()

            // Centered slightly-rectangular album art with aesthetic filter
            val artH = height * 0.78f
            val artW = (artH * 1.28f).coerceAtMost(width * 0.84f)
            val left = (width - artW) / 2f
            val top = (height - artH) / 2f
            val destRect = RectF(left, top, left + artW, top + artH)

            val artClip = Path().apply {
                addRoundRect(destRect, 14f, 14f, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(artClip)

            val colorMatrix = ColorMatrix().apply { setSaturation(0.45f) }
            val contrastMatrix = ColorMatrix(
                floatArrayOf(
                    0.86f, 0f, 0f, 0f, 2f,
                    0f, 0.86f, 0f, 0f, 2f,
                    0f, 0f, 0.88f, 0f, 5f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            colorMatrix.postConcat(contrastMatrix)
            val artPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(colorMatrix)
            }
            val srcRect = centerCropRect(albumArt.width, albumArt.height, artW / artH)
            canvas.drawBitmap(albumArt, srcRect, destRect, artPaint)
            canvas.restore()
        }

        val cols = bars.size.coerceAtLeast(16)
        val rows = 6
        val visW = width * 0.62f
        val visH = height * 0.18f
        val startX = (width - visW) / 2f
        val startY = height * 0.70f
        val cellW = visW / cols
        val cellH = visH / rows
        val radius = (min(cellW, cellH) * 0.30f).coerceAtLeast(1.6f)

        val dullActive = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(145, 225, 225, 225) }
        val dullDim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(38, 200, 200, 200) }

        for (c in 0 until cols) {
            val level = if (isPlaying) bars[c].coerceIn(0.08f, 1f) else 0.12f
            val litRows = (level * rows).toInt().coerceIn(1, rows)
            val cx = startX + c * cellW + cellW / 2f
            for (r in 0 until rows) {
                val fromBottom = rows - 1 - r
                val cy = startY + r * cellH + cellH / 2f
                canvas.drawCircle(cx, cy, radius, if (fromBottom < litRows) dullActive else dullDim)
            }
        }
        return out
    }

    /**
     * Renders larger dot-matrix left & right earbuds higher up with charge % below each bud.
     */
    fun renderOutputBatteryDotMatrix(
        isBuds: Boolean,
        batteryPercent: Int,
        width: Int,
        height: Int
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#888888") }

        if (isBuds) {
            val dotR = (height * 0.068f).coerceAtLeast(1.5f)
            val step = dotR * 2.4f
            val leftCenterX = width * 0.25f
            val rightCenterX = width * 0.75f
            val topY = height * 0.08f

            drawDotBud(canvas, leftCenterX, topY, step, dotR, white, isLeft = true)
            drawDotBud(canvas, rightCenterX, topY, step, dotR, white, isLeft = false)

            if (batteryPercent in 0..100) {
                val pctText = "$batteryPercent%"
                val textH = (height * 0.40f).toInt().coerceAtLeast(10)
                val halfW = (width * 0.48f).toInt().coerceAtLeast(24)
                val leftBmp = renderDotMatrixText(pctText, halfW, textH, Color.parseColor("#DCDCDC"))
                val rightBmp = renderDotMatrixText(pctText, halfW, textH, Color.parseColor("#DCDCDC"))
                canvas.drawBitmap(leftBmp, 0f, height * 0.56f, null)
                canvas.drawBitmap(rightBmp, width * 0.52f, height * 0.56f, null)
                leftBmp.recycle()
                rightBmp.recycle()
            }
        } else {
            val dotR = (height * 0.062f).coerceAtLeast(1.4f)
            val step = dotR * 2.3f
            val cx = width * 0.5f
            val topY = height * 0.08f
            for (r in 0..4) {
                for (c in -1..1) {
                    if (r == 0 || r == 4 || c == -1 || c == 1) {
                        canvas.drawCircle(cx + c * step, topY + r * step, dotR, white)
                    }
                }
            }
            if (batteryPercent in 0..100) {
                val pctText = "$batteryPercent%"
                val textH = (height * 0.38f).toInt().coerceAtLeast(10)
                val textBmp = renderDotMatrixText(pctText, width, textH, Color.parseColor("#DCDCDC"))
                canvas.drawBitmap(textBmp, (width - textBmp.width) / 2f, height * 0.58f, null)
                textBmp.recycle()
            }
        }
        return out
    }

    private fun drawDotBud(
        canvas: Canvas,
        cx: Float,
        topY: Float,
        step: Float,
        r: Float,
        paint: Paint,
        isLeft: Boolean
    ) {
        val dir = if (isLeft) -1f else 1f
        // Head (2x2 dots)
        canvas.drawCircle(cx, topY, r, paint)
        canvas.drawCircle(cx + dir * step, topY, r, paint)
        canvas.drawCircle(cx, topY + step, r, paint)
        canvas.drawCircle(cx + dir * step, topY + step, r, paint)
        // Stem (2 dots down)
        canvas.drawCircle(cx, topY + step * 2f, r, paint)
        canvas.drawCircle(cx, topY + step * 3f, r, paint)
    }
}
