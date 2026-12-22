package com.example.ui.components

import android.content.ClipData
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.MeasurementQuality
import com.example.data.db.TrueBatterySourceTiers
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TrueBatteryAppSummary
import com.example.domain.TrueBatteryOverviewSummary
import com.example.domain.TrueBatteryTrendGranularity
import com.example.domain.TrueBatteryTrendPoint
import com.example.monitoring.PermissionChecker
import com.example.monitoring.ShizukuConnectionState
import com.example.monitoring.TrueBatteryCollectionState
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueLarge
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.TrueBatteryViewMode
import java.util.Locale

@Composable
fun TrueBatteryStatusBannerCard(
    collectionState: TrueBatteryCollectionState,
    overview: TrueBatteryOverviewSummary,
    onRequestShizuku: () -> Unit,
    onRefreshNow: () -> Unit,
    onOpenAuthGuide: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val isMeasuredTier = collectionState.activeSourceTier == TrueBatterySourceTiers.SHIZUKU_CHECKIN ||
        collectionState.activeSourceTier == TrueBatterySourceTiers.ADB_BATTERY_STATS
    val accent = if (isMeasuredTier) tc.emerald else tc.coral
    val tierTitle = when (collectionState.activeSourceTier) {
        TrueBatterySourceTiers.SHIZUKU_CHECKIN -> "Measured via Shizuku"
        TrueBatterySourceTiers.ADB_BATTERY_STATS -> "Measured via ADB Grants"
        else -> "Privileged Access Required"
    }
    val syncTime = if (collectionState.lastCollectionEpochMs > 0L) {
        TimeAndFormatUtils.formatClockTime(collectionState.lastCollectionEpochMs)
    } else "Pending"

    TelemetryCard(
        borderColor = accent.copy(alpha = 0.42f),
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.testTag("true_battery_auth_banner")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                GuruIconCircle(
                    icon = if (isMeasuredTier) Icons.Filled.Shield else Icons.Filled.Terminal,
                    tint = accent,
                    size = 34.dp,
                    iconSize = 18.dp
                )
                Column {
                    Text(tierTitle, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                    Text(
                        text = when {
                            collectionState.isBaselineWaitingNextTick && overview.activeAppsCount == 0 ->
                                "Baseline captured ($syncTime) • Daily drain populates on next Sync"
                            !isMeasuredTier ->
                                "Shizuku or ADB batterystats permission required"
                            else -> "Sync $syncTime • ${String.format(Locale.US, "%.0f%%", overview.measuredSharePct)} measured in range"
                        },
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = tc.textMuted
                    )
                }
            }
            QualityTag(text = collectionState.activeClassification, accent = accent)
        }
        if (!collectionState.lastErrorMessage.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = collectionState.lastErrorMessage,
                style = MaterialTheme.typography.labelSmall,
                color = tc.amber
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!isMeasuredTier && collectionState.shizukuStatus.connectionState == ShizukuConnectionState.PERMISSION_REQUIRED) {
                Button(
                    onClick = onRequestShizuku,
                    colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
                    modifier = Modifier.weight(1f).testTag("true_battery_grant_shizuku_btn")
                ) {
                    Text("Authorize Shizuku", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                OutlinedButton(
                    onClick = onOpenAuthGuide,
                    modifier = Modifier.weight(1f).testTag("true_battery_auth_guide_btn")
                ) {
                    Text(if (isMeasuredTier) "Source Details" else "Unlock Measured", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            OutlinedButton(
                onClick = onRefreshNow,
                modifier = Modifier.testTag("true_battery_sync_now_btn")
            ) {
                Icon(Icons.Filled.Sync, contentDescription = "Sync True Battery stats", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Sync")
            }
        }
    }
}

@Composable
fun TrueBatteryOverviewHeroCard(
    overview: TrueBatteryOverviewSummary
) {
    val tc = LocalTelemetryColors.current
    val clsAccent = classificationAccent(overview.dominantClassification)
    val totalFgBg = overview.totalForegroundMah + overview.totalBackgroundMah
    val fgPct = if (totalFgBg > 1e-6) (overview.totalForegroundMah / totalFgBg * 100.0).coerceIn(0.0, 100.0) else 0.0
    val bgPct = if (totalFgBg > 1e-6) (100.0 - fgPct).coerceIn(0.0, 100.0) else 0.0

    GuruHeroCard(
        accent = tc.trueBattery,
        modifier = Modifier.testTag("true_battery_overview_hero")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("App-Attributable Hardware Drain", style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = TimeAndFormatUtils.formatMah(overview.totalAttributableMah),
                    style = MonoValueLarge.copy(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                    color = tc.trueBattery
                )
            }
            QualityTag(text = overview.dominantClassification, accent = clsAccent)
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "FG ${TimeAndFormatUtils.formatMah(overview.totalForegroundMah)} (${String.format(Locale.US, "%.0f%%", fgPct)})",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.cyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "BG ${TimeAndFormatUtils.formatMah(overview.totalBackgroundMah)} (${String.format(Locale.US, "%.0f%%", bgPct)})",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.amber,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(9.dp)
                .clip(RoundedCornerShape(50))
                .background(tc.cardBorder.copy(alpha = 0.45f))
                .border(0.6.dp, tc.cardBorder, RoundedCornerShape(50))
        ) {
            if (fgPct > 0.5) {
                Box(modifier = Modifier.weight(fgPct.toFloat()).fillMaxHeight().background(tc.cyan))
            }
            if (bgPct > 0.5) {
                Box(modifier = Modifier.weight(bgPct.toFloat()).fillMaxHeight().background(tc.amber))
            }
        }

        Spacer(Modifier.height(12.dp))
        UsageMultiRowPipeBox(
            rows = listOf(
                listOf(
                    UsagePipeCell(
                        icon = Icons.Filled.ElectricBolt,
                        contentDescription = "Energy in Joules",
                        primaryText = TimeAndFormatUtils.formatEnergyJ(overview.totalEnergyJ),
                        secondaryText = "app energy",
                        accent = tc.amber
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Speed,
                        contentDescription = "Average hardware drain rate",
                        primaryText = overview.averageMahPerHour?.let { String.format(Locale.US, "%.0f mAh/h", it) } ?: "—",
                        secondaryText = "avg rate",
                        accent = tc.coral,
                        available = overview.averageMahPerHour != null
                    ),
                    UsagePipeCell(
                        icon = Icons.Filled.Schedule,
                        contentDescription = "Active apps tracked",
                        primaryText = "${overview.activeAppsCount} apps",
                        secondaryText = TimeAndFormatUtils.formatDurationSeconds(overview.totalActiveDurationMs),
                        accent = tc.cyan
                    )
                )
            )
        )

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Device Energy Isolation (Display & OS Excluded from Apps)",
            style = MaterialTheme.typography.labelMedium,
            color = tc.textMuted
        )
        Spacer(Modifier.height(4.dp))
        GuruKvRow("Whole-Device Discharge", TimeAndFormatUtils.formatMah(overview.wholeDeviceDischargeMah), valueColor = MaterialTheme.colorScheme.onSurface)
        GuruKvRow("Display / Screen (Excluded)", TimeAndFormatUtils.formatMah(overview.displayExcludedMah), valueColor = tc.cyan)
        GuruKvRow("System Services (UID < 10k)", TimeAndFormatUtils.formatMah(overview.systemServicesMah), valueColor = tc.emerald)
        GuruKvRow("Unattributable Remainder", TimeAndFormatUtils.formatMah(overview.unattributableMah), valueColor = tc.textMuted)
    }
}

@Composable
fun TrueBatteryTrendsCard(
    trends: List<TrueBatteryTrendPoint>,
    granularity: TrueBatteryTrendGranularity,
    onSelectGranularity: (TrueBatteryTrendGranularity) -> Unit
) {
    val tc = LocalTelemetryColors.current
    var selectedIdx by remember(trends, granularity) { mutableStateOf<Int?>(null) }

    TelemetryCard(
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.testTag("true_battery_trends_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("True Battery Drain Timeline", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Foreground vs background energy by ${granularity.label.lowercase()} bucket",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            QualityTag(text = "${trends.size} pts", accent = tc.cyan)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TrueBatteryTrendGranularity.entries.forEach { g ->
                FilterChip(
                    selected = g == granularity,
                    onClick = { onSelectGranularity(g) },
                    label = { Text(g.label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tc.cyan.copy(alpha = 0.2f),
                        selectedLabelColor = tc.cyan
                    ),
                    modifier = Modifier.testTag("true_bat_trend_${g.name.lowercase()}")
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        if (trends.isEmpty()) {
            EmptyTelemetryState(
                icon = Icons.Filled.Verified,
                title = "No Recorded Daily Drain Yet",
                subtitle = "Measured daily hardware battery attribution saves here while Shizuku or ADB access is active."
            )
        } else {
            val shown = trends.takeLast(24)
            val maxMah = shown.maxOfOrNull { it.totalMah }?.coerceAtLeast(1.0) ?: 1.0
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                LegendDot(tc.cyan, "Foreground")
                LegendDot(tc.amber, "Background")
            }
            Spacer(Modifier.height(8.dp))
            Box(modifier = Modifier.fillMaxWidth().height(126.dp)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val n = shown.size
                    val gap = 3.dp.toPx()
                    val barW = ((size.width - gap * (n - 1).coerceAtLeast(0)) / n.coerceAtLeast(1)).coerceAtLeast(4.dp.toPx())
                    val topPad = 6.dp.toPx()
                    val chartH = size.height - topPad - 2.dp.toPx()

                    shown.forEachIndexed { idx, pt ->
                        val x = idx * (barW + gap)
                        val totalH = ((pt.totalMah / maxMah).toFloat().coerceIn(0f, 1f) * chartH)
                        val fgH = ((pt.foregroundMah / maxMah).toFloat().coerceIn(0f, 1f) * chartH).coerceAtMost(totalH)
                        val bgH = (totalH - fgH).coerceAtLeast(0f)

                        if (totalH > 0f) {
                            if (bgH > 0f) {
                                drawRoundRect(
                                    color = if (selectedIdx == idx) tc.amber else tc.amber.copy(alpha = 0.85f),
                                    topLeft = Offset(x, topPad + chartH - totalH),
                                    size = Size(barW, bgH),
                                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                                )
                            }
                            if (fgH > 0f) {
                                drawRoundRect(
                                    color = if (selectedIdx == idx) tc.cyan else tc.cyan.copy(alpha = 0.90f),
                                    topLeft = Offset(x, topPad + chartH - fgH),
                                    size = Size(barW, fgH),
                                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                                )
                            }
                        } else {
                            drawRoundRect(
                                color = tc.cardBorder.copy(alpha = 0.3f),
                                topLeft = Offset(x, topPad + chartH - 2.dp.toPx()),
                                size = Size(barW, 2.dp.toPx()),
                                cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
                            )
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxSize()) {
                    shown.forEachIndexed { idx, _ ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                                .clickable { selectedIdx = if (selectedIdx == idx) null else idx }
                        )
                    }
                }
            }
            val inspect = selectedIdx?.let { shown.getOrNull(it) } ?: shown.lastOrNull()
            if (inspect != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tc.cardElevated)
                        .border(0.8.dp, tc.cardBorder, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${inspect.label} (${inspect.classification})",
                        style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = tc.cyan
                    )
                    Text(
                        text = "${TimeAndFormatUtils.formatMah(inspect.totalMah)} • FG ${TimeAndFormatUtils.formatMah(inspect.foregroundMah)} / BG ${TimeAndFormatUtils.formatMah(inspect.backgroundMah)}",
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun TrueBatteryResourceDriversCard(
    cpuMah: Double?,
    gpuMah: Double?,
    networkMah: Double?,
    wakelockMah: Double?,
    otherMah: Double?,
    title: String = "Hardware Resource Drivers",
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val items = listOf(
        Triple("CPU Execution", cpuMah, tc.appForeground),
        Triple("GPU / Render", gpuMah, tc.emerald),
        Triple("Wi-Fi / Cellular Radio", networkMah, tc.networkTotal),
        Triple("Wakelocks & Background", wakelockMah, tc.amber),
        Triple("Audio / Sensors / Other", otherMah, tc.coral)
    ).mapNotNull { (label, v, color) ->
        if (v != null && v > 0.0) Triple(label, v, color) else null
    }
    if (items.isEmpty()) return

    val total = items.sumOf { it.second }.coerceAtLeast(1e-6)
    TelemetryCard(
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.testTag("true_battery_drivers_card")
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { (label, v, color) ->
                val frac = (v / total).toFloat().coerceIn(0f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(label, style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                        Text(
                            text = "${TimeAndFormatUtils.formatMah(v)} (${String.format(Locale.US, "%.0f%%", frac * 100f)})",
                            style = MonoValueSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = color
                        )
                    }
                    BatteryProgressBar(fraction = frac, accent = color, heightDp = 5)
                }
            }
        }
    }
}

@Composable
fun TrueBatteryRankedAppCard(
    rank: Int,
    app: TrueBatteryAppSummary,
    icon: Drawable?,
    viewMode: TrueBatteryViewMode,
    maxMetricMah: Double,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val shownMah = when (viewMode) {
        TrueBatteryViewMode.COMBINED -> app.totalMah
        TrueBatteryViewMode.FOREGROUND -> app.foregroundMah
        TrueBatteryViewMode.BACKGROUND -> app.backgroundMah
    }
    val frac = (shownMah / maxMetricMah.coerceAtLeast(1e-4)).toFloat().coerceIn(0f, 1f)
    val clsColor = classificationAccent(app.classification)
    val totalFgBg = (app.foregroundMah + app.backgroundMah).coerceAtLeast(1e-6)
    val fgRatio = (app.foregroundMah / totalFgBg).toFloat().coerceIn(0f, 1f)

    TelemetryCard(
        onClick = onClick,
        borderColor = if (rank <= 3) tc.amber.copy(alpha = 0.38f) else tc.cardBorder.copy(alpha = 0.88f),
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.testTag("true_bat_app_card_${app.packageName}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(tc.amber.copy(alpha = if (rank <= 3) 0.2f else 0.12f))
                    .border(0.8.dp, tc.amber.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(
                    text = "#$rank",
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                    color = if (rank <= 3) tc.amber else MaterialTheme.colorScheme.onSurface
                )
            }
            AppIconBadge(drawable = icon, appName = app.appName, sizeDp = 38)
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    QualityTag(text = app.classification, accent = clsColor)
                }
                Text(
                    text = "FG ${TimeAndFormatUtils.formatDurationSeconds(app.foregroundMs)} • BG ${TimeAndFormatUtils.formatDurationSeconds(app.backgroundActiveMs)}",
                    style = MonoValueSmall.copy(fontSize = 10.5.sp),
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = TimeAndFormatUtils.formatMah(shownMah),
                    style = MonoValueLarge.copy(fontSize = 15.5.sp, fontWeight = FontWeight.Bold),
                    color = if (viewMode == TrueBatteryViewMode.FOREGROUND) tc.cyan else tc.amber
                )
                Text(
                    text = "${String.format(Locale.US, "%.1f%%", app.shareOfAttributablePct)} share",
                    style = MonoValueSmall.copy(fontSize = 10.sp),
                    color = tc.textMuted
                )
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = "Open ${app.appName} details", tint = tc.textMuted, modifier = Modifier.size(18.dp))
        }

        Spacer(Modifier.height(8.dp))
        BatteryProgressBar(fraction = frac, accent = tc.amber, heightDp = 5)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "FG ${TimeAndFormatUtils.formatMah(app.foregroundMah)} (${(fgRatio * 100f).toInt()}%)",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.cyan
            )
            Text(
                text = "BG ${TimeAndFormatUtils.formatMah(app.backgroundMah)} (${((1f - fgRatio) * 100f).toInt()}%)",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.amber
            )
        }
    }
}

@Composable
fun TrueBatteryAppProfileCard(
    summary: TrueBatteryAppSummary?,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(
        borderColor = tc.trueBattery.copy(alpha = 0.35f),
        contentPadding = PaddingValues(15.dp),
        modifier = modifier.testTag("app_detail_true_battery_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("True Battery Use (Hardware Lifetime)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Independent UID CPU, GPU, Radio & Wakelock total (FG + BG)",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            QualityTag(
                text = summary?.classification ?: MeasurementQuality.UNAVAILABLE,
                accent = classificationAccent(summary?.classification ?: MeasurementQuality.UNAVAILABLE)
            )
        }
        Spacer(Modifier.height(10.dp))

        if (summary == null || summary.totalMah <= 0.05) {
            Text(
                text = "No daily True Battery Use records for this package yet. Measured daily totals record automatically while Shizuku or ADB is connected.",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricTile(
                    label = "True Battery Used",
                    value = TimeAndFormatUtils.formatMah(summary.totalMah),
                    icon = Icons.Filled.Verified,
                    accent = tc.trueBattery,
                    badge = TimeAndFormatUtils.formatEnergyJ(summary.totalEnergyJ),
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Avg Hardware Rate",
                    value = summary.mahPerHour?.let { String.format(Locale.US, "%.0f mAh/h", it) } ?: "—",
                    icon = Icons.Filled.Speed,
                    accent = tc.coral,
                    badge = "${(summary.coverageRatio * 100).toInt()}% coverage",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            UsageMultiRowPipeBox(
                rows = listOf(
                    listOf(
                        UsagePipeCell(
                            icon = Icons.Filled.Apps,
                            contentDescription = "Foreground energy",
                            primaryText = TimeAndFormatUtils.formatMah(summary.foregroundMah),
                            secondaryText = "FG ${TimeAndFormatUtils.formatDurationSeconds(summary.foregroundMs)}",
                            accent = tc.appForeground
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.DarkMode,
                            contentDescription = "Background energy",
                            primaryText = TimeAndFormatUtils.formatMah(summary.backgroundMah),
                            secondaryText = "BG ${TimeAndFormatUtils.formatDurationSeconds(summary.backgroundActiveMs)}",
                            accent = tc.amber
                        ),
                        UsagePipeCell(
                            icon = Icons.Filled.SettingsInputAntenna,
                            contentDescription = "Radio energy",
                            primaryText = summary.networkMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                            secondaryText = "radio / net",
                            accent = tc.networkTotal,
                            available = summary.networkMah != null
                        )
                    )
                )
            )
            val driverParts = buildList {
                summary.cpuMah?.takeIf { it > 0.0 }?.let { add("CPU ${TimeAndFormatUtils.formatMah(it)}") }
                summary.gpuMah?.takeIf { it > 0.0 }?.let { add("GPU ${TimeAndFormatUtils.formatMah(it)}") }
                summary.wakelockMah?.takeIf { it > 0.0 }?.let { add("Wakelock ${TimeAndFormatUtils.formatMah(it)}") }
                summary.otherResourceMah?.takeIf { it > 0.0 }?.let { add("Other ${TimeAndFormatUtils.formatMah(it)}") }
            }
            if (driverParts.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = driverParts.joinToString(" • "),
                    style = MonoValueSmall.copy(fontSize = 11.sp),
                    color = tc.textMuted
                )
            }
        }
    }
}

@Composable
fun TrueBatteryAuthorizationDialog(
    collectionState: TrueBatteryCollectionState,
    onDismiss: () -> Unit,
    onRequestShizuku: () -> Unit,
    onRefreshNow: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val context = LocalContext.current
    var copiedBanner by remember { mutableStateOf(false) }
    val adbCmd = remember(context.packageName) {
        PermissionChecker.adbGrantAllTrueBatteryCommand(context.packageName)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("True Battery Use Authorization") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Display power and OS UIDs (< 10000) are always excluded from app totals. Choose how hardware counters are read:",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = tc.cardElevated,
                    border = BorderStroke(0.8.dp, tc.cardBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Method 1: Shizuku (Recommended on Redmi / HyperOS)", style = MaterialTheme.typography.labelLarge, color = tc.cyan)
                        Text("Status: ${collectionState.shizukuStatus.connectionState.name}", style = MonoValueSmall.copy(fontSize = 11.sp))
                        collectionState.shizukuStatus.lastError?.let { err ->
                            Text(err, style = MaterialTheme.typography.labelSmall, color = tc.coral)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onRequestShizuku,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f).testTag("dialog_request_shizuku_btn")
                            ) {
                                Text("Authorize", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            PermissionChecker.shizukuLaunchIntent(context)?.let { intent ->
                                OutlinedButton(
                                    onClick = { runCatching { context.startActivity(intent) } },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Open Shizuku", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = tc.cardElevated,
                    border = BorderStroke(0.8.dp, tc.cardBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Method 2: ADB Permission Grants", style = MaterialTheme.typography.labelLarge, color = tc.amber)
                        Text(
                            text = "BATTERY_STATS: ${if (collectionState.adbBatteryStatsGranted) "Granted" else "Missing"} • DUMP: ${if (collectionState.adbDumpGranted) "Granted" else "Missing"}",
                            style = MonoValueSmall.copy(fontSize = 10.5.sp)
                        )
                        if (collectionState.adbLocalDumpBlocked) {
                            Text(
                                text = "Local ADB dumpsys is blocked by SELinux on this device — use Method 1 (Shizuku).",
                                style = MaterialTheme.typography.labelSmall,
                                color = tc.coral
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = adbCmd,
                                style = MonoValueSmall.copy(fontSize = 10.sp),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("adb_grant_cmd", adbCmd))
                                    copiedBanner = true
                                },
                                modifier = Modifier.testTag("copy_adb_grant_cmd_btn")
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy ADB command", tint = tc.cyan)
                            }
                        }
                        if (copiedBanner) {
                            Text("Copied ADB command to clipboard.", style = MaterialTheme.typography.labelSmall, color = tc.emerald)
                        }
                        Text(
                            text = "HyperOS note: Enable 'USB debugging (Security settings)' if pm grant asks for extra permission.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.textMuted
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onRefreshNow()
                onDismiss()
            }) {
                Text("Verify & Sync", color = tc.cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
internal fun classificationAccent(classification: String): Color {
    val tc = LocalTelemetryColors.current
    return when (classification) {
        MeasurementQuality.MEASURED -> tc.emerald
        MeasurementQuality.PARTIAL -> tc.cyan
        MeasurementQuality.ESTIMATED -> tc.amber
        else -> tc.textMuted
    }
}
