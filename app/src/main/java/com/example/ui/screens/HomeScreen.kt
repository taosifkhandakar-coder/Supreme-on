package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DeviceThermostat
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.ElectricMeter
import androidx.compose.material.icons.filled.ElectricalServices
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.SessionTypes
import com.example.domain.BatteryMathEngine
import com.example.domain.TimeAndFormatUtils
import com.example.monitoring.SubsystemStatus
import com.example.ui.components.AppIconBadge
import com.example.ui.components.BatteryProgressBar
import com.example.ui.components.BatteryRadialGauge
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GlobalLegendInfoButton
import com.example.ui.components.GuruHeroCard
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.GuruKvRow
import com.example.ui.components.InsightFactTile
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.domain.ScreenTimeDisplayMode
import com.example.ui.components.CompleteModeRecoveredHintBanner
import com.example.ui.components.EstimatedExplanationDialog
import com.example.ui.components.EstimatedTag
import com.example.ui.components.EstimationStatusLine
import com.example.ui.components.FullModeProvenanceIndicator
import com.example.ui.components.MeasuredOnlyTag
import com.example.ui.components.ProvenanceStackedBar
import com.example.ui.components.QualityTag
import com.example.ui.components.RecoveredScreenTimeHelpDialog
import com.example.ui.components.ScreenTimeModeSegmentedSwitch
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.CategoryId
import com.example.ui.theme.CategoryRegistry
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.SupremeViewModel

@Composable
fun HomeScreen(
    viewModel: SupremeViewModel,
    onOpenUsageTab: () -> Unit,
    onOpenAppDetail: (String) -> Unit,
    onOpenPermissionWizard: () -> Unit,
    onOpenRecoverSettings: () -> Unit = {},
    contentPadding: PaddingValues
) {
    val tc = LocalTelemetryColors.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val battery by viewModel.liveBattery.collectAsStateWithLifecycle()
    val foreground by viewModel.liveForeground.collectAsStateWithLifecycle()
    val network by viewModel.liveNetwork.collectAsStateWithLifecycle()
    val health by viewModel.monitoringHealth.collectAsStateWithLifecycle()
    val todayAgg by viewModel.todayAggregate.collectAsStateWithLifecycle()
    val todayMeasuredAgg by viewModel.todayMeasuredAggregate.collectAsStateWithLifecycle()
    val recent30 by viewModel.last30DaysAggregates.collectAsStateWithLifecycle()
    val topApps by viewModel.todayTopApps.collectAsStateWithLifecycle()
    val insights by viewModel.insights.collectAsStateWithLifecycle()
    val todayScreenOnLiveMs by viewModel.todayScreenOnLiveMs.collectAsStateWithLifecycle()
    val todayCounters by viewModel.todayCounters.collectAsStateWithLifecycle()
    val allAppAvgPowerW by viewModel.todayAllAppAvgPowerW.collectAsStateWithLifecycle()
    val lastUiRefreshMs by viewModel.lastUiRefreshMs.collectAsStateWithLifecycle()
    val recentSessions by viewModel.recentBatterySessions.collectAsStateWithLifecycle()
    val usbEvents by viewModel.usbConnectionEvents.collectAsStateWithLifecycle()
    val statSot by viewModel.statisticalScreenOnEstimate.collectAsStateWithLifecycle()
    val batteryHealth by viewModel.batteryHealthOverview.collectAsStateWithLifecycle()
    val screenTimeMode by viewModel.screenTimeDisplayMode.collectAsStateWithLifecycle()
    val recoveryOverview by viewModel.recoveryOverview.collectAsStateWithLifecycle()
    val recoveredDailyByDate by viewModel.recoveredDailyByDate.collectAsStateWithLifecycle()
    val estimationStatus by viewModel.estimationStatus.collectAsStateWithLifecycle()
    val estimationRunning by viewModel.estimationRunning.collectAsStateWithLifecycle()
    val allAppDailyRecords by viewModel.allAppDailyRecords.collectAsStateWithLifecycle()

    var showRecoveryHelp by remember { mutableStateOf(false) }
    var showEstimatedDialog by remember { mutableStateOf(false) }

    val effectiveCapacityMah = (batteryHealth.combined100.estimatedCapacityMah ?: settings.designCapacityMah)
        .takeIf { it > 0.0 }
    val todayStr = TimeAndFormatUtils.todayLocalDate()
    val todayRecoveredScreenOnMs = recoveredDailyByDate[todayStr]?.screenOnMs ?: 0L
    val missingCorePerms = !health.permissions.accessibilityEnabled || !health.permissions.usageAccessGranted
    val measuredDbMs = todayMeasuredAgg?.screenOnMs ?: 0L
    val measuredScreenOnMs = maxOf(
        measuredDbMs,
        todayScreenOnLiveMs,
        todayCounters.screenOnMs
    )
    val liveDeltaMs = (measuredScreenOnMs - measuredDbMs).coerceAtLeast(0L)
    val displayScreenOnMs = if (screenTimeMode == ScreenTimeDisplayMode.FULL) {
        val dayCap = com.example.domain.ScreenTimeReconciler.dayLengthMs(todayStr)
        val aggSnapshot = todayAgg
        if (aggSnapshot != null) {
            maxOf(measuredScreenOnMs, aggSnapshot.screenOnMs + liveDeltaMs).coerceAtMost(dayCap)
        } else {
            (measuredScreenOnMs + todayRecoveredScreenOnMs).coerceAtMost(dayCap)
        }
    } else {
        measuredScreenOnMs
    }
    val displayRecoveredScreenOnMs = if (screenTimeMode == ScreenTimeDisplayMode.FULL) {
        (displayScreenOnMs - measuredScreenOnMs).coerceAtLeast(0L)
    } else {
        0L
    }
    val liveAppAttributedMah: Double? = when {
        todayCounters.totalAppAttributedMah > 0.0 ->
            maxOf(todayAgg?.appAttributedMah ?: 0.0, todayCounters.totalAppAttributedMah)
        todayAgg?.appAttributedMah != null || foreground.activeSessionMah > 0.0 ->
            (todayAgg?.appAttributedMah ?: 0.0) + foreground.activeSessionMah
        else -> null
    }
    val activeDischargeMah: Double? = if (!battery.isCharging) battery.activeSessionDeltaMah?.takeIf { it > 0.0 } else null
    val liveWholeDischargeMah: Double? = listOfNotNull(
        todayAgg?.wholeDeviceDischargeMah,
        todayCounters.totalDischargeMah,
        liveAppAttributedMah,
        activeDischargeMah
    ).maxOrNull()
    val liveTotalEnergyJ: Double? = listOfNotNull(
        if (todayAgg?.totalEnergyJ != null || foreground.activeSessionEnergyJ > 0.0 || todayCounters.totalDischargeEnergyJ > 0.0) {
            maxOf((todayAgg?.totalEnergyJ ?: 0.0) + foreground.activeSessionEnergyJ, todayCounters.totalDischargeEnergyJ)
        } else null,
        if (!battery.isCharging) battery.activeSessionEnergyJ?.takeIf { it > 0.0 } else null
    ).maxOrNull()
    val liveChargingCountToday = maxOf(
        todayAgg?.chargingSessionsCount ?: 0,
        recentSessions.count { it.sessionType == SessionTypes.CHARGING && it.localDate == todayStr }
    )
    val liveUsbCountToday = maxOf(
        todayAgg?.usbConnectionsCount ?: 0,
        usbEvents.count { it.localDate == todayStr }
    )
    val mergedTopApps = run {
        val activePkg = foreground.packageName
        if (activePkg == null || foreground.activeSessionElapsedMs <= 0L) {
            topApps
        } else {
            val existing = topApps.find { it.packageName == activePkg }
            if (existing != null) {
                topApps.map { row ->
                    if (row.packageName == activePkg) {
                        row.copy(
                            totalForegroundMs = row.totalForegroundMs + foreground.activeSessionElapsedMs,
                            attributedMah = if (row.attributedMah != null || foreground.activeSessionMah > 0.0) {
                                (row.attributedMah ?: 0.0) + foreground.activeSessionMah
                            } else null,
                            attributedEnergyJ = if (row.attributedEnergyJ != null || foreground.activeSessionEnergyJ > 0.0) {
                                (row.attributedEnergyJ ?: 0.0) + foreground.activeSessionEnergyJ
                            } else null
                        )
                    } else row
                }.sortedByDescending { it.totalForegroundMs }
            } else {
                (topApps + com.example.data.db.AppUsageSummaryRow(
                    packageName = activePkg,
                    appName = foreground.appName ?: viewModel.getAppLabel(activePkg),
                    isSystemApp = false,
                    totalForegroundMs = foreground.activeSessionElapsedMs,
                    onBatteryForegroundMs = if (!battery.isCharging) foreground.activeSessionElapsedMs else 0L,
                    chargingForegroundMs = if (battery.isCharging) foreground.activeSessionElapsedMs else 0L,
                    sessionCount = 1,
                    launchCount = 1,
                    attributedMah = foreground.activeSessionMah.takeIf { it > 0.0 },
                    attributedEnergyJ = foreground.activeSessionEnergyJ.takeIf { it > 0.0 },
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null
                )).sortedByDescending { it.totalForegroundMs }
            }
        }
    }
    val hiddenSysMsByDate = remember(allAppDailyRecords, settings.hideSystemAppsScreenTime) {
        com.example.domain.SystemAppScreenTimeFilter.hiddenSystemMsByDate(
            allAppDailyRecords,
            settings.hideSystemAppsScreenTime
        )
    }
    val todayHiddenSysMs = remember(mergedTopApps, settings.hideSystemAppsScreenTime) {
        com.example.domain.SystemAppScreenTimeFilter.sumHiddenSystemMs(
            mergedTopApps,
            settings.hideSystemAppsScreenTime
        )
    }
    val shownScreenOnMs = com.example.domain.SystemAppScreenTimeFilter.subtractHiddenDuration(
        displayScreenOnMs,
        todayHiddenSysMs
    )
    val shownMeasuredScreenOnMs = com.example.domain.SystemAppScreenTimeFilter.subtractHiddenDuration(
        measuredScreenOnMs,
        todayHiddenSysMs
    )
    val shownRecoveredScreenOnMs = if (screenTimeMode == ScreenTimeDisplayMode.FULL) {
        (shownScreenOnMs - shownMeasuredScreenOnMs).coerceAtLeast(0L)
    } else 0L
    val shownTopApps = remember(mergedTopApps, settings.hideSystemAppsScreenTime) {
        mergedTopApps.filter {
            !com.example.domain.SystemAppScreenTimeFilter.shouldHideFromScreenTime(
                it.packageName,
                it.isSystemApp,
                settings.hideSystemAppsScreenTime
            )
        }
    }
    val dailyAvgSotMs = recent30
        .filter { it.localDate != todayStr && (it.screenOnMs > 0L || it.combinedAppForegroundMs > 0L) }
        .map { d ->
            val rawMs = maxOf(d.screenOnMs, d.combinedAppForegroundMs)
            com.example.domain.SystemAppScreenTimeFilter.subtractHiddenDuration(
                rawMs,
                hiddenSysMsByDate[d.localDate] ?: 0L
            )
        }
        .let { past ->
            val withToday = if (shownScreenOnMs > 0L) past + shownScreenOnMs else past
            if (withToday.isEmpty()) shownScreenOnMs else withToday.average().toLong()
        }
    val todayTotalNetBytes: Long? = run {
        val w = if (network.todayWifiRxBytes != null || network.todayWifiTxBytes != null) {
            (network.todayWifiRxBytes ?: 0L) + (network.todayWifiTxBytes ?: 0L)
        } else if (todayAgg?.wifiRxBytes != null || todayAgg?.wifiTxBytes != null) {
            (todayAgg?.wifiRxBytes ?: 0L) + (todayAgg?.wifiTxBytes ?: 0L)
        } else null
        val m = if (network.todayMobileRxBytes != null || network.todayMobileTxBytes != null) {
            (network.todayMobileRxBytes ?: 0L) + (network.todayMobileTxBytes ?: 0L)
        } else if (todayAgg?.mobileRxBytes != null || todayAgg?.mobileTxBytes != null) {
            (todayAgg?.mobileRxBytes ?: 0L) + (todayAgg?.mobileTxBytes ?: 0L)
        } else null
        when {
            w == null && m == null -> null
            else -> (w ?: 0L) + (m ?: 0L)
        }
    }

    // Runtime predictions (based strictly on real measurements)
    val predScreenOnMs = BatteryMathEngine.estimateRemainingRuntimeMs(
        battery.remainingChargeMah, battery.voltageV, allAppAvgPowerW
    )
    val predCurrentAppMs = BatteryMathEngine.estimateRemainingRuntimeMs(
        battery.remainingChargeMah, battery.voltageV, foreground.currentAppTodayAvgPowerW
    )
    val predSessionMs = BatteryMathEngine.estimateRemainingRuntimeMs(
        battery.remainingChargeMah, battery.voltageV, battery.activeSessionAvgPowerW
    )

    val heroAccent = if (battery.isCharging) tc.emerald else tc.cyan
    val tempAccent = when {
        (battery.temperatureC ?: 0.0) >= 40.0 -> tc.coral
        (battery.temperatureC ?: 0.0) >= 35.0 -> tc.amber
        else -> tc.emerald
    }

    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("home_screen_list"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Brand Header (Battery Guru style clean header with live status pill)
        item {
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
                        icon = Icons.Filled.BatteryChargingFull,
                        tint = heroAccent,
                        size = 38.dp,
                        iconSize = 20.dp
                    )
                    Column {
                        Text(
                            text = "SUPREME ON",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (settings.autoUiRefreshEnabled) {
                                "Live Telemetry • ${TimeAndFormatUtils.formatClockTime(lastUiRefreshMs)}"
                            } else {
                                "Manual Snapshot • ${TimeAndFormatUtils.formatClockTime(lastUiRefreshMs)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                }
                val badgeColor = if (health.serviceRunning) {
                    if (settings.autoUiRefreshEnabled) tc.emerald else tc.amber
                } else tc.amber
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(badgeColor.copy(alpha = 0.14f))
                            .border(0.8.dp, badgeColor.copy(alpha = 0.4f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(badgeColor))
                        Text(
                            text = if (health.serviceRunning) {
                                if (settings.autoUiRefreshEnabled) "LIVE AUTO" else "PAUSED UI"
                            } else "IDLE",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = badgeColor
                        )
                    }
                    GlobalLegendInfoButton()
                }
            }
        }

        // One-tap Complete | Full segmented switch directly under the Home header
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ScreenTimeModeSegmentedSwitch(
                    mode = screenTimeMode,
                    onSelect = viewModel::setScreenTimeDisplayMode,
                    onOpenHelp = { showRecoveryHelp = true }
                )
                if (screenTimeMode == ScreenTimeDisplayMode.FULL) {
                    EstimationStatusLine(
                        hasRecoveredData = recoveryOverview.hasAnyRecoveredData,
                        lastRunAtMs = estimationStatus?.lastRunAtMs ?: 0L,
                        appsProfiled = estimationStatus?.appsProfiled ?: 0,
                        confidenceLabel = estimationStatus?.confidenceLabel ?: "Low",
                        isRunning = estimationRunning,
                        onRecoverClick = onOpenRecoverSettings,
                        onInfoClick = { showEstimatedDialog = true }
                    )
                } else if (recoveryOverview.hasAnyRecoveredData || recoveryOverview.conflictDaysCount > 0) {
                    CompleteModeRecoveredHintBanner(
                        recoveredMs = recoveryOverview.totalRecoveredDeviceScreenOnMs
                            .takeIf { it > 0L } ?: recoveryOverview.totalRecoveredAppMs,
                        onSwitchToFull = { viewModel.setScreenTimeDisplayMode(ScreenTimeDisplayMode.FULL) }
                    )
                }
            }
        }

        // Permission Setup Callout if core permissions missing
        if (missingCorePerms) {
            item {
                TelemetryCard(
                    onClick = onOpenPermissionWizard,
                    borderColor = tc.amber.copy(alpha = 0.45f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GuruIconCircle(Icons.Filled.Security, tc.amber, size = 38.dp, iconSize = 20.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Complete Permission Setup",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Grant Accessibility & Usage Access for real-time foreground app & network attribution.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                        }
                        Button(
                            onClick = onOpenPermissionWizard,
                            colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("home_open_wizard_button")
                        ) {
                            Text("Setup", color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        }

        // 3.1 Live Battery Hero Card (Battery Guru Signature Card)
        item {
            val isSessionCharging = battery.isCharging || battery.activeSessionType == SessionTypes.CHARGING
            val sessionMahText = battery.activeSessionDeltaMah?.let { mah ->
                "${if (isSessionCharging) "+" else "-"}${TimeAndFormatUtils.formatMah(mah)}"
            } ?: "Unavailable"

            GuruHeroCard(accent = heroAccent) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ongoing Monitor", style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (battery.lastMeasurementEpochMs > 0L) {
                                "Measured ${TimeAndFormatUtils.formatClockTime(battery.lastMeasurementEpochMs)} • ${battery.powerSource}"
                            } else "Reading hardware telemetry…",
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                    QualityTag(
                        text = battery.activeSessionType,
                        accent = heroAccent
                    )
                }

                Spacer(Modifier.height(14.dp))

                val screenOnRateMahPerHr = battery.activeSessionScreenOnRateMahPerHr
                    ?: BatteryMathEngine.computeAverageCurrentMa(
                        battery.activeSessionScreenOnMah,
                        battery.activeSessionScreenOnMs
                    )
                val screenOffRateMahPerHr = battery.activeSessionScreenOffRateMahPerHr
                    ?: BatteryMathEngine.computeAverageCurrentMa(
                        battery.activeSessionScreenOffMah,
                        battery.activeSessionScreenOffMs
                    )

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
                        gaugeSize = 140.dp
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        GuruKvRow(
                            "Remaining",
                            battery.remainingChargeMah?.let { "%.0f mAh".format(it) } ?: "Unavailable",
                            labelMaxLines = 1
                        )
                        GuruKvRow(
                            label = if (isSessionCharging) "Charged" else "Discharged",
                            value = sessionMahText,
                            valueColor = if (battery.activeSessionDeltaMah != null) {
                                if (isSessionCharging) tc.emerald else tc.coral
                            } else tc.textMuted,
                            labelMaxLines = 1,
                            modifier = Modifier.testTag("home_live_session_delta_mah")
                        )
                        GuruKvRow(
                            "Session",
                            TimeAndFormatUtils.formatDurationSeconds(battery.activeSessionDurationMs),
                            labelMaxLines = 1
                        )
                        GuruKvRow(
                            "Cycles",
                            battery.cycleCount?.toString() ?: "Unavailable",
                            labelMaxLines = 1
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(tc.cardElevated.copy(alpha = 0.75f))
                        .border(0.8.dp, tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Drain Rates",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.textMuted
                        )
                        MeasuredOnlyTag()
                    }
                    GuruKvRow(
                        label = "Screen-On Rate",
                        value = TimeAndFormatUtils.formatMahWithBatteryPct(
                            mah = screenOnRateMahPerHr,
                            capacityMah = effectiveCapacityMah
                        ),
                        valueColor = if (screenOnRateMahPerHr != null) heroAccent else tc.textMuted,
                        labelMaxLines = 1,
                        modifier = Modifier.testTag("home_live_screen_on_rate")
                    )
                    HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
                    GuruKvRow(
                        label = "Screen-Off Rate",
                        value = TimeAndFormatUtils.formatMahWithBatteryPct(
                            mah = screenOffRateMahPerHr,
                            capacityMah = effectiveCapacityMah
                        ),
                        valueColor = if (screenOffRateMahPerHr != null) tc.amber else tc.textMuted,
                        labelMaxLines = 1,
                        modifier = Modifier.testTag("home_live_screen_off_rate")
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Crisp 3-chip electrical telemetry strip (Battery Guru signature bottom strip)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeroMiniPill(
                        label = "Current",
                        value = battery.currentMa?.let { TimeAndFormatUtils.formatCurrentMa(it) } ?: "--",
                        accent = tc.current,
                        icon = Icons.Filled.ElectricMeter,
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniPill(
                        label = "Voltage",
                        value = battery.voltageV?.let { "%.3f V".format(it) } ?: "--",
                        accent = tc.voltage,
                        icon = Icons.Filled.ElectricalServices,
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniPill(
                        label = "Temp",
                        value = battery.temperatureC?.let { "%.1f °C".format(it) } ?: "--",
                        accent = tempAccent,
                        icon = Icons.Filled.DeviceThermostat,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 3.2 Today's Activity Overview (Single-line horizontal cards)
        item {
            SectionHeader(
                title = "Today's Activity",
                subtitle = "Strict local-day boundaries • second-level precision"
            )
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val avgVis = CategoryRegistry.get(CategoryId.AVERAGE)
                val netCatId = when {
                    network.connectionType == "Wi-Fi" -> CategoryId.WIFI
                    network.connectionType.contains("Mobile", ignoreCase = true) ||
                        network.connectionType.contains("Cellular", ignoreCase = true) -> CategoryId.MOBILE
                    else -> CategoryId.NETWORK_TOTAL
                }
                val netVis = CategoryRegistry.get(netCatId)
                HorizontalActivityRowCard(
                    label = "Screen-On Time",
                    value = TimeAndFormatUtils.formatDurationSeconds(shownScreenOnMs),
                    icon = Icons.Filled.Schedule,
                    accent = if (screenTimeMode == ScreenTimeDisplayMode.FULL && shownRecoveredScreenOnMs > 0L) tc.amber else tc.cyan,
                    badge = when {
                        screenTimeMode == ScreenTimeDisplayMode.FULL && shownRecoveredScreenOnMs > 0L -> "Full"
                        else -> "Measured"
                    },
                    modifier = Modifier.testTag("home_activity_sot")
                )
                if (screenTimeMode == ScreenTimeDisplayMode.FULL && shownRecoveredScreenOnMs > 0L) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        ProvenanceStackedBar(
                            measuredMs = shownMeasuredScreenOnMs,
                            recoveredMs = shownRecoveredScreenOnMs,
                            mode = screenTimeMode,
                            maxMs = shownScreenOnMs.coerceAtLeast(1L),
                            heightDp = 7
                        )
                        Text(
                            text = "Measured ${TimeAndFormatUtils.formatDurationSeconds(shownMeasuredScreenOnMs)} + Recovered ${TimeAndFormatUtils.formatDurationSeconds(shownRecoveredScreenOnMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.textMuted
                        )
                    }
                }
                HorizontalActivityRowCard(
                    label = "Daily Avg SOT",
                    value = TimeAndFormatUtils.formatDurationSeconds(dailyAvgSotMs),
                    icon = avgVis.icon,
                    accent = avgVis.color(tc),
                    modifier = Modifier.testTag("home_activity_avg_sot")
                )
                val showEstBadgeToday = screenTimeMode == ScreenTimeDisplayMode.FULL && displayRecoveredScreenOnMs > 0L
                HorizontalActivityRowCard(
                    label = "Whole Discharge",
                    value = TimeAndFormatUtils.formatMah(liveWholeDischargeMah),
                    icon = Icons.Filled.BatteryAlert,
                    accent = if (showEstBadgeToday) tc.amber else tc.coral,
                    badge = if (showEstBadgeToday) "est." else "Device-level",
                    modifier = Modifier.testTag("home_activity_discharge")
                )
                HorizontalActivityRowCard(
                    label = "Total Energy",
                    value = TimeAndFormatUtils.formatEnergyJ(liveTotalEnergyJ),
                    icon = Icons.Filled.ElectricBolt,
                    accent = tc.amber,
                    badge = if (showEstBadgeToday) "est." else null,
                    modifier = Modifier.testTag("home_activity_energy")
                )
                HorizontalActivityRowCard(
                    label = "Network Today",
                    value = TimeAndFormatUtils.formatBytes(todayTotalNetBytes),
                    icon = netVis.icon,
                    accent = netVis.color(tc),
                    badge = if (showEstBadgeToday) "${network.connectionType} · rec." else network.connectionType,
                    modifier = Modifier.testTag("home_activity_network")
                )
                HorizontalActivityRowCard(
                    label = "Charge / USB",
                    value = "$liveChargingCountToday chg • $liveUsbCountToday USB",
                    icon = Icons.Filled.Usb,
                    accent = tc.usb,
                    modifier = Modifier.testTag("home_activity_charge_usb")
                )
            }
        }

        // 3.3 Top Applications Today
        item {
            SectionHeader(
                title = "Top Applications Today",
                subtitle = "Single-app foreground focus attribution",
                actionLabel = "View All",
                onAction = onOpenUsageTab
            )
            Spacer(Modifier.height(10.dp))
            TelemetryCard(contentPadding = PaddingValues(14.dp)) {
                if (shownTopApps.isEmpty()) {
                    EmptyTelemetryState(
                        icon = Icons.Filled.Apps,
                        title = "No App Sessions Recorded Today Yet",
                        subtitle = "Enable Accessibility tracking and use apps normally — Supreme ON only tracks from install time forward."
                    )
                } else {
                    val totalFg = shownTopApps.sumOf { it.totalForegroundMs }.coerceAtLeast(1L)
                    shownTopApps.take(5).forEachIndexed { idx, app ->
                        val label = app.appName ?: viewModel.getAppLabel(app.packageName)
                        val share = (app.totalForegroundMs.toFloat() / totalFg.toFloat()).coerceIn(0f, 1f)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenAppDetail(app.packageName) }
                                .padding(vertical = 8.dp, horizontal = 2.dp)
                                .testTag("home_top_app_$idx"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AppIconBadge(drawable = viewModel.getAppIcon(app.packageName), appName = label)
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = TimeAndFormatUtils.formatDurationSeconds(app.totalForegroundMs),
                                        style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                                        color = tc.cyan
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                BatteryProgressBar(fraction = share, accent = tc.cyan, heightDp = 5)
                                Spacer(Modifier.height(5.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${TimeAndFormatUtils.formatMah(app.attributedMah)} • ${TimeAndFormatUtils.formatEnergyJ(app.attributedEnergyJ)}",
                                        style = MonoValueSmall.copy(fontSize = 11.sp),
                                        color = tc.textMuted
                                    )
                                    Text(
                                        text = "${(share * 100).toInt()}%",
                                        style = MonoValueSmall.copy(fontSize = 11.sp),
                                        color = tc.textMuted
                                    )
                                }
                            }
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = tc.textMuted, modifier = Modifier.size(18.dp))
                        }
                        if (idx < minOf(4, shownTopApps.lastIndex)) {
                            HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
                        }
                    }
                }
            }
        }

        // 3.4 Intelligent Runtime Predictions
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    title = "Runtime Predictions",
                    subtitle = "Statistical screen-on power model • ${statSot.basisLabel}",
                    modifier = Modifier.weight(1f)
                )
                MeasuredOnlyTag()
            }
            Spacer(Modifier.height(10.dp))
            TelemetryCard {
                val bestRemainingSotMs = statSot.remainingScreenOnMs ?: predScreenOnMs
                val sotBasisDetail = buildString {
                    if (statSot.statisticalScreenOnPowerW != null) {
                        append("${"%.2f".format(statSot.statisticalScreenOnPowerW)} W avg • ${statSot.confidenceLabel}")
                    } else if (predScreenOnMs != null) {
                        append("Today's measured app power")
                    } else {
                        append("Awaiting valid discharge & charge-counter data")
                    }
                }
                PredictionRow(
                    label = "Remaining Screen-On Time",
                    durationMs = bestRemainingSotMs,
                    subtitle = sotBasisDetail,
                    icon = Icons.Filled.Schedule,
                    accentColor = tc.cyan
                )
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 8.dp))
                val capBasisMah = statSot.capacityBasisMah
                val fullCapNote = if (statSot.fullChargeScreenOnMs != null && capBasisMah != null) {
                    val capTag = if (statSot.usesEstimatedCapacity) "est." else "design"
                    "${capBasisMah.toInt()} mAh ($capTag) • ${statSot.confidenceLabel}"
                } else {
                    "Requires measured screen-on power history"
                }
                PredictionRow(
                    label = "Screen-On Time at 100% Charge",
                    durationMs = statSot.fullChargeScreenOnMs,
                    subtitle = fullCapNote,
                    icon = Icons.Filled.BatteryChargingFull,
                    accentColor = tc.emerald
                )
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 8.dp))
                PredictionRow(
                    label = "Current App (${foreground.appName ?: "Idle"})",
                    durationMs = predCurrentAppMs,
                    icon = Icons.Filled.Apps,
                    accentColor = tc.appForeground
                )
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f), modifier = Modifier.padding(vertical = 8.dp))
                PredictionRow(
                    label = "Current Discharge Session",
                    durationMs = predSessionMs,
                    icon = Icons.Filled.BatteryAlert,
                    accentColor = tc.coral
                )
            }
        }

        // Intelligent Insights (value-first highlighted cards for instant scanning)
        if (insights.isNotEmpty()) {
            item {
                SectionHeader(title = "Automatic Insights", subtitle = "Key metrics highlighted from today's activity")
                Spacer(Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    insights.take(4).forEachIndexed { idx, ins ->
                        InsightFactTile(
                            insight = ins,
                            isLeadHighlight = idx == 0,
                            modifier = Modifier.testTag("home_insight_card_$idx")
                        )
                    }
                }
            }
        }

        // 3.5 Monitoring Status
        item {
            SectionHeader(title = "Monitoring Subsystems", subtitle = "Real-time operational status")
            Spacer(Modifier.height(10.dp))
            TelemetryCard {
                StatusMonitorRow("Foreground Attribution", health.foregroundTracking)
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
                StatusMonitorRow("Screen-Time Tracking", health.screenTimeTracking)
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
                StatusMonitorRow("Battery Telemetry", health.batteryMonitoring)
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
                StatusMonitorRow("Network Statistics", health.networkMonitoring)
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
                StatusMonitorRow("USB Peripheral Events", health.usbMonitoring)
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
                StatusMonitorRow(
                    "Background Service",
                    if (health.serviceRunning) SubsystemStatus.ACTIVE else SubsystemStatus.INACTIVE
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (health.lastCollectionEpochMs > 0L) {
                        "Last collection: ${TimeAndFormatUtils.formatDateTime(health.lastCollectionEpochMs)}"
                    } else "Waiting for first collection cycle…",
                    style = MonoValueSmall.copy(fontSize = 11.sp),
                    color = tc.textMuted
                )
            }
        }
    }

    if (showRecoveryHelp) {
        RecoveredScreenTimeHelpDialog(onDismiss = { showRecoveryHelp = false })
    }

    if (showEstimatedDialog) {
        EstimatedExplanationDialog(
            confidenceLabel = estimationStatus?.confidenceLabel,
            onDismiss = { showEstimatedDialog = false }
        )
    }
}

@Composable
private fun HeroMiniPill(
    label: String,
    value: String,
    accent: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tc.cardElevated)
            .border(0.8.dp, tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(13.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = tc.textMuted)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            style = MonoValueSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PredictionRow(
    label: String,
    durationMs: Long?,
    subtitle: String? = null,
    icon: ImageVector = Icons.Filled.Timelapse,
    accentColor: Color? = null
) {
    val tc = LocalTelemetryColors.current
    val resolvedAccent = accentColor ?: tc.cyan
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GuruIconCircle(icon = icon, tint = resolvedAccent, size = 30.dp, iconSize = 15.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle ?: if (durationMs != null) "Estimated from measured energy & power" else "Awaiting valid discharge & charge-counter data",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
        }
        Text(
            text = durationMs?.let { TimeAndFormatUtils.formatDurationSeconds(it) } ?: "Unavailable",
            style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
            color = if (durationMs != null) resolvedAccent else tc.textMuted
        )
    }
}

@Composable
private fun HorizontalActivityRowCard(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    badge: String? = null,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
        borderColor = accent.copy(alpha = 0.24f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GuruIconCircle(icon = icon, tint = accent, size = 32.dp, iconSize = 16.dp)
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (badge != null) {
                QualityTag(text = badge, accent = accent)
            }
            Text(
                text = value,
                style = MonoValueSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StatusMonitorRow(name: String, status: SubsystemStatus) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, style = MaterialTheme.typography.bodyMedium)
        StatusPill(status)
    }
}
