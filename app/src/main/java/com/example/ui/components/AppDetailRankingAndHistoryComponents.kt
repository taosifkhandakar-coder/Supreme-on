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
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.AppAllCategoryRankingsSnapshot
import com.example.domain.AppCategoryRankId
import com.example.domain.AppCategoryRankItem
import com.example.domain.AppDayHighlight
import com.example.domain.AppDetailedInsightsBundle
import com.example.domain.InsightCategory
import com.example.domain.RankingPeriod
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.fromRankingPeriod
import com.example.domain.toRankingPeriod
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.AppPackageMetadata
import java.util.Locale

enum class AppInsightsCategory(val label: String) {
    PEAK_DAYS("Peak Days"),
    TAKEAWAYS("Takeaways")
}

data class AppHistoryPeriodBucket(
    val badgeText: String,
    val title: String,
    val fgMs: Long,
    val onBatMs: Long,
    val mah: Double?,
    val energyJ: Double?,
    val netBytes: Long?,
    val sessions: Int,
    val pctOfDaySot: Double? = null,
    val drainRatePctHr: Double? = null,
    val trueBatteryMah: Double? = null,
    val trueBatteryFgMah: Double? = null,
    val trueBatteryBgMah: Double? = null,
    val trueBatteryCls: String? = null
)

@Composable
fun AppElevenCategoryRankingCard(
    snapshot: AppAllCategoryRankingsSnapshot?,
    selectedPeriod: RankingPeriod,
    onSelectPeriod: (RankingPeriod) -> Unit,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onCategoryClick: (AppCategoryRankId) -> Unit,
    modifier: Modifier = Modifier,
    timeFilterState: TimeFilterState? = null,
    onTimeFilterStateChange: ((TimeFilterState) -> Unit)? = null,
    earliestDate: String? = null
) {
    val tc = LocalTelemetryColors.current
    val items = snapshot?.items.orEmpty()
    val bestItem = items.filter { it.rank != null }.minByOrNull { it.rank!! }

    TelemetryCard(
        borderColor = tc.emerald.copy(alpha = 0.40f),
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.testTag("app_detail_11_cat_rankings")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onToggleExpanded)
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .testTag("app_detail_11_cat_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                GuruIconCircle(
                    icon = Icons.Filled.Leaderboard,
                    tint = tc.emerald,
                    size = 34.dp,
                    iconSize = 18.dp
                )
                Column {
                    Text(
                        text = "11-Category Rankings",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val minRankMins = ((snapshot?.minOnBatteryForegroundMs ?: com.example.domain.ResourceRankingEngine.MIN_ON_BATTERY_FOREGROUND_FOR_RANKING_MS) / 60_000L).toInt()
                    val minRankText = if (minRankMins == 0) "no min" else "${minRankMins}m"
                    Text(
                        text = if (snapshot != null && !snapshot.isQualifiedForRanking) {
                            "${selectedPeriod.label} • Unranked (${TimeAndFormatUtils.formatDurationSeconds(snapshot.onBatteryForegroundMs)} / $minRankText on battery)"
                        } else {
                            "${selectedPeriod.label} • ${snapshot?.totalQualifiedApps ?: 0} ranked app(s)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (bestItem?.rank != null) {
                    val bestRank = bestItem.rank
                    QualityTag(
                        text = "Best #$bestRank",
                        accent = if (bestRank <= 3) tc.amber else tc.emerald
                    )
                } else if (snapshot != null && !snapshot.isQualifiedForRanking) {
                    QualityTag(
                        text = "Unranked",
                        accent = tc.textMuted
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse 11-category rankings" else "Expand 11-category rankings",
                    tint = tc.textMuted
                )
            }
        }

        // Compact collapsed swipeable pipe strip of all 11 categories (rank + value only, no names)
        if (!expanded && items.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            val compactRowState = rememberLazyListState()
            val snapBehavior = rememberSnapFlingBehavior(lazyListState = compactRowState)
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                LazyRow(
                    state = compactRowState,
                    flingBehavior = snapBehavior,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tc.cardElevated)
                        .border(0.8.dp, tc.cardBorder.copy(alpha = 0.78f), RoundedCornerShape(10.dp))
                        .testTag("app_detail_11_cat_compact_swipe")
                ) {
                    itemsIndexed(
                        items = items,
                        key = { _, item -> item.category.name }
                    ) { idx, item ->
                        val accent = categoryAccent(item.category)
                        val available = item.rank != null
                        val highlighted = (item.rank ?: 999) <= 3
                        val rankDisplay = item.rank?.let { "#$it/${item.totalRanked}" } ?: "—"
                        val cellShape = RoundedCornerShape(7.dp)

                        Row(
                            modifier = Modifier
                                .height(IntrinsicSize.Min)
                                .testTag("app_rank_compact_${item.category.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (idx > 0) {
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 3.dp, vertical = 2.dp)
                                        .width(1.dp)
                                        .fillMaxHeight()
                                        .background(tc.cardBorder.copy(alpha = 0.85f))
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .widthIn(min = 104.dp)
                                    .clip(cellShape)
                                    .then(
                                        if (highlighted) {
                                            Modifier
                                                .background(accent.copy(alpha = 0.14f))
                                                .border(0.7.dp, accent.copy(alpha = 0.45f), cellShape)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = categoryIcon(item.category),
                                        contentDescription = item.category.label,
                                        tint = if (available) accent else tc.textMuted.copy(alpha = 0.6f),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = rankDisplay,
                                        style = MonoValueSmall.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = when {
                                            !available -> tc.textMuted
                                            highlighted -> accent
                                            else -> MaterialTheme.colorScheme.onSurface
                                        },
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.formattedValue,
                                    style = MonoValueSmall.copy(
                                        fontSize = 10.sp,
                                        fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (available) accent.copy(alpha = 0.94f) else tc.textMuted.copy(alpha = 0.65f),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Swipe ↔ to view all ${items.size} categories",
                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                        color = tc.textMuted
                    )
                    Text(
                        text = "${compactRowState.firstVisibleItemIndex + 1}/${items.size}",
                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                        color = tc.emerald
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Spacer(Modifier.height(4.dp))
                StandardTimeFilterBar(
                    state = timeFilterState ?: TimeFilterState.fromRankingPeriod(selectedPeriod),
                    onStateChange = { newState ->
                        if (onTimeFilterStateChange != null) {
                            onTimeFilterStateChange(newState)
                        } else {
                            onSelectPeriod(newState.toRankingPeriod())
                        }
                    },
                    earliestDate = earliestDate,
                    testTagPrefix = "app_rank_filter",
                    showNavigator = false
                )

                if (items.isEmpty()) {
                    Text(
                        text = "Loading category rankings...",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                } else {
                    Text(
                        text = "Tap any category to view all ranked apps",
                        style = MonoValueSmall.copy(fontSize = 10.sp),
                        color = tc.textMuted,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                    val minRankMins = ((snapshot?.minOnBatteryForegroundMs ?: com.example.domain.ResourceRankingEngine.MIN_ON_BATTERY_FOREGROUND_FOR_RANKING_MS) / 60_000L).toInt()
                    val minRankLabel = if (minRankMins == 0) "0m" else "${minRankMins}m"
                    items.forEach { item ->
                        AppCategoryRankRow(
                            item = item,
                            minRankLabel = minRankLabel,
                            onClick = { onCategoryClick(item.category) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppCategoryRankRow(
    item: AppCategoryRankItem,
    minRankLabel: String = "10m",
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val accent = categoryAccent(item.category)
    val rankText = if (item.rank != null && item.totalRanked > 0) {
        "#${item.rank} / ${item.totalRanked}"
    } else {
        "Unranked"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tc.cardElevated)
            .border(
                width = 0.8.dp,
                color = if ((item.rank ?: 999) <= 3) accent.copy(alpha = 0.45f) else tc.cardBorder.copy(alpha = 0.78f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 10.dp)
            .testTag("app_rank_cat_${item.category.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = categoryIcon(item.category),
                contentDescription = item.category.label,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.category.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.sharePct != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(accent.copy(alpha = 0.16f))
                            .border(0.8.dp, accent.copy(alpha = 0.48f), RoundedCornerShape(7.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                            .testTag("app_rank_share_${item.category.name.lowercase()}")
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f%% share", item.sharePct),
                            style = MonoValueSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = accent,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                } else {
                    Text(
                        text = when {
                            item.belowOnBatteryThreshold && item.isRateMetric -> "Rate • <$minRankLabel on battery"
                            item.belowOnBatteryThreshold -> "Unranked • <$minRankLabel on battery"
                            item.isRateMetric && item.rank != null -> "Rate metric"
                            else -> "No activity"
                        },
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = tc.textMuted,
                        maxLines = 1
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = item.formattedValue,
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                    color = when {
                        item.rank != null -> accent
                        item.belowOnBatteryThreshold -> tc.textMuted
                        else -> tc.textMuted
                    },
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = rankText,
                    style = MonoValueSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = if ((item.rank ?: 999) <= 3) FontWeight.Bold else FontWeight.SemiBold
                    ),
                    color = when {
                        item.rank == 1 -> tc.amber
                        item.rank != null && item.rank <= 3 -> tc.emerald
                        item.rank != null -> MaterialTheme.colorScheme.onSurface
                        else -> tc.textMuted
                    },
                    maxLines = 1
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Open ${item.category.label} leaderboard",
                tint = tc.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
        if (item.rank != null && item.relativeFraction > 0f) {
            Spacer(Modifier.height(7.dp))
            BatteryProgressBar(
                fraction = item.relativeFraction.coerceIn(0.03f, 1f),
                accent = accent,
                heightDp = 4
            )
        }
    }
}

fun LazyListScope.appDetailedInsightsSectionItems(
    appName: String,
    bundle: AppDetailedInsightsBundle,
    selectedCategory: AppInsightsCategory,
    onSelectCategory: (AppInsightsCategory) -> Unit
) {
    item(key = "app_detail_insights_overview_pipe") {
        val tc = LocalTelemetryColors.current
        val peak = bundle.top10LongestDays.firstOrNull()
        val trendValue = bundle.recent7DayDeltaPct?.let { d ->
            val sign = if (d >= 0) "+" else ""
            "$sign$d%"
        } ?: bundle.recent7DayAvgMs?.let { TimeAndFormatUtils.formatDurationSeconds(it) } ?: "—"

        UsageOverviewPipeCard(
            modifier = Modifier.testTag("app_detail_insights_overview"),
            rows = listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.EmojiEvents,
                        contentDescription = "Peak day",
                        primaryText = peak?.let { TimeAndFormatUtils.formatDurationSeconds(it.foregroundMs) } ?: "—",
                        secondaryText = peak?.localDate ?: "No peak yet",
                        accent = tc.amber,
                        available = peak != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Whatshot,
                        contentDescription = "Streak",
                        primaryText = "${bundle.currentStreakDays}d · ${bundle.longestStreakDays}d best",
                        secondaryText = bundle.activeDayRatioPct?.let { String.format(Locale.US, "%.0f%% active days", it) } ?: "consistency",
                        accent = tc.emerald,
                        available = bundle.longestStreakDays > 0
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Timeline,
                        contentDescription = "7-day trend",
                        primaryText = trendValue,
                        secondaryText = bundle.recent7DayAvgMs?.let { "7d ${TimeAndFormatUtils.formatDurationSeconds(it)}/d" } ?: "7-day avg",
                        accent = tc.cyan,
                        available = bundle.recent7DayAvgMs != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Timelapse,
                        contentDescription = "Average session",
                        primaryText = TimeAndFormatUtils.formatDurationSeconds(bundle.avgSessionMs),
                        secondaryText = "${bundle.totalSessions}× · ${bundle.totalLaunches} launches",
                        accent = tc.appForeground,
                        available = bundle.totalSessions > 0
                    )
                )
            )
        )
    }

    item(key = "app_detail_insights_controls") {
        val tc = LocalTelemetryColors.current
        TelemetryCard(
            contentPadding = PaddingValues(14.dp),
            modifier = Modifier.testTag("app_detail_insights_controls")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("$appName Intelligence", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Peak-day pipe cards & behavioral takeaways",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
                QualityTag(text = "${bundle.activeDaysCount}d", accent = tc.emerald)
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppInsightsCategory.entries.forEach { cat ->
                    val count = when (cat) {
                        AppInsightsCategory.PEAK_DAYS -> bundle.top10LongestDays.size
                        AppInsightsCategory.TAKEAWAYS -> bundle.facts.size
                    }
                    FilterChip(
                        selected = cat == selectedCategory,
                        onClick = { onSelectCategory(cat) },
                        label = { Text("${cat.label} ($count)", maxLines = 1, softWrap = false) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = tc.emerald.copy(alpha = 0.18f),
                            selectedLabelColor = tc.emerald
                        ),
                        modifier = Modifier.testTag("app_insights_cat_${cat.name.lowercase()}")
                    )
                }
            }
        }
    }

    when (selectedCategory) {
        AppInsightsCategory.PEAK_DAYS -> {
            if (bundle.top10LongestDays.isEmpty()) {
                item(key = "app_detail_insights_peaks_empty") {
                    TelemetryCard {
                        EmptyTelemetryState(
                            icon = Icons.Filled.CalendarMonth,
                            title = "No Daily Records Yet",
                            subtitle = "Once $appName records foreground activity, its top 10 longest days will appear here."
                        )
                    }
                }
            } else {
                val maxDayMs = bundle.top10LongestDays.firstOrNull()?.foregroundMs?.coerceAtLeast(1L) ?: 1L
                itemsIndexed(
                    items = bundle.top10LongestDays,
                    key = { _, day -> "app_insight_peak_${day.rank}_${day.localDate}" }
                ) { _, day ->
                    AppPeakDayPipeCard(
                        day = day,
                        maxDayMs = maxDayMs
                    )
                }
            }
        }

        AppInsightsCategory.TAKEAWAYS -> {
            if (bundle.facts.isEmpty()) {
                item(key = "app_detail_insights_facts_empty") {
                    TelemetryCard {
                        EmptyTelemetryState(
                            icon = Icons.Filled.Insights,
                            title = "Gathering Insights",
                            subtitle = "Keep using $appName to surface peak windows, session habits, drain rates, and trends."
                        )
                    }
                }
            } else {
                item(key = "app_detail_insights_facts_mix") {
                    val tc = LocalTelemetryColors.current
                    val uCount = bundle.facts.count { it.category == InsightCategory.USAGE }
                    val bCount = bundle.facts.count { it.category == InsightCategory.BATTERY }
                    val nCount = bundle.facts.count { it.category == InsightCategory.NETWORK }
                    UsageOverviewPipeCard(
                        rows = listOf(
                            listOf(
                                UsagePipeCell(Icons.Filled.Schedule, "Usage facts", "$uCount usage", accent = tc.cyan),
                                UsagePipeCell(Icons.Filled.BatteryStd, "Battery facts", "$bCount battery", accent = tc.amber),
                                UsagePipeCell(Icons.Filled.DataUsage, "Network facts", "$nCount network", accent = tc.networkTotal)
                            )
                        )
                    )
                }
                itemsIndexed(
                    items = bundle.facts,
                    key = { idx, fact -> "app_insight_fact_${idx}_${fact.title}" }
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
private fun AppPeakDayPipeCard(
    day: AppDayHighlight,
    maxDayMs: Long
) {
    val tc = LocalTelemetryColors.current
    val rankColor = when (day.rank) {
        1 -> tc.amber
        2 -> tc.cyan
        3 -> tc.emerald
        else -> tc.cyan
    }
    val fraction = (day.foregroundMs.toDouble() / maxDayMs.toDouble()).toFloat().coerceIn(0f, 1f)

    TelemetryCard(
        borderColor = if (day.rank <= 3) rankColor.copy(alpha = 0.42f) else tc.cardBorder.copy(alpha = 0.88f),
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.testTag("app_detail_top_day_${day.rank}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(rankColor.copy(alpha = if (day.rank <= 3) 0.20f else 0.12f))
                    .border(0.8.dp, rankColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#${day.rank}",
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                    color = if (day.rank <= 3) rankColor else MaterialTheme.colorScheme.onSurface
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = day.localDate,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${day.sessionCount} sess • ${day.launchCount} launch(es)",
                    style = MonoValueSmall.copy(fontSize = 10.sp),
                    color = tc.textMuted
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = TimeAndFormatUtils.formatDurationSeconds(day.foregroundMs),
                    style = MonoValueSmall.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    color = rankColor,
                    maxLines = 1,
                    softWrap = false
                )
                day.pctOfDeviceDaySot?.let { pct ->
                    Text(
                        text = String.format(Locale.US, "%.1f%% of day SOT", pct),
                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                        color = tc.textMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        BatteryProgressBar(fraction = fraction, accent = rankColor, heightDp = 5)
        Spacer(Modifier.height(10.dp))

        UsageMultiRowPipeBox(
            rows = listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Timelapse,
                        contentDescription = "On-battery foreground time",
                        primaryText = TimeAndFormatUtils.formatDurationSeconds(day.onBatteryMs),
                        secondaryText = "on battery",
                        accent = tc.cyan,
                        available = day.onBatteryMs > 0L
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Apps,
                        contentDescription = "Sessions",
                        primaryText = "${day.sessionCount}×",
                        secondaryText = "sessions",
                        accent = tc.appForeground,
                        available = day.sessionCount > 0
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.BatteryChargingFull,
                        contentDescription = "Charging foreground time",
                        primaryText = TimeAndFormatUtils.formatDurationSeconds(day.chargingMs),
                        secondaryText = "charging",
                        accent = tc.emerald,
                        available = day.chargingMs > 0L
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.BatteryStd,
                        contentDescription = "Battery used",
                        primaryText = day.attributedMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                        accent = tc.amber,
                        available = day.attributedMah != null && day.attributedMah > 0.0
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Speed,
                        contentDescription = "Drain rate",
                        primaryText = TimeAndFormatUtils.formatPctPerHour(day.batteryRatePctPerHr),
                        accent = tc.coral,
                        available = day.batteryRatePctPerHr != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.DataUsage,
                        contentDescription = "Network data",
                        primaryText = day.networkBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                        accent = tc.networkTotal,
                        available = day.networkBytes != null && day.networkBytes > 0L
                    )
                )
            )
        )
    }
}

@Composable
fun AppHistoryOverviewPipeCard(
    buckets: List<AppHistoryPeriodBucket>,
    periodLabel: String,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val totalFg = buckets.sumOf { it.fgMs }
    val avgFg = if (buckets.isNotEmpty()) totalFg / buckets.size else 0L
    val peak = buckets.maxByOrNull { it.fgMs }
    val totalMah = buckets.mapNotNull { it.mah }.takeIf { it.isNotEmpty() }?.sum()
    val totalNet = buckets.mapNotNull { it.netBytes }.takeIf { it.isNotEmpty() }?.sum()

    UsageOverviewPipeCard(
        modifier = modifier.testTag("app_detail_history_overview"),
        rows = listOf(
            listOf(
                UsagePipeCell(
                    icon = Icons.Filled.History,
                    contentDescription = "Bucket count",
                    primaryText = "${buckets.size} $periodLabel",
                    secondaryText = "Avg ${TimeAndFormatUtils.formatDurationSeconds(avgFg)}",
                    accent = tc.cyan
                ),
                UsagePipeCell(
                    icon = Icons.Filled.EmojiEvents,
                    contentDescription = "Peak bucket",
                    primaryText = peak?.let { TimeAndFormatUtils.formatDurationSeconds(it.fgMs) } ?: "—",
                    secondaryText = peak?.title ?: "No peak",
                    accent = tc.amber,
                    available = peak != null
                )
            ),
            listOf(
                UsagePipeCell(
                    icon = Icons.Filled.BatteryStd,
                    contentDescription = "Total battery across buckets",
                    primaryText = totalMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                    secondaryText = "window mAh",
                    accent = tc.amber,
                    available = totalMah != null
                ),
                UsagePipeCell(
                    icon = Icons.Filled.DataUsage,
                    contentDescription = "Total data across buckets",
                    primaryText = totalNet?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                    secondaryText = "window data",
                    accent = tc.networkTotal,
                    available = totalNet != null
                )
            )
        )
    )
}

@Composable
fun AppHistoryPipeCard(
    bucket: AppHistoryPeriodBucket,
    maxFgMs: Long,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val fraction = if (maxFgMs > 0L) {
        (bucket.fgMs.toDouble() / maxFgMs.toDouble()).toFloat().coerceIn(0f, 1f)
    } else 0f

    TelemetryCard(
        contentPadding = PaddingValues(13.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(tc.amber.copy(alpha = 0.16f))
                    .border(0.8.dp, tc.amber.copy(alpha = 0.42f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = bucket.badgeText,
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
                    color = tc.amber,
                    maxLines = 1
                )
            }
            Text(
                text = bucket.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = tc.cyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = TimeAndFormatUtils.formatDurationSeconds(bucket.fgMs),
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    softWrap = false
                )
                bucket.pctOfDaySot?.let { pct ->
                    Text(
                        text = String.format(Locale.US, "%.1f%% SOT", pct),
                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                        color = tc.emerald,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        if (fraction > 0f) {
            Spacer(Modifier.height(8.dp))
            BatteryProgressBar(
                fraction = fraction.coerceIn(0.03f, 1f),
                accent = tc.cyan,
                heightDp = 5
            )
        }

        Spacer(Modifier.height(9.dp))
        UsageMultiRowPipeBox(
            rows = buildList {
                add(
                    listOf(
                        UsagePipeCell(
                            icon = Icons.Filled.Apps,
                            contentDescription = "Sessions",
                            primaryText = "${bucket.sessions}×",
                            secondaryText = "sessions",
                            accent = tc.appForeground,
                            available = bucket.sessions > 0
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.Timelapse,
                            contentDescription = "On-battery duration",
                            primaryText = TimeAndFormatUtils.formatDurationSeconds(bucket.onBatMs),
                            secondaryText = "on battery",
                            accent = tc.cyan,
                            available = bucket.onBatMs > 0L
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.BatteryStd,
                            contentDescription = "Battery used",
                            primaryText = bucket.mah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                            accent = tc.amber,
                            available = bucket.mah != null && bucket.mah > 0.0
                        )
                    )
                )
                add(
                    listOf(
                        UsagePipeCell(
                            icon = Icons.Filled.Speed,
                            contentDescription = "Drain rate",
                            primaryText = TimeAndFormatUtils.formatPctPerHour(bucket.drainRatePctHr),
                            accent = tc.coral,
                            available = bucket.drainRatePctHr != null
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.ElectricBolt,
                            contentDescription = "Energy used",
                            primaryText = bucket.energyJ?.let { TimeAndFormatUtils.formatEnergyJ(it) } ?: "—",
                            accent = tc.amber,
                            available = bucket.energyJ != null && bucket.energyJ > 0.0
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.DataUsage,
                            contentDescription = "Network data",
                            primaryText = bucket.netBytes?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                            accent = tc.networkTotal,
                            available = bucket.netBytes != null && bucket.netBytes > 0L
                        )
                    )
                )
                if (bucket.trueBatteryMah != null && bucket.trueBatteryMah > 0.05) {
                    add(
                        listOf(
                            UsagePipeCell(
                                icon = Icons.Filled.Verified,
                                contentDescription = "True Battery Use",
                                primaryText = "True ${TimeAndFormatUtils.formatMah(bucket.trueBatteryMah)}",
                                secondaryText = "FG ${String.format(Locale.US, "%.1f", bucket.trueBatteryFgMah ?: 0.0)} / BG ${String.format(Locale.US, "%.1f", bucket.trueBatteryBgMah ?: 0.0)} • ${bucket.trueBatteryCls.orEmpty()}",
                                accent = tc.trueBattery
                            )
                        )
                    )
                }
            }
        )
    }
}

@Composable
internal fun categoryAccent(cat: AppCategoryRankId): Color {
    val tc = LocalTelemetryColors.current
    return when (cat) {
        AppCategoryRankId.FOREGROUND_TIME,
        AppCategoryRankId.ON_BATTERY_TIME -> tc.cyan
        AppCategoryRankId.SESSIONS,
        AppCategoryRankId.RANKING_POINTS -> tc.appForeground
        AppCategoryRankId.BATTERY_MAH,
        AppCategoryRankId.ENERGY_J -> tc.amber
        AppCategoryRankId.BATTERY_RATE -> tc.coral
        AppCategoryRankId.AVG_POWER -> tc.power
        AppCategoryRankId.NETWORK_TOTAL -> tc.networkTotal
        AppCategoryRankId.NETWORK_WIFI -> tc.wifi
        AppCategoryRankId.NETWORK_MOBILE -> tc.mobile
    }
}

internal fun categoryIcon(cat: AppCategoryRankId): ImageVector = when (cat) {
    AppCategoryRankId.FOREGROUND_TIME -> Icons.Filled.Schedule
    AppCategoryRankId.ON_BATTERY_TIME -> Icons.Filled.Timelapse
    AppCategoryRankId.SESSIONS -> Icons.Filled.Apps
    AppCategoryRankId.BATTERY_MAH -> Icons.Filled.BatteryStd
    AppCategoryRankId.BATTERY_RATE -> Icons.Filled.Speed
    AppCategoryRankId.ENERGY_J -> Icons.Filled.ElectricBolt
    AppCategoryRankId.AVG_POWER -> Icons.Filled.Bolt
    AppCategoryRankId.NETWORK_TOTAL -> Icons.Filled.DataUsage
    AppCategoryRankId.NETWORK_WIFI -> Icons.Filled.Wifi
    AppCategoryRankId.NETWORK_MOBILE -> Icons.Filled.CellTower
    AppCategoryRankId.RANKING_POINTS -> Icons.Filled.Leaderboard
}
