package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import com.example.domain.AppDetailedInsightsBundle
import com.example.domain.StandardTimePreset
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.domain.UsageMetricFilter
import com.example.domain.resolveTimeFilter
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.AppDetail24hPatternUiState
import java.util.Calendar
import java.util.Locale

enum class App24hDateFilterMode {
    ALL_DAYS,
    SINGLE_DATE,
    DATE_RANGE
}

private fun formatPatternMetricValue(metric: UsageMetricFilter, value: Double): String = when (metric) {
    UsageMetricFilter.TIME, UsageMetricFilter.ALL -> TimeAndFormatUtils.formatDurationSeconds(value.toLong().coerceAtLeast(0L))
    UsageMetricFilter.BATTERY_USED -> TimeAndFormatUtils.formatMah(value.coerceAtLeast(0.0))
    UsageMetricFilter.NETWORK_USED -> TimeAndFormatUtils.formatBytes(value.toLong().coerceAtLeast(0L))
}

@Composable
fun AppHourlyPatternCard(
    bundle: AppDetailedInsightsBundle,
    patternState: AppDetail24hPatternUiState,
    selectedMetric: UsageMetricFilter,
    onSelectMetric: (UsageMetricFilter) -> Unit,
    dateFilterMode: App24hDateFilterMode,
    selectedSingleDate: String,
    selectedRangeStart: String,
    selectedRangeEnd: String,
    onSelectAllDays: () -> Unit,
    onOpenSingleDatePicker: () -> Unit,
    onOpenDateRangePicker: () -> Unit,
    timeFilterState: TimeFilterState? = null,
    onTimeFilterStateChange: ((TimeFilterState) -> Unit)? = null,
    earliestDate: String? = null
) {
    val tc = LocalTelemetryColors.current
    var selectedHour by rememberSaveable(bundle.packageName) { mutableStateOf<Int?>(null) }
    var combinedMode by rememberSaveable(bundle.packageName) { mutableStateOf(true) }

    val metric = when (selectedMetric) {
        UsageMetricFilter.BATTERY_USED -> UsageMetricFilter.BATTERY_USED
        UsageMetricFilter.NETWORK_USED -> UsageMetricFilter.NETWORK_USED
        else -> UsageMetricFilter.TIME
    }
    val metricAccent = when (metric) {
        UsageMetricFilter.TIME, UsageMetricFilter.ALL -> tc.cyan
        UsageMetricFilter.BATTERY_USED -> tc.amber
        UsageMetricFilter.NETWORK_USED -> tc.networkTotal
    }

    val overlay = patternState.overlay
    val summary = patternState.summary
    val devProfile = patternState.deviceProfile
    val overlayHours = overlay?.hours.orEmpty()
    val hasOverlay = overlayHours.size == 24

    val appTotals24h = if (hasOverlay) {
        overlayHours.map { it.appTotalRecordedValue }
    } else {
        bundle.hourlyForeground24h.map { it.toDouble() }
    }
    val appAverages24h = if (hasOverlay) {
        overlayHours.map { it.appAverageValue }
    } else {
        bundle.hourlyForeground24h.map { it.toDouble() }
    }
    val devTotals24h = if (hasOverlay) {
        overlayHours.map { maxOf(it.deviceTotalRecordedValue, it.appTotalRecordedValue) }
    } else {
        List(24) { 0.0 }
    }
    val devAverages24h = if (hasOverlay) {
        overlayHours.map { maxOf(it.deviceAverageValue, it.appAverageValue) }
    } else {
        List(24) { 0.0 }
    }

    val participatingDays = (summary?.participatingDaysCount ?: devProfile.totalCalendarDays).coerceAtLeast(1)
    val peakHour = if (hasOverlay) summary?.peakHour else bundle.peakHour
    val peakValue = if (hasOverlay && peakHour != null) {
        appAverages24h.getOrElse(peakHour) { 0.0 }
    } else {
        bundle.peakHourForegroundMs.toDouble()
    }
    val appSumForHours = appTotals24h.sum().coerceAtLeast(0.0)
    val maxAppAvg = (appAverages24h.maxOrNull() ?: 0.0).coerceAtLeast(1e-6)

    val hasDeviceContext = hasOverlay && devTotals24h.any { it > 0.0 }
    val showCombined = combinedMode && hasDeviceContext

    val todayStr = TimeAndFormatUtils.todayLocalDate()
    val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val isSingleToday = dateFilterMode == App24hDateFilterMode.SINGLE_DATE && selectedSingleDate == todayStr

    val filterScopeLabel = when (dateFilterMode) {
        App24hDateFilterMode.ALL_DAYS -> "All ${participatingDays}d"
        App24hDateFilterMode.SINGLE_DATE -> if (selectedSingleDate == todayStr) "Today ($selectedSingleDate)" else selectedSingleDate
        App24hDateFilterMode.DATE_RANGE -> "${minOf(selectedRangeStart, selectedRangeEnd)} .. ${maxOf(selectedRangeStart, selectedRangeEnd)} (${participatingDays}d)"
    }

    val daysCountNoun = if (participatingDays == 1) "1 day" else "$participatingDays days"

    val appTotalMetric = when (metric) {
        UsageMetricFilter.TIME, UsageMetricFilter.ALL -> (summary?.totalTimeMs ?: bundle.hourlyForeground24h.sum()).toDouble()
        UsageMetricFilter.BATTERY_USED -> summary?.totalBatteryMah ?: 0.0
        UsageMetricFilter.NETWORK_USED -> (summary?.totalNetworkBytes ?: 0L).toDouble()
    }.coerceAtLeast(0.0)

    val deviceTotalMetric = when (metric) {
        UsageMetricFilter.TIME, UsageMetricFilter.ALL -> maxOf(summary?.deviceTotalTimeMs?.toDouble() ?: appTotalMetric, appTotalMetric)
        UsageMetricFilter.BATTERY_USED -> maxOf(summary?.deviceTotalBatteryMah ?: appTotalMetric, appTotalMetric)
        UsageMetricFilter.NETWORK_USED -> maxOf(summary?.deviceTotalNetworkBytes?.toDouble() ?: appTotalMetric, appTotalMetric)
    }.coerceAtLeast(0.0)

    val otherTotalMetric = (deviceTotalMetric - appTotalMetric).coerceAtLeast(0.0)
    val appDailyAvgMetric = appTotalMetric / participatingDays
    val otherDailyAvgMetric = otherTotalMetric / participatingDays
    val totalDailyAvgMetric = deviceTotalMetric / participatingDays

    val metricChoices = listOf(
        UsageMetricFilter.TIME,
        UsageMetricFilter.BATTERY_USED,
        UsageMetricFilter.NETWORK_USED
    )
    val selectedMetricIdx = metricChoices.indexOf(metric).coerceAtLeast(0)

    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = Modifier.testTag("app_detail_24h_chart")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("24-Hour App Activity Pattern", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = peakHour?.let {
                        val peakStr = formatPatternMetricValue(metric, peakValue) + if (participatingDays > 1) "/d" else ""
                        "Peak %02d:00–%02d:00 ($peakStr) • $filterScopeLabel".format(it, (it + 1) % 24)
                    } ?: "No ${metric.label.lowercase(Locale.US)} recorded • $filterScopeLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val badgeText = when {
                metric == UsageMetricFilter.TIME && bundle.timeOfDayLabel != null -> bundle.timeOfDayLabel.substringBefore(" ")
                else -> metric.label
            }
            QualityTag(text = badgeText, accent = metricAccent)
        }

        Spacer(Modifier.height(10.dp))

        GuruSegmentedBar(
            items = listOf("Time", "Battery Used", "Network Used"),
            selectedIndex = selectedMetricIdx,
            onSelect = { idx -> onSelectMetric(metricChoices[idx]) },
            testTags = listOf(
                "app_detail_24h_metric_time",
                "app_detail_24h_metric_battery",
                "app_detail_24h_metric_network"
            ),
            activeColor = metricAccent
        )

        Spacer(Modifier.height(8.dp))

        val effectiveTimeFilter = timeFilterState ?: when (dateFilterMode) {
            App24hDateFilterMode.ALL_DAYS -> TimeFilterState(type = StandardTimePreset.LIFETIME)
            App24hDateFilterMode.SINGLE_DATE -> TimeFilterState(
                type = StandardTimePreset.DATE_RANGE,
                rangeStart = selectedSingleDate,
                rangeEnd = selectedSingleDate
            )
            App24hDateFilterMode.DATE_RANGE -> TimeFilterState(
                type = StandardTimePreset.DATE_RANGE,
                rangeStart = minOf(selectedRangeStart, selectedRangeEnd),
                rangeEnd = maxOf(selectedRangeStart, selectedRangeEnd)
            )
        }
        StandardTimeFilterBar(
            state = effectiveTimeFilter,
            onStateChange = { newState ->
                if (onTimeFilterStateChange != null) {
                    onTimeFilterStateChange(newState)
                } else {
                    when (newState.type) {
                        StandardTimePreset.LIFETIME -> onSelectAllDays()
                        StandardTimePreset.TODAY -> if (newState.offset == 0) onOpenSingleDatePicker() else onOpenDateRangePicker()
                        else -> onOpenDateRangePicker()
                    }
                }
            },
            earliestDate = earliestDate ?: patternState.availableDates.minOrNull(),
            testTagPrefix = "app_detail_24h_filter",
            showNavigator = false
        )

        if (hasDeviceContext) {
            Spacer(Modifier.height(6.dp))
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
                        val active = combinedMode == isComb
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) metricAccent.copy(alpha = 0.22f) else Color.Transparent)
                                .clickable { combinedMode = isComb }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag(if (isComb) "app_detail_24h_mode_combined" else "app_detail_24h_mode_app_only"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (active) metricAccent else tc.textMuted
                            )
                        }
                    }
                }
                val scaleLabel = if (showCombined) {
                    when (metric) {
                        UsageMetricFilter.TIME, UsageMetricFilter.ALL ->
                            if (participatingDays > 1) "Scale: 0–60m avg" else "Scale: 0–60m"
                        UsageMetricFilter.BATTERY_USED ->
                            "Scale: 0–${TimeAndFormatUtils.formatMah(devProfile.scaleMaxHourlyValue)}"
                        UsageMetricFilter.NETWORK_USED ->
                            "Scale: 0–${TimeAndFormatUtils.formatBytes(devProfile.scaleMaxHourlyValue.toLong())}"
                    }
                } else {
                    "Scale: App peak"
                }
                Text(
                    text = scaleLabel,
                    style = MonoValueSmall.copy(fontSize = 10.sp),
                    color = tc.textMuted
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (showCombined) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendDot(color = metricAccent, label = "This App")
                LegendDot(color = tc.textMuted.copy(alpha = 0.55f), label = "Other Apps")
                LegendDot(color = tc.emerald, label = "App Peak")
            }
        }

        val haptics = LocalHapticFeedback.current
        var isDragging by remember { mutableStateOf(false) }
        val maxAxisValue = if (showCombined && hasOverlay) {
            (overlayHours.maxOfOrNull { it.deviceAverageValue } ?: maxAppAvg).coerceAtLeast(1e-6)
        } else {
            maxAppAvg
        }
        val yTickMaxLabel = if (showCombined && hasOverlay && metric == UsageMetricFilter.TIME) {
            "60m"
        } else {
            formatPatternMetricValue(metric, maxAxisValue)
        }
        val yTickMidLabel = if (showCombined && hasOverlay && metric == UsageMetricFilter.TIME) {
            "30m"
        } else {
            formatPatternMetricValue(metric, maxAxisValue / 2.0)
        }
        val unitSuffixShort = if (participatingDays > 1) "/d" else ""

        // Elevated chart frame matching CumulativeCurveCard polish
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            metricAccent.copy(alpha = 0.06f),
                            tc.cardElevated.copy(alpha = 0.72f)
                        )
                    )
                )
                .border(
                    width = 0.9.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            metricAccent.copy(alpha = 0.30f),
                            tc.cardBorder.copy(alpha = 0.50f)
                        )
                    ),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(start = 6.dp, end = 10.dp, top = 12.dp, bottom = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(160.dp),
                verticalAlignment = Alignment.Top
            ) {
                // Y-axis mini ticks column
                Column(
                    modifier = Modifier
                        .width(44.dp)
                        .fillMaxHeight()
                        .padding(top = 18.dp, bottom = 2.dp, end = 4.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = yTickMaxLabel,
                        style = MonoValueSmall.copy(fontSize = 8.5.sp),
                        color = tc.textMuted,
                        maxLines = 1,
                        textAlign = TextAlign.End
                    )
                    Text(
                        text = yTickMidLabel,
                        style = MonoValueSmall.copy(fontSize = 8.5.sp),
                        color = tc.textMuted.copy(alpha = 0.8f),
                        maxLines = 1,
                        textAlign = TextAlign.End
                    )
                    Text(
                        text = "0",
                        style = MonoValueSmall.copy(fontSize = 8.5.sp),
                        color = tc.textMuted.copy(alpha = 0.65f),
                        maxLines = 1,
                        textAlign = TextAlign.End
                    )
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("app_detail_24h_chart_area")
                ) {
                    val density = LocalDensity.current
                    val boxW = with(density) { maxWidth.toPx() }
                    val boxH = with(density) { maxHeight.toPx() }
                    val topPadPx = with(density) { 22.dp.toPx() }
                    val bottomPadPx = with(density) { 3.dp.toPx() }
                    val chartHPx = (boxH - topPadPx - bottomPadPx).coerceAtLeast(1f)
                    val gapPx = with(density) { 3.dp.toPx() }
                    val barWPx = ((boxW - gapPx * 23f) / 24f).coerceAtLeast(1f)
                    val latestBoxW by rememberUpdatedState(boxW)
                    val latestSelectedHour by rememberUpdatedState(selectedHour)

                    fun resolveHourAtX(touchX: Float): Int =
                        ((touchX / latestBoxW.coerceAtLeast(1f)) * 24f).toInt().coerceIn(0, 23)

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val h = resolveHourAtX(offset.x)
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedHour = if (latestSelectedHour == h) null else h
                                }
                            }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = { offset ->
                                        isDragging = true
                                        val h = resolveHourAtX(offset.x)
                                        if (h != latestSelectedHour) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            selectedHour = h
                                        }
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        val h = resolveHourAtX(change.position.x)
                                        if (h != latestSelectedHour) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            selectedHour = h
                                        }
                                    },
                                    onDragEnd = { isDragging = false },
                                    onDragCancel = { isDragging = false }
                                )
                            }
                    ) {
                        val count = 24
                        val gap = 3.dp.toPx()
                        val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(1f)
                        val topPad = 22.dp.toPx()
                        val bottomPad = 3.dp.toPx()
                        val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                        val baseY = topPad + chartH
                        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                        // Dashed horizontal reference gridlines
                        listOf(0f, 0.25f, 0.50f, 0.75f, 1f).forEach { frac ->
                            val y = baseY - chartH * frac
                            drawLine(
                                color = tc.cardBorder.copy(alpha = if (frac == 0f) 0.55f else if (frac == 0.5f || frac == 1f) 0.36f else 0.18f),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 0.9.dp.toPx(),
                                pathEffect = if (frac == 0f) null else dashEffect
                            )
                        }

                        val activeInspect = selectedHour

                        // Soft column highlight behind the actively inspected hour
                        if (activeInspect != null && activeInspect in 0..23) {
                            val ax = activeInspect * (barW + gap)
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        metricAccent.copy(alpha = if (isDragging) 0.20f else 0.11f),
                                        metricAccent.copy(alpha = 0.02f)
                                    ),
                                    startY = topPad,
                                    endY = baseY
                                ),
                                topLeft = Offset(ax - gap * 0.45f, topPad),
                                size = Size(barW + gap * 0.9f, chartH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        }

                        // Draw 24 rounded gradient bars
                        for (h in 0 until count) {
                            val x = h * (barW + gap)
                            val cx = x + barW / 2f
                            val corner = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())
                            val isPeakApp = peakHour == h
                            val isSel = activeInspect == h
                            val isFuture = isSingleToday && h > currentHour
                            val dimFactor = if (activeInspect != null && !isSel && !isPeakApp) 0.52f else 1f

                            if (showCombined && hasOverlay) {
                                val b = overlayHours[h]
                                drawRoundRect(
                                    color = tc.cardBorder.copy(alpha = if (isFuture) 0.08f else 0.14f),
                                    topLeft = Offset(x, topPad),
                                    size = Size(barW, chartH),
                                    cornerRadius = corner
                                )
                                val totalRatio = b.totalBarFraction.coerceIn(0f, 1f)
                                val appRatio = b.appBarFraction.coerceIn(0f, totalRatio)
                                if (b.deviceAverageValue > 0.0 && !isFuture) {
                                    val devH = maxOf(3.dp.toPx(), totalRatio * chartH)
                                    val devTopY = baseY - devH
                                    val appH = if (b.appAverageValue > 0.0) {
                                        maxOf(2.5.dp.toPx(), appRatio * chartH).coerceAtMost(devH)
                                    } else 0f
                                    val otherH = (devH - appH).coerceAtLeast(0f)

                                    if (otherH > 0f) {
                                        drawRoundRect(
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    tc.textMuted.copy(alpha = 0.52f * dimFactor),
                                                    tc.textMuted.copy(alpha = 0.24f * dimFactor)
                                                ),
                                                startY = devTopY,
                                                endY = devTopY + otherH
                                            ),
                                            topLeft = Offset(x, devTopY),
                                            size = Size(barW, otherH),
                                            cornerRadius = if (appH <= 0f) corner else CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                                        )
                                    }
                                    if (appH > 0f) {
                                        val appTopY = baseY - appH
                                        if (isSel || isPeakApp) {
                                            drawCircle(
                                                brush = Brush.radialGradient(
                                                    colors = listOf(
                                                        (if (isSel) tc.emerald else tc.amber).copy(alpha = 0.34f),
                                                        Color.Transparent
                                                    ),
                                                    center = Offset(cx, appTopY),
                                                    radius = 12.dp.toPx()
                                                ),
                                                radius = 12.dp.toPx(),
                                                center = Offset(cx, appTopY)
                                            )
                                        }
                                        val topCol = when {
                                            isSel -> tc.emerald
                                            isPeakApp -> tc.amber
                                            else -> metricAccent
                                        }
                                        drawRoundRect(
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    topCol.copy(alpha = 0.96f * dimFactor),
                                                    topCol.copy(alpha = 0.48f * dimFactor)
                                                ),
                                                startY = appTopY,
                                                endY = baseY
                                            ),
                                            topLeft = Offset(x, appTopY),
                                            size = Size(barW, appH),
                                            cornerRadius = CornerRadius(2.8.dp.toPx(), 2.8.dp.toPx())
                                        )
                                    }
                                }

                                if (isPeakApp && !isFuture) {
                                    drawCircle(
                                        color = tc.amber,
                                        radius = 2.4.dp.toPx(),
                                        center = Offset(cx, topPad - 5.dp.toPx())
                                    )
                                }
                            } else {
                                val appVal = appAverages24h.getOrElse(h) { 0.0 }
                                val ratio = if (maxAppAvg > 0.0) (appVal / maxAppAvg).toFloat().coerceIn(0f, 1f) else 0f
                                val barH = maxOf(if (appVal > 0.0) 4.dp.toPx() else 2.dp.toPx(), ratio * chartH)
                                val y = baseY - barH
                                val baseCol = when {
                                    isFuture -> tc.cardBorder.copy(alpha = 0.20f)
                                    isSel -> tc.emerald
                                    isPeakApp -> tc.amber
                                    appVal > 0.0 -> metricAccent
                                    else -> tc.cardBorder.copy(alpha = 0.30f)
                                }
                                if ((isSel || isPeakApp) && appVal > 0.0 && !isFuture) {
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(baseCol.copy(alpha = 0.35f), Color.Transparent),
                                            center = Offset(cx, y),
                                            radius = 12.dp.toPx()
                                        ),
                                        radius = 12.dp.toPx(),
                                        center = Offset(cx, y)
                                    )
                                }
                                if (appVal > 0.0 && !isFuture) {
                                    drawRoundRect(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(
                                                baseCol.copy(alpha = (0.68f + 0.32f * ratio) * dimFactor),
                                                baseCol.copy(alpha = (0.28f + 0.22f * ratio) * dimFactor)
                                            ),
                                            startY = y,
                                            endY = baseY
                                        ),
                                        topLeft = Offset(x, y),
                                        size = Size(barW, barH),
                                        cornerRadius = corner
                                    )
                                } else {
                                    drawRoundRect(
                                        color = baseCol,
                                        topLeft = Offset(x, y),
                                        size = Size(barW, barH),
                                        cornerRadius = corner
                                    )
                                }
                                if (isPeakApp && !isFuture) {
                                    drawCircle(
                                        color = tc.amber,
                                        radius = 2.4.dp.toPx(),
                                        center = Offset(cx, topPad - 5.dp.toPx())
                                    )
                                }
                            }
                        }

                        // Smooth vertical dashed crosshair line + glowing indicator dot
                        if (activeInspect != null && activeInspect in 0..23) {
                            val ax = activeInspect * (barW + gap) + barW / 2f
                            val dotY = if (showCombined && hasOverlay) {
                                val r = overlayHours[activeInspect].appBarFraction.coerceIn(0f, 1f)
                                if (overlayHours[activeInspect].appAverageValue > 0.0) {
                                    baseY - maxOf(2.5.dp.toPx(), r * chartH)
                                } else baseY
                            } else {
                                val v = appAverages24h.getOrElse(activeInspect) { 0.0 }
                                val r = if (maxAppAvg > 0.0) (v / maxAppAvg).toFloat().coerceIn(0f, 1f) else 0f
                                if (v > 0.0) baseY - maxOf(4.dp.toPx(), r * chartH) else baseY
                            }
                            val crossCol = if (isDragging) tc.emerald else metricAccent
                            drawLine(
                                color = crossCol.copy(alpha = 0.85f),
                                start = Offset(ax, topPad - 2.dp.toPx()),
                                end = Offset(ax, baseY),
                                strokeWidth = 1.25.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                            )
                            drawCircle(crossCol.copy(alpha = 0.30f), 7.dp.toPx(), Offset(ax, dotY))
                            drawCircle(crossCol, 3.6.dp.toPx(), Offset(ax, dotY))
                            drawCircle(Color.White, 1.5.dp.toPx(), Offset(ax, dotY))
                        }
                    }

                    // Clamped floating capsule pill anchored to crosshair X
                    val pillHour = selectedHour
                    if (pillHour != null && pillHour in 0..23) {
                        var pillW by remember { mutableFloatStateOf(with(density) { 112.dp.toPx() }) }
                        val anchorX = pillHour * (barWPx + gapPx) + barWPx / 2f
                        val marginPx = with(density) { 2.dp.toPx() }
                        val clampedX = (anchorX - pillW / 2f).coerceIn(
                            marginPx,
                            (boxW - pillW - marginPx).coerceAtLeast(marginPx)
                        )
                        val pillVal = appAverages24h.getOrElse(pillHour) { 0.0 }
                        val pillColor = if (isDragging) tc.emerald else metricAccent
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(clampedX.roundToInt(), 0) }
                                .onSizeChanged { pillW = it.width.toFloat() }
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                                .border(0.9.dp, pillColor.copy(alpha = 0.7f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .testTag("app_detail_24h_crosshair_pill")
                        ) {
                            Text(
                                text = "%02d:00 • %s%s".format(
                                    pillHour,
                                    formatPatternMetricValue(metric, pillVal),
                                    unitSuffixShort
                                ),
                                style = MonoValueSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                color = pillColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 44.dp, top = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("00h", "06h", "12h", "18h", "23h").forEach { lbl ->
                    Text(lbl, style = MonoValueSmall.copy(fontSize = 9.5.sp), color = tc.textMuted)
                }
            }

            Text(
                text = if (isDragging) "Sliding crosshair • Release to lock hour" else "Drag or tap across bars to inspect hours",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = if (isDragging) tc.emerald else tc.textMuted.copy(alpha = 0.75f),
                modifier = Modifier.padding(start = 44.dp, top = 4.dp)
            )
        }

        Spacer(Modifier.height(10.dp))

        val inspectHour = selectedHour ?: peakHour
        val metricIcon = when (metric) {
            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> Icons.Filled.Schedule
            UsageMetricFilter.BATTERY_USED -> Icons.Filled.BatteryStd
            UsageMetricFilter.NETWORK_USED -> Icons.Filled.DataUsage
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(tc.cardElevated)
                .border(0.8.dp, tc.cardBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("app_detail_24h_inspect_card"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (inspectHour != null && inspectHour in 0..23) {
                val appAvgH = appAverages24h.getOrElse(inspectHour) { 0.0 }
                val devAvgH = devAverages24h.getOrElse(inspectHour) { appAvgH }
                val otherAvgH = (devAvgH - appAvgH).coerceAtLeast(0.0)
                val appTotalH = appTotals24h.getOrElse(inspectHour) { 0.0 }
                val devTotalH = devTotals24h.getOrElse(inspectHour) { appTotalH }
                val shareOfDevPct = TwentyFourHourAnalyticsEngine.computePercentageShare(appTotalH, devTotalH)
                val pctOfAppTotal = TwentyFourHourAnalyticsEngine.computePercentageShare(appTotalH, appSumForHours)
                val pctOf60m = if (metric == UsageMetricFilter.TIME) {
                    ((devAvgH / TwentyFourHourAnalyticsEngine.ONE_HOUR_MS.toDouble()) * 100.0).coerceIn(0.0, 100.0)
                } else null

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "%02d:00 – %02d:00".format(inspectHour, (inspectHour + 1) % 24) +
                            if (peakHour == inspectHour) " • App Peak" else "",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selectedHour == inspectHour) tc.emerald else tc.amber
                    )
                    Text(
                        text = shareOfDevPct?.let {
                            String.format(Locale.US, "%.1f%% of device hour", it)
                        } ?: pctOfAppTotal?.let {
                            String.format(Locale.US, "%.1f%% of app", it)
                        } ?: "0% of hour",
                        style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = metricAccent
                    )
                }

                if (hasDeviceContext) {
                    val unitSuffix = if (participatingDays > 1) "/d" else ""
                    UsageMultiRowPipeBox(
                        rows = listOf(
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Timelapse,
                                    contentDescription = "Selected app hour usage",
                                    primaryText = "${formatPatternMetricValue(metric, appAvgH)}$unitSuffix",
                                    secondaryText = "this app",
                                    accent = metricAccent,
                                    highlighted = appAvgH > 0.0
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.Insights,
                                    contentDescription = "Other apps hour usage",
                                    primaryText = "${formatPatternMetricValue(metric, otherAvgH)}$unitSuffix",
                                    secondaryText = "other apps",
                                    accent = tc.textMuted
                                ),
                                UsagePipeCell(
                                    icon = metricIcon,
                                    contentDescription = "Device total hour usage",
                                    primaryText = "${formatPatternMetricValue(metric, devAvgH)}$unitSuffix",
                                    secondaryText = pctOf60m?.let {
                                        String.format(Locale.US, "%.0f%% of 60m", it)
                                    } ?: "device hour",
                                    accent = tc.emerald
                                )
                            )
                        )
                    )
                } else {
                    Text(
                        text = "Hour total: ${formatPatternMetricValue(metric, appTotalH)}" +
                            (pctOfAppTotal?.let { String.format(Locale.US, " (%.1f%% of app)", it) } ?: ""),
                        style = MonoValueSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                        color = metricAccent
                    )
                }

                HorizontalDivider(thickness = 0.7.dp, color = tc.cardBorder.copy(alpha = 0.65f))
            }

            Column(
                modifier = Modifier.fillMaxWidth().testTag("app_detail_24h_filter_summary"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Filter Breakdown • ${metric.label}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "$filterScopeLabel ($daysCountNoun)",
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = tc.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = "Daily Average ($daysCountNoun)",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
                UsageMultiRowPipeBox(
                    modifier = Modifier.testTag("app_detail_24h_daily_avg_box"),
                    rows = listOf(
                        listOf(
                            UsagePipeCell(
                                icon = Icons.Filled.Apps,
                                contentDescription = "Daily average use of this app",
                                primaryText = "${formatPatternMetricValue(metric, appDailyAvgMetric)}/d",
                                secondaryText = "This App Avg",
                                accent = metricAccent,
                                highlighted = appDailyAvgMetric > 0.0
                            ),
                            UsagePipeCell(
                                icon = Icons.Filled.Insights,
                                contentDescription = "Daily average use of other apps",
                                primaryText = "${formatPatternMetricValue(metric, otherDailyAvgMetric)}/d",
                                secondaryText = "Other Apps Avg",
                                accent = tc.textMuted
                            ),
                            UsagePipeCell(
                                icon = metricIcon,
                                contentDescription = "Daily total average use",
                                primaryText = "${formatPatternMetricValue(metric, totalDailyAvgMetric)}/d",
                                secondaryText = "Total Avg",
                                accent = tc.emerald
                            )
                        )
                    )
                )

                Text(
                    text = "Selected Total ($daysCountNoun)",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
                UsageMultiRowPipeBox(
                    modifier = Modifier.testTag("app_detail_24h_total_box"),
                    rows = listOf(
                        listOf(
                            UsagePipeCell(
                                icon = Icons.Filled.Apps,
                                contentDescription = "Total use of this app",
                                primaryText = formatPatternMetricValue(metric, appTotalMetric),
                                secondaryText = "This App Total",
                                accent = metricAccent,
                                highlighted = appTotalMetric > 0.0
                            ),
                            UsagePipeCell(
                                icon = Icons.Filled.Insights,
                                contentDescription = "Total use of other apps",
                                primaryText = formatPatternMetricValue(metric, otherTotalMetric),
                                secondaryText = "Other Apps Total",
                                accent = tc.textMuted
                            ),
                            UsagePipeCell(
                                icon = metricIcon,
                                contentDescription = "Total device use",
                                primaryText = formatPatternMetricValue(metric, deviceTotalMetric),
                                secondaryText = "Total Use",
                                accent = tc.emerald
                            )
                        )
                    )
                )
            }
        }
    }
}
