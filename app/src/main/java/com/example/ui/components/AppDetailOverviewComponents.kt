package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.AppDetailedInsightsBundle
import com.example.domain.AppRecentDayPoint
import com.example.domain.AppWeekdayAverageResult
import com.example.domain.DistributionHistoryFilter
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.domain.fromDistributionFilter
import com.example.domain.toDistributionFilterAndRange
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.AppPackageMetadata
import java.util.Locale
import kotlin.math.max

@Composable
private fun VisualizationModeToggleRow(
    combinedSelected: Boolean,
    scaleLabel: String,
    testTagPrefix: String,
    onSelectCombined: (Boolean) -> Unit
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(tc.cardElevated)
                .border(0.8.dp, tc.cardBorder, RoundedCornerShape(10.dp))
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            listOf(true to "Combined", false to "App Only").forEach { (isComb, label) ->
                val active = combinedSelected == isComb
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) tc.cyan.copy(alpha = 0.22f) else Color.Transparent)
                        .clickable { onSelectCombined(isComb) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("${testTagPrefix}_${if (isComb) "combined" else "app_only"}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (active) tc.cyan else tc.textMuted
                    )
                }
            }
        }
        Text(
            text = scaleLabel,
            style = MonoValueSmall.copy(fontSize = 10.sp),
            color = tc.textMuted
        )
    }
}

@Composable
fun AppWeekdayAverageCard(
    result: AppWeekdayAverageResult,
    selectedFilter: DistributionHistoryFilter,
    customStart: String,
    customEnd: String,
    onSelectFilter: (DistributionHistoryFilter) -> Unit,
    onApplyCustomRange: (String, String) -> Unit,
    modifier: Modifier = Modifier,
    showFilterChips: Boolean = true,
    hasSelectedApp: Boolean = true,
    selectedAppName: String? = null,
    stateKey: String = "app",
    onRequestAppPicker: (() -> Unit)? = null,
    timeFilterState: TimeFilterState? = null,
    onTimeFilterStateChange: ((TimeFilterState) -> Unit)? = null,
    earliestDate: String? = null
) {
    val tc = LocalTelemetryColors.current
    var showCustomDialog by remember { mutableStateOf(false) }
    var combinedMode by rememberSaveable(stateKey) { mutableStateOf(true) }

    val hasDeviceContext = result.entries.any { (it.deviceAverageMs ?: 0L) > 0L }
    val showCombined = hasSelectedApp && combinedMode && hasDeviceContext
    val showAllDevice = !hasSelectedApp
    val showToggle = hasDeviceContext && (hasSelectedApp || onRequestAppPicker != null)

    val maxScaleMs = when {
        showCombined || showAllDevice -> max(
            result.entries.mapNotNull { it.deviceAverageMs ?: it.averageMs }.maxOrNull() ?: 0L,
            1L
        )
        else -> max(result.entries.mapNotNull { it.averageMs }.maxOrNull() ?: 0L, 1L)
    }

    TelemetryCard(
        contentPadding = PaddingValues(16.dp),
        modifier = modifier.testTag("app_detail_weekday_average_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Average usage by weekday",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (!selectedAppName.isNullOrBlank()) {
                    Text(
                        text = if (showCombined) "Highlighting $selectedAppName inside total device time"
                        else "Showing $selectedAppName weekday averages",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            QualityTag(
                text = "${result.totalDatesEvaluated}d",
                accent = tc.cyan
            )
        }

        if (showFilterChips) {
            Spacer(Modifier.height(8.dp))
            StandardTimeFilterBar(
                state = timeFilterState ?: TimeFilterState.fromDistributionFilter(selectedFilter, customStart, customEnd),
                onStateChange = { newState ->
                    if (onTimeFilterStateChange != null) {
                        onTimeFilterStateChange(newState)
                    } else {
                        val (mapped, s, e) = newState.toDistributionFilterAndRange(earliestDate = earliestDate)
                        if (mapped == DistributionHistoryFilter.CUSTOM) {
                            onApplyCustomRange(s, e)
                        } else {
                            onSelectFilter(mapped)
                        }
                    }
                },
                earliestDate = earliestDate,
                testTagPrefix = "app_wd_filter",
                showNavigator = false
            )
        }

        if (showToggle) {
            Spacer(Modifier.height(8.dp))
            VisualizationModeToggleRow(
                combinedSelected = if (hasSelectedApp) combinedMode else true,
                scaleLabel = when {
                    showCombined -> "Scale: Device peak"
                    showAllDevice -> "All Apps • Tap App Only to isolate"
                    else -> "Scale: App peak"
                },
                testTagPrefix = "${stateKey}_wd_mode",
                onSelectCombined = { wantCombined ->
                    if (!hasSelectedApp && !wantCombined) {
                        onRequestAppPicker?.invoke()
                    } else {
                        combinedMode = wantCombined
                    }
                }
            )
        }

        if (showCombined) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(color = tc.cyan, label = "This App")
                LegendDot(color = tc.textMuted.copy(alpha = 0.55f), label = "Other Apps")
                LegendDot(color = tc.amber, label = "App Peak")
            }
        }

        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            result.entries.forEach { entry ->
                val appAvgMs = entry.averageMs
                val devAvgMs = entry.deviceAverageMs ?: appAvgMs
                val barColorTrack = tc.cardBorder.copy(alpha = 0.35f)
                val otherColor = tc.textMuted.copy(alpha = 0.48f)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("app_wd_row_${entry.weekdayShort.lowercase()}"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        ) {
                            Text(
                                text = entry.weekdayName,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "(${entry.occurrenceCount}d)",
                                style = MonoValueSmall.copy(fontSize = 10.sp),
                                color = tc.textMuted
                            )
                        }

                        if (showCombined) {
                            val appStr = if (appAvgMs == null) "—" else formatWeekdayAvgDuration(appAvgMs)
                            val devStr = if (devAvgMs == null) "—" else formatWeekdayAvgDuration(devAvgMs)
                            val sharePct = if (appAvgMs != null && devAvgMs != null && devAvgMs > 0L) {
                                String.format(Locale.US, " (%.0f%%)", (appAvgMs * 100.0 / devAvgMs).coerceIn(0.0, 100.0))
                            } else ""
                            Text(
                                text = buildAnnotatedString {
                                    withStyle(
                                        SpanStyle(
                                            color = when {
                                                appAvgMs == null || appAvgMs == 0L -> tc.textMuted
                                                entry.isHighestAverage -> tc.amber
                                                else -> tc.cyan
                                            },
                                            fontWeight = FontWeight.Bold
                                        )
                                    ) {
                                        append(appStr)
                                    }
                                    withStyle(
                                        SpanStyle(
                                            color = tc.textMuted,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 11.5.sp
                                        )
                                    ) {
                                        append(" / $devStr$sharePct")
                                    }
                                },
                                style = MonoValueSmall.copy(fontSize = 13.sp),
                                maxLines = 1,
                                softWrap = false
                            )
                        } else {
                            val displayMs = if (showAllDevice) devAvgMs else appAvgMs
                            val isPeak = if (showAllDevice) entry.isHighestDeviceAverage else entry.isHighestAverage
                            val valueLabel = if (displayMs == null) "—" else formatWeekdayAvgDuration(displayMs)
                            Text(
                                text = valueLabel,
                                style = MonoValueSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                                color = when {
                                    displayMs == null || displayMs == 0L -> tc.textMuted
                                    isPeak -> tc.cyan
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Horizontal bar (always remains horizontal)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                    ) {
                        val corner = CornerRadius(size.height / 2f, size.height / 2f)
                        drawRoundRect(
                            color = barColorTrack,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = corner
                        )
                        if (showCombined) {
                            val devVal = devAvgMs ?: 0L
                            val appVal = (appAvgMs ?: 0L).coerceAtMost(devVal)
                            if (devVal > 0L) {
                                val devW = (devVal.toDouble() / maxScaleMs.toDouble()).toFloat()
                                    .coerceIn(0.03f, 1f) * size.width
                                drawRoundRect(
                                    color = otherColor,
                                    topLeft = Offset.Zero,
                                    size = Size(devW, size.height),
                                    cornerRadius = corner
                                )
                                if (appVal > 0L) {
                                    val appW = ((appVal.toDouble() / maxScaleMs.toDouble()).toFloat() * size.width)
                                        .coerceIn(4.dp.toPx(), devW)
                                    drawRoundRect(
                                        color = if (entry.isHighestAverage) tc.amber else tc.cyan,
                                        topLeft = Offset.Zero,
                                        size = Size(appW, size.height),
                                        cornerRadius = corner
                                    )
                                }
                            }
                        } else {
                            val targetMs = if (showAllDevice) devAvgMs else appAvgMs
                            if (targetMs != null && targetMs > 0L) {
                                val frac = (targetMs.toDouble() / maxScaleMs.toDouble()).toFloat().coerceIn(0.03f, 1f)
                                drawRoundRect(
                                    color = tc.cyan,
                                    topLeft = Offset.Zero,
                                    size = Size(frac * size.width, size.height),
                                    cornerRadius = corner
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = "Each bar represents the average usage of that weekday across all matching dates (${result.startDate} → ${result.endDate}).",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }

    if (showCustomDialog) {
        WeeklyCustomRangeDialog(
            title = "Weekday Average Custom Range",
            initialStart = customStart.ifBlank { result.startDate },
            initialEnd = customEnd.ifBlank { result.endDate },
            onApply = onApplyCustomRange,
            onDismiss = { showCustomDialog = false }
        )
    }
}

private fun formatWeekdayAvgDuration(ms: Long): String {
    if (ms <= 0L) return "0m"
    val totalSec = ms / 1000L
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return when {
        hours > 0L -> String.format(Locale.US, "%dh %02dm", hours, mins)
        mins > 0L -> "${mins}m"
        else -> "${secs}s"
    }
}

@Composable
fun AppRecent14DayTrendCard(
    bundle: AppDetailedInsightsBundle,
    modifier: Modifier = Modifier
) {
    Recent14DayTrendCard(
        points = bundle.recent14DayPoints,
        recent7DayAvgMs = bundle.recent7DayAvgMs,
        recent7DayDeltaPct = bundle.recent7DayDeltaPct,
        stateKey = bundle.packageName,
        hasSelectedApp = true,
        selectedAppName = null,
        onRequestAppPicker = null,
        modifier = modifier
    )
}

@Composable
fun Recent14DayTrendCard(
    points: List<AppRecentDayPoint>,
    recent7DayAvgMs: Long?,
    recent7DayDeltaPct: Int?,
    stateKey: String,
    hasSelectedApp: Boolean,
    selectedAppName: String? = null,
    onRequestAppPicker: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    var selectedDayIdx by rememberSaveable(stateKey) { mutableStateOf<Int?>(null) }
    var combinedMode by rememberSaveable(stateKey) { mutableStateOf(true) }

    val hasDeviceContext = points.any { it.deviceScreenOnMs > 0L }
    val showCombined = hasSelectedApp && combinedMode && hasDeviceContext
    val showToggle = hasDeviceContext && (hasSelectedApp || onRequestAppPicker != null)

    val deltaText = recent7DayDeltaPct?.let { d ->
        val sign = if (d >= 0) "+" else ""
        "$sign$d% vs prior 7d"
    } ?: "Steady"
    val deltaAccent = when {
        (recent7DayDeltaPct ?: 0) >= 25 -> tc.coral
        (recent7DayDeltaPct ?: 0) <= -15 -> tc.emerald
        else -> tc.cyan
    }

    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = modifier.testTag("app_detail_14d_trend_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("14-Day Screen Time Trend", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = buildString {
                        if (!selectedAppName.isNullOrBlank()) {
                            append(selectedAppName)
                            append(" • ")
                        }
                        append(
                            recent7DayAvgMs?.let {
                                "7-day avg ${TimeAndFormatUtils.formatDurationSeconds(it)}/active day"
                            } ?: "Daily foreground timeline across the past 14 days"
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            QualityTag(text = deltaText, accent = deltaAccent)
        }

        if (showToggle) {
            Spacer(Modifier.height(8.dp))
            VisualizationModeToggleRow(
                combinedSelected = if (hasSelectedApp) combinedMode else true,
                scaleLabel = when {
                    showCombined -> "Scale: Device peak"
                    !hasSelectedApp -> "All Apps • Tap App Only to isolate"
                    else -> "Scale: App peak"
                },
                testTagPrefix = "${stateKey}_14d_mode",
                onSelectCombined = { wantCombined ->
                    if (!hasSelectedApp && !wantCombined) {
                        onRequestAppPicker?.invoke()
                    } else {
                        combinedMode = wantCombined
                    }
                }
            )
        }

        if (points.isEmpty() || points.none { maxOf(it.foregroundMs, it.deviceScreenOnMs) > 0L } || (!showCombined && points.none { it.foregroundMs > 0L })) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "No screen time activity recorded in the last 14 days.",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
            return@TelemetryCard
        }

        Spacer(Modifier.height(10.dp))
        if (showCombined) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(color = tc.cyan, label = "This App")
                LegendDot(color = tc.textMuted.copy(alpha = 0.55f), label = "Other Apps")
                LegendDot(color = tc.amber, label = "App Peak")
            }
        }

        val appMaxMs = points.maxOf { it.foregroundMs }.coerceAtLeast(1L)
        val devMaxMs = points.maxOf { maxOf(it.deviceScreenOnMs, it.foregroundMs) }.coerceAtLeast(1L)
        val peakAppIdx = points.indices.maxByOrNull { points[it].foregroundMs }?.takeIf { points[it].foregroundMs > 0L }

        Box(modifier = Modifier.fillMaxWidth().height(112.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val count = points.size
                val gap = 4.dp.toPx()
                val barW = (size.width - gap * (count - 1)) / count
                val topPad = 8.dp.toPx()
                val chartH = size.height - topPad - 2.dp.toPx()
                val corner = CornerRadius(3.dp.toPx(), 3.dp.toPx())

                for (i in 0 until count) {
                    val pt = points[i]
                    val x = i * (barW + gap)
                    val isPeakApp = peakAppIdx == i
                    val isSel = selectedDayIdx == i

                    if (showCombined) {
                        // Full-height neutral unused track (matches vertical Combined chart spec)
                        drawRoundRect(
                            color = tc.cardBorder.copy(alpha = 0.22f),
                            topLeft = Offset(x, topPad),
                            size = Size(barW, chartH),
                            cornerRadius = corner
                        )
                        val devMs = maxOf(pt.deviceScreenOnMs, pt.foregroundMs)
                        val appMs = pt.foregroundMs
                        if (devMs > 0L) {
                            val devH = maxOf(3.dp.toPx(), (devMs.toDouble() / devMaxMs.toDouble()).toFloat().coerceIn(0f, 1f) * chartH)
                            val devTopY = topPad + chartH - devH
                            val appH = if (appMs > 0L) {
                                maxOf(2.5.dp.toPx(), (appMs.toDouble() / devMaxMs.toDouble()).toFloat().coerceIn(0f, 1f) * chartH)
                                    .coerceAtMost(devH)
                            } else 0f
                            val otherH = (devH - appH).coerceAtLeast(0f)

                            if (otherH > 0f) {
                                drawRoundRect(
                                    color = tc.textMuted.copy(alpha = 0.48f),
                                    topLeft = Offset(x, devTopY),
                                    size = Size(barW, otherH),
                                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                                )
                            }
                            if (appH > 0f) {
                                drawRoundRect(
                                    color = tc.cyan,
                                    topLeft = Offset(x, topPad + chartH - appH),
                                    size = Size(barW, appH),
                                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                                )
                            }
                        }
                        if (isSel || isPeakApp) {
                            val ringCol = if (isSel) tc.emerald else tc.amber
                            drawRoundRect(
                                color = ringCol,
                                topLeft = Offset(x, topPad),
                                size = Size(barW, chartH),
                                cornerRadius = corner,
                                style = Stroke(width = if (isSel) 1.5.dp.toPx() else 1.dp.toPx())
                            )
                            drawCircle(
                                color = ringCol,
                                radius = 2.2.dp.toPx(),
                                center = Offset(x + barW / 2f, topPad - 4.dp.toPx())
                            )
                        }
                    } else {
                        val v = pt.foregroundMs
                        val ratio = (v.toDouble() / appMaxMs.toDouble()).toFloat().coerceIn(0f, 1f)
                        val barH = maxOf(if (v > 0L) 4.dp.toPx() else 2.dp.toPx(), ratio * chartH)
                        val y = topPad + chartH - barH
                        val col = when {
                            isSel -> tc.emerald
                            v == appMaxMs && v > 0L -> tc.amber
                            v > 0L -> tc.cyan.copy(alpha = 0.50f + 0.50f * ratio)
                            else -> tc.cardBorder.copy(alpha = 0.35f)
                        }
                        drawRoundRect(
                            color = col,
                            topLeft = Offset(x, y),
                            size = Size(barW, barH),
                            cornerRadius = corner
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxSize()) {
                points.forEachIndexed { idx, _ ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clickable { selectedDayIdx = if (selectedDayIdx == idx) null else idx }
                            .testTag("${stateKey}_14d_bar_$idx")
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(points.first().localDate, style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
            Text(points.last().localDate, style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
        }
        val inspectIdx = selectedDayIdx ?: peakAppIdx
        if (inspectIdx != null && inspectIdx in points.indices) {
            val pt = points[inspectIdx]
            Spacer(Modifier.height(8.dp))
            if (showCombined) {
                val devMs = maxOf(pt.deviceScreenOnMs, pt.foregroundMs)
                val otherMs = (devMs - pt.foregroundMs).coerceAtLeast(0L)
                val sharePct = TwentyFourHourAnalyticsEngine.computePercentageShare(pt.foregroundMs.toDouble(), devMs.toDouble())
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(tc.cardElevated)
                        .border(0.8.dp, tc.cardBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("${stateKey}_14d_inspect_card"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${pt.localDate} (${pt.dayShort})" +
                                if (peakAppIdx == inspectIdx) " • App Peak" else "",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selectedDayIdx == inspectIdx) tc.emerald else tc.amber
                        )
                        Text(
                            text = sharePct?.let {
                                String.format(Locale.US, "%.1f%% of device day", it)
                            } ?: "0% of device day",
                            style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = tc.cyan
                        )
                    }
                    UsageMultiRowPipeBox(
                        rows = listOf(
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Timelapse,
                                    contentDescription = "Selected app screen time",
                                    primaryText = TimeAndFormatUtils.formatDurationSeconds(pt.foregroundMs),
                                    secondaryText = "this app",
                                    accent = tc.cyan,
                                    highlighted = pt.foregroundMs > 0L
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.Insights,
                                    contentDescription = "Other apps screen time",
                                    primaryText = TimeAndFormatUtils.formatDurationSeconds(otherMs),
                                    secondaryText = "other apps",
                                    accent = tc.textMuted
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.Schedule,
                                    contentDescription = "Total device screen time",
                                    primaryText = TimeAndFormatUtils.formatDurationSeconds(devMs),
                                    secondaryText = "device total",
                                    accent = tc.emerald
                                )
                            )
                        )
                    )
                    val extraMetrics = buildList {
                        pt.attributedMah?.takeIf { it > 0.0 }?.let { add(TimeAndFormatUtils.formatMah(it)) }
                        pt.networkBytes?.takeIf { it > 0L }?.let { add(TimeAndFormatUtils.formatBytes(it)) }
                    }
                    if (extraMetrics.isNotEmpty()) {
                        Text(
                            text = "App metrics: ${extraMetrics.joinToString(" • ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.textMuted
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(tc.cardElevated)
                        .border(0.8.dp, tc.cardBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${pt.localDate} (${pt.dayShort})",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selectedDayIdx == inspectIdx) tc.emerald else tc.amber
                    )
                    Text(
                        text = buildList {
                            add(TimeAndFormatUtils.formatDurationSeconds(pt.foregroundMs))
                            pt.attributedMah?.takeIf { it > 0.0 }?.let { add(TimeAndFormatUtils.formatMah(it)) }
                            pt.networkBytes?.takeIf { it > 0L }?.let { add(TimeAndFormatUtils.formatBytes(it)) }
                        }.joinToString(" • "),
                        style = MonoValueSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun AppDurationBandsCard(
    bundle: AppDetailedInsightsBundle,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val bands = bundle.appDurationBands1h
    val maxPct = max(bands.maxOfOrNull { it.percentageOfEligible } ?: 0.0, 1.0)

    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = modifier.testTag("app_detail_duration_bands_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Twelve Daily Duration Categories (1h–12h)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "1-hour increments across ${bundle.activeDaysCount} active day(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            QualityTag(text = "1h steps", accent = tc.cyan)
        }
        Spacer(Modifier.height(10.dp))

        if (bands.isEmpty() || bundle.activeDaysCount == 0) {
            EmptyTelemetryState(
                icon = Icons.Filled.BarChart,
                title = "No Daily Duration Categories Yet",
                subtitle = "Daily 1-hour usage bands populate once this app records foreground activity."
            )
            return@TelemetryCard
        }

        if (bundle.appOver12hDaysCount > 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(tc.amber.copy(alpha = 0.14f))
                    .border(0.8.dp, tc.amber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = tc.amber, modifier = Modifier.size(16.dp))
                Text(
                    text = "${bundle.appOver12hDaysCount} active day(s) exceeded 12 hours and are reflected in the cumulative thresholds below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.amber
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Duration Band", style = MaterialTheme.typography.labelSmall, color = tc.textMuted, modifier = Modifier.weight(1.45f))
            Text("Days", style = MaterialTheme.typography.labelSmall, color = tc.textMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.55f))
            Text("Avg", style = MaterialTheme.typography.labelSmall, color = tc.textMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.85f))
            Text("Share", style = MaterialTheme.typography.labelSmall, color = tc.textMuted, textAlign = TextAlign.End, modifier = Modifier.weight(0.75f))
        }
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.5f))
        Spacer(Modifier.height(6.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            bands.forEach { band ->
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
                        Text(
                            text = if (band.dayCount > 0) formatDurationCompactHm(band.averageDurationMs) else "0h",
                            style = MonoValueSmall,
                            color = if (band.dayCount > 0) MaterialTheme.colorScheme.onSurface else tc.textMuted,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.85f)
                        )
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
}

@Composable
fun AppCumulativeThresholdsCard(
    bundle: AppDetailedInsightsBundle,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val thresholds = bundle.appCumulativeThresholds1h

    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = modifier.testTag("app_detail_cumulative_thresholds_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Cumulative Usage Thresholds (1h–12h)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Cumulative counts across ${bundle.activeDaysCount} active day(s) in 1-hour steps",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            QualityTag(text = "1h–12h", accent = tc.amber)
        }
        Spacer(Modifier.height(10.dp))

        if (thresholds.isEmpty() || bundle.activeDaysCount == 0) {
            Text(
                text = "Cumulative thresholds appear once active days are recorded for this app.",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
            return@TelemetryCard
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            thresholds.forEach { row ->
                val dayWord = if (row.dayCount == 1) "day" else "days"
                StatKeyValueRow(
                    label = row.label,
                    value = "${row.dayCount} $dayWord (${String.format(Locale.US, "%.1f%%", row.percentageOfEligible)})",
                    valueTint = if (row.dayCount > 0) tc.amber else tc.textMuted
                )
            }
        }
    }
}

@Composable
fun AppPackageProfileCard(
    bundle: AppDetailedInsightsBundle,
    metadata: AppPackageMetadata?,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = modifier.testTag("app_detail_metadata_efficiency_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                GuruIconCircle(icon = Icons.Filled.Apps, tint = tc.appForeground, size = 30.dp, iconSize = 16.dp)
                Column {
                    Text("Installed Package Profile", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = metadata?.categoryLabel ?: if (metadata?.isSystemApp == true) "System package" else "Package build & install details",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            metadata?.versionName?.let { ver ->
                QualityTag(text = "v$ver", accent = tc.cyan)
            }
        }

        Spacer(Modifier.height(10.dp))

        GuruKvRow(
            "Launches per Session",
            bundle.launchesPerSession?.let { String.format(Locale.US, "%.2f×", it) } ?: "Unavailable",
            valueColor = tc.cyan,
            leadingIcon = Icons.Filled.Apps,
            iconTint = tc.cyan
        )

        if (metadata != null) {
            GuruKvRow(
                "Version",
                buildString {
                    append(metadata.versionName ?: "—")
                    metadata.versionCode?.let { append(" (build $it)") }
                },
                leadingIcon = Icons.Filled.Build,
                iconTint = tc.cyan
            )
            metadata.firstInstallTimeMs?.let { ts ->
                GuruKvRow(
                    "First Installed",
                    TimeAndFormatUtils.formatLocalDate(ts),
                    leadingIcon = Icons.Filled.CalendarMonth,
                    iconTint = tc.emerald
                )
            }
            metadata.lastUpdateTimeMs?.let { ts ->
                GuruKvRow(
                    "Last Updated",
                    TimeAndFormatUtils.formatLocalDate(ts),
                    leadingIcon = Icons.Filled.History,
                    iconTint = tc.amber
                )
            }
            GuruKvRow(
                "SDK Target / Min",
                "API ${metadata.targetSdk ?: "—"} / Min ${metadata.minSdk ?: "—"}",
                leadingIcon = Icons.Filled.Speed,
                iconTint = tc.cyan
            )
            metadata.apkSizeBytes?.let { bytes ->
                GuruKvRow(
                    "APK Size",
                    TimeAndFormatUtils.formatBytes(bytes),
                    leadingIcon = Icons.Filled.DataUsage,
                    iconTint = tc.emerald
                )
            }
        }
    }
}
