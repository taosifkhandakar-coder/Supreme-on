package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.SessionTypes
import com.example.domain.BatteryMathEngine
import com.example.domain.CompressedSamplePoint
import com.example.domain.TimeAndFormatUtils
import com.example.ui.components.GlobalLegendInfoButton
import com.example.ui.components.GuruHeroCard
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.GuruKvRow
import com.example.ui.components.GuruSegmentedBar
import com.example.ui.components.MetricTile
import com.example.ui.components.QualityTag
import com.example.ui.components.RegisterLegendContext
import com.example.ui.components.SessionChartMetric
import com.example.ui.components.SessionScreenSplitDetailCard
import com.example.ui.components.SessionTimeSeriesChart
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.SupremeViewModel

@Composable
fun BatterySessionDetailScreen(
    sessionId: Long,
    viewModel: SupremeViewModel,
    onBack: () -> Unit,
    contentPadding: PaddingValues
) {
    BackHandler(onBack = onBack)
    RegisterLegendContext(LegendContext.BATTERY_SESSION_DETAIL)

    val tc = LocalTelemetryColors.current
    val session by viewModel.observeBatterySession(sessionId).collectAsStateWithLifecycle(null)
    val liveBattery by viewModel.liveBattery.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val health by viewModel.batteryHealthOverview.collectAsStateWithLifecycle()
    val refreshTick by viewModel.refreshTick.collectAsStateWithLifecycle()
    var chartMetricName by rememberSaveable(sessionId) { mutableStateOf(SessionChartMetric.POWER.name) }
    val chartMetric = remember(chartMetricName) {
        SessionChartMetric.entries.firstOrNull { it.name == chartMetricName } ?: SessionChartMetric.POWER
    }
    var samplePage by rememberSaveable(sessionId) { mutableIntStateOf(0) }
    var rawSamples by remember { mutableStateOf<List<RawBatterySampleEntity>>(emptyList()) }
    var totalRawCount by remember { mutableIntStateOf(0) }
    val listState = rememberSaveable(sessionId, saver = LazyListState.Saver) { LazyListState() }

    LaunchedEffect(sessionId, samplePage, session?.sampleCount, refreshTick) {
        val (rows, total) = viewModel.loadSessionSamplesPaged(sessionId, samplePage, 40)
        rawSamples = rows
        totalRawCount = total
    }

    val chartPoints: List<CompressedSamplePoint> = remember(session, rawSamples) {
        val s = session
        if (s != null && s.compressedProfileJson.isNotBlank()) {
            BatteryMathEngine.decompressSessionProfile(s.compressedProfileJson)
        } else if (rawSamples.isNotEmpty()) {
            BatteryMathEngine.decompressSessionProfile(BatteryMathEngine.compressSessionProfile(rawSamples))
        } else emptyList()
    }

    val currentSess = session
    val displaySession = remember(currentSess, liveBattery) {
        currentSess?.let { s ->
            val isLiveActive = !s.isFinalized && s.id == liveBattery.activeSessionId
            val dispFinalPct = if (isLiveActive && liveBattery.levelPct >= 0) liveBattery.levelPct else s.finalPct
            if (isLiveActive) {
                val liveDur = maxOf(s.durationMs, liveBattery.activeSessionDurationMs)
                s.copy(
                    finalPct = dispFinalPct,
                    durationMs = liveDur,
                    activeDurationMs = maxOf(s.activeDurationMs, (liveDur - s.plateauExcludedMs).coerceAtLeast(0L)),
                    screenOnMs = maxOf(s.screenOnMs, liveBattery.activeSessionScreenOnMs),
                    screenOffMs = maxOf(s.screenOffMs, liveBattery.activeSessionScreenOffMs),
                    deltaMah = liveBattery.activeSessionDeltaMah ?: s.deltaMah,
                    totalEnergyJ = liveBattery.activeSessionEnergyJ ?: s.totalEnergyJ,
                    screenOnMah = liveBattery.activeSessionScreenOnMah ?: s.screenOnMah,
                    screenOffMah = liveBattery.activeSessionScreenOffMah ?: s.screenOffMah,
                    screenOnEnergyJ = liveBattery.activeSessionScreenOnEnergyJ.takeIf { it > 0.0 } ?: s.screenOnEnergyJ,
                    screenOffEnergyJ = liveBattery.activeSessionScreenOffEnergyJ.takeIf { it > 0.0 } ?: s.screenOffEnergyJ,
                    avgPowerW = liveBattery.activeSessionAvgPowerW ?: s.avgPowerW,
                    maxPowerW = liveBattery.activeSessionPeakPowerW ?: s.maxPowerW,
                    screenOnAvgPowerW = liveBattery.activeSessionScreenOnAvgPowerW ?: s.screenOnAvgPowerW,
                    screenOffAvgPowerW = liveBattery.activeSessionScreenOffAvgPowerW ?: s.screenOffAvgPowerW
                )
            } else s
        }
    }
    val split = remember(displaySession, settings.designCapacityMah, health.combined100.estimatedCapacityMah) {
        displaySession?.let { viewModel.computeSessionSplit(it) }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("session_detail_screen"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("session_detail_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (session?.sessionType == SessionTypes.CHARGING) "Charging Session #$sessionId" else "Discharging Session #$sessionId",
                        style = MaterialTheme.typography.titleLarge
                    )
                    session?.let { s ->
                        Text(
                            text = "${TimeAndFormatUtils.formatDateTime(s.startTime)} → ${s.endTime?.let { TimeAndFormatUtils.formatClockTime(it) } ?: "Active"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                }
                GlobalLegendInfoButton()
            }
        }

        if (displaySession != null && split != null) {
            val s = displaySession
            val isCharging = s.sessionType == SessionTypes.CHARGING
            val accent = if (isCharging) tc.emerald else tc.coral
            val isLiveActive = !s.isFinalized && s.id == liveBattery.activeSessionId
            val dispFinalPct = s.finalPct
            val dispAvgCurrentMa = if (isLiveActive && s.avgCurrentMa == null) {
                split.overallRateMahPerHr
            } else s.avgCurrentMa
            val pctDelta = dispFinalPct - s.initialPct
            val pctDeltaStr = if (pctDelta >= 0) "+$pctDelta pp" else "$pctDelta pp"

            item {
                GuruHeroCard(accent = accent) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            GuruIconCircle(
                                icon = if (isCharging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryAlert,
                                tint = accent,
                                size = 36.dp,
                                iconSize = 18.dp
                            )
                            Text(
                                text = "${s.initialPct}% → $dispFinalPct% ($pctDeltaStr)",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        QualityTag(
                            text = if (s.capacityEligible) "CAPACITY ELIGIBLE" else s.powerSource,
                            accent = accent
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricTile(
                            label = "Duration",
                            value = TimeAndFormatUtils.formatDurationSeconds(displaySession.durationMs),
                            icon = Icons.Filled.Schedule,
                            accent = tc.cyan,
                            badge = TimeAndFormatUtils.formatPctPerHour(split.overallRatePctPerHr),
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = if (isCharging) "Charged mAh" else "Discharged mAh",
                            value = split.totalMah?.let { TimeAndFormatUtils.formatSignedMah(it, isCharging) } ?: "Unavailable",
                            icon = if (isCharging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryAlert,
                            accent = if (isCharging) tc.emerald else tc.coral,
                            badge = TimeAndFormatUtils.formatMahPerHour(split.overallRateMahPerHr),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricTile(
                            label = "Avg Power",
                            value = TimeAndFormatUtils.formatPowerW(displaySession.avgPowerW),
                            icon = Icons.Filled.Bolt,
                            accent = tc.power,
                            badge = displaySession.maxPowerW?.let { "Peak ${"%.2f W".format(it)}" },
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Total Energy",
                            value = TimeAndFormatUtils.formatEnergyWh(displaySession.totalEnergyJ),
                            icon = Icons.Filled.ElectricBolt,
                            accent = tc.amber,
                            badge = TimeAndFormatUtils.formatEnergyJ(displaySession.totalEnergyJ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricTile(
                            label = "Avg Current/sec",
                            value = TimeAndFormatUtils.formatCurrentMa(dispAvgCurrentMa),
                            icon = Icons.Filled.ElectricMeter,
                            accent = tc.current,
                            badge = dispAvgCurrentMa?.let { "${"%.0f".format(it)} mAh/h" },
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Avg Temp",
                            value = displaySession.avgTempC?.let { "%.1f °C".format(it) } ?: "Unavailable",
                            icon = Icons.Filled.DeviceThermostat,
                            accent = tc.temperature,
                            badge = if (split.maxTempC != null) "Max ${"%.1f°C".format(split.maxTempC)}" else null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Screen-On vs Screen-Off Split & Rates Card
            item {
                SessionScreenSplitDetailCard(
                    isCharging = isCharging,
                    split = split,
                    session = displaySession
                )
            }

            // Health Eligibility, Plateau & Gap Diagnostics Card
            item {
                TelemetryCard {
                    Text("Session Diagnostics & Health Eligibility", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    if (isCharging) {
                        GuruKvRow(
                            "Charging Plateau Excluded",
                            if (s.plateauExcludedMs > 0L) TimeAndFormatUtils.formatDurationSeconds(s.plateauExcludedMs)
                            else if (s.plateauUncertain) "Uncertain" else "0s"
                        )
                        if (s.plateauExcludedMs > 0L) {
                            GuruKvRow("Active Charging Time", TimeAndFormatUtils.formatDurationSeconds(displaySession.activeDurationMs))
                        }
                    }
                    GuruKvRow("Measurement Gaps", "${s.gapCount} (${TimeAndFormatUtils.formatDurationSeconds(s.totalGapMs)})")
                    GuruKvRow("Recorded Samples", "${s.sampleCount} samples")
                    HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 8.dp))
                    GuruKvRow("Capacity Eligibility", s.eligibilityReason.ifBlank { if (s.isFinalized) "Evaluated" else "Pending session end" })
                    s.estimatedCapacityMah?.let { est ->
                        GuruKvRow("Session Est. Capacity", "%.0f mAh".format(est), valueColor = tc.emerald)
                    }
                }
            }

            // Interactive Time-Series Chart
            item {
                TelemetryCard {
                    Text("Session Telemetry Graph", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (totalRawCount == 0 && chartPoints.isNotEmpty()) {
                            "Rendered from permanent compressed profile (raw >24h samples cleaned)"
                        } else "${chartPoints.size} plotted points • Shaded cyan = Screen-On",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                    Spacer(Modifier.height(10.dp))
                    GuruSegmentedBar(
                        items = SessionChartMetric.entries.map { "${it.label} (${it.unit})" },
                        selectedIndex = chartMetric.ordinal,
                        onSelect = { idx -> chartMetricName = SessionChartMetric.entries[idx].name },
                        scrollable = true
                    )
                    Spacer(Modifier.height(10.dp))
                    SessionTimeSeriesChart(points = chartPoints, metric = chartMetric)
                }
            }

            // Paginated Detailed Samples Table
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Detailed Raw Samples ($totalRawCount)", style = MaterialTheme.typography.titleMedium)
                    if (totalRawCount > 40) {
                        Row {
                            TextButton(enabled = samplePage > 0, onClick = { samplePage-- }) { Text("Prev") }
                            TextButton(enabled = (samplePage + 1) * 40 < totalRawCount, onClick = { samplePage++ }) { Text("Next") }
                        }
                    }
                }
            }

            if (rawSamples.isEmpty()) {
                item {
                    TelemetryCard {
                        Text(
                            text = "Raw sample rows have been cleaned up after the 24-hour retention window. All session totals and compressed chart profiles remain permanently stored.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                }
            } else {
                items(rawSamples, key = { it.id }) { smp ->
                    TelemetryCard(contentPadding = PaddingValues(11.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(TimeAndFormatUtils.formatClockTime(smp.timestamp), style = MonoValueSmall, color = tc.cyan)
                            Text(
                                text = "${smp.levelPct}% • ${smp.powerWatts?.let { "%.2fW".format(it) } ?: "--"} • ${smp.currentMicroAmps?.let { "${TimeAndFormatUtils.formatCurrentPerSecValue(it / 1000.0)}mAh" } ?: "--"} • ${smp.voltageMv?.let { "%.2fV".format(it / 1000.0) } ?: "--"}",
                                style = MonoValueSmall
                            )
                            QualityTag(
                                text = if (smp.isScreenOn) "ON" else "OFF",
                                accent = if (smp.isScreenOn) tc.emerald else tc.textMuted
                            )
                        }
                    }
                }
            }
        }
    }
}
