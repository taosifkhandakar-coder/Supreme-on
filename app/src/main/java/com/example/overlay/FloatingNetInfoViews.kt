package com.example.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import com.example.domain.SpeedGraphPoint
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/**
 * Lightweight, allocation-free visual helpers & custom Views for the glassmorphic
 * Floating Live Network Info overlay.
 */
object FloatingNetInfoStyle {

    private val colorIdleSky = Color.parseColor("#38BDF8")
    private val colorActiveCyan = Color.parseColor("#22D3EE")
    private val colorHighEmerald = Color.parseColor("#10B981")
    private val colorBurstIndigo = Color.parseColor("#818CF8")

    fun resolveSpeedAccentColor(totalBytesPerSec: Double): Int {
        if (totalBytesPerSec <= 1_024.0) return colorIdleSky
        val kbPerSec = totalBytesPerSec / 1_024.0
        return when {
            kbPerSec < 250.0 -> {
                val t = ((kbPerSec - 1.0) / 249.0).toFloat().coerceIn(0f, 1f)
                lerpColor(colorIdleSky, colorActiveCyan, t)
            }
            kbPerSec < 4_096.0 -> {
                val t = (ln(kbPerSec / 250.0) / ln(4_096.0 / 250.0)).toFloat().coerceIn(0f, 1f)
                lerpColor(colorActiveCyan, colorHighEmerald, t)
            }
            else -> {
                val t = (ln(kbPerSec / 4_096.0) / ln(32_768.0 / 4_096.0)).toFloat().coerceIn(0f, 1f)
                lerpColor(colorHighEmerald, colorBurstIndigo, t)
            }
        }
    }

    fun lerpColor(startColor: Int, endColor: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val a = (Color.alpha(startColor) + (Color.alpha(endColor) - Color.alpha(startColor)) * f).roundToInt()
        val r = (Color.red(startColor) + (Color.red(endColor) - Color.red(startColor)) * f).roundToInt()
        val g = (Color.green(startColor) + (Color.green(endColor) - Color.green(startColor)) * f).roundToInt()
        val b = (Color.blue(startColor) + (Color.blue(endColor) - Color.blue(startColor)) * f).roundToInt()
        return Color.argb(a, r, g, b)
    }

    fun buildGlassBackground(
        opacity: Float,
        accentColor: Int,
        cornerRadiusPx: Float,
        strokeWidthPx: Int
    ): Drawable {
        val clamped = opacity.coerceIn(0.15f, 1.0f)
        val topAlpha = (clamped * 242f).roundToInt().coerceIn(48, 248)
        val botAlpha = (clamped * 250f).roundToInt().coerceIn(58, 252)

        val topGlass = Color.argb(topAlpha, 12, 22, 36)
        val botGlass = Color.argb(botAlpha, 7, 13, 24)
        val borderAlpha = (clamped * 155f + 55f).roundToInt().coerceIn(85, 225)
        val borderColor = Color.argb(
            borderAlpha,
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor)
        )

        val baseDrawable = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(topGlass, botGlass)
        ).apply {
            cornerRadius = cornerRadiusPx
            setStroke(strokeWidthPx.coerceAtLeast(1), borderColor)
        }

        val sheenTopAlpha = (clamped * 34f + 12f).roundToInt().coerceIn(14, 46)
        val sheenDrawable = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(sheenTopAlpha, 255, 255, 255),
                Color.argb(0, 255, 255, 255)
            )
        ).apply {
            cornerRadius = cornerRadiusPx
        }

        return LayerDrawable(arrayOf(baseDrawable, sheenDrawable))
    }

    fun buildPillBackground(
        fillColor: Int,
        strokeColor: Int,
        cornerRadiusPx: Float,
        strokeWidthPx: Int = 1
    ): Drawable = GradientDrawable().apply {
        setColor(fillColor)
        cornerRadius = cornerRadiusPx
        if (strokeWidthPx > 0 && Color.alpha(strokeColor) > 0) {
            setStroke(strokeWidthPx, strokeColor)
        }
    }
}

class NetInfoSignalBarsView(context: Context) : View(context) {
    private var activeBars: Int = 0
    private var activeColor: Int = Color.parseColor("#22D3EE")
    private val inactiveColor: Int = Color.argb(72, 148, 163, 184)
    private val barRect = RectF()
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val fractions = floatArrayOf(0.32f, 0.54f, 0.76f, 1.0f)

    fun update(bars: Int, color: Int) {
        val clamped = bars.coerceIn(0, 4)
        if (clamped == activeBars && color == activeColor) return
        activeBars = clamped
        activeColor = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat() - paddingLeft - paddingRight
        val h = height.toFloat() - paddingTop - paddingBottom
        if (w <= 0f || h <= 0f) return

        val gap = (w * 0.14f).coerceAtLeast(1.5f)
        val barWidth = ((w - gap * 3f) / 4f).coerceAtLeast(2f)
        val radius = barWidth * 0.45f
        val startX = paddingLeft.toFloat()
        val bottomY = paddingTop + h

        for (i in 0 until 4) {
            val barH = (h * fractions[i]).coerceAtLeast(barWidth)
            val left = startX + i * (barWidth + gap)
            barRect.set(left, bottomY - barH, left + barWidth, bottomY)
            barPaint.color = if (i < activeBars) activeColor else inactiveColor
            canvas.drawRoundRect(barRect, radius, radius, barPaint)
        }
    }
}

class NetInfoSparklineView(context: Context) : View(context) {
    private var points: List<SpeedGraphPoint> = emptyList()
    private var scaleMax: Double = 1024.0

    private val dlColor = Color.parseColor("#22D3EE")
    private val ulColor = Color.parseColor("#C084FC")

    private val dlLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = dlColor
    }
    private val dlFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ulLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.argb(225, Color.red(ulColor), Color.green(ulColor), Color.blue(ulColor))
    }
    private val ulFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(46, 148, 163, 184)
    }
    private val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val dlPath = Path()
    private val dlFillPath = Path()
    private val ulPath = Path()
    private val ulFillPath = Path()

    private val xs = FloatArray(64)
    private val dlYs = FloatArray(64)
    private val ulYs = FloatArray(64)
    private var lastGradientH = 0f

    fun updatePoints(newPoints: List<SpeedGraphPoint>) {
        points = newPoints
        var peak = 1024.0
        for (i in newPoints.indices) {
            val pt = newPoints[i]
            if (pt.downloadBytesPerSec > peak) peak = pt.downloadBytesPerSec
            if (pt.uploadBytesPerSec > peak) peak = pt.uploadBytesPerSec
        }
        scaleMax = (peak * 1.15).coerceAtLeast(1024.0)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val density = resources.displayMetrics.density
        dlLinePaint.strokeWidth = 1.8f * density
        ulLinePaint.strokeWidth = 1.3f * density
        guidePaint.strokeWidth = 0.8f * density
        rebuildShaders(h.toFloat())
    }

    private fun rebuildShaders(h: Float) {
        if (h <= 0f || abs(h - lastGradientH) < 0.5f) return
        lastGradientH = h
        dlFillPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h,
            Color.argb(95, Color.red(dlColor), Color.green(dlColor), Color.blue(dlColor)),
            Color.argb(4, Color.red(dlColor), Color.green(dlColor), Color.blue(dlColor)),
            Shader.TileMode.CLAMP
        )
        ulFillPaint.shader = LinearGradient(
            0f,
            0f,
            0f,
            h,
            Color.argb(54, Color.red(ulColor), Color.green(ulColor), Color.blue(ulColor)),
            Color.argb(0, Color.red(ulColor), Color.green(ulColor), Color.blue(ulColor)),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat() - paddingLeft - paddingRight
        val h = height.toFloat() - paddingTop - paddingBottom
        if (w <= 4f || h <= 4f) return
        rebuildShaders(height.toFloat())

        val density = resources.displayMetrics.density
        val padV = 2.5f * density
        val chartH = (h - padV * 2f).coerceAtLeast(2f)
        val topY = paddingTop + padV
        val bottomY = topY + chartH
        val leftX = paddingLeft.toFloat()

        // Mid subtle horizon guideline
        val midY = topY + chartH * 0.5f
        canvas.drawLine(leftX, midY, leftX + w, midY, guidePaint)
        canvas.drawLine(leftX, bottomY, leftX + w, bottomY, guidePaint)

        val src = points
        val n = src.size.coerceAtMost(xs.size)
        if (n == 0) return

        val startIdx = src.size - n
        val firstTs = src[startIdx].timestampMs
        val lastTs = src[src.size - 1].timestampMs
        val spanMs = (lastTs - firstTs).coerceAtLeast(1L)

        for (i in 0 until n) {
            val pt = src[startIdx + i]
            val xFrac = if (n == 1) 1f else if (spanMs > 1L) {
                (pt.timestampMs - firstTs).toFloat() / spanMs.toFloat()
            } else {
                i.toFloat() / (n - 1).toFloat()
            }
            xs[i] = leftX + w * xFrac.coerceIn(0f, 1f)
            val dlFrac = (pt.downloadBytesPerSec / scaleMax).toFloat().coerceIn(0f, 1f)
            val ulFrac = (pt.uploadBytesPerSec / scaleMax).toFloat().coerceIn(0f, 1f)
            dlYs[i] = bottomY - dlFrac * chartH
            ulYs[i] = bottomY - ulFrac * chartH
        }

        if (n == 1) {
            val cx = xs[0]
            bloomPaint.color = Color.argb(90, Color.red(dlColor), Color.green(dlColor), Color.blue(dlColor))
            canvas.drawCircle(cx, dlYs[0], 4f * density, bloomPaint)
            bloomPaint.color = dlColor
            canvas.drawCircle(cx, dlYs[0], 2f * density, bloomPaint)
            return
        }

        buildSmoothPaths(n, xs, ulYs, bottomY, ulPath, ulFillPath)
        canvas.drawPath(ulFillPath, ulFillPaint)
        canvas.drawPath(ulPath, ulLinePaint)

        buildSmoothPaths(n, xs, dlYs, bottomY, dlPath, dlFillPath)
        canvas.drawPath(dlFillPath, dlFillPaint)
        canvas.drawPath(dlPath, dlLinePaint)

        val endX = xs[n - 1]
        val endDlY = dlYs[n - 1]
        val endUlY = ulYs[n - 1]

        bloomPaint.color = Color.argb(85, Color.red(dlColor), Color.green(dlColor), Color.blue(dlColor))
        canvas.drawCircle(endX, endDlY, 4.4f * density, bloomPaint)
        bloomPaint.color = dlColor
        canvas.drawCircle(endX, endDlY, 2.1f * density, bloomPaint)

        bloomPaint.color = ulColor
        canvas.drawCircle(endX, endUlY, 1.6f * density, bloomPaint)
    }

    private fun buildSmoothPaths(
        n: Int,
        px: FloatArray,
        py: FloatArray,
        bottomY: Float,
        linePath: Path,
        fillPath: Path
    ) {
        linePath.reset()
        fillPath.reset()
        linePath.moveTo(px[0], py[0])
        fillPath.moveTo(px[0], bottomY)
        fillPath.lineTo(px[0], py[0])

        for (i in 0 until n - 1) {
            val x0 = px[i]
            val y0 = py[i]
            val x1 = px[i + 1]
            val y1 = py[i + 1]
            val cpx = x0 + (x1 - x0) * 0.5f
            linePath.cubicTo(cpx, y0, cpx, y1, x1, y1)
            fillPath.cubicTo(cpx, y0, cpx, y1, x1, y1)
        }
        fillPath.lineTo(px[n - 1], bottomY)
        fillPath.close()
    }
}
