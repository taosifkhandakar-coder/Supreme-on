package com.example.ui.screens

import android.graphics.drawable.Drawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.example.domain.DayBasedAverageSnapshot
import com.example.domain.DistributionHistoryFilter
import com.example.domain.InsightTone
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.WeeklyCalendarUtils
import com.example.domain.WeeklyOverviewSnapshot
import com.example.domain.fromDistributionFilter
import com.example.domain.toDistributionFilterAndRange
import com.example.ui.components.AppWeekdayAverageCard
import com.example.ui.components.DurationDistributionBandList
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GuruHeroCard
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.QualityTag
import com.example.ui.components.Recent14DayTrendCard
import com.example.ui.components.StandardTimeFilterBar
import com.example.ui.components.StatKeyValueRow
import com.example.ui.components.StatisticalDetailsDrawer
import com.example.ui.components.TelemetryCard
import com.example.ui.components.UsageMultiRowPipeBox
import com.example.ui.components.UsageOverviewPipeCard
import com.example.ui.components.UsagePipeCell
import com.example.ui.components.WeekdayAveragesChart
import com.example.ui.components.WeeklyBadgePill
import com.example.ui.components.WeeklyCustomRangeDialog
import com.example.ui.components.WeeklySevenDayChart
import com.example.ui.components.formatDurationCompactDouble
import com.example.ui.components.formatDurationCompactHm
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueLarge
import com.example.ui.theme.MonoValueMedium
import com.example.ui.theme.MonoValueSmall
import com.example.domain.AppCumulativeMetric
import com.example.domain.CumulativeCurveEngine
import com.example.domain.CumulativeTransportFilter
import com.example.domain.CumulativeVolumeMetric
import com.example.domain.ScreenTimeDisplayMode
import com.example.ui.components.CumulativeCurveCard
import com.example.ui.components.EstimatedTag
import com.example.ui.viewmodel.DistributionCumulativeCurveState
import com.example.ui.viewmodel.IndependentDistributionUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

@Composable
internal fun WeeklyFilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(50))
            .background(if (selected) accent.copy(alpha = 0.18f) else tc.cardElevated)
            .border(0.9.dp, if (selected) accent.copy(alpha = 0.6f) else tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) accent else tc.textMuted,
            maxLines = 1
        )
    }
}

/**
 * Sub-Tab 1: Weekly Overview + 7-Day Chart + Weekly Insights (Usage pipe aesthetic).
 */
fun LazyListScope.weeklyOverviewItems(
    overview: WeeklyOverviewSnapshot?,
    isCurrentWeek: Boolean = true,
    onSwipePreviousWeek: () -> Unit = {},
    onSwipeNextWeek: () -> Unit = {}
) {
    if (overview == null) {
        item {
            TelemetryCard {
                EmptyTelemetryState(
                    icon = Icons.Filled.DateRange,
                    title = "Loading Weekly Overview",
                    subtitle = "No recorded days loaded yet."
                )
            }
        }
        return
    }

    val week = overview.week
    item(key = "wk_overview_hero") {
        val tc = LocalTelemetryColors.current
        val deltaCell = if (overview.matchedComparableDays > 0 && overview.matchedDeltaAvgMs != null) {
            val sign = if (overview.matchedDeltaAvgMs > 0) "+" else "-"
            val tint = if (overview.matchedDeltaAvgMs > 0) tc.coral else tc.emerald
            UsagePipeCell(
                icon = Icons.AutoMirrored.Filled.TrendingUp,
                contentDescription = "Delta vs previous week",
                primaryText = "$sign${formatDurationCompactHm(abs(overview.matchedDeltaAvgMs).roundToLong())}/d",
                secondaryText = "vs prev (${overview.matchedComparableDays}d)",
                accent = tint
            )
        } else {
            UsagePipeCell(
                icon = Icons.Filled.CalendarMonth,
                contentDescription = "Missing days",
                primaryText = "${week.missingDaysCount} miss",
                secondaryText = "excluded",
                accent = tc.textMuted,
                available = week.missingDaysCount > 0
            )
        }

        GuruHeroCard(
            accent = if (week.isCompleteWeek) tc.cyan else tc.amber,
            contentPadding = PaddingValues(15.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (week.isCompleteWeek) "Weekly Screen-On" else "Week Subtotal",
                        style = MaterialTheme.typography.labelMedium,
                        color = tc.textMuted
                    )
                    Text(
                        text = TimeAndFormatUtils.formatDurationSeconds(week.totalScreenOnMs),
                        style = MonoValueLarge.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                QualityTag(
                    text = if (week.isCompleteWeek) "7/7 Complete" else "${week.eligibleDaysCount}/${week.occurredDaysCount} Days",
                    accent = if (week.isCompleteWeek) tc.emerald else tc.amber
                )
            }
            Spacer(Modifier.height(10.dp))
            UsageMultiRowPipeBox(
                rows = listOf(
                    listOf(
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.ShowChart,
                            contentDescription = "Daily average",
                            primaryText = formatDurationCompactDouble(week.avgPerEligibleDayMs),
                            secondaryText = "avg (${week.eligibleDaysCount}d)",
                            accent = tc.cyan
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.CheckCircle,
                            contentDescription = "Active and zero days",
                            primaryText = "${week.activeDaysCount} / ${week.confirmedZeroDaysCount}",
                            secondaryText = "active / 0d",
                            accent = tc.emerald
                        ),
                        deltaCell
                    ),
                    listOf(
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Peak day",
                            primaryText = overview.highestDay?.let { "${it.weekdayShort} ${formatDurationCompactHm(it.screenOnMs)}" } ?: "—",
                            secondaryText = "peak",
                            accent = tc.amber,
                            available = overview.highestDay != null
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.CheckCircle,
                            contentDescription = "Lowest day",
                            primaryText = overview.lowestDay?.let { "${it.weekdayShort} ${formatDurationCompactHm(it.screenOnMs)}" } ?: "—",
                            secondaryText = "lowest",
                            accent = tc.emerald,
                            available = overview.lowestDay != null
                        )
                    )
                )
            )
        }
    }

    item(key = "wk_overview_7day_chart") {
        val tc = LocalTelemetryColors.current
        val density = LocalDensity.current
        val haptics = LocalHapticFeedback.current
        val scope = rememberCoroutineScope()
        val swipeThresholdPx = with(density) { 64.dp.toPx() }
        val maxVisualOffsetPx = with(density) { 120.dp.toPx() }
        val offsetX = remember { Animatable(0f) }
        val latestIsCurrentWeek by rememberUpdatedState(isCurrentWeek)
        val latestOnPrev by rememberUpdatedState(onSwipePreviousWeek)
        val latestOnNext by rememberUpdatedState(onSwipeNextWeek)
        var thresholdCrossed by remember { mutableStateOf(false) }
        var lastWeekKey by remember { mutableStateOf(week.weekStartDate) }
        var lastSwipeDirection by remember { mutableStateOf(0) } // +1 = prev (right), -1 = next (left)

        // Smoothly animate new week's chart sliding in from the opposite side after a swipe
        LaunchedEffect(week.weekStartDate) {
            if (week.weekStartDate != lastWeekKey) {
                val enterFrom = when {
                    lastSwipeDirection > 0 -> -maxVisualOffsetPx * 0.65f
                    lastSwipeDirection < 0 -> maxVisualOffsetPx * 0.65f
                    else -> 0f
                }
                lastWeekKey = week.weekStartDate
                lastSwipeDirection = 0
                if (enterFrom != 0f) {
                    offsetX.snapTo(enterFrom)
                    offsetX.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioLowBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
                }
            }
        }

        val dragProgress = (offsetX.value / swipeThresholdPx).coerceIn(-1.2f, 1.2f)
        val isDraggingPrev = dragProgress > 0.15f
        val isDraggingNext = dragProgress < -0.15f

        TelemetryCard(
            contentPadding = PaddingValues(14.dp),
            modifier = Modifier
                .clipToBounds()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { thresholdCrossed = false },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val cur = offsetX.value
                            val dampedDelta = if (cur + dragAmount < 0f && latestIsCurrentWeek) {
                                // Rubber-band resistance when trying to swipe past current week
                                dragAmount * 0.22f
                            } else {
                                dragAmount * 0.92f
                            }
                            val next = (cur + dampedDelta).coerceIn(-maxVisualOffsetPx, maxVisualOffsetPx)
                            val crossedNow = if (next < 0f && latestIsCurrentWeek) {
                                false
                            } else {
                                abs(next) >= swipeThresholdPx
                            }
                            if (crossedNow && !thresholdCrossed) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            thresholdCrossed = crossedNow
                            scope.launch { offsetX.snapTo(next) }
                        },
                        onDragCancel = {
                            thresholdCrossed = false
                            scope.launch {
                                offsetX.animateTo(
                                    0f,
                                    spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                                )
                            }
                        },
                        onDragEnd = {
                            val finalX = offsetX.value
                            thresholdCrossed = false
                            when {
                                finalX >= swipeThresholdPx -> {
                                    lastSwipeDirection = 1
                                    scope.launch {
                                        offsetX.animateTo(
                                            maxVisualOffsetPx * 0.85f,
                                            tween(durationMillis = 120, easing = FastOutSlowInEasing)
                                        )
                                        latestOnPrev()
                                    }
                                }
                                finalX <= -swipeThresholdPx && !latestIsCurrentWeek -> {
                                    lastSwipeDirection = -1
                                    scope.launch {
                                        offsetX.animateTo(
                                            -maxVisualOffsetPx * 0.85f,
                                            tween(durationMillis = 120, easing = FastOutSlowInEasing)
                                        )
                                        latestOnNext()
                                    }
                                }
                                else -> {
                                    scope.launch {
                                        offsetX.animateTo(
                                            0f,
                                            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                                        )
                                    }
                                }
                            }
                        }
                    )
                }
                .testTag("weekly_7day_swipe_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GuruIconCircle(Icons.Filled.BarChart, tc.cyan)
                    Column {
                        Text(
                            text = "7-Day Screen Time",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Sat–Fri · Swipe ↔ week · Tap bar",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.textMuted
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = null,
                        tint = if (isDraggingPrev) tc.cyan else tc.textMuted.copy(alpha = 0.55f),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${WeeklyCalendarUtils.formatShortDate(week.weekStartDate)}",
                        style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                        color = if (isDraggingPrev || (isDraggingNext && !isCurrentWeek)) tc.cyan else tc.textMuted
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = when {
                            isCurrentWeek -> tc.textMuted.copy(alpha = 0.22f)
                            isDraggingNext -> tc.cyan
                            else -> tc.textMuted.copy(alpha = 0.55f)
                        },
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationX = offsetX.value
                        val norm = (abs(offsetX.value) / maxVisualOffsetPx).coerceIn(0f, 1f)
                        alpha = 1f - (norm * 0.42f)
                        val scale = 1f - (norm * 0.03f)
                        scaleX = scale
                        scaleY = scale
                    }
            ) {
                WeeklySevenDayChart(days = week.days)
            }
        }
    }

    item(key = "wk_overview_insights") {
        val tc = LocalTelemetryColors.current
        TelemetryCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GuruIconCircle(Icons.Filled.AutoAwesome, tc.amber)
                Text(
                    text = "Weekly Insights",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(8.dp))
            if (overview.insights.isEmpty()) {
                Text(
                    text = "Not enough eligible days yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    overview.insights.forEach { insight ->
                        val accent = when (insight.tone) {
                            InsightTone.POSITIVE -> tc.emerald
                            InsightTone.WARNING -> tc.amber
                            InsightTone.INFO -> tc.cyan
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.08f))
                                .border(0.8.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = insight.title,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = tc.textMuted
                                )
                                Text(
                                    text = insight.highlightValue,
                                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                                    color = accent
                                )
                            }
                            Text(
                                text = insight.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Sub-Tab 2: Day-Based Average Analytics (Sat–Fri across all eligible history) in Usage pipe aesthetic.
 */
fun LazyListScope.weeklyWeekdaysItems(
    snapshot: DayBasedAverageSnapshot?
) {
    if (snapshot == null || snapshot.totalEligibleDaysAllTime == 0) {
        item {
            TelemetryCard {
                EmptyTelemetryState(
                    icon = Icons.Filled.CalendarMonth,
                    title = "No Historical Weekday Records",
                    subtitle = "Weekday averages appear once daily records accumulate."
                )
            }
        }
        return
    }

    item(key = "wk_weekdays_hero") {
        val tc = LocalTelemetryColors.current
        GuruHeroCard(accent = tc.cyan, contentPadding = PaddingValues(15.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Weekday Averages",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                QualityTag(text = "${snapshot.totalEligibleDaysAllTime} days", accent = tc.cyan)
            }
            Spacer(Modifier.height(10.dp))
            WeekdayAveragesChart(entries = snapshot.entries)
            Spacer(Modifier.height(10.dp))
            UsageMultiRowPipeBox(
                rows = listOf(
                    listOf(
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Highest weekday average",
                            primaryText = snapshot.highestAvgWeekday?.let { "${it.weekdayShort} ${formatDurationCompactDouble(it.stats.mean)}" } ?: "—",
                            secondaryText = "peak avg",
                            accent = tc.amber,
                            available = snapshot.highestAvgWeekday != null
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.CheckCircle,
                            contentDescription = "Lowest weekday average",
                            primaryText = snapshot.lowestAvgWeekday?.let { "${it.weekdayShort} ${formatDurationCompactDouble(it.stats.mean)}" } ?: "—",
                            secondaryText = snapshot.highLowSpreadMs?.let { "gap ${formatDurationCompactDouble(it)}" } ?: "low avg",
                            accent = tc.emerald,
                            available = snapshot.lowestAvgWeekday != null
                        )
                    ),
                    listOf(
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.ShowChart,
                            contentDescription = "Most consistent weekday by CV",
                            primaryText = snapshot.mostConsistentByCv?.let { "${it.weekdayShort} ${"%.0f%%".format(it.stats.coefficientOfVariationPct)}" } ?: "—",
                            secondaryText = "consistent CV",
                            accent = tc.cyan,
                            available = snapshot.mostConsistentByCv != null
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.Speed,
                            contentDescription = "Most variable weekday by CV",
                            primaryText = snapshot.leastConsistentByCv?.let { "${it.weekdayShort} ${"%.0f%%".format(it.stats.coefficientOfVariationPct)}" } ?: "—",
                            secondaryText = "variable CV",
                            accent = tc.coral,
                            available = snapshot.leastConsistentByCv != null
                        )
                    )
                )
            )
        }
    }

    items(snapshot.entries, key = { "wd_row_${it.weekdayIndexSatToFri}" }) { entry ->
        val tc = LocalTelemetryColors.current
        val starColor = when {
            entry.isHighestAverage -> tc.amber
            entry.isLowestAverage -> tc.emerald
            else -> tc.cyan
        }
        TelemetryCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = entry.weekdayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (entry.isHighestAverage) WeeklyBadgePill("Peak", tc.amber)
                    if (entry.isLowestAverage) WeeklyBadgePill("Low", tc.emerald)
                    if (entry.isMostConsistentByCv) WeeklyBadgePill("Steady", tc.cyan)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = entry.stats.mean?.let { formatDurationCompactDouble(it) } ?: "—",
                        style = MonoValueMedium.copy(fontWeight = FontWeight.Bold),
                        color = starColor
                    )
                    Text(
                        text = "mean • n=${entry.stats.sampleCount}",
                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                        color = tc.textMuted
                    )
                }
            }
            if (entry.stats.sampleCount > 0) {
                Spacer(Modifier.height(8.dp))
                UsageMultiRowPipeBox(
                    rows = listOf(
                        listOf(
                            UsagePipeCell(
                                icon = Icons.Filled.Schedule,
                                contentDescription = "Median screen time",
                                primaryText = entry.stats.median?.let { formatDurationCompactDouble(it) } ?: "—",
                                secondaryText = "median",
                                accent = tc.cyan,
                                available = entry.stats.median != null
                            ),
                            UsagePipeCell(
                                icon = Icons.Filled.Speed,
                                contentDescription = "Coefficient of variation",
                                primaryText = entry.stats.coefficientOfVariationPct?.let { "${"%.1f%%".format(it)}" } ?: "—",
                                secondaryText = "CV",
                                accent = tc.amber,
                                available = entry.stats.coefficientOfVariationPct != null
                            ),
                            UsagePipeCell(
                                icon = Icons.Filled.CheckCircle,
                                contentDescription = "Active vs zero days",
                                primaryText = "${entry.activeCount}/${entry.confirmedZeroCount}",
                                secondaryText = "act/zero",
                                accent = tc.emerald
                            )
                        )
                    )
                )
                Spacer(Modifier.height(6.dp))
                StatisticalDetailsDrawer(
                    stats = entry.stats,
                    title = "${entry.weekdayShort} Details",
                    testTagPrefix = "wd_stats_${entry.weekdayShort.lowercase()}"
                )
            }
        }
    }
}

/**
 * Sub-Tab 3: Independent Daily Usage Duration Distribution + 14-Day Trend & Weekday Averages.
 */
fun LazyListScope.weeklyIndependentDistributionItems(
    state: IndependentDistributionUiState,
    customStart: String,
    customEnd: String,
    getAppIcon: (String) -> Drawable?,
    onSelectFilter: (DistributionHistoryFilter) -> Unit,
    onApplyCustomRange: (String, String) -> Unit,
    onOpenAppPicker: () -> Unit,
    onClearSelectedApp: () -> Unit,
    cumState: DistributionCumulativeCurveState = DistributionCumulativeCurveState(),
    screenTimeMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE,
    onSelectCumMetric: (AppCumulativeMetric) -> Unit = {},
    onSelectCumDataSub: (CumulativeVolumeMetric) -> Unit = {},
    onSelectCumTransport: (CumulativeTransportFilter) -> Unit = {}
) {
    item(key = "sec54_filter_card") {
        val tc = LocalTelemetryColors.current
        var showCustomDialog by remember { mutableStateOf(false) }

        TelemetryCard(
            borderColor = tc.amber.copy(alpha = 0.35f),
            contentPadding = PaddingValues(13.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Duration Distribution",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (state.startDate.isNotBlank() && state.endDate.isNotBlank()) {
                    QualityTag(
                        text = "${WeeklyCalendarUtils.formatShortDate(state.startDate)}–${WeeklyCalendarUtils.formatShortDate(state.endDate)}",
                        accent = tc.amber
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            val activeTimeFilter = remember(state.filter, customStart, customEnd) {
                TimeFilterState.fromDistributionFilter(state.filter, customStart, customEnd)
            }
            StandardTimeFilterBar(
                state = activeTimeFilter,
                onStateChange = { newState ->
                    val (mapped, s, e) = newState.toDistributionFilterAndRange()
                    if (mapped == DistributionHistoryFilter.CUSTOM) {
                        onApplyCustomRange(s, e)
                    } else {
                        onSelectFilter(mapped)
                    }
                },
                testTagPrefix = "sec54_filter",
                showNavigator = false
            )
        }
    }

    item(key = "sec54_cumulative_curve") {
        val tc = LocalTelemetryColors.current
        val devSeries = cumState.deviceSeries
        val appSeries = cumState.appSeries
        val hasSelectedApp = !cumState.selectedAppPkg.isNullOrBlank()

        if (cumState.isLoading || devSeries == null) {
            TelemetryCard(
                contentPadding = PaddingValues(16.dp),
                modifier = Modifier.testTag("sec54_cum_loading")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(18.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(tc.cardElevated)
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(204.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(tc.cardElevated)
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    repeat(3) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(tc.cardElevated)
                        )
                    }
                }
            }
        } else {
            val accent = when (cumState.metric) {
                AppCumulativeMetric.SCREEN_TIME -> tc.cyan
                AppCumulativeMetric.DATA_USED -> when (cumState.transport) {
                    CumulativeTransportFilter.WIFI -> tc.emerald
                    CumulativeTransportFilter.MOBILE -> tc.amber
                    CumulativeTransportFilter.ALL -> tc.cyan
                }
                AppCumulativeMetric.BATTERY_USED -> tc.amber
            }
            val compareAccent = tc.emerald
            val formatVal: (Double) -> String = remember(cumState.metric) {
                { v ->
                    when (cumState.metric) {
                        AppCumulativeMetric.SCREEN_TIME -> TimeAndFormatUtils.formatDurationSeconds(v.toLong())
                        AppCumulativeMetric.DATA_USED -> TimeAndFormatUtils.formatBytes(v.toLong())
                        AppCumulativeMetric.BATTERY_USED -> TimeAndFormatUtils.formatMah(v)
                    }
                }
            }
            val peakVal = remember(devSeries.totalValue, devSeries.ghostPoints) {
                maxOf(
                    devSeries.totalValue,
                    devSeries.ghostPoints.maxOfOrNull { it.cumulativeValue } ?: 0.0
                )
            }
            val (axisMax, ticks) = remember(peakVal, cumState.metric) {
                when (cumState.metric) {
                    AppCumulativeMetric.SCREEN_TIME -> CumulativeCurveEngine.computeDurationAxisTicks(peakVal.toLong())
                    AppCumulativeMetric.BATTERY_USED -> CumulativeCurveEngine.computeMahAxisTicks(peakVal)
                    AppCumulativeMetric.DATA_USED -> {
                        val safePeak = peakVal.coerceAtLeast(1024.0)
                        val step = safePeak / 4.0
                        val niceMax = step * 4.0
                        niceMax to List(5) { idx -> (niceMax - idx * step).coerceAtLeast(0.0) }
                    }
                }
            }
            val deltaSuffix = devSeries.deltaPct?.let { d ->
                val sign = if (d >= 0) "+" else ""
                " ($sign${String.format(Locale.US, "%.0f%%", d)})"
            }.orEmpty()
            val windowDays = remember(cumState.startDate, cumState.endDate) {
                if (cumState.startDate.isNotBlank() && cumState.endDate.isNotBlank()) {
                    WeeklyCalendarUtils.datesInInclusiveRange(cumState.startDate, cumState.endDate).size.coerceAtLeast(1)
                } else 0
            }
            val formatTick: (Double) -> String = remember(cumState.metric) {
                { v ->
                    when (cumState.metric) {
                        AppCumulativeMetric.SCREEN_TIME -> CumulativeCurveEngine.formatAxisDuration(v)
                        AppCumulativeMetric.BATTERY_USED -> CumulativeCurveEngine.formatAxisMah(v)
                        AppCumulativeMetric.DATA_USED -> TimeAndFormatUtils.formatBytes(v.toLong())
                    }
                }
            }
            val subLabel = when (cumState.metric) {
                AppCumulativeMetric.SCREEN_TIME -> if (screenTimeMode == ScreenTimeDisplayMode.FULL) {
                    "Device total • Measured + recovered screen time"
                } else {
                    "Device total • Measured screen time only"
                }
                AppCumulativeMetric.DATA_USED -> "${cumState.transport.label} • ${cumState.dataSubMetric.label}"
                AppCumulativeMetric.BATTERY_USED -> "Device discharge total (mAh)"
            }
            val startLbl = if (cumState.startDate.isNotBlank()) WeeklyCalendarUtils.formatShortDate(cumState.startDate) else ""
            val endLbl = if (cumState.endDate.isNotBlank()) WeeklyCalendarUtils.formatShortDate(cumState.endDate) else ""
            val appTotal = if (hasSelectedApp && appSeries != null) appSeries.totalValue.coerceAtMost(devSeries.totalValue) else 0.0
            val otherTotal = (devSeries.totalValue - appTotal).coerceAtLeast(0.0)
            val appSharePct = if (hasSelectedApp && devSeries.totalValue > 0.0) {
                ((appTotal / devSeries.totalValue) * 100.0).coerceIn(0.0, 100.0)
            } else 0.0
            val resetKey = "${cumState.filterKey}_${cumState.metric.key}_${cumState.dataSubMetric.key}_${cumState.transport.key}_${cumState.selectedAppPkg ?: "ALL"}"
            val sanitizedSeries = if (!devSeries.hasData) {
                devSeries.copy(emptyMessage = devSeries.emptyMessage ?: "No data in this window")
            } else devSeries

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CumulativeCurveCard(
                    title = if (hasSelectedApp && cumState.selectedAppName != null) {
                        "Total vs ${cumState.selectedAppName}"
                    } else {
                        "Cumulative Device Total"
                    },
                    subtitle = subLabel,
                    series = sanitizedSeries,
                    accentColor = accent,
                    yAxisTicks = ticks,
                    axisMax = axisMax,
                    formatValue = formatVal,
                    formatTick = formatTick,
                    endpointBadgeText = "${formatVal(devSeries.totalValue)}$deltaSuffix",
                    startAxisLabel = startLbl,
                    midAxisLabel = if (devSeries.isHourly) "Mid" else "",
                    endAxisLabel = endLbl,
                    testTagPrefix = "sec54_cum",
                    secondaryAccentColor = if (screenTimeMode == ScreenTimeDisplayMode.FULL && cumState.metric == AppCumulativeMetric.SCREEN_TIME) tc.amber else null,
                    secondarySeriesLabel = if (screenTimeMode == ScreenTimeDisplayMode.FULL && cumState.metric == AppCumulativeMetric.SCREEN_TIME) "Recovered" else null,
                    badgeText = if (hasSelectedApp) "${String.format(Locale.US, "%.0f%%", appSharePct)} share" else null,
                    footerHint = if (devSeries.ghostPoints.size >= 2 && windowDays > 0) {
                        "Dashed grey: prior ${windowDays}d • Tap/drag to inspect"
                    } else "Tap or drag curve to inspect date, cumulative & delta",
                    footerMeta = "${devSeries.points.size} pts",
                    resetKey = resetKey,
                    compareSeries = if (hasSelectedApp && appSeries != null && appSeries.hasData) appSeries else null,
                    compareAccentColor = if (hasSelectedApp) compareAccent else null,
                    primaryLabel = "Total",
                    compareLabel = cumState.selectedAppName ?: "App",
                    otherLabel = "Other apps",
                    headerControls = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Metric selector row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AppCumulativeMetric.entries.forEach { m ->
                                    WeeklyFilterChip(
                                        label = m.label,
                                        selected = cumState.metric == m,
                                        accent = accent,
                                        onClick = { onSelectCumMetric(m) },
                                        modifier = Modifier.testTag("sec54_cum_metric_${m.key}")
                                    )
                                }
                                if (cumState.hasEstimatedContribution) {
                                    EstimatedTag(modifier = Modifier.align(Alignment.CenterVertically))
                                }
                            }

                            if (cumState.metric == AppCumulativeMetric.DATA_USED) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    CumulativeVolumeMetric.entries.forEach { sub ->
                                        WeeklyFilterChip(
                                            label = sub.label,
                                            selected = cumState.dataSubMetric == sub,
                                            accent = tc.cyan,
                                            onClick = { onSelectCumDataSub(sub) },
                                            modifier = Modifier.testTag("sec54_cum_data_${sub.key}")
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    CumulativeTransportFilter.entries.forEach { tr ->
                                        val trAccent = when (tr) {
                                            CumulativeTransportFilter.WIFI -> tc.emerald
                                            CumulativeTransportFilter.MOBILE -> tc.amber
                                            CumulativeTransportFilter.ALL -> tc.cyan
                                        }
                                        WeeklyFilterChip(
                                            label = tr.label,
                                            selected = cumState.transport == tr,
                                            accent = trAccent,
                                            onClick = { onSelectCumTransport(tr) },
                                            modifier = Modifier.testTag("sec54_cum_transport_${tr.key}")
                                        )
                                    }
                                }
                            }

                            // Reuse App Contribution selector pill
                            CompactAppContributionSelector(
                                selectedAppPkg = cumState.selectedAppPkg,
                                selectedAppName = cumState.selectedAppName,
                                accent = compareAccent,
                                getAppIcon = getAppIcon,
                                onOpenPicker = onOpenAppPicker,
                                onClear = onClearSelectedApp
                            )

                            if (hasSelectedApp && appSeries != null && !appSeries.hasData && devSeries.hasData) {
                                Text(
                                    text = "Selected app has no data in this window.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = tc.amber,
                                    modifier = Modifier.testTag("sec54_cum_app_empty")
                                )
                            }

                            // 3-box summary row: This app / Other apps / Total
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SummaryMetricMiniBox(
                                    label = "This app",
                                    value = if (hasSelectedApp) formatVal(appTotal) else "All",
                                    accent = compareAccent,
                                    modifier = Modifier.weight(1f).testTag("sec54_cum_summary_app")
                                )
                                SummaryMetricMiniBox(
                                    label = "Other apps",
                                    value = if (hasSelectedApp) formatVal(otherTotal) else "—",
                                    accent = tc.textMuted,
                                    modifier = Modifier.weight(1f).testTag("sec54_cum_summary_other")
                                )
                                SummaryMetricMiniBox(
                                    label = "Total",
                                    value = formatVal(devSeries.totalValue),
                                    accent = accent,
                                    modifier = Modifier.weight(1f).testTag("sec54_cum_summary_total")
                                )
                            }
                        }
                    }
                )
            }
        }
    }

    val dist = state.result
    if (dist == null || dist.eligibleDaysCount == 0) {
        item(key = "sec54_empty") {
            TelemetryCard {
                EmptyTelemetryState(
                    icon = Icons.Filled.BarChart,
                    title = "No Eligible Days",
                    subtitle = "Choose a wider historical filter to view duration bands."
                )
            }
        }
        return
    }

    item(key = "sec54_summary") {
        val tc = LocalTelemetryColors.current
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UsageOverviewPipeCard(
                rows = listOf(
                    listOf(
                        UsagePipeCell(
                            icon = Icons.Filled.Schedule,
                            contentDescription = "Total screen time",
                            primaryText = formatDurationCompactHm(dist.totalScreenOnMs),
                            secondaryText = "total screen",
                            accent = tc.cyan
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.DateRange,
                            contentDescription = "Eligible days",
                            primaryText = "${dist.eligibleDaysCount}d",
                            secondaryText = "${dist.activeDaysCount} act • ${dist.confirmedZeroDaysCount} zero",
                            accent = tc.amber
                        ),
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.ShowChart,
                            contentDescription = "Daily mean",
                            primaryText = formatDurationCompactDouble(dist.averagePerEligibleDayMs),
                            secondaryText = "daily avg",
                            accent = tc.emerald
                        )
                    ),
                    listOf(
                        UsagePipeCell(
                            icon = Icons.Filled.Schedule,
                            contentDescription = "Daily median",
                            primaryText = formatDurationCompactDouble(dist.medianDailyMs),
                            secondaryText = "median",
                            accent = tc.cyan
                        ),
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Peak day",
                            primaryText = formatDurationCompactHm(dist.highestDayMs),
                            secondaryText = dist.highestDayDate?.let { WeeklyCalendarUtils.formatShortDate(it) } ?: "peak",
                            accent = tc.amber
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.CheckCircle,
                            contentDescription = "Lowest day",
                            primaryText = formatDurationCompactHm(dist.lowestDayMs),
                            secondaryText = "lowest",
                            accent = tc.emerald
                        )
                    )
                )
            )
            StatisticalDetailsDrawer(
                stats = dist.stats,
                title = "Distribution Statistical Details",
                testTagPrefix = "sec54_stats"
            )
        }
    }

    item(key = "sec54_12bands") {
        val tc = LocalTelemetryColors.current
        TelemetryCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "12 Daily Duration Bands",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                QualityTag(text = "${dist.bands.sumOf { it.dayCount }} days", accent = tc.amber)
            }
            Spacer(Modifier.height(10.dp))
            DurationDistributionBandList(distribution = dist, showAverageColumn = true)
        }
    }

    item(key = "sec54_cumulative_thresholds") {
        val tc = LocalTelemetryColors.current
        val thresholds = dist.cumulativeThresholds
        TelemetryCard(
            contentPadding = PaddingValues(15.dp),
            modifier = Modifier.testTag("sec54_cumulative_thresholds")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Cumulative Usage Thresholds (2h–24h)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Cumulative counts across ${dist.eligibleDaysCount} active day(s) in 2-hour steps",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
                QualityTag(text = "2h–24h", accent = tc.amber)
            }
            Spacer(Modifier.height(10.dp))

            if (thresholds.isEmpty() || dist.eligibleDaysCount == 0) {
                Text(
                    text = "Cumulative thresholds appear once active days are recorded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            } else {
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
    }

    item(key = "sec54_app_selector") {
        val tc = LocalTelemetryColors.current
        TelemetryCard(
            contentPadding = PaddingValues(14.dp),
            modifier = Modifier.testTag("sec54_app_contribution_card")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "App Contribution",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                QualityTag(
                    text = if (state.selectedAppPkg != null) "App + Combined" else "All Apps",
                    accent = tc.cyan
                )
            }
            Spacer(Modifier.height(8.dp))
            CompactAppContributionSelector(
                selectedAppPkg = state.selectedAppPkg,
                selectedAppName = state.selectedAppName,
                accent = tc.cyan,
                getAppIcon = getAppIcon,
                onOpenPicker = onOpenAppPicker,
                onClear = onClearSelectedApp
            )
        }
    }

    item(key = "sec54_14d_trend") {
        Recent14DayTrendCard(
            points = state.recent14Points,
            recent7DayAvgMs = state.recent7DayAvgMs,
            recent7DayDeltaPct = state.recent7DayDeltaPct,
            stateKey = "dist_${state.selectedAppPkg ?: "all"}",
            hasSelectedApp = state.selectedAppPkg != null,
            selectedAppName = state.selectedAppName,
            onRequestAppPicker = onOpenAppPicker
        )
    }

    state.weekdayAverage?.let { wdResult ->
        item(key = "sec54_weekday_avg") {
            AppWeekdayAverageCard(
                result = wdResult,
                selectedFilter = state.filter,
                customStart = customStart,
                customEnd = customEnd,
                onSelectFilter = onSelectFilter,
                onApplyCustomRange = onApplyCustomRange,
                showFilterChips = false,
                hasSelectedApp = state.selectedAppPkg != null,
                selectedAppName = state.selectedAppName,
                stateKey = "dist_${state.selectedAppPkg ?: "all"}",
                onRequestAppPicker = onOpenAppPicker
            )
        }
    }
}

@Composable
private fun SummaryMetricMiniBox(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tc.cardElevated)
            .border(0.8.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = tc.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
