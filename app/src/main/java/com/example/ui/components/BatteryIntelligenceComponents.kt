package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.example.data.db.BatterySessionEntity
import com.example.data.db.SessionTypes
import com.example.domain.AggregateChargeDischargeSummary
import com.example.domain.BatteryMathEngine
import com.example.domain.SessionScreenSplitSummary
import com.example.domain.StatisticalScreenOnEstimate
import com.example.domain.TimeAndFormatUtils
import com.example.monitoring.LiveBatterySnapshot
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueLarge
import com.example.ui.theme.MonoValueMedium
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.BatteryHealthOverview
import kotlin.math.abs

enum class SessionFilterMode(val label: String) {
    ALL("All"),
    DISCHARGING("Discharging"),
    CHARGING("Charging")
}

@Composable
fun BatteryIntelligenceHeroCard(
    battery: LiveBatterySnapshot,
    health: BatteryHealthOverview,
    statSot: StatisticalScreenOnEstimate,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val isSessionCharging = battery.isCharging || battery.activeSessionType == SessionTypes.CHARGING
    val heroAccent = if (isSessionCharging) tc.emerald else tc.cyan
    val sessionMahText = battery.activeSessionDeltaMah?.let { mah ->
        TimeAndFormatUtils.formatSignedMah(mah, isPositive = isSessionCharging)
    } ?: "Unavailable"

    val fullCapMah = health.combined100.estimatedCapacityMah ?: health.designCapacityMah
    val estTimeToEmptyMs = if (!isSessionCharging && battery.remainingChargeMah != null) {
        val rate = battery.activeSessionAvgRateMahPerHr
            ?: battery.currentMa?.let { abs(it) }?.takeIf { it > 30.0 }
        if (rate != null && rate > 10.0) {
            ((battery.remainingChargeMah / rate) * 3_600_000.0).toLong().takeIf { it > 0L }
        } else null
    } else null

    val estTimeToFullMs = if (isSessionCharging) {
        battery.systemTimeToFullMs ?: run {
            val rem = battery.remainingChargeMah
            val rate = battery.activeSessionAvgRateMahPerHr
                ?: battery.currentMa?.let { abs(it) }?.takeIf { it > 50.0 }
            if (rem != null && rate != null && fullCapMah > rem) {
                (((fullCapMah - rem) / rate) * 3_600_000.0).toLong().takeIf { it > 0L }
            } else null
        }
    } else null

    val (tempLabel, tempColor) = thermalStatus(battery.temperatureC, tc.emerald, tc.cyan, tc.amber, tc.coral, tc.textMuted)

    GuruHeroCard(accent = heroAccent, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            BatteryRadialGauge(
                levelPct = battery.levelPct,
                isCharging = battery.isCharging,
                powerWatts = battery.powerWatts,
                statusLabel = battery.statusLabel,
                gaugeSize = 136.dp
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                GuruKvRow("Status", battery.statusLabel, valueColor = heroAccent, labelMaxLines = 1)
                GuruKvRow("Source", battery.powerSource, labelMaxLines = 1)
                GuruKvRow(
                    "Remaining",
                    battery.remainingChargeMah?.let { "${"%.0f".format(it)} mAh" } ?: "Unavailable",
                    labelMaxLines = 1
                )
                GuruKvRow(
                    label = if (isSessionCharging) "Charged" else "Discharged",
                    value = sessionMahText,
                    valueColor = if (battery.activeSessionDeltaMah != null) {
                        if (isSessionCharging) tc.emerald else tc.coral
                    } else tc.textMuted,
                    labelMaxLines = 1,
                    modifier = Modifier.testTag("battery_hero_session_delta_mah")
                )
                GuruKvRow("Current/sec", TimeAndFormatUtils.formatCurrentMa(battery.currentMa), labelMaxLines = 1)
                GuruKvRow("Voltage", battery.voltageV?.let { "%.3f V".format(it) } ?: "Unavailable", labelMaxLines = 1)
                GuruKvRow(
                    "Temp",
                    battery.temperatureC?.let { "%.1f °C • $tempLabel".format(it) } ?: "Unavailable",
                    valueColor = tempColor,
                    labelMaxLines = 1
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isSessionCharging) {
                HeroForecastChip(
                    label = if (battery.systemTimeToFullMs != null) "OS Est. to Full" else "Est. to Full",
                    value = estTimeToFullMs?.let { TimeAndFormatUtils.formatRemainingHoursMinutes(it) } ?: "Calculating",
                    accent = tc.emerald,
                    modifier = Modifier.weight(1f)
                )
                HeroForecastChip(
                    label = "Charge Speed",
                    value = TimeAndFormatUtils.formatMahPerHour(battery.activeSessionAvgRateMahPerHr),
                    accent = tc.cyan,
                    modifier = Modifier.weight(1f)
                )
            } else {
                HeroForecastChip(
                    label = "Est. Remaining",
                    value = estTimeToEmptyMs?.let { TimeAndFormatUtils.formatRemainingHoursMinutes(it) } ?: "Learning",
                    accent = tc.cyan,
                    modifier = Modifier.weight(1f)
                )
                HeroForecastChip(
                    label = "Remaining SOT",
                    value = statSot.remainingScreenOnMs?.let { TimeAndFormatUtils.formatRemainingHoursMinutes(it) } ?: "Learning",
                    accent = tc.emerald,
                    modifier = Modifier.weight(1f)
                )
            }
            HeroForecastChip(
                label = "Health",
                value = health.combined100.healthPercent?.let { "%.0f%%".format(it) } ?: battery.healthLabel,
                accent = if (battery.healthLabel == "Good") tc.emerald else tc.amber,
                modifier = Modifier.weight(1f)
            )
        }

        if (!battery.chargeCounterSupported) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(tc.amber.copy(alpha = 0.10f))
                    .border(0.8.dp, tc.amber.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = tc.amber, modifier = Modifier.size(16.dp))
                Text(
                    text = "Hardware charge-counter property is not exposed by this device. Remaining mAh and capacity estimates show Unavailable.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.amber
                )
            }
        }
    }
}

@Composable
private fun HeroForecastChip(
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
            .border(0.8.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = tc.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Two-line KPI tile displaying full Screen-On and Screen-Off durations without truncation.
 */
@Composable
fun ScreenOnOffMetricTile(
    screenOnMs: Long,
    screenOffMs: Long,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = tc.cardElevated,
        border = BorderStroke(0.8.dp, tc.cardBorder.copy(alpha = 0.75f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                GuruIconCircle(
                    icon = Icons.Filled.Schedule,
                    tint = tc.cyan,
                    size = 26.dp,
                    iconSize = 14.dp
                )
                Text(
                    text = "Screen-On / Off",
                    style = MaterialTheme.typography.labelMedium,
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(7.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ON",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                    color = tc.cyan
                )
                Text(
                    text = TimeAndFormatUtils.formatDurationSeconds(screenOnMs),
                    style = MonoValueSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
            Spacer(Modifier.height(3.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "OFF",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                    color = tc.screenOff
                )
                Text(
                    text = TimeAndFormatUtils.formatDurationSeconds(screenOffMs),
                    style = MonoValueSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Dual Screen-On vs Screen-Off card used for Discharging Rates, Charging Rates, or Live Session split.
 */
@Composable
fun ChargeDischargeSplitCard(
    title: String,
    subtitle: String,
    isCharging: Boolean,
    primaryAccent: Color,
    totalMah: Double?,
    overallRateMahPerHr: Double?,
    overallRatePctPerHr: Double?,
    screenOnMs: Long,
    screenOnMah: Double?,
    screenOnRateMahPerHr: Double?,
    screenOnRatePctPerHr: Double?,
    screenOnAvgPowerW: Double?,
    screenOffMs: Long,
    screenOffMah: Double?,
    screenOffRateMahPerHr: Double?,
    screenOffRatePctPerHr: Double?,
    screenOffAvgPowerW: Double?,
    badgeText: String? = null,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val onAccent = if (isCharging) tc.emerald else tc.cyan
    val offAccent = tc.screenOff

    val barWeightOn: Float
    val barWeightOff: Float
    val sumMah = (screenOnMah ?: 0.0) + (screenOffMah ?: 0.0)
    if (sumMah > 0.0) {
        barWeightOn = ((screenOnMah ?: 0.0) / sumMah).toFloat().coerceIn(0f, 1f)
        barWeightOff = (1f - barWeightOn).coerceIn(0f, 1f)
    } else {
        val sumMs = (screenOnMs + screenOffMs).coerceAtLeast(1L)
        barWeightOn = (screenOnMs.toFloat() / sumMs.toFloat()).coerceIn(0f, 1f)
        barWeightOff = (1f - barWeightOn).coerceIn(0f, 1f)
    }

    TelemetryCard(modifier = modifier, borderColor = primaryAccent.copy(alpha = 0.25f)) {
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
                    icon = if (isCharging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryAlert,
                    tint = primaryAccent,
                    size = 34.dp,
                    iconSize = 18.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tc.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (badgeText != null) {
                Spacer(Modifier.width(8.dp))
                QualityTag(badgeText, primaryAccent)
            }
        }

        Spacer(Modifier.height(10.dp))

        // Summary header strip: Overall total mAh + overall mAh/h + %/h
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(tc.cardElevated)
                .border(0.7.dp, tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = if (isCharging) "Total Charged" else "Total Discharged",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
                Text(
                    text = totalMah?.let { TimeAndFormatUtils.formatSignedMah(it, isPositive = isCharging) } ?: "—",
                    style = MonoValueMedium.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                    color = primaryAccent
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "Overall Hourly Rate",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
                Text(
                    text = "${TimeAndFormatUtils.formatMahPerHour(overallRateMahPerHr)} (${TimeAndFormatUtils.formatPctPerHour(overallRatePctPerHr)})",
                    style = MonoValueSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Proportion visual bar: Screen-On vs Screen-Off share
        SplitProportionBar(
            leftFraction = barWeightOn,
            leftColor = onAccent,
            rightColor = offAccent,
            leftLabel = "Screen On ${(barWeightOn * 100f).toInt()}%",
            rightLabel = "Screen Off ${(barWeightOff * 100f).toInt()}%"
        )

        Spacer(Modifier.height(10.dp))

        // Side-by-side Screen-On & Screen-Off Rate cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ScreenStateRateBox(
                title = "Screen On",
                icon = Icons.Filled.Schedule,
                accent = onAccent,
                isCharging = isCharging,
                durationMs = screenOnMs,
                mah = screenOnMah,
                rateMahPerHr = screenOnRateMahPerHr,
                ratePctPerHr = screenOnRatePctPerHr,
                avgPowerW = screenOnAvgPowerW,
                modifier = Modifier.weight(1f)
            )
            ScreenStateRateBox(
                title = "Screen Off",
                icon = Icons.Filled.DarkMode,
                accent = offAccent,
                isCharging = isCharging,
                durationMs = screenOffMs,
                mah = screenOffMah,
                rateMahPerHr = screenOffRateMahPerHr,
                ratePctPerHr = screenOffRatePctPerHr,
                avgPowerW = screenOffAvgPowerW,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ScreenStateRateBox(
    title: String,
    icon: ImageVector,
    accent: Color,
    isCharging: Boolean,
    durationMs: Long,
    mah: Double?,
    rateMahPerHr: Double?,
    ratePctPerHr: Double?,
    avgPowerW: Double?,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tc.cardElevated)
            .border(0.8.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            GuruIconCircle(icon = icon, tint = accent, size = 22.dp, iconSize = 12.dp)
            Text(title, style = MaterialTheme.typography.labelLarge, color = accent, maxLines = 1)
        }
        Spacer(Modifier.height(1.dp))
        Text(
            text = TimeAndFormatUtils.formatMahPerHour(rateMahPerHr),
            style = MonoValueMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${TimeAndFormatUtils.formatPctPerHour(ratePctPerHr)} • ${avgPowerW?.let { TimeAndFormatUtils.formatPowerW(it) } ?: "—"}",
            style = MonoValueSmall.copy(fontSize = 10.5.sp),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (isCharging) "Chg:" else "Used:",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = tc.textMuted
            )
            Text(
                text = mah?.let { TimeAndFormatUtils.formatSignedMah(it, isPositive = isCharging) } ?: "—",
                style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Time:",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = tc.textMuted
            )
            Text(
                text = TimeAndFormatUtils.formatDurationSeconds(durationMs),
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.textMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
fun SplitProportionBar(
    leftFraction: Float,
    leftColor: Color,
    rightColor: Color,
    leftLabel: String,
    rightLabel: String,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val lFrac = leftFraction.coerceIn(0f, 1f)
    val rFrac = (1f - lFrac).coerceIn(0f, 1f)
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(leftLabel, style = MonoValueSmall.copy(fontSize = 10.5.sp), color = leftColor)
            Text(rightLabel, style = MonoValueSmall.copy(fontSize = 10.5.sp), color = rightColor)
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50))
                .background(tc.cardBorder.copy(alpha = 0.5f))
        ) {
            if (lFrac > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(lFrac)
                        .background(leftColor)
                )
            }
            if (rFrac > 0.01f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(rFrac)
                        .background(rightColor)
                )
            }
        }
    }
}

@Composable
fun BatteryHardwareDiagnosticsCard(
    battery: LiveBatterySnapshot,
    health: BatteryHealthOverview,
    samplingIntervalSec: Int,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val (tempDesc, tempColor) = thermalStatus(battery.temperatureC, tc.emerald, tc.cyan, tc.amber, tc.coral, tc.textMuted)
    val estCap = health.combined100.estimatedCapacityMah
    val wearMah = if (estCap != null && health.designCapacityMah > 0.0) {
        (health.designCapacityMah - estCap).coerceAtLeast(0.0)
    } else null
    val wearPct = health.combined100.healthPercent?.let { (100.0 - it).coerceIn(0.0, 100.0) }

    TelemetryCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GuruIconCircle(Icons.Filled.BatteryStd, tc.amber, size = 30.dp, iconSize = 16.dp)
                Column {
                    Text("Battery Hardware & Diagnostics", style = MaterialTheme.typography.titleMedium)
                    Text("Live cell properties, chemistry, wear & power windows", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                }
            }
            QualityTag(
                text = battery.healthLabel,
                accent = if (battery.healthLabel == "Good") tc.emerald else tc.amber
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            DiagCell("Health Status", battery.healthLabel, if (battery.healthLabel == "Good") tc.emerald else tc.amber, Modifier.weight(1f))
            DiagCell("Chemistry", battery.technology ?: "Unavailable", tc.cyan, Modifier.weight(1f))
            DiagCell("Battery Present", if (battery.isPresent) "Yes" else "No", if (battery.isPresent) tc.emerald else tc.coral, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            DiagCell("Stored Energy", battery.remainingEnergyWh?.let { "%.2f Wh".format(it) } ?: "Unavailable", tc.cyan, Modifier.weight(1f))
            DiagCell("Cycle Count", battery.cycleCount?.toString() ?: "Unavailable", tc.emerald, Modifier.weight(1f))
            DiagCell("Thermal State", battery.temperatureC?.let { "%.1f°C • $tempDesc".format(it) } ?: "Unavailable", tempColor, Modifier.weight(1f))
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
        Spacer(Modifier.height(6.dp))

        GuruKvRow("Design Capacity", "${health.designCapacityMah.toInt()} mAh", leadingIcon = Icons.Filled.BatteryFull, iconTint = tc.cyan)
        GuruKvRow(
            "Estimated Real Capacity",
            estCap?.let { "${"%.0f".format(it)} mAh (${"%.1f".format(health.combined100.healthPercent ?: 0.0)}%)" } ?: "Need >= 20pp session",
            valueColor = if (estCap != null) tc.emerald else tc.textMuted,
            leadingIcon = Icons.Filled.Favorite,
            iconTint = tc.emerald
        )
        if (wearMah != null && wearPct != null) {
            GuruKvRow(
                "Estimated Battery Wear",
                "-${"%.0f".format(wearMah)} mAh (${"%.1f".format(wearPct)}% lost)",
                valueColor = if (wearPct > 20.0) tc.coral else tc.amber,
                leadingIcon = Icons.Filled.WarningAmber,
                iconTint = tc.amber
            )
        }
        GuruKvRow(
            "Discharge Avg Power (1m / 5m)",
            "${TimeAndFormatUtils.formatPowerW(battery.wholeDeviceAvgPower1mW)} / ${TimeAndFormatUtils.formatPowerW(battery.wholeDeviceAvgPower5mW)}",
            leadingIcon = Icons.Filled.Bolt,
            iconTint = tc.amber
        )
        GuruKvRow(
            "Charge-Counter Property",
            if (battery.chargeCounterSupported) "Supported (uAh)" else "Unsupported",
            valueColor = if (battery.chargeCounterSupported) tc.emerald else tc.amber,
            leadingIcon = Icons.Filled.Memory,
            iconTint = tc.cyan
        )
        GuruKvRow(
            "Sampling Cadence",
            "${samplingIntervalSec}s • Updated ${if (battery.lastMeasurementEpochMs > 0L) TimeAndFormatUtils.formatClockTime(battery.lastMeasurementEpochMs) else "Pending"}",
            leadingIcon = Icons.Filled.Schedule,
            iconTint = tc.textMuted
        )
    }
}

@Composable
private fun DiagCell(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(tc.cardElevated)
            .border(0.7.dp, tc.cardBorder.copy(alpha = 0.65f), RoundedCornerShape(11.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = tc.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MonoValueSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun SessionsOverviewSummaryCard(
    summary: AggregateChargeDischargeSummary,
    selectedFilter: SessionFilterMode,
    onSelectFilter: (SessionFilterMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Session Analytics Summary", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${summary.dischargingSessionCount} discharging • ${summary.chargingSessionCount} charging recorded",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        GuruSegmentedBar(
            items = SessionFilterMode.entries.map { it.label },
            selectedIndex = selectedFilter.ordinal,
            onSelect = { idx -> onSelectFilter(SessionFilterMode.entries[idx]) },
            activeColor = when (selectedFilter) {
                SessionFilterMode.CHARGING -> tc.emerald
                SessionFilterMode.DISCHARGING -> tc.amber
                SessionFilterMode.ALL -> tc.cyan
            }
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tc.cardElevated)
                    .border(0.8.dp, tc.amber.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("Discharging Avg Rates", style = MaterialTheme.typography.labelMedium, color = tc.coral)
                Text(
                    "On: ${TimeAndFormatUtils.formatMahPerHour(summary.dischargingScreenOnRateMahPerHr)}",
                    style = MonoValueSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = tc.cyan
                )
                Text(
                    "Off: ${TimeAndFormatUtils.formatMahPerHour(summary.dischargingScreenOffRateMahPerHr)}",
                    style = MonoValueSmall,
                    color = tc.screenOff
                )
                Text(
                    "Total: -${TimeAndFormatUtils.formatMah(summary.dischargingTotalMah)}",
                    style = MonoValueSmall.copy(fontSize = 10.5.sp),
                    color = tc.coral
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tc.cardElevated)
                    .border(0.8.dp, tc.emerald.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("Charging Avg Rates", style = MaterialTheme.typography.labelMedium, color = tc.emerald)
                Text(
                    "On: ${TimeAndFormatUtils.formatMahPerHour(summary.chargingScreenOnRateMahPerHr)}",
                    style = MonoValueSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = tc.emerald
                )
                Text(
                    "Off: ${TimeAndFormatUtils.formatMahPerHour(summary.chargingScreenOffRateMahPerHr)}",
                    style = MonoValueSmall,
                    color = tc.screenOff
                )
                Text(
                    "Total: +${TimeAndFormatUtils.formatMah(summary.chargingTotalMah)}",
                    style = MonoValueSmall.copy(fontSize = 10.5.sp),
                    color = tc.emerald
                )
            }
        }
    }
}

@Composable
fun RevampedSessionSummaryCard(
    session: BatterySessionEntity,
    split: SessionScreenSplitSummary,
    isLiveActive: Boolean,
    dispFinalPct: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val isChg = session.sessionType == SessionTypes.CHARGING
    val accent = if (isChg) tc.emerald else tc.coral
    val onAccent = if (isChg) tc.emerald else tc.cyan
    val offAccent = tc.screenOff

    val pctDelta = dispFinalPct - session.initialPct
    val pctDeltaStr = if (pctDelta >= 0) "+$pctDelta%" else "$pctDelta%"

    val barWeightOn: Float
    val barWeightOff: Float
    val sumMah = (split.screenOnMah ?: 0.0) + (split.screenOffMah ?: 0.0)
    if (sumMah > 0.0) {
        barWeightOn = ((split.screenOnMah ?: 0.0) / sumMah).toFloat().coerceIn(0f, 1f)
        barWeightOff = (1f - barWeightOn).coerceIn(0f, 1f)
    } else {
        val sumMs = (split.screenOnMs + split.screenOffMs).coerceAtLeast(1L)
        barWeightOn = (split.screenOnMs.toFloat() / sumMs.toFloat()).coerceIn(0f, 1f)
        barWeightOff = (1f - barWeightOn).coerceIn(0f, 1f)
    }

    TelemetryCard(
        modifier = modifier,
        onClick = onClick,
        contentPadding = PaddingValues(14.dp),
        borderColor = if (!session.isFinalized || isLiveActive) accent.copy(alpha = 0.50f) else null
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
                    icon = if (isChg) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryAlert,
                    tint = accent,
                    size = 38.dp,
                    iconSize = 20.dp
                )
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "${session.initialPct}% → $dispFinalPct%",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        QualityTag(pctDeltaStr, accent)
                    }
                    Text(
                        text = "${TimeAndFormatUtils.formatDateTime(session.startTime)} • ${session.powerSource}",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (!session.isFinalized) QualityTag("ACTIVE", tc.emerald)
                else if (session.capacityEligible) QualityTag("HEALTH OK", tc.cyan)
                Icon(Icons.Filled.ChevronRight, contentDescription = "Session detail", tint = tc.textMuted, modifier = Modifier.size(18.dp))
            }
        }

        Spacer(Modifier.height(10.dp))

        val deltaLabel = split.totalMah?.let { mah ->
            TimeAndFormatUtils.formatSignedMah(mah, isPositive = isChg)
        } ?: "Unavailable"
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SessionKpiMini("Duration", TimeAndFormatUtils.formatDurationSeconds(split.durationMs), Modifier.weight(1f))
            SessionKpiMini(if (isChg) "Charged" else "Used", deltaLabel, Modifier.weight(1f), valueColor = accent)
            SessionKpiMini(
                "Avg Rate",
                TimeAndFormatUtils.formatMahPerHour(split.overallRateMahPerHr),
                Modifier.weight(1f),
                subValue = TimeAndFormatUtils.formatPctPerHour(split.overallRatePctPerHr)
            )
            SessionKpiMini(
                "Power",
                TimeAndFormatUtils.formatPowerW(session.avgPowerW),
                Modifier.weight(1f),
                subValue = session.maxPowerW?.let { "Pk ${"%.1fW".format(it)}" }
            )
        }

        Spacer(Modifier.height(10.dp))

        SplitProportionBar(
            leftFraction = barWeightOn,
            leftColor = onAccent,
            rightColor = offAccent,
            leftLabel = "Screen On ${TimeAndFormatUtils.formatDurationSeconds(split.screenOnMs)}",
            rightLabel = "Off ${TimeAndFormatUtils.formatDurationSeconds(split.screenOffMs)}"
        )

        Spacer(Modifier.height(8.dp))

        // Screen-On vs Screen-Off Summary Columns inside each Session Card
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompactSplitCell(
                label = "Screen On",
                accent = onAccent,
                isCharging = isChg,
                mah = split.screenOnMah,
                rateMahPerHr = split.screenOnRateMahPerHr,
                ratePctPerHr = split.screenOnRatePctPerHr,
                avgPowerW = split.screenOnAvgPowerW,
                modifier = Modifier.weight(1f)
            )
            CompactSplitCell(
                label = "Screen Off",
                accent = offAccent,
                isCharging = isChg,
                mah = split.screenOffMah,
                rateMahPerHr = split.screenOffRateMahPerHr,
                ratePctPerHr = split.screenOffRatePctPerHr,
                avgPowerW = split.screenOffAvgPowerW,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Energy: ${TimeAndFormatUtils.formatEnergyWh(split.totalEnergyJ)} (${TimeAndFormatUtils.formatEnergyJ(split.totalEnergyJ)})",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            session.avgTempC?.let { temp ->
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${"%.1f".format(temp)}°C avg",
                    style = MonoValueSmall.copy(fontSize = 10.5.sp),
                    color = tc.textMuted
                )
            }
        }

        if (session.gapCount > 0 || session.plateauExcludedMs > 0L || session.estimatedCapacityMah != null) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = buildString {
                    session.estimatedCapacityMah?.let { append("Cap Est: ${it.toInt()} mAh  ") }
                    if (session.gapCount > 0) append("${session.gapCount} gap(s) (${TimeAndFormatUtils.formatDurationSeconds(session.totalGapMs)})  ")
                    if (session.plateauExcludedMs > 0L) append("Plateau excluded: ${TimeAndFormatUtils.formatDurationSeconds(session.plateauExcludedMs)}")
                }.trim(),
                style = MaterialTheme.typography.labelSmall,
                color = tc.amber
            )
        }
    }
}

@Composable
private fun SessionKpiMini(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    subValue: String? = null
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(tc.cardElevated)
            .border(0.7.dp, tc.cardBorder.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
            .padding(horizontal = 7.dp, vertical = 6.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = tc.textMuted, maxLines = 1)
        Spacer(Modifier.height(1.dp))
        Text(
            text = value,
            style = MonoValueSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (subValue != null) {
            Text(
                text = subValue,
                style = MonoValueSmall.copy(fontSize = 9.sp),
                color = tc.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactSplitCell(
    label: String,
    accent: Color,
    isCharging: Boolean,
    mah: Double?,
    rateMahPerHr: Double?,
    ratePctPerHr: Double?,
    avgPowerW: Double?,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(tc.cardElevated)
            .border(0.7.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
            .padding(horizontal = 9.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = accent)
            Text(
                text = mah?.let { TimeAndFormatUtils.formatSignedMah(it, isPositive = isCharging) } ?: "—",
                style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Text(
            text = "${TimeAndFormatUtils.formatMahPerHour(rateMahPerHr)} • ${TimeAndFormatUtils.formatPctPerHour(ratePctPerHr)}",
            style = MonoValueSmall.copy(fontSize = 10.5.sp),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "Avg Power: ${avgPowerW?.let { TimeAndFormatUtils.formatPowerW(it) } ?: "—"}",
            style = MonoValueSmall.copy(fontSize = 9.5.sp),
            color = tc.textMuted,
            maxLines = 1
        )
    }
}

@Composable
fun SessionScreenSplitDetailCard(
    isCharging: Boolean,
    split: SessionScreenSplitSummary,
    session: BatterySessionEntity,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val onAccent = if (isCharging) tc.emerald else tc.cyan
    val offAccent = tc.screenOff
    val sumMs = (split.screenOnMs + split.screenOffMs).coerceAtLeast(1L)
    val onTimePct = ((split.screenOnMs.toDouble() / sumMs) * 100.0).toInt()
    val offTimePct = (100 - onTimePct).coerceIn(0, 100)

    TelemetryCard(modifier = modifier) {
        Text(
            text = if (isCharging) "Screen-On vs Screen-Off Charging Split" else "Screen-On vs Screen-Off Discharging Split",
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.height(10.dp))

        SplitProportionBar(
            leftFraction = (split.screenOnMs.toFloat() / sumMs.toFloat()).coerceIn(0f, 1f),
            leftColor = onAccent,
            rightColor = offAccent,
            leftLabel = "Screen On ($onTimePct%)",
            rightLabel = "Screen Off ($offTimePct%)"
        )
        Spacer(Modifier.height(12.dp))

        DetailedSplitBlock(
            title = "Screen-On Segment",
            icon = Icons.Filled.Schedule,
            accent = onAccent,
            isCharging = isCharging,
            durationMs = split.screenOnMs,
            mah = split.screenOnMah,
            rateMahPerHr = split.screenOnRateMahPerHr,
            ratePctPerHr = split.screenOnRatePctPerHr,
            energyJ = split.screenOnEnergyJ,
            minW = session.screenOnMinPowerW,
            avgW = split.screenOnAvgPowerW,
            maxW = session.screenOnMaxPowerW
        )

        Spacer(Modifier.height(10.dp))

        DetailedSplitBlock(
            title = "Screen-Off Segment",
            icon = Icons.Filled.DarkMode,
            accent = offAccent,
            isCharging = isCharging,
            durationMs = split.screenOffMs,
            mah = split.screenOffMah,
            rateMahPerHr = split.screenOffRateMahPerHr,
            ratePctPerHr = split.screenOffRatePctPerHr,
            energyJ = split.screenOffEnergyJ,
            minW = session.screenOffMinPowerW,
            avgW = split.screenOffAvgPowerW,
            maxW = session.screenOffMaxPowerW
        )

        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 10.dp))
        GuruKvRow("Overall Rate", "${TimeAndFormatUtils.formatMahPerHour(split.overallRateMahPerHr)} • ${TimeAndFormatUtils.formatPctPerHour(split.overallRatePctPerHr)}")
        GuruKvRow("Peak Power / Current", "${TimeAndFormatUtils.formatPowerW(session.maxPowerW)} • ${split.peakCurrentMa?.let { "${it.toInt()} mA peak" } ?: "—"}")
        if (split.minVoltageV != null && split.maxVoltageV != null) {
            GuruKvRow("Voltage Range", "${"%.3f".format(split.minVoltageV)} V → ${"%.3f".format(split.maxVoltageV)} V")
        }
        if (split.minTempC != null && split.maxTempC != null) {
            GuruKvRow("Temp Min / Avg / Max", "${"%.1f".format(split.minTempC)}° / ${session.avgTempC?.let { "%.1f°".format(it) } ?: "—"} / ${"%.1f".format(split.maxTempC)}°C")
        }
    }
}

@Composable
private fun DetailedSplitBlock(
    title: String,
    icon: ImageVector,
    accent: Color,
    isCharging: Boolean,
    durationMs: Long,
    mah: Double?,
    rateMahPerHr: Double?,
    ratePctPerHr: Double?,
    energyJ: Double?,
    minW: Double?,
    avgW: Double?,
    maxW: Double?
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tc.cardElevated)
            .border(0.8.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GuruIconCircle(icon = icon, tint = accent, size = 26.dp, iconSize = 14.dp)
                Text(title, style = MaterialTheme.typography.titleSmall, color = accent)
            }
            Text(TimeAndFormatUtils.formatDurationSeconds(durationMs), style = MonoValueSmall, color = tc.textMuted)
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SessionKpiMini(
                if (isCharging) "Charged" else "Discharged",
                mah?.let { TimeAndFormatUtils.formatSignedMah(it, isCharging) } ?: "—",
                Modifier.weight(1f),
                valueColor = accent
            )
            SessionKpiMini(
                "Hourly Rate",
                TimeAndFormatUtils.formatMahPerHour(rateMahPerHr),
                Modifier.weight(1f),
                subValue = TimeAndFormatUtils.formatPctPerHour(ratePctPerHr)
            )
            SessionKpiMini(
                "Energy",
                TimeAndFormatUtils.formatEnergyWh(energyJ),
                Modifier.weight(1f),
                subValue = energyJ?.let { TimeAndFormatUtils.formatEnergyJ(it) }
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SessionKpiMini("Min Power", TimeAndFormatUtils.formatPowerW(minW), Modifier.weight(1f))
            SessionKpiMini("Avg Power", TimeAndFormatUtils.formatPowerW(avgW), Modifier.weight(1f), valueColor = accent)
            SessionKpiMini("Max Power", TimeAndFormatUtils.formatPowerW(maxW), Modifier.weight(1f))
        }
    }
}

private fun thermalStatus(
    tempC: Double?,
    emerald: Color,
    cyan: Color,
    amber: Color,
    coral: Color,
    muted: Color
): Pair<String, Color> = when {
    tempC == null -> "Unknown" to muted
    tempC < 20.0 -> "Cool" to cyan
    tempC <= 36.0 -> "Optimal" to emerald
    tempC <= 41.5 -> "Warm" to amber
    else -> "Hot" to coral
}
