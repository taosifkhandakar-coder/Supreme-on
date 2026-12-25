package com.example.ui.viewmodel

import com.example.data.db.AppDailyRecordRow
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SupremeSettings
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.AppRecentDayPoint
import com.example.domain.AppWeekdayAverageResult
import com.example.domain.DayBasedAverageSnapshot
import com.example.domain.DistributionHistoryFilter
import com.example.domain.DurationDistributionResult
import com.example.domain.InsightsEngine
import com.example.domain.LiveTodayOverlay
import com.example.domain.MultiweekSpan
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TwentyFourHourSelectableApp
import com.example.domain.WeekWindowSummary
import com.example.domain.WeeklyAnalyticsEngine
import com.example.domain.WeeklyCalendarUtils
import com.example.domain.WeeklyComparisonSnapshot
import com.example.domain.WeeklyOverviewSnapshot
import com.example.domain.WeeklySubTab
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.domain.AppCumulativeMetric
import com.example.domain.CumulativeCurveEngine
import com.example.domain.CumulativeCurveSeries
import com.example.domain.CumulativeTransportFilter
import com.example.domain.CumulativeVolumeMetric
import com.example.domain.TimeFilterState
import com.example.domain.fromDistributionFilter
import com.example.domain.resolveTimeFilter
import com.example.monitoring.TodayWholeDeviceCounters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong

private data class WeeklySourceBundle(
    val dataVersion: Long,
    val todayDate: String,
    val nowMs: Long,
    val installEpochMs: Long,
    val dailyRows: List<DailyAggregateEntity>,
    val dailyMap: Map<String, DailyAggregateEntity>,
    val trackingEvidenceDates: Set<String>,
    val allAppDailyRecords: List<AppDailyRecordRow>,
    val allBatterySessions: List<BatterySessionEntity>,
    val liveToday: LiveTodayOverlay,
    val recoveredDailyMap: Map<String, RecoveredDailyScreenEntity>,
    val measuredHourlyByDate: Map<String, List<HourlyDeviceAggregateEntity>>,
    val recoveredHourlyByDate: Map<String, List<RecoveredHourlyDeviceScreenEntity>>,
    val displayMode: ScreenTimeDisplayMode,
    val effectiveDailyRows: List<DailyAggregateEntity> = dailyRows,
    val hideSystemApps: Boolean = true,
    val hiddenSysMsByDate: Map<String, Long> = emptyMap(),
    val visibleAppDailyRecords: List<AppDailyRecordRow> = allAppDailyRecords
)

data class IndependentDistributionUiState(
    val filter: DistributionHistoryFilter = DistributionHistoryFilter.ALL_TIME,
    val startDate: String = "",
    val endDate: String = "",
    val result: DurationDistributionResult? = null,
    val selectedAppPkg: String? = null,
    val selectedAppName: String? = null,
    val recent14Points: List<AppRecentDayPoint> = emptyList(),
    val recent7DayAvgMs: Long? = null,
    val recent7DayDeltaPct: Int? = null,
    val weekdayAverage: AppWeekdayAverageResult? = null
)

data class DistributionCumulativeCurveState(
    val isLoading: Boolean = true,
    val metric: AppCumulativeMetric = AppCumulativeMetric.SCREEN_TIME,
    val dataSubMetric: CumulativeVolumeMetric = CumulativeVolumeMetric.COMBINED,
    val transport: CumulativeTransportFilter = CumulativeTransportFilter.ALL,
    val deviceSeries: CumulativeCurveSeries? = null,
    val appSeries: CumulativeCurveSeries? = null,
    val selectedAppPkg: String? = null,
    val selectedAppName: String? = null,
    val startDate: String = "",
    val endDate: String = "",
    val hasEstimatedContribution: Boolean = false,
    val filterKey: String = ""
)

/**
 * Thread-safe bounded LRU cache keyed by (sectionId, scopeKey, dataVersion).
 * Automatically cleared on explicit invalidation (backup restore, history delete, manual refresh).
 */
private class SectionResultCache(private val maxEntries: Int = 64) {
    private val map = Collections.synchronizedMap(
        object : LinkedHashMap<String, Any>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Any>?): Boolean =
                size > maxEntries
        }
    )

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getOrPut(key: String, compute: () -> T): T {
        val existing = map[key] as? T
        if (existing != null) return existing
        val computed = compute()
        map[key] = computed
        return computed
    }

    fun clear() = map.clear()
}

/**
 * Reactive controller for Supreme ON's Complete Weekly Analytics System.
 *
 * - Keeps Section 5.4 filter state 100% isolated from the general Weekly Analytics date selector.
 * - Executes all historical statistical calculations off the main thread on Dispatchers.Default.
 * - Caches computed section results per (section, scope, metric, dataVersion) and invalidates
 *   automatically whenever underlying database records change.
 */
class WeeklyAnalyticsController(
    private val scope: CoroutineScope,
    private val dbProvider: () -> SupremeOnDatabase,
    private val settingsFlow: StateFlow<SupremeSettings>,
    private val todayCountersFlow: StateFlow<TodayWholeDeviceCounters>,
    private val refreshTickFlow: StateFlow<Int>,
    private val recoveredDailyFlow: StateFlow<List<RecoveredDailyScreenEntity>>,
    private val displayModeFlow: StateFlow<ScreenTimeDisplayMode>,
    private val effectiveUsageRepository: com.example.domain.EffectiveUsageRepository? = null
) {
    private val versionCounter = AtomicLong(1L)
    private val cache = SectionResultCache(maxEntries = 96)

    // --- Active Sub-Tab ---
    private val _activeSubTab = MutableStateFlow(WeeklySubTab.OVERVIEW)
    val activeSubTab: StateFlow<WeeklySubTab> = _activeSubTab.asStateFlow()

    // --- General Weekly Analytics Date Selector (Saturday–Friday) ---
    private val initialCurrentWeekSat = WeeklyCalendarUtils.startOfSatFriWeek(TimeAndFormatUtils.todayLocalDate())
    private val _selectedWeekStart = MutableStateFlow(initialCurrentWeekSat)
    val selectedWeekStart: StateFlow<String> = _selectedWeekStart.asStateFlow()

    // Optional explicit comparison baseline week (null = previous Sat–Fri week automatically)
    private val _comparisonBaselineWeekStart = MutableStateFlow<String?>(null)
    val comparisonBaselineWeekStart: StateFlow<String?> = _comparisonBaselineWeekStart.asStateFlow()

    // --- Multiweek Trend Span ---
    private val _multiweekSpan = MutableStateFlow(MultiweekSpan.LAST_8_WEEKS)
    val multiweekSpan: StateFlow<MultiweekSpan> = _multiweekSpan.asStateFlow()

    private val _multiweekCustomStart = MutableStateFlow(WeeklyCalendarUtils.shiftLocalDate(initialCurrentWeekSat, -7 * 11))
    val multiweekCustomStart: StateFlow<String> = _multiweekCustomStart.asStateFlow()

    private val _multiweekCustomEnd = MutableStateFlow(TimeAndFormatUtils.todayLocalDate())
    val multiweekCustomEnd: StateFlow<String> = _multiweekCustomEnd.asStateFlow()

    // --- STRICTLY INDEPENDENT Section 5.4 Filter State (NEVER coupled to general selector) ---
    private val _distributionFilter = MutableStateFlow(DistributionHistoryFilter.ALL_TIME)
    val distributionFilter: StateFlow<DistributionHistoryFilter> = _distributionFilter.asStateFlow()

    private val _distributionCustomStart = MutableStateFlow(WeeklyCalendarUtils.shiftLocalDate(TimeAndFormatUtils.todayLocalDate(), -29))
    val distributionCustomStart: StateFlow<String> = _distributionCustomStart.asStateFlow()

    private val _distributionCustomEnd = MutableStateFlow(TimeAndFormatUtils.todayLocalDate())
    val distributionCustomEnd: StateFlow<String> = _distributionCustomEnd.asStateFlow()

    private val _distributionSelectedAppPkg = MutableStateFlow<String?>(null)
    val distributionSelectedAppPkg: StateFlow<String?> = _distributionSelectedAppPkg.asStateFlow()

    private val _distributionCumMetric = MutableStateFlow(AppCumulativeMetric.SCREEN_TIME)
    val distributionCumMetric: StateFlow<AppCumulativeMetric> = _distributionCumMetric.asStateFlow()

    private val _distributionCumDataSub = MutableStateFlow(CumulativeVolumeMetric.COMBINED)
    val distributionCumDataSub: StateFlow<CumulativeVolumeMetric> = _distributionCumDataSub.asStateFlow()

    private val _distributionCumTransport = MutableStateFlow(CumulativeTransportFilter.ALL)
    val distributionCumTransport: StateFlow<CumulativeTransportFilter> = _distributionCumTransport.asStateFlow()

    // Authoritative reactive source bundle (Room Flows auto-emit on any DB write / restore / deletion)
    private val sourceBundleFlow: StateFlow<WeeklySourceBundle?> = combine(
        combine(
            dbProvider().usageDao().observeAllDailyAggregatesFull(),
            dbProvider().usageDao().observeHourlyDeviceTrackedDates(),
            effectiveUsageRepository?.observeAllAppDailyRecords() ?: dbProvider().usageDao().observeAllAppDailyRecords(),
            dbProvider().batteryDao().observeAllBatterySessionsForAnalytics(),
            recoveredDailyFlow
        ) { dailyRows, hourlyDates, appDaily, batSessions, recoveredDaily ->
            RawDbSnapshot(dailyRows, hourlyDates, appDaily, batSessions, recoveredDaily)
        },
        combine(
            dbProvider().usageDao().observeAllHourlyDeviceAggregates(),
            dbProvider().recoveredScreenDao().observeAllRecoveredHourlyDevice(),
            effectiveUsageRepository?.observeAllDailyAggregatesFull() ?: dbProvider().usageDao().observeAllDailyAggregatesFull()
        ) { mHourly, rHourly, effDaily ->
            Triple(mHourly.groupBy { it.localDate }, rHourly.groupBy { it.localDate }, effDaily)
        },
        settingsFlow,
        todayCountersFlow,
        refreshTickFlow,
        displayModeFlow
    ) { arr ->
        val raw = arr[0] as RawDbSnapshot
        @Suppress("UNCHECKED_CAST")
        val hourlyTriple = arr[1] as Triple<Map<String, List<HourlyDeviceAggregateEntity>>, Map<String, List<RecoveredHourlyDeviceScreenEntity>>, List<DailyAggregateEntity>>
        val settings = arr[2] as SupremeSettings
        val counters = arr[3] as TodayWholeDeviceCounters
        val displayMode = arr[5] as ScreenTimeDisplayMode
        val nowMs = System.currentTimeMillis()
        val todayDate = TimeAndFormatUtils.todayLocalDate(nowMs)
        val dailyMap = raw.dailyRows.associateBy { it.localDate }
        val recoveredDailyMap = raw.recoveredDaily.associateBy { it.localDate }

        // Authoritative tracking presence dates (used ONLY to distinguish CONFIRMED_ZERO from MISSING).
        // Operational monitoring_events logs (CLEANUP, BACKUP, RECOVERY, etc.) are strictly excluded
        // so deleted days or log-only dates are NEVER counted as confirmed-zero usage days.
        val evidence = HashSet<String>(raw.hourlyDates.size + raw.batSessions.size + 32)
        evidence.addAll(raw.hourlyDates)
        for (s in raw.batSessions) {
            evidence.add(s.localDate)
        }
        for (d in raw.dailyRows) {
            if (d.screenOffMs > 0L || d.wholeDeviceDischargeMah != null || d.wifiRxBytes != null || d.mobileRxBytes != null || d.chargingSessionsCount > 0) {
                evidence.add(d.localDate)
            }
        }

        // Compute live unaggregated extra for today without double-counting persisted daily_aggregates
        val persistedTodaySot = dailyMap[todayDate]?.screenOnMs ?: 0L
        val liveExtraSot = (counters.screenOnMs - persistedTodaySot).coerceAtLeast(0L)
        val persistedTodayWholeMah = dailyMap[todayDate]?.wholeDeviceDischargeMah ?: 0.0
        val liveExtraWholeMah = ((counters.totalDischargeMah ?: 0.0) - persistedTodayWholeMah).coerceAtLeast(0.0)
        val persistedTodayAppMah = dailyMap[todayDate]?.appAttributedMah ?: 0.0
        val liveExtraAppMah = (counters.totalAppAttributedMah - persistedTodayAppMah).coerceAtLeast(0.0)
        val persistedTodayEnergyJ = dailyMap[todayDate]?.totalEnergyJ ?: 0.0
        val liveExtraEnergyJ = (counters.totalDischargeEnergyJ - persistedTodayEnergyJ).coerceAtLeast(0.0)

        val version = versionCounter.incrementAndGet()
        WeeklySourceBundle(
            dataVersion = version,
            todayDate = todayDate,
            nowMs = nowMs,
            installEpochMs = settings.installEpochMs,
            dailyRows = raw.dailyRows,
            dailyMap = dailyMap,
            trackingEvidenceDates = evidence,
            allAppDailyRecords = raw.appDaily,
            allBatterySessions = raw.batSessions,
            liveToday = LiveTodayOverlay(
                todayDate = todayDate,
                liveScreenOnExtraMs = liveExtraSot,
                liveWholeDeviceExtraMah = liveExtraWholeMah,
                liveAppAttributedExtraMah = liveExtraAppMah,
                liveEnergyExtraJ = liveExtraEnergyJ
            ),
            recoveredDailyMap = recoveredDailyMap,
            measuredHourlyByDate = hourlyTriple.first,
            recoveredHourlyByDate = hourlyTriple.second,
            displayMode = displayMode,
            effectiveDailyRows = hourlyTriple.third,
            hideSystemApps = settings.hideSystemAppsScreenTime,
            hiddenSysMsByDate = com.example.domain.SystemAppScreenTimeFilter.hiddenSystemMsByDate(
                raw.appDaily,
                settings.hideSystemAppsScreenTime
            ),
            visibleAppDailyRecords = com.example.domain.SystemAppScreenTimeFilter.filterAppDailyRecords(
                raw.appDaily,
                settings.hideSystemAppsScreenTime
            )
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    // Historical Sat–Fri weeks available for the Week Picker modal
    val historicalWeeks: StateFlow<List<WeekWindowSummary>> = sourceBundleFlow
        .map { b ->
            if (b == null) emptyList() else cache.getOrPut("hist_weeks:${b.displayMode.key}:${b.hideSystemApps}:${b.dataVersion}") {
                val recDates = if (b.displayMode == ScreenTimeDisplayMode.FULL) (b.recoveredDailyMap.keys + b.recoveredHourlyByDate.keys) else emptySet()
                WeeklyAnalyticsEngine.listHistoricalWeekStartsDesc(
                    dailyRows = b.dailyRows,
                    trackingEvidenceDates = b.trackingEvidenceDates,
                    todayDate = b.todayDate,
                    recoveredDates = recDates
                ).map { sat ->
                    WeeklyAnalyticsEngine.buildWeekWindowSummary(
                        anyDateInWeek = sat,
                        todayDate = b.todayDate,
                        dailyMap = b.dailyMap,
                        trackingEvidenceDates = b.trackingEvidenceDates,
                        liveToday = b.liveToday,
                        recoveredDailyMap = b.recoveredDailyMap,
                        displayMode = b.displayMode,
                        measuredHourlyByDate = b.measuredHourlyByDate,
                        recoveredHourlyByDate = b.recoveredHourlyByDate,
                        hiddenSystemMsByDate = b.hiddenSysMsByDate
                    )
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Section 5 — Day-Based Average (Saturday..Friday across all eligible historical records)
    val dayBasedAverageState: StateFlow<DayBasedAverageSnapshot?> = sourceBundleFlow
        .map { b ->
            if (b == null) null else cache.getOrPut("day_avg:${b.displayMode.key}:${b.hideSystemApps}:${b.dataVersion}") {
                val allEligible = WeeklyAnalyticsEngine.buildAllEligibleHistoricalDays(
                    dailyRows = b.dailyRows,
                    trackingEvidenceDates = b.trackingEvidenceDates,
                    todayDate = b.todayDate,
                    liveToday = b.liveToday,
                    recoveredDailyMap = b.recoveredDailyMap,
                    displayMode = b.displayMode,
                    measuredHourlyByDate = b.measuredHourlyByDate,
                    recoveredHourlyByDate = b.recoveredHourlyByDate,
                    hiddenSystemMsByDate = b.hiddenSysMsByDate
                )
                WeeklyAnalyticsEngine.buildDayBasedAverages(allEligible)
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    // Section 4 + 10 — Weekly Overview & Insights
    val weeklyOverviewState: StateFlow<WeeklyOverviewSnapshot?> = combine(
        sourceBundleFlow,
        _selectedWeekStart,
        dayBasedAverageState
    ) { b, weekStart, dayAvg ->
        if (b == null || dayAvg == null) return@combine null
        cache.getOrPut("overview:$weekStart:${b.displayMode.key}:${b.hideSystemApps}:${b.dataVersion}") {
            WeeklyAnalyticsEngine.buildWeeklyOverview(
                selectedWeekStart = weekStart,
                todayDate = b.todayDate,
                dailyMap = b.dailyMap,
                trackingEvidenceDates = b.trackingEvidenceDates,
                liveToday = b.liveToday,
                installEpochMs = b.installEpochMs,
                allAppDailyRecords = b.visibleAppDailyRecords,
                dayBasedAvg = dayAvg,
                recoveredDailyMap = b.recoveredDailyMap,
                displayMode = b.displayMode,
                measuredHourlyByDate = b.measuredHourlyByDate,
                recoveredHourlyByDate = b.recoveredHourlyByDate,
                hiddenSystemMsByDate = b.hiddenSysMsByDate
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    val distributionSelectableApps: StateFlow<List<TwentyFourHourSelectableApp>> = combine(
        sourceBundleFlow,
        _distributionFilter,
        _distributionCustomStart,
        _distributionCustomEnd
    ) { b, filter, cStart, cEnd ->
        if (b == null) emptyList() else cache.getOrPut("dist_apps:${filter.name}:$cStart:$cEnd:${b.displayMode.key}:${b.hideSystemApps}:${b.dataVersion}") {
            val (s, e, _) = WeeklyAnalyticsEngine.buildIndependentDurationDistribution(
                filter = filter,
                customStart = cStart,
                customEnd = cEnd,
                dailyMap = b.dailyMap,
                trackingEvidenceDates = b.trackingEvidenceDates,
                todayDate = b.todayDate,
                liveToday = b.liveToday,
                recoveredDailyMap = b.recoveredDailyMap,
                displayMode = b.displayMode,
                measuredHourlyByDate = b.measuredHourlyByDate,
                recoveredHourlyByDate = b.recoveredHourlyByDate,
                hiddenSystemMsByDate = b.hiddenSysMsByDate
            )
            b.visibleAppDailyRecords.groupBy { it.packageName }
                .map { (pkg, rows) ->
                    val name = rows.firstNotNullOfOrNull { it.appName?.takeIf(String::isNotBlank) } ?: pkg
                    val isSys = rows.any { it.isSystemApp == true }
                    val lifetimeTime = rows.sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
                    val scopedRows = rows.filter { it.localDate in s..e }
                    val scopedTime = scopedRows.sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
                    val scopedBat = scopedRows.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
                    val scopedNet = scopedRows.mapNotNull { r ->
                        val hasNet = r.wifiRxBytes != null || r.wifiTxBytes != null || r.mobileRxBytes != null || r.mobileTxBytes != null
                        if (!hasNet) null else (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L) + (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
                    }.takeIf { it.isNotEmpty() }?.sum()
                    TwentyFourHourSelectableApp(
                        packageName = pkg,
                        appName = name,
                        isSystemApp = isSys,
                        foregroundMsInScope = scopedTime,
                        batteryMahInScope = scopedBat,
                        networkBytesInScope = scopedNet,
                        lifetimeForegroundMs = lifetimeTime,
                        hasActivityInSelectedDates = scopedTime > 0L
                    )
                }
                .filter { it.lifetimeForegroundMs > 0L }
                .sortedWith(
                    compareByDescending<TwentyFourHourSelectableApp> { it.hasActivityInSelectedDates }
                        .thenByDescending { it.foregroundMsInScope }
                        .thenByDescending { it.lifetimeForegroundMs }
                )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Section 5.4 — STRICTLY INDEPENDENT All-Time Daily Usage Duration Distribution
    val independentDistributionState: StateFlow<IndependentDistributionUiState> = combine(
        sourceBundleFlow,
        _distributionFilter,
        _distributionCustomStart,
        _distributionCustomEnd,
        _distributionSelectedAppPkg
    ) { b, filter, cStart, cEnd, selPkg ->
        if (b == null) return@combine IndependentDistributionUiState(filter = filter, selectedAppPkg = selPkg)
        cache.getOrPut("sec54:${filter.name}:$cStart:$cEnd:${selPkg ?: "ALL"}:${b.displayMode.key}:${b.hideSystemApps}:${b.dataVersion}") {
            val (s, e, dist) = WeeklyAnalyticsEngine.buildIndependentDurationDistribution(
                filter = filter,
                customStart = cStart,
                customEnd = cEnd,
                dailyMap = b.dailyMap,
                trackingEvidenceDates = b.trackingEvidenceDates,
                todayDate = b.todayDate,
                liveToday = b.liveToday,
                recoveredDailyMap = b.recoveredDailyMap,
                displayMode = b.displayMode,
                measuredHourlyByDate = b.measuredHourlyByDate,
                recoveredHourlyByDate = b.recoveredHourlyByDate,
                hiddenSystemMsByDate = b.hiddenSysMsByDate
            )
            val allEligible = WeeklyAnalyticsEngine.buildAllEligibleHistoricalDays(
                dailyRows = b.dailyRows,
                trackingEvidenceDates = b.trackingEvidenceDates,
                todayDate = b.todayDate,
                liveToday = b.liveToday,
                recoveredDailyMap = b.recoveredDailyMap,
                displayMode = b.displayMode,
                measuredHourlyByDate = b.measuredHourlyByDate,
                recoveredHourlyByDate = b.recoveredHourlyByDate,
                hiddenSystemMsByDate = b.hiddenSysMsByDate
            )
            val deviceSotByDate = allEligible.mapNotNull { d -> d.screenOnMs?.let { d.localDate to it } }.toMap()
            val resourceRows = if (b.displayMode == ScreenTimeDisplayMode.FULL) b.effectiveDailyRows else b.dailyRows
            val deviceMahByDate = resourceRows.associate { d ->
                val liveExtra = if (d.localDate == b.todayDate) (b.liveToday.liveWholeDeviceExtraMah) else 0.0
                val mah = d.wholeDeviceDischargeMah?.let { it + liveExtra }
                d.localDate to mah
            }
            val deviceNetByDate = resourceRows.associate { d ->
                val hasNet = d.wifiRxBytes != null || d.wifiTxBytes != null || d.mobileRxBytes != null || d.mobileTxBytes != null
                val net = if (!hasNet) null else (d.wifiRxBytes ?: 0L) + (d.wifiTxBytes ?: 0L) + (d.mobileRxBytes ?: 0L) + (d.mobileTxBytes ?: 0L)
                d.localDate to net
            }
            val validPkg = selPkg?.takeIf { p -> b.allAppDailyRecords.any { it.packageName == p } }
            val selAppName = validPkg?.let { p ->
                b.allAppDailyRecords.firstOrNull { it.packageName == p }?.appName?.takeIf(String::isNotBlank) ?: p
            }
            val (trend14, avg7, delta7) = InsightsEngine.computeDistribution14DayTrend(
                selectedAppPkg = validPkg,
                todayDate = b.todayDate,
                deviceDaySotByDate = deviceSotByDate,
                deviceDayMahByDate = deviceMahByDate,
                deviceDayNetByDate = deviceNetByDate,
                allAppDailyRecords = b.allAppDailyRecords
            )
            val wdAvg = InsightsEngine.computeDistributionWeekdayAverages(
                selectedAppPkg = validPkg,
                startDate = s,
                endDate = e,
                eligibleDates = allEligible.map { it.localDate },
                deviceDaySotByDate = deviceSotByDate,
                allAppDailyRecords = b.allAppDailyRecords
            )
            IndependentDistributionUiState(
                filter = filter,
                startDate = s,
                endDate = e,
                result = dist,
                selectedAppPkg = validPkg,
                selectedAppName = selAppName,
                recent14Points = trend14,
                recent7DayAvgMs = avg7,
                recent7DayDeltaPct = delta7,
                weekdayAverage = wdAvg
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), IndependentDistributionUiState())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val distSelectedAppHourlyFlow = _distributionSelectedAppPkg.flatMapLatest { pkg ->
        if (pkg.isNullOrBlank()) {
            flowOf(Triple(emptyList(), emptyList(), emptyList()))
        } else {
            combine(
                dbProvider().usageDao().observeAppLifetimeHourlyHistory(pkg),
                dbProvider().recoveredScreenDao().observeRecoveredHourlyAppsForPackage(pkg),
                dbProvider().estimationDao().observeAppLifetimeHourlyHistory(pkg)
            ) { measured, recovered, estimated ->
                val cleanRec = recovered.filter { !com.example.monitoring.InputMethodFilter.isInvalidRecoveredForegroundPackage(it.packageName) }
                val cleanEst = estimated.filter { !com.example.monitoring.InputMethodFilter.isInvalidRecoveredForegroundPackage(it.packageName) }
                Triple(measured, cleanRec, cleanEst)
            }
        }
    }

    // Section 5.4 — Cumulative curve of device total with optional selected app overlay
    val distributionCumulativeCurve: StateFlow<DistributionCumulativeCurveState> = combine(
        combine(
            sourceBundleFlow,
            dbProvider().estimationDao().observeAllEstimatedHourlyDevices(),
            distSelectedAppHourlyFlow
        ) { b, estDev, appTriple -> Triple(b, estDev, appTriple) },
        combine(
            _distributionFilter,
            _distributionCustomStart,
            _distributionCustomEnd,
            _distributionSelectedAppPkg
        ) { filter, cStart, cEnd, selPkg -> listOf(filter, cStart, cEnd, selPkg) },
        combine(
            _distributionCumMetric,
            _distributionCumDataSub,
            _distributionCumTransport
        ) { metric, dataSub, transport -> Triple(metric, dataSub, transport) }
    ) { sourceTriple, filterList, metricTriple ->
        val b = sourceTriple.first
        val estDevRows = sourceTriple.second
        val (appMeasuredRows, appRecoveredRows, appEstRows) = sourceTriple.third
        val filter = filterList[0] as DistributionHistoryFilter
        val cStart = filterList[1] as String
        val cEnd = filterList[2] as String
        val selPkg = filterList[3] as String?
        val (metric, dataSub, transport) = metricTriple

        if (b == null) {
            return@combine DistributionCumulativeCurveState(
                isLoading = true,
                metric = metric,
                dataSubMetric = dataSub,
                transport = transport,
                selectedAppPkg = selPkg
            )
        }

        val earliestDate = buildList {
            b.dailyRows.minOfOrNull { it.localDate }?.let(::add)
            if (b.displayMode == ScreenTimeDisplayMode.FULL) {
                b.recoveredDailyMap.keys.minOrNull()?.let(::add)
                b.recoveredHourlyByDate.keys.minOrNull()?.let(::add)
            }
        }.minOrNull()
        val tfState = TimeFilterState.fromDistributionFilter(filter, cStart, cEnd)
        val window = resolveTimeFilter(tfState, b.todayDate, earliestDate)
        val filterKey = "${tfState.encode()}_${b.displayMode.key}"
        val cacheKey = "sec54_cum:${filter.name}:${window.startDate}:${window.endDate}:${selPkg ?: "ALL"}:${metric.key}:${dataSub.key}:${transport.key}:${b.displayMode.key}:${b.dataVersion}"

        cache.getOrPut(cacheKey) {
            val measuredDevList = b.measuredHourlyByDate.values.flatten()
            val recDevList = if (b.displayMode == ScreenTimeDisplayMode.FULL) {
                b.recoveredHourlyByDate.values.flatten()
            } else emptyList()

            // In Full mode, merge estimated battery and OS-recovered network rows without touching measured tables
            val mergedDevList = if (b.displayMode == ScreenTimeDisplayMode.FULL && metric != AppCumulativeMetric.SCREEN_TIME) {
                measuredDevList + estDevRows.map { it.toHourlyDeviceAggregate() }
            } else measuredDevList

            val mergedAppList = if (b.displayMode == ScreenTimeDisplayMode.FULL && metric != AppCumulativeMetric.SCREEN_TIME) {
                appMeasuredRows + appEstRows.map { it.toHourlyAppAggregate() }
            } else appMeasuredRows

            val (devSeries, appSeries) = CumulativeCurveEngine.buildDeviceVsAppSeries(
                window = window,
                deviceHourly = mergedDevList,
                appHourly = mergedAppList,
                selectedPackageName = selPkg,
                recoveredDeviceHourly = recDevList,
                recoveredAppHourly = appRecoveredRows,
                metric = metric,
                dataSubMetric = dataSub,
                transport = transport,
                displayMode = b.displayMode,
                todayDate = b.todayDate,
                nowMs = b.nowMs
            )
            val hasEst = b.displayMode == ScreenTimeDisplayMode.FULL && (
                (metric == AppCumulativeMetric.SCREEN_TIME && (devSeries.recoveredTotalValue > 0.0 || appSeries.recoveredTotalValue > 0.0)) ||
                    (metric != AppCumulativeMetric.SCREEN_TIME && (
                        estDevRows.any { it.localDate in window.startDate..window.endDate } ||
                            appEstRows.any { it.localDate in window.startDate..window.endDate }
                        ))
                )
            val selAppName = selPkg?.let { p ->
                b.allAppDailyRecords.firstOrNull { it.packageName == p }?.appName?.takeIf(String::isNotBlank) ?: p
            }
            DistributionCumulativeCurveState(
                isLoading = false,
                metric = metric,
                dataSubMetric = dataSub,
                transport = transport,
                deviceSeries = devSeries,
                appSeries = appSeries,
                selectedAppPkg = selPkg,
                selectedAppName = selAppName,
                startDate = window.startDate,
                endDate = window.endDate,
                hasEstimatedContribution = hasEst,
                filterKey = filterKey
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), DistributionCumulativeCurveState())

    // Section 7 — Weekly Comparison & Multiweek Trends
    val weeklyComparisonState: StateFlow<WeeklyComparisonSnapshot?> = combine(
        sourceBundleFlow,
        _selectedWeekStart,
        _comparisonBaselineWeekStart,
        _multiweekSpan,
        _multiweekCustomStart,
        _multiweekCustomEnd
    ) { arr ->
        val b = arr[0] as WeeklySourceBundle? ?: return@combine null
        val targetSat = arr[1] as String
        val baseSat = arr[2] as String?
        val span = arr[3] as MultiweekSpan
        val cStart = arr[4] as String
        val cEnd = arr[5] as String

        cache.getOrPut("cmp:$targetSat:${baseSat ?: "prev"}:${span.name}:$cStart:$cEnd:${b.displayMode.key}:${b.hideSystemApps}:${b.dataVersion}") {
            WeeklyAnalyticsEngine.buildWeeklyComparison(
                targetWeekStart = targetSat,
                baselineWeekStart = baseSat,
                multiweekSpan = span,
                customMultiweekStart = cStart,
                customMultiweekEnd = cEnd,
                todayDate = b.todayDate,
                dailyMap = b.dailyMap,
                trackingEvidenceDates = b.trackingEvidenceDates,
                liveToday = b.liveToday,
                recoveredDailyMap = b.recoveredDailyMap,
                displayMode = b.displayMode,
                measuredHourlyByDate = b.measuredHourlyByDate,
                recoveredHourlyByDate = b.recoveredHourlyByDate,
                hiddenSystemMsByDate = b.hiddenSysMsByDate
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    // --- Actions ---
    fun invalidateCache() {
        cache.clear()
    }

    fun selectSubTab(tab: WeeklySubTab) {
        _activeSubTab.value = tab
    }

    fun goToPreviousWeek() {
        _selectedWeekStart.value = WeeklyCalendarUtils.shiftLocalDate(_selectedWeekStart.value, -7)
        // Reset explicit baseline if it became identical to selected week
        if (_comparisonBaselineWeekStart.value == _selectedWeekStart.value) {
            _comparisonBaselineWeekStart.value = null
        }
    }

    fun goToNextWeek() {
        val currentWeekSat = WeeklyCalendarUtils.startOfSatFriWeek(TimeAndFormatUtils.todayLocalDate())
        val next = WeeklyCalendarUtils.shiftLocalDate(_selectedWeekStart.value, 7)
        if (next <= currentWeekSat) {
            _selectedWeekStart.value = next
            if (_comparisonBaselineWeekStart.value == next) {
                _comparisonBaselineWeekStart.value = null
            }
        }
    }

    fun goToCurrentWeek() {
        _selectedWeekStart.value = WeeklyCalendarUtils.startOfSatFriWeek(TimeAndFormatUtils.todayLocalDate())
        _comparisonBaselineWeekStart.value = null
    }

    fun selectWeekStart(weekStartSat: String) {
        val normalized = WeeklyCalendarUtils.startOfSatFriWeek(weekStartSat)
        val currentWeekSat = WeeklyCalendarUtils.startOfSatFriWeek(TimeAndFormatUtils.todayLocalDate())
        _selectedWeekStart.value = minOf(normalized, currentWeekSat)
    }

    fun selectComparisonBaselineWeek(weekStartSat: String?) {
        _comparisonBaselineWeekStart.value = weekStartSat?.let { WeeklyCalendarUtils.startOfSatFriWeek(it) }
    }

    fun isCurrentWeekSelected(): Boolean {
        val currentWeekSat = WeeklyCalendarUtils.startOfSatFriWeek(TimeAndFormatUtils.todayLocalDate())
        return _selectedWeekStart.value >= currentWeekSat
    }

    // Section 5.4 independent actions (zero coupling!)
    fun selectDistributionFilter(filter: DistributionHistoryFilter) {
        _distributionFilter.value = filter
    }

    fun applyDistributionCustomRange(startDate: String, endDate: String) {
        if (startDate.length == 10 && endDate.length == 10) {
            _distributionCustomStart.value = minOf(startDate, endDate)
            _distributionCustomEnd.value = maxOf(startDate, endDate)
            _distributionFilter.value = DistributionHistoryFilter.CUSTOM
        }
    }

    fun selectDistributionApp(packageName: String?) {
        _distributionSelectedAppPkg.value = packageName
    }

    fun selectDistributionCumMetric(metric: AppCumulativeMetric) {
        _distributionCumMetric.value = metric
    }

    fun selectDistributionCumDataSub(sub: CumulativeVolumeMetric) {
        _distributionCumDataSub.value = sub
    }

    fun selectDistributionCumTransport(transport: CumulativeTransportFilter) {
        _distributionCumTransport.value = transport
    }

    // Multiweek Trend actions
    fun selectMultiweekSpan(span: MultiweekSpan) {
        _multiweekSpan.value = span
    }

    fun applyMultiweekCustomRange(startDate: String, endDate: String) {
        if (startDate.length == 10 && endDate.length == 10) {
            _multiweekCustomStart.value = minOf(startDate, endDate)
            _multiweekCustomEnd.value = maxOf(startDate, endDate)
            _multiweekSpan.value = MultiweekSpan.CUSTOM
        }
    }
}

private data class RawDbSnapshot(
    val dailyRows: List<DailyAggregateEntity>,
    val hourlyDates: List<String>,
    val appDaily: List<AppDailyRecordRow>,
    val batSessions: List<BatterySessionEntity>,
    val recoveredDaily: List<RecoveredDailyScreenEntity>
)

private fun EstimatedHourlyDeviceEntity.toHourlyDeviceAggregate(): HourlyDeviceAggregateEntity =
    HourlyDeviceAggregateEntity(
        hourStartEpoch = hourStartEpoch,
        localDate = localDate,
        year = year,
        month = month,
        dayOfMonth = dayOfMonth,
        hourOfDay = hourOfDay,
        screenOnMs = 0L, // Screen time comes from recovered_hourly_device_screen to avoid double counting
        screenOffMs = screenOffMs,
        wholeDeviceDischargeMah = wholeDeviceDischargeMah,
        screenOnDischargeMah = screenOnDischargeMah,
        screenOffDischargeMah = screenOffDischargeMah,
        appAttributedMah = appAttributedMah,
        unallocatedMah = unallocatedMah,
        reconciliationAdjustmentMah = reconciliationAdjustmentMah,
        totalEnergyJ = totalEnergyJ,
        screenOffEnergyJ = screenOffEnergyJ,
        wifiRxBytes = wifiRxBytes,
        wifiTxBytes = wifiTxBytes,
        mobileRxBytes = mobileRxBytes,
        mobileTxBytes = mobileTxBytes,
        quality = quality
    )

private fun EstimatedHourlyAppEntity.toHourlyAppAggregate(): com.example.data.db.HourlyAppAggregateEntity =
    com.example.data.db.HourlyAppAggregateEntity(
        packageName = packageName,
        hourStartEpoch = hourStartEpoch,
        localDate = localDate,
        year = year,
        month = month,
        dayOfMonth = dayOfMonth,
        hourOfDay = hourOfDay,
        totalForegroundMs = 0L, // Screen time comes from recovered_hourly_app_screen to avoid double counting
        onBatteryForegroundMs = onBatteryForegroundMs,
        chargingForegroundMs = chargingForegroundMs,
        sessionCount = sessionCount,
        launchCount = launchCount,
        attributedMah = attributedMah,
        attributedEnergyJ = attributedEnergyJ,
        wifiRxBytes = wifiRxBytes,
        wifiTxBytes = wifiTxBytes,
        mobileRxBytes = mobileRxBytes,
        mobileTxBytes = mobileTxBytes,
        measurementQuality = measurementQuality
    )
