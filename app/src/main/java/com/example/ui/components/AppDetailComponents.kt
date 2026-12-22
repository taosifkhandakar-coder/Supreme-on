package com.example.ui.components

import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.Whatshot
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.domain.AppDayHighlight
import com.example.domain.AppDetailedInsightsBundle
import com.example.domain.DeviceHourly24hContext
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.util.Locale

@Composable
fun AppDetailHeroCard(
    appName: String,
    packageName: String,
    iconDrawable: Drawable?,
    bundle: AppDetailedInsightsBundle,
    isLiveNow: Boolean,
    isSystemApp: Boolean?,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val accent = if (isLiveNow) tc.emerald else tc.cyan
    val peakDay = bundle.top10LongestDays.firstOrNull()

    GuruHeroCard(
        accent = accent,
        modifier = modifier.testTag("app_detail_hero_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AppIconBadge(
                drawable = iconDrawable,
                appName = appName,
                modifier = Modifier.size(52.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = appName,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                    )
                    if (isLiveNow) {
                        QualityTag("LIVE NOW", tc.emerald)
                    } else if (isSystemApp == true) {
                        QualityTag("SYSTEM", tc.textMuted)
                    }
                }
                Text(
                    text = packageName,
                    style = MonoValueSmall.copy(fontSize = 11.sp),
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QualityTag(
                        text = "${bundle.activeDaysCount} active day(s)",
                        accent = tc.cyan
                    )
                    bundle.timeOfDayLabel?.let { tod ->
                        QualityTag(text = tod, accent = tc.amber)
                    }
                }
            }
        }

        if (bundle.firstDate != null && bundle.lastDate != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Tracked window: ${bundle.firstDate} → ${bundle.lastDate}",
                style = MonoValueSmall.copy(fontSize = 11.sp),
                color = tc.textMuted
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "Total Foreground",
                value = TimeAndFormatUtils.formatDurationSeconds(bundle.totalForegroundMs),
                icon = Icons.Filled.Schedule,
                accent = tc.cyan,
                badge = bundle.shareOfTrackedSotPct?.let {
                    "${String.format(Locale.US, "%.1f%%", it)} of screen time"
                } ?: "${bundle.totalSessions} session(s)",
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Daily Average",
                value = TimeAndFormatUtils.formatDurationSeconds(bundle.dailyAvgWhenActiveMs),
                icon = Icons.Filled.Timelapse,
                accent = tc.emerald,
                badge = bundle.recent7DayAvgMs?.let {
                    "7d avg ${TimeAndFormatUtils.formatDurationSeconds(it)}"
                } ?: "${bundle.totalSessions} sess",
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "Peak Single Day",
                value = peakDay?.let { TimeAndFormatUtils.formatDurationSeconds(it.foregroundMs) } ?: "—",
                icon = Icons.Filled.EmojiEvents,
                accent = tc.amber,
                badge = peakDay?.localDate ?: "No daily peak",
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Battery Use Rate",
                value = TimeAndFormatUtils.formatPctPerHour(bundle.drainRatePctPerHr),
                icon = Icons.Filled.Speed,
                accent = if ((bundle.drainRatePctPerHr ?: 0.0) >= 20.0) tc.coral else tc.amber,
                badge = bundle.totalAttributedMah?.let {
                    "${TimeAndFormatUtils.formatMah(it)} • ${TimeAndFormatUtils.formatPowerW(bundle.avgPowerW)}"
                } ?: "On-bat ${TimeAndFormatUtils.formatDurationSeconds(bundle.onBatteryForegroundMs)}",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun AppUsageAndPowerSplitCard(
    bundle: AppDetailedInsightsBundle
) {
    val tc = LocalTelemetryColors.current
    val onBatMs = bundle.onBatteryForegroundMs.coerceAtLeast(0L)
    val chgMs = bundle.chargingForegroundMs.coerceAtLeast(0L)
    val recMs = bundle.recoveredForegroundMs.coerceAtLeast(0L)
    val splitTotal = (onBatMs + chgMs + recMs).coerceAtLeast(1L)
    val hasAnySplit = (onBatMs + chgMs + recMs) > 0L
    val onBatPct = if (hasAnySplit) (onBatMs * 100.0 / splitTotal).coerceIn(0.0, 100.0) else 0.0
    val chgPct = if (hasAnySplit) (chgMs * 100.0 / splitTotal).coerceIn(0.0, 100.0) else 0.0
    val recPct = if (hasAnySplit && recMs > 0L) (recMs * 100.0 / splitTotal).coerceIn(0.0, 100.0) else 0.0

    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = Modifier.testTag("app_detail_screen_time_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Screen Time & Session Breakdown", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (bundle.trackedWindowDays > 0) {
                        "Active ${bundle.activeDaysCount} of ${bundle.trackedWindowDays} tracked calendar day(s)"
                    } else {
                        "Sessions, streaks & power state split"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            bundle.activeDayRatioPct?.let { ratio ->
                QualityTag(text = String.format(Locale.US, "%.0f%% active", ratio), accent = tc.emerald)
            }
        }
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "Sessions",
                value = "${bundle.totalSessions}",
                icon = Icons.Filled.CalendarMonth,
                accent = tc.cyan,
                badge = bundle.launchesPerSession?.let {
                    "${bundle.totalLaunches} launches (${String.format(Locale.US, "%.1f×", it)}/sess)"
                } ?: "${bundle.totalLaunches} launch(es)",
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Avg Session",
                value = TimeAndFormatUtils.formatDurationSeconds(bundle.avgSessionMs),
                icon = Icons.Filled.Timelapse,
                accent = tc.emerald,
                badge = "${bundle.activeDaysCount} active day(s)",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))
        UsageMultiRowPipeBox(
            rows = listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Schedule,
                        contentDescription = "Weekday average screen time",
                        primaryText = bundle.weekdayAvgMs?.let { TimeAndFormatUtils.formatDurationSeconds(it) } ?: "—",
                        secondaryText = "weekday avg",
                        accent = tc.cyan,
                        available = bundle.weekdayAvgMs != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Timelapse,
                        contentDescription = "Weekend average screen time",
                        primaryText = bundle.weekendAvgMs?.let { TimeAndFormatUtils.formatDurationSeconds(it) } ?: "—",
                        secondaryText = "weekend avg",
                        accent = tc.amber,
                        available = bundle.weekendAvgMs != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Timeline,
                        contentDescription = "Median daily screen time",
                        primaryText = bundle.medianDailyMs?.let { TimeAndFormatUtils.formatDurationSeconds(it) } ?: "—",
                        secondaryText = "median day",
                        accent = tc.emerald,
                        available = bundle.medianDailyMs != null
                    )
                ),
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.Whatshot,
                        contentDescription = "Current streak",
                        primaryText = "${bundle.currentStreakDays}d streak",
                        secondaryText = "current",
                        accent = if (bundle.currentStreakDays >= 3) tc.amber else tc.cyan,
                        available = bundle.currentStreakDays > 0
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.EmojiEvents,
                        contentDescription = "Longest streak",
                        primaryText = "${bundle.longestStreakDays}d best",
                        secondaryText = "longest run",
                        accent = tc.emerald,
                        available = bundle.longestStreakDays > 0
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.CalendarMonth,
                        contentDescription = "Active day ratio",
                        primaryText = bundle.activeDayRatioPct?.let { String.format(Locale.US, "%.0f%%", it) } ?: "—",
                        secondaryText = "${bundle.activeDaysCount}/${bundle.trackedWindowDays}d",
                        accent = tc.cyan,
                        available = bundle.activeDayRatioPct != null
                    )
                )
            )
        )

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "On-Battery ${TimeAndFormatUtils.formatDurationSeconds(onBatMs)} (${String.format(Locale.US, "%.0f%%", onBatPct)})",
                style = MonoValueSmall.copy(fontSize = 11.sp),
                color = tc.cyan
            )
            Text(
                text = "Charging ${TimeAndFormatUtils.formatDurationSeconds(chgMs)} (${String.format(Locale.US, "%.0f%%", chgPct)})",
                style = MonoValueSmall.copy(fontSize = 11.sp),
                color = tc.emerald
            )
        }
        if (recMs > 0L) {
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ProvenanceLegendSwatch(isRecovered = true)
                Text(
                    text = "Recovered ${TimeAndFormatUtils.formatDurationSeconds(recMs)} (${String.format(Locale.US, "%.0f%%", recPct)}) · power state unknown",
                    style = MonoValueSmall.copy(fontSize = 11.sp),
                    color = tc.amber
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        if (recMs > 0L) {
            val cyanColor = tc.cyan
            val emeraldColor = tc.emerald
            val amberColor = tc.amber
            val trackColor = tc.textMuted.copy(alpha = 0.14f)
            androidx.compose.foundation.Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .testTag("app_power_split_3seg_bar")
            ) {
                val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(color = trackColor, size = size, cornerRadius = r)
                val clip = androidx.compose.ui.graphics.Path().apply {
                    addRoundRect(
                        androidx.compose.ui.geometry.RoundRect(
                            androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, size),
                            r
                        )
                    )
                }
                clipPath(clip) {
                    val wOn = size.width * (onBatMs.toFloat() / splitTotal.toFloat())
                    val wChg = size.width * (chgMs.toFloat() / splitTotal.toFloat())
                    val wRec = (size.width - wOn - wChg).coerceAtLeast(0f)
                    if (wOn > 0f) {
                        drawRect(cyanColor, androidx.compose.ui.geometry.Offset.Zero, androidx.compose.ui.geometry.Size(wOn, size.height))
                    }
                    if (wChg > 0f) {
                        drawRect(emeraldColor, androidx.compose.ui.geometry.Offset(wOn, 0f), androidx.compose.ui.geometry.Size(wChg, size.height))
                    }
                    if (wRec > 0f) {
                        val startX = wOn + wChg
                        drawRect(amberColor.copy(alpha = 0.30f), androidx.compose.ui.geometry.Offset(startX, 0f), androidx.compose.ui.geometry.Size(wRec, size.height))
                        var x = startX - size.height
                        val endX = startX + wRec + size.height
                        while (x < endX) {
                            drawLine(
                                color = amberColor,
                                start = androidx.compose.ui.geometry.Offset(x, size.height),
                                end = androidx.compose.ui.geometry.Offset(x + size.height, 0f),
                                strokeWidth = 3f
                            )
                            x += 10f
                        }
                    }
                }
            }
        } else {
            DualSplitBar(
                leftWeight = onBatPct.toFloat(),
                rightWeight = chgPct.toFloat(),
                leftColor = tc.cyan,
                rightColor = tc.emerald
            )
        }
    }
}

@Composable
fun AppBatteryAnalyticsCard(
    bundle: AppDetailedInsightsBundle
) {
    val tc = LocalTelemetryColors.current
    val energyWhText = bundle.totalEnergyJ?.let {
        String.format(Locale.US, "%.2f Wh (%s)", it / 3600.0, TimeAndFormatUtils.formatEnergyJ(it))
    } ?: "Unavailable"
    val avgCurrentMa = if (bundle.totalAttributedMah != null && bundle.onBatteryForegroundMs > 0L) {
        bundle.totalAttributedMah / (bundle.onBatteryForegroundMs / 3_600_000.0)
    } else null

    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = Modifier.testTag("app_detail_battery_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Battery Consumption & Efficiency", style = MaterialTheme.typography.titleMedium)
            QualityTag(
                text = TimeAndFormatUtils.formatPctPerHour(bundle.drainRatePctPerHr),
                accent = tc.amber
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "Battery Used",
                value = TimeAndFormatUtils.formatMah(bundle.totalAttributedMah),
                icon = Icons.Filled.BatteryStd,
                accent = tc.amber,
                badge = "On-bat ${TimeAndFormatUtils.formatDurationSeconds(bundle.onBatteryForegroundMs)}",
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Avg Power",
                value = TimeAndFormatUtils.formatPowerW(bundle.avgPowerW),
                icon = Icons.Filled.Bolt,
                accent = tc.power,
                badge = avgCurrentMa?.let { "${TimeAndFormatUtils.formatCurrentMa(it)}/s" } ?: "Rate unavailable",
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        GuruKvRow("Estimated Energy", energyWhText, leadingIcon = Icons.Filled.ElectricBolt, iconTint = tc.amber)
        GuruKvRow(
            "Drain Intensity",
            TimeAndFormatUtils.formatPctPerHour(bundle.drainRatePctPerHr),
            valueColor = if ((bundle.drainRatePctPerHr ?: 0.0) >= 20.0) tc.coral else tc.emerald,
            leadingIcon = Icons.Filled.Speed,
            iconTint = tc.coral
        )
        GuruKvRow(
            "Battery per Session",
            bundle.avgMahPerSession?.let { String.format(Locale.US, "%.2f mAh", it) } ?: "Unavailable",
            valueColor = tc.amber,
            leadingIcon = Icons.Filled.BatteryStd,
            iconTint = tc.amber
        )
        GuruKvRow(
            "Energy per Session",
            bundle.avgEnergyJPerSession?.let { TimeAndFormatUtils.formatEnergyJ(it) } ?: "Unavailable",
            valueColor = tc.amber,
            leadingIcon = Icons.Filled.ElectricBolt,
            iconTint = tc.amber
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Attributed from hardware battery current & energy counters while active on battery.",
            style = MaterialTheme.typography.labelSmall,
            color = tc.textMuted
        )
    }
}

@Composable
fun AppNetworkAnalyticsCard(
    bundle: AppDetailedInsightsBundle
) {
    val tc = LocalTelemetryColors.current
    val totalNet = bundle.totalNetworkBytes ?: 0L
    val wifiPct = if (totalNet > 0L) ((bundle.totalWifiBytes ?: 0L) * 100.0 / totalNet).coerceIn(0.0, 100.0) else 0.0
    val mobPct = if (totalNet > 0L) (100.0 - wifiPct).coerceAtLeast(0.0) else 0.0

    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = Modifier.testTag("app_detail_network_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Network Footprint", style = MaterialTheme.typography.titleMedium)
            QualityTag(text = TimeAndFormatUtils.formatBytes(bundle.totalNetworkBytes), accent = tc.networkTotal)
        }
        Spacer(Modifier.height(10.dp))

        if (totalNet > 0L) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Wi-Fi ${TimeAndFormatUtils.formatBytes(bundle.totalWifiBytes)} (${String.format(Locale.US, "%.0f%%", wifiPct)})",
                    style = MonoValueSmall.copy(fontSize = 11.sp),
                    color = tc.wifi
                )
                Text(
                    "Mobile ${TimeAndFormatUtils.formatBytes(bundle.totalMobileBytes)} (${String.format(Locale.US, "%.0f%%", mobPct)})",
                    style = MonoValueSmall.copy(fontSize = 11.sp),
                    color = tc.mobile
                )
            }
            Spacer(Modifier.height(6.dp))
            DualSplitBar(
                leftWeight = wifiPct.toFloat(),
                rightWeight = mobPct.toFloat(),
                leftColor = tc.wifi,
                rightColor = tc.mobile
            )
            Spacer(Modifier.height(10.dp))
        }

        GuruKvRow("Download (RX)", TimeAndFormatUtils.formatBytes(bundle.totalDownloadBytes), leadingIcon = Icons.Filled.ArrowDownward, iconTint = tc.download)
        GuruKvRow("Upload (TX)", TimeAndFormatUtils.formatBytes(bundle.totalUploadBytes), leadingIcon = Icons.Filled.ArrowUpward, iconTint = tc.upload)
        GuruKvRow(
            "Wi-Fi (↓ / ↑)",
            "${TimeAndFormatUtils.formatBytes(bundle.wifiRxBytes)} / ${TimeAndFormatUtils.formatBytes(bundle.wifiTxBytes)}",
            leadingIcon = Icons.Filled.Wifi,
            iconTint = tc.wifi
        )
        GuruKvRow(
            "Mobile (↓ / ↑)",
            "${TimeAndFormatUtils.formatBytes(bundle.mobileRxBytes)} / ${TimeAndFormatUtils.formatBytes(bundle.mobileTxBytes)}",
            leadingIcon = Icons.Filled.CellTower,
            iconTint = tc.mobile
        )
        GuruKvRow(
            "Data per Session",
            bundle.avgNetBytesPerSession?.let { TimeAndFormatUtils.formatBytes(it) } ?: "Unavailable",
            valueColor = tc.networkTotal,
            leadingIcon = Icons.Filled.DataUsage,
            iconTint = tc.networkTotal
        )
    }
}

@Composable
fun AppInsightsFactsCard(
    appName: String,
    bundle: AppDetailedInsightsBundle
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = Modifier.testTag("app_detail_insights_section")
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
                GuruIconCircle(icon = Icons.Filled.Insights, tint = tc.emerald, size = 30.dp, iconSize = 16.dp)
                Column {
                    Text("$appName Insights", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Focused usage, session, battery & network discoveries",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            QualityTag(text = "${bundle.facts.size} facts", accent = tc.emerald)
        }
        Spacer(Modifier.height(10.dp))
        if (bundle.facts.isEmpty()) {
            EmptyTelemetryState(
                icon = Icons.Filled.Insights,
                title = "Gathering Insights",
                subtitle = "Keep using $appName to surface peak windows, session habits, drain rates, and trends."
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                bundle.facts.forEach { fact ->
                    InsightFactTile(insight = fact)
                }
            }
        }
    }
}

@Composable
fun AppTop10LongestDaysCard(
    appName: String,
    days: List<AppDayHighlight>
) {
    val tc = LocalTelemetryColors.current
    val maxDayMs = days.firstOrNull()?.foregroundMs?.coerceAtLeast(1L) ?: 1L

    TelemetryCard(
        contentPadding = PaddingValues(15.dp),
        modifier = Modifier.testTag("app_detail_top10_days")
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
                GuruIconCircle(icon = Icons.Filled.EmojiEvents, tint = tc.amber, size = 32.dp, iconSize = 17.dp)
                Column {
                    Text("Top 10 Longest Usage Days", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Highest single-day foreground records for $appName",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            QualityTag(text = "${days.size} day(s)", accent = tc.amber)
        }
        Spacer(Modifier.height(10.dp))

        if (days.isEmpty()) {
            EmptyTelemetryState(
                icon = Icons.Filled.CalendarMonth,
                title = "No Daily Records Yet",
                subtitle = "Once $appName records foreground activity, its top 10 longest days will be ranked here."
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                days.forEach { day ->
                    val rankColor = when (day.rank) {
                        1 -> tc.amber
                        2 -> tc.cyan
                        3 -> tc.emerald
                        else -> tc.textMuted
                    }
                    val fraction = (day.foregroundMs.toDouble() / maxDayMs.toDouble()).toFloat().coerceIn(0f, 1f)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = tc.cardElevated,
                        border = BorderStroke(
                            0.8.dp,
                            if (day.rank == 1) tc.amber.copy(alpha = 0.40f) else tc.cardBorder.copy(alpha = 0.7f)
                        ),
                        modifier = Modifier.testTag("app_detail_top_day_${day.rank}")
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                RankNumberBadge(rank = day.rank, color = rankColor)
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = day.localDate,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = TimeAndFormatUtils.formatDurationSeconds(day.foregroundMs),
                                            style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                                            color = if (day.rank <= 3) rankColor else tc.cyan
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    BatteryProgressBar(
                                        fraction = fraction,
                                        accent = if (day.rank <= 3) rankColor else tc.cyan,
                                        heightDp = 5
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = buildList {
                                    day.pctOfDeviceDaySot?.let {
                                        add("${String.format(Locale.US, "%.1f%%", it)} of day SOT")
                                    }
                                    if (day.sessionCount > 0) add("${day.sessionCount} sess")
                                    if (day.onBatteryMs > 0L) add("On-bat ${TimeAndFormatUtils.formatDurationSeconds(day.onBatteryMs)}")
                                    day.attributedMah?.takeIf { it > 0.0 }?.let { add(TimeAndFormatUtils.formatMah(it)) }
                                    day.batteryRatePctPerHr?.let { add(TimeAndFormatUtils.formatPctPerHour(it)) }
                                    day.networkBytes?.takeIf { it > 0L }?.let { add(TimeAndFormatUtils.formatBytes(it)) }
                                }.ifEmpty { listOf("Recorded foreground day") }.joinToString(" • "),
                                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                                color = tc.textMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DualSplitBar(
    leftWeight: Float,
    rightWeight: Float,
    leftColor: Color,
    rightColor: Color
) {
    val tc = LocalTelemetryColors.current
    val l = leftWeight.coerceAtLeast(0f)
    val r = rightWeight.coerceAtLeast(0f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(9.dp)
            .clip(RoundedCornerShape(50))
            .background(tc.cardBorder.copy(alpha = 0.45f))
            .border(0.6.dp, tc.cardBorder, RoundedCornerShape(50))
    ) {
        if (l > 0.5f) {
            Box(
                modifier = Modifier
                    .weight(l)
                    .fillMaxHeight()
                    .background(leftColor)
            )
        }
        if (r > 0.5f) {
            Box(
                modifier = Modifier
                    .weight(r)
                    .fillMaxHeight()
                    .background(rightColor)
            )
        }
    }
}
