package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.AuthoritativeDayRecord
import com.example.domain.AuthoritativeDayStatus
import com.example.domain.DescriptiveStats
import com.example.domain.DurationDistributionResult
import com.example.domain.LinearTrendResult
import com.example.domain.MovingAveragePoint
import com.example.domain.TimeAndFormatUtils
import com.example.domain.WeekWindowSummary
import com.example.domain.WeekdayAverageEntry
import com.example.domain.WeeklyCalendarUtils
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToLong

fun formatDurationCompactHm(ms: Long?): String {
    if (ms == null) return "—"
    if (ms <= 0L) return "0m"
    val totalMin = (ms / 60_000L)
    val h = totalMin / 60L
    val m = totalMin % 60L
    return when {
        h > 0L && m > 0L -> "${h}h ${m}m"
        h > 0L -> "${h}h"
        totalMin > 0L -> "${m}m"
        else -> "${ms / 1000L}s"
    }
}

fun formatDurationCompactDouble(ms: Double?): String =
    ms?.let { formatDurationCompactHm(it.roundToLong()) } ?: "—"

@Composable
fun WeeklyBadgePill(
    text: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(tint.copy(alpha = 0.14f))
            .border(0.7.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Expandable statistical details drawer showing transparent descriptive & inferential metrics
 * (Mean, Median, Min/Max, Q1/Q3/IQR, Sample SD, CV, 95% CI, and sample reliability) on demand.
 */
@Composable
fun StatisticalDetailsDrawer(
    stats: DescriptiveStats,
    title: String = "Statistical Details",
    modifier: Modifier = Modifier,
    extraNote: String? = null,
    testTagPrefix: String = "stats_drawer"
) {
    val tc = LocalTelemetryColors.current
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tc.cardElevated.copy(alpha = 0.65f))
            .border(0.8.dp, tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .minimumInteractiveComponentSize()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag("${testTagPrefix}_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.Analytics,
                    contentDescription = null,
                    tint = tc.cyan,
                    modifier = Modifier.size(16.dp)
                )
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${stats.reliabilityLabel} · Median ${formatDurationCompactDouble(stats.median)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Collapse statistical details" else "Expand statistical details",
                tint = tc.textMuted,
                modifier = Modifier.size(20.dp)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.5f))
                StatKeyValueRow("Observations (n)", "${stats.sampleCount} eligible days")
                StatKeyValueRow("Arithmetic Mean (x̄)", formatDurationCompactDouble(stats.mean))
                StatKeyValueRow("Median (50th pct)", formatDurationCompactDouble(stats.median))
                StatKeyValueRow(
                    "Min / Max",
                    "${formatDurationCompactDouble(stats.min)} / ${formatDurationCompactDouble(stats.max)}"
                )
                StatKeyValueRow(
                    "Quartiles (Q1 / Q3)",
                    "${formatDurationCompactDouble(stats.q1)} / ${formatDurationCompactDouble(stats.q3)}"
                )
                StatKeyValueRow("Interquartile Range (IQR)", formatDurationCompactDouble(stats.iqr))
                StatKeyValueRow(
                    "Sample Std Dev (s, n−1)",
                    if (stats.isSufficientForVariation) formatDurationCompactDouble(stats.sampleStdDev) else "Insufficient (n < 2)"
                )
                StatKeyValueRow(
                    "Coeff. of Variation (CV)",
                    stats.coefficientOfVariationPct?.let { String.format(Locale.US, "%.1f%%", it) }
                        ?: if (!stats.isSufficientForVariation) "Insufficient (n < 2)" else "N/A (zero mean)"
                )
                val ci = stats.confidenceInterval95
                if (ci != null) {
                    StatKeyValueRow(
                        ci.method.label,
                        "${formatDurationCompactDouble(ci.lower)} – ${formatDurationCompactDouble(ci.upper)}",
                        valueTint = tc.cyan
                    )
                    Text(
                        text = ci.note,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = tc.textMuted
                    )
                } else {
                    StatKeyValueRow("95% Confidence Interval", "Suppressed (needs n ≥ 5)")
                }
                if (!extraNote.isNullOrBlank()) {
                    Text(
                        text = extraNote,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = tc.amber
                    )
                }
            }
        }
    }
}

@Composable
fun StatKeyValueRow(
    label: String,
    value: String,
    valueTint: Color? = null
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MonoValueSmall.copy(fontWeight = FontWeight.SemiBold),
            color = valueTint ?: MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * Interactive 7-day Saturday-to-Friday screen-on bar chart with explicit Y-axis hour ticks,
 * peak highlight, confirmed zero marker, missing-data hatching, and future-day indicators.
 */
@Composable
fun WeeklySevenDayChart(
    days: List<AuthoritativeDayRecord>,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val maxMs = max(
        days.mapNotNull { it.screenOnMs }.maxOrNull() ?: 0L,
        3_600_000L
    )
    val maxHours = ceil(maxMs.toDouble() / 3_600_000.0).toInt().coerceAtLeast(1)
    val ceilingMs = maxHours * 3_600_000.0
    val highestMs = days.filter { it.isEligibleObservation }.mapNotNull { it.screenOnMs }.maxOrNull()
    var selectedIdx by remember(days) {
        mutableIntStateOf(
            days.indexOfFirst { it.isEligibleObservation && it.screenOnMs == highestMs }.takeIf { it >= 0 } ?: 0
        )
    }
    val selectedDay = days.getOrNull(selectedIdx)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Selected day readout header
        if (selectedDay != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(tc.cardElevated.copy(alpha = 0.7f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "${selectedDay.weekdayName} · ${WeeklyCalendarUtils.formatShortDate(selectedDay.localDate)}",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = selectedDay.status.label + if (selectedDay.isPartialCoverage && selectedDay.status == AuthoritativeDayStatus.RECORDED) " (Partial coverage)" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = when (selectedDay.status) {
                            AuthoritativeDayStatus.RECORDED -> tc.cyan
                            AuthoritativeDayStatus.RECOVERED -> tc.amber
                            AuthoritativeDayStatus.INCOMPLETE_TODAY -> tc.amber
                            AuthoritativeDayStatus.CONFIRMED_ZERO -> if (selectedDay.hasRecoveredConflict) tc.amber else tc.emerald
                            AuthoritativeDayStatus.MISSING -> tc.coral
                            AuthoritativeDayStatus.FUTURE -> tc.textMuted
                        }
                    )
                }
                Text(
                    text = when (selectedDay.status) {
                        AuthoritativeDayStatus.FUTURE -> "Future"
                        AuthoritativeDayStatus.MISSING -> "Missing"
                        AuthoritativeDayStatus.CONFIRMED_ZERO -> if (selectedDay.hasRecoveredConflict) "0m (Conflict)" else "0m (Verified)"
                        AuthoritativeDayStatus.RECOVERED -> "${TimeAndFormatUtils.formatDurationSeconds(selectedDay.screenOnMs ?: 0L)} (Rec.)"
                        else -> {
                            val base = TimeAndFormatUtils.formatDurationSeconds(selectedDay.screenOnMs ?: 0L)
                            if (selectedDay.recoveredScreenOnMs > 0L) "$base (+rec.)" else base
                        }
                    },
                    style = MonoValueSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        // Canvas chart with Y-axis hour gridlines
        val onSurfaceColor = MaterialTheme.colorScheme.onSurface
        val labelColorInt = android.graphics.Color.argb(
            180,
            (tc.textMuted.red * 255).toInt(),
            (tc.textMuted.green * 255).toInt(),
            (tc.textMuted.blue * 255).toInt()
        )
        Box(modifier = Modifier.fillMaxWidth().height(168.dp)) {
            Canvas(modifier = Modifier.fillMaxWidth().height(168.dp)) {
                val leftPad = 34.dp.toPx()
                val topPad = 10.dp.toPx()
                val bottomPad = 6.dp.toPx()
                val chartW = (size.width - leftPad - 6.dp.toPx()).coerceAtLeast(1f)
                val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)

                val textPaint = android.graphics.Paint().apply {
                    color = labelColorInt
                    textSize = 9.5.sp.toPx()
                    isAntiAlias = true
                }

                // 3 horizontal reference gridlines (0h, mid, maxHours)
                val ticks = listOf(0, maxHours / 2, maxHours).distinct()
                for (h in ticks) {
                    val y = topPad + chartH - (h.toFloat() / maxHours.toFloat()) * chartH
                    drawLine(
                        color = tc.cardBorder.copy(alpha = 0.45f),
                        start = Offset(leftPad, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    )
                    drawContext.canvas.nativeCanvas.drawText(
                        "${h}h",
                        2.dp.toPx(),
                        y + 3.dp.toPx(),
                        textPaint
                    )
                }

                if (days.isNotEmpty()) {
                    val slotW = chartW / days.size.toFloat()
                    val barW = (slotW * 0.56f).coerceIn(14.dp.toPx(), 32.dp.toPx())
                    days.forEachIndexed { idx, d ->
                        val cx = leftPad + slotW * idx + slotW / 2f
                        val barLeft = cx - barW / 2f
                        val isPeak = d.isEligibleObservation && highestMs != null && highestMs > 0L && d.screenOnMs == highestMs
                        val isSel = idx == selectedIdx

                        when (d.status) {
                            AuthoritativeDayStatus.FUTURE -> {
                                // Empty subtle placeholder outline
                                drawRoundRect(
                                    color = tc.cardBorder.copy(alpha = 0.25f),
                                    topLeft = Offset(barLeft, topPad + chartH - 10.dp.toPx()),
                                    size = Size(barW, 10.dp.toPx()),
                                    cornerRadius = CornerRadius(4.dp.toPx()),
                                    style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f)))
                                )
                            }
                            AuthoritativeDayStatus.MISSING -> {
                                // Missing data marker (never looks like 0 bar)
                                drawRoundRect(
                                    color = tc.coral.copy(alpha = 0.14f),
                                    topLeft = Offset(barLeft, topPad + chartH - 14.dp.toPx()),
                                    size = Size(barW, 14.dp.toPx()),
                                    cornerRadius = CornerRadius(4.dp.toPx())
                                )
                                drawLine(
                                    color = tc.coral.copy(alpha = 0.65f),
                                    start = Offset(barLeft + 3f, topPad + chartH - 3f),
                                    end = Offset(barLeft + barW - 3f, topPad + chartH - 11.dp.toPx()),
                                    strokeWidth = 1.5.dp.toPx()
                                )
                            }
                            AuthoritativeDayStatus.CONFIRMED_ZERO -> {
                                // Confirmed zero pill on baseline (amber ring when conflicting recovered events exist)
                                drawCircle(
                                    color = if (d.hasRecoveredConflict) tc.amber else tc.emerald,
                                    radius = 4.dp.toPx(),
                                    center = Offset(cx, topPad + chartH - 4.dp.toPx())
                                )
                            }
                            else -> {
                                val totalMs = (d.screenOnMs ?: 0L).coerceAtLeast(0L)
                                val recMs = d.recoveredScreenOnMs.coerceIn(0L, totalMs)
                                val measuredMs = (totalMs - recMs).coerceAtLeast(0L)
                                val frac = (totalMs.toDouble() / ceilingMs).toFloat().coerceIn(0.03f, 1f)
                                val barH = (chartH * frac).coerceAtLeast(6.dp.toPx())
                                val barTop = topPad + chartH - barH
                                val barColor = when {
                                    d.status == AuthoritativeDayStatus.RECOVERED -> tc.amber
                                    isPeak -> tc.amber
                                    d.status == AuthoritativeDayStatus.INCOMPLETE_TODAY -> tc.cyan.copy(alpha = 0.65f)
                                    else -> tc.cyan
                                }
                                if (recMs > 0L && totalMs > 0L) {
                                    val recFrac = (recMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                                    val recH = barH * recFrac
                                    val measH = (barH - recH).coerceAtLeast(0f)
                                    if (measH > 0f) {
                                        drawRoundRect(
                                            color = barColor.copy(alpha = if (isSel) 1f else 0.78f),
                                            topLeft = Offset(barLeft, barTop + recH),
                                            size = Size(barW, measH),
                                            cornerRadius = CornerRadius(4.dp.toPx())
                                        )
                                    }
                                    drawRoundRect(
                                        color = tc.amber.copy(alpha = 0.30f),
                                        topLeft = Offset(barLeft, barTop),
                                        size = Size(barW, recH.coerceAtLeast(4.dp.toPx())),
                                        cornerRadius = CornerRadius(4.dp.toPx())
                                    )
                                    var sy = barTop + recH
                                    while (sy >= barTop - barW) {
                                        drawLine(
                                            color = tc.amber.copy(alpha = 0.9f),
                                            start = Offset(barLeft + 1.dp.toPx(), sy.coerceIn(barTop, barTop + recH)),
                                            end = Offset(barLeft + barW - 1.dp.toPx(), (sy - barW * 0.6f).coerceIn(barTop, barTop + recH)),
                                            strokeWidth = 1.6.dp.toPx()
                                        )
                                        sy -= 5.dp.toPx()
                                    }
                                } else {
                                    drawRoundRect(
                                        color = barColor.copy(alpha = if (isSel) 1f else 0.78f),
                                        topLeft = Offset(barLeft, barTop),
                                        size = Size(barW, barH),
                                        cornerRadius = CornerRadius(6.dp.toPx())
                                    )
                                }
                                if (isSel) {
                                    drawRoundRect(
                                        color = onSurfaceColor.copy(alpha = 0.75f),
                                        topLeft = Offset(barLeft, barTop),
                                        size = Size(barW, barH),
                                        cornerRadius = CornerRadius(6.dp.toPx()),
                                        style = Stroke(width = 1.4.dp.toPx())
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Tappable day selector strip aligned beneath bars
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 34.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            days.forEachIndexed { idx, d ->
                val sel = idx == selectedIdx
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (sel) tc.cyan.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { selectedIdx = idx }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = d.weekdayShort,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (sel) tc.cyan else tc.textMuted
                    )
                    Text(
                        text = d.localDate.takeLast(2),
                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                        color = if (sel) MaterialTheme.colorScheme.onSurface else tc.textMuted
                    )
                }
            }
        }

        // Status legend
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ChartLegendSwatch(tc.amber, "Peak")
            ChartLegendSwatch(tc.cyan, "Recorded")
            ChartLegendSwatch(tc.emerald, "Zero")
            ChartLegendSwatch(tc.coral, "Missing")
            ChartLegendSwatch(tc.textMuted, "Future")
        }
    }
}

@Composable
private fun ChartLegendSwatch(color: Color, label: String) {
    val tc = LocalTelemetryColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp), color = tc.textMuted)
    }
}

/**
 * 7-Weekday (Saturday..Friday) historical average comparison bar chart.
 */
@Composable
fun WeekdayAveragesChart(
    entries: List<WeekdayAverageEntry>,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val maxMs = max(entries.mapNotNull { it.stats.mean }.maxOrNull() ?: 0.0, 3_600_000.0)
    val maxHours = ceil(maxMs / 3_600_000.0).toInt().coerceAtLeast(1)
    val ceilingMs = maxHours * 3_600_000.0

    val labelColorInt = android.graphics.Color.argb(
        180,
        (tc.textMuted.red * 255).toInt(),
        (tc.textMuted.green * 255).toInt(),
        (tc.textMuted.blue * 255).toInt()
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(modifier = Modifier.fillMaxWidth().height(150.dp)) {
            val leftPad = 32.dp.toPx()
            val topPad = 10.dp.toPx()
            val bottomPad = 6.dp.toPx()
            val chartW = (size.width - leftPad - 6.dp.toPx()).coerceAtLeast(1f)
            val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val paint = android.graphics.Paint().apply {
                color = labelColorInt
                textSize = 9.5.sp.toPx()
                isAntiAlias = true
            }
            for (h in listOf(0, maxHours / 2, maxHours).distinct()) {
                val y = topPad + chartH - (h.toFloat() / maxHours.toFloat()) * chartH
                drawLine(
                    color = tc.cardBorder.copy(alpha = 0.45f),
                    start = Offset(leftPad, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                )
                drawContext.canvas.nativeCanvas.drawText("${h}h", 2.dp.toPx(), y + 3.dp.toPx(), paint)
            }
            if (entries.isNotEmpty()) {
                val slotW = chartW / entries.size.toFloat()
                val barW = (slotW * 0.56f).coerceIn(14.dp.toPx(), 30.dp.toPx())
                entries.forEachIndexed { idx, e ->
                    val cx = leftPad + slotW * idx + slotW / 2f
                    val mean = e.stats.mean
                    if (mean != null) {
                        val frac = (mean / ceilingMs).toFloat().coerceIn(0.03f, 1f)
                        val barH = (chartH * frac).coerceAtLeast(6.dp.toPx())
                        val col = when {
                            e.isHighestAverage -> tc.amber
                            e.isLowestAverage -> tc.emerald
                            else -> tc.cyan
                        }
                        drawRoundRect(
                            color = col,
                            topLeft = Offset(cx - barW / 2f, topPad + chartH - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(6.dp.toPx())
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 32.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            entries.forEach { e ->
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = e.weekdayShort,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = when {
                            e.isHighestAverage -> tc.amber
                            e.isLowestAverage -> tc.emerald
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Text(
                        text = "n=${e.stats.sampleCount}",
                        style = MonoValueSmall.copy(fontSize = 9.sp),
                        color = tc.textMuted
                    )
                }
            }
        }
    }
}

/**
 * Reusable 12 mutually exclusive 2-hour duration band list shared by Section 5.4 (independent)
 * and Section 6.3 (Total Usage period).
 */
@Composable
fun DurationDistributionBandList(
    distribution: DurationDistributionResult,
    showAverageColumn: Boolean = true,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val maxPct = max(distribution.bands.maxOfOrNull { it.percentageOfEligible } ?: 0.0, 1.0)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (distribution.invalidOver24hDates.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(tc.coral.copy(alpha = 0.14f))
                    .border(0.8.dp, tc.coral.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = tc.coral, modifier = Modifier.size(16.dp))
                Text(
                    text = "${distribution.invalidOver24hDates.size} date(s) exceeded 24h and were flagged for validation instead of forced into 22–24h.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.coral
                )
            }
        }

        // Table header
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Duration Band", style = MaterialTheme.typography.labelSmall, color = tc.textMuted, modifier = Modifier.weight(1.45f))
            Text("Days", style = MaterialTheme.typography.labelSmall, color = tc.textMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
            if (showAverageColumn) {
                Text("Avg", style = MaterialTheme.typography.labelSmall, color = tc.textMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.85f))
            }
            Text("Share", style = MaterialTheme.typography.labelSmall, color = tc.textMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.5f))

        distribution.bands.forEach { band ->
            val barFrac = (band.percentageOfEligible / maxPct).toFloat().coerceIn(0f, 1f)
            val isDominant = band.dayCount > 0 && band.percentageOfEligible >= maxPct - 0.01
            val accent = if (isDominant) tc.amber else tc.cyan
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = band.label,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (band.dayCount > 0) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = if (band.dayCount > 0) MaterialTheme.colorScheme.onSurface else tc.textMuted,
                        modifier = Modifier.weight(1.45f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${band.dayCount}",
                        style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (band.dayCount > 0) accent else tc.textMuted,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.55f)
                    )
                    if (showAverageColumn) {
                        Text(
                            text = if (band.dayCount > 0) formatDurationCompactHm(band.averageDurationMs) else "0h",
                            style = MonoValueSmall,
                            color = if (band.dayCount > 0) MaterialTheme.colorScheme.onSurface else tc.textMuted,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.85f)
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%.1f%%", band.percentageOfEligible),
                        style = MonoValueSmall,
                        color = if (band.dayCount > 0) MaterialTheme.colorScheme.onSurface else tc.textMuted,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.75f)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(tc.cardBorder.copy(alpha = 0.35f))
                ) {
                    if (band.dayCount > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(barFrac.coerceAtLeast(0.02f))
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(accent)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Section 6.5 — Daily Usage Calendar visualization distinguishing usage intensity,
 * confirmed zero, missing data, and future dates.
 */
@Composable
fun DailyUsageCalendarGrid(
    days: List<AuthoritativeDayRecord>,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    if (days.isEmpty()) return
    // Cap rendered calendar grid to most recent 63 days (9 Sat–Fri rows) for snappy rendering
    val displayDays = if (days.size > 63) days.takeLast(63) else days
    val maxMs = max(displayDays.mapNotNull { it.screenOnMs }.maxOrNull() ?: 1L, 1L)
    var selectedDay by remember(displayDays) { mutableStateOf(displayDays.lastOrNull { it.isEligibleObservation }) }

    // Pad leading empty slots so column 0 is always Saturday .. column 6 is always Friday
    val leadingBlanks = displayDays.first().weekdayIndexSatToFri
    val cells: List<AuthoritativeDayRecord?> = List(leadingBlanks) { null } + displayDays
    val rows = cells.chunked(7)

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (days.size > 63) {
            Text(
                text = "Showing most recent 63 days in calendar grid (full range used in all totals above).",
                style = MaterialTheme.typography.labelSmall,
                color = tc.textMuted
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WeeklyCalendarUtils.WEEKDAY_SHORTS_SAT_TO_FRI.forEach { wd ->
                Text(
                    text = wd,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = tc.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        rows.forEach { weekRow ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (col in 0 until 7) {
                    val d = weekRow.getOrNull(col)
                    if (d == null) {
                        Spacer(modifier = Modifier.weight(1f).height(34.dp))
                    } else {
                        val isSel = selectedDay?.localDate == d.localDate
                        val cellBg = when (d.status) {
                            AuthoritativeDayStatus.FUTURE -> Color.Transparent
                            AuthoritativeDayStatus.MISSING -> tc.coral.copy(alpha = 0.12f)
                            AuthoritativeDayStatus.RECOVERED -> tc.amber.copy(alpha = 0.24f)
                            AuthoritativeDayStatus.CONFIRMED_ZERO -> if (d.hasRecoveredConflict) tc.amber.copy(alpha = 0.18f) else tc.emerald.copy(alpha = 0.16f)
                            else -> {
                                val intensity = ((d.screenOnMs ?: 0L).toFloat() / maxMs.toFloat()).coerceIn(0.15f, 1f)
                                tc.cyan.copy(alpha = 0.14f + intensity * 0.62f)
                            }
                        }
                        val borderCol = when {
                            isSel -> tc.amber
                            d.status == AuthoritativeDayStatus.RECOVERED || d.hasRecoveredConflict -> tc.amber.copy(alpha = 0.65f)
                            d.status == AuthoritativeDayStatus.MISSING -> tc.coral.copy(alpha = 0.45f)
                            d.status == AuthoritativeDayStatus.FUTURE -> tc.cardBorder.copy(alpha = 0.35f)
                            else -> tc.cardBorder.copy(alpha = 0.5f)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(cellBg)
                                .border(if (isSel) 1.3.dp else 0.7.dp, borderCol, RoundedCornerShape(8.dp))
                                .clickable { selectedDay = d },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = d.localDate.takeLast(2),
                                    style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                    color = if (d.status == AuthoritativeDayStatus.FUTURE) tc.textMuted.copy(alpha = 0.5f) else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = when (d.status) {
                                        AuthoritativeDayStatus.FUTURE -> "·"
                                        AuthoritativeDayStatus.MISSING -> "?"
                                        AuthoritativeDayStatus.CONFIRMED_ZERO -> if (d.hasRecoveredConflict) "0!" else "0"
                                        AuthoritativeDayStatus.RECOVERED -> "${((d.screenOnMs ?: 0L) / 3_600_000L)}h*"
                                        else -> "${((d.screenOnMs ?: 0L) / 3_600_000L)}h"
                                    },
                                    style = MonoValueSmall.copy(fontSize = 8.sp),
                                    color = when (d.status) {
                                        AuthoritativeDayStatus.MISSING -> tc.coral
                                        AuthoritativeDayStatus.RECOVERED -> tc.amber
                                        AuthoritativeDayStatus.CONFIRMED_ZERO -> if (d.hasRecoveredConflict) tc.amber else tc.emerald
                                        else -> tc.textMuted
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        selectedDay?.let { d ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(tc.cardElevated.copy(alpha = 0.7f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${d.weekdayName}, ${d.localDate} (${d.status.label})",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (d.status == AuthoritativeDayStatus.RECOVERED || d.hasRecoveredConflict) tc.amber else tc.textMuted
                )
                Text(
                    text = when (d.status) {
                        AuthoritativeDayStatus.MISSING -> "Missing data"
                        AuthoritativeDayStatus.FUTURE -> "Future date"
                        AuthoritativeDayStatus.CONFIRMED_ZERO -> if (d.hasRecoveredConflict) "0m (Conflict)" else "0m (Confirmed)"
                        AuthoritativeDayStatus.RECOVERED -> "${TimeAndFormatUtils.formatDurationSeconds(d.screenOnMs ?: 0L)} (Rec.)"
                        else -> TimeAndFormatUtils.formatDurationSeconds(d.screenOnMs ?: 0L)
                    },
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ChartLegendSwatch(tc.cyan.copy(alpha = 0.75f), "Higher")
            ChartLegendSwatch(tc.cyan.copy(alpha = 0.25f), "Lower")
            ChartLegendSwatch(tc.emerald, "Zero")
            ChartLegendSwatch(tc.coral, "Missing")
            ChartLegendSwatch(tc.textMuted, "Future")
        }
    }
}

/**
 * Multiweek average-daily-usage Canvas chart with optional 4w/8w/12w Moving Average overlays
 * and OLS Linear Regression trendline.
 */
@Composable
fun MultiweekTrendChart(
    points: List<MovingAveragePoint>,
    linearTrend: LinearTrendResult,
    showMa4: Boolean,
    showMa8: Boolean,
    showMa12: Boolean,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    if (points.isEmpty()) return
    val maxVal = max(
        points.flatMap { listOfNotNull(it.actualAvgDailyMs, it.ma4Ms, it.ma8Ms, it.ma12Ms) }.maxOrNull() ?: 0.0,
        3_600_000.0
    )
    val maxHours = ceil(maxVal / 3_600_000.0).toInt().coerceAtLeast(1)
    val ceilingMs = maxHours * 3_600_000.0

    val labelColorInt = android.graphics.Color.argb(
        180,
        (tc.textMuted.red * 255).toInt(),
        (tc.textMuted.green * 255).toInt(),
        (tc.textMuted.blue * 255).toInt()
    )

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Canvas(modifier = Modifier.fillMaxWidth().height(175.dp)) {
            val leftPad = 34.dp.toPx()
            val topPad = 10.dp.toPx()
            val bottomPad = 18.dp.toPx()
            val chartW = (size.width - leftPad - 6.dp.toPx()).coerceAtLeast(1f)
            val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val paint = android.graphics.Paint().apply {
                color = labelColorInt
                textSize = 9.sp.toPx()
                isAntiAlias = true
            }

            for (h in listOf(0, maxHours / 2, maxHours).distinct()) {
                val y = topPad + chartH - (h.toFloat() / maxHours.toFloat()) * chartH
                drawLine(
                    color = tc.cardBorder.copy(alpha = 0.45f),
                    start = Offset(leftPad, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                )
                drawContext.canvas.nativeCanvas.drawText("${h}h", 2.dp.toPx(), y + 3.dp.toPx(), paint)
            }

            val n = points.size
            val slotW = chartW / n.toFloat()
            val barW = (slotW * 0.52f).coerceIn(6.dp.toPx(), 24.dp.toPx())

            fun yFor(ms: Double): Float {
                val frac = (ms / ceilingMs).toFloat().coerceIn(0f, 1f)
                return topPad + chartH - frac * chartH
            }

            points.forEachIndexed { idx, p ->
                val cx = leftPad + slotW * idx + slotW / 2f
                p.actualAvgDailyMs?.let { avg ->
                    val y = yFor(avg)
                    val barH = (topPad + chartH - y).coerceAtLeast(4.dp.toPx())
                    val col = if (p.isCompleteWeek) tc.cyan.copy(alpha = 0.72f) else tc.amber.copy(alpha = 0.55f)
                    drawRoundRect(
                        color = col,
                        topLeft = Offset(cx - barW / 2f, topPad + chartH - barH),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(4.dp.toPx())
                    )
                }
                // Sparse X-axis labels
                val step = max(1, n / 4)
                if (idx == 0 || idx == n - 1 || idx % step == 0) {
                    val shortLbl = WeeklyCalendarUtils.formatShortDate(p.weekStartDate)
                    drawContext.canvas.nativeCanvas.drawText(shortLbl, (cx - 14.dp.toPx()).coerceAtLeast(leftPad), size.height - 3.dp.toPx(), paint)
                }
            }

            fun drawOverlayLine(color: Color, selector: (MovingAveragePoint) -> Double?) {
                val path = Path()
                var started = false
                points.forEachIndexed { idx, p ->
                    val v = selector(p)
                    if (v != null) {
                        val cx = leftPad + slotW * idx + slotW / 2f
                        val y = yFor(v)
                        if (!started) {
                            path.moveTo(cx, y)
                            started = true
                        } else {
                            path.lineTo(cx, y)
                        }
                    }
                }
                if (started) {
                    drawPath(path, color = color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                }
            }

            if (showMa4) drawOverlayLine(tc.emerald) { it.ma4Ms }
            if (showMa8) drawOverlayLine(tc.mobile) { it.ma8Ms }
            if (showMa12) drawOverlayLine(tc.coral) { it.ma12Ms }

            // Linear regression line when sufficient (>= 6 complete weeks)
            if (linearTrend.slopePerWeek != null && linearTrend.intercept != null && n >= 2) {
                val yStart = yFor((linearTrend.intercept).coerceAtLeast(0.0))
                val yEnd = yFor((linearTrend.intercept + linearTrend.slopePerWeek * (n - 1)).coerceAtLeast(0.0))
                drawLine(
                    color = tc.amber,
                    start = Offset(leftPad + slotW / 2f, yStart),
                    end = Offset(leftPad + slotW * (n - 1) + slotW / 2f, yEnd),
                    strokeWidth = 1.8.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            ChartLegendSwatch(tc.cyan, "Complete wk")
            ChartLegendSwatch(tc.amber, "Incomplete / Trend")
            if (showMa4) ChartLegendSwatch(tc.emerald, "4w MA")
            if (showMa8) ChartLegendSwatch(tc.mobile, "8w MA")
            if (showMa12) ChartLegendSwatch(tc.coral, "12w MA")
        }
    }
}

@Composable
fun HistoricalWeekPickerDialog(
    title: String,
    weeks: List<WeekWindowSummary>,
    selectedWeekStart: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (weeks.isEmpty()) {
                Text("No historical weeks recorded yet.", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(weeks, key = { it.weekStartDate }) { w ->
                        val isSel = w.weekStartDate == selectedWeekStart
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSel) tc.cyan.copy(alpha = 0.16f) else tc.cardElevated)
                                .border(0.8.dp, if (isSel) tc.cyan else tc.cardBorder, RoundedCornerShape(12.dp))
                                .clickable {
                                    onSelect(w.weekStartDate)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = w.label + if (w.isCurrentWeek) " (Current)" else "",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isSel) tc.cyan else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (w.isCompleteWeek) "Complete · 7/7 days" else "Incomplete · ${w.eligibleDaysCount}/${w.occurredDaysCount} days",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (w.isCompleteWeek) tc.emerald else tc.amber
                                )
                            }
                            Text(
                                text = formatDurationCompactHm(w.totalScreenOnMs),
                                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun WeeklyCustomRangeDialog(
    title: String,
    initialStart: String,
    initialEnd: String,
    onApply: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    var startInput by remember { mutableStateOf(initialStart) }
    var endInput by remember { mutableStateOf(initialEnd) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Enter local calendar dates in YYYY-MM-DD format.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
                OutlinedTextField(
                    value = startInput,
                    onValueChange = { startInput = it },
                    label = { Text("Start Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = endInput,
                    onValueChange = { endInput = it },
                    label = { Text("End Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onApply(startInput.trim(), endInput.trim())
                onDismiss()
            }) {
                Text("Apply", color = tc.cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
