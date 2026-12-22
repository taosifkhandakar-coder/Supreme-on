package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.MultiweekSpan
import com.example.domain.TrendDirection
import com.example.domain.UnusualUsageFlag
import com.example.domain.WeekWindowSummary
import com.example.domain.WeeklyComparisonSnapshot
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GuruHeroCard
import com.example.ui.components.HistoricalWeekPickerDialog
import com.example.ui.components.MultiweekTrendChart
import com.example.ui.components.QualityTag
import com.example.ui.components.StatKeyValueRow
import com.example.ui.components.TelemetryCard
import com.example.ui.components.UsageMultiRowPipeBox
import com.example.ui.components.UsagePipeCell
import com.example.ui.components.WeeklyBadgePill
import com.example.ui.components.WeeklyCustomRangeDialog
import com.example.ui.components.formatDurationCompactDouble
import com.example.ui.components.formatDurationCompactHm
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Sub-Tab 4: Weekly Comparison (Actual vs Matched-Week, Weekday Deviations, Multiweek Regression, Historical Extremes)
 * in the compact Usage-tab pipe card aesthetic.
 */
fun LazyListScope.weeklyComparisonItems(
    snapshot: WeeklyComparisonSnapshot?,
    historicalWeeks: List<WeekWindowSummary>,
    multiweekSpan: MultiweekSpan,
    multiweekCustomStart: String,
    multiweekCustomEnd: String,
    onSelectBaselineWeek: (String?) -> Unit,
    onSelectMultiweekSpan: (MultiweekSpan) -> Unit,
    onApplyMultiweekCustomRange: (String, String) -> Unit
) {
    if (snapshot == null) {
        item(key = "cmp_loading") {
            TelemetryCard {
                EmptyTelemetryState(
                    icon = Icons.AutoMirrored.Filled.CompareArrows,
                    title = "Loading Comparison",
                    subtitle = "Preparing weekly & matched-weekday figures."
                )
            }
        }
        return
    }

    item(key = "cmp_header_actual_vs_matched") {
        val tc = LocalTelemetryColors.current
        var showBasePicker by remember { mutableStateOf(false) }
        val target = snapshot.targetWeek
        val base = snapshot.baselineWeek
        val matched = snapshot.matchedComparison

        val diffText = snapshot.actualTotalDiffMs?.let { d ->
            val sign = if (d >= 0) "+" else "-"
            val pctStr = snapshot.actualTotalPctChange?.let { String.format(Locale.US, " %+.0f%%", it) } ?: ""
            "$sign${formatDurationCompactHm(abs(d))}$pctStr"
        } ?: "—"
        val diffTint = if ((snapshot.actualTotalDiffMs ?: 0L) > 0) tc.coral else tc.emerald

        val matchedDiffStr = matched.absoluteAvgDiffMs?.let { d ->
            val sign = if (d >= 0) "+" else "-"
            val pctStr = matched.percentageChange?.let { String.format(Locale.US, " %+.0f%%", it) } ?: ""
            "$sign${formatDurationCompactHm(abs(d).roundToLong())}/d$pctStr"
        } ?: "—"
        val matchedDiffTint = if ((matched.absoluteAvgDiffMs ?: 0.0) > 0) tc.coral else tc.emerald

        GuruHeroCard(accent = tc.cyan, contentPadding = PaddingValues(15.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Week Comparison",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${target.label} vs ${base.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.textMuted
                    )
                }
                WeeklyFilterChip(
                    label = "Change Base",
                    selected = false,
                    accent = tc.cyan,
                    onClick = { showBasePicker = true },
                    modifier = Modifier.testTag("cmp_pick_baseline_week")
                )
            }

            if (snapshot.isIncompleteComparison) {
                Spacer(Modifier.height(6.dp))
                QualityTag(
                    text = "${target.eligibleDaysCount}/7 vs ${base.eligibleDaysCount}/7 days",
                    accent = tc.amber
                )
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "Actual Recorded Totals",
                style = MaterialTheme.typography.labelMedium,
                color = tc.textMuted
            )
            Spacer(Modifier.height(6.dp))
            UsageMultiRowPipeBox(
                rows = listOf(
                    listOf(
                        UsagePipeCell(
                            icon = Icons.Filled.Schedule,
                            contentDescription = "Selected week total",
                            primaryText = formatDurationCompactHm(target.totalScreenOnMs),
                            secondaryText = "selected (${target.eligibleDaysCount}d)",
                            accent = tc.cyan
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.CalendarMonth,
                            contentDescription = "Baseline week total",
                            primaryText = formatDurationCompactHm(base.totalScreenOnMs),
                            secondaryText = "baseline (${base.eligibleDaysCount}d)",
                            accent = tc.appForeground
                        ),
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Total difference",
                            primaryText = diffText,
                            secondaryText = "total diff",
                            accent = diffTint,
                            available = snapshot.actualTotalDiffMs != null
                        )
                    )
                )
            )

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Matched Weekdays",
                    style = MaterialTheme.typography.labelMedium,
                    color = tc.emerald
                )
                QualityTag(text = "${matched.comparableDaysCount} common", accent = tc.emerald)
            }
            Spacer(Modifier.height(6.dp))
            if (matched.comparableDaysCount > 0) {
                UsageMultiRowPipeBox(
                    rows = listOf(
                        listOf(
                            UsagePipeCell(
                                icon = Icons.Filled.Schedule,
                                contentDescription = "Selected matched average",
                                primaryText = "${formatDurationCompactDouble(matched.targetMatchedAvgMs)}/d",
                                secondaryText = "selected",
                                accent = tc.cyan
                            ),
                            UsagePipeCell(
                                icon = Icons.Filled.DateRange,
                                contentDescription = "Baseline matched average",
                                primaryText = "${formatDurationCompactDouble(matched.baselineMatchedAvgMs)}/d",
                                secondaryText = "baseline",
                                accent = tc.appForeground
                            ),
                            UsagePipeCell(
                                icon = Icons.AutoMirrored.Filled.TrendingUp,
                                contentDescription = "Matched daily delta",
                                primaryText = matchedDiffStr,
                                secondaryText = "matched diff",
                                accent = matchedDiffTint,
                                available = matched.absoluteAvgDiffMs != null
                            )
                        )
                    )
                )
            } else {
                Text(
                    text = "No overlapping eligible weekdays.",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
            }
        }

        if (showBasePicker) {
            HistoricalWeekPickerDialog(
                title = "Select Baseline Week",
                weeks = historicalWeeks.filter { it.weekStartDate != target.weekStartDate },
                selectedWeekStart = base.weekStartDate,
                onSelect = { onSelectBaselineWeek(it) },
                onDismiss = { showBasePicker = false }
            )
        }
    }

    // Weekday-to-Weekday + Leave-One-Out Deviation
    item(key = "cmp_weekday_pairs") {
        val tc = LocalTelemetryColors.current
        TelemetryCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Weekday Comparison",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                QualityTag(text = "Tap for Z-score", accent = tc.cyan)
            }
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                snapshot.weekdayPairs.forEach { pair ->
                    var expanded by remember(pair.targetDay.localDate) { mutableStateOf(false) }
                    val dev = pair.historicalDeviation
                    val flagTint = when (dev?.unusualFlag) {
                        UnusualUsageFlag.UNUSUALLY_HIGH -> tc.coral
                        UnusualUsageFlag.UNUSUALLY_LOW -> tc.emerald
                        else -> tc.textMuted
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(tc.cardElevated.copy(alpha = 0.65f))
                            .border(0.7.dp, tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                            .clickable { expanded = !expanded }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = pair.weekdayShort,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (dev?.unusualFlag == UnusualUsageFlag.UNUSUALLY_HIGH || dev?.unusualFlag == UnusualUsageFlag.UNUSUALLY_LOW) {
                                    WeeklyBadgePill(dev.unusualFlag.label, flagTint)
                                }
                            }
                            Text(
                                text = "${if (pair.targetDay.isEligibleObservation) formatDurationCompactHm(pair.targetDay.screenOnMs) else pair.targetDay.status.label.take(4)} vs ${if (pair.baselineDay.isEligibleObservation) formatDurationCompactHm(pair.baselineDay.screenOnMs) else pair.baselineDay.status.label.take(4)}",
                                style = MonoValueSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = pair.deltaMs?.let { d -> "${if (d >= 0) "+" else "-"}${formatDurationCompactHm(abs(d))}" } ?: "—",
                                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                                color = when {
                                    pair.deltaMs == null -> tc.textMuted
                                    pair.deltaMs > 0 -> tc.coral
                                    pair.deltaMs < 0 -> tc.emerald
                                    else -> tc.textMuted
                                }
                            )
                            Icon(
                                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = null,
                                tint = tc.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        AnimatedVisibility(visible = expanded) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.4f))
                                Text(
                                    text = "${pair.targetDay.localDate} (${pair.targetDay.status.label}) vs ${pair.baselineDay.localDate} (${pair.baselineDay.status.label})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = tc.textMuted
                                )
                                if (dev != null && dev.historicalSampleCount > 0) {
                                    StatKeyValueRow(
                                        "Prior ${pair.weekdayShort} Mean (n=${dev.historicalSampleCount})",
                                        formatDurationCompactDouble(dev.historicalMeanMs)
                                    )
                                    StatKeyValueRow(
                                        "Historical Delta",
                                        dev.deltaMs?.let { d -> "${if (d >= 0) "+" else "-"}${formatDurationCompactHm(abs(d).roundToLong())}" } ?: "—"
                                    )
                                    StatKeyValueRow(
                                        "Z-Score",
                                        dev.zScore?.let { String.format(Locale.US, "%+.2f SD", it) } ?: "Needs n ≥ 3"
                                    )
                                    if (dev.lowerFenceMs != null && dev.upperFenceMs != null) {
                                        StatKeyValueRow(
                                            "IQR Range",
                                            "${formatDurationCompactDouble(dev.lowerFenceMs)} – ${formatDurationCompactDouble(dev.upperFenceMs)}"
                                        )
                                    }
                                } else {
                                    Text(
                                        text = "Insufficient prior ${pair.weekdayShort} observations.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tc.textMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Multiweek Trends, Moving Averages & OLS Linear Regression
    item(key = "cmp_multiweek_trends") {
        val tc = LocalTelemetryColors.current
        var showMa4 by remember { mutableStateOf(true) }
        var showMa8 by remember { mutableStateOf(false) }
        var showMa12 by remember { mutableStateOf(false) }
        var showCustomDialog by remember { mutableStateOf(false) }
        val trend = snapshot.linearTrend

        val dirAccent = when (trend.direction) {
            TrendDirection.INCREASING -> tc.coral
            TrendDirection.DECREASING -> tc.emerald
            else -> tc.textMuted
        }

        TelemetryCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, tint = tc.cyan, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Multiweek Trends",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                QualityTag(text = trend.direction.label, accent = dirAccent)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MultiweekSpan.entries.forEach { sp ->
                    WeeklyFilterChip(
                        label = sp.label,
                        selected = multiweekSpan == sp,
                        accent = tc.cyan,
                        onClick = {
                            if (sp == MultiweekSpan.CUSTOM) showCustomDialog = true else onSelectMultiweekSpan(sp)
                        },
                        modifier = Modifier.testTag("cmp_span_${sp.name.lowercase()}")
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WeeklyFilterChip("4w MA", showMa4, tc.emerald, { showMa4 = !showMa4 })
                WeeklyFilterChip("8w MA", showMa8, tc.mobile, { showMa8 = !showMa8 })
                WeeklyFilterChip("12w MA", showMa12, tc.coral, { showMa12 = !showMa12 })
            }
            Spacer(Modifier.height(10.dp))
            if (snapshot.multiweekPoints.isEmpty()) {
                Text("No weeks in selected span.", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
            } else {
                MultiweekTrendChart(
                    points = snapshot.multiweekPoints,
                    linearTrend = trend,
                    showMa4 = showMa4,
                    showMa8 = showMa8,
                    showMa12 = showMa12
                )
            }

            Spacer(Modifier.height(10.dp))
            UsageMultiRowPipeBox(
                rows = listOf(
                    listOf(
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Trend slope",
                            primaryText = trend.slopePerWeek?.let { String.format(Locale.US, "%+.1fm/w", it / 60_000.0) } ?: "—",
                            secondaryText = "OLS slope",
                            accent = dirAccent,
                            available = trend.slopePerWeek != null
                        ),
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.ShowChart,
                            contentDescription = "R squared fit",
                            primaryText = trend.rSquared?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                            secondaryText = "R² fit",
                            accent = tc.cyan,
                            available = trend.rSquared != null
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.DateRange,
                            contentDescription = "Complete weeks used",
                            primaryText = "${trend.completeWeeksUsed}w",
                            secondaryText = "complete",
                            accent = tc.amber
                        )
                    )
                )
            )
            trend.cautionNote?.let { note ->
                Spacer(Modifier.height(4.dp))
                Text(note, style = MaterialTheme.typography.labelSmall, color = tc.amber)
            }
        }

        if (showCustomDialog) {
            WeeklyCustomRangeDialog(
                title = "Multiweek Custom Range",
                initialStart = multiweekCustomStart,
                initialEnd = multiweekCustomEnd,
                onApply = onApplyMultiweekCustomRange,
                onDismiss = { showCustomDialog = false }
            )
        }
    }

    // Historical Extremes
    item(key = "cmp_historical_extremes") {
        val tc = LocalTelemetryColors.current
        val ex = snapshot.extremes
        TelemetryCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Historical Extremes",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                QualityTag(text = "${ex.completeWeeksEvaluated} complete wks", accent = tc.cyan)
            }
            Spacer(Modifier.height(8.dp))
            if (ex.completeWeeksEvaluated == 0) {
                Text(
                    text = "Populates after at least one complete Sat–Fri week.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            } else {
                UsageMultiRowPipeBox(
                    rows = listOf(
                        listOf(
                            UsagePipeCell(
                                icon = Icons.AutoMirrored.Filled.TrendingUp,
                                contentDescription = "Highest complete week",
                                primaryText = ex.highestCompleteWeek?.let { formatDurationCompactHm(it.totalScreenOnMs) } ?: "—",
                                secondaryText = ex.highestCompleteWeek?.label ?: "peak wk",
                                accent = tc.amber,
                                available = ex.highestCompleteWeek != null
                            ),
                            UsagePipeCell(
                                icon = Icons.Filled.CheckCircle,
                                contentDescription = "Lowest complete week",
                                primaryText = ex.lowestCompleteWeek?.let { formatDurationCompactHm(it.totalScreenOnMs) } ?: "—",
                                secondaryText = ex.lowestCompleteWeek?.label ?: "needs ≥2 wks",
                                accent = tc.emerald,
                                available = ex.lowestCompleteWeek != null
                            )
                        ),
                        listOf(
                            UsagePipeCell(
                                icon = Icons.AutoMirrored.Filled.TrendingUp,
                                contentDescription = "Largest weekly increase",
                                primaryText = ex.largestIncreaseWeek?.let { (_, d) -> "+${formatDurationCompactHm(d.roundToLong())}/d" } ?: "—",
                                secondaryText = ex.largestIncreaseWeek?.first?.label ?: "max rise",
                                accent = tc.coral,
                                available = ex.largestIncreaseWeek != null
                            ),
                            UsagePipeCell(
                                icon = Icons.Filled.DateRange,
                                contentDescription = "Largest weekly decrease",
                                primaryText = ex.largestDecreaseWeek?.let { (_, d) -> "-${formatDurationCompactHm(abs(d).roundToLong())}/d" } ?: "—",
                                secondaryText = ex.largestDecreaseWeek?.first?.label ?: "max drop",
                                accent = tc.emerald,
                                available = ex.largestDecreaseWeek != null
                            )
                        )
                    )
                )
            }
        }
    }
}
