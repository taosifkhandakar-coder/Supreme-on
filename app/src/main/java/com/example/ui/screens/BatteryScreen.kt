package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.SessionTypes
import com.example.domain.BatteryMathEngine
import com.example.domain.CapacityEstimateSummary
import com.example.domain.TimeAndFormatUtils
import com.example.ui.components.AppIconBadge
import com.example.ui.components.BatteryDegradationPredictionCard
import com.example.ui.components.BatteryHardwareDiagnosticsCard
import com.example.ui.components.BatteryHistoricalRateAndHealthCard
import com.example.ui.components.BatteryIntelligenceHeroCard
import com.example.ui.components.BatteryProgressBar
import com.example.ui.components.ChargeDischargeSplitCard
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GuruHeroCard
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.GuruKvRow
import com.example.ui.components.GuruSegmentedBar
import com.example.ui.components.LegendDot
import com.example.ui.components.MeasuredOnlyTag
import com.example.ui.components.MetricTile
import com.example.ui.components.QualityTag
import com.example.ui.components.RegisterLegendContext
import com.example.ui.components.RevampedSessionSummaryCard
import com.example.ui.components.ScreenOnOffMetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.components.SegmentedDonutChart
import com.example.ui.components.SessionFilterMode
import com.example.ui.components.SessionsOverviewSummaryCard
import com.example.ui.components.TelemetryCard
import com.example.ui.components.TrueBatteryAuthorizationDialog
import com.example.ui.components.classificationAccent
import com.example.ui.components.trueBatteryTabItems
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueLarge
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.SupremeViewModel
import java.util.Locale

@Composable
fun BatteryScreen(
    viewModel: SupremeViewModel,
    onOpenSessionDetail: (Long) -> Unit,
    onOpenAppDetail: (String) -> Unit,
    contentPadding: PaddingValues
) {
    val tc = LocalTelemetryColors.current
    val battery by viewModel.liveBattery.collectAsStateWithLifecycle()
    val foreground by viewModel.liveForeground.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val health by viewModel.batteryHealthOverview.collectAsStateWithLifecycle()
    val sessions by viewModel.recentBatterySessions.collectAsStateWithLifecycle()
    val todayAgg by viewModel.todayAggregate.collectAsStateWithLifecycle()
    val todayCounters by viewModel.todayCounters.collectAsStateWithLifecycle()
    val appUsage by viewModel.rangeAppUsage.collectAsStateWithLifecycle()
    val statSot by viewModel.statisticalScreenOnEstimate.collectAsStateWithLifecycle()
    val aggRates by viewModel.aggregateChargeDischargeSummary.collectAsStateWithLifecycle()
    val degradationPrediction by viewModel.chargingDegradationPrediction.collectAsStateWithLifecycle()
    val overallHealthPoints by viewModel.overallHealthHistoryPoints.collectAsStateWithLifecycle()
    val trueBatCollection by viewModel.trueBatteryCollectionState.collectAsStateWithLifecycle()
    val trueBatBundle by viewModel.trueBatteryTabBundle.collectAsStateWithLifecycle()
    val trueBatTrends by viewModel.trueBatteryTabTrends.collectAsStateWithLifecycle()
    val trueBatPreset by viewModel.trueBatteryPreset.collectAsStateWithLifecycle()
    val trueBatCustomStart by viewModel.trueBatteryCustomStart.collectAsStateWithLifecycle()
    val trueBatCustomEnd by viewModel.trueBatteryCustomEnd.collectAsStateWithLifecycle()
    val trueBatViewMode by viewModel.trueBatteryViewMode.collectAsStateWithLifecycle()
    val trueBatSort by viewModel.trueBatterySort.collectAsStateWithLifecycle()
    val trueBatIncludeSys by viewModel.trueBatteryIncludeSystem.collectAsStateWithLifecycle()
    val trueBatSearch by viewModel.trueBatterySearchQuery.collectAsStateWithLifecycle()
    val trueBatTrendGran by viewModel.trueBatteryTrendGranularity.collectAsStateWithLifecycle()
    val syncedRangeTrueBattery by viewModel.activeRangeTrueBatteryBundle.collectAsStateWithLifecycle()

    var subTab by rememberSaveable { mutableIntStateOf(0) } // 0=Live, 1=Health, 2=Sessions, 3=Apps, 4=True Use
    var sessionFilterName by rememberSaveable { mutableStateOf(SessionFilterMode.ALL.name) }
    val sessionFilter = remember(sessionFilterName) {
        SessionFilterMode.entries.firstOrNull { it.name == sessionFilterName } ?: SessionFilterMode.ALL
    }
    var showDesignCapDialog by remember { mutableStateOf(false) }
    var showTrueBatteryAuthDialog by remember { mutableStateOf(false) }
    var attrSort by rememberSaveable { mutableIntStateOf(0) } // 0=mAh, 1=Energy, 2=Power, 3=OnBat, 4=Current
    var attrIncludeSystem by rememberSaveable { mutableStateOf(true) }

    val liveListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val healthListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val sessionsListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val appsListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val trueBatListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    val filteredSessions = remember(sessions, sessionFilter) {
        when (sessionFilter) {
            SessionFilterMode.ALL -> sessions
            SessionFilterMode.DISCHARGING -> sessions.filter { it.sessionType == SessionTypes.DISCHARGING }
            SessionFilterMode.CHARGING -> sessions.filter { it.sessionType == SessionTypes.CHARGING }
        }
    }

    val rankedApps = remember(appUsage, attrIncludeSystem, attrSort) {
        appUsage
            .filter { attrIncludeSystem || it.isSystemApp != true }
            .let { list ->
                when (attrSort) {
                    0 -> list.sortedByDescending { it.attributedMah ?: -1.0 }
                    1 -> list.sortedByDescending { it.attributedEnergyJ ?: -1.0 }
                    2 -> list.sortedByDescending {
                        BatteryMathEngine.computeAveragePowerWatts(it.attributedEnergyJ, it.onBatteryForegroundMs) ?: -1.0
                    }
                    3 -> list.sortedByDescending { it.onBatteryForegroundMs }
                    else -> list.sortedByDescending {
                        BatteryMathEngine.computeAverageCurrentMa(it.attributedMah, it.onBatteryForegroundMs) ?: -1.0
                    }
                }
            }
    }

    RegisterLegendContext(
        when (subTab) {
            1 -> LegendContext.BATTERY_HEALTH
            2 -> LegendContext.BATTERY_CYCLES
            3 -> LegendContext.BATTERY_BY_APP
            4 -> LegendContext.BATTERY_TRUE_BATTERY
            else -> LegendContext.BATTERY_LIVE
        }
    )

    key(subTab) {
        val activeListState = when (subTab) {
            1 -> healthListState
            2 -> sessionsListState
            3 -> appsListState
            4 -> trueBatListState
            else -> liveListState
        }

        LazyColumn(
            state = activeListState,
            modifier = Modifier.fillMaxSize().testTag("battery_screen_list"),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "battery_header_and_tabs") {
                SectionHeader(
                    title = "Battery Intelligence",
                    subtitle = if (subTab == 4) {
                        "Independent UID CPU, GPU, Radio & Wakelock hardware energy"
                    } else {
                        "Screen-on/off charge & drain rates, health diagnostics & sessions"
                    },
                    isScreenHeader = true
                )
                Spacer(Modifier.height(10.dp))
                GuruSegmentedBar(
                    items = listOf("Live", "Health", "Sessions", "Apps", "True Use"),
                    selectedIndex = subTab,
                    onSelect = { subTab = it },
                    testTags = listOf("battery_tab_0", "battery_tab_1", "battery_tab_2", "battery_tab_3", "battery_tab_4"),
                    activeColor = when {
                        subTab == 4 -> tc.trueBattery
                        battery.isCharging && subTab == 0 -> tc.emerald
                        else -> tc.cyan
                    },
                    scrollable = true
                )
            }

            when (subTab) {
                0 -> {
                    // LIVE MONITOR HERO
                    item(key = "live_hero") {
                        BatteryIntelligenceHeroCard(
                            battery = battery,
                            health = health,
                            statSot = statSot
                        )
                    }

                    // ACTIVE SESSION KPI STRIP
                    item(key = "live_kpis") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Active Session Metrics",
                                style = MaterialTheme.typography.labelMedium,
                                color = tc.textMuted
                            )
                            MeasuredOnlyTag()
                        }
                        val isSessionCharging = battery.isCharging || battery.activeSessionType == SessionTypes.CHARGING
                        val sessionMahText = battery.activeSessionDeltaMah?.let { mah ->
                            TimeAndFormatUtils.formatSignedMah(mah, isPositive = isSessionCharging)
                        } ?: "Unavailable"
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max)
                            ) {
                                MetricTile(
                                    label = "Session Duration",
                                    value = TimeAndFormatUtils.formatDurationSeconds(battery.activeSessionDurationMs),
                                    icon = Icons.Filled.History,
                                    accent = tc.cyan,
                                    badge = battery.activeSessionType,
                                    modifier = Modifier.weight(1f).fillMaxHeight()
                                )
                                ScreenOnOffMetricTile(
                                    screenOnMs = battery.activeSessionScreenOnMs,
                                    screenOffMs = battery.activeSessionScreenOffMs,
                                    modifier = Modifier.weight(1f).fillMaxHeight().testTag("battery_live_screen_on_off")
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                MetricTile(
                                    label = if (isSessionCharging) "Charged (Session)" else "Discharged (Session)",
                                    value = sessionMahText,
                                    icon = if (isSessionCharging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryAlert,
                                    accent = if (isSessionCharging) tc.emerald else tc.coral,
                                    badge = battery.activeSessionAvgRateMahPerHr?.let { "${"%.0f".format(it)} mAh/h" } ?: battery.activeSessionType,
                                    modifier = Modifier.weight(1f).testTag("battery_live_session_delta_mah")
                                )
                                MetricTile(
                                    label = if (isSessionCharging) "Charged Energy" else "Session Energy",
                                    value = TimeAndFormatUtils.formatEnergyJ(battery.activeSessionEnergyJ),
                                    icon = Icons.Filled.ElectricBolt,
                                    accent = if (isSessionCharging) tc.emerald else tc.amber,
                                    badge = battery.activeSessionAvgPowerW?.let { "${TimeAndFormatUtils.formatPowerW(it)} avg" },
                                    modifier = Modifier.weight(1f).testTag("battery_live_session_energy")
                                )
                            }
                        }
                    }

                    // ACTIVE SESSION SCREEN-ON vs SCREEN-OFF SPLIT
                    item(key = "active_session_split") {
                        val isSessionCharging = battery.isCharging || battery.activeSessionType == SessionTypes.CHARGING
                        val capBasis = health.combined100.estimatedCapacityMah ?: health.designCapacityMah
                        val overallPctHr = battery.activeSessionAvgRateMahPerHr?.let { (it / capBasis) * 100.0 }
                        val onPctHr = battery.activeSessionScreenOnRateMahPerHr?.let { (it / capBasis) * 100.0 }
                        val offPctHr = battery.activeSessionScreenOffRateMahPerHr?.let { (it / capBasis) * 100.0 }

                        ChargeDischargeSplitCard(
                            title = if (isSessionCharging) "Active Charging Split" else "Active Discharging Split",
                            subtitle = "Current session Screen-On vs Screen-Off breakdown",
                            isCharging = isSessionCharging,
                            primaryAccent = if (isSessionCharging) tc.emerald else tc.coral,
                            totalMah = battery.activeSessionDeltaMah,
                            overallRateMahPerHr = battery.activeSessionAvgRateMahPerHr,
                            overallRatePctPerHr = overallPctHr,
                            screenOnMs = battery.activeSessionScreenOnMs,
                            screenOnMah = battery.activeSessionScreenOnMah,
                            screenOnRateMahPerHr = battery.activeSessionScreenOnRateMahPerHr,
                            screenOnRatePctPerHr = onPctHr,
                            screenOnAvgPowerW = battery.activeSessionScreenOnAvgPowerW,
                            screenOffMs = battery.activeSessionScreenOffMs,
                            screenOffMah = battery.activeSessionScreenOffMah,
                            screenOffRateMahPerHr = battery.activeSessionScreenOffRateMahPerHr,
                            screenOffRatePctPerHr = offPctHr,
                            screenOffAvgPowerW = battery.activeSessionScreenOffAvgPowerW,
                            badgeText = "LIVE SESSION"
                        )
                    }

                    // DISCHARGING SCREEN-ON vs SCREEN-OFF HOURLY RATES (ALL SESSIONS)
                    item(key = "discharge_rates_split") {
                        val capBasis = health.combined100.estimatedCapacityMah ?: health.designCapacityMah
                        val overallPctHr = aggRates.dischargingOverallRateMahPerHr?.let { (it / capBasis) * 100.0 }
                        ChargeDischargeSplitCard(
                            title = "Discharging Rate (On vs Off)",
                            subtitle = "${aggRates.dischargingSessionCount} recorded session(s) • Hourly drain rates",
                            isCharging = false,
                            primaryAccent = tc.coral,
                            totalMah = aggRates.dischargingTotalMah.takeIf { aggRates.dischargingSessionCount > 0 },
                            overallRateMahPerHr = aggRates.dischargingOverallRateMahPerHr,
                            overallRatePctPerHr = overallPctHr,
                            screenOnMs = aggRates.dischargingScreenOnMs,
                            screenOnMah = aggRates.dischargingScreenOnMah.takeIf { aggRates.dischargingScreenOnMs > 0L },
                            screenOnRateMahPerHr = aggRates.dischargingScreenOnRateMahPerHr,
                            screenOnRatePctPerHr = aggRates.dischargingScreenOnRatePctPerHr,
                            screenOnAvgPowerW = aggRates.dischargingScreenOnAvgPowerW,
                            screenOffMs = aggRates.dischargingScreenOffMs,
                            screenOffMah = aggRates.dischargingScreenOffMah.takeIf { aggRates.dischargingScreenOffMs > 0L },
                            screenOffRateMahPerHr = aggRates.dischargingScreenOffRateMahPerHr,
                            screenOffRatePctPerHr = aggRates.dischargingScreenOffRatePctPerHr,
                            screenOffAvgPowerW = aggRates.dischargingScreenOffAvgPowerW,
                            badgeText = "DISCHARGE"
                        )
                    }

                    // CHARGING SCREEN-ON vs SCREEN-OFF HOURLY RATES (ALL SESSIONS)
                    item(key = "charge_rates_split") {
                        val capBasis = health.combined100.estimatedCapacityMah ?: health.designCapacityMah
                        val overallPctHr = aggRates.chargingOverallRateMahPerHr?.let { (it / capBasis) * 100.0 }
                        ChargeDischargeSplitCard(
                            title = "Charging Rate (On vs Off)",
                            subtitle = "${aggRates.chargingSessionCount} recorded session(s) • Hourly charge speeds",
                            isCharging = true,
                            primaryAccent = tc.emerald,
                            totalMah = aggRates.chargingTotalMah.takeIf { aggRates.chargingSessionCount > 0 },
                            overallRateMahPerHr = aggRates.chargingOverallRateMahPerHr,
                            overallRatePctPerHr = overallPctHr,
                            screenOnMs = aggRates.chargingScreenOnMs,
                            screenOnMah = aggRates.chargingScreenOnMah.takeIf { aggRates.chargingScreenOnMs > 0L },
                            screenOnRateMahPerHr = aggRates.chargingScreenOnRateMahPerHr,
                            screenOnRatePctPerHr = aggRates.chargingScreenOnRatePctPerHr,
                            screenOnAvgPowerW = aggRates.chargingScreenOnAvgPowerW,
                            screenOffMs = aggRates.chargingScreenOffMs,
                            screenOffMah = aggRates.chargingScreenOffMah.takeIf { aggRates.chargingScreenOffMs > 0L },
                            screenOffRateMahPerHr = aggRates.chargingScreenOffRateMahPerHr,
                            screenOffRatePctPerHr = aggRates.chargingScreenOffRatePctPerHr,
                            screenOffAvgPowerW = aggRates.chargingScreenOffAvgPowerW,
                            badgeText = "CHARGE"
                        )
                    }

                    // STATISTICAL SCREEN-ON ESTIMATES
                    item(key = "stat_sot") {
                        TelemetryCard {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Statistical Screen-On Estimates", style = MaterialTheme.typography.titleMedium)
                                QualityTag(statSot.confidenceLabel, if (statSot.statisticalScreenOnPowerW != null) tc.emerald else tc.amber)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                MetricTile(
                                    label = "Remaining SOT",
                                    value = statSot.remainingScreenOnMs?.let { TimeAndFormatUtils.formatRemainingHoursMinutes(it) } ?: "Unavailable",
                                    icon = Icons.Filled.Schedule,
                                    accent = tc.cyan,
                                    badge = statSot.statisticalScreenOnPowerW?.let { "%.2f W avg".format(it) },
                                    modifier = Modifier.weight(1f)
                                )
                                MetricTile(
                                    label = "SOT at 100% Charge",
                                    value = statSot.fullChargeScreenOnMs?.let { TimeAndFormatUtils.formatRemainingHoursMinutes(it) } ?: "Unavailable",
                                    icon = Icons.Filled.BatteryChargingFull,
                                    accent = tc.emerald,
                                    badge = statSot.capacityBasisMah?.let {
                                        "${it.toInt()} mAh ${if (statSot.usesEstimatedCapacity) "est." else "design"}"
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Basis: ${statSot.basisLabel}. Outliers filtered via IQR across historical discharging sessions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                        }
                    }

                    // HARDWARE DIAGNOSTICS & MORE BATTERY INFO
                    item(key = "hardware_diagnostics") {
                        BatteryHardwareDiagnosticsCard(
                            battery = battery,
                            health = health,
                            samplingIntervalSec = settings.batterySamplingIntervalSec
                        )
                    }

                    // SAMPLING CONFIGURATION
                    item(key = "sampling_config") {
                        TelemetryCard {
                            Text("Sampling Frequency", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Polling stays active while charging even when the screen is off; on battery, screen-off uses low-power boundary measurement.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(1, 2, 5, 10, 15, 30, 60).forEach { sec ->
                                    val selected = settings.batterySamplingIntervalSec == sec
                                    val bg by animateColorAsState(
                                        if (selected) tc.cyan.copy(alpha = 0.2f) else tc.cardElevated,
                                        label = "sampling_bg_$sec"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(bg)
                                            .border(
                                                0.9.dp,
                                                if (selected) tc.cyan.copy(alpha = 0.6f) else tc.cardBorder.copy(alpha = 0.7f),
                                                RoundedCornerShape(10.dp)
                                            )
                                            .clickable { viewModel.updateSettings { it.copy(batterySamplingIntervalSec = sec) } }
                                            .padding(horizontal = 13.dp, vertical = 8.dp)
                                            .testTag("sampling_${sec}s"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${sec}s",
                                            style = MonoValueSmall.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                                            color = if (selected) tc.cyan else tc.textMuted
                                        )
                                    }
                                }
                            }
                            if (settings.batterySamplingIntervalSec == 1) {
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = tc.amber, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "1s high-precision mode increases CPU wakeups and battery use; Android OS restrictions may throttle background cadence.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tc.amber
                                    )
                                }
                            }
                            HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text("Adaptive Low-Power Sampling", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Minimizes wakeups on battery during idle & screen-off periods (charging stays active)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tc.textMuted
                                    )
                                }
                                Switch(
                                    checked = settings.adaptiveLowPowerSampling,
                                    onCheckedChange = { enabled ->
                                        viewModel.updateSettings { it.copy(adaptiveLowPowerSampling = enabled) }
                                    }
                                )
                            }
                        }
                    }
                }

                1 -> {
                    // 1. BATTERY HEALTH & DESIGN CAPACITY OVERVIEW
                    item(key = "health_section_overview") {
                        SectionHeader(
                            title = "1. Battery Health & Design Capacity",
                            subtitle = "Overall condition vs. original factory capacity"
                        )
                    }
                    item(key = "health_hero") {
                        val estCap = health.combined100.estimatedCapacityMah
                        val wearMah = if (estCap != null && health.designCapacityMah > 0.0) {
                            (health.designCapacityMah - estCap).coerceAtLeast(0.0)
                        } else null
                        val wearPct = health.combined100.healthPercent?.let { (100.0 - it).coerceIn(0.0, 100.0) }

                        GuruHeroCard(accent = tc.cyan) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    GuruIconCircle(Icons.Filled.BatteryStd, tc.cyan, size = 40.dp, iconSize = 22.dp)
                                    Column {
                                        Text("Battery Design Capacity", style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
                                        Text(
                                            text = "${health.designCapacityMah.toInt()} mAh",
                                            style = MonoValueLarge,
                                            color = tc.cyan
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { showDesignCapDialog = true },
                                    modifier = Modifier.testTag("edit_design_capacity_button")
                                ) {
                                    Icon(Icons.Filled.Edit, contentDescription = "Edit design capacity", tint = tc.cyan)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            GuruKvRow("OS Health / Chemistry", "${battery.healthLabel} • ${battery.technology ?: "Li-ion"}", valueColor = if (battery.healthLabel == "Good") tc.emerald else tc.amber)
                            GuruKvRow("Hardware Cycle Count", battery.cycleCount?.toString() ?: "Unavailable (API 34+)")
                            if (wearMah != null && wearPct != null) {
                                GuruKvRow("Estimated Capacity Loss", "-${"%.0f".format(wearMah)} mAh (${"%.1f".format(wearPct)}% wear)", valueColor = if (wearPct > 20.0) tc.coral else tc.amber)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Estimated via (|ΔmAh| ÷ |Δ%|) × 100 exclusively from qualified sessions with >= 20 percentage-point change and valid charge-counter endpoints.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                        }
                    }
                    item(key = "health_combined") {
                        CapacityEstimateCard("Combined Estimated Health", health.combined100, tc.emerald)
                    }

                    // 2. HEALTH TREND & DEGRADATION FORECAST
                    item(key = "health_section_trends") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SectionHeader(
                                title = "2. Health Trend & Degradation Forecast",
                                subtitle = "Historical health % curve and long-term wear outlook",
                                modifier = Modifier.weight(1f)
                            )
                            MeasuredOnlyTag()
                        }
                    }
                    item(key = "health_historical_rate_and_health") {
                        BatteryHistoricalRateAndHealthCard(
                            sessions = emptyList(),
                            prediction = degradationPrediction,
                            livePowerW = null,
                            liveHealthPct = health.combined100.healthPercent,
                            overallHealthPoints = overallHealthPoints
                        )
                    }
                    item(key = "health_degradation_prediction") {
                        BatteryDegradationPredictionCard(prediction = degradationPrediction)
                    }

                    // 3. ESTIMATION SOURCES BREAKDOWN
                    item(key = "health_section_sources") {
                        SectionHeader(
                            title = "3. Estimation Sources Breakdown",
                            subtitle = "Independent estimates from charging, discharging & rolling windows"
                        )
                    }
                    item(key = "health_charging") {
                        CapacityEstimateCard("Charging-Based Estimate (Latest 100)", health.charging100, tc.cyan)
                    }
                    item(key = "health_discharging") {
                        CapacityEstimateCard("Discharging-Based Estimate (Latest 100)", health.discharging100, tc.amber)
                    }
                    item(key = "health_60d") {
                        CapacityEstimateCard("Supplementary Rolling 60-Day Estimate", health.recent60Day, tc.appForeground)
                    }
                }

                2 -> {
                    // CHARGING & DISCHARGING SESSION HISTORY WITH IMPROVED SUMMARIES
                    item(key = "sessions_overview_summary") {
                        SessionsOverviewSummaryCard(
                            summary = aggRates,
                            selectedFilter = sessionFilter,
                            onSelectFilter = { mode -> sessionFilterName = mode.name }
                        )
                    }

                    if (filteredSessions.isEmpty()) {
                        item(key = "sessions_empty") {
                            TelemetryCard {
                                EmptyTelemetryState(
                                    icon = Icons.Filled.History,
                                    title = "No ${if (sessionFilter == SessionFilterMode.ALL) "" else "${sessionFilter.label} "}Battery Sessions Yet",
                                    subtitle = "Active charging and discharging sessions appear here automatically with 2-minute logical continuation and Screen-On/Off split rates."
                                )
                            }
                        }
                    } else {
                        items(filteredSessions, key = { it.id }) { sess ->
                            val isLiveActive = !sess.isFinalized && sess.id == battery.activeSessionId
                            val dispFinalPct = if (isLiveActive && battery.levelPct >= 0) battery.levelPct else sess.finalPct
                            val mergedSess = remember(sess, isLiveActive, battery) {
                                if (isLiveActive) {
                                    val liveDur = maxOf(sess.durationMs, battery.activeSessionDurationMs)
                                    sess.copy(
                                        finalPct = dispFinalPct,
                                        durationMs = liveDur,
                                        activeDurationMs = maxOf(sess.activeDurationMs, (liveDur - sess.plateauExcludedMs).coerceAtLeast(0L)),
                                        screenOnMs = maxOf(sess.screenOnMs, battery.activeSessionScreenOnMs),
                                        screenOffMs = maxOf(sess.screenOffMs, battery.activeSessionScreenOffMs),
                                        deltaMah = battery.activeSessionDeltaMah ?: sess.deltaMah,
                                        totalEnergyJ = battery.activeSessionEnergyJ ?: sess.totalEnergyJ,
                                        screenOnMah = battery.activeSessionScreenOnMah ?: sess.screenOnMah,
                                        screenOffMah = battery.activeSessionScreenOffMah ?: sess.screenOffMah,
                                        screenOnEnergyJ = battery.activeSessionScreenOnEnergyJ.takeIf { it > 0.0 } ?: sess.screenOnEnergyJ,
                                        screenOffEnergyJ = battery.activeSessionScreenOffEnergyJ.takeIf { it > 0.0 } ?: sess.screenOffEnergyJ,
                                        avgPowerW = battery.activeSessionAvgPowerW ?: sess.avgPowerW,
                                        maxPowerW = battery.activeSessionPeakPowerW ?: sess.maxPowerW,
                                        screenOnAvgPowerW = battery.activeSessionScreenOnAvgPowerW ?: sess.screenOnAvgPowerW,
                                        screenOffAvgPowerW = battery.activeSessionScreenOffAvgPowerW ?: sess.screenOffAvgPowerW
                                    )
                                } else sess
                            }
                            val split = remember(mergedSess, settings.designCapacityMah, health.combined100.estimatedCapacityMah) {
                                viewModel.computeSessionSplit(mergedSess)
                            }
                            RevampedSessionSummaryCard(
                                session = mergedSess,
                                split = split,
                                isLiveActive = isLiveActive,
                                dispFinalPct = dispFinalPct,
                                onClick = { onOpenSessionDetail(sess.id) }
                            )
                        }
                    }
                }

                3 -> {
                    // APP BATTERY ATTRIBUTION & RECONCILIATION (WITH SIDE-BY-SIDE TRUE USE)
                    item(key = "app_reconciliation") {
                        val liveAppMahNullable: Double? = when {
                            todayCounters.totalAppAttributedMah > 0.0 ->
                                maxOf(todayAgg?.appAttributedMah ?: 0.0, todayCounters.totalAppAttributedMah)
                            todayAgg?.appAttributedMah != null || foreground.activeSessionMah > 0.0 ->
                                (todayAgg?.appAttributedMah ?: 0.0) + foreground.activeSessionMah
                            else -> null
                        }
                        val appMah = liveAppMahNullable ?: 0.0
                        val offMah = todayAgg?.screenOffDischargeMah ?: 0.0
                        val activeDcgMah = if (!battery.isCharging) battery.activeSessionDeltaMah?.takeIf { it > 0.0 } else null
                        val wholeMah = listOfNotNull(
                            todayAgg?.wholeDeviceDischargeMah,
                            todayCounters.totalDischargeMah,
                            liveAppMahNullable,
                            activeDcgMah
                        ).maxOrNull()
                        val unallocMahNullable = wholeMah?.let { (it - appMah - offMah).coerceAtLeast(0.0) }
                        val unallocMah = unallocMahNullable ?: 0.0

                        TelemetryCard {
                            Text("Whole-Device Discharge Reconciliation (Today)", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                SegmentedDonutChart(
                                    slices = listOf(
                                        tc.amber to appMah,
                                        tc.screenOff to offMah,
                                        tc.textMuted to unallocMah
                                    ),
                                    centerPrimary = wholeMah?.let { "%.0f".format(it) } ?: "--",
                                    centerSecondary = "mAh total"
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    LegendDot(tc.amber, "App-Attributed: ${TimeAndFormatUtils.formatMah(liveAppMahNullable)}")
                                    LegendDot(tc.screenOff, "Screen-Off Device: ${TimeAndFormatUtils.formatMah(todayAgg?.screenOffDischargeMah)}")
                                    LegendDot(tc.textMuted, "Unallocated: ${TimeAndFormatUtils.formatMah(unallocMahNullable)}")
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Note: Per-app battery consumption is estimated via single-app foreground attribution and device telemetry; screen-off drain is strictly kept at device level and never assigned to apps.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                        }
                    }

                    item(key = "app_attr_filters") {
                        TelemetryCard(contentPadding = PaddingValues(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Include system apps", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = attrIncludeSystem, onCheckedChange = { attrIncludeSystem = it })
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("Highest mAh", "Energy (J)", "Avg Power (W)", "On-Bat Time", "Avg Current").forEachIndexed { idx, lbl ->
                                    FilterChip(
                                        selected = attrSort == idx,
                                        onClick = { attrSort = idx },
                                        label = { Text(lbl, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                        }
                    }

                    if (rankedApps.isEmpty()) {
                        item(key = "app_attr_empty") {
                            TelemetryCard {
                                EmptyTelemetryState(
                                    icon = Icons.Filled.Bolt,
                                    title = "No On-Battery App Attribution Yet",
                                    subtitle = "Use apps on battery with Accessibility tracking active to populate attribution rankings."
                                )
                            }
                        }
                    } else {
                        val maxMah = rankedApps.maxOfOrNull { it.attributedMah ?: 0.0 }?.coerceAtLeast(1.0) ?: 1.0
                        items(rankedApps, key = { it.packageName }) { app ->
                            val label = app.appName ?: viewModel.getAppLabel(app.packageName)
                            val avgW = BatteryMathEngine.computeAveragePowerWatts(app.attributedEnergyJ, app.onBatteryForegroundMs)
                            val avgMa = BatteryMathEngine.computeAverageCurrentMa(app.attributedMah, app.onBatteryForegroundMs)
                            val relFrac = ((app.attributedMah ?: 0.0) / maxMah).toFloat().coerceIn(0f, 1f)
                            TelemetryCard(
                                onClick = { onOpenAppDetail(app.packageName) },
                                contentPadding = PaddingValues(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    AppIconBadge(viewModel.getAppIcon(app.packageName), label)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            Text(TimeAndFormatUtils.formatMah(app.attributedMah), style = MonoValueSmall.copy(fontWeight = FontWeight.Bold), color = tc.amber)
                                        }
                                        Spacer(Modifier.height(5.dp))
                                        if (relFrac > 0f) {
                                            BatteryProgressBar(fraction = relFrac, accent = tc.amber, heightDp = 4)
                                            Spacer(Modifier.height(5.dp))
                                        }
                                        Text(
                                            text = "${TimeAndFormatUtils.formatEnergyJ(app.attributedEnergyJ)} • ${TimeAndFormatUtils.formatPowerW(avgW)} • ${TimeAndFormatUtils.formatCurrentMa(avgMa)} • On-bat ${TimeAndFormatUtils.formatDurationSeconds(app.onBatteryForegroundMs)}",
                                            style = MonoValueSmall.copy(fontSize = 11.sp),
                                            color = tc.textMuted,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val trueApp = syncedRangeTrueBattery.appsByPackage[app.packageName]?.takeIf { it.totalMah > 0.05 }
                                        if (trueApp != null) {
                                            Spacer(Modifier.height(3.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = "True: ${TimeAndFormatUtils.formatMah(trueApp.totalMah)} (FG ${String.format(Locale.US, "%.1f", trueApp.foregroundMah)} / BG ${String.format(Locale.US, "%.1f", trueApp.backgroundMah)})",
                                                    style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                                    color = tc.trueBattery,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                QualityTag(
                                                    text = trueApp.classification,
                                                    accent = classificationAccent(trueApp.classification)
                                                )
                                            }
                                        }
                                    }
                                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = tc.textMuted, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                else -> {
                    trueBatteryTabItems(
                        collectionState = trueBatCollection,
                        bundle = trueBatBundle,
                        trends = trueBatTrends,
                        selectedPreset = trueBatPreset,
                        customStart = trueBatCustomStart,
                        customEnd = trueBatCustomEnd,
                        viewMode = trueBatViewMode,
                        sortOption = trueBatSort,
                        includeSystem = trueBatIncludeSys,
                        searchQuery = trueBatSearch,
                        trendGranularity = trueBatTrendGran,
                        onSelectPreset = viewModel::selectTrueBatteryPreset,
                        onApplyCustomRange = viewModel::applyTrueBatteryCustomRange,
                        onSelectViewMode = viewModel::selectTrueBatteryViewMode,
                        onSelectSort = viewModel::selectTrueBatterySort,
                        onToggleIncludeSystem = viewModel::setTrueBatteryIncludeSystem,
                        onSearchChange = viewModel::setTrueBatterySearchQuery,
                        onSelectTrendGranularity = viewModel::selectTrueBatteryTrendGranularity,
                        onRequestShizuku = viewModel::requestShizukuPermission,
                        onRefreshNow = viewModel::refreshTrueBatteryStatsNow,
                        onOpenAuthGuide = { showTrueBatteryAuthDialog = true },
                        onOpenAppDetail = onOpenAppDetail,
                        getAppIcon = viewModel::getAppIcon,
                        trueBatteryEnabled = settings.trueBatteryEnabled,
                        calibrationEpochMs = settings.trueBatteryCalibrationEpochMs,
                        onToggleTrueBattery = viewModel::setTrueBatteryEnabled,
                        onCalibrateFreshStart = viewModel::calibrateTrueBatteryFreshStart
                    )
                }
            }
        }
    }

    if (showDesignCapDialog) {
        var input by remember { mutableStateOf(settings.designCapacityMah.toInt().toString()) }
        AlertDialog(
            onDismissRequest = { showDesignCapDialog = false },
            title = { Text("Manufacturer Design Capacity") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Design Capacity (mAh)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("design_capacity_input")
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        input.toDoubleOrNull()?.takeIf { it in 500.0..30000.0 }?.let { v ->
                            viewModel.updateSettings { it.copy(designCapacityMah = v) }
                        }
                        showDesignCapDialog = false
                    },
                    modifier = Modifier.testTag("save_design_capacity_button")
                ) { Text("Save", color = tc.cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showDesignCapDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showTrueBatteryAuthDialog) {
        TrueBatteryAuthorizationDialog(
            collectionState = trueBatCollection,
            onDismiss = { showTrueBatteryAuthDialog = false },
            onRequestShizuku = viewModel::requestShizukuPermission,
            onRefreshNow = viewModel::refreshTrueBatteryStatsNow
        )
    }
}

@Composable
private fun CapacityEstimateCard(
    title: String,
    summary: CapacityEstimateSummary,
    accent: Color
) {
    val tc = LocalTelemetryColors.current
    val healthFrac = ((summary.healthPercent ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
    TelemetryCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            QualityTag(summary.quality, accent)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MetricTile(
                label = "Est. Capacity",
                value = summary.estimatedCapacityMah?.let { "%.0f mAh".format(it) } ?: "Unavailable",
                icon = Icons.Filled.BatteryStd,
                accent = accent,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Battery Health",
                value = summary.healthPercent?.let { "%.1f%%".format(it) } ?: "Unavailable",
                icon = Icons.Filled.Favorite,
                accent = accent,
                modifier = Modifier.weight(1f)
            )
        }
        if (summary.healthPercent != null) {
            Spacer(Modifier.height(10.dp))
            BatteryProgressBar(fraction = healthFrac, accent = accent, heightDp = 6)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "${summary.periodLabel} • ${summary.acceptedSessions} accepted session(s) • ${summary.confidenceStatus}",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }
}
