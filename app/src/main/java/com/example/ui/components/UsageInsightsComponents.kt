package com.example.ui.components

import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.AppCumulativeHighlight
import com.example.domain.AppDrainRateHighlight
import com.example.domain.DeviceInsight
import com.example.domain.InsightCategory
import com.example.domain.InsightSeverity
import com.example.domain.PeakAppDayRecord
import com.example.domain.TimeAndFormatUtils
import com.example.domain.UsageMetricFilter
import com.example.domain.UsageTabInsightsBundle
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.util.Locale

enum class UsageInsightsCategory(val label: String) {
    PEAK_DAYS("Peak Days"),
    CUMULATIVE("Cumulative"),
    DRAIN_RATE("Drain Rate"),
    TAKEAWAYS("Takeaways")
}

fun LazyListScope.usageInsightsSectionItems(
    bundle: UsageTabInsightsBundle,
    selectedMetric: UsageMetricFilter,
    selectedCategory: UsageInsightsCategory,
    onSelectCategory: (UsageInsightsCategory) -> Unit,
    includeSystemApps: Boolean,
    onToggleSystemApps: (Boolean) -> Unit,
    onOpenAppDetail: (String) -> Unit,
    getAppIcon: (String) -> Drawable?
) {
    item(key = "usage_insights_overview_pipe") {
        UsageInsightsOverviewPipeSection(bundle = bundle)
    }

    item(key = "usage_insights_controls") {
        UsageInsightsControlsCard(
            bundle = bundle,
            selectedMetric = selectedMetric,
            selectedCategory = selectedCategory,
            onSelectCategory = onSelectCategory,
            includeSystemApps = includeSystemApps,
            onToggleSystemApps = onToggleSystemApps
        )
    }

    val hasAnyContent = bundle.top10LongestDayApps.isNotEmpty() ||
        bundle.top10CumulativeApps.isNotEmpty() ||
        bundle.topDrainRateApps.isNotEmpty() ||
        bundle.facts.isNotEmpty()

    if (!hasAnyContent) {
        item(key = "usage_insights_empty") {
            TelemetryCard {
                EmptyTelemetryState(
                    icon = Icons.Filled.Insights,
                    title = "Not Enough History Yet",
                    subtitle = "Use your device across apps and days to unlock peak-day records, cumulative rankings, drain intensity, and takeaways."
                )
            }
        }
        return
    }

    when (selectedCategory) {
        UsageInsightsCategory.PEAK_DAYS -> {
            if (bundle.top10LongestDayApps.isEmpty()) {
                item(key = "usage_insights_peak_empty") {
                    TelemetryCard {
                        EmptyTelemetryState(
                            icon = Icons.Filled.EmojiEvents,
                            title = "No Single-Day Peaks Yet",
                            subtitle = "Peak foreground records appear here once apps log daily active time."
                        )
                    }
                }
            } else {
                val maxPeakMs = bundle.top10LongestDayApps.firstOrNull()?.foregroundMs?.coerceAtLeast(1L) ?: 1L
                itemsIndexed(
                    items = bundle.top10LongestDayApps,
                    key = { _, rec -> "insight_peak_day_${rec.packageName}_${rec.localDate}" }
                ) { _, rec ->
                    PeakDayPipeLeaderboardCard(
                        record = rec,
                        maxPeakMs = maxPeakMs,
                        selectedMetric = selectedMetric,
                        iconDrawable = getAppIcon(rec.packageName),
                        onClick = { onOpenAppDetail(rec.packageName) }
                    )
                }
            }
        }

        UsageInsightsCategory.CUMULATIVE -> {
            if (bundle.top10CumulativeApps.isEmpty()) {
                item(key = "usage_insights_cum_empty") {
                    TelemetryCard {
                        EmptyTelemetryState(
                            icon = Icons.Filled.Schedule,
                            title = "No Cumulative Leaders Yet",
                            subtitle = "Lifetime app totals populate automatically as daily usage accrues."
                        )
                    }
                }
            } else {
                val maxCumMs = bundle.top10CumulativeApps.firstOrNull()?.totalForegroundMs?.coerceAtLeast(1L) ?: 1L
                itemsIndexed(
                    items = bundle.top10CumulativeApps,
                    key = { _, item -> "insight_cum_${item.packageName}" }
                ) { _, item ->
                    CumulativePipeLeaderboardCard(
                        item = item,
                        maxCumulativeMs = maxCumMs,
                        iconDrawable = getAppIcon(item.packageName),
                        onClick = { onOpenAppDetail(item.packageName) }
                    )
                }
            }
        }

        UsageInsightsCategory.DRAIN_RATE -> {
            if (bundle.topDrainRateApps.isEmpty()) {
                item(key = "usage_insights_drain_empty") {
                    TelemetryCard {
                        EmptyTelemetryState(
                            icon = Icons.Filled.Speed,
                            title = "No Drain-Rate Leaders Yet",
                            subtitle = "Requires at least 5 minutes of active on-battery usage with attributed discharge."
                        )
                    }
                }
            } else {
                val maxRate = bundle.topDrainRateApps.firstOrNull()?.ratePctPerHr?.coerceAtLeast(0.1) ?: 1.0
                itemsIndexed(
                    items = bundle.topDrainRateApps,
                    key = { _, item -> "insight_drain_${item.packageName}" }
                ) { _, item ->
                    DrainRatePipeLeaderboardCard(
                        item = item,
                        maxRate = maxRate,
                        iconDrawable = getAppIcon(item.packageName),
                        onClick = { onOpenAppDetail(item.packageName) }
                    )
                }
            }
        }

        UsageInsightsCategory.TAKEAWAYS -> {
            val orderedFacts = prioritizeFactsByMetric(bundle.facts, selectedMetric)
            if (orderedFacts.isEmpty()) {
                item(key = "usage_insights_facts_empty") {
                    TelemetryCard {
                        EmptyTelemetryState(
                            icon = Icons.Filled.AutoAwesome,
                            title = "No Takeaways Yet",
                            subtitle = "Behavioral highlights appear once usage, battery, or network trends form."
                        )
                    }
                }
            } else {
                item(key = "usage_insights_facts_mix") {
                    val tc = LocalTelemetryColors.current
                    val uCount = orderedFacts.count { it.category == InsightCategory.USAGE }
                    val bCount = orderedFacts.count { it.category == InsightCategory.BATTERY }
                    val nCount = orderedFacts.count { it.category == InsightCategory.NETWORK }
                    UsageOverviewPipeCard(
                        rows = listOf(
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Schedule,
                                    contentDescription = "Usage takeaways",
                                    primaryText = "$uCount usage",
                                    accent = tc.cyan
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.BatteryStd,
                                    contentDescription = "Battery takeaways",
                                    primaryText = "$bCount battery",
                                    accent = tc.amber
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.DataUsage,
                                    contentDescription = "Network takeaways",
                                    primaryText = "$nCount network",
                                    accent = tc.networkTotal
                                )
                            )
                        )
                    )
                }
                itemsIndexed(
                    items = orderedFacts,
                    key = { idx, fact -> "insight_fact_${idx}_${fact.title}" }
                ) { idx, fact ->
                    InsightFactTile(
                        insight = fact,
                        isLeadHighlight = idx == 0
                    )
                }
            }
        }
    }
}

@Composable
private fun UsageInsightsOverviewPipeSection(
    bundle: UsageTabInsightsBundle
) {
    val tc = LocalTelemetryColors.current
    val topPeak = bundle.top10LongestDayApps.firstOrNull()
    UsageOverviewPipeCard(
        modifier = Modifier.testTag("usage_insights_overview_pipe"),
        rows = listOf(
            listOf(
                UsagePipeCell(
                    icon = Icons.Filled.Timeline,
                    contentDescription = "Tracked days and apps",
                    primaryText = "${bundle.totalTrackedDays}d · ${bundle.totalAppsObserved} apps",
                    secondaryText = "Avg ${TimeAndFormatUtils.formatDurationSeconds(bundle.avgDailyScreenOnMs)}/d",
                    accent = tc.cyan
                ),
                UsagePipeCell(
                    icon = Icons.Filled.CalendarMonth,
                    contentDescription = "Heaviest device day",
                    primaryText = if (bundle.peakDeviceDaySotMs > 0L) {
                        TimeAndFormatUtils.formatDurationSeconds(bundle.peakDeviceDaySotMs)
                    } else "Unavailable",
                    secondaryText = bundle.peakDeviceDayDate ?: "No daily data",
                    accent = tc.amber,
                    available = bundle.peakDeviceDaySotMs > 0L
                )
            ),
            listOf(
                UsagePipeCell(
                    icon = Icons.Filled.EmojiEvents,
                    contentDescription = "Top-3 concentration",
                    primaryText = bundle.top3ConcentrationPct?.let { String.format(Locale.US, "%.1f%% top-3", it) } ?: "—",
                    secondaryText = topPeak?.let { "${it.appName} ${TimeAndFormatUtils.formatDurationSeconds(it.foregroundMs)}" }
                        ?: "Focus concentration",
                    accent = tc.appForeground,
                    available = bundle.top3ConcentrationPct != null
                ),
                UsagePipeCell(
                    icon = Icons.Filled.BatteryStd,
                    contentDescription = "On-battery share and sessions",
                    primaryText = bundle.onBatterySharePct?.let { String.format(Locale.US, "%.0f%% on bat", it) }
                        ?: "${bundle.totalSessions}× sess",
                    secondaryText = "${bundle.totalSessions}× · ${TimeAndFormatUtils.formatDurationSeconds(bundle.avgSessionDurationMs)}/sess",
                    accent = tc.amber,
                    available = bundle.totalSessions > 0 || bundle.onBatterySharePct != null
                )
            )
        )
    )
}

@Composable
private fun UsageInsightsControlsCard(
    bundle: UsageTabInsightsBundle,
    selectedMetric: UsageMetricFilter,
    selectedCategory: UsageInsightsCategory,
    onSelectCategory: (UsageInsightsCategory) -> Unit,
    includeSystemApps: Boolean,
    onToggleSystemApps: (Boolean) -> Unit
) {
    val tc = LocalTelemetryColors.current
    val accent = when (selectedMetric) {
        UsageMetricFilter.TIME -> tc.cyan
        UsageMetricFilter.BATTERY_USED -> tc.amber
        UsageMetricFilter.NETWORK_USED -> tc.networkTotal
        UsageMetricFilter.ALL -> tc.emerald
    }

    TelemetryCard(
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.testTag("usage_insights_controls")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "All-Time Intelligence",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "${bundle.totalTrackedDays} tracked day(s) • ${bundle.totalAppsObserved} app(s) observed",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "System",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
                Switch(
                    checked = includeSystemApps,
                    onCheckedChange = onToggleSystemApps,
                    modifier = Modifier.testTag("usage_insights_system_apps_switch")
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            UsageInsightsCategory.entries.forEach { cat ->
                val count = when (cat) {
                    UsageInsightsCategory.PEAK_DAYS -> bundle.top10LongestDayApps.size
                    UsageInsightsCategory.CUMULATIVE -> bundle.top10CumulativeApps.size
                    UsageInsightsCategory.DRAIN_RATE -> bundle.topDrainRateApps.size
                    UsageInsightsCategory.TAKEAWAYS -> bundle.facts.size
                }
                val selected = cat == selectedCategory
                FilterChip(
                    selected = selected,
                    onClick = { onSelectCategory(cat) },
                    label = {
                        Text(
                            text = "${cat.label} ($count)",
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = accent.copy(alpha = 0.18f),
                        selectedLabelColor = accent
                    ),
                    modifier = Modifier.testTag("usage_insights_cat_${cat.name.lowercase()}")
                )
            }
        }
    }
}

@Composable
private fun PeakDayPipeLeaderboardCard(
    record: PeakAppDayRecord,
    maxPeakMs: Long,
    selectedMetric: UsageMetricFilter,
    iconDrawable: Drawable?,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val accent = when (selectedMetric) {
        UsageMetricFilter.BATTERY_USED -> tc.amber
        UsageMetricFilter.NETWORK_USED -> tc.networkTotal
        UsageMetricFilter.ALL -> tc.emerald
        UsageMetricFilter.TIME -> tc.cyan
    }
    val barFraction = (record.foregroundMs.toDouble() / maxPeakMs.toDouble()).toFloat().coerceIn(0f, 1f)

    UsageAppLeaderboardCard(
        rank = record.rank,
        appName = record.appName,
        packageName = "${record.localDate} • ${record.packageName}",
        iconDrawable = iconDrawable,
        starMetric = UsageStarMetric(
            primaryValue = TimeAndFormatUtils.formatDurationSeconds(record.foregroundMs),
            subLabel = record.pctOfDayScreenOn?.let { String.format(Locale.US, "%.1f%% of day SOT", it) }
                ?: "Peak day",
            accent = accent,
            barFraction = barFraction
        ),
        pipeRows = listOf(
            listOf(
                UsagePipeCell(
                    icon = Icons.Filled.Timelapse,
                    contentDescription = "On-battery foreground time",
                    primaryText = TimeAndFormatUtils.formatDurationSeconds(record.onBatteryMs),
                    secondaryText = if (record.chargingMs > 0L) "Chg ${TimeAndFormatUtils.formatDurationSeconds(record.chargingMs)}" else null,
                    accent = tc.cyan,
                    available = record.onBatteryMs > 0L
                ),
                UsagePipeCell(
                    icon = Icons.Filled.Apps,
                    contentDescription = "Sessions",
                    primaryText = "${record.sessionCount}×",
                    secondaryText = "sessions",
                    accent = tc.appForeground,
                    available = record.sessionCount > 0
                ),
                UsagePipeCell(
                    icon = Icons.AutoMirrored.Filled.TrendingUp,
                    contentDescription = "Peak date",
                    primaryText = record.localDate,
                    secondaryText = "peak date",
                    accent = tc.amber
                )
            ),
            listOf(
                UsagePipeCell(
                    icon = Icons.Filled.BatteryStd,
                    contentDescription = "Battery used",
                    primaryText = record.attributedMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                    accent = tc.amber,
                    available = record.attributedMah != null && record.attributedMah > 0.0
                ),
                UsagePipeCell(
                    icon = Icons.Filled.Speed,
                    contentDescription = "Drain rate",
                    primaryText = TimeAndFormatUtils.formatPctPerHour(record.batteryRatePctPerHr),
                    accent = tc.coral,
                    available = record.batteryRatePctPerHr != null
                ),
                UsagePipeCell(
                    icon = Icons.Filled.DataUsage,
                    contentDescription = "Network data",
                    primaryText = record.networkBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                    accent = tc.networkTotal,
                    available = record.networkBytes != null && record.networkBytes > 0L
                )
            )
        ),
        onClick = onClick,
        modifier = Modifier.testTag("usage_insight_top_day_app_${record.rank}")
    )
}

@Composable
private fun CumulativePipeLeaderboardCard(
    item: AppCumulativeHighlight,
    maxCumulativeMs: Long,
    iconDrawable: Drawable?,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val barFraction = (item.totalForegroundMs.toDouble() / maxCumulativeMs.toDouble()).toFloat().coerceIn(0f, 1f)

    UsageAppLeaderboardCard(
        rank = item.rank,
        appName = item.appName,
        packageName = "${item.activeDays} active day(s) • ${item.packageName}",
        iconDrawable = iconDrawable,
        starMetric = UsageStarMetric(
            primaryValue = TimeAndFormatUtils.formatDurationSeconds(item.totalForegroundMs),
            subLabel = item.shareOfTotalFgPct?.let { String.format(Locale.US, "%.1f%% share", it) }
                ?: "${item.activeDays}d active",
            accent = tc.cyan,
            barFraction = barFraction
        ),
        pipeRows = listOf(
            listOf(
                UsagePipeCell(
                    icon = Icons.Filled.Schedule,
                    contentDescription = "Daily average",
                    primaryText = "${TimeAndFormatUtils.formatDurationSeconds(item.avgDailyForegroundMs)}/d",
                    secondaryText = "${item.activeDays}d active",
                    accent = tc.cyan
                ),
                UsagePipeCell(
                    icon = Icons.Filled.Timelapse,
                    contentDescription = "Average session",
                    primaryText = "${TimeAndFormatUtils.formatDurationSeconds(item.avgSessionMs)}/sess",
                    secondaryText = "avg visit",
                    accent = tc.emerald
                ),
                UsagePipeCell(
                    icon = Icons.Filled.Apps,
                    contentDescription = "Total sessions",
                    primaryText = "${item.sessionCount}×",
                    secondaryText = "sessions",
                    accent = tc.appForeground
                )
            ),
            listOf(
                UsagePipeCell(
                    icon = Icons.Filled.BatteryStd,
                    contentDescription = "Total battery used",
                    primaryText = item.totalMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                    accent = tc.amber,
                    available = item.totalMah != null && item.totalMah > 0.0
                ),
                UsagePipeCell(
                    icon = Icons.Filled.DataUsage,
                    contentDescription = "Total network data",
                    primaryText = item.totalNetworkBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                    accent = tc.networkTotal,
                    available = item.totalNetworkBytes != null && item.totalNetworkBytes > 0L
                )
            )
        ),
        onClick = onClick,
        modifier = Modifier.testTag("usage_insights_cumulative_${item.rank}")
    )
}

@Composable
private fun DrainRatePipeLeaderboardCard(
    item: AppDrainRateHighlight,
    maxRate: Double,
    iconDrawable: Drawable?,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val accent = if (item.ratePctPerHr >= 20.0) tc.coral else tc.amber
    val barFraction = (item.ratePctPerHr / maxRate).toFloat().coerceIn(0f, 1f)

    UsageAppLeaderboardCard(
        rank = item.rank,
        appName = item.appName,
        packageName = "On-bat ${TimeAndFormatUtils.formatDurationSeconds(item.onBatteryMs)} • ${item.packageName}",
        iconDrawable = iconDrawable,
        starMetric = UsageStarMetric(
            primaryValue = TimeAndFormatUtils.formatPctPerHour(item.ratePctPerHr),
            subLabel = item.avgPowerW?.let { "${TimeAndFormatUtils.formatPowerW(it)} avg" } ?: "drain rate",
            accent = accent,
            barFraction = barFraction
        ),
        pipeRows = listOf(
            listOf(
                UsagePipeCell(
                    icon = Icons.Filled.BatteryStd,
                    contentDescription = "Attributed battery drain",
                    primaryText = TimeAndFormatUtils.formatMah(item.totalMah),
                    accent = tc.amber
                ),
                UsagePipeCell(
                    icon = Icons.Filled.Bolt,
                    contentDescription = "Average power",
                    primaryText = TimeAndFormatUtils.formatPowerW(item.avgPowerW),
                    accent = tc.power,
                    available = item.avgPowerW != null
                ),
                UsagePipeCell(
                    icon = Icons.Filled.Timelapse,
                    contentDescription = "On-battery active time",
                    primaryText = TimeAndFormatUtils.formatDurationSeconds(item.onBatteryMs),
                    accent = tc.cyan
                )
            )
        ),
        onClick = onClick,
        modifier = Modifier.testTag("usage_insights_drain_${item.rank}")
    )
}

@Composable
fun InsightFactTile(
    insight: DeviceInsight,
    modifier: Modifier = Modifier,
    isLeadHighlight: Boolean = false
) {
    val tc = LocalTelemetryColors.current
    val catAccent = when (insight.category) {
        InsightCategory.USAGE -> tc.cyan
        InsightCategory.BATTERY -> tc.amber
        InsightCategory.NETWORK -> tc.networkTotal
    }
    val sevAccent = when (insight.severity) {
        InsightSeverity.POSITIVE -> tc.emerald
        InsightSeverity.WARNING -> tc.coral
        InsightSeverity.INFO -> catAccent
    }
    val icon: ImageVector = when (insight.category) {
        InsightCategory.USAGE -> Icons.Filled.Schedule
        InsightCategory.BATTERY -> Icons.Filled.BatteryStd
        InsightCategory.NETWORK -> Icons.Filled.DataUsage
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(14.dp))
            .background(
                sevAccent.copy(
                    alpha = when {
                        insight.severity == InsightSeverity.WARNING -> 0.13f
                        isLeadHighlight -> 0.11f
                        else -> 0.07f
                    }
                )
            )
            .border(
                width = if (isLeadHighlight || insight.severity == InsightSeverity.WARNING) 1.dp else 0.8.dp,
                color = sevAccent.copy(alpha = if (isLeadHighlight || insight.severity == InsightSeverity.WARNING) 0.50f else 0.32f),
                shape = RoundedCornerShape(14.dp)
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(sevAccent)
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GuruIconCircle(icon = icon, tint = sevAccent, size = 32.dp, iconSize = 16.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = insight.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = insight.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (insight.highlightValue.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(sevAccent.copy(alpha = 0.22f))
                        .border(1.dp, sevAccent.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = insight.highlightValue,
                        style = MonoValueSmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold
                        ),
                        color = sevAccent,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun RankNumberBadge(
    rank: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.14f))
            .border(0.8.dp, color.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "$rank",
            style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = color
        )
    }
}

private fun prioritizeFactsByMetric(
    facts: List<DeviceInsight>,
    metric: UsageMetricFilter
): List<DeviceInsight> {
    return when (metric) {
        UsageMetricFilter.TIME -> facts.sortedBy {
            when (it.category) {
                InsightCategory.USAGE -> 0
                InsightCategory.BATTERY -> 1
                InsightCategory.NETWORK -> 2
            }
        }
        UsageMetricFilter.BATTERY_USED -> facts.sortedBy {
            when (it.category) {
                InsightCategory.BATTERY -> 0
                InsightCategory.USAGE -> 1
                InsightCategory.NETWORK -> 2
            }
        }
        UsageMetricFilter.NETWORK_USED -> facts.sortedBy {
            when (it.category) {
                InsightCategory.NETWORK -> 0
                InsightCategory.USAGE -> 1
                InsightCategory.BATTERY -> 2
            }
        }
        UsageMetricFilter.ALL -> facts
    }
}
