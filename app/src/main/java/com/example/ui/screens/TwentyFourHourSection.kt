package com.example.ui.screens

import android.graphics.drawable.Drawable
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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
import com.example.domain.App24hContributionHourBucket
import com.example.domain.App24hContributionOverlay
import com.example.domain.MetricProfileHourBucket
import com.example.domain.MetricTimelineHourEntry
import com.example.domain.MetricTotalHourlyTimeline
import com.example.domain.MetricTwentyFourHourProfile
import com.example.domain.SelectedApp24hAnalyticsSummary
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.domain.TwentyFourHourSelectableApp
import com.example.domain.UsageMetricFilter
import com.example.ui.components.AppIconBadge
import com.example.ui.components.BatteryProgressBar
import com.example.ui.components.LegendDot
import com.example.ui.components.QualityTag
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryCard
import com.example.ui.components.UsageMultiRowPipeBox
import com.example.ui.components.UsagePipeCell
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

private fun formatMetricValue(metric: UsageMetricFilter, value: Double): String = when (metric) {
    UsageMetricFilter.TIME, UsageMetricFilter.ALL -> TimeAndFormatUtils.formatDurationSeconds(value.toLong())
    UsageMetricFilter.BATTERY_USED -> TimeAndFormatUtils.formatMah(value)
    UsageMetricFilter.NETWORK_USED -> TimeAndFormatUtils.formatBytes(value.toLong())
}

@Composable
private fun metricAccentColor(metric: UsageMetricFilter): Color {
    val tc = LocalTelemetryColors.current
    return when (metric) {
        UsageMetricFilter.TIME -> tc.cyan
        UsageMetricFilter.BATTERY_USED -> tc.amber
        UsageMetricFilter.NETWORK_USED -> tc.networkTotal
        UsageMetricFilter.ALL -> tc.emerald
    }
}

private fun formatShortFilterDayLabel(localDate: String, todayStr: String, yesterdayStr: String): String = when (localDate) {
    todayStr -> "Today (${localDate.substring(5)})"
    yesterdayStr -> "Yest (${localDate.substring(5)})"
    else -> localDate.substring(5)
}

fun LazyListScope.twentyFourHourSectionItems(
    metric: UsageMetricFilter,
    profile: MetricTwentyFourHourProfile,
    timeline: MetricTotalHourlyTimeline,
    availableDates: List<String>,
    selectedDates: Set<String>?,
    selectedProfileHour: Int?,
    onSelectProfileHour: (Int) -> Unit,
    onToggleDate: (String) -> Unit,
    onSelectAllDays: () -> Unit,
    onClearDays: () -> Unit,
    onSelectPresetDates: (Set<String>) -> Unit,
    onOpenRangeDatePicker: () -> Unit,
    onOpenAppDetail: (String) -> Unit,
    getAppIcon: (String) -> Drawable?,
    selectedAppPkg: String? = null,
    selectedAppLabel: String? = null,
    appContribution: App24hContributionOverlay? = null,
    appSummary: SelectedApp24hAnalyticsSummary? = null,
    onOpenAppPicker: () -> Unit = {},
    onClearAppSelection: () -> Unit = {}
) {
    item(key = "24h_unified_day_filter") {
        val tc = LocalTelemetryColors.current
        val accent = metricAccentColor(metric)
        val todayStr = TimeAndFormatUtils.todayLocalDate()
        val yesterdayStr = TwentyFourHourAnalyticsEngine.shiftLocalDate(todayStr, -1)
        val last7Start = TwentyFourHourAnalyticsEngine.shiftLocalDate(todayStr, -6)
        val last7Available = availableDates.filter { it in last7Start..todayStr }.toSet()
        val activeSet = selectedDates ?: availableDates.toSet()
        val isAllSelected = selectedDates == null || (availableDates.isNotEmpty() && activeSet.size == availableDates.size)
        val isTodaySelected = activeSet == setOf(todayStr) && availableDates.contains(todayStr)
        val isYesterdaySelected = activeSet == setOf(yesterdayStr) && availableDates.contains(yesterdayStr)
        val isLast7Selected = last7Available.isNotEmpty() && activeSet == last7Available && !isAllSelected

        TelemetryCard(
            borderColor = accent.copy(alpha = 0.40f),
            contentPadding = PaddingValues(14.dp),
            modifier = Modifier.testTag("24h_unified_day_filter")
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
                    Icon(Icons.Filled.FilterList, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    Column {
                        Text("Participating Days Filter", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (isAllSelected) {
                                "All ${availableDates.size} recorded day(s) active across 24H tabs"
                            } else {
                                "${activeSet.size} of ${availableDates.size} recorded day(s) participating"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(
                        onClick = onSelectAllDays,
                        enabled = availableDates.isNotEmpty() && !isAllSelected,
                        modifier = Modifier.testTag("24h_filter_all_btn")
                    ) {
                        Text("All", style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(
                        onClick = onClearDays,
                        enabled = activeSet.isNotEmpty(),
                        modifier = Modifier.testTag("24h_filter_clear_btn")
                    ) {
                        Text("Clear", style = MaterialTheme.typography.labelSmall, color = tc.coral)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = isAllSelected,
                    onClick = onSelectAllDays,
                    label = { Text("All Days", style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accent.copy(alpha = 0.2f),
                        selectedLabelColor = accent
                    ),
                    modifier = Modifier.testTag("24h_preset_all")
                )
                if (availableDates.contains(todayStr)) {
                    FilterChip(
                        selected = isTodaySelected,
                        onClick = { onSelectPresetDates(setOf(todayStr)) },
                        label = { Text("Today", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.2f),
                            selectedLabelColor = accent
                        ),
                        modifier = Modifier.testTag("24h_preset_today")
                    )
                }
                if (availableDates.contains(yesterdayStr)) {
                    FilterChip(
                        selected = isYesterdaySelected,
                        onClick = { onSelectPresetDates(setOf(yesterdayStr)) },
                        label = { Text("Yesterday", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.2f),
                            selectedLabelColor = accent
                        ),
                        modifier = Modifier.testTag("24h_preset_yesterday")
                    )
                }
                if (last7Available.isNotEmpty()) {
                    FilterChip(
                        selected = isLast7Selected,
                        onClick = { onSelectPresetDates(last7Available) },
                        label = { Text("Last 7D", style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accent.copy(alpha = 0.2f),
                            selectedLabelColor = accent
                        ),
                        modifier = Modifier.testTag("24h_preset_last7")
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = onOpenRangeDatePicker,
                    leadingIcon = {
                        Icon(Icons.Filled.DateRange, contentDescription = null, modifier = Modifier.size(15.dp))
                    },
                    label = { Text("Pick Range", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("24h_preset_pick_range")
                )
            }

            if (availableDates.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Tap individual days to include or exclude them:",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availableDates.forEach { date ->
                        val included = activeSet.contains(date)
                        FilterChip(
                            selected = included,
                            onClick = { onToggleDate(date) },
                            leadingIcon = if (included) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            } else null,
                            label = {
                                Text(
                                    text = formatShortFilterDayLabel(date, todayStr, yesterdayStr),
                                    style = MonoValueSmall.copy(fontSize = 11.sp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = tc.emerald.copy(alpha = 0.18f),
                                selectedLabelColor = tc.emerald,
                                selectedLeadingIconColor = tc.emerald
                            ),
                            modifier = Modifier.testTag("24h_day_chip_$date")
                        )
                    }
                }
            }

            if (activeSet.isEmpty() && availableDates.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tc.amber.copy(alpha = 0.12f))
                        .border(0.8.dp, tc.amber.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = tc.amber, modifier = Modifier.size(16.dp))
                    Text(
                        text = "No days selected. Select at least one day or tap All Days to view 24-hour analytics.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }

    item(key = "24h_profile_summary") {
        val tc = LocalTelemetryColors.current
        val accent = metricAccentColor(metric)
        TelemetryCard {
            val recordedDayCount = if (profile.detailedHourlyDaysCount + profile.dailyOnlyDatesCount == 0) {
                0
            } else {
                profile.totalCalendarDays
            }
            val rangeLabel = if (profile.startDate == profile.endDate) {
                profile.startDate
            } else {
                "${profile.startDate} → ${profile.endDate}"
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (metric) {
                            UsageMetricFilter.TIME -> "24-Hour Screen-Time Profile"
                            UsageMetricFilter.BATTERY_USED -> "24-Hour Battery Usage Profile"
                            UsageMetricFilter.NETWORK_USED -> "24-Hour Network Usage Profile"
                            UsageMetricFilter.ALL -> "24-Hour All-Metrics Profile"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (recordedDayCount == 0) {
                            when (metric) {
                                UsageMetricFilter.TIME -> "No recorded screen-time days yet"
                                UsageMetricFilter.BATTERY_USED -> "No recorded battery consumption days yet"
                                UsageMetricFilter.NETWORK_USED -> "No recorded network usage days yet"
                                UsageMetricFilter.ALL -> "No recorded usage, battery, or network days yet"
                            }
                        } else {
                            val noun = when (metric) {
                                UsageMetricFilter.TIME -> "screen-time pattern"
                                UsageMetricFilter.BATTERY_USED -> "battery drain pattern"
                                UsageMetricFilter.NETWORK_USED -> "network traffic pattern"
                                UsageMetricFilter.ALL -> "time, battery & network pattern"
                            }
                            "Typical daily $noun across $recordedDayCount active day${if (recordedDayCount == 1) "" else "s"} ($rangeLabel)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
                QualityTag("${recordedDayCount}d", accent)
            }

            Spacer(Modifier.height(10.dp))
            CompactAppContributionSelector(
                selectedAppPkg = selectedAppPkg,
                selectedAppName = appContribution?.appName ?: selectedAppLabel,
                accent = accent,
                getAppIcon = getAppIcon,
                onOpenPicker = onOpenAppPicker,
                onClear = onClearAppSelection
            )

            Spacer(Modifier.height(12.dp))

            val summaryPipeRows: List<List<UsagePipeCell>> = if (metric == UsageMetricFilter.ALL) {
                listOf(
                    listOf(
                        UsagePipeCell(
                            icon = Icons.Filled.Schedule,
                            contentDescription = "Average daily time",
                            primaryText = "${TimeAndFormatUtils.formatDurationSeconds(profile.avgDailyTimeMs.toLong())}/d",
                            secondaryText = "${recordedDayCount}d",
                            accent = tc.cyan
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.BatteryStd,
                            contentDescription = "Average daily battery",
                            primaryText = "${TimeAndFormatUtils.formatMah(profile.avgDailyBatteryMah)}/d",
                            accent = tc.amber
                        )
                    ),
                    listOf(
                        UsagePipeCell(
                            icon = Icons.Filled.DataUsage,
                            contentDescription = "Average daily network",
                            primaryText = "${TimeAndFormatUtils.formatBytes(profile.avgDailyNetworkBytes.toLong())}/d",
                            accent = tc.networkTotal
                        ),
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Peak hour",
                            primaryText = profile.peakHourIntervalLabel ?: "—",
                            secondaryText = profile.peakHour?.let {
                                TimeAndFormatUtils.formatDurationSeconds(profile.peakHourAverageValue.toLong())
                            },
                            accent = tc.amber,
                            available = profile.peakHour != null
                        )
                    )
                )
            } else {
                val avgIcon = when (metric) {
                    UsageMetricFilter.TIME, UsageMetricFilter.ALL -> Icons.Filled.Schedule
                    UsageMetricFilter.BATTERY_USED -> Icons.Filled.BatteryStd
                    UsageMetricFilter.NETWORK_USED -> Icons.Filled.DataUsage
                }
                listOf(
                    listOf(
                        UsagePipeCell(
                            icon = avgIcon,
                            contentDescription = "Daily average",
                            primaryText = "${formatMetricValue(metric, profile.averageDailyValue)}/d",
                            secondaryText = rangeLabel,
                            accent = accent
                        ),
                        UsagePipeCell(
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            contentDescription = "Peak hour",
                            primaryText = profile.peakHourIntervalLabel ?: "—",
                            secondaryText = profile.peakHour?.let {
                                formatMetricValue(metric, profile.peakHourAverageValue)
                            },
                            accent = tc.amber,
                            available = profile.peakHour != null
                        )
                    )
                )
            }
            UsageMultiRowPipeBox(rows = summaryPipeRows)

            if (profile.dailyOnlyDatesCount > 0) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tc.amber.copy(alpha = 0.10f))
                        .border(0.8.dp, tc.amber.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = tc.amber, modifier = Modifier.size(16.dp))
                    Text(
                        text = "${profile.dailyOnlyDatesCount} older day(s) contain daily-only totals without hourly breakdown and are not guessed into clock hours.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Profile24HourBarChart(
                metric = metric,
                scaleMaxHourlyValue = profile.scaleMaxHourlyValue,
                hours = profile.hours,
                contributionHours = appContribution?.hours,
                selectedAppName = appContribution?.appName,
                selectedHour = selectedProfileHour,
                onSelectHour = onSelectProfileHour
            )
        }
    }

    if (appSummary != null && appContribution != null) {
        item(key = "24h_selected_app_summary_${appSummary.packageName}_${metric.name}") {
            SelectedApp24hAnalyticsCard(
                summary = appSummary,
                iconDrawable = getAppIcon(appSummary.packageName),
                onOpenAppDetail = { onOpenAppDetail(appSummary.packageName) }
            )
        }
    }

    item(key = "24h_profile_rows_card") {
        val tc = LocalTelemetryColors.current
        val accent = metricAccentColor(metric)
        TelemetryCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = when (metric) {
                            UsageMetricFilter.TIME -> "Hourly Time Averages (00:00–24:00)"
                            UsageMetricFilter.BATTERY_USED -> "Hourly Battery Averages (00:00–24:00)"
                            UsageMetricFilter.NETWORK_USED -> "Hourly Network Averages (00:00–24:00)"
                            UsageMetricFilter.ALL -> "Hourly Averages — All Metrics"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = when (metric) {
                            UsageMetricFilter.TIME -> "Scale: 60 min max per clock hour"
                            UsageMetricFilter.BATTERY_USED -> "Peak: ${TimeAndFormatUtils.formatMah(profile.scaleMaxHourlyValue)}/d"
                            UsageMetricFilter.NETWORK_USED -> "Peak: ${TimeAndFormatUtils.formatBytes(profile.scaleMaxHourlyValue.toLong())}/d"
                            UsageMetricFilter.ALL -> "Primary bar scale: 60m capacity"
                        },
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = tc.textMuted
                    )
                }
                QualityTag(text = "24 hrs", accent = accent)
            }
            Spacer(Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                profile.hours.forEachIndexed { idx, bucket ->
                    val appBucket = appContribution?.hours?.getOrNull(idx)
                    ProfileHourRow(
                        metric = metric,
                        bucket = bucket,
                        appBucket = appBucket,
                        isSelected = selectedProfileHour == bucket.hourOfDay,
                        onClick = { onSelectProfileHour(bucket.hourOfDay) }
                    )
                }
            }
        }
    }

    item(key = "24h_timeline_summary_header") {
        val tc = LocalTelemetryColors.current
        val accent = metricAccentColor(metric)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(
                title = when (metric) {
                    UsageMetricFilter.TIME -> "Total Hourly Screen-Time"
                    UsageMetricFilter.BATTERY_USED -> "Total Hourly Battery Used"
                    UsageMetricFilter.NETWORK_USED -> "Total Hourly Network Used"
                    UsageMetricFilter.ALL -> "Total Hourly All-Metrics"
                },
                subtitle = "Selected ${timeline.dayCount} day(s) • Top 3 apps shown per clock hour"
            )
            TelemetryCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (timeline.dayCount == 0) {
                            "No days selected"
                        } else if (timeline.startDate == timeline.endDate) {
                            timeline.startDate
                        } else {
                            "${timeline.dayCount} participating days (${timeline.startDate} .. ${timeline.endDate})"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (metric == UsageMetricFilter.ALL) {
                            "${TimeAndFormatUtils.formatDurationSeconds(timeline.totalTimeMs.toLong())} • ${TimeAndFormatUtils.formatMah(timeline.totalBatteryMah)} • ${TimeAndFormatUtils.formatBytes(timeline.totalNetworkBytes.toLong())}"
                        } else {
                            formatMetricValue(metric, timeline.totalValue)
                        },
                        style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.5.sp),
                        color = accent
                    )
                }
                if (timeline.isDailyOnlyRecord) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(tc.amber.copy(alpha = 0.12f))
                            .border(1.dp, tc.amber.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = tc.amber, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Daily-only historical record: ${formatMetricValue(metric, timeline.dailyOnlyRecordedTotalValue)} recorded, with no granular hourly buckets available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }

    items(timeline.hours, key = { "24h_tl_hour_${metric.name}_${timeline.startDate}_${timeline.endDate}_${timeline.dayCount}_${it.hourOfDay}" }) { entry ->
        TimelineHourCard(
            metric = metric,
            entry = entry,
            dayCount = timeline.dayCount,
            onOpenAppDetail = onOpenAppDetail,
            getAppIcon = getAppIcon
        )
    }
}

@Composable
fun CompactAppContributionSelector(
    selectedAppPkg: String?,
    selectedAppName: String?,
    accent: Color,
    getAppIcon: (String) -> Drawable?,
    onOpenPicker: () -> Unit,
    onClear: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val highlight = if (selectedAppPkg != null) accent else tc.cardBorder
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selectedAppPkg != null) accent.copy(alpha = 0.10f) else tc.cardElevated)
            .border(0.9.dp, highlight.copy(alpha = if (selectedAppPkg != null) 0.55f else 0.9f), RoundedCornerShape(12.dp))
            .clickable(onClick = onOpenPicker)
            .padding(start = 10.dp, end = if (selectedAppPkg != null) 2.dp else 10.dp, top = 4.dp, bottom = 4.dp)
            .testTag("24h_app_selector_button"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (selectedAppPkg != null) {
                AppIconBadge(
                    drawable = getAppIcon(selectedAppPkg),
                    appName = selectedAppName ?: selectedAppPkg,
                    sizeDp = 24
                )
            } else {
                Icon(
                    imageVector = Icons.Filled.Apps,
                    contentDescription = "All apps",
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = if (selectedAppPkg != null) {
                    "App Contribution: ${selectedAppName ?: selectedAppPkg}"
                } else {
                    "App Contribution: All Apps"
                },
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                color = if (selectedAppPkg != null) MaterialTheme.colorScheme.onSurface else tc.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = "Select app contribution",
                tint = tc.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }
        if (selectedAppPkg != null) {
            IconButton(
                onClick = onClear,
                modifier = Modifier.testTag("24h_app_selector_clear")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Reset to All Apps",
                    tint = tc.textMuted,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun Profile24HourBarChart(
    metric: UsageMetricFilter,
    scaleMaxHourlyValue: Double,
    hours: List<MetricProfileHourBucket>,
    contributionHours: List<App24hContributionHourBucket>? = null,
    selectedAppName: String? = null,
    selectedHour: Int?,
    onSelectHour: (Int) -> Unit
) {
    val tc = LocalTelemetryColors.current
    val accent = metricAccentColor(metric)
    val appBarColor = when (metric) {
        UsageMetricFilter.BATTERY_USED -> tc.amber
        UsageMetricFilter.NETWORK_USED -> tc.networkTotal
        UsageMetricFilter.TIME, UsageMetricFilter.ALL -> tc.cyan
    }
    val otherBarColor = tc.textMuted.copy(alpha = 0.50f)
    val selectedBarColor = if (metric == UsageMetricFilter.BATTERY_USED) tc.cyan else tc.amber
    val hasAppOverlay = !contributionHours.isNullOrEmpty()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasAppOverlay) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).padding(end = 6.dp)
                ) {
                    LegendDot(color = appBarColor, label = "Selected App")
                    LegendDot(color = otherBarColor, label = "Other Apps")
                    LegendDot(color = tc.emerald, label = "Peak")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LegendDot(color = accent, label = if (metric == UsageMetricFilter.ALL) "Time Avg" else "Hourly Avg")
                    LegendDot(color = tc.emerald, label = "Peak Hour")
                }
            }
            val yLabel = when (metric) {
                UsageMetricFilter.TIME -> "Y-axis: 0–60 min"
                UsageMetricFilter.BATTERY_USED -> "Y-axis: 0–${TimeAndFormatUtils.formatMah(scaleMaxHourlyValue)}"
                UsageMetricFilter.NETWORK_USED -> "Y-axis: 0–${TimeAndFormatUtils.formatBytes(scaleMaxHourlyValue.toLong())}"
                UsageMetricFilter.ALL -> "Primary bars: 0–60m time"
            }
            Text(yLabel, style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.textMuted)
        }

        val haptics = LocalHapticFeedback.current
        var isDragging by remember { mutableStateOf(false) }
        val yTickMaxLabel = when (metric) {
            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> "60m"
            UsageMetricFilter.BATTERY_USED -> TimeAndFormatUtils.formatMah(scaleMaxHourlyValue)
            UsageMetricFilter.NETWORK_USED -> TimeAndFormatUtils.formatBytes(scaleMaxHourlyValue.toLong())
        }
        val yTickMidLabel = when (metric) {
            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> "30m"
            UsageMetricFilter.BATTERY_USED -> TimeAndFormatUtils.formatMah(scaleMaxHourlyValue / 2.0)
            UsageMetricFilter.NETWORK_USED -> TimeAndFormatUtils.formatBytes((scaleMaxHourlyValue / 2.0).toLong())
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.06f),
                            tc.cardElevated.copy(alpha = 0.72f)
                        )
                    )
                )
                .border(
                    width = 0.9.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.30f),
                            tc.cardBorder.copy(alpha = 0.50f)
                        )
                    ),
                    shape = RoundedCornerShape(16.dp)
                )
                .padding(start = 6.dp, end = 10.dp, top = 12.dp, bottom = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(178.dp),
                verticalAlignment = Alignment.Top
            ) {
                // Y-axis mini ticks column
                Column(
                    modifier = Modifier
                        .width(46.dp)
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
                        .testTag("24h_profile_chart_area")
                ) {
                    val density = LocalDensity.current
                    val boxW = with(density) { maxWidth.toPx() }
                    val gapPx = with(density) { 3.dp.toPx() }
                    val barWPx = ((boxW - gapPx * 23f) / 24f).coerceAtLeast(1f)
                    val latestBoxW by rememberUpdatedState(boxW)
                    val latestSelectedHour by rememberUpdatedState(selectedHour)
                    val latestOnSelectHour by rememberUpdatedState(onSelectHour)

                    fun resolveHourAtX(touchX: Float): Int =
                        ((touchX / latestBoxW.coerceAtLeast(1f)) * 24f).toInt().coerceIn(0, 23)

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val h = resolveHourAtX(offset.x)
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnSelectHour(h)
                                }
                            }
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragStart = { offset ->
                                        isDragging = true
                                        val h = resolveHourAtX(offset.x)
                                        if (h != latestSelectedHour) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestOnSelectHour(h)
                                        }
                                    },
                                    onHorizontalDrag = { change, _ ->
                                        change.consume()
                                        val h = resolveHourAtX(change.position.x)
                                        if (h != latestSelectedHour) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            latestOnSelectHour(h)
                                        }
                                    },
                                    onDragEnd = { isDragging = false },
                                    onDragCancel = { isDragging = false }
                                )
                            }
                    ) {
                        val barCount = 24
                        val gap = 3.dp.toPx()
                        val barW = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(1f)
                        val topPad = 22.dp.toPx()
                        val bottomPad = 3.dp.toPx()
                        val chartH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                        val baseY = topPad + chartH
                        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                        // Dashed horizontal reference gridlines
                        listOf(0f, 0.25f, 0.50f, 0.75f, 1.0f).forEach { frac ->
                            val y = baseY - chartH * frac
                            drawLine(
                                color = tc.cardBorder.copy(alpha = if (frac == 0f) 0.55f else if (frac == 0.5f || frac == 1.0f) 0.36f else 0.18f),
                                start = Offset(0f, y),
                                end = Offset(size.width, y),
                                strokeWidth = 0.9.dp.toPx(),
                                pathEffect = if (frac == 0f) null else dashEffect
                            )
                        }

                        // Soft column highlight behind the actively inspected hour
                        if (selectedHour != null && selectedHour in 0..23) {
                            val ax = selectedHour * (barW + gap)
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        selectedBarColor.copy(alpha = if (isDragging) 0.20f else 0.11f),
                                        selectedBarColor.copy(alpha = 0.02f)
                                    ),
                                    startY = topPad,
                                    endY = baseY
                                ),
                                topLeft = Offset(ax - gap * 0.45f, topPad),
                                size = Size(barW + gap * 0.9f, chartH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        }

                        for (h in 0 until 24) {
                            val bucket = hours.getOrNull(h)
                            val appBucket = contributionHours?.getOrNull(h)
                            val x = h * (barW + gap)
                            val cx = x + barW / 2f
                            val isPeak = bucket?.isPeak == true
                            val isSel = selectedHour == h
                            val dimFactor = if (selectedHour != null && !isSel && !isPeak) 0.52f else 1f
                            val corner = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())

                            if (hasAppOverlay && appBucket != null) {
                                drawRoundRect(
                                    color = tc.cardBorder.copy(alpha = 0.14f),
                                    topLeft = Offset(x, topPad),
                                    size = Size(barW, chartH),
                                    cornerRadius = corner
                                )

                                val hasDevActivity = appBucket.deviceAverageValue > 0.0
                                val totalRatio = appBucket.totalBarFraction.coerceIn(0f, 1f)
                                val appRatio = appBucket.appBarFraction.coerceIn(0f, totalRatio)
                                if (hasDevActivity) {
                                    val totalH = maxOf(4.dp.toPx(), totalRatio * chartH)
                                    val devTopY = baseY - totalH
                                    val appH = if (appBucket.appAverageValue > 0.0) {
                                        maxOf(2.5.dp.toPx(), appRatio * chartH).coerceAtMost(totalH)
                                    } else 0f
                                    val otherH = (totalH - appH).coerceAtLeast(0f)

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
                                        val topCol = when {
                                            isSel -> selectedBarColor
                                            isPeak -> tc.emerald
                                            else -> appBarColor
                                        }
                                        if (isSel || isPeak) {
                                            drawCircle(
                                                brush = Brush.radialGradient(
                                                    colors = listOf(topCol.copy(alpha = 0.34f), Color.Transparent),
                                                    center = Offset(cx, appTopY),
                                                    radius = 12.dp.toPx()
                                                ),
                                                radius = 12.dp.toPx(),
                                                center = Offset(cx, appTopY)
                                            )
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

                                if (isPeak) {
                                    drawCircle(
                                        color = tc.emerald,
                                        radius = 2.4.dp.toPx(),
                                        center = Offset(cx, topPad - 5.dp.toPx())
                                    )
                                }
                            } else {
                                val ratio = (bucket?.barFraction ?: 0f).coerceIn(0f, 1f)
                                val hasActivity = (bucket?.averageValue ?: 0.0) > 0.0
                                val barH = if (hasActivity) maxOf(4.dp.toPx(), ratio * chartH) else 2.dp.toPx()
                                val y = baseY - barH

                                val baseCol = when {
                                    isSel -> selectedBarColor
                                    isPeak -> tc.emerald
                                    hasActivity -> accent
                                    else -> tc.cardBorder.copy(alpha = 0.32f)
                                }
                                if ((isSel || isPeak) && hasActivity) {
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(baseCol.copy(alpha = 0.36f), Color.Transparent),
                                            center = Offset(cx, y),
                                            radius = 12.dp.toPx()
                                        ),
                                        radius = 12.dp.toPx(),
                                        center = Offset(cx, y)
                                    )
                                }
                                if (hasActivity) {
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
                                if (isPeak && hasActivity) {
                                    drawCircle(
                                        color = tc.emerald,
                                        radius = 2.4.dp.toPx(),
                                        center = Offset(cx, topPad - 5.dp.toPx())
                                    )
                                }
                            }
                        }

                        // Smooth vertical dashed crosshair line + glowing indicator dot
                        if (selectedHour != null && selectedHour in 0..23) {
                            val ax = selectedHour * (barW + gap) + barW / 2f
                            val dotY = if (hasAppOverlay && contributionHours?.getOrNull(selectedHour) != null) {
                                val ab = contributionHours[selectedHour]
                                val r = ab.appBarFraction.coerceIn(0f, 1f)
                                if (ab.appAverageValue > 0.0) baseY - maxOf(2.5.dp.toPx(), r * chartH) else baseY
                            } else {
                                val b = hours.getOrNull(selectedHour)
                                val r = (b?.barFraction ?: 0f).coerceIn(0f, 1f)
                                if ((b?.averageValue ?: 0.0) > 0.0) baseY - maxOf(4.dp.toPx(), r * chartH) else baseY
                            }
                            drawLine(
                                color = selectedBarColor.copy(alpha = 0.85f),
                                start = Offset(ax, topPad - 2.dp.toPx()),
                                end = Offset(ax, baseY),
                                strokeWidth = 1.25.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                            )
                            drawCircle(selectedBarColor.copy(alpha = 0.30f), 7.dp.toPx(), Offset(ax, dotY))
                            drawCircle(selectedBarColor, 3.6.dp.toPx(), Offset(ax, dotY))
                            drawCircle(Color.White, 1.5.dp.toPx(), Offset(ax, dotY))
                        }
                    }

                    // Clamped floating capsule pill anchored to crosshair X
                    if (selectedHour != null && selectedHour in 0..23) {
                        var pillW by remember { mutableFloatStateOf(with(density) { 116.dp.toPx() }) }
                        val anchorX = selectedHour * (barWPx + gapPx) + barWPx / 2f
                        val marginPx = with(density) { 2.dp.toPx() }
                        val clampedX = (anchorX - pillW / 2f).coerceIn(
                            marginPx,
                            (boxW - pillW - marginPx).coerceAtLeast(marginPx)
                        )
                        val pillText = if (hasAppOverlay && contributionHours?.getOrNull(selectedHour) != null) {
                            val ab = contributionHours[selectedHour]
                            val valStr = if (metric == UsageMetricFilter.ALL) {
                                TimeAndFormatUtils.formatDurationSeconds(ab.appAvgTimeMs.toLong())
                            } else {
                                formatMetricValue(metric, ab.appAverageValue)
                            }
                            "%02d:00 • %s/d".format(selectedHour, valStr)
                        } else {
                            val b = hours.getOrNull(selectedHour)
                            val valStr = if (metric == UsageMetricFilter.ALL) {
                                TimeAndFormatUtils.formatDurationSeconds((b?.avgTimeMs ?: 0.0).toLong())
                            } else {
                                formatMetricValue(metric, b?.averageValue ?: 0.0)
                            }
                            "%02d:00 • %s".format(selectedHour, valStr)
                        }
                        Box(
                            modifier = Modifier
                                .offset { IntOffset(clampedX.roundToInt(), 0) }
                                .onSizeChanged { pillW = it.width.toFloat() }
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
                                .border(0.9.dp, selectedBarColor.copy(alpha = 0.72f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .testTag("24h_profile_crosshair_pill")
                        ) {
                            Text(
                                text = pillText,
                                style = MonoValueSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                                color = selectedBarColor,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 46.dp, top = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("00h", "06h", "12h", "18h", "23h").forEach { lbl ->
                    Text(lbl, style = MonoValueSmall.copy(fontSize = 9.5.sp), color = tc.textMuted)
                }
            }

            Text(
                text = if (isDragging) "Sliding crosshair • Release to lock hour" else "Drag or tap across bars to inspect hours",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = if (isDragging) selectedBarColor else tc.textMuted.copy(alpha = 0.75f),
                modifier = Modifier.padding(start = 46.dp, top = 4.dp)
            )
        }

        if (selectedHour != null && selectedHour in 0..23) {
            val b = hours[selectedHour]
            val appB = contributionHours?.getOrNull(selectedHour)
            Spacer(Modifier.height(8.dp))
            if (hasAppOverlay && appB != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(tc.cardElevated)
                        .border(0.8.dp, tc.cardBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .testTag("24h_profile_inspect_card"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val tags = buildString {
                            append(b.intervalLabel)
                            if (appB.isDevicePeak) append(" • Dev Peak")
                            if (appB.isAppPeak) append(" • App Peak")
                        }
                        Text(
                            text = tags,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (b.isPeak) tc.emerald else selectedBarColor
                        )
                        Text(
                            text = appB.appShareOfDeviceHourPct?.let {
                                String.format(Locale.US, "%.1f%% of device", it)
                            } ?: "0.0% of device",
                            style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                            color = appBarColor
                        )
                    }
                    if (metric == UsageMetricFilter.ALL) {
                        UsageMultiRowPipeBox(
                            rows = listOf(
                                listOf(
                                    UsagePipeCell(
                                        icon = Icons.Filled.Apps,
                                        contentDescription = "Selected app average",
                                        primaryText = "${TimeAndFormatUtils.formatDurationSeconds(appB.appAvgTimeMs.toLong())}/d",
                                        secondaryText = String.format(Locale.US, "%.0f%% 60m", appB.appShareOf60MinPct ?: 0.0),
                                        accent = appBarColor,
                                        highlighted = true
                                    ),
                                    UsagePipeCell(
                                        icon = Icons.Filled.Timelapse,
                                        contentDescription = "Other apps average",
                                        primaryText = "${TimeAndFormatUtils.formatDurationSeconds(appB.otherAvgTimeMs.toLong())}/d",
                                        secondaryText = "other apps",
                                        accent = tc.textMuted
                                    ),
                                    UsagePipeCell(
                                        icon = Icons.Filled.Schedule,
                                        contentDescription = "Total device average",
                                        primaryText = "${TimeAndFormatUtils.formatDurationSeconds(appB.deviceAvgTimeMs.toLong())}/d",
                                        secondaryText = String.format(Locale.US, "%.0f%% 60m", appB.deviceShareOf60MinPct ?: 0.0),
                                        accent = tc.emerald
                                    )
                                ),
                                listOf(
                                    UsagePipeCell(
                                        icon = Icons.Filled.BatteryStd,
                                        contentDescription = "${selectedAppName ?: "App"} average battery",
                                        primaryText = appB.appAvgBatteryMah?.let { "${TimeAndFormatUtils.formatMah(it)}/d" } ?: "Unavail",
                                        secondaryText = "dev ${TimeAndFormatUtils.formatMah(appB.deviceAvgBatteryMah)}",
                                        accent = tc.amber,
                                        available = appB.appAvgBatteryMah != null
                                    ),
                                    UsagePipeCell(
                                        icon = Icons.Filled.DataUsage,
                                        contentDescription = "${selectedAppName ?: "App"} average network",
                                        primaryText = appB.appAvgNetworkBytes?.let { "${TimeAndFormatUtils.formatBytes(it.toLong())}/d" } ?: "Unavail",
                                        secondaryText = "dev ${TimeAndFormatUtils.formatBytes(appB.deviceAvgNetworkBytes.toLong())}",
                                        accent = tc.networkTotal,
                                        available = appB.appAvgNetworkBytes != null
                                    )
                                )
                            )
                        )
                    } else {
                        val cellIcon = when (metric) {
                            UsageMetricFilter.TIME -> Icons.Filled.Schedule
                            UsageMetricFilter.BATTERY_USED -> Icons.Filled.BatteryStd
                            UsageMetricFilter.NETWORK_USED -> Icons.Filled.DataUsage
                            UsageMetricFilter.ALL -> Icons.Filled.Schedule
                        }
                        UsageMultiRowPipeBox(
                            rows = listOf(
                                listOf(
                                    UsagePipeCell(
                                        icon = Icons.Filled.Apps,
                                        contentDescription = "Selected app average",
                                        primaryText = "${formatMetricValue(metric, appB.appAverageValue)}/d",
                                        secondaryText = if (metric == UsageMetricFilter.TIME && appB.appShareOf60MinPct != null) {
                                            String.format(Locale.US, "%.1f%% 60m", appB.appShareOf60MinPct)
                                        } else "selected app",
                                        accent = appBarColor,
                                        highlighted = true
                                    ),
                                    UsagePipeCell(
                                        icon = Icons.Filled.Timelapse,
                                        contentDescription = "Other apps average",
                                        primaryText = "${formatMetricValue(metric, appB.otherAverageValue)}/d",
                                        secondaryText = "other apps",
                                        accent = tc.textMuted
                                    ),
                                    UsagePipeCell(
                                        icon = cellIcon,
                                        contentDescription = "Device total average",
                                        primaryText = "${formatMetricValue(metric, appB.deviceAverageValue)}/d",
                                        secondaryText = if (metric == UsageMetricFilter.TIME) {
                                            String.format(Locale.US, "%.0f%% 60m", appB.deviceShareOf60MinPct ?: 0.0)
                                        } else "device total",
                                        accent = tc.emerald
                                    )
                                )
                            )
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
                    val totalNoun = when (metric) {
                        UsageMetricFilter.TIME -> "total SOT"
                        UsageMetricFilter.BATTERY_USED -> "total battery"
                        UsageMetricFilter.NETWORK_USED -> "total data"
                        UsageMetricFilter.ALL -> "total SOT"
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = b.intervalLabel + if (b.isPeak) " • Peak Hour" else "",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (b.isPeak) tc.emerald else selectedBarColor
                        )
                        Text(
                            text = if (metric == UsageMetricFilter.ALL) {
                                "Time ${TimeAndFormatUtils.formatDurationSeconds(b.avgTimeMs.toLong())} • " +
                                    "Bat ${TimeAndFormatUtils.formatMah(b.avgBatteryMah)} • " +
                                    "Net ${TimeAndFormatUtils.formatBytes(b.avgNetworkBytes.toLong())}"
                            } else {
                                "Avg ${formatMetricValue(metric, b.averageValue)} • ${String.format(Locale.US, "%.1f%%", b.shareOfTotalPct)} of $totalNoun"
                            },
                            style = MonoValueSmall.copy(fontSize = if (metric == UsageMetricFilter.ALL) 10.5.sp else 12.sp),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = if (metric == UsageMetricFilter.TIME || metric == UsageMetricFilter.ALL) {
                            "${String.format(Locale.US, "%.0f%%", b.barFraction * 100f)} of 60m"
                        } else {
                            "Sum ${formatMetricValue(metric, b.totalRecordedValue)}"
                        },
                        style = MonoValueSmall,
                        color = accent
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectedApp24hAnalyticsCard(
    summary: SelectedApp24hAnalyticsSummary,
    iconDrawable: Drawable?,
    onOpenAppDetail: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val accent = metricAccentColor(summary.metric)
    val rangeLabel = if (summary.startDate == summary.endDate) summary.startDate else "${summary.startDate} → ${summary.endDate}"

    TelemetryCard(
        borderColor = accent.copy(alpha = 0.45f),
        contentPadding = PaddingValues(15.dp),
        modifier = Modifier.testTag("24h_selected_app_summary_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                AppIconBadge(
                    drawable = iconDrawable,
                    appName = summary.appName,
                    sizeDp = 38
                )
                Column {
                    Text(
                        text = summary.appName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Active ${summary.appActiveDaysCount}/${summary.participatingDaysCount} participating day(s) • $rangeLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            TextButton(
                onClick = onOpenAppDetail,
                modifier = Modifier.testTag("24h_selected_app_open_detail")
            ) {
                Text("Profile", style = MaterialTheme.typography.labelMedium, color = accent)
                Spacer(Modifier.width(3.dp))
                Icon(Icons.Filled.OpenInNew, contentDescription = "Open App Intelligence", tint = accent, modifier = Modifier.size(14.dp))
            }
        }

        Spacer(Modifier.height(10.dp))

        val rows: List<List<UsagePipeCell>> = when (summary.metric) {
            UsageMetricFilter.TIME -> listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Schedule,
                        contentDescription = "Total app screen time",
                        primaryText = TimeAndFormatUtils.formatDurationSeconds(summary.totalTimeMs),
                        secondaryText = summary.timeShareOfDevicePct?.let {
                            String.format(Locale.US, "%.1f%% of dev", it)
                        } ?: "0.0% of dev",
                        accent = tc.cyan
                    ),
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.ShowChart,
                        contentDescription = "Average daily app time",
                        primaryText = "${TimeAndFormatUtils.formatDurationSeconds(summary.avgDailyTimeMs)}/d",
                        secondaryText = "${summary.participatingDaysCount}d basis",
                        accent = tc.cyan
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = "Longest single day",
                        primaryText = if (summary.longestDayTimeMs > 0L) {
                            TimeAndFormatUtils.formatDurationSeconds(summary.longestDayTimeMs)
                        } else "0s",
                        secondaryText = summary.longestDayDate ?: "No usage",
                        accent = tc.amber,
                        available = summary.longestDayTimeMs > 0L
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.DateRange,
                        contentDescription = "Peak hourly interval",
                        primaryText = summary.peakHourIntervalLabel ?: "—",
                        secondaryText = if (summary.peakHour != null) {
                            "${TimeAndFormatUtils.formatDurationSeconds(summary.peakHourAppAverageValue.toLong())}/d • ${String.format(Locale.US, "%.1f%%", summary.peakHourShareOfDevicePct ?: 0.0)} dev"
                        } else "No hourly peak",
                        accent = tc.amber,
                        available = summary.peakHour != null
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Apps,
                        contentDescription = "Sessions and launches",
                        primaryText = "${summary.totalSessions} sess",
                        secondaryText = "${summary.totalLaunches} launch",
                        accent = tc.appForeground
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.BatteryStd,
                        contentDescription = "App battery in range",
                        primaryText = summary.totalBatteryMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "Unavailable",
                        secondaryText = summary.totalNetworkBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "Net unavail",
                        accent = tc.amber,
                        available = summary.totalBatteryMah != null
                    )
                )
            )

            UsageMetricFilter.BATTERY_USED -> listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.BatteryStd,
                        contentDescription = "Total app battery",
                        primaryText = summary.totalBatteryMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "Unavailable",
                        secondaryText = summary.batteryShareOfDevicePct?.let {
                            String.format(Locale.US, "%.1f%% of dev", it)
                        } ?: "Unavailable",
                        accent = tc.amber,
                        available = summary.totalBatteryMah != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.ElectricBolt,
                        contentDescription = "Average daily battery",
                        primaryText = summary.avgDailyBatteryMah?.let { "${TimeAndFormatUtils.formatMah(it)}/d" } ?: "Unavailable",
                        secondaryText = "${summary.participatingDaysCount}d basis",
                        accent = tc.amber,
                        available = summary.avgDailyBatteryMah != null
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = "Peak battery day",
                        primaryText = summary.longestDayBatteryMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "Unavailable",
                        secondaryText = summary.longestDayDate ?: "No battery day",
                        accent = tc.amber,
                        available = summary.longestDayBatteryMah != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.DateRange,
                        contentDescription = "Peak battery hour",
                        primaryText = summary.peakHourIntervalLabel ?: "—",
                        secondaryText = if (summary.peakHour != null) {
                            "${TimeAndFormatUtils.formatMah(summary.peakHourAppAverageValue)}/d • ${String.format(Locale.US, "%.1f%%", summary.peakHourShareOfDevicePct ?: 0.0)} dev"
                        } else "Unavailable",
                        accent = tc.amber,
                        available = summary.peakHour != null
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Schedule,
                        contentDescription = "Foreground time and power",
                        primaryText = TimeAndFormatUtils.formatDurationSeconds(summary.totalTimeMs),
                        secondaryText = summary.avgPowerWatts?.let { TimeAndFormatUtils.formatPowerW(it) } ?: "Power unavail",
                        accent = tc.cyan
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Apps,
                        contentDescription = "Sessions and launches",
                        primaryText = "${summary.totalSessions} sess",
                        secondaryText = "${summary.totalLaunches} launch",
                        accent = tc.appForeground
                    )
                )
            )

            UsageMetricFilter.NETWORK_USED -> listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.DataUsage,
                        contentDescription = "Total app network",
                        primaryText = summary.totalNetworkBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "Unavailable",
                        secondaryText = summary.networkShareOfDevicePct?.let {
                            String.format(Locale.US, "%.1f%% of dev", it)
                        } ?: "Unavailable",
                        accent = tc.networkTotal,
                        available = summary.totalNetworkBytes != null
                    ),
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.ShowChart,
                        contentDescription = "Average daily network",
                        primaryText = summary.avgDailyNetworkBytes?.let { "${TimeAndFormatUtils.formatBytes(it)}/d" } ?: "Unavailable",
                        secondaryText = "${summary.participatingDaysCount}d basis",
                        accent = tc.networkTotal,
                        available = summary.avgDailyNetworkBytes != null
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Wifi,
                        contentDescription = "Wi-Fi usage",
                        primaryText = summary.wifiBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "Unavailable",
                        accent = tc.wifi,
                        available = summary.wifiBytes != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.CellTower,
                        contentDescription = "Mobile usage",
                        primaryText = summary.mobileBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "Unavailable",
                        accent = tc.mobile,
                        available = summary.mobileBytes != null
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = "Peak network day",
                        primaryText = summary.longestDayNetworkBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "Unavailable",
                        secondaryText = summary.longestDayDate ?: "No network day",
                        accent = tc.amber,
                        available = summary.longestDayNetworkBytes != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.DateRange,
                        contentDescription = "Peak network hour",
                        primaryText = summary.peakHourIntervalLabel ?: "—",
                        secondaryText = if (summary.peakHour != null) {
                            "${TimeAndFormatUtils.formatBytes(summary.peakHourAppAverageValue.toLong())}/d • ${summary.totalSessions} sess"
                        } else "${summary.totalSessions} sess • ${summary.totalLaunches} launch",
                        accent = tc.amber,
                        available = summary.peakHour != null
                    )
                )
            )

            UsageMetricFilter.ALL -> listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Schedule,
                        contentDescription = "App screen time",
                        primaryText = TimeAndFormatUtils.formatDurationSeconds(summary.totalTimeMs),
                        secondaryText = "${TimeAndFormatUtils.formatDurationSeconds(summary.avgDailyTimeMs)}/d • ${String.format(Locale.US, "%.1f%%", summary.timeShareOfDevicePct ?: 0.0)} dev",
                        accent = tc.cyan
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.BatteryStd,
                        contentDescription = "App battery",
                        primaryText = summary.totalBatteryMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "Unavailable",
                        secondaryText = summary.avgDailyBatteryMah?.let {
                            "${TimeAndFormatUtils.formatMah(it)}/d • ${String.format(Locale.US, "%.1f%%", summary.batteryShareOfDevicePct ?: 0.0)} dev"
                        } ?: "Unavailable",
                        accent = tc.amber,
                        available = summary.totalBatteryMah != null
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.DataUsage,
                        contentDescription = "App network",
                        primaryText = summary.totalNetworkBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "Unavailable",
                        secondaryText = summary.avgDailyNetworkBytes?.let {
                            "${TimeAndFormatUtils.formatBytes(it)}/d • ${String.format(Locale.US, "%.1f%%", summary.networkShareOfDevicePct ?: 0.0)} dev"
                        } ?: "Unavailable",
                        accent = tc.networkTotal,
                        available = summary.totalNetworkBytes != null
                    ),
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = "Longest single day",
                        primaryText = if (summary.longestDayTimeMs > 0L) {
                            TimeAndFormatUtils.formatDurationSeconds(summary.longestDayTimeMs)
                        } else "0s",
                        secondaryText = summary.longestDayDate ?: "No usage",
                        accent = tc.amber,
                        available = summary.longestDayTimeMs > 0L
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.DateRange,
                        contentDescription = "Peak hour",
                        primaryText = summary.peakHourIntervalLabel ?: "—",
                        secondaryText = if (summary.peakHour != null) {
                            "${TimeAndFormatUtils.formatDurationSeconds(summary.peakHourAppAverageValue.toLong())}/d • ${String.format(Locale.US, "%.1f%%", summary.peakHourShareOfDevicePct ?: 0.0)} dev"
                        } else "No peak",
                        accent = tc.amber,
                        available = summary.peakHour != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Apps,
                        contentDescription = "Sessions and launches",
                        primaryText = "${summary.totalSessions} sess",
                        secondaryText = "${summary.totalLaunches} launch",
                        accent = tc.appForeground
                    )
                )
            )
        }

        UsageMultiRowPipeBox(rows = rows)
    }
}

@Composable
private fun ProfileHourRow(
    metric: UsageMetricFilter,
    bucket: MetricProfileHourBucket,
    appBucket: App24hContributionHourBucket? = null,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val accent = metricAccentColor(metric)
    val appBarColor = when (metric) {
        UsageMetricFilter.BATTERY_USED -> tc.amber
        UsageMetricFilter.NETWORK_USED -> tc.networkTotal
        UsageMetricFilter.TIME, UsageMetricFilter.ALL -> tc.cyan
    }
    val otherBarColor = tc.textMuted.copy(alpha = 0.48f)
    val cardAccent = when {
        bucket.isPeak -> tc.emerald
        isSelected -> if (appBucket != null) appBarColor else accent
        else -> tc.textMuted
    }
    val borderColor = when {
        bucket.isPeak -> tc.emerald.copy(alpha = 0.50f)
        isSelected -> cardAccent.copy(alpha = 0.62f)
        else -> tc.cardBorder.copy(alpha = 0.85f)
    }
    val cardBg = when {
        bucket.isPeak -> tc.emerald.copy(alpha = 0.09f)
        isSelected -> cardAccent.copy(alpha = 0.10f)
        else -> tc.cardElevated.copy(alpha = 0.65f)
    }

    val starPrimary = when {
        appBucket != null && metric == UsageMetricFilter.ALL ->
            "${TimeAndFormatUtils.formatDurationSeconds(appBucket.appAvgTimeMs.toLong())}/d"
        appBucket != null ->
            "${formatMetricValue(metric, appBucket.appAverageValue)}/d"
        metric == UsageMetricFilter.ALL ->
            "${TimeAndFormatUtils.formatDurationSeconds(bucket.avgTimeMs.toLong())}/d"
        else ->
            "${formatMetricValue(metric, bucket.averageValue)}/d"
    }
    val starSub = when {
        appBucket != null ->
            appBucket.appShareOfDeviceHourPct?.let {
                String.format(Locale.US, "%.1f%% of dev", it)
            } ?: "0.0% of dev"
        metric == UsageMetricFilter.TIME || metric == UsageMetricFilter.ALL ->
            String.format(Locale.US, "%.0f%% of 60m", bucket.barFraction * 100f)
        else ->
            String.format(Locale.US, "%.1f%% of total", bucket.shareOfTotalPct)
    }
    val starColor = when {
        appBucket != null -> if (appBucket.appAverageValue > 0.0 || appBucket.appAvgTimeMs > 0.0) appBarColor else tc.textMuted
        bucket.isPeak -> tc.emerald
        bucket.averageValue > 0.0 || bucket.avgTimeMs > 0.0 -> accent
        else -> tc.textMuted
    }

    val pipeRows: List<List<UsagePipeCell>> = if (appBucket != null) {
        if (metric == UsageMetricFilter.ALL) {
            listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Schedule,
                        contentDescription = "App vs device average time",
                        primaryText = "${TimeAndFormatUtils.formatDurationSeconds(appBucket.appAvgTimeMs.toLong())}/d",
                        secondaryText = "dev ${TimeAndFormatUtils.formatDurationSeconds(appBucket.deviceAvgTimeMs.toLong())}",
                        accent = tc.cyan,
                        available = appBucket.deviceAvgTimeMs > 0.0,
                        highlighted = appBucket.appAvgTimeMs > 0.0
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.BatteryStd,
                        contentDescription = "App vs device average battery",
                        primaryText = appBucket.appAvgBatteryMah?.let { "${TimeAndFormatUtils.formatMah(it)}/d" } ?: "—",
                        secondaryText = "dev ${TimeAndFormatUtils.formatMah(appBucket.deviceAvgBatteryMah)}",
                        accent = tc.amber,
                        available = appBucket.appAvgBatteryMah != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.DataUsage,
                        contentDescription = "App vs device average network",
                        primaryText = appBucket.appAvgNetworkBytes?.let { "${TimeAndFormatUtils.formatBytes(it.toLong())}/d" } ?: "—",
                        secondaryText = "dev ${TimeAndFormatUtils.formatBytes(appBucket.deviceAvgNetworkBytes.toLong())}",
                        accent = tc.networkTotal,
                        available = appBucket.appAvgNetworkBytes != null
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Apps,
                        contentDescription = "App share of device hour",
                        primaryText = appBucket.appShareOfDeviceHourPct?.let {
                            String.format(Locale.US, "%.1f%% dev", it)
                        } ?: "0.0% dev",
                        secondaryText = String.format(Locale.US, "%.0f%% of 60m", appBucket.appShareOf60MinPct ?: 0.0),
                        accent = appBarColor
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Timelapse,
                        contentDescription = "Other apps average",
                        primaryText = "${TimeAndFormatUtils.formatDurationSeconds(appBucket.otherAvgTimeMs.toLong())}/d",
                        secondaryText = "other apps",
                        accent = tc.textMuted
                    ),
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = "Device 60-minute saturation",
                        primaryText = String.format(Locale.US, "%.0f%% 60m", appBucket.deviceShareOf60MinPct ?: 0.0),
                        secondaryText = "dev capacity",
                        accent = tc.amber
                    )
                )
            )
        } else {
            val devIcon = when (metric) {
                UsageMetricFilter.TIME -> Icons.Filled.Schedule
                UsageMetricFilter.BATTERY_USED -> Icons.Filled.BatteryStd
                UsageMetricFilter.NETWORK_USED -> Icons.Filled.DataUsage
                UsageMetricFilter.ALL -> Icons.Filled.Schedule
            }
            listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Apps,
                        contentDescription = "Selected app hourly average",
                        primaryText = "${formatMetricValue(metric, appBucket.appAverageValue)}/d",
                        secondaryText = if (metric == UsageMetricFilter.TIME && appBucket.appShareOf60MinPct != null) {
                            String.format(Locale.US, "%.0f%% of 60m", appBucket.appShareOf60MinPct)
                        } else "app avg",
                        accent = appBarColor,
                        highlighted = appBucket.appAverageValue > 0.0
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Timelapse,
                        contentDescription = "Other apps hourly average",
                        primaryText = "${formatMetricValue(metric, appBucket.otherAverageValue)}/d",
                        secondaryText = "other apps",
                        accent = tc.textMuted
                    ),
                    UsagePipeCell(
                        icon = devIcon,
                        contentDescription = "Total device hourly average",
                        primaryText = "${formatMetricValue(metric, appBucket.deviceAverageValue)}/d",
                        secondaryText = if (metric == UsageMetricFilter.TIME) {
                            String.format(Locale.US, "%.0f%% of 60m", appBucket.deviceShareOf60MinPct ?: 0.0)
                        } else "device avg",
                        accent = if (bucket.isPeak) tc.emerald else accent
                    )
                )
            )
        }
    } else {
        when (metric) {
            UsageMetricFilter.TIME -> listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Schedule,
                        contentDescription = "Hourly screen time average",
                        primaryText = "${TimeAndFormatUtils.formatDurationSeconds(bucket.averageValue.toLong())}/d",
                        secondaryText = "avg time",
                        accent = tc.cyan,
                        available = bucket.averageValue > 0.0,
                        highlighted = bucket.isPeak
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Timelapse,
                        contentDescription = "Share of total screen time",
                        primaryText = String.format(Locale.US, "%.1f%%", bucket.shareOfTotalPct),
                        secondaryText = "of total SOT",
                        accent = tc.cyan,
                        available = bucket.averageValue > 0.0
                    ),
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = "Share of 60 minute interval",
                        primaryText = String.format(Locale.US, "%.0f%%", bucket.barFraction * 100f),
                        secondaryText = "of 60m",
                        accent = tc.amber,
                        available = bucket.averageValue > 0.0
                    )
                )
            )
            UsageMetricFilter.BATTERY_USED -> listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.BatteryStd,
                        contentDescription = "Hourly battery average",
                        primaryText = "${TimeAndFormatUtils.formatMah(bucket.averageValue)}/d",
                        secondaryText = "avg drain",
                        accent = tc.amber,
                        available = bucket.averageValue > 0.0,
                        highlighted = bucket.isPeak
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.ElectricBolt,
                        contentDescription = "Share of total battery drain",
                        primaryText = String.format(Locale.US, "%.1f%%", bucket.shareOfTotalPct),
                        secondaryText = "of total",
                        accent = tc.amber,
                        available = bucket.averageValue > 0.0
                    ),
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = "Total recorded battery in hour",
                        primaryText = TimeAndFormatUtils.formatMah(bucket.totalRecordedValue),
                        secondaryText = "recorded sum",
                        accent = tc.amber,
                        available = bucket.totalRecordedValue > 0.0
                    )
                )
            )
            UsageMetricFilter.NETWORK_USED -> listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.DataUsage,
                        contentDescription = "Hourly network average",
                        primaryText = "${TimeAndFormatUtils.formatBytes(bucket.averageValue.toLong())}/d",
                        secondaryText = "avg data",
                        accent = tc.networkTotal,
                        available = bucket.averageValue > 0.0,
                        highlighted = bucket.isPeak
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.DataUsage,
                        contentDescription = "Share of total network data",
                        primaryText = String.format(Locale.US, "%.1f%%", bucket.shareOfTotalPct),
                        secondaryText = "of total",
                        accent = tc.networkTotal,
                        available = bucket.averageValue > 0.0
                    ),
                    UsagePipeCell(
                        icon = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = "Total recorded data in hour",
                        primaryText = TimeAndFormatUtils.formatBytes(bucket.totalRecordedValue.toLong()),
                        secondaryText = "recorded sum",
                        accent = tc.amber,
                        available = bucket.totalRecordedValue > 0.0
                    )
                )
            )
            UsageMetricFilter.ALL -> listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Schedule,
                        contentDescription = "Average hourly screen time",
                        primaryText = TimeAndFormatUtils.formatDurationSeconds(bucket.avgTimeMs.toLong()),
                        secondaryText = "time/d",
                        accent = tc.cyan,
                        available = bucket.avgTimeMs > 0.0,
                        highlighted = bucket.isPeak
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.BatteryStd,
                        contentDescription = "Average hourly battery drain",
                        primaryText = TimeAndFormatUtils.formatMah(bucket.avgBatteryMah),
                        secondaryText = "bat/d",
                        accent = tc.amber,
                        available = bucket.avgBatteryMah > 0.0
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.DataUsage,
                        contentDescription = "Average hourly network usage",
                        primaryText = TimeAndFormatUtils.formatBytes(bucket.avgNetworkBytes.toLong()),
                        secondaryText = "net/d",
                        accent = tc.networkTotal,
                        available = bucket.avgNetworkBytes > 0.0
                    )
                )
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cardBg)
            .border(0.85.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(11.dp)
            .testTag("24h_profile_row_${bucket.hourOfDay}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(cardAccent.copy(alpha = if (bucket.isPeak || isSelected) 0.20f else 0.12f))
                    .border(0.8.dp, cardAccent.copy(alpha = 0.42f), RoundedCornerShape(9.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = bucket.intervalLabel,
                    style = MonoValueSmall.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = if (bucket.isPeak) tc.emerald else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (bucket.isPeak) {
                QualityTag("PEAK", tc.emerald)
            }
            if (appBucket?.isAppPeak == true && !bucket.isPeak) {
                QualityTag("APP", appBarColor)
            }
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = starPrimary,
                    style = MonoValueSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                    color = starColor,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = starSub,
                    style = MonoValueSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
                    color = tc.textMuted,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        if (appBucket != null) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            ) {
                drawRect(color = tc.cardBorder.copy(alpha = 0.25f), size = size)
                val appW = (size.width * appBucket.appBarFraction.coerceIn(0f, 1f))
                val totalW = (size.width * appBucket.totalBarFraction.coerceIn(0f, 1f))
                val otherW = (totalW - appW).coerceAtLeast(0f)
                if (appW > 0f) {
                    drawRect(
                        color = appBarColor,
                        topLeft = Offset.Zero,
                        size = Size(appW, size.height)
                    )
                }
                if (otherW > 0f) {
                    drawRect(
                        color = otherBarColor,
                        topLeft = Offset(appW, 0f),
                        size = Size(otherW, size.height)
                    )
                }
            }
        } else {
            BatteryProgressBar(
                fraction = bucket.barFraction.coerceIn(0f, 1f),
                accent = if (bucket.isPeak) tc.emerald else accent,
                heightDp = 6
            )
        }

        Spacer(Modifier.height(8.dp))
        UsageMultiRowPipeBox(rows = pipeRows)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppContributionPickerSheet(
    metric: UsageMetricFilter,
    participatingDaysCount: Int,
    apps: List<TwentyFourHourSelectableApp>,
    selectedPackageName: String?,
    getAppIcon: (String) -> Drawable?,
    onSelectApp: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val accent = metricAccentColor(metric)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }

    val filteredApps by remember(apps, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim()
            if (q.isEmpty()) apps
            else apps.filter {
                it.appName.contains(q, ignoreCase = true) ||
                    it.packageName.contains(q, ignoreCase = true)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tc.cardElevated
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
                .testTag("24h_app_picker_sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Select App Contribution",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "${apps.size} tracked app(s) • $participatingDaysCount participating day(s)",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
                QualityTag(metric.label, accent)
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("24h_app_picker_search"),
                singleLine = true,
                placeholder = { Text("Search apps or packages…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                }
            )

            // Pinned "All Apps" reset option
            val isAllSelected = selectedPackageName == null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isAllSelected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface)
                    .border(
                        width = if (isAllSelected) 1.2.dp else 0.8.dp,
                        color = if (isAllSelected) accent else tc.cardBorder,
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable {
                        onSelectApp(null)
                        onDismiss()
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("24h_app_picker_all"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.Apps, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                    }
                    Column {
                        Text(
                            text = "All Apps (Full Device Profile)",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Default combined view across all apps",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.textMuted
                        )
                    }
                }
                if (isAllSelected) {
                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = accent, modifier = Modifier.size(18.dp))
                }
            }

            if (filteredApps.isEmpty()) {
                Text(
                    text = if (searchQuery.isNotBlank()) "No apps match \"$searchQuery\"." else "No recorded app history yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted,
                    modifier = Modifier.padding(vertical = 18.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isSelected = selectedPackageName == app.packageName
                        val scopeText = when (metric) {
                            UsageMetricFilter.TIME, UsageMetricFilter.ALL ->
                                if (app.foregroundMsInScope > 0L) TimeAndFormatUtils.formatDurationSeconds(app.foregroundMsInScope) else "0s"
                            UsageMetricFilter.BATTERY_USED ->
                                app.batteryMahInScope?.let { TimeAndFormatUtils.formatMah(it) } ?: "Unavail"
                            UsageMetricFilter.NETWORK_USED ->
                                app.networkBytesInScope?.let { TimeAndFormatUtils.formatBytes(it) } ?: "Unavail"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface)
                                .border(
                                    width = if (isSelected) 1.2.dp else 0.7.dp,
                                    color = if (isSelected) accent else tc.cardBorder.copy(alpha = 0.75f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    onSelectApp(app.packageName)
                                    onDismiss()
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp)
                                .testTag("24h_app_picker_item_${app.packageName}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            ) {
                                AppIconBadge(
                                    drawable = getAppIcon(app.packageName),
                                    appName = app.appName,
                                    sizeDp = 32
                                )
                                Column {
                                    Text(
                                        text = app.appName,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (app.hasActivityInSelectedDates) {
                                            app.packageName
                                        } else {
                                            "0 usage in filter • History ${TimeAndFormatUtils.formatDurationSeconds(app.lifetimeForegroundMs)}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tc.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = scopeText,
                                    style = MonoValueSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = if (app.hasActivityInSelectedDates) accent else tc.textMuted
                                )
                                if (isSelected) {
                                    Icon(Icons.Filled.Check, contentDescription = "Selected", tint = accent, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineHourCard(
    metric: UsageMetricFilter,
    entry: MetricTimelineHourEntry,
    dayCount: Int,
    onOpenAppDetail: (String) -> Unit,
    getAppIcon: (String) -> Drawable?
) {
    val tc = LocalTelemetryColors.current
    val accent = metricAccentColor(metric)
    val hasActivity = entry.totalValue > 0.0 ||
        entry.totalBatteryMah > 0.0 ||
        entry.totalNetworkBytes > 0.0 ||
        entry.topApps.isNotEmpty()

    TelemetryCard(contentPadding = PaddingValues(13.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = entry.intervalLabel,
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (hasActivity) MaterialTheme.colorScheme.onSurface else tc.textMuted
                )
                if (entry.isFutureHour) {
                    QualityTag("UPCOMING", tc.textMuted)
                } else if (!hasActivity) {
                    Text(
                        text = "No activity",
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.textMuted
                    )
                }
            }
            if (metric == UsageMetricFilter.ALL) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = TimeAndFormatUtils.formatDurationSeconds(entry.totalTimeMs.toLong()),
                        style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
                        color = if (entry.totalTimeMs > 0.0) tc.cyan else tc.textMuted
                    )
                    Text(
                        text = TimeAndFormatUtils.formatMah(entry.totalBatteryMah),
                        style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
                        color = if (entry.totalBatteryMah > 0.0) tc.amber else tc.textMuted
                    )
                    Text(
                        text = TimeAndFormatUtils.formatBytes(entry.totalNetworkBytes.toLong()),
                        style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
                        color = if (entry.totalNetworkBytes > 0.0) tc.networkTotal else tc.textMuted
                    )
                }
            } else {
                Text(
                    text = formatMetricValue(metric, entry.totalValue),
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (hasActivity) accent else tc.textMuted
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        BatteryProgressBar(
            fraction = entry.barFraction.coerceIn(0f, 1f),
            accent = accent,
            heightDp = 4
        )

        if (entry.topApps.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = when (metric) {
                    UsageMetricFilter.TIME -> if (dayCount > 1) "Top 3 Apps by Time (${dayCount}d total)" else "Top 3 Apps by Time"
                    UsageMetricFilter.BATTERY_USED -> if (dayCount > 1) "Top 3 Apps by Battery (${dayCount}d total)" else "Top 3 Apps by Battery"
                    UsageMetricFilter.NETWORK_USED -> if (dayCount > 1) "Top 3 Apps by Network (${dayCount}d total)" else "Top 3 Apps by Network"
                    UsageMetricFilter.ALL -> if (dayCount > 1) "Top 3 Apps — All Metrics (${dayCount}d total)" else "Top 3 Apps — All Metrics"
                },
                style = MaterialTheme.typography.labelSmall,
                color = tc.textMuted
            )
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entry.topApps.forEachIndexed { idx, app ->
                    val appRank = idx + 1
                    val rankColor = when (appRank) {
                        1 -> tc.amber
                        2 -> tc.cyan
                        else -> tc.emerald
                    }
                    val appVal = when (metric) {
                        UsageMetricFilter.TIME, UsageMetricFilter.ALL -> app.foregroundMs.toDouble()
                        UsageMetricFilter.BATTERY_USED -> app.attributedMah ?: 0.0
                        UsageMetricFilter.NETWORK_USED -> (app.totalNetBytes ?: 0L).toDouble()
                    }
                    val shareOfHour = TwentyFourHourAnalyticsEngine.computePercentageShare(appVal, entry.totalValue)
                    val starValue = when (metric) {
                        UsageMetricFilter.TIME, UsageMetricFilter.ALL -> TimeAndFormatUtils.formatDurationSeconds(app.foregroundMs)
                        UsageMetricFilter.BATTERY_USED -> app.attributedMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—"
                        UsageMetricFilter.NETWORK_USED -> app.totalNetBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—"
                    }

                    val pipeCells: List<UsagePipeCell> = when (metric) {
                        UsageMetricFilter.ALL -> {
                            val tShare = TwentyFourHourAnalyticsEngine.computePercentageShare(app.foregroundMs.toDouble(), entry.totalTimeMs)
                            val bShare = app.attributedMah?.let {
                                TwentyFourHourAnalyticsEngine.computePercentageShare(it, entry.totalBatteryMah)
                            }
                            val nShare = app.totalNetBytes?.let {
                                TwentyFourHourAnalyticsEngine.computePercentageShare(it.toDouble(), entry.totalNetworkBytes)
                            }
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Schedule,
                                    contentDescription = "Screen time",
                                    primaryText = TimeAndFormatUtils.formatDurationSeconds(app.foregroundMs),
                                    secondaryText = tShare?.let { String.format(Locale.US, "%.0f%%", it) },
                                    accent = tc.cyan
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.BatteryStd,
                                    contentDescription = "Battery used",
                                    primaryText = app.attributedMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                                    secondaryText = bShare?.let { String.format(Locale.US, "%.0f%%", it) },
                                    accent = tc.amber,
                                    available = app.attributedMah != null
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.DataUsage,
                                    contentDescription = "Network data",
                                    primaryText = app.totalNetBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                    secondaryText = nShare?.let { String.format(Locale.US, "%.0f%%", it) },
                                    accent = tc.networkTotal,
                                    available = app.totalNetBytes != null
                                )
                            )
                        }
                        UsageMetricFilter.TIME -> buildList {
                            add(
                                UsagePipeCell(
                                    icon = Icons.Filled.Schedule,
                                    contentDescription = "Foreground time",
                                    primaryText = TimeAndFormatUtils.formatDurationSeconds(app.foregroundMs),
                                    secondaryText = shareOfHour?.let { String.format(Locale.US, "%.1f%%", it) },
                                    accent = tc.cyan
                                )
                            )
                            app.onBatteryMs?.let { obMs ->
                                add(
                                    UsagePipeCell(
                                        icon = Icons.Filled.BatteryStd,
                                        contentDescription = "On-battery time",
                                        primaryText = TimeAndFormatUtils.formatDurationSeconds(obMs),
                                        accent = tc.amber
                                    )
                                )
                            }
                        }
                        UsageMetricFilter.BATTERY_USED -> buildList {
                            add(
                                UsagePipeCell(
                                    icon = Icons.Filled.BatteryStd,
                                    contentDescription = "Battery used",
                                    primaryText = app.attributedMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                                    secondaryText = shareOfHour?.let { String.format(Locale.US, "%.1f%%", it) },
                                    accent = tc.amber,
                                    available = app.attributedMah != null
                                )
                            )
                            app.attributedEnergyJ?.let { ej ->
                                add(
                                    UsagePipeCell(
                                        icon = Icons.Filled.ElectricBolt,
                                        contentDescription = "Energy used",
                                        primaryText = TimeAndFormatUtils.formatEnergyJ(ej),
                                        accent = tc.amber
                                    )
                                )
                            }
                        }
                        UsageMetricFilter.NETWORK_USED -> buildList {
                            add(
                                UsagePipeCell(
                                    icon = Icons.Filled.DataUsage,
                                    contentDescription = "Total network data",
                                    primaryText = app.totalNetBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                    secondaryText = shareOfHour?.let { String.format(Locale.US, "%.1f%%", it) },
                                    accent = tc.networkTotal,
                                    available = app.totalNetBytes != null
                                )
                            )
                            app.wifiBytes?.let { w ->
                                add(
                                    UsagePipeCell(
                                        icon = Icons.Filled.Wifi,
                                        contentDescription = "Wi-Fi data",
                                        primaryText = TimeAndFormatUtils.formatBytes(w),
                                        accent = tc.wifi,
                                        available = w > 0L
                                    )
                                )
                            }
                            app.mobileBytes?.let { m ->
                                add(
                                    UsagePipeCell(
                                        icon = Icons.Filled.CellTower,
                                        contentDescription = "Mobile data",
                                        primaryText = TimeAndFormatUtils.formatBytes(m),
                                        accent = tc.mobile,
                                        available = m > 0L
                                    )
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(tc.cardElevated.copy(alpha = 0.55f))
                            .border(0.7.dp, tc.cardBorder.copy(alpha = 0.70f), RoundedCornerShape(12.dp))
                            .clickable { onOpenAppDetail(app.packageName) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(rankColor.copy(alpha = 0.18f))
                                    .border(0.7.dp, rankColor.copy(alpha = 0.42f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 6.dp, vertical = 3.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "#$appRank",
                                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 10.5.sp),
                                    color = rankColor
                                )
                            }
                            AppIconBadge(
                                drawable = getAppIcon(app.packageName),
                                appName = app.appName,
                                sizeDp = 28
                            )
                            Text(
                                text = app.appName,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = starValue,
                                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.5.sp),
                                color = accent,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        if (pipeCells.isNotEmpty()) {
                            UsageMultiRowPipeBox(rows = listOf(pipeCells))
                        }
                    }
                }
            }
        } else if (entry.totalValue > 0.0 || entry.totalBatteryMah > 0.0 || entry.totalNetworkBytes > 0.0) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = when (metric) {
                    UsageMetricFilter.TIME -> "Screen-on recorded without individual app breakdown for this hour."
                    UsageMetricFilter.BATTERY_USED -> "Battery discharge recorded without individual app breakdown for this hour."
                    UsageMetricFilter.NETWORK_USED -> "Network traffic recorded without individual app breakdown for this hour."
                    UsageMetricFilter.ALL -> "Usage recorded without individual app breakdown for this hour."
                },
                style = MaterialTheme.typography.labelSmall,
                color = tc.textMuted
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineSingleDatePickerDialog(
    initialDate: String,
    onDismiss: () -> Unit,
    onConfirmDate: (String) -> Unit
) {
    val utcTz = TimeZone.getTimeZone("UTC")
    val todayUtcMs = localDateToUtcPickerMillis(TimeAndFormatUtils.todayLocalDate())
    val initialUtcMs = localDateToUtcPickerMillis(initialDate)

    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialUtcMs,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayUtcMs
        }
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) {
                        val picked = TimeAndFormatUtils.formatLocalDate(millis, utcTz)
                        onConfirmDate(picked)
                    }
                    onDismiss()
                }
            ) {
                Text("Select")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineDateRangePickerDialog(
    initialStartDate: String,
    initialEndDate: String,
    onDismiss: () -> Unit,
    onConfirmRange: (String, String) -> Unit
) {
    val utcTz = TimeZone.getTimeZone("UTC")
    val todayUtcMs = localDateToUtcPickerMillis(TimeAndFormatUtils.todayLocalDate())
    val state = rememberDateRangePickerState(
        initialSelectedStartDateMillis = localDateToUtcPickerMillis(initialStartDate),
        initialSelectedEndDateMillis = localDateToUtcPickerMillis(initialEndDate),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= todayUtcMs
        }
    )

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val sMs = state.selectedStartDateMillis
                    val eMs = state.selectedEndDateMillis ?: sMs
                    if (sMs != null && eMs != null) {
                        val sStr = TimeAndFormatUtils.formatLocalDate(sMs, utcTz)
                        val eStr = TimeAndFormatUtils.formatLocalDate(eMs, utcTz)
                        onConfirmRange(sStr, eStr)
                    }
                    onDismiss()
                }
            ) {
                Text("Apply Range")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    ) {
        DateRangePicker(
            state = state,
            modifier = Modifier.height(460.dp)
        )
    }
}

private fun localDateToUtcPickerMillis(localDate: String): Long {
    val parts = localDate.split("-")
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    if (parts.size == 3) {
        cal.set(Calendar.YEAR, parts[0].toIntOrNull() ?: 2026)
        cal.set(Calendar.MONTH, (parts[1].toIntOrNull() ?: 1) - 1)
        cal.set(Calendar.DAY_OF_MONTH, parts[2].toIntOrNull() ?: 1)
    }
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}
