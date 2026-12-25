package com.example.ui.screens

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timelapse
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.data.db.AppUsageSummaryRow
import com.example.domain.AppResourceMeasurement
import com.example.domain.BatteryMathEngine
import com.example.domain.InsightsEngine
import com.example.domain.ResourceRankingEngine
import com.example.domain.ResourceRankingUiState
import com.example.domain.ResourceScoringCoefficients
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.domain.UsageMetricFilter
import androidx.compose.material.icons.filled.Speed
import com.example.ui.components.AppIconBadge
import com.example.ui.components.BatteryProgressBar
import com.example.ui.components.DateRangeFilterBar
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GuruSegmentedBar
import com.example.ui.components.LegendDot
import com.example.data.db.MeasurementQuality
import com.example.domain.EffectiveAppUsageSummary
import com.example.domain.ScreenTimeDisplayMode
import com.example.ui.components.CompleteModeRecoveredHintBanner
import com.example.ui.components.FullModeProvenanceIndicator
import com.example.ui.components.ProvenanceRatioBar
import com.example.ui.components.ProvenanceStackedBar
import com.example.ui.components.QualityTag
import com.example.ui.components.RankedAppLeaderboardCard
import com.example.ui.components.RecoveredScreenTimeHelpDialog
import com.example.ui.components.RegisterLegendContext
import com.example.ui.components.ResourceChampionsAndAchievementsCard
import com.example.ui.components.ResourceRankingDisabledCard
import com.example.ui.components.ResourceRankingFilterAndControlsCard
import com.example.ui.components.ResourceRankingProfilesAndFormulaCard
import com.example.ui.components.ResourceRankingToggleCard
import com.example.ui.components.ScreenTimeModeBottomSheet
import com.example.ui.components.ScreenTimeModeChip
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryCard
import com.example.ui.components.UsageAppLeaderboardCard
import com.example.ui.components.UsageHierarchyPipeCard
import com.example.ui.components.UsageOverviewPipeCard
import com.example.ui.components.UsagePipeCell
import com.example.ui.components.UsageStarMetric
import com.example.ui.components.UsageInsightsCategory
import com.example.ui.components.usageInsightsSectionItems
import androidx.compose.material.icons.filled.Leaderboard
import androidx.activity.compose.BackHandler
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.HierarchyLevel
import com.example.ui.viewmodel.SupremeViewModel
import com.example.ui.viewmodel.UsageSortOption
import java.util.Locale

@Composable
fun UsageScreen(
    viewModel: SupremeViewModel,
    onOpenAppDetail: (String) -> Unit,
    contentPadding: PaddingValues
) {
    val tc = LocalTelemetryColors.current
    val selectedMetric by viewModel.selectedUsageMetric.collectAsStateWithLifecycle()
    val selectedPreset by viewModel.selectedPreset.collectAsStateWithLifecycle()
    val customStart by viewModel.customStartDate.collectAsStateWithLifecycle()
    val customEnd by viewModel.customEndDate.collectAsStateWithLifecycle()
    val activeRange by viewModel.activeDateRange.collectAsStateWithLifecycle()
    val dailyRows by viewModel.rangeDailyAggregates.collectAsStateWithLifecycle()
    val appRows by viewModel.rangeAppUsage.collectAsStateWithLifecycle()
    val hierarchyLevel by viewModel.hierarchyLevel.collectAsStateWithLifecycle()
    val yearlyRows by viewModel.yearlySummaries.collectAsStateWithLifecycle()
    val selectedHourApps by viewModel.selectedHourApps.collectAsStateWithLifecycle()
    val liveForeground by viewModel.liveForeground.collectAsStateWithLifecycle()
    val liveBattery by viewModel.liveBattery.collectAsStateWithLifecycle()
    val liveNetwork by viewModel.liveNetwork.collectAsStateWithLifecycle()
    val todayScreenOnLiveMs by viewModel.todayScreenOnLiveMs.collectAsStateWithLifecycle()
    val todayCounters by viewModel.todayCounters.collectAsStateWithLifecycle()
    val batteryHealth by viewModel.batteryHealthOverview.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val effectiveCapacityMah = batteryHealth.combined100.estimatedCapacityMah ?: settings.designCapacityMah

    val metricTwentyFourHourProfile by viewModel.metricTwentyFourHourProfile.collectAsStateWithLifecycle()
    val metricHourlyTimeline by viewModel.metricHourlyTimeline.collectAsStateWithLifecycle()
    val available24hDates by viewModel.available24hDates.collectAsStateWithLifecycle()
    val selected24hDates by viewModel.selected24hDates.collectAsStateWithLifecycle()
    val selected24hAppPkg by viewModel.selected24hAppPkg.collectAsStateWithLifecycle()
    val selectable24hApps by viewModel.selectable24hApps.collectAsStateWithLifecycle()
    val selected24hAppContribution by viewModel.selected24hAppContribution.collectAsStateWithLifecycle()
    val allAppDailyRecords by viewModel.allAppDailyRecords.collectAsStateWithLifecycle()
    val allDailyScreenOnByDate by viewModel.allDailyScreenOnByDate.collectAsStateWithLifecycle()
    val deviceInsights by viewModel.insights.collectAsStateWithLifecycle()
    val rankingUiState by viewModel.resourceRankingState.collectAsStateWithLifecycle()
    val syncedRangeTrueBattery by viewModel.activeRangeTrueBatteryBundle.collectAsStateWithLifecycle()
    val screenTimeMode by viewModel.screenTimeDisplayMode.collectAsStateWithLifecycle()
    val recoveryOverview by viewModel.recoveryOverview.collectAsStateWithLifecycle()
    val recoveredHourlyApps by viewModel.recoveredAllHourlyApps.collectAsStateWithLifecycle()
    val recoveredHourlyDevice by viewModel.recoveredAllHourlyDevice.collectAsStateWithLifecycle()
    val effectiveRangeAppUsage by viewModel.effectiveRangeAppUsage.collectAsStateWithLifecycle()

    val effectiveByPkg = remember(effectiveRangeAppUsage) {
        effectiveRangeAppUsage.associateBy { it.row.packageName }
    }
    val recoveredAppRowsInRange = remember(recoveredHourlyApps, activeRange.startDate, activeRange.endDate) {
        recoveredHourlyApps
            .filter { it.localDate in activeRange.startDate..activeRange.endDate }
            .groupBy { it.packageName }
    }
    val recoveredAppMsInRange = remember(recoveredAppRowsInRange) {
        recoveredAppRowsInRange.mapValues { (_, rows) -> rows.sumOf { it.totalForegroundMs.coerceAtLeast(0L) } }
    }
    val recoveredAppSessionsInRange = remember(recoveredAppRowsInRange) {
        recoveredAppRowsInRange.mapValues { (_, rows) -> rows.sumOf { it.sessionCount.coerceAtLeast(0) } }
    }
    val recoveredRangeAppTotalMs = remember(recoveredAppMsInRange) {
        recoveredAppMsInRange.values.sum()
    }
    val recoveredRangeDeviceScreenOnMs = remember(recoveredHourlyDevice, activeRange.startDate, activeRange.endDate) {
        recoveredHourlyDevice
            .filter { it.localDate in activeRange.startDate..activeRange.endDate }
            .sumOf { it.screenOnMs.coerceAtLeast(0L) }
    }
    val recoveredMsInRange = remember(recoveredRangeDeviceScreenOnMs, recoveredRangeAppTotalMs, effectiveRangeAppUsage) {
        val effRecMs = effectiveRangeAppUsage.sumOf { it.estimatedForegroundMs.coerceAtLeast(0L) }
        maxOf(recoveredRangeDeviceScreenOnMs, recoveredRangeAppTotalMs, effRecMs)
    }
    val trueBatterySplitByPkg = remember(syncedRangeTrueBattery.rawHourlyApps) {
        val measured = mutableMapOf<String, Double>()
        val estimated = mutableMapOf<String, Double>()
        for (row in syncedRangeTrueBattery.rawHourlyApps) {
            if (row.totalMah <= 0.0) continue
            if (row.measurementClassification == MeasurementQuality.RECOVERY_ESTIMATED) {
                estimated[row.packageName] = (estimated[row.packageName] ?: 0.0) + row.totalMah
            } else {
                measured[row.packageName] = (measured[row.packageName] ?: 0.0) + row.totalMah
            }
        }
        measured to estimated
    }

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showModeSheet by remember { mutableStateOf(false) }
    var showRecoveryHelp by remember { mutableStateOf(false) }
    var includeSystemApps by rememberSaveable { mutableStateOf(!settings.hideSystemAppsScreenTime) }
    LaunchedEffect(settings.hideSystemAppsScreenTime) {
        includeSystemApps = !settings.hideSystemAppsScreenTime
    }
    var sortOptionName by rememberSaveable { mutableStateOf(UsageSortOption.FOREGROUND_TIME.name) }

    LaunchedEffect(selectedMetric, settings.resourceRankingEnabled) {
        val allowed = UsageSortOption.optionsFor(selectedMetric, settings.resourceRankingEnabled)
        val current = UsageSortOption.entries.firstOrNull { it.name == sortOptionName }
        if (current == null || current !in allowed) {
            sortOptionName = UsageSortOption.defaultFor(selectedMetric).name
        }
    }

    val sortOption = remember(sortOptionName, selectedMetric, settings.resourceRankingEnabled) {
        val allowed = UsageSortOption.optionsFor(selectedMetric, settings.resourceRankingEnabled)
        val candidate = UsageSortOption.entries.firstOrNull { it.name == sortOptionName }
        if (candidate != null && candidate in allowed) {
            candidate
        } else {
            UsageSortOption.defaultFor(selectedMetric)
        }
    }

    var selectedProfileHour by rememberSaveable { mutableStateOf<Int?>(null) }
    var showRangeDatePicker by remember { mutableStateOf(false) }
    var show24hAppPicker by remember { mutableStateOf(false) }
    var modeTab by rememberSaveable { mutableIntStateOf(0) }
    var insightsCategory by rememberSaveable { mutableStateOf(UsageInsightsCategory.PEAK_DAYS) }

    RegisterLegendContext(
        when (modeTab) {
            1 -> LegendContext.USAGE_24H_PATTERN
            2 -> LegendContext.USAGE_BY_DATE
            3 -> LegendContext.USAGE_INSIGHTS
            4 -> LegendContext.USAGE_RANKING
            else -> LegendContext.USAGE_BY_APP
        }
    )

    BackHandler(enabled = modeTab != 0) {
        modeTab = 0
    }

    val byAppListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val profile24hListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val byDateListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val insightsListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val rankingListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    val metricAccent = when (selectedMetric) {
        UsageMetricFilter.TIME -> tc.cyan
        UsageMetricFilter.BATTERY_USED -> tc.amber
        UsageMetricFilter.NETWORK_USED -> tc.networkTotal
        UsageMetricFilter.ALL -> tc.emerald
    }

    val todayStr = TimeAndFormatUtils.todayLocalDate()
    val rangeIncludesToday = todayStr >= activeRange.startDate && todayStr <= activeRange.endDate
    val todayRow = remember(dailyRows, todayStr) { dailyRows.firstOrNull { it.localDate == todayStr } }

    // Merge live foreground session into app rows
    val mergedAppRows = remember(appRows, liveForeground, liveBattery.isCharging, rangeIncludesToday) {
        val activePkg = liveForeground.packageName
        if (!rangeIncludesToday || activePkg == null || liveForeground.activeSessionElapsedMs <= 0L) {
            appRows
        } else {
            val existing = appRows.find { it.packageName == activePkg }
            if (existing != null) {
                appRows.map { row ->
                    if (row.packageName == activePkg) {
                        row.copy(
                            totalForegroundMs = row.totalForegroundMs + liveForeground.activeSessionElapsedMs,
                            onBatteryForegroundMs = if (!liveBattery.isCharging) {
                                row.onBatteryForegroundMs + liveForeground.activeSessionElapsedMs
                            } else row.onBatteryForegroundMs,
                            chargingForegroundMs = if (liveBattery.isCharging) {
                                row.chargingForegroundMs + liveForeground.activeSessionElapsedMs
                            } else row.chargingForegroundMs,
                            attributedMah = if (row.attributedMah != null || liveForeground.activeSessionMah > 0.0) {
                                (row.attributedMah ?: 0.0) + liveForeground.activeSessionMah
                            } else null,
                            attributedEnergyJ = if (row.attributedEnergyJ != null || liveForeground.activeSessionEnergyJ > 0.0) {
                                (row.attributedEnergyJ ?: 0.0) + liveForeground.activeSessionEnergyJ
                            } else null
                        )
                    } else row
                }
            } else {
                appRows + AppUsageSummaryRow(
                    packageName = activePkg,
                    appName = liveForeground.appName ?: viewModel.getAppLabel(activePkg),
                    isSystemApp = false,
                    totalForegroundMs = liveForeground.activeSessionElapsedMs,
                    onBatteryForegroundMs = if (!liveBattery.isCharging) liveForeground.activeSessionElapsedMs else 0L,
                    chargingForegroundMs = if (liveBattery.isCharging) liveForeground.activeSessionElapsedMs else 0L,
                    sessionCount = 1,
                    launchCount = 1,
                    attributedMah = liveForeground.activeSessionMah.takeIf { it > 0.0 },
                    attributedEnergyJ = liveForeground.activeSessionEnergyJ.takeIf { it > 0.0 },
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null
                )
            }
        }
    }

    // --- Time Totals ---
    val hideSysInUsage = !includeSystemApps
    val hiddenSysMsInRange = remember(mergedAppRows, hideSysInUsage) {
        com.example.domain.SystemAppScreenTimeFilter.sumHiddenSystemMs(mergedAppRows, hideSysInUsage)
    }
    val todayCommittedSot = todayRow?.screenOnMs ?: 0L
    val liveSotDelta = if (rangeIncludesToday) (todayScreenOnLiveMs - todayCommittedSot).coerceAtLeast(0L) else 0L
    val rawTotalScreenOnMs = dailyRows.sumOf { it.screenOnMs } + liveSotDelta
    val totalScreenOnMs = com.example.domain.SystemAppScreenTimeFilter.subtractHiddenDuration(
        rawTotalScreenOnMs,
        hiddenSysMsInRange
    )
    val activeTimeDays = maxOf(
        dailyRows.count { it.screenOnMs > 0L || it.combinedAppForegroundMs > 0L },
        if (rangeIncludesToday && (todayScreenOnLiveMs > 0L || liveForeground.activeSessionElapsedMs > 0L)) 1 else 0
    )
    val dailyAvgSotMs = if (activeTimeDays > 0) totalScreenOnMs / activeTimeDays else 0L
    val visibleTimeAppRows = remember(mergedAppRows, hideSysInUsage) {
        mergedAppRows.filter {
            !com.example.domain.SystemAppScreenTimeFilter.shouldHideFromScreenTime(
                it.packageName,
                it.isSystemApp,
                hideSysInUsage
            )
        }
    }
    val combinedFgMs = visibleTimeAppRows.sumOf { it.totalForegroundMs }
    val combinedOnBatFgMs = mergedAppRows.sumOf { it.onBatteryForegroundMs }
    val totalSessions = visibleTimeAppRows.sumOf { it.sessionCount }
    val timeActiveAppCount = visibleTimeAppRows.count { it.totalForegroundMs > 0L }

    // --- Battery Used Totals ---
    val todayCommittedWholeMah = todayRow?.wholeDeviceDischargeMah ?: 0.0
    val liveWholeMahDelta = if (rangeIncludesToday) {
        ((todayCounters.totalDischargeMah ?: 0.0) - todayCommittedWholeMah).coerceAtLeast(0.0)
    } else 0.0
    val recordedDeviceMahSum = dailyRows.mapNotNull { it.wholeDeviceDischargeMah }.takeIf { it.isNotEmpty() }?.sum()
    val deviceDischargeMah: Double? = when {
        recordedDeviceMahSum != null -> recordedDeviceMahSum + liveWholeMahDelta
        liveWholeMahDelta > 0.0 -> liveWholeMahDelta
        else -> null
    }
    val appAttributedSumMah: Double? = mergedAppRows.mapNotNull { it.attributedMah }
        .takeIf { it.isNotEmpty() }?.sum()
    val totalBatteryUsedMah: Double? = maxOf(
        deviceDischargeMah ?: 0.0,
        appAttributedSumMah ?: 0.0
    ).takeIf { it > 0.0 }
    val totalBatteryEnergyJ: Double? = run {
        val devE = dailyRows.mapNotNull { it.totalEnergyJ }.takeIf { it.isNotEmpty() }?.sum() ?: 0.0
        val appE = mergedAppRows.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum() ?: 0.0
        val liveDevDeltaE = if (rangeIncludesToday) {
            (todayCounters.totalDischargeEnergyJ - (todayRow?.totalEnergyJ ?: 0.0)).coerceAtLeast(0.0)
        } else 0.0
        maxOf(devE + liveDevDeltaE, appE).takeIf { it > 0.0 }
    }
    val activeBatteryDays = maxOf(
        dailyRows.count { (it.wholeDeviceDischargeMah ?: 0.0) > 0.0 || (it.appAttributedMah ?: 0.0) > 0.0 },
        if (rangeIncludesToday && ((todayCounters.totalDischargeMah ?: 0.0) > 0.0 || (appAttributedSumMah ?: 0.0) > 0.0)) 1 else 0
    )
    val dailyAvgBatteryMah: Double? = if (totalBatteryUsedMah != null && activeBatteryDays > 0) {
        totalBatteryUsedMah / activeBatteryDays
    } else null
    val rangeAvgPowerW: Double? = BatteryMathEngine.computeAveragePowerWatts(
        mergedAppRows.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum(),
        combinedOnBatFgMs
    ) ?: if (rangeIncludesToday) todayCounters.allAppAvgPowerW else null
    val batteryActiveAppCount = mergedAppRows.count {
        (it.attributedMah ?: 0.0) > 0.0 || (it.attributedEnergyJ ?: 0.0) > 0.0
    }

    // --- Network Used Totals ---
    val deviceWifiRx: Long? = run {
        val past = dailyRows.filter { it.localDate != todayStr }.mapNotNull { it.wifiRxBytes }
        val todayV = if (rangeIncludesToday) {
            listOfNotNull(todayRow?.wifiRxBytes, liveNetwork.todayWifiRxBytes).maxOrNull()
        } else null
        if (past.isEmpty() && todayV == null) null else past.sum() + (todayV ?: 0L)
    }
    val deviceWifiTx: Long? = run {
        val past = dailyRows.filter { it.localDate != todayStr }.mapNotNull { it.wifiTxBytes }
        val todayV = if (rangeIncludesToday) {
            listOfNotNull(todayRow?.wifiTxBytes, liveNetwork.todayWifiTxBytes).maxOrNull()
        } else null
        if (past.isEmpty() && todayV == null) null else past.sum() + (todayV ?: 0L)
    }
    val deviceMobRx: Long? = run {
        val past = dailyRows.filter { it.localDate != todayStr }.mapNotNull { it.mobileRxBytes }
        val todayV = if (rangeIncludesToday) {
            listOfNotNull(todayRow?.mobileRxBytes, liveNetwork.todayMobileRxBytes).maxOrNull()
        } else null
        if (past.isEmpty() && todayV == null) null else past.sum() + (todayV ?: 0L)
    }
    val deviceMobTx: Long? = run {
        val past = dailyRows.filter { it.localDate != todayStr }.mapNotNull { it.mobileTxBytes }
        val todayV = if (rangeIncludesToday) {
            listOfNotNull(todayRow?.mobileTxBytes, liveNetwork.todayMobileTxBytes).maxOrNull()
        } else null
        if (past.isEmpty() && todayV == null) null else past.sum() + (todayV ?: 0L)
    }
    val appsWifiBytes: Long? = mergedAppRows.mapNotNull { row ->
        if (row.wifiRxBytes == null && row.wifiTxBytes == null) null
        else (row.wifiRxBytes ?: 0L) + (row.wifiTxBytes ?: 0L)
    }.takeIf { it.isNotEmpty() }?.sum()
    val appsMobBytes: Long? = mergedAppRows.mapNotNull { row ->
        if (row.mobileRxBytes == null && row.mobileTxBytes == null) null
        else (row.mobileRxBytes ?: 0L) + (row.mobileTxBytes ?: 0L)
    }.takeIf { it.isNotEmpty() }?.sum()

    val devWifiTotal = if (deviceWifiRx == null && deviceWifiTx == null) null else (deviceWifiRx ?: 0L) + (deviceWifiTx ?: 0L)
    val devMobTotal = if (deviceMobRx == null && deviceMobTx == null) null else (deviceMobRx ?: 0L) + (deviceMobTx ?: 0L)
    val totalWifiBytes: Long? = listOfNotNull(devWifiTotal, appsWifiBytes).maxOrNull()
    val totalMobileBytes: Long? = listOfNotNull(devMobTotal, appsMobBytes).maxOrNull()
    val totalNetworkBytes: Long? = if (totalWifiBytes == null && totalMobileBytes == null) null else (totalWifiBytes ?: 0L) + (totalMobileBytes ?: 0L)
    val activeNetworkDays = maxOf(
        dailyRows.count {
            (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) +
                (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L) > 0L
        },
        if (rangeIncludesToday && (totalNetworkBytes ?: 0L) > 0L) 1 else 0
    )
    val dailyAvgNetworkBytes: Long? = if (totalNetworkBytes != null && activeNetworkDays > 0) {
        totalNetworkBytes / activeNetworkDays
    } else null
    val networkActiveAppCount = mergedAppRows.count { row ->
        (row.wifiRxBytes ?: 0L) + (row.wifiTxBytes ?: 0L) +
            (row.mobileRxBytes ?: 0L) + (row.mobileTxBytes ?: 0L) > 0L
    }

    val rangeRankingCoeff = remember(
        settings.resourceRankingEnabled,
        settings.rankingWeightScreenTimeA,
        settings.rankingWeightEnergyB,
        settings.rankingWeightMobileDataC,
        settings.rankingWeightWifiDataD,
        settings.rankingMultiplierE
    ) {
        ResourceScoringCoefficients(
            a = settings.rankingWeightScreenTimeA,
            b = settings.rankingWeightEnergyB,
            c = settings.rankingWeightMobileDataC,
            d = settings.rankingWeightWifiDataD,
            e = settings.rankingMultiplierE
        ).normalized()
    }

    val rangeRankingByPkg = remember(
        settings.resourceRankingEnabled,
        selectedMetric,
        mergedAppRows,
        rangeRankingCoeff
    ) {
        if (!settings.resourceRankingEnabled || selectedMetric != UsageMetricFilter.ALL) {
            emptyMap()
        } else {
            val measurements = mergedAppRows.map { r ->
                AppResourceMeasurement(
                    packageName = r.packageName,
                    appName = r.appName ?: viewModel.getAppLabel(r.packageName),
                    isSystemApp = r.isSystemApp ?: false,
                    screenOnMs = r.totalForegroundMs,
                    energyJoules = r.attributedEnergyJ,
                    mobileBytes = appMobileBytes(r),
                    wifiBytes = appWifiBytes(r)
                )
            }
            ResourceRankingEngine.rankMeasurements(
                measurements = measurements,
                coefficients = rangeRankingCoeff,
                includeSystemApps = true,
                searchQuery = ""
            ).associateBy { it.packageName }
        }
    }

    val totalRangeRankingPoints = remember(rangeRankingByPkg) {
        rangeRankingByPkg.values.sumOf { it.finalScore }
    }

    val measuredRangeRankingByPkg = remember(
        screenTimeMode,
        settings.resourceRankingEnabled,
        selectedMetric,
        effectiveRangeAppUsage,
        rangeRankingCoeff
    ) {
        if (screenTimeMode != ScreenTimeDisplayMode.FULL ||
            !settings.resourceRankingEnabled ||
            selectedMetric != UsageMetricFilter.ALL
        ) {
            emptyMap()
        } else {
            val measuredOnly = effectiveRangeAppUsage.map { eff ->
                AppResourceMeasurement(
                    packageName = eff.row.packageName,
                    appName = eff.row.appName ?: viewModel.getAppLabel(eff.row.packageName),
                    isSystemApp = eff.row.isSystemApp ?: false,
                    screenOnMs = eff.measuredForegroundMs,
                    energyJoules = eff.measuredEnergyJ,
                    mobileBytes = eff.measuredMobileBytes,
                    wifiBytes = eff.measuredWifiBytes
                )
            }
            ResourceRankingEngine.rankMeasurements(
                measurements = measuredOnly,
                coefficients = rangeRankingCoeff,
                includeSystemApps = true,
                searchQuery = ""
            ).associateBy { it.packageName }
        }
    }

    val mergedAppRowsWithTrueBg = remember(mergedAppRows, syncedRangeTrueBattery) {
        val existingPkgs = mergedAppRows.map { it.packageName }.toSet()
        val bgOnlyRows = syncedRangeTrueBattery.apps
            .filter { it.packageName !in existingPkgs && it.totalMah > 0.05 }
            .map { tb ->
                AppUsageSummaryRow(
                    packageName = tb.packageName,
                    appName = tb.appName,
                    isSystemApp = tb.isSystemApp,
                    totalForegroundMs = 0L,
                    onBatteryForegroundMs = 0L,
                    chargingForegroundMs = 0L,
                    sessionCount = 0,
                    launchCount = 0,
                    attributedMah = null,
                    attributedEnergyJ = null,
                    wifiRxBytes = tb.wifiBytes,
                    wifiTxBytes = null,
                    mobileRxBytes = tb.mobileBytes,
                    mobileTxBytes = null
                )
            }
        mergedAppRows + bgOnlyRows
    }

    val filteredApps = remember(mergedAppRowsWithTrueBg, syncedRangeTrueBattery, searchQuery, includeSystemApps, selectedMetric, sortOption, effectiveCapacityMah, rangeRankingByPkg) {
        val base = mergedAppRowsWithTrueBg.filter { row ->
            val sysOk = includeSystemApps || !com.example.domain.SystemAppScreenTimeFilter.shouldHideFromScreenTime(
                row.packageName,
                row.isSystemApp,
                hideSystemApps = true
            )
            val label = row.appName ?: viewModel.getAppLabel(row.packageName)
            val matchQuery = searchQuery.isBlank() ||
                label.contains(searchQuery, ignoreCase = true) ||
                row.packageName.contains(searchQuery, ignoreCase = true)
            val hasTrueBat = (syncedRangeTrueBattery.appsByPackage[row.packageName]?.totalMah ?: 0.0) > 0.05
            val hasMetricData = when (selectedMetric) {
                UsageMetricFilter.TIME -> row.totalForegroundMs > 0L
                UsageMetricFilter.BATTERY_USED ->
                    (row.attributedMah ?: 0.0) > 0.0 || (row.attributedEnergyJ ?: 0.0) > 0.0 || hasTrueBat
                UsageMetricFilter.NETWORK_USED -> appTotalNetBytes(row)?.let { it > 0L } ?: false
                UsageMetricFilter.ALL ->
                    row.totalForegroundMs > 0L ||
                        (row.attributedMah ?: 0.0) > 0.0 ||
                        (row.attributedEnergyJ ?: 0.0) > 0.0 ||
                        hasTrueBat ||
                        (appTotalNetBytes(row)?.let { it > 0L } ?: false)
            }
            sysOk && matchQuery && hasMetricData
        }
        when (sortOption) {
            UsageSortOption.FOREGROUND_TIME -> base.sortedByDescending { it.totalForegroundMs }
            UsageSortOption.ON_BATTERY_TIME -> base.sortedByDescending { it.onBatteryForegroundMs }
            UsageSortOption.SESSIONS -> base.sortedByDescending { it.sessionCount }
            UsageSortOption.BATTERY_MAH -> base.sortedByDescending { it.attributedMah ?: -1.0 }
            UsageSortOption.TRUE_BATTERY_MAH -> base.sortedByDescending {
                syncedRangeTrueBattery.appsByPackage[it.packageName]?.totalMah ?: -1.0
            }
            UsageSortOption.BATTERY_RATE -> base.sortedByDescending {
                BatteryMathEngine.computeAppBatteryRatePctPerHr(
                    it.attributedMah,
                    it.onBatteryForegroundMs,
                    effectiveCapacityMah
                ) ?: -1.0
            }
            UsageSortOption.ENERGY_J -> base.sortedByDescending { it.attributedEnergyJ ?: -1.0 }
            UsageSortOption.AVG_POWER -> base.sortedByDescending {
                BatteryMathEngine.computeAveragePowerWatts(it.attributedEnergyJ, it.onBatteryForegroundMs) ?: -1.0
            }
            UsageSortOption.NETWORK_TOTAL -> base.sortedByDescending { appTotalNetBytes(it) ?: -1L }
            UsageSortOption.NETWORK_WIFI -> base.sortedByDescending { appWifiBytes(it) ?: -1L }
            UsageSortOption.NETWORK_MOBILE -> base.sortedByDescending { appMobileBytes(it) ?: -1L }
            UsageSortOption.RANKING_POINTS -> base.sortedByDescending {
                rangeRankingByPkg[it.packageName]?.finalScore ?: 0.0
            }
        }
    }

    val sortAccent = when (sortOption) {
        UsageSortOption.FOREGROUND_TIME, UsageSortOption.ON_BATTERY_TIME -> tc.cyan
        UsageSortOption.SESSIONS, UsageSortOption.RANKING_POINTS -> tc.appForeground
        UsageSortOption.BATTERY_MAH, UsageSortOption.ENERGY_J -> tc.amber
        UsageSortOption.TRUE_BATTERY_MAH -> tc.trueBattery
        UsageSortOption.BATTERY_RATE -> tc.coral
        UsageSortOption.AVG_POWER -> tc.power
        UsageSortOption.NETWORK_TOTAL -> tc.networkTotal
        UsageSortOption.NETWORK_WIFI -> tc.wifi
        UsageSortOption.NETWORK_MOBILE -> tc.mobile
    }

    val isRateSortOption = sortOption == UsageSortOption.BATTERY_RATE || sortOption == UsageSortOption.AVG_POWER

    fun appSortNumericValue(app: AppUsageSummaryRow): Double = when (sortOption) {
        UsageSortOption.FOREGROUND_TIME -> app.totalForegroundMs.toDouble()
        UsageSortOption.ON_BATTERY_TIME -> app.onBatteryForegroundMs.toDouble()
        UsageSortOption.SESSIONS -> app.sessionCount.toDouble()
        UsageSortOption.BATTERY_MAH -> app.attributedMah ?: 0.0
        UsageSortOption.TRUE_BATTERY_MAH -> syncedRangeTrueBattery.appsByPackage[app.packageName]?.totalMah ?: 0.0
        UsageSortOption.BATTERY_RATE -> BatteryMathEngine.computeAppBatteryRatePctPerHr(
            app.attributedMah,
            app.onBatteryForegroundMs,
            effectiveCapacityMah
        ) ?: 0.0
        UsageSortOption.ENERGY_J -> app.attributedEnergyJ ?: 0.0
        UsageSortOption.AVG_POWER -> BatteryMathEngine.computeAveragePowerWatts(
            app.attributedEnergyJ,
            app.onBatteryForegroundMs
        ) ?: 0.0
        UsageSortOption.NETWORK_TOTAL -> (appTotalNetBytes(app) ?: 0L).toDouble()
        UsageSortOption.NETWORK_WIFI -> (appWifiBytes(app) ?: 0L).toDouble()
        UsageSortOption.NETWORK_MOBILE -> (appMobileBytes(app) ?: 0L).toDouble()
        UsageSortOption.RANKING_POINTS -> rangeRankingByPkg[app.packageName]?.finalScore ?: 0.0
    }

    val topSortedAppValue = remember(filteredApps, sortOption, effectiveCapacityMah, rangeRankingByPkg) {
        filteredApps.maxOfOrNull { appSortNumericValue(it) } ?: 0.0
    }

    val comparisonSegments = remember(
        filteredApps,
        sortOption,
        sortAccent,
        totalScreenOnMs,
        combinedFgMs,
        combinedOnBatFgMs,
        totalSessions,
        totalBatteryUsedMah,
        totalBatteryEnergyJ,
        totalNetworkBytes,
        totalWifiBytes,
        totalMobileBytes,
        effectiveCapacityMah,
        rangeRankingByPkg,
        totalRangeRankingPoints,
        tc
    ) {
        val palette = listOf(sortAccent, tc.cyan, tc.amber, tc.emerald, tc.mobile, tc.coral).distinct()
        if (filteredApps.isEmpty()) {
            emptyList()
        } else {
            val top5 = filteredApps.filter { appSortNumericValue(it) > 0.0 }.take(5)
            if (top5.isEmpty()) {
                emptyList()
            } else {
                val denom = when (sortOption) {
                    UsageSortOption.FOREGROUND_TIME -> maxOf(totalScreenOnMs, combinedFgMs).toDouble()
                    UsageSortOption.ON_BATTERY_TIME -> combinedOnBatFgMs.toDouble()
                    UsageSortOption.SESSIONS -> totalSessions.toDouble()
                    UsageSortOption.BATTERY_MAH -> totalBatteryUsedMah ?: 0.0
                    UsageSortOption.TRUE_BATTERY_MAH -> syncedRangeTrueBattery.overview.totalAttributableMah
                    UsageSortOption.ENERGY_J -> totalBatteryEnergyJ ?: 0.0
                    UsageSortOption.NETWORK_TOTAL -> (totalNetworkBytes ?: 0L).toDouble()
                    UsageSortOption.NETWORK_WIFI -> (totalWifiBytes ?: 0L).toDouble()
                    UsageSortOption.NETWORK_MOBILE -> (totalMobileBytes ?: 0L).toDouble()
                    UsageSortOption.RANKING_POINTS -> totalRangeRankingPoints
                    UsageSortOption.BATTERY_RATE, UsageSortOption.AVG_POWER -> top5.sumOf { appSortNumericValue(it) }
                }
                if (denom <= 0.0) {
                    emptyList()
                } else {
                    top5.mapIndexed { idx, app ->
                        val v = appSortNumericValue(app)
                        val pct = TwentyFourHourAnalyticsEngine.computePercentageShare(v, denom) ?: 0.0
                        val formatted = when (sortOption) {
                            UsageSortOption.FOREGROUND_TIME, UsageSortOption.ON_BATTERY_TIME ->
                                TimeAndFormatUtils.formatDurationSeconds(v.toLong())
                            UsageSortOption.SESSIONS -> "${v.toInt()}×"
                            UsageSortOption.BATTERY_MAH, UsageSortOption.TRUE_BATTERY_MAH -> TimeAndFormatUtils.formatMah(v)
                            UsageSortOption.BATTERY_RATE -> TimeAndFormatUtils.formatPctPerHour(v)
                            UsageSortOption.ENERGY_J -> TimeAndFormatUtils.formatEnergyJ(v)
                            UsageSortOption.AVG_POWER -> TimeAndFormatUtils.formatPowerW(v)
                            UsageSortOption.NETWORK_TOTAL, UsageSortOption.NETWORK_WIFI, UsageSortOption.NETWORK_MOBILE ->
                                TimeAndFormatUtils.formatBytes(v.toLong())
                            UsageSortOption.RANKING_POINTS -> "${ResourceRankingEngine.formatScore(v)} pts"
                        }
                        MetricShareSlice(
                            label = app.appName ?: viewModel.getAppLabel(app.packageName),
                            formattedValue = formatted,
                            percent = pct,
                            color = palette[idx % palette.size]
                        )
                    }
                }
            }
        }
    }

    val usageTabInsights = remember(
        allAppDailyRecords,
        allDailyScreenOnByDate,
        effectiveCapacityMah,
        includeSystemApps,
        todayStr,
        liveForeground,
        liveBattery.isCharging,
        todayScreenOnLiveMs,
        deviceInsights
    ) {
        InsightsEngine.computeUsageTabInsights(
            allAppDailyRecords = allAppDailyRecords,
            dailyScreenOnByDate = allDailyScreenOnByDate,
            effectiveCapacityMah = effectiveCapacityMah,
            includeSystemApps = includeSystemApps,
            todayDate = todayStr,
            liveActivePkg = liveForeground.packageName,
            liveActiveAppName = liveForeground.appName,
            liveActiveElapsedMs = liveForeground.activeSessionElapsedMs,
            liveIsCharging = liveBattery.isCharging,
            liveActiveMah = liveForeground.activeSessionMah,
            liveActiveEnergyJ = liveForeground.activeSessionEnergyJ,
            todayLiveScreenOnMs = todayScreenOnLiveMs,
            deviceInsights = deviceInsights,
            appLabelResolver = viewModel::getAppLabel
        )
    }

    key(modeTab) {
        val activeListState = when (modeTab) {
            1 -> profile24hListState
            2 -> byDateListState
            3 -> insightsListState
            4 -> rankingListState
            else -> byAppListState
        }

        LazyColumn(
            state = activeListState,
            modifier = Modifier.fillMaxSize().testTag("usage_screen_list"),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "usage_header_and_tabs") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(
                        title = when (modeTab) {
                            1 -> when (selectedMetric) {
                                UsageMetricFilter.TIME -> "24H Screen-Time Analysis"
                                UsageMetricFilter.BATTERY_USED -> "24H Battery Drain Analysis"
                                UsageMetricFilter.NETWORK_USED -> "24H Network Usage Analysis"
                                UsageMetricFilter.ALL -> "24H All-Metrics Analysis"
                            }
                            2 -> when (selectedMetric) {
                                UsageMetricFilter.TIME -> "Screen-Time History"
                                UsageMetricFilter.BATTERY_USED -> "Battery Usage History"
                                UsageMetricFilter.NETWORK_USED -> "Network Usage History"
                                UsageMetricFilter.ALL -> "All Usage History"
                            }
                            3 -> when (selectedMetric) {
                                UsageMetricFilter.TIME -> "Usage Records & Insights"
                                UsageMetricFilter.BATTERY_USED -> "Battery Drain Insights"
                                UsageMetricFilter.NETWORK_USED -> "Network Usage Insights"
                                UsageMetricFilter.ALL -> "All Metrics Insights"
                            }
                            4 -> "Resource App Ranking"
                            else -> when (selectedMetric) {
                                UsageMetricFilter.TIME -> "Usage & Screen-Time"
                                UsageMetricFilter.BATTERY_USED -> "App Battery Consumption"
                                UsageMetricFilter.NETWORK_USED -> "App Network Consumption"
                                UsageMetricFilter.ALL -> "All App Usage Metrics"
                            }
                        },
                        subtitle = when (modeTab) {
                            1 -> if (selectedMetric == UsageMetricFilter.ALL) {
                                "Typical 24-hour time, battery & network patterns & hourly timeline"
                            } else {
                                "Typical 24-hour ${selectedMetric.label.lowercase()} pattern & hourly timeline"
                            }
                            3 -> "Top 10 single-day records & behavioral patterns across ${usageTabInsights.totalTrackedDays} tracked day(s)"
                            4 -> if (settings.resourceRankingEnabled) {
                                "Custom-formula resource leaderboard • ${(rankingUiState as? ResourceRankingUiState.Enabled)?.period?.label ?: "Today"}"
                            } else {
                                "Optional resource leaderboard (currently paused)"
                            }
                            else -> "${activeRange.startDate} to ${activeRange.endDate}"
                        },
                        isScreenHeader = true,
                        modifier = Modifier.weight(1f)
                    )
                    ScreenTimeModeChip(
                        mode = screenTimeMode,
                        hasRecoveredData = recoveryOverview.hasAnyRecoveredData,
                        onClick = { showModeSheet = true }
                    )
                }
                if (recoveredMsInRange > 0L || (screenTimeMode == ScreenTimeDisplayMode.FULL && recoveryOverview.conflictDaysCount > 0)) {
                    Spacer(Modifier.height(8.dp))
                    if (screenTimeMode == ScreenTimeDisplayMode.COMPLETE) {
                        if (recoveredMsInRange > 0L) {
                            CompleteModeRecoveredHintBanner(
                                recoveredMs = recoveredMsInRange,
                                onSwitchToFull = { viewModel.setScreenTimeDisplayMode(ScreenTimeDisplayMode.FULL) }
                            )
                        }
                    } else {
                        FullModeProvenanceIndicator(
                            recoveredMs = recoveredMsInRange,
                            conflictDaysCount = recoveryOverview.conflictDaysCount,
                            onInfoClick = { showRecoveryHelp = true }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                if (modeTab != 4) {
                    GuruSegmentedBar(
                        items = UsageMetricFilter.entries.map { it.label },
                        selectedIndex = UsageMetricFilter.entries.indexOf(selectedMetric).coerceAtLeast(0),
                        onSelect = { idx ->
                            val next = UsageMetricFilter.entries[idx]
                            viewModel.selectUsageMetric(next)
                            sortOptionName = UsageSortOption.defaultFor(next).name
                        },
                        testTags = listOf("usage_metric_time", "usage_metric_battery", "usage_metric_network", "usage_metric_all"),
                        activeColor = metricAccent,
                        weights = listOf(0.80f, 1.45f, 1.50f, 0.65f)
                    )
                    Spacer(Modifier.height(8.dp))
                }

                GuruSegmentedBar(
                    items = listOf("By App", "24H Profile", "By Date", "Insights", "Ranking"),
                    selectedIndex = modeTab,
                    onSelect = { modeTab = it },
                    testTags = listOf("usage_mode_by_app", "usage_mode_24h", "usage_mode_by_date", "usage_mode_insights", "usage_mode_ranking"),
                    activeColor = when (modeTab) {
                        1 -> tc.emerald
                        3 -> tc.amber
                        4 -> tc.appForeground
                        else -> metricAccent
                    },
                    scrollable = true
                )
            }

            if (modeTab == 0) {
                item(key = "usage_filter_bar") {
                    val earliestUsageDate = remember(
                        allDailyScreenOnByDate,
                        recoveredHourlyApps,
                        available24hDates,
                        settings.installEpochMs
                    ) {
                        val today = TimeAndFormatUtils.todayLocalDate()
                        buildList {
                            allDailyScreenOnByDate.keys.minOrNull()?.let { add(it) }
                            recoveredHourlyApps.minOfOrNull { it.localDate }?.let { add(it) }
                            available24hDates.minOrNull()?.let { add(it) }
                            if (settings.installEpochMs > 0L) {
                                add(TimeAndFormatUtils.formatLocalDate(settings.installEpochMs))
                            }
                        }.filter { it.length == 10 && it <= today }.minOrNull()
                    }
                    DateRangeFilterBar(
                        selectedPreset = selectedPreset,
                        customStart = customStart,
                        customEnd = customEnd,
                        onSelectPreset = viewModel::selectDatePreset,
                        onApplyCustomRange = viewModel::applyCustomDateRange,
                        earliestDate = earliestUsageDate
                    )
                }

                item(key = "usage_overview_metrics") {
                    val overviewRows: List<List<UsagePipeCell>> = when (selectedMetric) {
                        UsageMetricFilter.TIME -> listOf(
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Schedule,
                                    contentDescription = "Total screen-on time",
                                    primaryText = TimeAndFormatUtils.formatDurationSeconds(totalScreenOnMs),
                                    secondaryText = "${activeTimeDays}d",
                                    accent = tc.cyan
                                ),
                                UsagePipeCell(
                                    icon = Icons.AutoMirrored.Filled.ShowChart,
                                    contentDescription = "Daily average screen-on time",
                                    primaryText = "${TimeAndFormatUtils.formatDurationSeconds(dailyAvgSotMs)}/d",
                                    secondaryText = "$timeActiveAppCount apps",
                                    accent = tc.cyan
                                )
                            ),
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Apps,
                                    contentDescription = "Foreground app time",
                                    primaryText = TimeAndFormatUtils.formatDurationSeconds(combinedFgMs),
                                    secondaryText = "${totalSessions}×",
                                    accent = tc.appForeground
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.BatteryStd,
                                    contentDescription = "On-battery foreground time",
                                    primaryText = TimeAndFormatUtils.formatDurationSeconds(combinedOnBatFgMs),
                                    secondaryText = if (totalScreenOnMs > 0L) {
                                        String.format(Locale.US, "%.0f%%", (combinedOnBatFgMs.toDouble() / totalScreenOnMs) * 100.0)
                                    } else null,
                                    accent = tc.amber
                                )
                            )
                        )

                        UsageMetricFilter.BATTERY_USED -> listOf(
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.BatteryStd,
                                    contentDescription = "Total battery used",
                                    primaryText = TimeAndFormatUtils.formatMah(totalBatteryUsedMah),
                                    secondaryText = totalBatteryEnergyJ?.let { TimeAndFormatUtils.formatEnergyJ(it) },
                                    accent = tc.amber,
                                    available = totalBatteryUsedMah != null
                                ),
                                UsagePipeCell(
                                    icon = Icons.AutoMirrored.Filled.ShowChart,
                                    contentDescription = "Daily average battery used",
                                    primaryText = dailyAvgBatteryMah?.let { "${TimeAndFormatUtils.formatMah(it)}/d" } ?: "—",
                                    secondaryText = "${activeBatteryDays}d",
                                    accent = tc.amber,
                                    available = dailyAvgBatteryMah != null
                                )
                            ),
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Apps,
                                    contentDescription = "App attributed battery",
                                    primaryText = TimeAndFormatUtils.formatMah(appAttributedSumMah),
                                    secondaryText = TwentyFourHourAnalyticsEngine.computePercentageShare(
                                        appAttributedSumMah ?: 0.0,
                                        totalBatteryUsedMah ?: 0.0
                                    )?.let { String.format(Locale.US, "%.1f%%", it) },
                                    accent = tc.appForeground,
                                    available = appAttributedSumMah != null
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.Bolt,
                                    contentDescription = "Average app power",
                                    primaryText = TimeAndFormatUtils.formatPowerW(rangeAvgPowerW),
                                    secondaryText = "$batteryActiveAppCount apps",
                                    accent = tc.power,
                                    available = rangeAvgPowerW != null
                                )
                            )
                        )

                        UsageMetricFilter.NETWORK_USED -> listOf(
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.DataUsage,
                                    contentDescription = "Total network data",
                                    primaryText = TimeAndFormatUtils.formatBytes(totalNetworkBytes),
                                    secondaryText = "$networkActiveAppCount apps",
                                    accent = tc.networkTotal,
                                    available = totalNetworkBytes != null
                                ),
                                UsagePipeCell(
                                    icon = Icons.AutoMirrored.Filled.ShowChart,
                                    contentDescription = "Daily average network data",
                                    primaryText = dailyAvgNetworkBytes?.let { "${TimeAndFormatUtils.formatBytes(it)}/d" } ?: "—",
                                    secondaryText = "${activeNetworkDays}d",
                                    accent = tc.networkTotal,
                                    available = dailyAvgNetworkBytes != null
                                )
                            ),
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Wifi,
                                    contentDescription = "Wi-Fi data",
                                    primaryText = TimeAndFormatUtils.formatBytes(totalWifiBytes),
                                    secondaryText = TwentyFourHourAnalyticsEngine.computePercentageShare(
                                        (totalWifiBytes ?: 0L).toDouble(),
                                        (totalNetworkBytes ?: 0L).toDouble()
                                    )?.let { String.format(Locale.US, "%.1f%%", it) },
                                    accent = tc.wifi,
                                    available = totalWifiBytes != null
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.CellTower,
                                    contentDescription = "Mobile data",
                                    primaryText = TimeAndFormatUtils.formatBytes(totalMobileBytes),
                                    secondaryText = TwentyFourHourAnalyticsEngine.computePercentageShare(
                                        (totalMobileBytes ?: 0L).toDouble(),
                                        (totalNetworkBytes ?: 0L).toDouble()
                                    )?.let { String.format(Locale.US, "%.1f%%", it) },
                                    accent = tc.mobile,
                                    available = totalMobileBytes != null
                                )
                            )
                        )

                        UsageMetricFilter.ALL -> listOf(
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Schedule,
                                    contentDescription = "Total screen-on time",
                                    primaryText = TimeAndFormatUtils.formatDurationSeconds(totalScreenOnMs),
                                    secondaryText = "${filteredApps.size} apps • ${totalSessions}×",
                                    accent = tc.cyan
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.BatteryStd,
                                    contentDescription = "Total battery used",
                                    primaryText = TimeAndFormatUtils.formatMah(totalBatteryUsedMah),
                                    secondaryText = totalBatteryEnergyJ?.let { TimeAndFormatUtils.formatEnergyJ(it) },
                                    accent = tc.amber,
                                    available = totalBatteryUsedMah != null
                                )
                            ),
                            listOf(
                                UsagePipeCell(
                                    icon = Icons.Filled.Wifi,
                                    contentDescription = "Wi-Fi data",
                                    primaryText = TimeAndFormatUtils.formatBytes(totalWifiBytes),
                                    secondaryText = TimeAndFormatUtils.formatBytes(totalNetworkBytes),
                                    accent = tc.wifi,
                                    available = totalWifiBytes != null || totalNetworkBytes != null
                                ),
                                UsagePipeCell(
                                    icon = Icons.Filled.CellTower,
                                    contentDescription = "Mobile data",
                                    primaryText = TimeAndFormatUtils.formatBytes(totalMobileBytes),
                                    secondaryText = "${activeTimeDays}d",
                                    accent = tc.mobile,
                                    available = totalMobileBytes != null
                                )
                            )
                        )
                    }
                    UsageOverviewPipeCard(rows = overviewRows)
                }

                if (comparisonSegments.isNotEmpty()) {
                    item(key = "usage_metric_share_comparison") {
                        MetricDistributionCard(
                            primarySortLabel = sortOption.label,
                            isRateMetric = isRateSortOption,
                            accent = sortAccent,
                            slices = comparisonSegments
                        )
                    }
                }

                item(key = "usage_search_and_sort") {
                    TelemetryCard(contentPadding = PaddingValues(12.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            placeholder = { Text("Search installed applications…") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().testTag("usage_search_input")
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Include system apps", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = includeSystemApps,
                                onCheckedChange = { checked ->
                                    includeSystemApps = checked
                                    viewModel.setHideSystemAppsScreenTime(!checked)
                                },
                                modifier = Modifier.testTag("usage_system_apps_switch")
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            UsageSortOption.optionsFor(selectedMetric, settings.resourceRankingEnabled).forEach { opt ->
                                val chipAccent = when (opt) {
                                    UsageSortOption.FOREGROUND_TIME, UsageSortOption.ON_BATTERY_TIME -> tc.cyan
                                    UsageSortOption.SESSIONS, UsageSortOption.RANKING_POINTS -> tc.appForeground
                                    UsageSortOption.BATTERY_MAH, UsageSortOption.ENERGY_J -> tc.amber
                                    UsageSortOption.TRUE_BATTERY_MAH -> tc.trueBattery
                                    UsageSortOption.BATTERY_RATE -> tc.coral
                                    UsageSortOption.AVG_POWER -> tc.power
                                    UsageSortOption.NETWORK_TOTAL -> tc.networkTotal
                                    UsageSortOption.NETWORK_WIFI -> tc.wifi
                                    UsageSortOption.NETWORK_MOBILE -> tc.mobile
                                }
                                FilterChip(
                                    selected = sortOption == opt,
                                    onClick = { sortOptionName = opt.name },
                                    label = { Text(opt.label, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = chipAccent.copy(alpha = 0.22f),
                                        selectedLabelColor = chipAccent
                                    )
                                )
                            }
                        }
                    }
                }

                if (filteredApps.isEmpty()) {
                    item(key = "usage_empty_apps") {
                        TelemetryCard {
                            EmptyTelemetryState(
                                icon = when (selectedMetric) {
                                    UsageMetricFilter.TIME -> Icons.Filled.Apps
                                    UsageMetricFilter.BATTERY_USED -> Icons.Filled.BatteryStd
                                    UsageMetricFilter.NETWORK_USED -> Icons.Filled.DataUsage
                                    UsageMetricFilter.ALL -> Icons.Filled.Apps
                                },
                                title = when (selectedMetric) {
                                    UsageMetricFilter.TIME -> "No Screen-Time Records"
                                    UsageMetricFilter.BATTERY_USED -> "No Battery Drain Records"
                                    UsageMetricFilter.NETWORK_USED -> "No Network Traffic Records"
                                    UsageMetricFilter.ALL -> "No Usage Records"
                                },
                                subtitle = when (selectedMetric) {
                                    UsageMetricFilter.TIME -> "No matching foreground usage in ${activeRange.startDate} – ${activeRange.endDate}."
                                    UsageMetricFilter.BATTERY_USED -> "No matching app battery consumption recorded in ${activeRange.startDate} – ${activeRange.endDate}."
                                    UsageMetricFilter.NETWORK_USED -> "No matching app network consumption recorded in ${activeRange.startDate} – ${activeRange.endDate}."
                                    UsageMetricFilter.ALL -> "No matching usage, battery, or network records in ${activeRange.startDate} – ${activeRange.endDate}."
                                }
                            )
                        }
                    }
                } else {
                    itemsIndexed(filteredApps, key = { _, app -> "usage_app_${selectedMetric.name}_${app.packageName}" }) { index, app ->
                        val label = app.appName ?: viewModel.getAppLabel(app.packageName)
                        val rank = index + 1
                        val avgW = BatteryMathEngine.computeAveragePowerWatts(app.attributedEnergyJ, app.onBatteryForegroundMs)
                        val appWifi = appWifiBytes(app)
                        val appMob = appMobileBytes(app)
                        val totalNet = appTotalNetBytes(app)
                        val totalRx = if (app.wifiRxBytes == null && app.mobileRxBytes == null) null
                        else (app.wifiRxBytes ?: 0L) + (app.mobileRxBytes ?: 0L)
                        val totalTx = if (app.wifiTxBytes == null && app.mobileTxBytes == null) null
                        else (app.wifiTxBytes ?: 0L) + (app.mobileTxBytes ?: 0L)

                        val timeDenom = maxOf(totalScreenOnMs, combinedFgMs)
                        val timeSharePct = TwentyFourHourAnalyticsEngine.computeAppUsagePercentageOfSot(
                            appForegroundMs = app.totalForegroundMs,
                            totalScreenOnMs = timeDenom
                        )
                        val onBatSharePct = TwentyFourHourAnalyticsEngine.computePercentageShare(
                            part = app.onBatteryForegroundMs.toDouble(),
                            total = combinedOnBatFgMs.toDouble()
                        )
                        val sessionSharePct = TwentyFourHourAnalyticsEngine.computePercentageShare(
                            part = app.sessionCount.toDouble(),
                            total = totalSessions.toDouble()
                        )
                        val batterySharePct = if (app.attributedMah != null) {
                            TwentyFourHourAnalyticsEngine.computePercentageShare(
                                part = app.attributedMah,
                                total = totalBatteryUsedMah ?: 0.0
                            )
                        } else null
                        val energySharePct = if (app.attributedEnergyJ != null) {
                            TwentyFourHourAnalyticsEngine.computePercentageShare(
                                part = app.attributedEnergyJ,
                                total = totalBatteryEnergyJ ?: 0.0
                            )
                        } else null
                        val batteryUseRatePctPerHr = BatteryMathEngine.computeAppBatteryRatePctPerHr(
                            attributedMah = app.attributedMah,
                            onBatteryForegroundMs = app.onBatteryForegroundMs,
                            effectiveCapacityMah = effectiveCapacityMah
                        )
                        val networkSharePct = if (totalNet != null) {
                            TwentyFourHourAnalyticsEngine.computePercentageShare(
                                part = totalNet.toDouble(),
                                total = (totalNetworkBytes ?: 0L).toDouble()
                            )
                        } else null
                        val wifiSharePct = if (appWifi != null) {
                            TwentyFourHourAnalyticsEngine.computePercentageShare(
                                part = appWifi.toDouble(),
                                total = (totalWifiBytes ?: 0L).toDouble()
                            )
                        } else null
                        val mobileSharePct = if (appMob != null) {
                            TwentyFourHourAnalyticsEngine.computePercentageShare(
                                part = appMob.toDouble(),
                                total = (totalMobileBytes ?: 0L).toDouble()
                            )
                        } else null

                        val rankedEntry = if (settings.resourceRankingEnabled) rangeRankingByPkg[app.packageName] else null
                        val rankingPoints = rankedEntry?.finalScore ?: if (settings.resourceRankingEnabled) 0.0 else null
                        val rankingSharePct = if (settings.resourceRankingEnabled) {
                            TwentyFourHourAnalyticsEngine.computePercentageShare(
                                part = rankingPoints ?: 0.0,
                                total = totalRangeRankingPoints
                            ) ?: if (totalRangeRankingPoints > 0.0) 0.0 else null
                        } else null

                        val sortNumeric = appSortNumericValue(app)
                        val starBarFraction = if (topSortedAppValue > 0.0) {
                            (sortNumeric / topSortedAppValue).toFloat().coerceIn(0f, 1f)
                        } else 0f

                        val eff = effectiveByPkg[app.packageName]
                        val appRecMs = if (screenTimeMode == ScreenTimeDisplayMode.FULL) {
                            (eff?.estimatedForegroundMs ?: 0L).coerceAtLeast(0L)
                        } else 0L
                        val trueBatApp = syncedRangeTrueBattery.appsByPackage[app.packageName]?.takeIf { it.totalMah > 0.05 }
                        val starMetric = when (sortOption) {
                            UsageSortOption.FOREGROUND_TIME -> UsageStarMetric(
                                primaryValue = TimeAndFormatUtils.formatDurationSeconds(app.totalForegroundMs),
                                subLabel = when {
                                    screenTimeMode == ScreenTimeDisplayMode.FULL && appRecMs > 0L ->
                                        "+${TimeAndFormatUtils.formatDurationSeconds(appRecMs)} rec."
                                    else -> timeSharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "time"
                                },
                                accent = if (screenTimeMode == ScreenTimeDisplayMode.FULL && appRecMs > 0L) tc.amber else tc.cyan,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.ON_BATTERY_TIME -> UsageStarMetric(
                                primaryValue = TimeAndFormatUtils.formatDurationSeconds(app.onBatteryForegroundMs),
                                subLabel = onBatSharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "on-bat",
                                accent = tc.cyan,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.SESSIONS -> UsageStarMetric(
                                primaryValue = "${app.sessionCount}×",
                                subLabel = sessionSharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "sess",
                                accent = tc.appForeground,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.BATTERY_MAH -> UsageStarMetric(
                                primaryValue = app.attributedMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                                subLabel = batterySharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "mAh",
                                accent = tc.amber,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.TRUE_BATTERY_MAH -> UsageStarMetric(
                                primaryValue = trueBatApp?.let { TimeAndFormatUtils.formatMah(it.totalMah) } ?: "—",
                                subLabel = trueBatApp?.let {
                                    "True • ${it.classification.lowercase().replaceFirstChar { ch -> ch.uppercase() }}"
                                } ?: "true use",
                                accent = tc.trueBattery,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.BATTERY_RATE -> UsageStarMetric(
                                primaryValue = TimeAndFormatUtils.formatPctPerHour(batteryUseRatePctPerHr),
                                subLabel = "drain rate",
                                accent = tc.coral,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.ENERGY_J -> UsageStarMetric(
                                primaryValue = app.attributedEnergyJ?.let { TimeAndFormatUtils.formatEnergyJ(it) } ?: "—",
                                subLabel = energySharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "energy",
                                accent = tc.amber,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.AVG_POWER -> UsageStarMetric(
                                primaryValue = avgW?.let { TimeAndFormatUtils.formatPowerW(it) } ?: "—",
                                subLabel = "avg power",
                                accent = tc.power,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.NETWORK_TOTAL -> UsageStarMetric(
                                primaryValue = totalNet?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                subLabel = networkSharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "data",
                                accent = tc.networkTotal,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.NETWORK_WIFI -> UsageStarMetric(
                                primaryValue = appWifi?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                subLabel = wifiSharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "wi-fi",
                                accent = tc.wifi,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.NETWORK_MOBILE -> UsageStarMetric(
                                primaryValue = appMob?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                subLabel = mobileSharePct?.let { String.format(Locale.US, "%.1f%%", it) } ?: "mobile",
                                accent = tc.mobile,
                                barFraction = starBarFraction
                            )
                            UsageSortOption.RANKING_POINTS -> UsageStarMetric(
                                primaryValue = rankingPoints?.let { "${ResourceRankingEngine.formatScore(it)} pts" } ?: "—",
                                subLabel = buildList {
                                    rankingSharePct?.let { add(String.format(Locale.US, "%.1f%%", it)) }
                                    rankedEntry?.rank?.let { add("#$it") }
                                }.ifEmpty { listOf("score") }.joinToString(" • "),
                                accent = tc.appForeground,
                                barFraction = starBarFraction
                            )
                        }

                        val pipeRows: List<List<UsagePipeCell>> = when (selectedMetric) {
                            UsageMetricFilter.TIME -> listOf(
                                buildList {
                                    add(
                                        UsagePipeCell(
                                            icon = Icons.Filled.Schedule,
                                            contentDescription = "Foreground time",
                                            primaryText = TimeAndFormatUtils.formatDurationSeconds(app.totalForegroundMs),
                                            secondaryText = timeSharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                            accent = tc.cyan,
                                            highlighted = sortOption == UsageSortOption.FOREGROUND_TIME
                                        )
                                    )
                                    add(
                                        UsagePipeCell(
                                            icon = Icons.Filled.BatteryStd,
                                            contentDescription = "On-battery time",
                                            primaryText = TimeAndFormatUtils.formatDurationSeconds(app.onBatteryForegroundMs),
                                            secondaryText = onBatSharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                            accent = tc.amber,
                                            available = app.onBatteryForegroundMs > 0L,
                                            highlighted = sortOption == UsageSortOption.ON_BATTERY_TIME
                                        )
                                    )
                                    if (app.chargingForegroundMs > 0L) {
                                        add(
                                            UsagePipeCell(
                                                icon = Icons.Filled.BatteryChargingFull,
                                                contentDescription = "Charging time",
                                                primaryText = TimeAndFormatUtils.formatDurationSeconds(app.chargingForegroundMs),
                                                accent = tc.emerald
                                            )
                                        )
                                    }
                                    add(
                                        UsagePipeCell(
                                            icon = Icons.Filled.Apps,
                                            contentDescription = "Sessions",
                                            primaryText = "${app.sessionCount}×",
                                            secondaryText = sessionSharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                            accent = tc.appForeground,
                                            highlighted = sortOption == UsageSortOption.SESSIONS
                                        )
                                    )
                                }
                            )

                            UsageMetricFilter.BATTERY_USED -> buildList {
                                add(
                                    listOf(
                                        UsagePipeCell(
                                            icon = Icons.Filled.BatteryStd,
                                            contentDescription = "Battery used",
                                            primaryText = app.attributedMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                                            secondaryText = batterySharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                            accent = tc.amber,
                                            available = app.attributedMah != null,
                                            highlighted = sortOption == UsageSortOption.BATTERY_MAH
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.Speed,
                                            contentDescription = "Drain rate",
                                            primaryText = TimeAndFormatUtils.formatPctPerHour(batteryUseRatePctPerHr),
                                            accent = tc.coral,
                                            available = batteryUseRatePctPerHr != null,
                                            highlighted = sortOption == UsageSortOption.BATTERY_RATE
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.ElectricBolt,
                                            contentDescription = "Energy used",
                                            primaryText = app.attributedEnergyJ?.let { TimeAndFormatUtils.formatEnergyJ(it) } ?: "—",
                                            secondaryText = energySharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                            accent = tc.amber,
                                            available = app.attributedEnergyJ != null,
                                            highlighted = sortOption == UsageSortOption.ENERGY_J
                                        )
                                    )
                                )
                                add(
                                    listOf(
                                        UsagePipeCell(
                                            icon = Icons.Filled.Bolt,
                                            contentDescription = "Average power",
                                            primaryText = avgW?.let { TimeAndFormatUtils.formatPowerW(it) } ?: "—",
                                            accent = tc.power,
                                            available = avgW != null,
                                            highlighted = sortOption == UsageSortOption.AVG_POWER
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.Schedule,
                                            contentDescription = "On-battery time",
                                            primaryText = TimeAndFormatUtils.formatDurationSeconds(app.onBatteryForegroundMs),
                                            accent = tc.cyan,
                                            available = app.onBatteryForegroundMs > 0L
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.Apps,
                                            contentDescription = "Sessions",
                                            primaryText = "${app.sessionCount}×",
                                            accent = tc.appForeground,
                                            available = app.sessionCount > 0
                                        )
                                    )
                                )
                                if (trueBatApp != null) {
                                    add(
                                        listOf(
                                            UsagePipeCell(
                                                icon = Icons.Filled.Verified,
                                                contentDescription = "True Battery Use",
                                                primaryText = "True ${TimeAndFormatUtils.formatMah(trueBatApp.totalMah)}",
                                                secondaryText = "FG ${String.format(Locale.US, "%.1f", trueBatApp.foregroundMah)} / BG ${String.format(Locale.US, "%.1f", trueBatApp.backgroundMah)} • ${trueBatApp.classification}",
                                                accent = tc.trueBattery,
                                                highlighted = sortOption == UsageSortOption.TRUE_BATTERY_MAH
                                            )
                                        )
                                    )
                                }
                            }

                            UsageMetricFilter.NETWORK_USED -> listOf(
                                listOf(
                                    UsagePipeCell(
                                        icon = Icons.Filled.DataUsage,
                                        contentDescription = "Total network data",
                                        primaryText = totalNet?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                        secondaryText = networkSharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                        accent = tc.networkTotal,
                                        available = totalNet != null,
                                        highlighted = sortOption == UsageSortOption.NETWORK_TOTAL
                                    ),
                                    UsagePipeCell(
                                        icon = Icons.Filled.Wifi,
                                        contentDescription = "Wi-Fi data",
                                        primaryText = appWifi?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                        secondaryText = wifiSharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                        accent = tc.wifi,
                                        available = appWifi != null,
                                        highlighted = sortOption == UsageSortOption.NETWORK_WIFI
                                    ),
                                    UsagePipeCell(
                                        icon = Icons.Filled.CellTower,
                                        contentDescription = "Mobile data",
                                        primaryText = appMob?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                        secondaryText = mobileSharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                        accent = tc.mobile,
                                        available = appMob != null,
                                        highlighted = sortOption == UsageSortOption.NETWORK_MOBILE
                                    )
                                ),
                                listOf(
                                    UsagePipeCell(
                                        icon = Icons.Filled.ArrowDownward,
                                        contentDescription = "Downloaded data",
                                        primaryText = totalRx?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                        accent = tc.download,
                                        available = totalRx != null
                                    ),
                                    UsagePipeCell(
                                        icon = Icons.Filled.ArrowUpward,
                                        contentDescription = "Uploaded data",
                                        primaryText = totalTx?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                        accent = tc.upload,
                                        available = totalTx != null
                                    )
                                )
                            )

                            UsageMetricFilter.ALL -> buildList {
                                add(
                                    listOf(
                                        UsagePipeCell(
                                            icon = Icons.Filled.Schedule,
                                            contentDescription = "Foreground time",
                                            primaryText = TimeAndFormatUtils.formatDurationSeconds(app.totalForegroundMs),
                                            secondaryText = timeSharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                            accent = tc.cyan,
                                            highlighted = sortOption == UsageSortOption.FOREGROUND_TIME
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.BatteryStd,
                                            contentDescription = "Battery used",
                                            primaryText = app.attributedMah?.let { TimeAndFormatUtils.formatMah(it) } ?: "—",
                                            secondaryText = batterySharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                            accent = tc.amber,
                                            available = app.attributedMah != null,
                                            highlighted = sortOption == UsageSortOption.BATTERY_MAH
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.DataUsage,
                                            contentDescription = "Total network data",
                                            primaryText = totalNet?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                            secondaryText = networkSharePct?.let { String.format(Locale.US, "%.1f%%", it) },
                                            accent = tc.networkTotal,
                                            available = totalNet != null,
                                            highlighted = sortOption == UsageSortOption.NETWORK_TOTAL
                                        )
                                    )
                                )
                                add(
                                    listOf(
                                        UsagePipeCell(
                                            icon = Icons.Filled.Speed,
                                            contentDescription = "Drain rate",
                                            primaryText = TimeAndFormatUtils.formatPctPerHour(batteryUseRatePctPerHr),
                                            accent = tc.coral,
                                            available = batteryUseRatePctPerHr != null,
                                            highlighted = sortOption == UsageSortOption.BATTERY_RATE
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.ElectricBolt,
                                            contentDescription = "Energy used",
                                            primaryText = app.attributedEnergyJ?.let { TimeAndFormatUtils.formatEnergyJ(it) } ?: "—",
                                            accent = tc.amber,
                                            available = app.attributedEnergyJ != null,
                                            highlighted = sortOption == UsageSortOption.ENERGY_J
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.Bolt,
                                            contentDescription = "Average power",
                                            primaryText = avgW?.let { TimeAndFormatUtils.formatPowerW(it) } ?: "—",
                                            accent = tc.power,
                                            available = avgW != null,
                                            highlighted = sortOption == UsageSortOption.AVG_POWER
                                        )
                                    )
                                )
                                add(
                                    listOf(
                                        UsagePipeCell(
                                            icon = Icons.Filled.Wifi,
                                            contentDescription = "Wi-Fi data",
                                            primaryText = appWifi?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                            accent = tc.wifi,
                                            available = appWifi != null,
                                            highlighted = sortOption == UsageSortOption.NETWORK_WIFI
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.CellTower,
                                            contentDescription = "Mobile data",
                                            primaryText = appMob?.let { TimeAndFormatUtils.formatBytes(it) } ?: "—",
                                            accent = tc.mobile,
                                            available = appMob != null,
                                            highlighted = sortOption == UsageSortOption.NETWORK_MOBILE
                                        ),
                                        UsagePipeCell(
                                            icon = Icons.Filled.Timelapse,
                                            contentDescription = "On-battery time",
                                            primaryText = TimeAndFormatUtils.formatDurationSeconds(app.onBatteryForegroundMs),
                                            accent = tc.cyan,
                                            available = app.onBatteryForegroundMs > 0L,
                                            highlighted = sortOption == UsageSortOption.ON_BATTERY_TIME
                                        )
                                    )
                                )
                                if (settings.resourceRankingEnabled && rankingPoints != null) {
                                    add(
                                        listOf(
                                            UsagePipeCell(
                                                icon = Icons.Filled.Apps,
                                                contentDescription = "Sessions",
                                                primaryText = "${app.sessionCount}×",
                                                accent = tc.appForeground,
                                                highlighted = sortOption == UsageSortOption.SESSIONS,
                                                weight = 0.7f
                                            ),
                                            UsagePipeCell(
                                                icon = Icons.Filled.Leaderboard,
                                                contentDescription = "Ranking points",
                                                primaryText = "${ResourceRankingEngine.formatScore(rankingPoints)} pts",
                                                secondaryText = buildList {
                                                    rankedEntry?.rank?.let { add("#$it") }
                                                    rankingSharePct?.let { add(String.format(Locale.US, "%.1f%%", it)) }
                                                }.takeIf { it.isNotEmpty() }?.joinToString(" • "),
                                                accent = tc.appForeground,
                                                highlighted = sortOption == UsageSortOption.RANKING_POINTS,
                                                weight = 1.6f
                                            )
                                        )
                                    )
                                } else {
                                    add(
                                        listOf(
                                            UsagePipeCell(
                                                icon = Icons.Filled.Apps,
                                                contentDescription = "Sessions",
                                                primaryText = "${app.sessionCount}×",
                                                accent = tc.appForeground,
                                                highlighted = sortOption == UsageSortOption.SESSIONS
                                            )
                                        )
                                    )
                                }
                                if (trueBatApp != null) {
                                    add(
                                        listOf(
                                            UsagePipeCell(
                                                icon = Icons.Filled.Verified,
                                                contentDescription = "True Battery Use",
                                                primaryText = "True ${TimeAndFormatUtils.formatMah(trueBatApp.totalMah)}",
                                                secondaryText = "FG ${String.format(Locale.US, "%.1f", trueBatApp.foregroundMah)} / BG ${String.format(Locale.US, "%.1f", trueBatApp.backgroundMah)} • ${trueBatApp.classification}",
                                                accent = tc.trueBattery,
                                                highlighted = sortOption == UsageSortOption.TRUE_BATTERY_MAH
                                            )
                                        )
                                    )
                                }
                            }
                        }

                        UsageAppLeaderboardCard(
                            rank = rank,
                            appName = label,
                            packageName = app.packageName,
                            iconDrawable = viewModel.getAppIcon(app.packageName),
                            starMetric = starMetric,
                            pipeRows = pipeRows,
                            onClick = { onOpenAppDetail(app.packageName) },
                            modifier = Modifier.testTag(
                                if (selectedMetric == UsageMetricFilter.ALL) "all_metric_app_card_$rank"
                                else "by_app_card_${app.packageName}"
                            )
                        )
                        if (screenTimeMode == ScreenTimeDisplayMode.FULL) {
                            val indicator = resolveSortProvenanceIndicator(
                                sortOption = sortOption,
                                app = app,
                                eff = eff,
                                recoveredFgMs = recoveredAppMsInRange[app.packageName] ?: 0L,
                                recoveredSessions = recoveredAppSessionsInRange[app.packageName] ?: 0,
                                measuredTrueMah = trueBatterySplitByPkg.first[app.packageName] ?: 0.0,
                                estimatedTrueMah = trueBatterySplitByPkg.second[app.packageName] ?: 0.0,
                                effectiveCapacityMah = effectiveCapacityMah,
                                fullRankingScore = rankingPoints,
                                measuredRankingScore = measuredRangeRankingByPkg[app.packageName]?.finalScore
                            )
                            if (indicator != null) {
                                Spacer(Modifier.height(4.dp))
                                ProvenanceRatioBar(
                                    measuredValue = indicator.measuredBarValue,
                                    secondaryValue = indicator.extraBarValue,
                                    mode = screenTimeMode,
                                    maxValue = (indicator.measuredBarValue + indicator.extraBarValue).coerceAtLeast(1e-9),
                                    heightDp = 6,
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp)
                                        .testTag("usage_provenance_bar_${sortOption.name.lowercase()}")
                                )
                                Text(
                                    text = indicator.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tc.textMuted,
                                    modifier = Modifier
                                        .padding(horizontal = 12.dp, vertical = 2.dp)
                                        .testTag("usage_provenance_text_${sortOption.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            } else if (modeTab == 1) {
                val resolvedAppLabel = selected24hAppPkg?.let { pkg ->
                    selectable24hApps.firstOrNull { it.packageName == pkg }?.appName ?: viewModel.getAppLabel(pkg)
                }
                twentyFourHourSectionItems(
                    metric = selectedMetric,
                    profile = metricTwentyFourHourProfile,
                    timeline = metricHourlyTimeline,
                    availableDates = available24hDates,
                    selectedDates = selected24hDates,
                    selectedProfileHour = selectedProfileHour,
                    onSelectProfileHour = { h -> selectedProfileHour = if (selectedProfileHour == h) null else h },
                    onToggleDate = viewModel::toggle24hDate,
                    onSelectAllDays = viewModel::selectAll24hDays,
                    onClearDays = viewModel::clear24hDays,
                    onSelectPresetDates = viewModel::select24hPresetDates,
                    onOpenRangeDatePicker = { showRangeDatePicker = true },
                    onOpenAppDetail = onOpenAppDetail,
                    getAppIcon = viewModel::getAppIcon,
                    selectedAppPkg = selected24hAppPkg,
                    selectedAppLabel = resolvedAppLabel,
                    appContribution = selected24hAppContribution?.first,
                    appSummary = selected24hAppContribution?.second,
                    onOpenAppPicker = { show24hAppPicker = true },
                    onClearAppSelection = { viewModel.select24hApp(null) }
                )
            } else if (modeTab == 3) {
                usageInsightsSectionItems(
                    bundle = usageTabInsights,
                    selectedMetric = selectedMetric,
                    selectedCategory = insightsCategory,
                    onSelectCategory = { insightsCategory = it },
                    includeSystemApps = includeSystemApps,
                    onToggleSystemApps = { includeSystemApps = it },
                    onOpenAppDetail = onOpenAppDetail,
                    getAppIcon = viewModel::getAppIcon
                )
            } else if (modeTab == 2) {
                item(key = "usage_hierarchy_card") {
                    TelemetryCard(
                        borderColor = metricAccent.copy(alpha = 0.35f),
                        contentPadding = PaddingValues(15.dp)
                    ) {
                        val (levelTag, breadcrumb) = when (val lvl = hierarchyLevel) {
                            is HierarchyLevel.Lifetime -> "YEARS" to "Lifetime History"
                            is HierarchyLevel.Year -> "MONTHS" to "Lifetime → ${lvl.year}"
                            is HierarchyLevel.Month -> "DAYS" to "${lvl.year} → ${TimeAndFormatUtils.monthName(lvl.month)}"
                            is HierarchyLevel.Day -> "HOURS" to "${lvl.localDate} → Clock Hours"
                            is HierarchyLevel.Hour -> "APPS" to "${lvl.localDate} → %02d:00–%02d:00".format(lvl.hourOfDay, (lvl.hourOfDay + 1) % 24)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(tc.cardElevated)
                                .border(0.8.dp, metricAccent.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                            ) {
                                if (hierarchyLevel !is HierarchyLevel.Lifetime) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(metricAccent.copy(alpha = 0.16f))
                                            .clickable(onClick = viewModel::navigateHierarchyUp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = "Up level",
                                            tint = metricAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else {
                                    Icon(
                                        Icons.Filled.CalendarMonth,
                                        contentDescription = null,
                                        tint = metricAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = breadcrumb,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (hierarchyLevel is HierarchyLevel.Hour) {
                                            "Tap an app to open detailed telemetry"
                                        } else {
                                            "Tap any row to drill down"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tc.textMuted
                                    )
                                }
                            }
                            QualityTag(text = levelTag, accent = metricAccent)
                        }
                        Spacer(Modifier.height(10.dp))

                        when (val lvl = hierarchyLevel) {
                            is HierarchyLevel.Lifetime -> {
                                if (yearlyRows.isEmpty()) {
                                    EmptyTelemetryState(
                                        icon = Icons.Filled.CalendarMonth,
                                        title = "No Historical Years Recorded",
                                        subtitle = "Permanent yearly summaries populate automatically as days accumulate."
                                    )
                                } else {
                                    val maxVal = yearlyRows.maxOfOrNull { yr ->
                                        val yrNet = ((yr.wifiTotalBytes ?: 0L) + (yr.mobileTotalBytes ?: 0L)).toDouble()
                                        when (selectedMetric) {
                                            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> yr.screenOnMs.toDouble()
                                            UsageMetricFilter.BATTERY_USED -> yr.wholeDeviceDischargeMah ?: 0.0
                                            UsageMetricFilter.NETWORK_USED -> yrNet
                                        }
                                    }?.coerceAtLeast(1.0) ?: 1.0

                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        yearlyRows.forEach { yr ->
                                            val yrNet = if (yr.wifiTotalBytes == null && yr.mobileTotalBytes == null) null
                                            else (yr.wifiTotalBytes ?: 0L) + (yr.mobileTotalBytes ?: 0L)
                                            val rowVal = when (selectedMetric) {
                                                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> yr.screenOnMs.toDouble()
                                                UsageMetricFilter.BATTERY_USED -> yr.wholeDeviceDischargeMah ?: 0.0
                                                UsageMetricFilter.NETWORK_USED -> (yrNet ?: 0L).toDouble()
                                            }
                                            val (trail, pipeCells) = when (selectedMetric) {
                                                UsageMetricFilter.TIME ->
                                                    TimeAndFormatUtils.formatDurationSeconds(yr.screenOnMs) to listOf(
                                                        UsagePipeCell(Icons.Filled.CalendarMonth, "Active days", "${yr.activeDays}d", accent = tc.cyan),
                                                        UsagePipeCell(Icons.Filled.Apps, "App foreground", TimeAndFormatUtils.formatDurationSeconds(yr.combinedAppForegroundMs), accent = tc.appForeground)
                                                    )
                                                UsageMetricFilter.BATTERY_USED ->
                                                    TimeAndFormatUtils.formatMah(yr.wholeDeviceDischargeMah) to listOf(
                                                        UsagePipeCell(Icons.Filled.CalendarMonth, "Active days", "${yr.activeDays}d", accent = tc.amber),
                                                        UsagePipeCell(Icons.Filled.ElectricBolt, "Energy", TimeAndFormatUtils.formatEnergyJ(yr.totalEnergyJ), accent = tc.amber, available = yr.totalEnergyJ != null)
                                                    )
                                                UsageMetricFilter.NETWORK_USED ->
                                                    TimeAndFormatUtils.formatBytes(yrNet) to listOf(
                                                        UsagePipeCell(Icons.Filled.CalendarMonth, "Active days", "${yr.activeDays}d", accent = tc.networkTotal),
                                                        UsagePipeCell(Icons.Filled.Wifi, "Wi-Fi", TimeAndFormatUtils.formatBytes(yr.wifiTotalBytes), accent = tc.wifi, available = yr.wifiTotalBytes != null),
                                                        UsagePipeCell(Icons.Filled.CellTower, "Mobile", TimeAndFormatUtils.formatBytes(yr.mobileTotalBytes), accent = tc.mobile, available = yr.mobileTotalBytes != null)
                                                    )
                                                UsageMetricFilter.ALL ->
                                                    TimeAndFormatUtils.formatDurationSeconds(yr.screenOnMs) to listOf(
                                                        UsagePipeCell(Icons.Filled.CalendarMonth, "Active days", "${yr.activeDays}d", accent = tc.cyan),
                                                        UsagePipeCell(Icons.Filled.BatteryStd, "Battery", TimeAndFormatUtils.formatMah(yr.wholeDeviceDischargeMah), accent = tc.amber, available = yr.wholeDeviceDischargeMah != null),
                                                        UsagePipeCell(Icons.Filled.DataUsage, "Network", TimeAndFormatUtils.formatBytes(yrNet), accent = tc.networkTotal, available = yrNet != null)
                                                    )
                                            }
                                            UsageHierarchyPipeCard(
                                                badgeText = yr.year.toString().takeLast(2),
                                                title = "${yr.year}",
                                                starValue = trail,
                                                pipeCells = pipeCells,
                                                progressFraction = (rowVal / maxVal).toFloat().coerceIn(0f, 1f),
                                                accent = metricAccent,
                                                onClick = { viewModel.navigateHierarchy(HierarchyLevel.Year(yr.year)) }
                                            )
                                        }
                                    }
                                }
                            }

                            is HierarchyLevel.Year -> {
                                val months by viewModel.observeMonthlySummaries(lvl.year).collectAsStateWithLifecycle(emptyList())
                                val maxVal = months.maxOfOrNull { m ->
                                    val mNet = ((m.wifiTotalBytes ?: 0L) + (m.mobileTotalBytes ?: 0L)).toDouble()
                                    when (selectedMetric) {
                                        UsageMetricFilter.TIME, UsageMetricFilter.ALL -> m.screenOnMs.toDouble()
                                        UsageMetricFilter.BATTERY_USED -> m.wholeDeviceDischargeMah ?: 0.0
                                        UsageMetricFilter.NETWORK_USED -> mNet
                                    }
                                }?.coerceAtLeast(1.0) ?: 1.0

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    months.forEach { m ->
                                        val mNet = if (m.wifiTotalBytes == null && m.mobileTotalBytes == null) null
                                        else (m.wifiTotalBytes ?: 0L) + (m.mobileTotalBytes ?: 0L)
                                        val rowVal = when (selectedMetric) {
                                            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> m.screenOnMs.toDouble()
                                            UsageMetricFilter.BATTERY_USED -> m.wholeDeviceDischargeMah ?: 0.0
                                            UsageMetricFilter.NETWORK_USED -> (mNet ?: 0L).toDouble()
                                        }
                                        val (trail, pipeCells) = when (selectedMetric) {
                                            UsageMetricFilter.TIME ->
                                                TimeAndFormatUtils.formatDurationSeconds(m.screenOnMs) to listOf(
                                                    UsagePipeCell(Icons.Filled.CalendarMonth, "Active days", "${m.activeDays}d", accent = tc.cyan),
                                                    UsagePipeCell(Icons.Filled.Apps, "App foreground", TimeAndFormatUtils.formatDurationSeconds(m.combinedAppForegroundMs), accent = tc.appForeground)
                                                )
                                            UsageMetricFilter.BATTERY_USED ->
                                                TimeAndFormatUtils.formatMah(m.wholeDeviceDischargeMah) to listOf(
                                                    UsagePipeCell(Icons.Filled.CalendarMonth, "Active days", "${m.activeDays}d", accent = tc.amber),
                                                    UsagePipeCell(Icons.Filled.ElectricBolt, "Energy", TimeAndFormatUtils.formatEnergyJ(m.totalEnergyJ), accent = tc.amber, available = m.totalEnergyJ != null)
                                                )
                                            UsageMetricFilter.NETWORK_USED ->
                                                TimeAndFormatUtils.formatBytes(mNet) to listOf(
                                                    UsagePipeCell(Icons.Filled.CalendarMonth, "Active days", "${m.activeDays}d", accent = tc.networkTotal),
                                                    UsagePipeCell(Icons.Filled.Wifi, "Wi-Fi", TimeAndFormatUtils.formatBytes(m.wifiTotalBytes), accent = tc.wifi, available = m.wifiTotalBytes != null),
                                                    UsagePipeCell(Icons.Filled.CellTower, "Mobile", TimeAndFormatUtils.formatBytes(m.mobileTotalBytes), accent = tc.mobile, available = m.mobileTotalBytes != null)
                                                )
                                            UsageMetricFilter.ALL ->
                                                TimeAndFormatUtils.formatDurationSeconds(m.screenOnMs) to listOf(
                                                    UsagePipeCell(Icons.Filled.CalendarMonth, "Active days", "${m.activeDays}d", accent = tc.cyan),
                                                    UsagePipeCell(Icons.Filled.BatteryStd, "Battery", TimeAndFormatUtils.formatMah(m.wholeDeviceDischargeMah), accent = tc.amber, available = m.wholeDeviceDischargeMah != null),
                                                    UsagePipeCell(Icons.Filled.DataUsage, "Network", TimeAndFormatUtils.formatBytes(mNet), accent = tc.networkTotal, available = mNet != null)
                                                )
                                        }
                                        val monthName = TimeAndFormatUtils.monthName(m.month)
                                        UsageHierarchyPipeCard(
                                            badgeText = monthName.take(3).uppercase(Locale.US),
                                            title = monthName,
                                            starValue = trail,
                                            pipeCells = pipeCells,
                                            progressFraction = (rowVal / maxVal).toFloat().coerceIn(0f, 1f),
                                            accent = metricAccent,
                                            onClick = { viewModel.navigateHierarchy(HierarchyLevel.Month(m.year, m.month)) }
                                        )
                                    }
                                }
                            }

                            is HierarchyLevel.Month -> {
                                val days by viewModel.observeDailySummariesForMonth(lvl.year, lvl.month)
                                    .collectAsStateWithLifecycle(emptyList())
                                val maxVal = days.maxOfOrNull { d ->
                                    val dNet = ((d.wifiRxBytes ?: 0L) + (d.wifiTxBytes ?: 0L) + (d.mobileRxBytes ?: 0L) + (d.mobileTxBytes ?: 0L)).toDouble()
                                    val dBat = listOfNotNull(d.wholeDeviceDischargeMah, d.appAttributedMah).maxOrNull() ?: 0.0
                                    when (selectedMetric) {
                                        UsageMetricFilter.TIME, UsageMetricFilter.ALL -> d.screenOnMs.toDouble()
                                        UsageMetricFilter.BATTERY_USED -> dBat
                                        UsageMetricFilter.NETWORK_USED -> dNet
                                    }
                                }?.coerceAtLeast(1.0) ?: 1.0

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    days.forEach { d ->
                                        val dWifi = if (d.wifiRxBytes == null && d.wifiTxBytes == null) null else (d.wifiRxBytes ?: 0L) + (d.wifiTxBytes ?: 0L)
                                        val dMob = if (d.mobileRxBytes == null && d.mobileTxBytes == null) null else (d.mobileRxBytes ?: 0L) + (d.mobileTxBytes ?: 0L)
                                        val dNet = if (dWifi == null && dMob == null) null else (dWifi ?: 0L) + (dMob ?: 0L)
                                        val dBat = listOfNotNull(d.wholeDeviceDischargeMah, d.appAttributedMah).maxOrNull()
                                        val rowVal = when (selectedMetric) {
                                            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> d.screenOnMs.toDouble()
                                            UsageMetricFilter.BATTERY_USED -> dBat ?: 0.0
                                            UsageMetricFilter.NETWORK_USED -> (dNet ?: 0L).toDouble()
                                        }
                                        val (trail, pipeCells) = when (selectedMetric) {
                                            UsageMetricFilter.TIME ->
                                                TimeAndFormatUtils.formatDurationSeconds(d.screenOnMs) to listOf(
                                                    UsagePipeCell(Icons.Filled.Apps, "Apps used", "${d.appsUsedCount} apps", accent = tc.appForeground),
                                                    UsagePipeCell(Icons.Filled.Schedule, "App foreground", TimeAndFormatUtils.formatDurationSeconds(d.combinedAppForegroundMs), accent = tc.cyan)
                                                )
                                            UsageMetricFilter.BATTERY_USED ->
                                                TimeAndFormatUtils.formatMah(dBat) to listOf(
                                                    UsagePipeCell(Icons.Filled.Apps, "App attributed", TimeAndFormatUtils.formatMah(d.appAttributedMah), accent = tc.appForeground, available = d.appAttributedMah != null),
                                                    UsagePipeCell(Icons.Filled.ElectricBolt, "Energy", TimeAndFormatUtils.formatEnergyJ(d.totalEnergyJ), accent = tc.amber, available = d.totalEnergyJ != null)
                                                )
                                            UsageMetricFilter.NETWORK_USED ->
                                                TimeAndFormatUtils.formatBytes(dNet) to listOf(
                                                    UsagePipeCell(Icons.Filled.Wifi, "Wi-Fi", TimeAndFormatUtils.formatBytes(dWifi), accent = tc.wifi, available = dWifi != null),
                                                    UsagePipeCell(Icons.Filled.CellTower, "Mobile", TimeAndFormatUtils.formatBytes(dMob), accent = tc.mobile, available = dMob != null)
                                                )
                                            UsageMetricFilter.ALL ->
                                                TimeAndFormatUtils.formatDurationSeconds(d.screenOnMs) to listOf(
                                                    UsagePipeCell(Icons.Filled.BatteryStd, "Battery", TimeAndFormatUtils.formatMah(dBat), accent = tc.amber, available = dBat != null),
                                                    UsagePipeCell(Icons.Filled.DataUsage, "Network", TimeAndFormatUtils.formatBytes(dNet), accent = tc.networkTotal, available = dNet != null),
                                                    UsagePipeCell(Icons.Filled.Apps, "Apps", "${d.appsUsedCount} apps", accent = tc.appForeground)
                                                )
                                        }
                                        UsageHierarchyPipeCard(
                                            badgeText = d.localDate.takeLast(2),
                                            title = d.localDate,
                                            starValue = trail,
                                            pipeCells = pipeCells,
                                            progressFraction = (rowVal / maxVal).toFloat().coerceIn(0f, 1f),
                                            accent = metricAccent,
                                            onClick = {
                                                viewModel.navigateHierarchy(HierarchyLevel.Day(d.localDate))
                                            }
                                        )
                                    }
                                }
                            }

                            is HierarchyLevel.Day -> {
                                val hours by viewModel.observeHourlyForDay(lvl.localDate).collectAsStateWithLifecycle(emptyList())
                                if (hours.isEmpty()) {
                                    Text("No hourly records for ${lvl.localDate}.", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                                } else {
                                    val maxVal = hours.maxOfOrNull { h ->
                                        val hNet = ((h.wifiRxBytes ?: 0L) + (h.wifiTxBytes ?: 0L) + (h.mobileRxBytes ?: 0L) + (h.mobileTxBytes ?: 0L)).toDouble()
                                        val hBat = listOfNotNull(h.wholeDeviceDischargeMah, h.appAttributedMah).maxOrNull() ?: 0.0
                                        when (selectedMetric) {
                                            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> h.screenOnMs.toDouble()
                                            UsageMetricFilter.BATTERY_USED -> hBat
                                            UsageMetricFilter.NETWORK_USED -> hNet
                                        }
                                    }?.coerceAtLeast(1.0) ?: 1.0

                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        hours.forEach { h ->
                                            val hWifi = if (h.wifiRxBytes == null && h.wifiTxBytes == null) null else (h.wifiRxBytes ?: 0L) + (h.wifiTxBytes ?: 0L)
                                            val hMob = if (h.mobileRxBytes == null && h.mobileTxBytes == null) null else (h.mobileRxBytes ?: 0L) + (h.mobileTxBytes ?: 0L)
                                            val hNet = if (hWifi == null && hMob == null) null else (hWifi ?: 0L) + (hMob ?: 0L)
                                            val hBat = listOfNotNull(h.wholeDeviceDischargeMah, h.appAttributedMah).maxOrNull()
                                            val rowVal = when (selectedMetric) {
                                                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> h.screenOnMs.toDouble()
                                                UsageMetricFilter.BATTERY_USED -> hBat ?: 0.0
                                                UsageMetricFilter.NETWORK_USED -> (hNet ?: 0L).toDouble()
                                            }
                                            val (trail, pipeCells) = when (selectedMetric) {
                                                UsageMetricFilter.TIME ->
                                                    TimeAndFormatUtils.formatDurationSeconds(h.screenOnMs) to listOf(
                                                        UsagePipeCell(Icons.Filled.DarkMode, "Screen-off", TimeAndFormatUtils.formatDurationSeconds(h.screenOffMs), accent = tc.screenOff)
                                                    )
                                                UsageMetricFilter.BATTERY_USED ->
                                                    TimeAndFormatUtils.formatMah(hBat) to listOf(
                                                        UsagePipeCell(Icons.Filled.Apps, "App battery", TimeAndFormatUtils.formatMah(h.appAttributedMah), accent = tc.appForeground, available = h.appAttributedMah != null),
                                                        UsagePipeCell(Icons.Filled.DarkMode, "Screen-off battery", TimeAndFormatUtils.formatMah(h.screenOffDischargeMah), accent = tc.screenOff, available = h.screenOffDischargeMah != null)
                                                    )
                                                UsageMetricFilter.NETWORK_USED ->
                                                    TimeAndFormatUtils.formatBytes(hNet) to listOf(
                                                        UsagePipeCell(Icons.Filled.Wifi, "Wi-Fi", TimeAndFormatUtils.formatBytes(hWifi), accent = tc.wifi, available = hWifi != null),
                                                        UsagePipeCell(Icons.Filled.CellTower, "Mobile", TimeAndFormatUtils.formatBytes(hMob), accent = tc.mobile, available = hMob != null)
                                                    )
                                                UsageMetricFilter.ALL ->
                                                    TimeAndFormatUtils.formatDurationSeconds(h.screenOnMs) to listOf(
                                                        UsagePipeCell(Icons.Filled.BatteryStd, "Battery", TimeAndFormatUtils.formatMah(hBat), accent = tc.amber, available = hBat != null),
                                                        UsagePipeCell(Icons.Filled.DataUsage, "Network", TimeAndFormatUtils.formatBytes(hNet), accent = tc.networkTotal, available = hNet != null)
                                                    )
                                            }
                                            UsageHierarchyPipeCard(
                                                badgeText = "%02d".format(h.hourOfDay),
                                                title = "%02d:00 – %02d:00".format(h.hourOfDay, (h.hourOfDay + 1) % 24),
                                                starValue = trail,
                                                pipeCells = pipeCells,
                                                progressFraction = (rowVal / maxVal).toFloat().coerceIn(0f, 1f),
                                                accent = metricAccent,
                                                onClick = {
                                                    viewModel.navigateHierarchy(
                                                        HierarchyLevel.Hour(lvl.localDate, h.hourStartEpoch, h.hourOfDay)
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            is HierarchyLevel.Hour -> {
                                val sortedHourApps = remember(selectedHourApps, selectedMetric) {
                                    when (selectedMetric) {
                                        UsageMetricFilter.TIME ->
                                            selectedHourApps.filter { it.totalForegroundMs > 0L }.sortedByDescending { it.totalForegroundMs }
                                        UsageMetricFilter.BATTERY_USED ->
                                            selectedHourApps.filter { (it.attributedMah ?: 0.0) > 0.0 }.sortedByDescending { it.attributedMah ?: 0.0 }
                                        UsageMetricFilter.NETWORK_USED ->
                                            selectedHourApps.filter {
                                                (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) +
                                                    (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L) > 0L
                                            }.sortedByDescending {
                                                (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) +
                                                    (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L)
                                            }
                                        UsageMetricFilter.ALL ->
                                            selectedHourApps.filter {
                                                it.totalForegroundMs > 0L ||
                                                    (it.attributedMah ?: 0.0) > 0.0 ||
                                                    ((it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) +
                                                        (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L)) > 0L
                                            }.sortedWith(
                                                compareByDescending<com.example.data.db.HourlyAppAggregateEntity> { it.totalForegroundMs }
                                                    .thenByDescending { it.attributedMah ?: 0.0 }
                                                    .thenByDescending {
                                                        (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) +
                                                            (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L)
                                                    }
                                            )
                                    }
                                }
                                if (sortedHourApps.isEmpty()) {
                                    Text(
                                        text = when (selectedMetric) {
                                            UsageMetricFilter.TIME -> "No individual app foreground buckets recorded in this hour."
                                            UsageMetricFilter.BATTERY_USED -> "No individual app battery consumption recorded in this hour."
                                            UsageMetricFilter.NETWORK_USED -> "No individual app network traffic recorded in this hour."
                                            UsageMetricFilter.ALL -> "No individual app usage, battery, or network recorded in this hour."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tc.textMuted
                                    )
                                } else {
                                    val maxVal = sortedHourApps.maxOfOrNull { a ->
                                        val aNet = ((a.wifiRxBytes ?: 0L) + (a.wifiTxBytes ?: 0L) + (a.mobileRxBytes ?: 0L) + (a.mobileTxBytes ?: 0L)).toDouble()
                                        when (selectedMetric) {
                                            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> a.totalForegroundMs.toDouble()
                                            UsageMetricFilter.BATTERY_USED -> a.attributedMah ?: 0.0
                                            UsageMetricFilter.NETWORK_USED -> aNet
                                        }
                                    }?.coerceAtLeast(1.0) ?: 1.0

                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        sortedHourApps.forEachIndexed { idx, a ->
                                            val lbl = viewModel.getAppLabel(a.packageName)
                                            val aWifi = if (a.wifiRxBytes == null && a.wifiTxBytes == null) null else (a.wifiRxBytes ?: 0L) + (a.wifiTxBytes ?: 0L)
                                            val aMob = if (a.mobileRxBytes == null && a.mobileTxBytes == null) null else (a.mobileRxBytes ?: 0L) + (a.mobileTxBytes ?: 0L)
                                            val aNet = if (aWifi == null && aMob == null) null else (aWifi ?: 0L) + (aMob ?: 0L)
                                            val aAvgW = BatteryMathEngine.computeAveragePowerWatts(a.attributedEnergyJ, a.onBatteryForegroundMs)
                                            val rowVal = when (selectedMetric) {
                                                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> a.totalForegroundMs.toDouble()
                                                UsageMetricFilter.BATTERY_USED -> a.attributedMah ?: 0.0
                                                UsageMetricFilter.NETWORK_USED -> (aNet ?: 0L).toDouble()
                                            }
                                            val (trail, pipeCells) = when (selectedMetric) {
                                                UsageMetricFilter.TIME ->
                                                    TimeAndFormatUtils.formatDurationSeconds(a.totalForegroundMs) to listOf(
                                                        UsagePipeCell(Icons.Filled.BatteryStd, "On-battery", TimeAndFormatUtils.formatDurationSeconds(a.onBatteryForegroundMs), accent = tc.amber),
                                                        UsagePipeCell(Icons.Filled.Apps, "Sessions", "${a.sessionCount}×", accent = tc.appForeground)
                                                    )
                                                UsageMetricFilter.BATTERY_USED ->
                                                    TimeAndFormatUtils.formatMah(a.attributedMah) to listOf(
                                                        UsagePipeCell(Icons.Filled.ElectricBolt, "Energy", TimeAndFormatUtils.formatEnergyJ(a.attributedEnergyJ), accent = tc.amber, available = a.attributedEnergyJ != null),
                                                        UsagePipeCell(Icons.Filled.Bolt, "Avg power", TimeAndFormatUtils.formatPowerW(aAvgW), accent = tc.power, available = aAvgW != null)
                                                    )
                                                UsageMetricFilter.NETWORK_USED ->
                                                    TimeAndFormatUtils.formatBytes(aNet) to listOf(
                                                        UsagePipeCell(Icons.Filled.Wifi, "Wi-Fi", TimeAndFormatUtils.formatBytes(aWifi), accent = tc.wifi, available = aWifi != null),
                                                        UsagePipeCell(Icons.Filled.CellTower, "Mobile", TimeAndFormatUtils.formatBytes(aMob), accent = tc.mobile, available = aMob != null)
                                                    )
                                                UsageMetricFilter.ALL ->
                                                    TimeAndFormatUtils.formatDurationSeconds(a.totalForegroundMs) to listOf(
                                                        UsagePipeCell(Icons.Filled.BatteryStd, "Battery", TimeAndFormatUtils.formatMah(a.attributedMah), accent = tc.amber, available = a.attributedMah != null),
                                                        UsagePipeCell(Icons.Filled.DataUsage, "Network", TimeAndFormatUtils.formatBytes(aNet), accent = tc.networkTotal, available = aNet != null),
                                                        UsagePipeCell(Icons.Filled.Apps, "Sessions", "${a.sessionCount}×", accent = tc.appForeground)
                                                    )
                                            }
                                            UsageHierarchyPipeCard(
                                                badgeText = "#${idx + 1}",
                                                title = lbl,
                                                starValue = trail,
                                                pipeCells = pipeCells,
                                                progressFraction = (rowVal / maxVal).toFloat().coerceIn(0f, 1f),
                                                accent = metricAccent,
                                                onClick = { onOpenAppDetail(a.packageName) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // CUSTOM RESOURCE-BASED APP RANKING SYSTEM
                item(key = "ranking_toggle_header") {
                    val activeProfName = (rankingUiState as? ResourceRankingUiState.Enabled)?.let { st ->
                        st.profiles.firstOrNull { it.id == st.activeProfileId }?.name
                    }
                    ResourceRankingToggleCard(
                        enabled = settings.resourceRankingEnabled,
                        activeProfileName = activeProfName,
                        onToggle = viewModel::setResourceRankingEnabled
                    )
                }

                when (val rState = rankingUiState) {
                    is ResourceRankingUiState.Disabled -> {
                        item(key = "ranking_disabled") {
                            ResourceRankingDisabledCard(
                                onEnable = { viewModel.setResourceRankingEnabled(true) }
                            )
                        }
                    }

                    is ResourceRankingUiState.Enabled -> {
                        item(key = "ranking_config") {
                            ResourceRankingProfilesAndFormulaCard(
                                coefficients = rState.coefficients,
                                activeProfileId = rState.activeProfileId,
                                profiles = rState.profiles,
                                onSelectProfile = viewModel::selectRankingProfile,
                                onSaveCustomProfile = viewModel::saveCustomRankingProfile,
                                onDeleteCustomProfile = viewModel::deleteCustomRankingProfile,
                                onUpdateCoefficients = viewModel::updateRankingCoefficients,
                                onRestoreDefaults = viewModel::restoreDefaultRankingCoefficients
                            )
                        }

                        item(key = "ranking_filters") {
                            ResourceRankingFilterAndControlsCard(
                                period = rState.period,
                                includeSystemApps = rState.includeSystemApps,
                                searchQuery = rState.searchQuery,
                                totalRankedCount = rState.rankedApps.size,
                                onSelectPeriod = viewModel::selectRankingPeriod,
                                onToggleIncludeSystem = viewModel::setRankingIncludeSystem,
                                onSearchQueryChange = viewModel::setRankingSearchQuery
                            )
                        }

                        item(key = "ranking_champions_and_achievements") {
                            ResourceChampionsAndAchievementsCard(
                                periodLabel = rState.period.label,
                                champions = rState.champions,
                                achievements = rState.achievements,
                                iconResolver = viewModel::getAppIcon,
                                onOpenAppDetail = onOpenAppDetail
                            )
                        }

                        if (rState.rankedApps.isEmpty()) {
                            item(key = "ranking_leaderboard_empty") {
                                TelemetryCard {
                                    EmptyTelemetryState(
                                        icon = Icons.Filled.Leaderboard,
                                        title = "No Ranked Apps In ${rState.period.label}",
                                        subtitle = "No recorded app screen-time, battery energy, or network usage matched your active period or search filter."
                                    )
                                }
                            }
                        } else {
                            val topScore = rState.rankedApps.firstOrNull()?.finalScore ?: 0.0
                            itemsIndexed(
                                items = rState.rankedApps,
                                key = { _, entry -> "rank_${entry.packageName}" }
                            ) { _, entry ->
                                RankedAppLeaderboardCard(
                                    entry = entry,
                                    coefficients = rState.coefficients,
                                    topScore = topScore,
                                    iconDrawable = viewModel.getAppIcon(entry.packageName),
                                    onClick = { onOpenAppDetail(entry.packageName) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showRangeDatePicker) {
        val defaultStart = available24hDates.lastOrNull() ?: todayStr
        val defaultEnd = available24hDates.firstOrNull() ?: todayStr
        TimelineDateRangePickerDialog(
            initialStartDate = defaultStart,
            initialEndDate = defaultEnd,
            onDismiss = { showRangeDatePicker = false },
            onConfirmRange = viewModel::select24hDateRange
        )
    }

    if (show24hAppPicker) {
        val participatingDays = if (metricTwentyFourHourProfile.detailedHourlyDaysCount + metricTwentyFourHourProfile.dailyOnlyDatesCount == 0) {
            0
        } else {
            metricTwentyFourHourProfile.totalCalendarDays
        }
        AppContributionPickerSheet(
            metric = selectedMetric,
            participatingDaysCount = participatingDays,
            apps = selectable24hApps,
            selectedPackageName = selected24hAppPkg,
            getAppIcon = viewModel::getAppIcon,
            onSelectApp = { pkg -> viewModel.select24hApp(pkg) },
            onDismiss = { show24hAppPicker = false }
        )
    }

    if (showModeSheet) {
        ScreenTimeModeBottomSheet(
            mode = screenTimeMode,
            overview = recoveryOverview,
            onSelectMode = viewModel::setScreenTimeDisplayMode,
            onOpenHelp = {
                showModeSheet = false
                showRecoveryHelp = true
            },
            onDismiss = { showModeSheet = false }
        )
    }

    if (showRecoveryHelp) {
        RecoveredScreenTimeHelpDialog(onDismiss = { showRecoveryHelp = false })
    }
}

private data class MetricShareSlice(
    val label: String,
    val formattedValue: String,
    val percent: Double,
    val color: Color
)

@Composable
private fun MetricDistributionCard(
    primarySortLabel: String,
    isRateMetric: Boolean,
    accent: Color,
    slices: List<MetricShareSlice>
) {
    val tc = LocalTelemetryColors.current
    val topSumPct = slices.sumOf { it.percent }.coerceIn(0.0, 100.0)
    val othersPct = if (isRateMetric) 0.0 else (100.0 - topSumPct).coerceAtLeast(0.0)

    TelemetryCard(contentPadding = PaddingValues(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Top Apps — $primarySortLabel",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            QualityTag(
                text = if (isRateMetric) "Top ${slices.size}" else String.format(Locale.US, "Top %.1f%%", topSumPct),
                accent = accent
            )
        }
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(tc.cardBorder.copy(alpha = 0.45f))
                .border(0.6.dp, tc.cardBorder, RoundedCornerShape(50))
        ) {
            slices.forEach { s ->
                val weight = (s.percent / 100.0).toFloat().coerceAtLeast(0.01f)
                Box(
                    modifier = Modifier
                        .weight(weight)
                        .fillMaxHeight()
                        .background(s.color)
                )
            }
            if (othersPct > 0.5) {
                Box(
                    modifier = Modifier
                        .weight((othersPct / 100.0).toFloat())
                        .fillMaxHeight()
                        .background(tc.textMuted.copy(alpha = 0.25f))
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            slices.forEachIndexed { idx, s ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LegendDot(color = s.color, label = "#${idx + 1} ${s.label}")
                    }
                    Text(
                        text = if (isRateMetric) {
                            s.formattedValue
                        } else {
                            "${s.formattedValue} (${String.format(Locale.US, "%.1f%%", s.percent)})"
                        },
                        style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        color = s.color,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun appWifiBytes(row: AppUsageSummaryRow): Long? {
    if (row.wifiRxBytes == null && row.wifiTxBytes == null) return null
    return (row.wifiRxBytes ?: 0L) + (row.wifiTxBytes ?: 0L)
}

private fun appMobileBytes(row: AppUsageSummaryRow): Long? {
    if (row.mobileRxBytes == null && row.mobileTxBytes == null) return null
    return (row.mobileRxBytes ?: 0L) + (row.mobileTxBytes ?: 0L)
}

private fun appTotalNetBytes(row: AppUsageSummaryRow): Long? {
    val w = appWifiBytes(row)
    val m = appMobileBytes(row)
    if (w == null && m == null) return null
    return (w ?: 0L) + (m ?: 0L)
}

internal data class SortProvenanceIndicator(
    val measuredBarValue: Double,
    val extraBarValue: Double,
    val label: String
)

internal fun resolveSortProvenanceIndicator(
    sortOption: UsageSortOption,
    app: AppUsageSummaryRow,
    eff: EffectiveAppUsageSummary?,
    recoveredFgMs: Long,
    recoveredSessions: Int,
    measuredTrueMah: Double,
    estimatedTrueMah: Double,
    effectiveCapacityMah: Double,
    fullRankingScore: Double?,
    measuredRankingScore: Double?
): SortProvenanceIndicator? = when (sortOption) {
    UsageSortOption.FOREGROUND_TIME -> {
        val mMs = eff?.measuredForegroundMs ?: app.totalForegroundMs
        val recMs = maxOf(eff?.estimatedForegroundMs ?: 0L, recoveredFgMs)
        if (recMs <= 0L) null else SortProvenanceIndicator(
            measuredBarValue = mMs.toDouble(),
            extraBarValue = recMs.toDouble(),
            label = "Measured ${TimeAndFormatUtils.formatDurationSeconds(mMs)} + Recovered ${TimeAndFormatUtils.formatDurationSeconds(recMs)}"
        )
    }
    UsageSortOption.ON_BATTERY_TIME -> {
        val mMs = eff?.measuredOnBatteryForegroundMs ?: app.onBatteryForegroundMs
        val recMs = eff?.estimatedOnBatteryForegroundMs ?: 0L
        if (recMs <= 0L) null else SortProvenanceIndicator(
            measuredBarValue = mMs.toDouble(),
            extraBarValue = recMs.toDouble(),
            label = "Measured ${TimeAndFormatUtils.formatDurationSeconds(mMs)} + Recovered ${TimeAndFormatUtils.formatDurationSeconds(recMs)}"
        )
    }
    UsageSortOption.SESSIONS -> {
        val mSess = eff?.measuredSessionCount ?: app.sessionCount
        val recSess = maxOf(eff?.estimatedSessionCount ?: 0, recoveredSessions)
        if (recSess <= 0) null else SortProvenanceIndicator(
            measuredBarValue = mSess.toDouble(),
            extraBarValue = recSess.toDouble(),
            label = "Measured ${mSess}× + Recovered ${recSess}×"
        )
    }
    UsageSortOption.BATTERY_MAH -> {
        val mMah = (eff?.measuredMah ?: 0.0).coerceAtLeast(0.0)
        val estMah = (eff?.estimatedMah ?: 0.0).coerceAtLeast(0.0)
        if (estMah <= 0.005) null else SortProvenanceIndicator(
            measuredBarValue = mMah,
            extraBarValue = estMah,
            label = "Measured ${TimeAndFormatUtils.formatMah(mMah)} + Estimated ${TimeAndFormatUtils.formatMah(estMah)}"
        )
    }
    UsageSortOption.TRUE_BATTERY_MAH -> {
        val mMah = measuredTrueMah.coerceAtLeast(0.0)
        val estMah = estimatedTrueMah.coerceAtLeast(0.0)
        if (estMah <= 0.005) null else SortProvenanceIndicator(
            measuredBarValue = mMah,
            extraBarValue = estMah,
            label = "Measured ${TimeAndFormatUtils.formatMah(mMah)} + Estimated ${TimeAndFormatUtils.formatMah(estMah)}"
        )
    }
    UsageSortOption.BATTERY_RATE -> {
        val mMah = (eff?.measuredMah ?: 0.0).coerceAtLeast(0.0)
        val estMah = (eff?.estimatedMah ?: 0.0).coerceAtLeast(0.0)
        if (estMah <= 0.005) null else {
            val mRate = BatteryMathEngine.computeAppBatteryRatePctPerHr(
                attributedMah = eff?.measuredMah,
                onBatteryForegroundMs = eff?.measuredOnBatteryForegroundMs ?: 0L,
                effectiveCapacityMah = effectiveCapacityMah
            )
            val estRate = BatteryMathEngine.computeAppBatteryRatePctPerHr(
                attributedMah = eff?.estimatedMah,
                onBatteryForegroundMs = eff?.estimatedOnBatteryForegroundMs ?: 0L,
                effectiveCapacityMah = effectiveCapacityMah
            )
            val lbl = when {
                mRate != null && estRate != null ->
                    "Measured ${TimeAndFormatUtils.formatPctPerHour(mRate)} · Estimated ${TimeAndFormatUtils.formatPctPerHour(estRate)}"
                estRate != null ->
                    "Estimated ${TimeAndFormatUtils.formatPctPerHour(estRate)}"
                else ->
                    "Measured ${TimeAndFormatUtils.formatMah(mMah)} + Estimated ${TimeAndFormatUtils.formatMah(estMah)}"
            }
            SortProvenanceIndicator(
                measuredBarValue = mMah,
                extraBarValue = estMah,
                label = lbl
            )
        }
    }
    UsageSortOption.ENERGY_J -> {
        val mJ = (eff?.measuredEnergyJ ?: 0.0).coerceAtLeast(0.0)
        val estJ = (eff?.estimatedEnergyJ ?: 0.0).coerceAtLeast(0.0)
        if (estJ <= 0.01) null else SortProvenanceIndicator(
            measuredBarValue = mJ,
            extraBarValue = estJ,
            label = "Measured ${TimeAndFormatUtils.formatEnergyJ(mJ)} + Estimated ${TimeAndFormatUtils.formatEnergyJ(estJ)}"
        )
    }
    UsageSortOption.AVG_POWER -> {
        val mJ = (eff?.measuredEnergyJ ?: 0.0).coerceAtLeast(0.0)
        val estJ = (eff?.estimatedEnergyJ ?: 0.0).coerceAtLeast(0.0)
        if (estJ <= 0.01) null else {
            val mPower = BatteryMathEngine.computeAveragePowerWatts(
                totalEnergyJ = eff?.measuredEnergyJ,
                onBatteryMs = eff?.measuredOnBatteryForegroundMs ?: 0L
            )
            val estPower = BatteryMathEngine.computeAveragePowerWatts(
                totalEnergyJ = eff?.estimatedEnergyJ,
                onBatteryMs = eff?.estimatedOnBatteryForegroundMs ?: 0L
            )
            val lbl = when {
                mPower != null && estPower != null ->
                    "Measured ${TimeAndFormatUtils.formatPowerW(mPower)} · Estimated ${TimeAndFormatUtils.formatPowerW(estPower)}"
                estPower != null ->
                    "Estimated ${TimeAndFormatUtils.formatPowerW(estPower)}"
                else ->
                    "Measured ${TimeAndFormatUtils.formatEnergyJ(mJ)} + Estimated ${TimeAndFormatUtils.formatEnergyJ(estJ)}"
            }
            SortProvenanceIndicator(
                measuredBarValue = mJ,
                extraBarValue = estJ,
                label = lbl
            )
        }
    }
    UsageSortOption.NETWORK_TOTAL -> {
        val mBytes = ((eff?.measuredWifiBytes ?: 0L) + (eff?.measuredMobileBytes ?: 0L)).coerceAtLeast(0L)
        val recBytes = ((eff?.estimatedWifiBytes ?: 0L) + (eff?.estimatedMobileBytes ?: 0L)).coerceAtLeast(0L)
        if (recBytes <= 0L) null else SortProvenanceIndicator(
            measuredBarValue = mBytes.toDouble(),
            extraBarValue = recBytes.toDouble(),
            label = "Measured ${TimeAndFormatUtils.formatBytes(mBytes)} + Recovered ${TimeAndFormatUtils.formatBytes(recBytes)}"
        )
    }
    UsageSortOption.NETWORK_WIFI -> {
        val mBytes = (eff?.measuredWifiBytes ?: 0L).coerceAtLeast(0L)
        val recBytes = (eff?.estimatedWifiBytes ?: 0L).coerceAtLeast(0L)
        if (recBytes <= 0L) null else SortProvenanceIndicator(
            measuredBarValue = mBytes.toDouble(),
            extraBarValue = recBytes.toDouble(),
            label = "Measured ${TimeAndFormatUtils.formatBytes(mBytes)} + Recovered ${TimeAndFormatUtils.formatBytes(recBytes)}"
        )
    }
    UsageSortOption.NETWORK_MOBILE -> {
        val mBytes = (eff?.measuredMobileBytes ?: 0L).coerceAtLeast(0L)
        val recBytes = (eff?.estimatedMobileBytes ?: 0L).coerceAtLeast(0L)
        if (recBytes <= 0L) null else SortProvenanceIndicator(
            measuredBarValue = mBytes.toDouble(),
            extraBarValue = recBytes.toDouble(),
            label = "Measured ${TimeAndFormatUtils.formatBytes(mBytes)} + Recovered ${TimeAndFormatUtils.formatBytes(recBytes)}"
        )
    }
    UsageSortOption.RANKING_POINTS -> {
        val fullPts = (fullRankingScore ?: 0.0).coerceAtLeast(0.0)
        val mPts = (measuredRankingScore ?: fullPts).coerceAtLeast(0.0).coerceAtMost(fullPts)
        val estPts = (fullPts - mPts).coerceAtLeast(0.0)
        if (estPts <= 0.05) null else SortProvenanceIndicator(
            measuredBarValue = mPts,
            extraBarValue = estPts,
            label = "Measured ${ResourceRankingEngine.formatScore(mPts)} pts + Estimated ${ResourceRankingEngine.formatScore(estPts)} pts"
        )
    }
}


