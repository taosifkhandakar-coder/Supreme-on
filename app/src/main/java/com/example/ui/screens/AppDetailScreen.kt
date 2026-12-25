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
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.AppCategoryRankId
import com.example.domain.AppCumulativeMetric
import com.example.domain.AppDetailHistoryGranularity
import com.example.domain.BatteryMathEngine
import com.example.domain.CumulativeCurveEngine
import com.example.domain.CumulativeVolumeMetric
import com.example.domain.CumulativeTransportFilter
import com.example.domain.DistributionHistoryFilter
import com.example.domain.InsightsEngine
import com.example.domain.RankingPeriod
import com.example.domain.StandardTimePreset
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.domain.UsageMetricFilter
import com.example.domain.WeeklyCalendarUtils
import com.example.domain.resolveTimeFilter
import com.example.domain.toDistributionFilterAndRange
import com.example.domain.toRankingPeriod
import com.example.ui.components.App24hDateFilterMode
import com.example.ui.components.AppBatteryAnalyticsCard
import com.example.ui.components.AppCumulativeCurveCard
import com.example.ui.components.AppCumulativeThresholdsCard
import com.example.ui.components.AppDetailHeroCard
import com.example.ui.components.AppDurationBandsCard
import com.example.ui.components.AppElevenCategoryRankingCard
import com.example.ui.components.AppHistoryOverviewPipeCard
import com.example.ui.components.AppHistoryPeriodBucket
import com.example.ui.components.AppHistoryPipeCard
import com.example.ui.components.AppHourlyPatternCard
import com.example.ui.components.AppInsightsCategory
import com.example.ui.components.AppIntelligenceFilters
import com.example.ui.components.AppIntelligenceGlobalFilterChip
import com.example.ui.components.AppIntelligenceGlobalFilterSheet
import com.example.ui.components.AppNetworkAnalyticsCard
import com.example.ui.components.AppPackageProfileCard
import com.example.ui.components.AppRecent14DayTrendCard
import com.example.ui.components.AppUsageAndPowerSplitCard
import com.example.ui.components.AppWeekdayAverageCard
import com.example.domain.ScreenTimeDisplayMode
import com.example.ui.components.CompleteModeRecoveredHintBanner
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GlobalLegendInfoButton
import com.example.ui.components.GuruSegmentedBar
import com.example.ui.components.ProvenanceStackedBar
import com.example.ui.components.QualityTag
import com.example.ui.components.RecoveredScreenTimeHelpDialog
import com.example.ui.components.RegisterLegendContext
import com.example.ui.components.ScreenTimeModeBottomSheet
import com.example.ui.components.ScreenTimeModeChip
import com.example.ui.components.TelemetryCard
import com.example.ui.components.TrueBatteryAppProfileCard
import com.example.ui.components.appDetailedInsightsSectionItems
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.AppDetail24hPatternUiState
import com.example.ui.viewmodel.AppPackageMetadata
import com.example.ui.viewmodel.SupremeViewModel
import java.util.Calendar
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun AppDetailScreen(
    packageName: String,
    viewModel: SupremeViewModel,
    onBack: () -> Unit,
    onOpenCategoryLeaderboard: (AppCategoryRankId, RankingPeriod) -> Unit = { _, _ -> },
    contentPadding: PaddingValues
) {
    BackHandler(onBack = onBack)

    val tc = LocalTelemetryColors.current
    val history by viewModel.observeAppHourlyHistory(packageName).collectAsStateWithLifecycle(emptyList())
    val measuredHistory by viewModel.observeAppMeasuredHourlyHistory(packageName).collectAsStateWithLifecycle(emptyList())
    val rangeApps by viewModel.rangeAppUsage.collectAsStateWithLifecycle()
    val allDailyScreenOnByDate by viewModel.allDailyScreenOnByDate.collectAsStateWithLifecycle()
    val todayScreenOnLiveMs by viewModel.todayScreenOnLiveMs.collectAsStateWithLifecycle()
    val liveForeground by viewModel.liveForeground.collectAsStateWithLifecycle()
    val liveBattery by viewModel.liveBattery.collectAsStateWithLifecycle()
    val batteryHealth by viewModel.batteryHealthOverview.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val screenTimeMode by viewModel.screenTimeDisplayMode.collectAsStateWithLifecycle()
    val recoveryOverview by viewModel.recoveryOverview.collectAsStateWithLifecycle()
    val recoveredHourlyApps by viewModel.recoveredAllHourlyApps.collectAsStateWithLifecycle()

    val appRecoveredHourly = remember(recoveredHourlyApps, packageName) {
        recoveredHourlyApps.filter {
            it.packageName == packageName &&
                !com.example.monitoring.InputMethodFilter.isInvalidRecoveredForegroundPackage(it.packageName)
        }
    }
    val appRecoveredMs = remember(appRecoveredHourly) {
        appRecoveredHourly.sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
    }
    val appMeasuredMs = remember(measuredHistory) {
        measuredHistory.sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
    }
    val appEstimatedMah = remember(history, measuredHistory) {
        val effMah = history.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum() ?: 0.0
        val measMah = measuredHistory.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum() ?: 0.0
        (effMah - measMah).coerceAtLeast(0.0)
    }
    val todayStr = TimeAndFormatUtils.todayLocalDate()
    val earliestAppDate = remember(history, appRecoveredHourly, todayStr) {
        val mMin = history.minOfOrNull { it.localDate }
        val rMin = appRecoveredHourly.minOfOrNull { it.localDate }
        listOfNotNull(mMin, rMin).minOrNull() ?: todayStr
    }
    var showModeSheet by remember { mutableStateOf(false) }
    var showRecoveryHelp by remember { mutableStateOf(false) }
    var showGlobalFilterSheet by remember { mutableStateOf(false) }
    var appFilters by rememberSaveable(packageName, stateSaver = AppIntelligenceFilters.Saver) {
        mutableStateOf(AppIntelligenceFilters())
    }
    var cumulativeMetricName by rememberSaveable(packageName) { mutableStateOf(AppCumulativeMetric.SCREEN_TIME.name) }
    var cumulativeDataSubName by rememberSaveable(packageName) { mutableStateOf(CumulativeVolumeMetric.COMBINED.name) }
    var cumulativeTransportName by rememberSaveable(packageName) { mutableStateOf(CumulativeTransportFilter.ALL.name) }
    val selectedCumulativeMetric = remember(cumulativeMetricName) {
        AppCumulativeMetric.entries.firstOrNull { it.name == cumulativeMetricName } ?: AppCumulativeMetric.SCREEN_TIME
    }
    val selectedCumulativeDataSub = remember(cumulativeDataSubName) {
        CumulativeVolumeMetric.entries.firstOrNull { it.name == cumulativeDataSubName } ?: CumulativeVolumeMetric.COMBINED
    }
    val selectedCumulativeTransport = remember(cumulativeTransportName) {
        CumulativeTransportFilter.entries.firstOrNull { it.name == cumulativeTransportName } ?: CumulativeTransportFilter.ALL
    }

    val effectiveCapacityMah = batteryHealth.combined100.estimatedCapacityMah ?: settings.designCapacityMah
    var detailTab by rememberSaveable(packageName) { mutableIntStateOf(0) } // 0=Overview, 1=Insights, 2=History
    RegisterLegendContext(
        when (detailTab) {
            1 -> LegendContext.APP_DETAIL_INSIGHTS
            2 -> LegendContext.APP_DETAIL_HISTORY
            else -> LegendContext.APP_DETAIL_OVERVIEW
        }
    )
    var historyPeriodTab by rememberSaveable(packageName) { mutableIntStateOf(0) }
    var appInsightsCategory by rememberSaveable(packageName) { mutableStateOf(AppInsightsCategory.PEAK_DAYS) }
    var rankCardExpanded by rememberSaveable(packageName) { mutableStateOf(false) }
    val selectedRankPeriod = remember(appFilters.ranking) {
        appFilters.ranking.toRankingPeriod()
    }
    val allCategoryRankings by remember(packageName, selectedRankPeriod) {
        viewModel.observeAppAllCategoryRankings(packageName, selectedRankPeriod)
    }.collectAsStateWithLifecycle(initialValue = null)
    val trueBatteryAppSummary by remember(packageName) {
        viewModel.observeAppTrueBatteryLifetime(packageName)
    }.collectAsStateWithLifecycle(initialValue = null)
    val trueBatteryHistoryGranularity = AppDetailHistoryGranularity.entries.getOrElse(historyPeriodTab) {
        AppDetailHistoryGranularity.HOURLY
    }
    val trueBatteryHistoryBuckets by remember(packageName, trueBatteryHistoryGranularity) {
        viewModel.observeAppTrueBatteryHistoryBuckets(packageName, trueBatteryHistoryGranularity)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val packageMetadata by produceState<AppPackageMetadata?>(initialValue = null, packageName) {
        value = viewModel.loadAppPackageMetadata(packageName)
    }

    val overviewListState = rememberSaveable(packageName, "overview", saver = LazyListState.Saver) { LazyListState() }
    val insightsListState = rememberSaveable(packageName, "insights", saver = LazyListState.Saver) { LazyListState() }
    val historyListState = rememberSaveable(packageName, "history", saver = LazyListState.Saver) { LazyListState() }

    val appLabel = remember(packageName) { viewModel.getAppLabel(packageName) }
    val appIcon = remember(packageName) { viewModel.getAppIcon(packageName) }
    val isSystemApp = remember(rangeApps, packageName, packageMetadata) {
        rangeApps.firstOrNull { it.packageName == packageName }?.isSystemApp ?: packageMetadata?.isSystemApp
    }
    val isLiveNow = liveForeground.packageName == packageName && liveForeground.activeSessionElapsedMs > 0L

    val currentHour = remember(liveForeground.packageName, todayStr) {
        Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    }

    var patternMetricName by rememberSaveable(packageName) { mutableStateOf(UsageMetricFilter.TIME.name) }
    var patternFilterModeName by rememberSaveable(packageName) { mutableStateOf(App24hDateFilterMode.ALL_DAYS.name) }
    var patternSingleDate by rememberSaveable(packageName) { mutableStateOf(todayStr) }
    var patternRangeStart by rememberSaveable(packageName) { mutableStateOf(WeeklyCalendarUtils.shiftLocalDate(todayStr, -6)) }
    var patternRangeEnd by rememberSaveable(packageName) { mutableStateOf(todayStr) }
    var showPatternSingleDatePicker by remember { mutableStateOf(false) }
    var showPatternDateRangePicker by remember { mutableStateOf(false) }

    val selectedPatternMetric = remember(patternMetricName) {
        UsageMetricFilter.entries.firstOrNull { it.name == patternMetricName } ?: UsageMetricFilter.TIME
    }
    val selectedPatternFilterMode = remember(patternFilterModeName) {
        App24hDateFilterMode.entries.firstOrNull { it.name == patternFilterModeName } ?: App24hDateFilterMode.ALL_DAYS
    }
    val patternIncludedDates = remember(appFilters.pattern24h, earliestAppDate, todayStr) {
        if (appFilters.pattern24h.type == StandardTimePreset.LIFETIME && appFilters.pattern24h.offset == 0) {
            null
        } else {
            val w = resolveTimeFilter(appFilters.pattern24h, todayDate = todayStr, earliestDate = earliestAppDate)
            TwentyFourHourAnalyticsEngine.expandLocalDateRange(
                startDate = w.startDate,
                endDate = w.endDate,
                todayDate = todayStr
            )
        }
    }
    val patternMetricFlow = remember(packageName) { MutableStateFlow(selectedPatternMetric) }
    val patternDatesFlow = remember(packageName) { MutableStateFlow(patternIncludedDates) }
    LaunchedEffect(selectedPatternMetric) { patternMetricFlow.value = selectedPatternMetric }
    LaunchedEffect(patternIncludedDates) { patternDatesFlow.value = patternIncludedDates }
    val app24hPatternState by remember(packageName) {
        viewModel.observeApp24hPattern(packageName, patternMetricFlow, patternDatesFlow)
    }.collectAsStateWithLifecycle(initialValue = AppDetail24hPatternUiState())

    val (selectedWeekdayFilter, weekdayCustomStart, weekdayCustomEnd) = remember(appFilters.weekdayAvg, earliestAppDate, todayStr) {
        appFilters.weekdayAvg.toDistributionFilterAndRange(todayDate = todayStr, earliestDate = earliestAppDate)
    }

    val detailedInsights = remember(
        packageName,
        appLabel,
        history,
        appRecoveredHourly,
        screenTimeMode,
        allDailyScreenOnByDate,
        effectiveCapacityMah,
        todayStr,
        currentHour,
        liveForeground,
        liveBattery.isCharging,
        todayScreenOnLiveMs
    ) {
        InsightsEngine.computeAppDetailedInsights(
            packageName = packageName,
            appLabel = appLabel,
            hourlyHistory = history,
            dailyScreenOnByDate = allDailyScreenOnByDate,
            effectiveCapacityMah = effectiveCapacityMah,
            todayDate = todayStr,
            currentLocalHour = currentHour,
            liveActivePkg = liveForeground.packageName,
            liveActiveElapsedMs = liveForeground.activeSessionElapsedMs,
            liveIsCharging = liveBattery.isCharging,
            liveActiveMah = liveForeground.activeSessionMah,
            liveActiveEnergyJ = liveForeground.activeSessionEnergyJ,
            todayLiveScreenOnMs = todayScreenOnLiveMs,
            recoveredHourly = emptyList(),
            displayMode = screenTimeMode
        )
    }

    val cumulativeWindow = remember(appFilters.cumulative, earliestAppDate, todayStr) {
        resolveTimeFilter(appFilters.cumulative, todayDate = todayStr, earliestDate = earliestAppDate)
    }
    val cumulativeSeries = remember(
        packageName,
        cumulativeWindow,
        history,
        appRecoveredHourly,
        selectedCumulativeMetric,
        selectedCumulativeDataSub,
        selectedCumulativeTransport,
        screenTimeMode,
        todayStr,
        liveForeground.packageName,
        liveForeground.activeSessionElapsedMs,
        liveForeground.activeSessionMah
    ) {
        CumulativeCurveEngine.buildAppCumulativeCurveSeries(
            packageName = packageName,
            window = cumulativeWindow,
            measuredHourly = history,
            recoveredHourly = emptyList(),
            metric = selectedCumulativeMetric,
            dataSubMetric = selectedCumulativeDataSub,
            transport = selectedCumulativeTransport,
            displayMode = screenTimeMode,
            todayDate = todayStr,
            liveActivePkg = liveForeground.packageName,
            liveActiveElapsedMs = liveForeground.activeSessionElapsedMs,
            liveActiveMah = liveForeground.activeSessionMah
        )
    }

    val weekdayAverageResult = remember(
        packageName,
        history,
        allDailyScreenOnByDate,
        todayStr,
        selectedWeekdayFilter,
        weekdayCustomStart,
        weekdayCustomEnd,
        liveForeground.packageName,
        liveForeground.activeSessionElapsedMs,
        todayScreenOnLiveMs
    ) {
        InsightsEngine.computeAppWeekdayAverages(
            packageName = packageName,
            hourlyHistory = history,
            dailyScreenOnByDate = allDailyScreenOnByDate,
            todayDate = todayStr,
            filter = selectedWeekdayFilter,
            customStart = weekdayCustomStart,
            customEnd = weekdayCustomEnd,
            liveActivePkg = liveForeground.packageName,
            liveActiveElapsedMs = liveForeground.activeSessionElapsedMs,
            todayLiveScreenOnMs = todayScreenOnLiveMs
        )
    }

    val periodBuckets = remember(history, trueBatteryHistoryBuckets, historyPeriodTab, effectiveCapacityMah, allDailyScreenOnByDate) {
        val tbByKey = trueBatteryHistoryBuckets.associateBy { it.key }
        val matchedKeys = mutableSetOf<String>()
        val baseBuckets = when (historyPeriodTab) {
            0 -> history.take(120).map { h ->
                val net = if (h.wifiRxBytes == null && h.wifiTxBytes == null && h.mobileRxBytes == null && h.mobileTxBytes == null) null
                else (h.wifiRxBytes ?: 0L) + (h.wifiTxBytes ?: 0L) + (h.mobileRxBytes ?: 0L) + (h.mobileTxBytes ?: 0L)
                val tbKey = "${h.localDate} %02d:00".format(h.hourOfDay)
                val tb = tbByKey[tbKey]?.also { matchedKeys.add(tbKey) }
                AppHistoryPeriodBucket(
                    badgeText = "%02d:00".format(h.hourOfDay),
                    title = h.localDate,
                    fgMs = h.totalForegroundMs,
                    onBatMs = h.onBatteryForegroundMs,
                    mah = h.attributedMah,
                    energyJ = h.attributedEnergyJ,
                    netBytes = net,
                    sessions = h.sessionCount,
                    drainRatePctHr = BatteryMathEngine.computeAppBatteryRatePctPerHr(
                        attributedMah = h.attributedMah,
                        onBatteryForegroundMs = h.onBatteryForegroundMs,
                        effectiveCapacityMah = effectiveCapacityMah
                    ),
                    trueBatteryMah = tb?.totalMah,
                    trueBatteryFgMah = tb?.foregroundMah,
                    trueBatteryBgMah = tb?.backgroundMah,
                    trueBatteryCls = tb?.classification
                )
            }
            1 -> history.groupBy { it.localDate }.map { (date, list) ->
                val netList = list.mapNotNull { h ->
                    if (h.wifiRxBytes == null && h.wifiTxBytes == null && h.mobileRxBytes == null && h.mobileTxBytes == null) null
                    else (h.wifiRxBytes ?: 0L) + (h.wifiTxBytes ?: 0L) + (h.mobileRxBytes ?: 0L) + (h.mobileTxBytes ?: 0L)
                }
                val fgMs = list.sumOf { it.totalForegroundMs }
                val onBatMs = list.sumOf { it.onBatteryForegroundMs }
                val mah = list.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
                val daySot = allDailyScreenOnByDate[date]
                val pctSot = daySot?.takeIf { it > 0L }?.let { (fgMs * 100.0 / it).coerceIn(0.0, 100.0) }
                val tb = tbByKey[date]?.also { matchedKeys.add(date) }
                AppHistoryPeriodBucket(
                    badgeText = "Day",
                    title = date,
                    fgMs = fgMs,
                    onBatMs = onBatMs,
                    mah = mah,
                    energyJ = list.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum(),
                    netBytes = netList.takeIf { it.isNotEmpty() }?.sum(),
                    sessions = list.sumOf { it.sessionCount },
                    pctOfDaySot = pctSot,
                    drainRatePctHr = BatteryMathEngine.computeAppBatteryRatePctPerHr(
                        attributedMah = mah,
                        onBatteryForegroundMs = onBatMs,
                        effectiveCapacityMah = effectiveCapacityMah
                    ),
                    trueBatteryMah = tb?.totalMah,
                    trueBatteryFgMah = tb?.foregroundMah,
                    trueBatteryBgMah = tb?.backgroundMah,
                    trueBatteryCls = tb?.classification
                )
            }.sortedByDescending { it.title }
            2 -> history.groupBy { "${it.year}-${"%02d".format(it.month)}" }.map { (ym, list) ->
                val fgMs = list.sumOf { it.totalForegroundMs }
                val onBatMs = list.sumOf { it.onBatteryForegroundMs }
                val mah = list.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
                val tb = tbByKey[ym]?.also { matchedKeys.add(ym) }
                AppHistoryPeriodBucket(
                    badgeText = "Month",
                    title = ym,
                    fgMs = fgMs,
                    onBatMs = onBatMs,
                    mah = mah,
                    energyJ = list.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum(),
                    netBytes = list.mapNotNull { h ->
                        if (h.wifiRxBytes == null && h.wifiTxBytes == null && h.mobileRxBytes == null && h.mobileTxBytes == null) null
                        else (h.wifiRxBytes ?: 0L) + (h.wifiTxBytes ?: 0L) + (h.mobileRxBytes ?: 0L) + (h.mobileTxBytes ?: 0L)
                    }.takeIf { it.isNotEmpty() }?.sum(),
                    sessions = list.sumOf { it.sessionCount },
                    drainRatePctHr = BatteryMathEngine.computeAppBatteryRatePctPerHr(
                        attributedMah = mah,
                        onBatteryForegroundMs = onBatMs,
                        effectiveCapacityMah = effectiveCapacityMah
                    ),
                    trueBatteryMah = tb?.totalMah,
                    trueBatteryFgMah = tb?.foregroundMah,
                    trueBatteryBgMah = tb?.backgroundMah,
                    trueBatteryCls = tb?.classification
                )
            }.sortedByDescending { it.title }
            else -> history.groupBy { it.year.toString() }.map { (yr, list) ->
                val fgMs = list.sumOf { it.totalForegroundMs }
                val onBatMs = list.sumOf { it.onBatteryForegroundMs }
                val mah = list.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
                val tb = tbByKey[yr]?.also { matchedKeys.add(yr) }
                AppHistoryPeriodBucket(
                    badgeText = "Year",
                    title = yr,
                    fgMs = fgMs,
                    onBatMs = onBatMs,
                    mah = mah,
                    energyJ = list.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum(),
                    netBytes = list.mapNotNull { h ->
                        if (h.wifiRxBytes == null && h.wifiTxBytes == null && h.mobileRxBytes == null && h.mobileTxBytes == null) null
                        else (h.wifiRxBytes ?: 0L) + (h.wifiTxBytes ?: 0L) + (h.mobileRxBytes ?: 0L) + (h.mobileTxBytes ?: 0L)
                    }.takeIf { it.isNotEmpty() }?.sum(),
                    sessions = list.sumOf { it.sessionCount },
                    drainRatePctHr = BatteryMathEngine.computeAppBatteryRatePctPerHr(
                        attributedMah = mah,
                        onBatteryForegroundMs = onBatMs,
                        effectiveCapacityMah = effectiveCapacityMah
                    ),
                    trueBatteryMah = tb?.totalMah,
                    trueBatteryFgMah = tb?.foregroundMah,
                    trueBatteryBgMah = tb?.backgroundMah,
                    trueBatteryCls = tb?.classification
                )
            }.sortedByDescending { it.title }
        }
        val extraTrueBuckets = trueBatteryHistoryBuckets
            .filter { it.key !in matchedKeys }
            .map { tb ->
                AppHistoryPeriodBucket(
                    badgeText = when (historyPeriodTab) {
                        0 -> tb.key.substringAfter(' ', "Hour")
                        1 -> "Day"
                        2 -> "Month"
                        else -> "Year"
                    },
                    title = if (historyPeriodTab == 0) tb.key.substringBefore(' ') else tb.label,
                    fgMs = tb.foregroundMs,
                    onBatMs = 0L,
                    mah = null,
                    energyJ = tb.totalEnergyJ,
                    netBytes = null,
                    sessions = 0,
                    trueBatteryMah = tb.totalMah,
                    trueBatteryFgMah = tb.foregroundMah,
                    trueBatteryBgMah = tb.backgroundMah,
                    trueBatteryCls = tb.classification
                )
            }
        baseBuckets + extraTrueBuckets
    }

    val activeListState = when (detailTab) {
        1 -> insightsListState
        2 -> historyListState
        else -> overviewListState
    }

    key(detailTab) {
        LazyColumn(
            state = activeListState,
            modifier = Modifier.fillMaxSize().testTag("app_detail_screen"),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "app_detail_topbar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("app_detail_back")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Text(
                            text = "App Intelligence",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        QualityTag(
                            text = if (isLiveNow) "Active Foreground" else "Detailed Profile",
                            accent = if (isLiveNow) tc.emerald else tc.cyan
                        )
                        AppIntelligenceGlobalFilterChip(
                            filters = appFilters,
                            earliestDate = earliestAppDate,
                            onClick = { showGlobalFilterSheet = true }
                        )
                        ScreenTimeModeChip(
                            mode = screenTimeMode,
                            hasRecoveredData = recoveryOverview.hasAnyRecoveredData,
                            onClick = { showModeSheet = true }
                        )
                        GlobalLegendInfoButton()
                    }
                }
            }

            item(key = "app_detail_hero") {
                AppDetailHeroCard(
                    appName = appLabel,
                    packageName = packageName,
                    iconDrawable = appIcon,
                    bundle = detailedInsights,
                    isLiveNow = isLiveNow,
                    isSystemApp = isSystemApp
                )
            }

            if (appRecoveredMs > 0L) {
                item(key = "app_detail_recovered_provenance") {
                    if (screenTimeMode == ScreenTimeDisplayMode.COMPLETE) {
                        CompleteModeRecoveredHintBanner(
                            recoveredMs = appRecoveredMs,
                            onSwitchToFull = { viewModel.setScreenTimeDisplayMode(ScreenTimeDisplayMode.FULL) }
                        )
                    } else {
                        TelemetryCard {
                            Text(
                                text = "Screen-Time Provenance (Full Mode)",
                                style = MaterialTheme.typography.titleSmall,
                                color = tc.amber
                            )
                            Spacer(Modifier.height(6.dp))
                            ProvenanceStackedBar(
                                measuredMs = appMeasuredMs,
                                recoveredMs = appRecoveredMs,
                                mode = screenTimeMode,
                                maxMs = (appMeasuredMs + appRecoveredMs).coerceAtLeast(1L),
                                heightDp = 8
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = buildString {
                                    append("Measured ${TimeAndFormatUtils.formatDurationSeconds(appMeasuredMs)} + Recovered ${TimeAndFormatUtils.formatDurationSeconds(appRecoveredMs)} = Full ${TimeAndFormatUtils.formatDurationSeconds(appMeasuredMs + appRecoveredMs)}.")
                                    if (appEstimatedMah > 0.0) {
                                        append(" Includes estimated recovered battery drain (~${String.format(java.util.Locale.US, "%.1f", appEstimatedMah)} mAh) based on measured baselines.")
                                    } else {
                                        append(" Recovered battery and energy estimates appear when sufficient measured baselines exist.")
                                    }
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = tc.textMuted
                            )
                        }
                    }
                }
            }

            item(key = "app_detail_11_cat_rankings") {
                AppElevenCategoryRankingCard(
                    snapshot = allCategoryRankings,
                    selectedPeriod = selectedRankPeriod,
                    onSelectPeriod = { appFilters = appFilters.copy(ranking = TimeFilterState(StandardTimePreset.LIFETIME)) },
                    expanded = rankCardExpanded,
                    onToggleExpanded = { rankCardExpanded = !rankCardExpanded },
                    onCategoryClick = { category ->
                        onOpenCategoryLeaderboard(category, selectedRankPeriod)
                    },
                    timeFilterState = appFilters.ranking,
                    onTimeFilterStateChange = { appFilters = appFilters.copy(ranking = it) },
                    earliestDate = earliestAppDate
                )
            }

            item(key = "app_detail_mode_tabs") {
                GuruSegmentedBar(
                    items = listOf("Overview", "Insights", "History"),
                    selectedIndex = detailTab,
                    onSelect = { detailTab = it },
                    testTags = listOf("app_detail_tab_overview", "app_detail_tab_insights", "app_detail_tab_history"),
                    activeColor = when (detailTab) {
                        1 -> tc.emerald
                        2 -> tc.amber
                        else -> tc.cyan
                    }
                )
            }

            when (detailTab) {
                0 -> {
                    item(key = "app_detail_24h_pattern") {
                        AppHourlyPatternCard(
                            bundle = detailedInsights,
                            patternState = app24hPatternState,
                            selectedMetric = selectedPatternMetric,
                            onSelectMetric = { patternMetricName = it.name },
                            dateFilterMode = selectedPatternFilterMode,
                            selectedSingleDate = patternSingleDate,
                            selectedRangeStart = patternRangeStart,
                            selectedRangeEnd = patternRangeEnd,
                            onSelectAllDays = { appFilters = appFilters.copy(pattern24h = TimeFilterState(StandardTimePreset.LIFETIME)) },
                            onOpenSingleDatePicker = { showPatternSingleDatePicker = true },
                            onOpenDateRangePicker = { showPatternDateRangePicker = true },
                            timeFilterState = appFilters.pattern24h,
                            onTimeFilterStateChange = { appFilters = appFilters.copy(pattern24h = it) },
                            earliestDate = earliestAppDate
                        )
                    }
                    item(key = "app_detail_cumulative_curve") {
                        AppCumulativeCurveCard(
                            packageName = packageName,
                            series = cumulativeSeries,
                            selectedMetric = selectedCumulativeMetric,
                            onSelectMetric = { cumulativeMetricName = it.name },
                            selectedDataSubMetric = selectedCumulativeDataSub,
                            onSelectDataSubMetric = { cumulativeDataSubName = it.name },
                            selectedTransport = selectedCumulativeTransport,
                            onSelectTransport = { cumulativeTransportName = it.name },
                            timeFilterState = appFilters.cumulative,
                            onTimeFilterStateChange = { appFilters = appFilters.copy(cumulative = it) },
                            displayMode = screenTimeMode,
                            earliestDate = earliestAppDate
                        )
                    }
                    item(key = "app_detail_usage_power_split") {
                        AppUsageAndPowerSplitCard(bundle = detailedInsights)
                    }
                    item(key = "app_detail_battery") {
                        AppBatteryAnalyticsCard(bundle = detailedInsights)
                    }
                    item(key = "app_detail_true_battery") {
                        TrueBatteryAppProfileCard(summary = trueBatteryAppSummary)
                    }
                    item(key = "app_detail_network") {
                        AppNetworkAnalyticsCard(bundle = detailedInsights)
                    }
                    item(key = "app_detail_14d_trend") {
                        AppRecent14DayTrendCard(bundle = detailedInsights)
                    }
                    item(key = "app_detail_weekday_avg") {
                        AppWeekdayAverageCard(
                            result = weekdayAverageResult,
                            selectedFilter = selectedWeekdayFilter,
                            customStart = weekdayCustomStart,
                            customEnd = weekdayCustomEnd,
                            onSelectFilter = { appFilters = appFilters.copy(weekdayAvg = TimeFilterState(StandardTimePreset.LIFETIME)) },
                            onApplyCustomRange = { s, e ->
                                appFilters = appFilters.copy(
                                    weekdayAvg = TimeFilterState(
                                        type = StandardTimePreset.DATE_RANGE,
                                        rangeStart = minOf(s, e),
                                        rangeEnd = maxOf(s, e)
                                    )
                                )
                            },
                            selectedAppName = appLabel,
                            stateKey = packageName,
                            timeFilterState = appFilters.weekdayAvg,
                            onTimeFilterStateChange = { appFilters = appFilters.copy(weekdayAvg = it) },
                            earliestDate = earliestAppDate
                        )
                    }
                    item(key = "app_detail_duration_bands_1h") {
                        AppDurationBandsCard(bundle = detailedInsights)
                    }
                    item(key = "app_detail_cumulative_thresholds_1h") {
                        AppCumulativeThresholdsCard(bundle = detailedInsights)
                    }
                    item(key = "app_detail_metadata_profile") {
                        AppPackageProfileCard(
                            bundle = detailedInsights,
                            metadata = packageMetadata
                        )
                    }
                }

                1 -> {
                    appDetailedInsightsSectionItems(
                        appName = appLabel,
                        bundle = detailedInsights,
                        selectedCategory = appInsightsCategory,
                        onSelectCategory = { appInsightsCategory = it }
                    )
                }

                else -> {
                    item(key = "app_detail_history_controls") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Historical Breakdown", style = MaterialTheme.typography.titleMedium)
                            GuruSegmentedBar(
                                items = listOf("Hourly", "Daily", "Monthly", "Yearly"),
                                selectedIndex = historyPeriodTab,
                                onSelect = { historyPeriodTab = it },
                                testTags = listOf(
                                    "app_hist_hourly",
                                    "app_hist_daily",
                                    "app_hist_monthly",
                                    "app_hist_yearly"
                                ),
                                activeColor = tc.amber
                            )
                        }
                    }

                    if (periodBuckets.isEmpty()) {
                        item(key = "app_detail_history_empty") {
                            TelemetryCard {
                                EmptyTelemetryState(
                                    icon = Icons.Filled.History,
                                    title = "No Historical Buckets",
                                    subtitle = "Hourly, daily, monthly, and yearly breakdowns for $appLabel appear here as usage is recorded."
                                )
                            }
                        }
                    } else {
                        val periodNoun = when (historyPeriodTab) {
                            0 -> "hours"
                            1 -> "days"
                            2 -> "months"
                            else -> "years"
                        }
                        item(key = "app_detail_history_overview") {
                            AppHistoryOverviewPipeCard(
                                buckets = periodBuckets,
                                periodLabel = periodNoun
                            )
                        }
                        val maxFgMs = periodBuckets.maxOfOrNull { it.fgMs }?.coerceAtLeast(1L) ?: 1L
                        items(
                            items = periodBuckets,
                            key = { "app_hist_${historyPeriodTab}_${it.badgeText}_${it.title}" }
                        ) { bucket ->
                            AppHistoryPipeCard(
                                bucket = bucket,
                                maxFgMs = maxFgMs,
                                modifier = Modifier.testTag("app_hist_card_${bucket.badgeText}_${bucket.title}")
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPatternSingleDatePicker) {
        TimelineSingleDatePickerDialog(
            initialDate = patternSingleDate,
            onDismiss = { showPatternSingleDatePicker = false },
            onConfirmDate = { picked ->
                patternSingleDate = minOf(picked, todayStr)
                patternFilterModeName = App24hDateFilterMode.SINGLE_DATE.name
            }
        )
    }

    if (showPatternDateRangePicker) {
        TimelineDateRangePickerDialog(
            initialStartDate = patternRangeStart,
            initialEndDate = patternRangeEnd,
            onDismiss = { showPatternDateRangePicker = false },
            onConfirmRange = { start, end ->
                val rawS = minOf(start, end)
                val rawE = maxOf(start, end)
                val clampedE = minOf(rawE, todayStr)
                val clampedS = minOf(rawS, clampedE)
                patternRangeStart = clampedS
                patternRangeEnd = clampedE
                patternFilterModeName = App24hDateFilterMode.DATE_RANGE.name
            }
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

    if (showGlobalFilterSheet) {
        AppIntelligenceGlobalFilterSheet(
            filters = appFilters,
            earliestDate = earliestAppDate,
            onApplyAll = { unified -> appFilters = appFilters.applyToAll(unified) },
            onReset = { appFilters = appFilters.reset() },
            onDismiss = { showGlobalFilterSheet = false }
        )
    }
}
