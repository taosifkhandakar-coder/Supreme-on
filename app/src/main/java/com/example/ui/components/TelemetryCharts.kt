package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.CompressedSamplePoint
import com.example.domain.TimeAndFormatUtils
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueLarge
import com.example.ui.theme.MonoValueSmall

/**
 * Battery Guru-inspired precision radial telemetry battery gauge.
 * Features a glowing sweep arc, fine outer刻度 ticks, charging bolt indicator, and live wattage badge.
 */
@Composable
fun BatteryRadialGauge(
    levelPct: Int,
    isCharging: Boolean,
    powerWatts: Double?,
    statusLabel: String,
    modifier: Modifier = Modifier,
    gaugeSize: Dp = 162.dp
) {
    val tc = LocalTelemetryColors.current
    val clamped = levelPct.coerceIn(0, 100)
    val scale = (gaugeSize / 162.dp).coerceIn(0.75f, 1.1f)
    val animatedSweep by animateFloatAsState(
        targetValue = (clamped / 100f) * 270f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 210f),
        label = "battery_sweep"
    )
    val accent = when {
        isCharging -> tc.emerald
        clamped <= 15 -> tc.coral
        clamped <= 30 -> tc.amber
        else -> tc.cyan
    }
    val trackColor = tc.cardBorder

    Box(
        modifier = modifier
            .size(gaugeSize)
            .semantics {
                contentDescription = "Battery $clamped percent, $statusLabel"
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding((8f * scale).dp)) {
            val strokeW = (12f * scale).dp.toPx()
            val arcSize = Size(size.width - strokeW, size.height - strokeW)
            val topLeft = Offset(strokeW / 2f, strokeW / 2f)
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension / 2f

            // Subtle inner glow backdrop
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.12f), Color.Transparent),
                    center = center,
                    radius = outerR * 0.85f
                ),
                radius = outerR * 0.85f,
                center = center
            )

            // Precision perimeter telemetry ticks
            for (i in 0..27) {
                val deg = 135.0 + i * 10.0
                val rad = Math.toRadians(deg)
                val isMajor = i % 3 == 0
                val inner = outerR - (if (isMajor) 4.dp.toPx() else 2.2.dp.toPx())
                drawLine(
                    color = trackColor.copy(alpha = if (isMajor) 0.90f else 0.35f),
                    start = Offset(
                        (center.x + inner * kotlin.math.cos(rad)).toFloat(),
                        (center.y + inner * kotlin.math.sin(rad)).toFloat()
                    ),
                    end = Offset(
                        (center.x + outerR * kotlin.math.cos(rad)).toFloat(),
                        (center.y + outerR * kotlin.math.sin(rad)).toFloat()
                    ),
                    strokeWidth = if (isMajor) 1.6.dp.toPx() else 1.dp.toPx()
                )
            }

            // Track arc
            drawArc(
                color = trackColor.copy(alpha = 0.85f),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )

            // Active gradient arc
            if (animatedSweep > 0.5f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(accent.copy(alpha = 0.55f), accent, accent)
                    ),
                    startAngle = 135f,
                    sweepAngle = animatedSweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (isCharging) {
                Icon(
                    imageVector = Icons.Filled.Bolt,
                    contentDescription = null,
                    tint = tc.emerald,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = if (levelPct >= 0) "$clamped%" else "--%",
                style = MonoValueLarge.copy(fontSize = (31f * scale).sp),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = statusLabel.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = (9.5f * scale).sp, fontWeight = FontWeight.Bold),
                color = accent,
                maxLines = 1
            )
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.14f))
                    .border(0.7.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(50))
                    .padding(horizontal = (8f * scale).dp, vertical = 2.dp)
            ) {
                Text(
                    text = powerWatts?.let { "%.2f W".format(it) } ?: "-- W",
                    style = MonoValueSmall.copy(fontSize = (11f * scale).sp, fontWeight = FontWeight.SemiBold),
                    color = accent
                )
            }
        }
    }
}

/**
 * Battery Guru-inspired linear percentage capsule bar (useful in health/session summaries).
 */
@Composable
fun BatteryProgressBar(
    fraction: Float,
    accent: Color,
    modifier: Modifier = Modifier,
    heightDp: Int = 8
) {
    val tc = LocalTelemetryColors.current
    val animFrac by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 240f),
        label = "bar_progress"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(50))
            .background(tc.cardBorder.copy(alpha = 0.55f))
    ) {
        if (animFrac > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animFrac.coerceAtLeast(0.02f))
                    .height(heightDp.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(accent.copy(alpha = 0.72f), accent)
                        )
                    )
            )
        }
    }
}

/**
 * 24-Hour Screen-Time Profile Chart:
 * Renders actual screen-on minutes per local clock hour (00..23) as bars,
 * overlaid with historical hourly average markers when history exists, plus tap-to-inspect hour detail.
 */
@Composable
fun HourlyScreenTimeChart(
    hourlyActualMs: List<Long>,
    hourlyAvgMs: List<Double?>,
    selectedHour: Int?,
    onSelectHour: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val maxVal = maxOf(
        hourlyActualMs.maxOrNull()?.toDouble() ?: 0.0,
        hourlyAvgMs.filterNotNull().maxOrNull() ?: 0.0,
        60_000.0
    )
    val totalDayMs = hourlyActualMs.sum().coerceAtLeast(1L)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(color = tc.cyan, label = "Actual")
                LegendDot(color = tc.amber, label = "Historical Avg")
            }
            Text(
                text = "Peak ${TimeAndFormatUtils.formatDurationSeconds(maxVal.toLong())}",
                style = MonoValueSmall.copy(fontSize = 10.sp),
                color = tc.textMuted
            )
        }

        Box(modifier = Modifier.fillMaxWidth().height(156.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val barCount = 24
                val gap = 3.5.dp.toPx()
                val barW = (size.width - gap * (barCount - 1)) / barCount
                val chartH = size.height - 8.dp.toPx()

                listOf(0.5f, 1.0f).forEach { frac ->
                    val y = chartH * (1f - frac) + 4.dp.toPx()
                    drawLine(
                        color = tc.cardBorder.copy(alpha = 0.55f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                for (h in 0 until 24) {
                    val v = hourlyActualMs.getOrElse(h) { 0L }.toDouble()
                    val ratio = (v / maxVal).toFloat().coerceIn(0f, 1f)
                    val barH = maxOf(if (v > 0) 4.dp.toPx() else 2.dp.toPx(), ratio * chartH)
                    val x = h * (barW + gap)
                    val y = chartH - barH + 4.dp.toPx()
                    val isSelected = selectedHour == h
                    val barColor = when {
                        isSelected -> tc.emerald
                        v > 0 -> tc.cyan.copy(alpha = 0.5f + 0.5f * ratio)
                        else -> tc.cardBorder.copy(alpha = 0.35f)
                    }
                    drawRoundRect(
                        color = barColor,
                        topLeft = Offset(x, y),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())
                    )
                }

                val avgPath = Path()
                var started = false
                for (h in 0 until 24) {
                    val avg = hourlyAvgMs.getOrNull(h) ?: continue
                    val ratio = (avg / maxVal).toFloat().coerceIn(0f, 1f)
                    val cx = h * (barW + gap) + barW / 2f
                    val cy = chartH - (ratio * chartH) + 4.dp.toPx()
                    if (!started) {
                        avgPath.moveTo(cx, cy)
                        started = true
                    } else {
                        avgPath.lineTo(cx, cy)
                    }
                    drawCircle(color = tc.amber, radius = 2.5.dp.toPx(), center = Offset(cx, cy))
                }
                if (started) {
                    drawPath(
                        path = avgPath,
                        color = tc.amber.copy(alpha = 0.85f),
                        style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxSize()) {
                for (h in 0 until 24) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clickable { onSelectHour(h) }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("00h", "06h", "12h", "18h", "23h").forEach { lbl ->
                Text(lbl, style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
            }
        }

        if (selectedHour != null && selectedHour in 0..23) {
            val actMs = hourlyActualMs.getOrElse(selectedHour) { 0L }
            val avgMs = hourlyAvgMs.getOrNull(selectedHour)
            val sharePct = if (hourlyActualMs.sum() > 0L) (actMs * 100.0 / totalDayMs) else 0.0
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(tc.cardElevated)
                    .border(0.8.dp, tc.cardBorder, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "%02d:00 – %02d:00".format(selectedHour, (selectedHour + 1) % 24),
                        style = MaterialTheme.typography.labelLarge,
                        color = tc.emerald
                    )
                    Text(
                        text = "Actual: ${TimeAndFormatUtils.formatDurationSeconds(actMs)} (${"%.1f".format(sharePct)}% of day)",
                        style = MonoValueSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = avgMs?.let { "Avg ${TimeAndFormatUtils.formatDurationSeconds(it.toLong())}" } ?: "Avg N/A",
                    style = MonoValueSmall,
                    color = tc.amber
                )
            }
        }
    }
}

/**
 * Comparative Wi-Fi vs Mobile Data bar chart.
 */
@Composable
fun DualNetworkBarChart(
    labels: List<String>,
    wifiBytes: List<Long>,
    mobileBytes: List<Long>,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val count = labels.size.coerceAtMost(14)
    if (count == 0) {
        Text("No network history in selected period.", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
        return
    }
    val maxBytes = maxOf(
        wifiBytes.take(count).maxOrNull() ?: 0L,
        mobileBytes.take(count).maxOrNull() ?: 0L,
        1024L
    ).toDouble()

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            LegendDot(color = tc.wifi, label = "Wi-Fi")
            LegendDot(color = tc.mobile, label = "Mobile Data")
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(132.dp)) {
            val groupW = size.width / count
            val barW = (groupW * 0.34f).coerceAtMost(18.dp.toPx())
            val chartH = size.height - 6.dp.toPx()

            listOf(0.5f, 1.0f).forEach { frac ->
                val y = chartH * (1f - frac) + 4.dp.toPx()
                drawLine(
                    color = tc.cardBorder.copy(alpha = 0.45f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            for (i in 0 until count) {
                val gx = i * groupW + groupW / 2f
                val wRatio = (wifiBytes.getOrElse(i) { 0L } / maxBytes).toFloat().coerceIn(0f, 1f)
                val mRatio = (mobileBytes.getOrElse(i) { 0L } / maxBytes).toFloat().coerceIn(0f, 1f)

                val wH = maxOf(3.dp.toPx(), wRatio * chartH)
                val mH = maxOf(3.dp.toPx(), mRatio * chartH)

                drawRoundRect(
                    color = tc.wifi,
                    topLeft = Offset(gx - barW - 2.dp.toPx(), chartH - wH + 4.dp.toPx()),
                    size = Size(barW, wH),
                    cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())
                )
                drawRoundRect(
                    color = tc.mobile,
                    topLeft = Offset(gx + 2.dp.toPx(), chartH - mH + 4.dp.toPx()),
                    size = Size(barW, mH),
                    cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val first = labels.firstOrNull().orEmpty()
            val mid = labels.getOrNull(count / 2).orEmpty()
            val last = labels.getOrNull(count - 1).orEmpty()
            Text(first, style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
            if (count > 2) Text(mid, style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
            if (count > 1) Text(last, style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
        }
    }
}

enum class SessionChartMetric(val label: String, val unit: String) {
    POWER("Power", "W"),
    CURRENT("Current", "mAh"),
    VOLTAGE("Voltage", "V"),
    PERCENT("Level", "%"),
    TEMP("Temp", "°C")
}

/**
 * Battery Guru-inspired multi-metric session time-series chart with area gradient fill
 * and shaded Screen-On intervals.
 */
@Composable
fun SessionTimeSeriesChart(
    points: List<CompressedSamplePoint>,
    metric: SessionChartMetric,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    if (points.size < 2) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(126.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(tc.cardElevated)
                .border(0.8.dp, tc.cardBorder, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Need at least 2 recorded samples for ${metric.label} graph.",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
        }
        return
    }

    val values = points.map {
        when (metric) {
            SessionChartMetric.POWER -> it.powerW
            SessionChartMetric.CURRENT -> TimeAndFormatUtils.currentMaToMahPerSec(kotlin.math.abs(it.currentMa))
            SessionChartMetric.VOLTAGE -> it.voltageV
            SessionChartMetric.PERCENT -> it.pct.toDouble()
            SessionChartMetric.TEMP -> it.tempC
        }
    }
    val minV = values.minOrNull() ?: 0.0
    val maxV = values.maxOrNull() ?: 1.0
    val minRange = if (metric == SessionChartMetric.CURRENT) 0.0001 else 0.01
    val range = (maxV - minV).let { if (it < minRange) 1.0 else it }
    val lineColor = when (metric) {
        SessionChartMetric.POWER -> tc.power
        SessionChartMetric.CURRENT -> tc.current
        SessionChartMetric.VOLTAGE -> tc.voltage
        SessionChartMetric.PERCENT -> tc.emerald
        SessionChartMetric.TEMP -> tc.temperature
    }
    val totalSec = (points.last().relSec - points.first().relSec).coerceAtLeast(1L).toDouble()

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val fmt = if (metric == SessionChartMetric.CURRENT) "%.3f" else "%.2f"
            Text(
                text = "Min ${String.format(java.util.Locale.US, fmt, minV)} ${metric.unit}  •  Max ${String.format(java.util.Locale.US, fmt, maxV)} ${metric.unit}",
                style = MonoValueSmall,
                color = tc.textMuted
            )
            LegendDot(color = tc.cyan.copy(alpha = 0.45f), label = "Screen-On")
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(162.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(tc.cardElevated.copy(alpha = 0.72f))
                .border(0.8.dp, tc.cardBorder.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                .padding(10.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                // Shaded Screen-On intervals
                for (i in 0 until points.size - 1) {
                    if (points[i].screenOn) {
                        val x1 = ((points[i].relSec - points.first().relSec) / totalSec).toFloat() * w
                        val x2 = ((points[i + 1].relSec - points.first().relSec) / totalSec).toFloat() * w
                        drawRect(
                            color = tc.cyan.copy(alpha = 0.12f),
                            topLeft = Offset(x1, 0f),
                            size = Size((x2 - x1).coerceAtLeast(1f), h)
                        )
                    }
                }

                // Grid lines
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
                    drawLine(
                        color = tc.cardBorder.copy(alpha = if (frac == 0.5f) 0.65f else 0.35f),
                        start = Offset(0f, h * frac),
                        end = Offset(w, h * frac),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                val linePath = Path()
                val fillPath = Path()
                var firstX = 0f
                var lastX = w

                for (i in points.indices) {
                    val x = ((points[i].relSec - points.first().relSec) / totalSec).toFloat() * w
                    val y = h - (((values[i] - minV) / range).toFloat().coerceIn(0f, 1f) * h)
                    if (i == 0) {
                        firstX = x
                        linePath.moveTo(x, y)
                        fillPath.moveTo(x, h)
                        fillPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    lastX = x
                }
                fillPath.lineTo(lastX, h)
                fillPath.lineTo(firstX, h)
                fillPath.close()

                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            lineColor.copy(alpha = 0.28f),
                            lineColor.copy(alpha = 0.02f)
                        ),
                        startY = 0f,
                        endY = h
                    )
                )
                drawPath(
                    path = linePath,
                    color = lineColor,
                    style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("0s", style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
            Text(
                TimeAndFormatUtils.formatDurationSeconds(totalSec.toLong() * 1000L),
                style = MonoValueSmall.copy(fontSize = 10.sp),
                color = tc.textMuted
            )
        }
    }
}

/**
 * Clean donut chart for attribution reconciliation or Wi-Fi vs Mobile split.
 */
@Composable
fun SegmentedDonutChart(
    slices: List<Pair<Color, Double>>,
    centerPrimary: String,
    centerSecondary: String,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val total = slices.sumOf { it.second.coerceAtLeast(0.0) }
    Box(modifier = modifier.size(124.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
            val stroke = 12.dp.toPx()
            val arcSize = Size(size.width - stroke, size.height - stroke)
            val topLeft = Offset(stroke / 2f, stroke / 2f)

            // Subtle track ring
            drawArc(
                color = tc.cardBorder.copy(alpha = 0.55f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(stroke)
            )

            if (total > 0.0) {
                var startAngle = -90f
                slices.forEach { (color, value) ->
                    if (value > 0.0) {
                        val sweep = ((value / total) * 360.0).toFloat()
                        drawArc(
                            color = color,
                            startAngle = startAngle,
                            sweepAngle = (sweep - 3f).coerceAtLeast(1.5f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(stroke, cap = StrokeCap.Round)
                        )
                        startAngle += sweep
                    }
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerPrimary,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = centerSecondary,
                style = MaterialTheme.typography.labelSmall,
                color = tc.textMuted
            )
        }
    }
}

@Composable
fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = LocalTelemetryColors.current.textMuted)
    }
}
