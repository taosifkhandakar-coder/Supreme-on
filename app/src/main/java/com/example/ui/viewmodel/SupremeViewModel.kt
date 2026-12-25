package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import java.io.File
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.SupremeOnApplication
import com.example.data.db.AppDailyRecordRow
import com.example.data.db.AppUsageSummaryRow
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.DateHourAppMetricWithNameRow
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.HourAppTotalRow
import com.example.data.db.HourAverageRow
import com.example.data.db.MonitoringEventEntity
import com.example.data.db.MonthSummaryRow
import com.example.data.db.PowerSources
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.db.UsbConnectionEventEntity
import com.example.data.db.UsbDeviceEntity
import com.example.data.db.YearSummaryRow
import com.example.data.db.OperationReportEntity
import com.example.data.db.OperationReportStatuses
import com.example.data.db.OperationReportTypes
import com.example.data.prefs.SupremeSettings
import com.example.domain.EstimationStatus
import com.example.domain.StandardTimePreset
import com.example.domain.TimeFilterState
import com.example.domain.resolveTimeFilter
import com.example.domain.AdaptiveNetworkGroupingEngine
import com.example.domain.AggregateChargeDischargeSummary
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.AppAllCategoryRankingsSnapshot
import com.example.domain.AppCategoryRankId
import com.example.domain.AppDetailHistoryGranularity
import com.example.domain.AppNetworkAnalyticsBundle
import com.example.domain.AppNetworkSortBy
import com.example.domain.AppNetworkTransportFilter
import com.example.domain.AppResourceMeasurement
import com.example.domain.BackupInspectionResult
import com.example.domain.BatteryDegradationPrediction
import com.example.domain.BatteryMathEngine
import com.example.domain.CapacityEstimateSummary
import com.example.domain.CategoryLeaderboardSnapshot
import com.example.domain.CumulativeVolumeMetric
import com.example.domain.CumulativeVolumeRange
import com.example.domain.CumulativeVolumeSnapshot
import com.example.domain.DateRangePreset
import com.example.domain.DegradationHistoryPoint
import com.example.domain.DeviceInsight
import com.example.domain.GroupedIntervalEntry
import com.example.domain.GroupingResult
import com.example.domain.HistorySampleIntervalOption
import com.example.domain.InsightsEngine
import com.example.domain.IntervalAppUsageSummary
import com.example.domain.IntervalDisplayMode
import com.example.domain.LiveSignalSnapshot
import com.example.domain.LocalDateRange
import com.example.domain.MetricTotalHourlyTimeline
import com.example.domain.MetricTwentyFourHourProfile
import com.example.domain.MonitoringHistoryTimeFilter
import com.example.domain.MonitoringLiveStateSnapshot
import com.example.domain.MonitoringSessionOverview
import com.example.domain.NetworkSamplePoint
import com.example.domain.NetworkSessionAnalyticsSummary
import com.example.domain.NetworkSessionLifecycleEngine
import com.example.domain.NetworkSortOrder
import com.example.domain.NetworkViewFilter
import com.example.domain.RankingPeriod
import com.example.domain.RankingProfile
import com.example.domain.RawUidNetworkUsage
import com.example.domain.RecoveryOverviewSnapshot
import com.example.domain.RecoveryRunState
import com.example.domain.ResourceRankingEngine
import com.example.domain.ResourceRankingUiState
import com.example.domain.ResourceScoringCoefficients
import com.example.domain.App24hContributionOverlay
import com.example.domain.DeviceHourly24hContext
import com.example.domain.RestoreMergeReport
import com.example.domain.RollingSpeedSnapshot
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.SelectedApp24hAnalyticsSummary
import com.example.domain.UidNetworkBaseline
import com.example.domain.SessionScreenSplitSummary
import com.example.domain.SpeedDisplayUnit
import com.example.domain.StatisticalScreenOnEstimate
import com.example.domain.StorageStatsSnapshot
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TotalHourlyTimeline
import com.example.domain.TrueBatteryAppHistoryBucket
import com.example.domain.TrueBatteryAppSummary
import com.example.domain.TrueBatteryFilterPreset
import com.example.domain.TrueBatteryOverviewSummary
import com.example.domain.TrueBatteryRangeBundle
import com.example.domain.TrueBatteryRepository
import com.example.domain.TrueBatteryTrendGranularity
import com.example.domain.TrueBatteryTrendPoint
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.domain.TwentyFourHourProfile
import com.example.domain.TwentyFourHourSelectableApp
import com.example.domain.UsageMetricFilter
import com.example.data.db.MeasurementQuality
import com.example.monitoring.TrueBatteryCollectionState
import java.util.Calendar
import com.example.monitoring.LiveBatterySnapshot
import com.example.monitoring.LiveForegroundSnapshot
import com.example.monitoring.LiveNetworkSnapshot
import com.example.monitoring.Mode4SessionMetrics
import com.example.monitoring.MonitoringHealthSnapshot
import com.example.monitoring.NetworkAndUsageStatsReader
import com.example.monitoring.OverlayRuntimeSnapshot
import com.example.monitoring.PermissionChecker
import com.example.monitoring.SupremeMonitoringService
import com.example.monitoring.TodayWholeDeviceCounters
import com.example.overlay.LiveNetworkInfoField
import com.example.overlay.OverlayService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs

enum class UsageSortOption(val label: String, val metric: UsageMetricFilter) {
    FOREGROUND_TIME("Foreground Time", UsageMetricFilter.TIME),
    ON_BATTERY_TIME("On-Battery Time", UsageMetricFilter.TIME),
    SESSIONS("Sessions", UsageMetricFilter.TIME),
    BATTERY_MAH("Battery (mAh)", UsageMetricFilter.BATTERY_USED),
    TRUE_BATTERY_MAH("True Use (mAh)", UsageMetricFilter.BATTERY_USED),
    BATTERY_RATE("Drain Rate (%/h)", UsageMetricFilter.BATTERY_USED),
    ENERGY_J("Energy (J)", UsageMetricFilter.BATTERY_USED),
    AVG_POWER("Avg Power (W)", UsageMetricFilter.BATTERY_USED),
    NETWORK_TOTAL("Total Data", UsageMetricFilter.NETWORK_USED),
    NETWORK_WIFI("Wi-Fi Data", UsageMetricFilter.NETWORK_USED),
    NETWORK_MOBILE("Mobile Data", UsageMetricFilter.NETWORK_USED),
    RANKING_POINTS("Ranking Points", UsageMetricFilter.ALL);

    companion object {
        fun defaultFor(metric: UsageMetricFilter): UsageSortOption = when (metric) {
            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> FOREGROUND_TIME
            UsageMetricFilter.BATTERY_USED -> BATTERY_MAH
            UsageMetricFilter.NETWORK_USED -> NETWORK_TOTAL
        }

        fun optionsFor(metric: UsageMetricFilter, rankingEnabled: Boolean = false): List<UsageSortOption> = when (metric) {
            UsageMetricFilter.ALL -> buildList {
                add(FOREGROUND_TIME)
                add(BATTERY_MAH)
                add(TRUE_BATTERY_MAH)
                if (rankingEnabled) add(RANKING_POINTS)
                add(BATTERY_RATE)
                add(NETWORK_TOTAL)
                add(ON_BATTERY_TIME)
                add(ENERGY_J)
                add(AVG_POWER)
                add(NETWORK_WIFI)
                add(NETWORK_MOBILE)
                add(SESSIONS)
            }
            else -> entries.filter { it.metric == metric }
        }
    }
}

enum class TrueBatteryViewMode(val label: String) {
    COMBINED("Combined"),
    FOREGROUND("Foreground"),
    BACKGROUND("Background")
}

enum class TrueBatterySortOption(val label: String) {
    TOTAL_MAH("Total mAh"),
    FOREGROUND_MAH("FG mAh"),
    BACKGROUND_MAH("BG mAh"),
    ENERGY_J("Energy (J)"),
    MAH_PER_HR("Avg Rate"),
    ACTIVE_TIME("Active Time")
}

enum class NetworkSortOption(val label: String) {
    TOTAL("Total Data"),
    DOWNLOAD("Download"),
    UPLOAD("Upload"),
    WIFI("Wi-Fi"),
    MOBILE("Mobile Data")
}

enum class HistoryDeleteCategory(val label: String) {
    APP_USAGE("Application Usage History"),
    SCREEN_TIME("Screen-Time History"),
    BATTERY("Battery Discharge History"),
    BATTERY_HEALTH("Battery Health Records"),
    TRUE_BATTERY_USE("True Battery Use History"),
    NETWORK("Network History"),
    USB("USB Peripheral History"),
    CHARGING("Charging & Power History"),
    COMPLETE("Complete Monitoring History")
}

sealed interface HierarchyLevel {
    data object Lifetime : HierarchyLevel
    data class Year(val year: Int) : HierarchyLevel
    data class Month(val year: Int, val month: Int) : HierarchyLevel
    data class Day(val localDate: String) : HierarchyLevel
    data class Hour(val localDate: String, val hourStartEpoch: Long, val hourOfDay: Int) : HierarchyLevel
}

data class BatteryHealthOverview(
    val designCapacityMah: Double,
    val charging100: CapacityEstimateSummary,
    val discharging100: CapacityEstimateSummary,
    val combined100: CapacityEstimateSummary,
    val recent60Day: CapacityEstimateSummary
)

data class AppPackageMetadata(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long?,
    val firstInstallTimeMs: Long?,
    val lastUpdateTimeMs: Long?,
    val targetSdk: Int?,
    val minSdk: Int?,
    val categoryLabel: String?,
    val apkSizeBytes: Long?,
    val isSystemApp: Boolean
)

@OptIn(ExperimentalCoroutinesApi::class)
class SupremeViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as SupremeOnApplication).container
    private val db get() = container.database
    private val settingsStore = container.settingsStore
    private val bus = container.telemetryBus

    val settings: StateFlow<SupremeSettings> = settingsStore.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, SupremeSettings())

    // UI-facing telemetry flows gated by autoUiRefreshEnabled (manual refresh always pulls latest)
    private val _uiBattery = MutableStateFlow(bus.battery.value)
    val liveBattery: StateFlow<LiveBatterySnapshot> = _uiBattery.asStateFlow()

    private val _uiForeground = MutableStateFlow(bus.foreground.value)
    val liveForeground: StateFlow<LiveForegroundSnapshot> = _uiForeground.asStateFlow()

    private val _uiNetwork = MutableStateFlow(bus.network.value)
    val liveNetwork: StateFlow<LiveNetworkSnapshot> = _uiNetwork.asStateFlow()

    private val _uiHealth = MutableStateFlow(bus.health.value)
    val monitoringHealth: StateFlow<MonitoringHealthSnapshot> = _uiHealth.asStateFlow()

    private val _uiTodayScreenOnLiveMs = MutableStateFlow(bus.todayScreenOnMs.value)
    val todayScreenOnLiveMs: StateFlow<Long> = _uiTodayScreenOnLiveMs.asStateFlow()

    private val _uiTodayAllAppAvgPowerW = MutableStateFlow(bus.todayAllAppAvgPowerW.value)
    val todayAllAppAvgPowerW: StateFlow<Double?> = _uiTodayAllAppAvgPowerW.asStateFlow()

    private val _uiLiveOpenHourlyScreenOnMs = MutableStateFlow(bus.liveOpenHourlyScreenOnMs.value)
    val liveOpenHourlyScreenOnMs: StateFlow<List<Long>> = _uiLiveOpenHourlyScreenOnMs.asStateFlow()

    private val _uiTodayCounters = MutableStateFlow(bus.todayCounters.value)
    val todayCounters: StateFlow<TodayWholeDeviceCounters> = _uiTodayCounters.asStateFlow()

    val overlayRuntime: StateFlow<OverlayRuntimeSnapshot> = bus.overlayRuntime

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _lastUiRefreshMs = MutableStateFlow(System.currentTimeMillis())
    val lastUiRefreshMs: StateFlow<Long> = _lastUiRefreshMs.asStateFlow()

    private val _refreshTick = MutableStateFlow(0)
    val refreshTick: StateFlow<Int> = _refreshTick.asStateFlow()

    val screenTimeDisplayMode: StateFlow<ScreenTimeDisplayMode> =
        container.screenTimeRepository.displayModeFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, ScreenTimeDisplayMode.COMPLETE)

    val recoveryOverview: StateFlow<RecoveryOverviewSnapshot> =
        container.screenTimeRepository.recoveryOverviewFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, RecoveryOverviewSnapshot())

    val recoveryRunState: StateFlow<RecoveryRunState> = container.screenTimeRecoveryEngine.state

    val recoveredDailyRows: StateFlow<List<RecoveredDailyScreenEntity>> =
        container.screenTimeRepository.observeAllRecoveredDaily()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recoveredDailyByDate: StateFlow<Map<String, RecoveredDailyScreenEntity>> =
        recoveredDailyRows
            .map { rows -> rows.associateBy { it.localDate } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val recoveredAllHourlyApps: StateFlow<List<RecoveredHourlyAppScreenEntity>> =
        container.screenTimeRepository.observeAllRecoveredHourlyApps()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recoveredAllHourlyDevice: StateFlow<List<RecoveredHourlyDeviceScreenEntity>> =
        container.screenTimeRepository.observeAllRecoveredHourlyDevice()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val recoveredHourlyDeviceForToday: StateFlow<List<RecoveredHourlyDeviceScreenEntity>> = _refreshTick
        .flatMapLatest { container.screenTimeRepository.observeRecoveredHourlyDeviceForDate(todayDate) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val estimationStatus: StateFlow<EstimationStatus?> =
        container.estimationRepository.estimationStatusFlow
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _estimationRunning = MutableStateFlow(false)
    val estimationRunning: StateFlow<Boolean> = _estimationRunning.asStateFlow()

    private val _repairRunning = MutableStateFlow(false)
    val repairRunning: StateFlow<Boolean> = _repairRunning.asStateFlow()

    private val _lastRepairSummary = MutableStateFlow<String?>(null)
    val lastRepairSummary: StateFlow<String?> = _lastRepairSummary.asStateFlow()

    private val _sealStatus = MutableStateFlow<com.example.domain.SealStatusSnapshot?>(null)
    val sealStatus: StateFlow<com.example.domain.SealStatusSnapshot?> = _sealStatus.asStateFlow()

    private val _sealingRunning = MutableStateFlow(false)
    val sealingRunning: StateFlow<Boolean> = _sealingRunning.asStateFlow()

    val recentOperationReports: StateFlow<List<OperationReportEntity>> =
        container.estimationRepository.observeRecentReports(50)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val backupOperationReports: StateFlow<List<OperationReportEntity>> =
        container.estimationRepository.observeReportsByType(OperationReportTypes.BACKUP, 30)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _lastOperationReport = MutableStateFlow<OperationReportEntity?>(null)
    val lastOperationReport: StateFlow<OperationReportEntity?> = _lastOperationReport.asStateFlow()

    fun clearLastOperationReport() {
        _lastOperationReport.value = null
    }

    val weeklyAnalytics: WeeklyAnalyticsController by lazy {
        WeeklyAnalyticsController(
            scope = viewModelScope,
            dbProvider = { db },
            settingsFlow = settings,
            todayCountersFlow = todayCounters,
            refreshTickFlow = refreshTick,
            recoveredDailyFlow = recoveredDailyRows,
            displayModeFlow = screenTimeDisplayMode,
            effectiveUsageRepository = container.effectiveUsageRepository
        )
    }

    private val _selectedUsageMetric = MutableStateFlow(UsageMetricFilter.TIME)
    val selectedUsageMetric: StateFlow<UsageMetricFilter> = _selectedUsageMetric.asStateFlow()

    private val _usageTimeFilter = MutableStateFlow(TimeFilterState(type = StandardTimePreset.TODAY))
    val usageTimeFilter: StateFlow<TimeFilterState> = _usageTimeFilter.asStateFlow()

    private val _selectedPreset = MutableStateFlow(DateRangePreset.TODAY)
    val selectedPreset: StateFlow<DateRangePreset> = _selectedPreset.asStateFlow()

    private val _customStartDate = MutableStateFlow(TimeAndFormatUtils.todayLocalDate())
    val customStartDate: StateFlow<String> = _customStartDate.asStateFlow()

    private val _customEndDate = MutableStateFlow(TimeAndFormatUtils.todayLocalDate())
    val customEndDate: StateFlow<String> = _customEndDate.asStateFlow()

    val activeDateRange: StateFlow<LocalDateRange> = combine(
        _usageTimeFilter,
        settings,
        _refreshTick
    ) { filter, s, _ ->
        val earliest = TimeAndFormatUtils.formatLocalDate(s.installEpochMs)
        resolveTimeFilter(
            state = filter,
            todayDate = TimeAndFormatUtils.todayLocalDate(),
            earliestDate = earliest
        ).toLocalDateRange()
    }.stateIn(
        viewModelScope,
        SharingStarted.Lazily,
        TimeAndFormatUtils.resolveDateRange(DateRangePreset.TODAY)
    )

    fun updateUsageTimeFilter(next: TimeFilterState) {
        _usageTimeFilter.value = next
        val resolved = resolveTimeFilter(
            state = next,
            todayDate = TimeAndFormatUtils.todayLocalDate(),
            earliestDate = TimeAndFormatUtils.formatLocalDate(settings.value.installEpochMs)
        )
        _customStartDate.value = resolved.startDate
        _customEndDate.value = resolved.endDate
        _selectedPreset.value = when {
            next.type == StandardTimePreset.TODAY && next.offset == 0 -> DateRangePreset.TODAY
            next.type == StandardTimePreset.TODAY && next.offset == -1 -> DateRangePreset.YESTERDAY
            next.type == StandardTimePreset.THIS_WEEK && next.offset == 0 -> DateRangePreset.THIS_WEEK
            next.type == StandardTimePreset.LAST_X_DAYS && next.lastXDays == 7 && next.offset == 0 -> DateRangePreset.LAST_7_DAYS
            next.type == StandardTimePreset.LAST_X_DAYS && next.lastXDays == 30 && next.offset == 0 -> DateRangePreset.LAST_30_DAYS
            next.type == StandardTimePreset.THIS_MONTH && next.offset == 0 -> DateRangePreset.THIS_MONTH
            next.type == StandardTimePreset.THIS_MONTH && next.offset == -1 -> DateRangePreset.LAST_MONTH
            next.type == StandardTimePreset.THIS_YEAR && next.offset == 0 -> DateRangePreset.THIS_YEAR
            next.type == StandardTimePreset.LIFETIME -> DateRangePreset.LIFETIME
            else -> DateRangePreset.CUSTOM
        }
    }

    private val _hourlyProfileDate = MutableStateFlow(TimeAndFormatUtils.todayLocalDate())
    val hourlyProfileDate: StateFlow<String> = _hourlyProfileDate.asStateFlow()

    // Independent date / range selection for 24H Part Two & Hierarchy drill-down
    private val _timelineDateRange = MutableStateFlow(
        TimeAndFormatUtils.todayLocalDate() to TimeAndFormatUtils.todayLocalDate()
    )
    val timelineDateRange: StateFlow<Pair<String, String>> = _timelineDateRange.asStateFlow()

    // Unified arbitrary day participation filter for 24-Hour Screen-On & Metric Analysis (null = all recorded days)
    private val _selected24hDates = MutableStateFlow<Set<String>?>(null)
    val selected24hDates: StateFlow<Set<String>?> = _selected24hDates.asStateFlow()

    // Selected individual app package for 24H Profile App Contribution overlay (null = All Apps)
    private val _selected24hAppPkg = MutableStateFlow<String?>(null)
    val selected24hAppPkg: StateFlow<String?> = _selected24hAppPkg.asStateFlow()

    private val _hierarchyLevel = MutableStateFlow<HierarchyLevel>(HierarchyLevel.Lifetime)
    val hierarchyLevel: StateFlow<HierarchyLevel> = _hierarchyLevel.asStateFlow()

    private val _selectedHourApps = MutableStateFlow<List<HourlyAppAggregateEntity>>(emptyList())
    val selectedHourApps: StateFlow<List<HourlyAppAggregateEntity>> = _selectedHourApps.asStateFlow()

    /**
     * Gates a Room database Flow by [SupremeSettings.autoUiRefreshEnabled]:
     * - When Auto UI Refresh is ON, emits every DB update immediately.
     * - When Auto UI Refresh is OFF, holds the visible snapshot steady while background monitoring
     *   continues writing to SQLite, until the user taps Manual Refresh ([_refreshTick]), changes
     *   an explicit view filter ([allowNextOnFilterChange]), or re-enables Auto UI Refresh.
     */
    private fun <T> Flow<T>.gateDbByAutoRefresh(
        initialValue: T,
        allowNextOnFilterChange: Flow<*>? = null
    ): StateFlow<T> {
        val state = MutableStateFlow(initialValue)
        var hasLoadedOnce = false
        var latestValue: T = initialValue
        var allowNextEmission = true

        if (allowNextOnFilterChange != null) {
            viewModelScope.launch {
                allowNextOnFilterChange.collect {
                    allowNextEmission = true
                }
            }
        }
        viewModelScope.launch {
            this@gateDbByAutoRefresh.collect { value ->
                latestValue = value
                if (!hasLoadedOnce || allowNextEmission || settings.value.autoUiRefreshEnabled) {
                    hasLoadedOnce = true
                    allowNextEmission = false
                    state.value = value
                }
            }
        }
        viewModelScope.launch {
            _refreshTick.collect { tick ->
                if (tick > 0) {
                    allowNextEmission = true
                    state.value = latestValue
                }
            }
        }
        viewModelScope.launch {
            settings.map { it.autoUiRefreshEnabled }.distinctUntilChanged().collect { enabled ->
                if (enabled) {
                    state.value = latestValue
                }
            }
        }
        return state.asStateFlow()
    }

    // Today's data for Home Dashboard
    val todayDate: String get() = TimeAndFormatUtils.todayLocalDate()

    val todayAggregate: StateFlow<DailyAggregateEntity?> = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeDailyAggregatesInRange(todayDate, todayDate).map { it.firstOrNull() } }
        .gateDbByAutoRefresh(null)

    val todayMeasuredAggregate: StateFlow<DailyAggregateEntity?> = _refreshTick
        .flatMapLatest { db.usageDao().observeDailyAggregatesInRange(todayDate, todayDate).map { it.firstOrNull() } }
        .gateDbByAutoRefresh(null)

    val last30DaysAggregates: StateFlow<List<DailyAggregateEntity>> = _refreshTick
        .flatMapLatest {
            val range = TimeAndFormatUtils.resolveDateRange(DateRangePreset.LAST_30_DAYS)
            container.effectiveUsageRepository.observeDailyAggregatesInRange(range.startDate, range.endDate)
        }
        .gateDbByAutoRefresh(emptyList())

    val cycleDailyAggregates: StateFlow<List<DailyAggregateEntity>> = combine(
        _refreshTick,
        settings.map { it.billingCycleStartDay.coerceIn(1, 28) }.distinctUntilChanged()
    ) { _, startDay -> startDay }
        .flatMapLatest { startDay ->
            val cycle = com.example.domain.MobileDataCycleEngine.resolveBillingCycleWindow(startDay)
            container.effectiveUsageRepository.observeDailyAggregatesInRange(cycle.startDate, cycle.endDate)
        }
        .gateDbByAutoRefresh(emptyList())

    val todayTopApps: StateFlow<List<AppUsageSummaryRow>> = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeAppUsageSummaryInRange(todayDate, todayDate) }
        .gateDbByAutoRefresh(emptyList())

    // Period-filtered aggregates for Usage & Network screens (merged in Full mode)
    val rangeDailyAggregates: StateFlow<List<DailyAggregateEntity>> = activeDateRange
        .flatMapLatest { r -> container.effectiveUsageRepository.observeDailyAggregatesInRange(r.startDate, r.endDate) }
        .gateDbByAutoRefresh(emptyList(), allowNextOnFilterChange = activeDateRange)

    val rangeAppUsage: StateFlow<List<AppUsageSummaryRow>> = activeDateRange
        .flatMapLatest { r -> container.effectiveUsageRepository.observeAppUsageSummaryInRange(r.startDate, r.endDate) }
        .gateDbByAutoRefresh(emptyList(), allowNextOnFilterChange = activeDateRange)

    val effectiveRangeAppUsage: StateFlow<List<com.example.domain.EffectiveAppUsageSummary>> = activeDateRange
        .flatMapLatest { r -> container.effectiveUsageRepository.observeEffectiveAppUsageSummaryInRange(r.startDate, r.endDate) }
        .gateDbByAutoRefresh(emptyList(), allowNextOnFilterChange = activeDateRange)

    // 24-Hour Screen-Time Profile (Fix 2: device + app hourly aggregates)
    val selectedDateHourlyDevice: StateFlow<List<HourlyDeviceAggregateEntity>> = combine(
        _hourlyProfileDate,
        _refreshTick
    ) { d, _ -> d }
        .flatMapLatest { d -> container.effectiveUsageRepository.observeHourlyDeviceAggregatesForDate(d) }
        .gateDbByAutoRefresh(emptyList(), allowNextOnFilterChange = _hourlyProfileDate)

    val selectedDateHourlyAppTotals: StateFlow<List<HourAppTotalRow>> = combine(
        _hourlyProfileDate,
        _refreshTick
    ) { d, _ -> d }
        .flatMapLatest { d -> container.effectiveUsageRepository.observeHourlyAppTotalsForDate(d) }
        .gateDbByAutoRefresh(emptyList(), allowNextOnFilterChange = _hourlyProfileDate)

    val historicalHourlyAverages: StateFlow<List<HourAverageRow>> = combine(
        _hourlyProfileDate,
        _refreshTick
    ) { d, _ -> d }
        .flatMapLatest { d -> container.effectiveUsageRepository.observeHistoricalHourlyAverages(d) }
        .gateDbByAutoRefresh(emptyList(), allowNextOnFilterChange = _hourlyProfileDate)

    // Improve 1 (24H) Part One: Long-term 24-Hour Usage Profile across entire tracking period
    // Independent of Part Two's selected timeline date/range!
    private val allHourlyDeviceScreenFlow = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeAllHourlyDeviceScreenTime() }
        .gateDbByAutoRefresh(emptyList())

    private val allHourlyAppTotalsFlow = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeAllHourlyAppTotals() }
        .gateDbByAutoRefresh(emptyList())

    private val allDailyDatesScreenFlow = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeAllDailyDatesAndScreenTime() }
        .gateDbByAutoRefresh(emptyList())

    val allAppDailyRecords: StateFlow<List<AppDailyRecordRow>> = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeAllAppDailyRecords() }
        .gateDbByAutoRefresh(emptyList())

    val allDailyScreenOnByDate: StateFlow<Map<String, Long>> = allDailyDatesScreenFlow
        .map { rows -> rows.associate { it.localDate to it.screenOnMs } }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyMap())

    val twentyFourHourProfile: StateFlow<TwentyFourHourProfile> = combine(
        combine(allHourlyDeviceScreenFlow, allHourlyAppTotalsFlow, allDailyDatesScreenFlow) { dev, app, daily ->
            Triple(dev, app, daily)
        },
        liveOpenHourlyScreenOnMs,
        settings,
        _selected24hDates
    ) { dbTriple, liveOpen, s, selectedDates ->
        val (devRows, appRows, dailyRows) = dbTriple
        TwentyFourHourAnalyticsEngine.buildUsageProfile(
            allHourlyDevice = devRows,
            allHourlyAppTotals = appRows,
            allDailyRecords = dailyRows,
            todayLiveOpenHourlyMs = liveOpen,
            todayDate = TimeAndFormatUtils.todayLocalDate(),
            installEpochMs = s.installEpochMs,
            includedDates = selectedDates
        )
    }.stateIn(viewModelScope, SharingStarted.Lazily, TwentyFourHourProfile())

    // Improve 1 (24H) Part Two: Total Hourly Timeline for any selected single date or date range
    private val timelineDeviceInRangeFlow = combine(_timelineDateRange, _refreshTick) { r, _ -> r }
        .flatMapLatest { (s, e) -> container.effectiveUsageRepository.observeHourlyDeviceScreenInRange(s, e) }
        .gateDbByAutoRefresh(emptyList(), allowNextOnFilterChange = _timelineDateRange)

    private val timelineAppsInRangeFlow = combine(_timelineDateRange, _refreshTick) { r, _ -> r }
        .flatMapLatest { (s, e) -> container.effectiveUsageRepository.observeHourlyAppsInRange(s, e) }
        .gateDbByAutoRefresh(emptyList(), allowNextOnFilterChange = _timelineDateRange)

    private val timelineDailyInRangeFlow = combine(_timelineDateRange, _refreshTick) { r, _ -> r }
        .flatMapLatest { (s, e) -> container.effectiveUsageRepository.observeDailyDatesAndScreenInRange(s, e) }
        .gateDbByAutoRefresh(emptyList(), allowNextOnFilterChange = _timelineDateRange)

    private val timelineDbBundleFlow = combine(
        _timelineDateRange,
        timelineDeviceInRangeFlow,
        timelineAppsInRangeFlow,
        timelineDailyInRangeFlow
    ) { range, devRows, appRows, dailyRows ->
        Quadruple(range, devRows, appRows, dailyRows)
    }

    val totalHourlyTimeline: StateFlow<TotalHourlyTimeline> = combine(
        timelineDbBundleFlow,
        liveOpenHourlyScreenOnMs,
        liveForeground,
        liveBattery
    ) { bundle, liveOpen, fg, bat ->
        val (range, devRows, appRows, dailyRows) = bundle
        val nowMs = System.currentTimeMillis()
        val todayStr = TimeAndFormatUtils.todayLocalDate(nowMs)
        val curHour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
        TwentyFourHourAnalyticsEngine.buildTotalHourlyTimeline(
            startDate = range.first,
            endDate = range.second,
            hourlyDeviceInRange = devRows,
            hourlyAppsInRange = appRows,
            dailyRecordsInRange = dailyRows,
            todayDate = todayStr,
            currentLocalHour = curHour,
            todayLiveOpenHourlyMs = liveOpen,
            liveActivePkg = fg.packageName,
            liveActiveAppName = fg.appName,
            liveActiveSessionElapsedMs = fg.activeSessionElapsedMs,
            liveActiveSessionOnBatMs = if (!bat.isCharging) fg.activeSessionElapsedMs else 0L,
            liveActiveSessionMah = fg.activeSessionMah.takeIf { it > 0.0 },
            appLabelResolver = ::getAppLabel
        )
    }.stateIn(viewModelScope, SharingStarted.Lazily, TotalHourlyTimeline())

    // Dynamic Metric-Aware 24-Hour Profile & Hourly Timeline (TIME / BATTERY_USED / NETWORK_USED)
    private val allHourlyDeviceMetricsFlow = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeAllHourlyDeviceMetrics() }
        .gateDbByAutoRefresh(emptyList())

    private val allHourlyAppMetricsFlow = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeAllHourlyAppMetrics() }
        .gateDbByAutoRefresh(emptyList())

    private val allDailyMetricRecordsFlow = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeAllDailyMetricRecords() }
        .gateDbByAutoRefresh(emptyList())

    private val allHourlyAppMetricsWithNameFlow = _refreshTick
        .flatMapLatest { container.effectiveUsageRepository.observeAllHourlyAppMetricsWithName() }
        .gateDbByAutoRefresh(emptyList())

    val available24hDates: StateFlow<List<String>> = combine(
        allHourlyDeviceMetricsFlow,
        allHourlyAppMetricsFlow,
        allDailyMetricRecordsFlow,
        liveOpenHourlyScreenOnMs,
        liveForeground
    ) { devRows, appRows, dailyRows, liveOpen, fg ->
        val todayStr = TimeAndFormatUtils.todayLocalDate()
        val set = HashSet<String>()
        devRows.forEach { if (it.localDate <= todayStr && (it.screenOnMs > 0L || (it.wholeDeviceDischargeMah ?: 0.0) > 0.0 || (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) + (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L) > 0L)) set.add(it.localDate) }
        appRows.forEach { if (it.localDate <= todayStr && (it.totalForegroundMs > 0L || (it.attributedMah ?: 0.0) > 0.0 || (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) + (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L) > 0L)) set.add(it.localDate) }
        dailyRows.forEach { if (it.localDate <= todayStr && (it.screenOnMs > 0L || (it.wholeDeviceDischargeMah ?: 0.0) > 0.0 || (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) + (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L) > 0L)) set.add(it.localDate) }
        if (liveOpen.any { it > 0L } || fg.activeSessionElapsedMs > 0L) {
            set.add(todayStr)
        }
        set.sortedDescending()
    }.stateIn(viewModelScope, SharingStarted.Lazily, listOf(TimeAndFormatUtils.todayLocalDate()))

    private val metricProfileDbBundleFlow = combine(
        _selectedUsageMetric,
        allHourlyDeviceMetricsFlow,
        allHourlyAppMetricsFlow,
        allDailyMetricRecordsFlow
    ) { metric, devRows, appRows, dailyRows ->
        Quadruple(metric, devRows, appRows, dailyRows)
    }

    val metricTwentyFourHourProfile: StateFlow<MetricTwentyFourHourProfile> = combine(
        metricProfileDbBundleFlow,
        liveOpenHourlyScreenOnMs,
        liveForeground,
        _selected24hDates
    ) { bundle, liveOpen, fg, selectedDates ->
        val (metric, devRows, appRows, dailyRows) = bundle
        val nowMs = System.currentTimeMillis()
        val todayStr = TimeAndFormatUtils.todayLocalDate(nowMs)
        val curHour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
        TwentyFourHourAnalyticsEngine.buildMetricUsageProfile(
            metric = metric,
            allHourlyDevice = devRows,
            allHourlyAppTotals = appRows,
            allDailyRecords = dailyRows,
            todayLiveOpenHourlyMs = liveOpen,
            todayDate = todayStr,
            currentLocalHour = curHour,
            liveActiveSessionMah = fg.activeSessionMah,
            includedDates = selectedDates
        )
    }.stateIn(viewModelScope, SharingStarted.Lazily, MetricTwentyFourHourProfile())

    private val timelineMetricDbBundleFlow = combine(
        _selectedUsageMetric,
        allHourlyDeviceMetricsFlow,
        allHourlyAppMetricsWithNameFlow,
        allDailyMetricRecordsFlow,
        _selected24hDates
    ) { metric, devRows, appRowsWithName, dailyRows, selectedDates ->
        Quintuple(metric, devRows, appRowsWithName, dailyRows, selectedDates)
    }

    val metricHourlyTimeline: StateFlow<MetricTotalHourlyTimeline> = combine(
        timelineMetricDbBundleFlow,
        available24hDates,
        liveOpenHourlyScreenOnMs,
        liveForeground,
        liveBattery
    ) { bundle, availDates, liveOpen, fg, bat ->
        val (metric, devRows, appRowsWithName, dailyRows, selectedDates) = bundle
        val nowMs = System.currentTimeMillis()
        val todayStr = TimeAndFormatUtils.todayLocalDate(nowMs)
        val curHour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
        val effectiveDates = selectedDates ?: availDates.toSet().ifEmpty { null }
        val startDate = effectiveDates?.minOrNull() ?: todayStr
        val endDate = effectiveDates?.maxOrNull() ?: todayStr
        val aggregatedApps = TwentyFourHourAnalyticsEngine.aggregateHourlyAppMetricsForDates(
            rows = appRowsWithName,
            includedDates = effectiveDates
        )
        TwentyFourHourAnalyticsEngine.buildMetricHourlyTimeline(
            metric = metric,
            startDate = startDate,
            endDate = endDate,
            hourlyDeviceInRange = devRows,
            hourlyAppsInRange = aggregatedApps,
            dailyRecordsInRange = dailyRows,
            todayDate = todayStr,
            currentLocalHour = curHour,
            todayLiveOpenHourlyMs = liveOpen,
            liveActivePkg = fg.packageName,
            liveActiveAppName = fg.appName,
            liveActiveSessionElapsedMs = fg.activeSessionElapsedMs,
            liveActiveSessionOnBatMs = if (!bat.isCharging) fg.activeSessionElapsedMs else 0L,
            liveActiveSessionMah = fg.activeSessionMah.takeIf { it > 0.0 },
            liveActiveSessionEnergyJ = fg.activeSessionEnergyJ.takeIf { it > 0.0 },
            appLabelResolver = ::getAppLabel,
            includedDates = effectiveDates
        )
    }.stateIn(viewModelScope, SharingStarted.Lazily, MetricTotalHourlyTimeline())

    // Location A (App Intelligence) device-wide 24-hour context
    val deviceHourly24hContext: StateFlow<DeviceHourly24hContext> = combine(
        allHourlyDeviceScreenFlow,
        allHourlyAppTotalsFlow,
        allDailyDatesScreenFlow,
        liveOpenHourlyScreenOnMs
    ) { devRows, appRows, dailyRows, liveOpen ->
        TwentyFourHourAnalyticsEngine.buildDeviceHourly24hContext(
            allHourlyDevice = devRows,
            allHourlyAppTotals = appRows,
            allDailyRecords = dailyRows,
            todayLiveOpenHourlyMs = liveOpen,
            todayDate = TimeAndFormatUtils.todayLocalDate()
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, DeviceHourly24hContext())

    private val allAppIdentitiesFlow = _refreshTick
        .flatMapLatest { db.usageDao().observeAllAppIdentities() }
        .gateDbByAutoRefresh(emptyList())

    // Searchable & lightweight catalog of selectable apps for Main 24H Profile
    val selectable24hApps: StateFlow<List<TwentyFourHourSelectableApp>> = combine(
        allAppDailyRecords,
        allAppIdentitiesFlow,
        _selected24hDates,
        _selectedUsageMetric,
        liveForeground
    ) { dailyRecords, identities, selectedDates, metric, fg ->
        TwentyFourHourAnalyticsEngine.buildSelectable24hApps(
            allAppDailyRecords = dailyRecords,
            allIdentities = identities,
            includedDates = selectedDates,
            todayDate = TimeAndFormatUtils.todayLocalDate(),
            activeMetric = metric,
            liveActivePkg = fg.packageName,
            liveActiveAppName = fg.appName,
            liveActiveElapsedMs = fg.activeSessionElapsedMs,
            liveActiveMah = fg.activeSessionMah,
            appLabelResolver = ::getAppLabel
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val appContributionDbBundleFlow = combine(
        allHourlyAppMetricsWithNameFlow,
        allAppDailyRecords,
        allDailyMetricRecordsFlow,
        _selected24hDates
    ) { hourlyAppsWithName, appDaily, devDaily, selectedDates ->
        Quadruple(hourlyAppsWithName, appDaily, devDaily, selectedDates)
    }

    private val appContributionUiBundleFlow = combine(
        _selected24hAppPkg,
        _selectedUsageMetric,
        metricTwentyFourHourProfile,
        liveOpenHourlyScreenOnMs
    ) { selectedPkg, metric, devProfile, liveOpen ->
        Quadruple(selectedPkg, metric, devProfile, liveOpen)
    }

    // Location B: Combined 24H App Contribution overlay + Dynamic Selected-App Summary
    val selected24hAppContribution: StateFlow<Pair<App24hContributionOverlay, SelectedApp24hAnalyticsSummary>?> = combine(
        appContributionUiBundleFlow,
        appContributionDbBundleFlow,
        liveForeground,
        liveBattery
    ) { uiBundle, dbBundle, fg, bat ->
        val (selectedPkg, metric, devProfile, liveOpen) = uiBundle
        if (selectedPkg.isNullOrBlank()) return@combine null
        val (hourlyAppsWithName, appDaily, devDaily, selectedDates) = dbBundle
        val nowMs = System.currentTimeMillis()
        val todayStr = TimeAndFormatUtils.todayLocalDate(nowMs)
        val curHour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
        TwentyFourHourAnalyticsEngine.buildApp24hContributionAndSummary(
            selectedPackageName = selectedPkg,
            metric = metric,
            deviceProfile = devProfile,
            allHourlyAppMetricsWithName = hourlyAppsWithName,
            allAppDailyRecords = appDaily,
            allDailyDeviceRecords = devDaily,
            todayDate = todayStr,
            currentLocalHour = curHour,
            todayLiveOpenHourlyMs = liveOpen,
            liveActivePkg = fg.packageName,
            liveActiveAppName = fg.appName,
            liveActiveElapsedMs = fg.activeSessionElapsedMs,
            liveIsCharging = bat.isCharging,
            liveActiveMah = fg.activeSessionMah,
            liveActiveEnergyJ = fg.activeSessionEnergyJ,
            appLabelResolver = ::getAppLabel,
            includedDates = selectedDates
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    // Hierarchical drill-down Flows (lazy-loaded per level)
    val yearlySummaries: StateFlow<List<YearSummaryRow>> = _refreshTick
        .flatMapLatest { db.usageDao().observeYearlySummaries() }
        .gateDbByAutoRefresh(emptyList())

    fun observeMonthlySummaries(year: Int): Flow<List<MonthSummaryRow>> =
        _refreshTick.flatMapLatest { db.usageDao().observeMonthlySummaries(year) }

    fun observeDailySummariesForMonth(year: Int, month: Int): Flow<List<DailyAggregateEntity>> =
        _refreshTick.flatMapLatest { db.usageDao().observeDailySummariesForMonth(year, month) }

    fun observeHourlyForDay(localDate: String): Flow<List<HourlyDeviceAggregateEntity>> =
        _refreshTick.flatMapLatest { container.effectiveUsageRepository.observeHourlyDeviceAggregatesForDate(localDate) }

    // Battery Sessions & Health
    val recentBatterySessions: StateFlow<List<BatterySessionEntity>> = _refreshTick
        .flatMapLatest { db.batteryDao().observeRecentSessions() }
        .gateDbByAutoRefresh(emptyList())

    val batteryHealthOverview: StateFlow<BatteryHealthOverview> = combine(
        db.batteryDao().observeLatestHealthRecords(SessionTypes.CHARGING, 100),
        db.batteryDao().observeLatestHealthRecords(SessionTypes.DISCHARGING, 100),
        db.batteryDao().observeAllHealthRecords(),
        settings,
        _refreshTick
    ) { chg100, dcg100, allRecs, s, _ ->
        val cutoff60d = System.currentTimeMillis() - (60L * 24L * 3600L * 1000L)
        val recent60 = allRecs.filter { it.timestamp >= cutoff60d && !it.isOutlier }
        BatteryHealthOverview(
            designCapacityMah = s.designCapacityMah,
            charging100 = BatteryMathEngine.summarizeCapacityEstimate(chg100, s.designCapacityMah, "Latest 100 Charging"),
            discharging100 = BatteryMathEngine.summarizeCapacityEstimate(dcg100, s.designCapacityMah, "Latest 100 Discharging"),
            combined100 = BatteryMathEngine.summarizeCapacityEstimate(chg100 + dcg100, s.designCapacityMah, "Combined Latest 100"),
            recent60Day = BatteryMathEngine.summarizeCapacityEstimate(recent60, s.designCapacityMah, "Rolling 60 Days")
        )
    }.gateDbByAutoRefresh(
        BatteryHealthOverview(
            5000.0,
            BatteryMathEngine.summarizeCapacityEstimate(emptyList(), 5000.0, "Latest 100 Charging"),
            BatteryMathEngine.summarizeCapacityEstimate(emptyList(), 5000.0, "Latest 100 Discharging"),
            BatteryMathEngine.summarizeCapacityEstimate(emptyList(), 5000.0, "Combined Latest 100"),
            BatteryMathEngine.summarizeCapacityEstimate(emptyList(), 5000.0, "Rolling 60 Days")
        )
    )

    val chargingDegradationPrediction: StateFlow<BatteryDegradationPrediction> = combine(
        db.batteryDao().observeAllHealthRecords(),
        settings,
        _refreshTick
    ) { allRecs, s, _ ->
        BatteryMathEngine.computeChargingDegradationPrediction(
            records = allRecs,
            designCapacityMah = s.designCapacityMah
        )
    }.gateDbByAutoRefresh(BatteryDegradationPrediction())

    val overallHealthHistoryPoints: StateFlow<List<DegradationHistoryPoint>> = combine(
        db.batteryDao().observeAllHealthRecords(),
        settings,
        _refreshTick
    ) { allRecs, s, _ ->
        val designMah = s.designCapacityMah
        if (designMah <= 0.0) {
            emptyList()
        } else {
            allRecs
                .asSequence()
                .filter { !it.isOutlier && it.estimatedCapacityMah > 0.0 }
                .sortedBy { it.timestamp }
                .map { rec ->
                    DegradationHistoryPoint(
                        timestampMs = rec.timestamp,
                        capacityMah = rec.estimatedCapacityMah,
                        healthPct = ((rec.estimatedCapacityMah / designMah) * 100.0).coerceIn(0.0, 120.0)
                    )
                }
                .toList()
        }
    }.gateDbByAutoRefresh(emptyList())

    // Recorded + Live merged Charge & Discharge Screen-On vs Screen-Off summary
    val aggregateChargeDischargeSummary: StateFlow<AggregateChargeDischargeSummary> = combine(
        recentBatterySessions,
        liveBattery,
        batteryHealthOverview,
        settings
    ) { sessions, bat, healthOverview, s ->
        val merged = sessions.map { sess ->
            if (!sess.isFinalized && sess.id == bat.activeSessionId) {
                sess.copy(
                    finalPct = if (bat.levelPct >= 0) bat.levelPct else sess.finalPct,
                    durationMs = maxOf(sess.durationMs, bat.activeSessionDurationMs),
                    activeDurationMs = maxOf(sess.activeDurationMs, (maxOf(sess.durationMs, bat.activeSessionDurationMs) - sess.plateauExcludedMs).coerceAtLeast(0L)),
                    screenOnMs = maxOf(sess.screenOnMs, bat.activeSessionScreenOnMs),
                    screenOffMs = maxOf(sess.screenOffMs, bat.activeSessionScreenOffMs),
                    deltaMah = bat.activeSessionDeltaMah ?: sess.deltaMah,
                    totalEnergyJ = bat.activeSessionEnergyJ ?: sess.totalEnergyJ,
                    screenOnMah = bat.activeSessionScreenOnMah ?: sess.screenOnMah,
                    screenOffMah = bat.activeSessionScreenOffMah ?: sess.screenOffMah,
                    screenOnEnergyJ = bat.activeSessionScreenOnEnergyJ.takeIf { it > 0.0 } ?: sess.screenOnEnergyJ,
                    screenOffEnergyJ = bat.activeSessionScreenOffEnergyJ.takeIf { it > 0.0 } ?: sess.screenOffEnergyJ,
                    avgPowerW = bat.activeSessionAvgPowerW ?: sess.avgPowerW,
                    maxPowerW = bat.activeSessionPeakPowerW ?: sess.maxPowerW,
                    screenOnAvgPowerW = bat.activeSessionScreenOnAvgPowerW ?: sess.screenOnAvgPowerW,
                    screenOffAvgPowerW = bat.activeSessionScreenOffAvgPowerW ?: sess.screenOffAvgPowerW
                )
            } else sess
        }
        BatteryMathEngine.computeAggregateChargeDischargeSummary(
            sessions = merged,
            designCapacityMah = s.designCapacityMah,
            estimatedCapacityMah = healthOverview.combined100.estimatedCapacityMah
        )
    }.stateIn(viewModelScope, SharingStarted.Lazily, AggregateChargeDischargeSummary())

    fun computeSessionSplit(session: BatterySessionEntity): SessionScreenSplitSummary {
        return BatteryMathEngine.computeSessionScreenSplit(
            session = session,
            designCapacityMah = settings.value.designCapacityMah,
            estimatedCapacityMah = batteryHealthOverview.value.combined100.estimatedCapacityMah
        )
    }

    // Improve 1: Statistical Remaining Screen-On Time & Screen-On Time at 100% Charge
    val statisticalScreenOnEstimate: StateFlow<StatisticalScreenOnEstimate> = combine(
        recentBatterySessions,
        bus.todayCounters,
        liveBattery,
        batteryHealthOverview,
        settings
    ) { sessions, todayCounters, bat, healthOverview, s ->
        val histScreenOnPowers = sessions
            .filter {
                it.sessionType == SessionTypes.DISCHARGING &&
                    it.isFinalized &&
                    it.screenOnMs >= 300_000L &&
                    it.screenOnAvgPowerW != null &&
                    it.screenOnAvgPowerW > 0.15
            }
            .take(40)
            .mapNotNull { it.screenOnAvgPowerW }

        BatteryMathEngine.computeStatisticalScreenOnEstimates(
            historicalSessionScreenOnPowerW = histScreenOnPowers,
            todayScreenOnPowerW = todayCounters.avgTotalPowerTodayScreenOnW ?: todayCounters.allAppAvgPowerW,
            todayScreenOnCoveredMs = todayCounters.screenOnCoveredMs,
            remainingMah = bat.remainingChargeMah,
            batteryPct = bat.levelPct.takeIf { it in 1..100 },
            estimatedFullCapacityMah = healthOverview.combined100.estimatedCapacityMah,
            designCapacityMah = s.designCapacityMah,
            currentVoltageV = bat.voltageV
        )
    }.stateIn(viewModelScope, SharingStarted.Lazily, StatisticalScreenOnEstimate())

    // USB & External Power (independent!)
    val usbDevices: StateFlow<List<UsbDeviceEntity>> = _refreshTick
        .flatMapLatest { db.usbAndPowerDao().observeAllUsbDevices() }
        .gateDbByAutoRefresh(emptyList())

    val usbConnectionEvents: StateFlow<List<UsbConnectionEventEntity>> = _refreshTick
        .flatMapLatest { db.usbAndPowerDao().observeAllUsbConnectionEvents() }
        .gateDbByAutoRefresh(emptyList())

    val externalPowerEvents: StateFlow<List<ExternalPowerEventEntity>> = _refreshTick
        .flatMapLatest { db.usbAndPowerDao().observeExternalPowerEvents() }
        .gateDbByAutoRefresh(emptyList())

    val monitoringEvents: StateFlow<List<MonitoringEventEntity>> = _refreshTick
        .flatMapLatest { db.monitoringEventDao().observeRecentEvents() }
        .gateDbByAutoRefresh(emptyList())

    // Intelligent Insights
    val insights: StateFlow<List<DeviceInsight>> = combine(
        todayAggregate,
        last30DaysAggregates,
        selectedDateHourlyDevice,
        todayTopApps,
        batteryHealthOverview,
        settings
    ) { arr ->
        val today = arr[0] as DailyAggregateEntity?
        @Suppress("UNCHECKED_CAST")
        val recent = arr[1] as List<DailyAggregateEntity>
        @Suppress("UNCHECKED_CAST")
        val hours = arr[2] as List<HourlyDeviceAggregateEntity>
        @Suppress("UNCHECKED_CAST")
        val apps = arr[3] as List<AppUsageSummaryRow>
        val health = arr[4] as BatteryHealthOverview
        val s = arr[5] as SupremeSettings

        val monthMobile = recent.mapNotNull { r ->
            if (r.mobileRxBytes == null && r.mobileTxBytes == null) null
            else (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
        }.takeIf { it.isNotEmpty() }?.sum()

        InsightsEngine.generateInsights(
            today = today,
            recentDays = recent,
            todayHours = hours,
            topApps = apps,
            monthlyMobileAllowanceGb = s.monthlyDataAllowanceGb,
            monthlyMobileUsedBytes = monthMobile,
            batteryHealthPct = health.combined100.healthPercent
        )
    }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // Storage stats & UI messages
    private val _storageStats = MutableStateFlow<StorageStatsSnapshot?>(null)
    val storageStats: StateFlow<StorageStatsSnapshot?> = _storageStats.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _pendingRestoreInspection = MutableStateFlow<Pair<Uri, BackupInspectionResult>?>(null)
    val pendingRestoreInspection: StateFlow<Pair<Uri, BackupInspectionResult>?> = _pendingRestoreInspection.asStateFlow()

    private val _lastRestoreReport = MutableStateFlow<RestoreMergeReport?>(null)
    val lastRestoreReport: StateFlow<RestoreMergeReport?> = _lastRestoreReport.asStateFlow()

    // Advanced Network Monitoring: Live Speed, Signal, Session Lifecycle, Adaptive Grouping & History
    val liveSpeedSnapshot: StateFlow<RollingSpeedSnapshot> = container.advancedNetworkMonitor.speedSnapshot
    val liveSignalSnapshot: StateFlow<LiveSignalSnapshot> = container.advancedNetworkMonitor.signalSnapshot
    val monitoringLiveState: StateFlow<MonitoringLiveStateSnapshot> = container.advancedNetworkMonitor.liveStateSnapshot

    /**
     * Single shared precomputed live metering presentation model reused by overview tiles,
     * live speed graph, interval bar chart, and telemetry cards (eliminates duplicate per-chart math).
     */
    val liveMeterPresentation: StateFlow<com.example.domain.LiveMeterPresentationState> = combine(
        liveSpeedSnapshot,
        settings.map { SpeedDisplayUnit.fromKey(it.advancedNetworkSpeedUnit) }.distinctUntilChanged()
    ) { speed, unit ->
        com.example.domain.LiveMeterPresentationState.fromSnapshot(speed, unit)
    }.flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            com.example.domain.LiveMeterPresentationState()
        )

    val networkViewFilter: StateFlow<NetworkViewFilter> = settings
        .map { NetworkViewFilter.fromKey(it.networkViewFilter) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, NetworkViewFilter.COMBINED)

    val networkIntervalDisplayMode: StateFlow<IntervalDisplayMode> = settings
        .map { IntervalDisplayMode.fromKey(it.networkIntervalDisplayMode) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, IntervalDisplayMode.SMART_GROUPING)

    val networkGroupingThresholdBps: StateFlow<Long> = settings
        .map { it.networkGroupingThresholdBps }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, AdaptiveNetworkGroupingEngine.DEFAULT_THRESHOLD_BPS)

    val networkListSortOrder: StateFlow<NetworkSortOrder> = settings
        .map { NetworkSortOrder.fromKey(it.networkListSortOrder) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, NetworkSortOrder.DESCENDING)

    private val _cumulativeVolumeRange = MutableStateFlow(CumulativeVolumeRange.CURRENT_SESSION)
    val cumulativeVolumeRange: StateFlow<CumulativeVolumeRange> = _cumulativeVolumeRange.asStateFlow()

    private val _cumulativeVolumeMetric = MutableStateFlow(CumulativeVolumeMetric.DOWNLOAD)
    val cumulativeVolumeMetric: StateFlow<CumulativeVolumeMetric> = _cumulativeVolumeMetric.asStateFlow()

    fun setCumulativeVolumeRange(range: CumulativeVolumeRange) {
        _cumulativeVolumeRange.value = range
    }

    fun setCumulativeVolumeMetric(metric: CumulativeVolumeMetric) {
        _cumulativeVolumeMetric.value = metric
    }

    private val recent24hNetworkSamplesFlow: Flow<List<NetworkSamplePoint>> = combine(
        _cumulativeVolumeRange,
        _refreshTick
    ) { range, _ -> range != CumulativeVolumeRange.CURRENT_SESSION }
        .distinctUntilChanged()
        .flatMapLatest { needsHistory ->
            if (!needsHistory) {
                flowOf(emptyList())
            } else {
                container.networkSessionRepository.observeSamplesSince(
                    System.currentTimeMillis() - 86_405_000L
                )
            }
        }
        .flowOn(Dispatchers.IO)

    val cumulativeVolumeSnapshot: StateFlow<CumulativeVolumeSnapshot> = combine(
        liveSpeedSnapshot,
        monitoringLiveState,
        _cumulativeVolumeRange,
        _cumulativeVolumeMetric,
        combine(networkViewFilter, recent24hNetworkSamplesFlow) { f, hist -> f to hist }
    ) { speedSnap, liveState, range, metric, (viewFilter, historicalSamples) ->
        if (!speedSnap.enabled && historicalSamples.isEmpty() && liveState.sessionId == null) {
            CumulativeVolumeSnapshot(range = range, metric = metric, viewFilter = viewFilter)
        } else {
            val nowMs = maxOf(
                speedSnap.lastSampleEpochMs,
                liveState.sessionStartTimeMs,
                System.currentTimeMillis()
            )
            AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
                liveIntervals = container.advancedNetworkMonitor.getCumulativeIntervalsSnapshot(),
                historicalDbSamples = historicalSamples,
                liveSessionId = liveState.sessionId,
                liveSessionStartMs = liveState.sessionStartTimeMs.takeIf { it > 0L } ?: speedSnap.sessionStartMs,
                range = range,
                metric = metric,
                viewFilter = viewFilter,
                nowMs = nowMs
            )
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CumulativeVolumeSnapshot())

    val liveGroupingResult: StateFlow<GroupingResult> = combine(
        liveSpeedSnapshot,
        monitoringLiveState,
        networkViewFilter,
        networkIntervalDisplayMode,
        networkGroupingThresholdBps
    ) { snap, liveState, viewFilter, displayMode, thresholdBps ->
        if (!snap.enabled || snap.intervalHistory.isEmpty()) {
            GroupingResult()
        } else {
            val sessionId = liveState.sessionId ?: "live"
            val chronological = snap.intervalHistory
                .map { rec ->
                    NetworkSamplePoint(
                        id = rec.intervalIndex.toLong(),
                        sessionId = sessionId,
                        timestampMs = rec.endMs,
                        intervalStartMs = rec.startMs,
                        intervalEndMs = rec.endMs,
                        actualDurationMs = rec.elapsedDurationMs,
                        configuredIntervalSec = snap.intervalSec,
                        downloadedBytes = rec.downloadedBytes,
                        uploadedBytes = rec.uploadedBytes,
                        wifiRxBytes = rec.wifiRxBytes,
                        wifiTxBytes = rec.wifiTxBytes,
                        mobileRxBytes = rec.mobileRxBytes,
                        mobileTxBytes = rec.mobileTxBytes,
                        transportType = rec.transportType,
                        integrityStatus = rec.integrityStatus,
                        isInitialBucket = rec.isInitialBucket,
                        bucketLabel = rec.bucketLabel
                    )
                }
            val projected = AdaptiveNetworkGroupingEngine.projectSamples(
                samples = chronological,
                viewFilter = viewFilter,
                thresholdBps = thresholdBps
            )
            AdaptiveNetworkGroupingEngine.groupIntervals(
                projectedSamples = projected,
                displayMode = displayMode
            )
        }
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GroupingResult())

    data class LiveGroupingUiState(
        val groupingResult: GroupingResult = GroupingResult(),
        val orderedEntries: List<GroupedIntervalEntry> = emptyList(),
        val maxEntryCombinedBytes: Long = 1L
    )

    val liveGroupingUiState: StateFlow<LiveGroupingUiState> = combine(
        liveGroupingResult,
        networkListSortOrder
    ) { result, sortOrder ->
        val maxCombined = result.entries.maxOfOrNull { entry ->
            when (entry) {
                is GroupedIntervalEntry.Single -> entry.sample.combinedBytes
                is GroupedIntervalEntry.LowTrafficGroup -> entry.combinedBytes
            }
        }?.coerceAtLeast(1L) ?: 1L
        val ordered = if (sortOrder == NetworkSortOrder.DESCENDING) {
            result.entries.asReversed()
        } else {
            result.entries
        }
        LiveGroupingUiState(
            groupingResult = result,
            orderedEntries = ordered,
            maxEntryCombinedBytes = maxCombined
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LiveGroupingUiState())

    private val _historyTimeFilter = MutableStateFlow(MonitoringHistoryTimeFilter.LAST_7_DAYS)
    val historyTimeFilter: StateFlow<MonitoringHistoryTimeFilter> = _historyTimeFilter.asStateFlow()

    private val _historyCustomStartMs = MutableStateFlow(
        System.currentTimeMillis() - NetworkSessionLifecycleEngine.RETENTION_WINDOW_MS
    )
    val historyCustomStartMs: StateFlow<Long> = _historyCustomStartMs.asStateFlow()

    private val _historyCustomEndMs = MutableStateFlow(System.currentTimeMillis())
    val historyCustomEndMs: StateFlow<Long> = _historyCustomEndMs.asStateFlow()

    val historySessionOverviews: StateFlow<List<MonitoringSessionOverview>> = combine(
        networkViewFilter,
        _historyTimeFilter,
        _historyCustomStartMs,
        _historyCustomEndMs,
        combine(networkGroupingThresholdBps, _refreshTick, settings) { t, r, s -> Triple(t, r, s.liveNetworkRetentionDays) }
    ) { filter, timeFilter, customStart, customEnd, (thresholdBps, _, retentionDays) ->
        val (wStart, wEnd) = NetworkSessionLifecycleEngine.resolveHistoryTimeWindow(
            filter = timeFilter,
            customStartMs = customStart,
            customEndMs = customEnd,
            retentionDays = retentionDays
        )
        QuadHistoryQuery(filter, wStart, wEnd, thresholdBps)
    }.flatMapLatest { q ->
        container.networkSessionRepository.observeHistorySessionOverviews(
            viewFilter = q.filter,
            windowStartMs = q.windowStartMs,
            windowEndMs = q.windowEndMs,
            thresholdBps = q.thresholdBps
        )
    }.combine(networkListSortOrder) { list, sortOrder ->
        when (sortOrder) {
            NetworkSortOrder.DESCENDING -> list.sortedByDescending { it.startTimeMs }
            NetworkSortOrder.ASCENDING -> list.sortedBy { it.startTimeMs }
        }
    }.flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _historySampleInterval = MutableStateFlow(HistorySampleIntervalOption.ONE_MINUTE)
    val historySampleInterval: StateFlow<HistorySampleIntervalOption> = _historySampleInterval.asStateFlow()

    fun selectHistorySampleInterval(opt: HistorySampleIntervalOption) {
        _historySampleInterval.value = opt
    }

    fun observeNetworkSessionDetail(sessionId: String): Flow<NetworkSessionAnalyticsSummary?> {
        return combine(
            networkViewFilter,
            networkIntervalDisplayMode,
            networkGroupingThresholdBps,
            _historySampleInterval
        ) { filter, displayMode, thresholdBps, historyInterval ->
            QuadSessionDetailQuery(filter, displayMode, thresholdBps, historyInterval)
        }.flatMapLatest { q ->
            container.networkSessionRepository.observeSessionDetails(
                sessionId = sessionId,
                viewFilter = q.filter,
                displayMode = q.displayMode,
                thresholdBps = q.thresholdBps,
                historyInterval = q.historyInterval
            )
        }.flowOn(Dispatchers.IO)
    }

    fun observeNetworkSessionAppUsage(
        sessionId: String,
        viewFilter: NetworkViewFilter
    ): Flow<List<IntervalAppUsageSummary>> =
        container.networkSessionRepository.observeSessionAppUsage(sessionId, viewFilter)

    suspend fun loadTopAppsForIntervalPopup(
        sessionId: String?,
        startMs: Long,
        endMs: Long,
        viewFilter: NetworkViewFilter
    ): List<IntervalAppUsageSummary> = withContext(Dispatchers.IO) {
        val sid = sessionId?.takeIf { it.isNotBlank() && it != "live" }
            ?: monitoringLiveState.value.sessionId
        if (sid != null) {
            val saved = container.networkSessionRepository.getTopAppsForIntervalWindow(
                sessionId = sid,
                windowStartMs = startMs,
                windowEndMs = endMs,
                viewFilter = viewFilter,
                limit = 5
            )
            if (saved.isNotEmpty()) {
                return@withContext saved
            }
            if (monitoringLiveState.value.sessionId == sid) {
                return@withContext container.advancedNetworkMonitor.getLiveOpenMinuteTopApps(
                    viewFilter = viewFilter,
                    limit = 5
                )
            }
        }
        emptyList()
    }

    private data class QuadSessionDetailQuery(
        val filter: NetworkViewFilter,
        val displayMode: IntervalDisplayMode,
        val thresholdBps: Long,
        val historyInterval: HistorySampleIntervalOption
    )

    private data class QuadHistoryQuery(
        val filter: NetworkViewFilter,
        val windowStartMs: Long,
        val windowEndMs: Long,
        val thresholdBps: Long
    )

    // Live-Session-Only App-Wise Network Usage Analytics state (strictly active ONLY while Advanced Network Monitoring is ON)
    private val _liveAppNetSessionStartMs = MutableStateFlow(0L)
    val liveAppNetSessionStartMs: StateFlow<Long> = _liveAppNetSessionStartMs.asStateFlow()

    private val _appNetTransportFilter = MutableStateFlow(AppNetworkTransportFilter.ALL)
    val appNetTransportFilter: StateFlow<AppNetworkTransportFilter> = _appNetTransportFilter.asStateFlow()

    private val _appNetSortBy = MutableStateFlow(AppNetworkSortBy.TOTAL)
    val appNetSortBy: StateFlow<AppNetworkSortBy> = _appNetSortBy.asStateFlow()

    private val _appNetIncludeSystem = MutableStateFlow(true)
    val appNetIncludeSystem: StateFlow<Boolean> = _appNetIncludeSystem.asStateFlow()

    private val _appNetSearchQuery = MutableStateFlow("")
    val appNetSearchQuery: StateFlow<String> = _appNetSearchQuery.asStateFlow()

    private val _appNetStatsAvailable = MutableStateFlow(true)
    val appNetStatsAvailable: StateFlow<Boolean> = _appNetStatsAvailable.asStateFlow()

    private val _appNetLoading = MutableStateFlow(false)
    val appNetLoading: StateFlow<Boolean> = _appNetLoading.asStateFlow()

    private val _rawAppNetUsage = MutableStateFlow<List<RawUidNetworkUsage>>(emptyList())
    private val liveAppNetMutex = Mutex()
    private var liveAppNetBaseline: Map<Int, UidNetworkBaseline>? = null
    private var liveAppNetAnchorMs: Long = 0L
    private var liveAppNetPollingJob: Job? = null

    val appNetworkBundle: StateFlow<AppNetworkAnalyticsBundle> = combine(
        _rawAppNetUsage,
        _appNetTransportFilter,
        _appNetSortBy,
        _appNetIncludeSystem,
        _appNetSearchQuery
    ) { raw, transport, sortBy, includeSystem, query ->
        AdvancedNetworkEngine.buildAppNetworkAnalytics(
            rawRecords = raw,
            transportFilter = transport,
            sortBy = sortBy,
            includeSystemApps = includeSystem,
            searchQuery = query
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, AppNetworkAnalyticsBundle())

    private val _selectedAppNetworkUid = MutableStateFlow<Int?>(null)
    val selectedAppNetworkUid: StateFlow<Int?> = _selectedAppNetworkUid.asStateFlow()

    // Custom Resource-Based App Ranking System (strictly gated when disabled -> zero DB/CPU work)
    private val _rankingPeriod = MutableStateFlow(RankingPeriod.TODAY)
    val rankingPeriod: StateFlow<RankingPeriod> = _rankingPeriod.asStateFlow()

    private val _rankingIncludeSystem = MutableStateFlow(true)
    val rankingIncludeSystem: StateFlow<Boolean> = _rankingIncludeSystem.asStateFlow()

    private val _rankingSearchQuery = MutableStateFlow("")
    val rankingSearchQuery: StateFlow<String> = _rankingSearchQuery.asStateFlow()

    private fun observeRankingDbSummary(
        period: RankingPeriod,
        installEpochMs: Long
    ): Flow<List<AppUsageSummaryRow>> {
        val now = System.currentTimeMillis()
        return when (period) {
            RankingPeriod.LAST_24_HOURS -> {
                val startHour = TimeAndFormatUtils.startOfLocalHour(now - 24L * 3_600_000L)
                container.effectiveUsageRepository.observeAppUsageSummaryByEpochRange(startHour, now)
            }
            RankingPeriod.ALL_TIME -> container.effectiveUsageRepository.observeAllTimeAppUsageSummary()
            else -> {
                val range = ResourceRankingEngine.resolvePeriodDateRange(
                    period = period,
                    installEpochMs = installEpochMs,
                    nowMs = now
                ) ?: TimeAndFormatUtils.resolveDateRange(DateRangePreset.TODAY, installEpochMs = installEpochMs, nowMs = now)
                container.effectiveUsageRepository.observeAppUsageSummaryInRange(range.startDate, range.endDate)
            }
        }
    }

    private fun mergeRowsWithLiveForeground(
        rows: List<AppUsageSummaryRow>,
        fg: LiveForegroundSnapshot,
        includeLiveSession: Boolean
    ): List<AppResourceMeasurement> {
        val activePkg = if (includeLiveSession && fg.activeSessionElapsedMs > 0L) fg.packageName else null
        val byPkg = LinkedHashMap<String, AppResourceMeasurement>(rows.size + 1)

        rows.forEach { r ->
            val mobileTotal: Long? = if (r.mobileRxBytes == null && r.mobileTxBytes == null) null
            else (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
            val wifiTotal: Long? = if (r.wifiRxBytes == null && r.wifiTxBytes == null) null
            else (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L)

            val isLivePkg = activePkg != null && r.packageName == activePkg
            val screenMs = r.totalForegroundMs + if (isLivePkg) fg.activeSessionElapsedMs else 0L
            val energyJ: Double? = when {
                isLivePkg && (r.attributedEnergyJ != null || fg.activeSessionEnergyJ > 0.0) ->
                    (r.attributedEnergyJ ?: 0.0) + fg.activeSessionEnergyJ
                else -> r.attributedEnergyJ
            }

            byPkg[r.packageName] = AppResourceMeasurement(
                packageName = r.packageName,
                appName = r.appName?.takeIf { it.isNotBlank() } ?: getAppLabel(r.packageName),
                isSystemApp = r.isSystemApp ?: false,
                screenOnMs = screenMs,
                energyJoules = energyJ,
                mobileBytes = mobileTotal,
                wifiBytes = wifiTotal
            )
        }

        if (activePkg != null && !byPkg.containsKey(activePkg)) {
            byPkg[activePkg] = AppResourceMeasurement(
                packageName = activePkg,
                appName = fg.appName?.takeIf { it.isNotBlank() } ?: getAppLabel(activePkg),
                isSystemApp = false,
                screenOnMs = fg.activeSessionElapsedMs,
                energyJoules = fg.activeSessionEnergyJ.takeIf { it > 0.0 },
                mobileBytes = null,
                wifiBytes = null
            )
        }

        return byPkg.values.toList()
    }

    val resourceRankingState: StateFlow<ResourceRankingUiState> = settings
        .map { it.resourceRankingEnabled }
        .distinctUntilChanged()
        .flatMapLatest { enabled ->
            if (!enabled) {
                // Master switch OFF: zero DB observers, zero calculations, zero leaderboard/achievement work.
                flowOf(ResourceRankingUiState.Disabled)
            } else {
                combine(_rankingPeriod, settings.map { it.installEpochMs }.distinctUntilChanged(), _refreshTick) { period, installMs, _ ->
                    period to installMs
                }.flatMapLatest { (period, installMs) ->
                    val now = System.currentTimeMillis()
                    val todayStr = TimeAndFormatUtils.todayLocalDate(now)
                    val yesterdayRange = TimeAndFormatUtils.resolveDateRange(DateRangePreset.YESTERDAY, installEpochMs = installMs, nowMs = now)
                    val weekRange = TimeAndFormatUtils.resolveDateRange(DateRangePreset.LAST_7_DAYS, installEpochMs = installMs, nowMs = now)

                    val periodFlow = observeRankingDbSummary(period, installMs)
                    val todayFlow = if (period == RankingPeriod.TODAY) periodFlow else container.effectiveUsageRepository.observeAppUsageSummaryInRange(todayStr, todayStr)
                    val yesterdayFlow = container.effectiveUsageRepository.observeAppUsageSummaryInRange(yesterdayRange.startDate, yesterdayRange.endDate)
                    val weeklyFlow = if (period == RankingPeriod.LAST_7_DAYS) periodFlow else container.effectiveUsageRepository.observeAppUsageSummaryInRange(weekRange.startDate, weekRange.endDate)
                    val allTimeFlow = if (period == RankingPeriod.ALL_TIME) periodFlow else container.effectiveUsageRepository.observeAllTimeAppUsageSummary()

                    val dbSnapshotsFlow = combine(
                        periodFlow,
                        todayFlow,
                        yesterdayFlow,
                        weeklyFlow,
                        allTimeFlow
                    ) { pRows, tRows, yRows, wRows, aRows ->
                        RankingDbBundle(pRows, tRows, yRows, wRows, aRows)
                    }

                    combine(
                        dbSnapshotsFlow,
                        settings,
                        _rankingIncludeSystem,
                        _rankingSearchQuery,
                        liveForeground
                    ) { bundle, s, includeSys, query, fg ->
                        val coeff = ResourceScoringCoefficients(
                            a = s.rankingWeightScreenTimeA,
                            b = s.rankingWeightEnergyB,
                            c = s.rankingWeightMobileDataC,
                            d = s.rankingWeightWifiDataD,
                            e = s.rankingMultiplierE
                        ).normalized()

                        val periodMeas = mergeRowsWithLiveForeground(bundle.periodRows, fg, includeLiveSession = true)
                        val todayMeas = mergeRowsWithLiveForeground(bundle.todayRows, fg, includeLiveSession = true)
                        val yesterdayMeas = mergeRowsWithLiveForeground(bundle.yesterdayRows, fg, includeLiveSession = false)
                        val weeklyMeas = mergeRowsWithLiveForeground(bundle.weeklyRows, fg, includeLiveSession = true)
                        val allTimeMeas = mergeRowsWithLiveForeground(bundle.allTimeRows, fg, includeLiveSession = true)

                        val filteredRanked = ResourceRankingEngine.rankMeasurements(
                            measurements = periodMeas,
                            coefficients = coeff,
                            includeSystemApps = includeSys,
                            searchQuery = query
                        )
                        val allPeriodForChampions = if (includeSys && query.isBlank()) {
                            filteredRanked
                        } else {
                            ResourceRankingEngine.rankMeasurements(
                                measurements = periodMeas,
                                coefficients = coeff,
                                includeSystemApps = includeSys,
                                searchQuery = ""
                            )
                        }
                        val todayRanked = ResourceRankingEngine.rankMeasurements(todayMeas, coeff, includeSystemApps = true)
                        val yesterdayRanked = ResourceRankingEngine.rankMeasurements(yesterdayMeas, coeff, includeSystemApps = true)
                        val weeklyRanked = ResourceRankingEngine.rankMeasurements(weeklyMeas, coeff, includeSystemApps = true)
                        val allTimeRanked = ResourceRankingEngine.rankMeasurements(allTimeMeas, coeff, includeSystemApps = true)

                        val profiles = ResourceRankingEngine.parseAllProfiles(s.rankingProfilesJson, coeff)
                        val champions = ResourceRankingEngine.computeChampions(allPeriodForChampions)
                        val achievements = ResourceRankingEngine.computeAchievements(
                            todayEntries = todayRanked,
                            yesterdayEntries = yesterdayRanked,
                            weeklyEntries = weeklyRanked,
                            allTimeEntries = allTimeRanked
                        )

                        ResourceRankingUiState.Enabled(
                            period = period,
                            coefficients = coeff,
                            activeProfileId = s.rankingActiveProfileId,
                            profiles = profiles,
                            rankedApps = filteredRanked,
                            champions = champions,
                            achievements = achievements,
                            totalEvaluatedApps = periodMeas.size,
                            includeSystemApps = includeSys,
                            searchQuery = query
                        )
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ResourceRankingUiState.Disabled)

    init {
        container.shizukuClient.registerListeners()
        viewModelScope.launch {
            settingsStore.ensureInstallTimestamp()
            SupremeMonitoringService.start(getApplication())
            loadStorageStats()
            refreshPermissionsSnapshot()
            pullLatestBusIntoUi()
        }
        viewModelScope.launch {
            container.shizukuClient.status
                .map { it.connectionState }
                .distinctUntilChanged()
                .collect {
                    refreshPermissionsSnapshot()
                    container.trueBatteryCollector.refreshAuthorizationState()
                }
        }

        // Pipe live telemetry into UI flows whenever Auto UI Refresh is enabled (or on initial read)
        viewModelScope.launch {
            bus.battery.collect { snap ->
                if (settings.value.autoUiRefreshEnabled || _uiBattery.value.lastMeasurementEpochMs == 0L) {
                    _uiBattery.value = snap
                    if (snap.lastMeasurementEpochMs > 0L) {
                        _lastUiRefreshMs.value = System.currentTimeMillis()
                    }
                }
            }
        }
        viewModelScope.launch {
            bus.foreground.collect { snap ->
                if (settings.value.autoUiRefreshEnabled || _uiForeground.value.packageName == null) {
                    _uiForeground.value = snap
                }
            }
        }
        viewModelScope.launch {
            bus.network.collect { snap ->
                if (settings.value.autoUiRefreshEnabled || _uiNetwork.value.lastSyncEpochMs == 0L) {
                    _uiNetwork.value = snap
                }
            }
        }
        viewModelScope.launch {
            bus.health.collect { snap ->
                if (settings.value.autoUiRefreshEnabled || !_uiHealth.value.serviceRunning) {
                    _uiHealth.value = snap
                }
            }
        }
        viewModelScope.launch {
            bus.todayScreenOnMs.collect { ms ->
                if (settings.value.autoUiRefreshEnabled || _uiTodayScreenOnLiveMs.value == 0L) {
                    _uiTodayScreenOnLiveMs.value = ms
                    if (ms > 0L) {
                        _lastUiRefreshMs.value = System.currentTimeMillis()
                    }
                }
            }
        }
        viewModelScope.launch {
            bus.todayAllAppAvgPowerW.collect { avgW ->
                if (settings.value.autoUiRefreshEnabled || _uiTodayAllAppAvgPowerW.value == null) {
                    _uiTodayAllAppAvgPowerW.value = avgW
                }
            }
        }
        viewModelScope.launch {
            bus.liveOpenHourlyScreenOnMs.collect { openHourly ->
                if (settings.value.autoUiRefreshEnabled || _uiLiveOpenHourlyScreenOnMs.value.all { it == 0L }) {
                    _uiLiveOpenHourlyScreenOnMs.value = openHourly
                }
            }
        }
        viewModelScope.launch {
            bus.todayCounters.collect { counters ->
                if (settings.value.autoUiRefreshEnabled || _uiTodayCounters.value.localDate.isEmpty()) {
                    _uiTodayCounters.value = counters
                }
            }
        }
        viewModelScope.launch {
            settings.map { it.autoUiRefreshEnabled }.distinctUntilChanged().collect { enabled ->
                if (enabled) {
                    pullLatestBusIntoUi()
                }
            }
        }
        viewModelScope.launch {
            settings
                .map {
                    NetworkMonitorConfigTuple(
                        wifiEnabled = it.networkMonitorWifiEnabled,
                        mobileEnabled = it.networkMonitorMobileEnabled,
                        floatingOverlayPreview = it.floatingNetInfoEnabled,
                        intervalSec = it.advancedNetworkSpeedIntervalSec,
                        viewFilterKey = it.networkViewFilter
                    )
                }
                .distinctUntilChanged()
                .collect { cfg ->
                    val anyEnabled = cfg.wifiEnabled || cfg.mobileEnabled
                    container.advancedNetworkMonitor.configureTransports(
                        wifiEnabled = cfg.wifiEnabled,
                        mobileEnabled = cfg.mobileEnabled,
                        intervalSec = cfg.intervalSec,
                        floatingOverlayPreview = cfg.floatingOverlayPreview
                    )
                    container.advancedNetworkMonitor.setViewFilter(
                        NetworkViewFilter.fromKey(cfg.viewFilterKey)
                    )
                    if (!anyEnabled) {
                        stopLiveAppNetworkSession()
                    } else if (liveAppNetPollingJob == null || liveAppNetPollingJob?.isActive != true) {
                        startLiveAppNetworkSession()
                    }
                }
        }
        viewModelScope.launch {
            var lastSessionId: String? = null
            container.advancedNetworkMonitor.liveStateSnapshot
                .map { it.sessionId }
                .distinctUntilChanged()
                .collect { nextSessionId ->
                    val anyEnabled = settings.value.networkMonitorWifiEnabled || settings.value.networkMonitorMobileEnabled
                    if (lastSessionId != null && nextSessionId != null && nextSessionId != lastSessionId && anyEnabled) {
                        resetLiveAppNetworkSession()
                    }
                    if (nextSessionId != null) {
                        lastSessionId = nextSessionId
                    } else if (!anyEnabled) {
                        lastSessionId = null
                    }
                }
        }
    }

    private data class NetworkMonitorConfigTuple(
        val wifiEnabled: Boolean,
        val mobileEnabled: Boolean,
        val floatingOverlayPreview: Boolean,
        val intervalSec: Int,
        val viewFilterKey: String
    )

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    private fun pullLatestBusIntoUi() {
        _uiBattery.value = bus.battery.value
        _uiForeground.value = bus.foreground.value
        _uiNetwork.value = bus.network.value
        _uiHealth.value = bus.health.value
        _uiTodayScreenOnLiveMs.value = bus.todayScreenOnMs.value
        _uiTodayAllAppAvgPowerW.value = bus.todayAllAppAvgPowerW.value
        _uiLiveOpenHourlyScreenOnMs.value = bus.liveOpenHourlyScreenOnMs.value
        _uiTodayCounters.value = bus.todayCounters.value
        _lastUiRefreshMs.value = System.currentTimeMillis()
    }

    /**
     * Global floating refresh action: strictly read-only UI refresh.
     * Uses the direct in-process service hook (0ms IPC latency, immune to FGS Intent limits)
     * with a direct hardware fallback so tapping Refresh ALWAYS updates visible data immediately
     * WITHOUT creating monitoring samples or altering stored historical measurements.
     */
    fun manualRefreshVisibleUi(showFeedback: Boolean = true) {
        if (showFeedback && _isRefreshing.value) return
        viewModelScope.launch {
            if (showFeedback) _isRefreshing.value = true
            val startMs = System.currentTimeMillis()

            val handler = bus.readOnlyRefreshHandler
            if (handler != null) {
                runCatching { handler.invoke() }
            } else {
                runCatching { SupremeMonitoringService.start(getApplication()) }
                readOnlyHardwareFallback()
            }

            refreshPermissionsSnapshot()
            if (showFeedback) {
                viewModelScope.launch(Dispatchers.IO) {
                    container.trueBatteryCollector.collectDeltaTick()
                    _refreshTick.value += 1
                }
            }
            loadStorageStats()
            pullLatestBusIntoUi()
            if (settings.value.advancedNetworkMonitoringEnabled || settings.value.floatingNetInfoEnabled) {
                container.advancedNetworkMonitor.refreshSignalNow()
            }
            if (settings.value.advancedNetworkMonitoringEnabled) {
                refreshAppNetworkAnalytics()
            }
            weeklyAnalytics.invalidateCache()
            _refreshTick.value += 1

            if (showFeedback) {
                val elapsed = System.currentTimeMillis() - startMs
                if (elapsed < 420L) delay(420L - elapsed)
                _isRefreshing.value = false
                _statusBanner.value = "Refreshed • ${TimeAndFormatUtils.formatClockTime(System.currentTimeMillis())}"
            }
        }
    }

    /**
     * Called periodically while the app is visible and Auto UI Refresh is enabled.
     * Strictly read-only: keeps hardware battery, network & live counters fresh without
     * inserting extra samples or distorting historical measurements.
     */
    fun runAutoRefreshCycle() {
        if (!settings.value.autoUiRefreshEnabled) return
        viewModelScope.launch {
            val handler = bus.readOnlyRefreshHandler
            if (handler != null) {
                runCatching { handler.invoke() }
            } else {
                runCatching { SupremeMonitoringService.start(getApplication()) }
                readOnlyHardwareFallback()
            }
            refreshPermissionsSnapshot()
            pullLatestBusIntoUi()
        }
    }

    fun onActivityResumed() {
        container.shizukuClient.registerListeners()
        bus.setSupremeOnInForeground(true)
        val ctx = getApplication<Application>()
        if (!bus.health.value.serviceRunning || bus.readOnlyRefreshHandler == null) {
            runCatching { SupremeMonitoringService.start(ctx) }
        }
        val now = System.currentTimeMillis()
        val a11yPkg = bus.accessibilityActiveWindowPkg
        val a11yFreshNonSelf = bus.foreground.value.accessibilityConnected &&
            !a11yPkg.isNullOrBlank() &&
            a11yPkg != ctx.packageName &&
            (now - bus.accessibilityResolvedAtMs) in 0L..10_000L
        if (settings.value.foregroundTrackingEnabled && !a11yFreshNonSelf) {
            bus.emitForegroundAppChange(ctx.packageName, now)
        }
        refreshPermissionsSnapshot()
        if (settings.value.autoUiRefreshEnabled) {
            manualRefreshVisibleUi(showFeedback = false)
        } else {
            _uiHealth.value = bus.health.value
        }
    }

    fun onActivityPaused() {
        bus.setSupremeOnInForeground(false)
    }

    private suspend fun readOnlyHardwareFallback() = withContext(Dispatchers.IO) {
        val ctx = getApplication<Application>()
        val now = System.currentTimeMillis()
        try {
            val batteryIntent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val pct = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else -1
            val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            val statusLabel = when (status) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
                BatteryManager.BATTERY_STATUS_FULL -> "Full"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
                else -> "Unavailable"
            }
            val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            val powerSource = when {
                (plugged and BatteryManager.BATTERY_PLUGGED_AC) != 0 -> PowerSources.AC
                (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0 -> PowerSources.USB
                (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 -> PowerSources.WIRELESS
                plugged != 0 -> PowerSources.OTHER
                else -> PowerSources.BATTERY
            }
            val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
            val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                ?.takeIf { it > -500 && it < 1500 }
            val cycleCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                batteryIntent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 }
            } else null
            val healthInt = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
                ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
            val healthLabel = when (healthInt) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
                BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
                BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
                BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
                else -> "Unknown"
            }
            val technology = batteryIntent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)
                ?.trim()?.takeIf { it.isNotEmpty() }
            val isPresent = batteryIntent?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ?: true

            val rawChargeCounter = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            val chargeCounterUah = if (rawChargeCounter != Long.MIN_VALUE && rawChargeCounter > 0L) rawChargeCounter else null
            val rawEnergyCounterNwh = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
            val remainingEnergyWh = when {
                rawEnergyCounterNwh != Long.MIN_VALUE && rawEnergyCounterNwh > 0L ->
                    rawEnergyCounterNwh / 1_000_000_000.0
                chargeCounterUah != null && voltageMv != null ->
                    (chargeCounterUah / 1000.0) * (voltageMv / 1000.0) / 1000.0
                else -> null
            }
            val systemTimeToFullMs = if (isCharging && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { bm.computeChargeTimeRemaining() }.getOrNull()?.takeIf { it > 0L }
            } else null

            val rawCurrentAvg = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
            val rawCurrentNow = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            val chosenRaw = when {
                rawCurrentAvg != Long.MIN_VALUE && rawCurrentAvg != 0L -> rawCurrentAvg
                rawCurrentNow != Long.MIN_VALUE && rawCurrentNow != 0L -> rawCurrentNow
                else -> null
            }
            val currentMicroAmps = chosenRaw?.let { raw ->
                if (abs(raw) < 12_000L) raw * 1000L else raw
            }
            val powerWatts = BatteryMathEngine.computePowerWatts(voltageMv, currentMicroAmps)

            val prev = bus.battery.value
            bus.updateBattery(
                prev.copy(
                    levelPct = pct,
                    isCharging = isCharging,
                    statusLabel = statusLabel,
                    healthLabel = healthLabel,
                    technology = technology,
                    isPresent = isPresent,
                    remainingChargeMah = chargeCounterUah?.div(1000.0),
                    remainingEnergyWh = remainingEnergyWh,
                    currentChargeUah = chargeCounterUah,
                    currentMa = currentMicroAmps?.div(1000.0),
                    voltageV = voltageMv?.div(1000.0),
                    powerWatts = powerWatts,
                    temperatureC = tempTenths?.div(10.0),
                    cycleCount = cycleCount,
                    powerSource = powerSource,
                    systemTimeToFullMs = systemTimeToFullMs,
                    lastMeasurementEpochMs = now,
                    chargeCounterSupported = chargeCounterUah != null
                )
            )
        } catch (_: Exception) {
        }

        try {
            val (connType, connected, metered) = container.networkAndUsageReader.readCurrentConnectionStatus()
            bus.updateNetwork(
                bus.network.value.copy(
                    connectionType = connType,
                    isConnected = connected,
                    isMetered = metered,
                    lastSyncEpochMs = now
                )
            )
        } catch (_: Exception) {
        }
    }

    fun refreshPermissionsSnapshot() {
        val perms = PermissionChecker.inspectAll(getApplication())
        val updated = bus.health.value.copy(permissions = perms)
        bus.updateHealth(updated)
        container.trueBatteryCollector.refreshAuthorizationState()
        if (settings.value.autoUiRefreshEnabled) {
            _uiHealth.value = updated
        }
        if (settings.value.advancedNetworkMonitoringEnabled) {
            container.advancedNetworkMonitor.refreshSignalNow()
        }
    }

    fun setNetworkMonitorWifiEnabled(enabled: Boolean) {
        updateSettings { s ->
            val mobile = s.networkMonitorMobileEnabled
            s.copy(
                networkMonitorWifiEnabled = enabled,
                advancedNetworkMonitoringEnabled = enabled || mobile,
                keepAdvancedMonitoringOn = enabled && mobile
            )
        }
    }

    fun setNetworkMonitorMobileEnabled(enabled: Boolean) {
        updateSettings { s ->
            val wifi = s.networkMonitorWifiEnabled
            s.copy(
                networkMonitorMobileEnabled = enabled,
                advancedNetworkMonitoringEnabled = wifi || enabled,
                keepAdvancedMonitoringOn = wifi && enabled
            )
        }
    }

    fun setAdvancedNetworkMonitoringEnabled(enabled: Boolean) {
        updateSettings { s ->
            val wifi = if (enabled && !s.networkMonitorWifiEnabled && !s.networkMonitorMobileEnabled) true else enabled && s.networkMonitorWifiEnabled
            val mobile = enabled
            s.copy(
                networkMonitorWifiEnabled = wifi,
                networkMonitorMobileEnabled = mobile,
                advancedNetworkMonitoringEnabled = wifi || mobile,
                keepAdvancedMonitoringOn = wifi && mobile
            )
        }
    }

    fun setKeepAdvancedMonitoringOn(enabled: Boolean) {
        updateSettings { s ->
            val mobile = if (enabled) true else s.networkMonitorMobileEnabled
            s.copy(
                networkMonitorWifiEnabled = enabled,
                networkMonitorMobileEnabled = mobile,
                advancedNetworkMonitoringEnabled = enabled || mobile,
                keepAdvancedMonitoringOn = enabled && mobile
            )
        }
    }

    fun setNetworkViewFilter(filter: NetworkViewFilter) {
        updateSettings { it.copy(networkViewFilter = filter.key) }
    }

    fun setNetworkIntervalDisplayMode(mode: IntervalDisplayMode) {
        updateSettings { it.copy(networkIntervalDisplayMode = mode.key) }
    }

    fun setNetworkGroupingThresholdBps(bps: Long) {
        val clamped = bps.coerceIn(
            AdaptiveNetworkGroupingEngine.MIN_THRESHOLD_BPS,
            AdaptiveNetworkGroupingEngine.MAX_THRESHOLD_BPS
        )
        updateSettings { it.copy(networkGroupingThresholdBps = clamped) }
    }

    fun setNetworkListSortOrder(order: NetworkSortOrder) {
        updateSettings { it.copy(networkListSortOrder = order.key) }
    }

    fun setHistoryTimeFilter(filter: MonitoringHistoryTimeFilter) {
        _historyTimeFilter.value = filter
    }

    fun applyCustomHistoryWindow(startMs: Long, endMs: Long) {
        val now = System.currentTimeMillis()
        val cutoff = NetworkSessionLifecycleEngine.retentionCutoffMs(now, settings.value.liveNetworkRetentionDays)
        val safeStart = startMs.coerceIn(cutoff, now)
        val safeEnd = endMs.coerceIn(safeStart, now)
        _historyCustomStartMs.value = safeStart
        _historyCustomEndMs.value = safeEnd
        _historyTimeFilter.value = MonitoringHistoryTimeFilter.CUSTOM
    }

    fun setLiveNetworkRetentionDays(days: Int) {
        val clamped = NetworkSessionLifecycleEngine.clampRetentionDays(days)
        container.advancedNetworkMonitor.setRetentionDays(clamped)
        updateSettings { it.copy(liveNetworkRetentionDays = clamped) }
        _refreshTick.value += 1
    }

    fun pruneSevenDayMonitoringHistoryNow() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                container.networkSessionRepository.pruneRollingSevenDayHistory(
                    retentionDays = settings.value.liveNetworkRetentionDays
                )
            }
            _refreshTick.value += 1
        }
    }

    fun setAdvancedSpeedIntervalSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(
            AdvancedNetworkEngine.MIN_INTERVAL_SEC,
            AdvancedNetworkEngine.MAX_INTERVAL_SEC
        )
        updateSettings { it.copy(advancedNetworkSpeedIntervalSec = clamped) }
    }

    fun setAdvancedSpeedUnit(unit: SpeedDisplayUnit) {
        updateSettings { it.copy(advancedNetworkSpeedUnit = unit.key) }
    }

    fun refreshAdvancedSignalNow() {
        refreshPermissionsSnapshot()
        container.advancedNetworkMonitor.refreshSignalNow()
    }

    // Touchable & Draggable Floating Live Network Info Window controls (inside Live Network section)
    fun setFloatingNetInfoEnabled(enabled: Boolean) {
        updateSettings { it.copy(floatingNetInfoEnabled = enabled) }
    }

    fun toggleNetInfoField(field: LiveNetworkInfoField) {
        updateSettings { cur ->
            val currentList = LiveNetworkInfoField.parseSelectedCsv(cur.netInfoRowsCsv).toMutableList()
            if (field in currentList) {
                if (currentList.size > 1) currentList.remove(field)
            } else {
                currentList.add(field)
            }
            cur.copy(netInfoRowsCsv = currentList.joinToString(",") { it.key })
        }
    }

    fun updateNetInfoAppearance(
        widthDp: Int? = null,
        heightDp: Int? = null,
        textSizeSp: Float? = null,
        opacity: Float? = null
    ) {
        updateSettings { cur ->
            val sizeTweaked = widthDp != null || heightDp != null || textSizeSp != null
            cur.copy(
                netInfoWidthDp = (widthDp ?: cur.netInfoWidthDp).coerceIn(90, 380),
                netInfoHeightDp = (heightDp ?: cur.netInfoHeightDp).coerceIn(48, 380),
                netInfoTextSizeSp = (textSizeSp ?: cur.netInfoTextSizeSp).coerceIn(7f, 22f),
                netInfoOpacity = (opacity ?: cur.netInfoOpacity).coerceIn(0.15f, 1.0f),
                netInfoSizePreset = if (sizeTweaked) com.example.overlay.NetInfoSizePreset.CUSTOM.key else cur.netInfoSizePreset
            )
        }
    }

    fun setNetInfoTouchThrough(enabled: Boolean) {
        updateSettings { it.copy(netInfoTouchThrough = enabled) }
    }

    fun setNetInfoSizePreset(preset: com.example.overlay.NetInfoSizePreset) {
        updateSettings { cur ->
            cur.copy(
                netInfoSizePreset = preset.key,
                netInfoWidthDp = preset.widthDp,
                netInfoTextSizeSp = preset.textSizeSp
            )
        }
    }

    fun setNetInfoExpanded(expanded: Boolean) {
        updateSettings { it.copy(netInfoExpanded = expanded) }
    }

    fun setNetInfoPinned(pinned: Boolean) {
        updateSettings { it.copy(netInfoPinned = pinned) }
    }

    fun setNetInfoCornerMode(mode: com.example.overlay.NetInfoCornerMode) {
        updateSettings { it.copy(netInfoCornerMode = mode.key) }
    }

    fun resetNetInfoPosition() {
        updateSettings { cur ->
            cur.copy(
                netInfoPosX = 24,
                netInfoPosY = 300,
                netInfoPinned = false,
                netInfoCornerMode = com.example.overlay.NetInfoCornerMode.FREE.key
            )
        }
    }

    fun selectAppNetTransport(filter: AppNetworkTransportFilter) {
        _appNetTransportFilter.value = filter
        if (filter == AppNetworkTransportFilter.MOBILE && _appNetSortBy.value == AppNetworkSortBy.WIFI) {
            _appNetSortBy.value = AppNetworkSortBy.MOBILE
        } else if (filter == AppNetworkTransportFilter.WIFI && _appNetSortBy.value == AppNetworkSortBy.MOBILE) {
            _appNetSortBy.value = AppNetworkSortBy.WIFI
        }
    }

    fun selectAppNetSort(sort: AppNetworkSortBy) {
        _appNetSortBy.value = sort
    }

    fun setAppNetIncludeSystem(include: Boolean) {
        _appNetIncludeSystem.value = include
    }

    fun setAppNetSearchQuery(query: String) {
        _appNetSearchQuery.value = query
    }

    fun refreshAppNetworkAnalytics() {
        if (!settings.value.advancedNetworkMonitoringEnabled) return
        viewModelScope.launch {
            sampleLiveAppNetworkOnce(showLoading = true)
        }
    }

    fun resetLiveAppNetworkSession() {
        if (!settings.value.advancedNetworkMonitoringEnabled) return
        liveAppNetPollingJob?.cancel()
        liveAppNetPollingJob = null
        liveAppNetBaseline = null
        _rawAppNetUsage.value = emptyList()
        _selectedAppNetworkUid.value = null
        startLiveAppNetworkSession()
    }

    fun openAppNetworkDetail(uid: Int) {
        _selectedAppNetworkUid.value = uid
    }

    fun closeAppNetworkDetail() {
        _selectedAppNetworkUid.value = null
    }

    private fun startLiveAppNetworkSession() {
        val now = System.currentTimeMillis()
        _liveAppNetSessionStartMs.value = now
        liveAppNetAnchorMs = maxOf(
            TimeAndFormatUtils.startOfLocalDay(now) - 86_400_000L,
            settings.value.installEpochMs
        )
        liveAppNetBaseline = null
        _rawAppNetUsage.value = emptyList()

        liveAppNetPollingJob?.cancel()
        liveAppNetPollingJob = viewModelScope.launch {
            while (isActive && settings.value.advancedNetworkMonitoringEnabled) {
                sampleLiveAppNetworkOnce(showLoading = liveAppNetBaseline == null)
                delay(5_000L)
            }
        }
    }

    private fun stopLiveAppNetworkSession() {
        liveAppNetPollingJob?.cancel()
        liveAppNetPollingJob = null
        liveAppNetBaseline = null
        liveAppNetAnchorMs = 0L
        _liveAppNetSessionStartMs.value = 0L
        _rawAppNetUsage.value = emptyList()
        _selectedAppNetworkUid.value = null
        _appNetLoading.value = false
    }

    private suspend fun sampleLiveAppNetworkOnce(showLoading: Boolean) {
        if (!settings.value.advancedNetworkMonitoringEnabled) return
        liveAppNetMutex.withLock {
            if (!settings.value.advancedNetworkMonitoringEnabled) return
            if (showLoading) _appNetLoading.value = true
            val now = System.currentTimeMillis()
            val anchor = liveAppNetAnchorMs.takeIf { it > 0L } ?: maxOf(
                TimeAndFormatUtils.startOfLocalDay(now) - 86_400_000L,
                settings.value.installEpochMs
            ).also { liveAppNetAnchorMs = it }
            val (available, list) = container.networkAndUsageReader.readDetailedAppNetworkUsageInWindow(
                startMs = anchor,
                endMs = now,
                installEpochMs = anchor
            )
            if (!available) {
                _appNetStatsAvailable.value = false
                _rawAppNetUsage.value = emptyList()
            } else {
                _appNetStatsAvailable.value = true
                val base = liveAppNetBaseline
                if (base == null) {
                    liveAppNetBaseline = list.associate { rec ->
                        rec.uid to UidNetworkBaseline(
                            wifiRxBytes = rec.wifiRxBytes,
                            wifiTxBytes = rec.wifiTxBytes,
                            mobileRxBytes = rec.mobileRxBytes,
                            mobileTxBytes = rec.mobileTxBytes
                        )
                    }
                    _rawAppNetUsage.value = emptyList()
                } else {
                    _rawAppNetUsage.value = AdvancedNetworkEngine.computeLiveSessionUidDeltas(base, list)
                }
            }
            _appNetLoading.value = false
        }
    }

    fun selectUsageMetric(metric: UsageMetricFilter) {
        _selectedUsageMetric.value = metric
    }

    fun selectDatePreset(preset: DateRangePreset) {
        val mapped = when (preset) {
            DateRangePreset.TODAY -> TimeFilterState(type = StandardTimePreset.TODAY, offset = 0)
            DateRangePreset.YESTERDAY -> TimeFilterState(type = StandardTimePreset.TODAY, offset = -1)
            DateRangePreset.THIS_WEEK -> TimeFilterState(type = StandardTimePreset.THIS_WEEK, offset = 0)
            DateRangePreset.LAST_7_DAYS -> TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 7, offset = 0)
            DateRangePreset.LAST_30_DAYS -> TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 30, offset = 0)
            DateRangePreset.THIS_MONTH -> TimeFilterState(type = StandardTimePreset.THIS_MONTH, offset = 0)
            DateRangePreset.LAST_MONTH -> TimeFilterState(type = StandardTimePreset.THIS_MONTH, offset = -1)
            DateRangePreset.THIS_YEAR -> TimeFilterState(type = StandardTimePreset.THIS_YEAR, offset = 0)
            DateRangePreset.LIFETIME -> TimeFilterState(type = StandardTimePreset.LIFETIME, offset = 0)
            DateRangePreset.CUSTOM -> TimeFilterState(
                type = StandardTimePreset.DATE_RANGE,
                rangeStart = _customStartDate.value,
                rangeEnd = _customEndDate.value
            )
        }
        updateUsageTimeFilter(mapped)
    }

    fun applyCustomDateRange(start: String, end: String) {
        if (start.length == 10 && end.length == 10) {
            val lo = minOf(start, end)
            val hi = maxOf(start, end)
            updateUsageTimeFilter(
                TimeFilterState(
                    type = StandardTimePreset.DATE_RANGE,
                    rangeStart = lo,
                    rangeEnd = hi,
                    offset = 0
                )
            )
        }
    }

    fun selectHourlyProfileDate(localDate: String) {
        _hourlyProfileDate.value = localDate
    }

    fun selectTimelineSingleDate(localDate: String) {
        if (localDate.length == 10) {
            val today = TimeAndFormatUtils.todayLocalDate()
            val clamped = if (localDate > today) today else localDate
            _timelineDateRange.value = clamped to clamped
        }
    }

    fun selectTimelineDateRange(startDate: String, endDate: String) {
        if (startDate.length == 10 && endDate.length == 10) {
            val today = TimeAndFormatUtils.todayLocalDate()
            val rawS = if (startDate <= endDate) startDate else endDate
            val rawE = if (startDate <= endDate) endDate else startDate
            val clampedE = if (rawE > today) today else rawE
            val clampedS = if (rawS > clampedE) clampedE else rawS
            _timelineDateRange.value = clampedS to clampedE
        }
    }

    fun shiftTimelineDay(deltaDays: Int) {
        val (curStart, _) = _timelineDateRange.value
        val shifted = TwentyFourHourAnalyticsEngine.shiftLocalDate(curStart, deltaDays)
        val today = TimeAndFormatUtils.todayLocalDate()
        val clamped = if (shifted > today) today else shifted
        _timelineDateRange.value = clamped to clamped
    }

    fun toggle24hDate(localDate: String) {
        val all = available24hDates.value
        val cur = _selected24hDates.value ?: all.toSet()
        val next = if (localDate in cur) cur - localDate else cur + localDate
        _selected24hDates.value = if (all.isNotEmpty() && next.containsAll(all)) null else next
    }

    fun selectAll24hDays() {
        _selected24hDates.value = null
    }

    fun clear24hDays() {
        _selected24hDates.value = emptySet()
    }

    fun select24hPresetDates(dates: Set<String>) {
        val today = TimeAndFormatUtils.todayLocalDate()
        val filtered = dates.filter { it.length == 10 && it <= today }.toSet()
        _selected24hDates.value = filtered
    }

    fun select24hDateRange(startDate: String, endDate: String) {
        if (startDate.length != 10 || endDate.length != 10) return
        val today = TimeAndFormatUtils.todayLocalDate()
        val rawS = if (startDate <= endDate) startDate else endDate
        val rawE = if (startDate <= endDate) endDate else startDate
        val clampedE = if (rawE > today) today else rawE
        val clampedS = if (rawS > clampedE) clampedE else rawS
        val matched = available24hDates.value.filter { it in clampedS..clampedE }.toSet()
        _selected24hDates.value = matched
    }

    fun select24hApp(packageName: String?) {
        _selected24hAppPkg.value = packageName?.takeIf { it.isNotBlank() }
    }

    fun navigateHierarchy(level: HierarchyLevel) {
        _hierarchyLevel.value = level
        if (level is HierarchyLevel.Hour) {
            viewModelScope.launch {
                _selectedHourApps.value = db.usageDao().getAppsForSpecificHour(level.hourStartEpoch)
            }
        }
    }

    fun navigateHierarchyUp() {
        _hierarchyLevel.value = when (val cur = _hierarchyLevel.value) {
            is HierarchyLevel.Lifetime -> HierarchyLevel.Lifetime
            is HierarchyLevel.Year -> HierarchyLevel.Lifetime
            is HierarchyLevel.Month -> HierarchyLevel.Year(cur.year)
            is HierarchyLevel.Day -> {
                val p = cur.localDate.split("-")
                if (p.size == 3) HierarchyLevel.Month(p[0].toInt(), p[1].toInt()) else HierarchyLevel.Lifetime
            }
            is HierarchyLevel.Hour -> HierarchyLevel.Day(cur.localDate)
        }
    }

    fun getAppIcon(packageName: String): Drawable? = container.networkAndUsageReader.getAppIcon(packageName)

    fun getAppLabel(packageName: String): String = container.networkAndUsageReader.getAppLabel(packageName)

    fun observeAppHourlyHistory(packageName: String): Flow<List<HourlyAppAggregateEntity>> =
        container.effectiveUsageRepository.observeAppLifetimeHourlyHistory(packageName)

    fun observeAppMeasuredHourlyHistory(packageName: String): Flow<List<HourlyAppAggregateEntity>> =
        db.usageDao().observeAppLifetimeHourlyHistory(packageName)

    fun observeApp24hPattern(
        packageName: String,
        metricFlow: Flow<UsageMetricFilter>,
        includedDatesFlow: Flow<Set<String>?>
    ): Flow<AppDetail24hPatternUiState> {
        val dbBundle = combine(
            allHourlyDeviceMetricsFlow,
            allHourlyAppMetricsFlow,
            allDailyMetricRecordsFlow,
            allHourlyAppMetricsWithNameFlow,
            allAppDailyRecords
        ) { devH, appH, devD, appHName, appD ->
            Quintuple(devH, appH, devD, appHName, appD)
        }
        val filterBundle = combine(
            metricFlow,
            includedDatesFlow,
            available24hDates
        ) { metric, dates, avail ->
            Triple(metric, dates, avail)
        }
        return combine(
            dbBundle,
            filterBundle,
            liveOpenHourlyScreenOnMs,
            liveForeground,
            liveBattery
        ) { dbB, fB, liveOpen, fg, bat ->
            val (devH, appH, devD, appHName, appD) = dbB
            val (metric, selectedDates, availDates) = fB
            val nowMs = System.currentTimeMillis()
            val todayStr = TimeAndFormatUtils.todayLocalDate(nowMs)
            val curHour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
            val devProfile = TwentyFourHourAnalyticsEngine.buildMetricUsageProfile(
                metric = metric,
                allHourlyDevice = devH,
                allHourlyAppTotals = appH,
                allDailyRecords = devD,
                todayLiveOpenHourlyMs = liveOpen,
                todayDate = todayStr,
                currentLocalHour = curHour,
                liveActiveSessionMah = fg.activeSessionMah,
                includedDates = selectedDates
            )
            val (overlay, summary) = TwentyFourHourAnalyticsEngine.buildApp24hContributionAndSummary(
                selectedPackageName = packageName,
                metric = metric,
                deviceProfile = devProfile,
                allHourlyAppMetricsWithName = appHName,
                allAppDailyRecords = appD,
                allDailyDeviceRecords = devD,
                todayDate = todayStr,
                currentLocalHour = curHour,
                todayLiveOpenHourlyMs = liveOpen,
                liveActivePkg = fg.packageName,
                liveActiveAppName = fg.appName,
                liveActiveElapsedMs = fg.activeSessionElapsedMs,
                liveIsCharging = bat.isCharging,
                liveActiveMah = fg.activeSessionMah,
                liveActiveEnergyJ = fg.activeSessionEnergyJ,
                appLabelResolver = ::getAppLabel,
                includedDates = selectedDates
            )
            AppDetail24hPatternUiState(
                metric = metric,
                deviceProfile = devProfile,
                overlay = overlay,
                summary = summary,
                availableDates = availDates
            )
        }.flowOn(Dispatchers.Default)
    }

    suspend fun loadAppPackageMetadata(packageName: String): AppPackageMetadata? = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = getApplication<Application>()
            val pm = ctx.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            val appInfo = pkgInfo.applicationInfo
            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            val catLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && appInfo != null && appInfo.category != ApplicationInfo.CATEGORY_UNDEFINED) {
                ApplicationInfo.getCategoryTitle(ctx, appInfo.category)?.toString()
            } else {
                null
            }
            val apkSize = appInfo?.sourceDir?.let { path ->
                runCatching { File(path).takeIf { it.exists() }?.length() }.getOrNull()
            }
            val isSystem = appInfo != null &&
                ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
            AppPackageMetadata(
                packageName = packageName,
                versionName = pkgInfo.versionName,
                versionCode = vCode,
                firstInstallTimeMs = pkgInfo.firstInstallTime.takeIf { it > 0L },
                lastUpdateTimeMs = pkgInfo.lastUpdateTime.takeIf { it > 0L },
                targetSdk = appInfo?.targetSdkVersion,
                minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) appInfo?.minSdkVersion else null,
                categoryLabel = catLabel,
                apkSizeBytes = apkSize,
                isSystemApp = isSystem
            )
        }.getOrNull()
    }

    private fun mergeSummaryRowsWithLive(
        rows: List<AppUsageSummaryRow>,
        fg: LiveForegroundSnapshot,
        isCharging: Boolean
    ): List<AppUsageSummaryRow> {
        val activePkg = fg.packageName?.takeIf { fg.activeSessionElapsedMs > 0L } ?: return rows
        val idx = rows.indexOfFirst { it.packageName == activePkg }
        return if (idx >= 0) {
            rows.mapIndexed { i, r ->
                if (i != idx) r else r.copy(
                    totalForegroundMs = r.totalForegroundMs + fg.activeSessionElapsedMs,
                    onBatteryForegroundMs = if (!isCharging) r.onBatteryForegroundMs + fg.activeSessionElapsedMs else r.onBatteryForegroundMs,
                    chargingForegroundMs = if (isCharging) r.chargingForegroundMs + fg.activeSessionElapsedMs else r.chargingForegroundMs,
                    attributedMah = if (r.attributedMah != null || fg.activeSessionMah > 0.0) (r.attributedMah ?: 0.0) + fg.activeSessionMah else null,
                    attributedEnergyJ = if (r.attributedEnergyJ != null || fg.activeSessionEnergyJ > 0.0) (r.attributedEnergyJ ?: 0.0) + fg.activeSessionEnergyJ else null
                )
            }
        } else {
            rows + AppUsageSummaryRow(
                packageName = activePkg,
                appName = fg.appName?.takeIf { it.isNotBlank() } ?: getAppLabel(activePkg),
                isSystemApp = false,
                totalForegroundMs = fg.activeSessionElapsedMs,
                onBatteryForegroundMs = if (!isCharging) fg.activeSessionElapsedMs else 0L,
                chargingForegroundMs = if (isCharging) fg.activeSessionElapsedMs else 0L,
                sessionCount = 1,
                launchCount = 1,
                attributedMah = fg.activeSessionMah.takeIf { it > 0.0 },
                attributedEnergyJ = fg.activeSessionEnergyJ.takeIf { it > 0.0 },
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        }
    }

    fun observeAppAllCategoryRankings(
        packageName: String,
        period: RankingPeriod
    ): Flow<AppAllCategoryRankingsSnapshot> {
        return combine(
            settings.map { it.installEpochMs }.distinctUntilChanged(),
            _refreshTick
        ) { installMs, _ -> installMs }
            .flatMapLatest { installMs ->
                combine(
                    observeRankingDbSummary(period, installMs),
                    settings,
                    batteryHealthOverview,
                    liveForeground,
                    liveBattery
                ) { rows, s, batHealth, fg, bat ->
                    val merged = mergeSummaryRowsWithLive(rows, fg, bat.isCharging)
                    val coeff = ResourceScoringCoefficients(
                        a = s.rankingWeightScreenTimeA,
                        b = s.rankingWeightEnergyB,
                        c = s.rankingWeightMobileDataC,
                        d = s.rankingWeightWifiDataD,
                        e = s.rankingMultiplierE
                    ).normalized()
                    val capMah = batHealth.combined100.estimatedCapacityMah ?: s.designCapacityMah
                    ResourceRankingEngine.computeAllCategoryRankingsForApp(
                        targetPackageName = packageName,
                        period = period,
                        rows = merged,
                        coefficients = coeff,
                        effectiveCapacityMah = capMah,
                        includeSystemApps = true,
                        appLabelResolver = ::getAppLabel,
                        minOnBatteryForegroundMs = s.rankingMinOnBatteryMinutes.coerceIn(0, 120) * 60_000L
                    )
                }.flowOn(Dispatchers.Default)
            }
    }

    fun observeCategoryLeaderboard(
        category: AppCategoryRankId,
        period: RankingPeriod
    ): Flow<CategoryLeaderboardSnapshot> {
        return combine(
            settings.map { it.installEpochMs }.distinctUntilChanged(),
            _refreshTick
        ) { installMs, _ -> installMs }
            .flatMapLatest { installMs ->
                combine(
                    observeRankingDbSummary(period, installMs),
                    settings,
                    batteryHealthOverview,
                    liveForeground,
                    liveBattery
                ) { rows, s, batHealth, fg, bat ->
                    val merged = mergeSummaryRowsWithLive(rows, fg, bat.isCharging)
                    val coeff = ResourceScoringCoefficients(
                        a = s.rankingWeightScreenTimeA,
                        b = s.rankingWeightEnergyB,
                        c = s.rankingWeightMobileDataC,
                        d = s.rankingWeightWifiDataD,
                        e = s.rankingMultiplierE
                    ).normalized()
                    val capMah = batHealth.combined100.estimatedCapacityMah ?: s.designCapacityMah
                    ResourceRankingEngine.computeCategoryLeaderboard(
                        category = category,
                        period = period,
                        rows = merged,
                        coefficients = coeff,
                        effectiveCapacityMah = capMah,
                        includeSystemApps = true,
                        appLabelResolver = ::getAppLabel,
                        minOnBatteryForegroundMs = s.rankingMinOnBatteryMinutes.coerceIn(0, 120) * 60_000L
                    )
                }.flowOn(Dispatchers.Default)
            }
    }

    fun setRankingMinOnBatteryMinutes(minutes: Int) {
        val clamped = minutes.coerceIn(0, 120)
        updateSettings { it.copy(rankingMinOnBatteryMinutes = clamped) }
    }

    fun observeBatterySession(sessionId: Long): Flow<BatterySessionEntity?> =
        db.batteryDao().observeSessionById(sessionId)

    suspend fun loadSessionSamplesPaged(sessionId: Long, page: Int, pageSize: Int = 50): Pair<List<RawBatterySampleEntity>, Int> {
        return withContext(Dispatchers.IO) {
            val total = db.batteryDao().countSamplesForSession(sessionId)
            val rows = db.batteryDao().getSamplesForSessionPaged(sessionId, pageSize, page * pageSize)
            rows to total
        }
    }

    fun updateSettings(transform: (SupremeSettings) -> SupremeSettings) {
        viewModelScope.launch {
            val prev = settingsStore.getCurrent()
            val candidate = transform(prev)
            val rowsChanged = candidate.timerMode1Row1 != prev.timerMode1Row1 ||
                candidate.timerMode1Row2 != prev.timerMode1Row2 ||
                candidate.timerMode1Row3 != prev.timerMode1Row3 ||
                candidate.timerMode1Row4 != prev.timerMode1Row4 ||
                candidate.timerMode2Row1 != prev.timerMode2Row1 ||
                candidate.timerMode2Row2 != prev.timerMode2Row2 ||
                candidate.timerMode2Row3 != prev.timerMode2Row3 ||
                candidate.timerMode2Row4 != prev.timerMode2Row4
            val normalized = candidate.let { s ->
                var cur = s
                if (rowsChanged) {
                    cur = cur.copy(timerMode = 1, timerPreviousStandardMode = 1)
                }
                if (!cur.timerDischargeMeterEnabled && cur.timerMode == 3) {
                    cur = cur.copy(timerMode = 1, timerPreviousStandardMode = 1)
                }
                if (!cur.timerMahMeterEnabled && cur.timerMode4Active) {
                    bus.updateMode4(Mode4SessionMetrics(active = false))
                    cur = cur.copy(
                        timerMode4Active = false,
                        timerMode = cur.timerPreviousStandardMode.coerceIn(1, 2)
                    )
                }
                val warnTurnedOn = cur.mobileRelativeWarningEnabled && !prev.mobileRelativeWarningEnabled
                val warnStepChanged = cur.mobileRelativeWarningStepMb != prev.mobileRelativeWarningStepMb
                val cycleStartChanged = cur.billingCycleStartDay != prev.billingCycleStartDay
                if (warnTurnedOn || warnStepChanged || cycleStartChanged) {
                    cur = cur.copy(
                        mobileRelativeWarningCycleStart = "",
                        mobileRelativeWarningLastAlertedBytes = -1L
                    )
                }
                cur
            }
            settingsStore.saveAll(normalized)
            if (normalized.designCapacityMah != prev.designCapacityMah) {
                container.estimationCoordinator.requestRecalculation(
                    reason = "design_capacity_changed",
                    forceFull = true
                )
            }
            OverlayService.syncOverlayState(
                getApplication(),
                normalized.floatingTimerEnabled,
                normalized.floatingInfoEnabled,
                normalized.floatingNetInfoEnabled
            )
            refreshPermissionsSnapshot()
        }
    }

    fun setHistorySessionMinThresholdBytes(bytes: Long) {
        val safe = bytes.coerceAtLeast(0L)
        updateSettings { it.copy(historySessionMinThresholdBytes = safe) }
    }

    fun setFloatingNetActivityEnabled(enabled: Boolean) {
        updateSettings { it.copy(floatingNetActivityEnabled = enabled) }
    }

    fun setFloatingNetActivityIntervalSec(seconds: Int) {
        val safe = seconds.coerceIn(
            com.example.overlay.FloatingNetActivityMath.MIN_INTERVAL_SEC,
            com.example.overlay.FloatingNetActivityMath.MAX_INTERVAL_SEC
        )
        updateSettings { it.copy(floatingNetActivityIntervalSec = safe) }
    }

    fun setFloatingNetActivityStyle(styleKey: String) {
        val safe = com.example.overlay.FloatingNetActivityStyle.fromKey(styleKey).key
        updateSettings { it.copy(floatingNetActivityStyle = safe) }
    }

    fun toggleFloatingNetActivityMetric(metric: com.example.overlay.FloatingNetActivityMetric) {
        updateSettings { current ->
            val next = com.example.overlay.FloatingNetActivityMetric.toggleMetric(
                current.selectedFloatingNetActivityMetrics(),
                metric
            )
            current.copy(
                floatingNetActivityMetricsCsv = com.example.overlay.FloatingNetActivityMetric.serializeCsv(next)
            )
        }
    }

    fun setFloatingNetActivityMetricIntervalSec(
        metric: com.example.overlay.FloatingNetActivityMetric,
        seconds: Int
    ) {
        val safe = seconds.coerceIn(
            com.example.overlay.FloatingNetActivityMath.MIN_INTERVAL_SEC,
            com.example.overlay.FloatingNetActivityMath.MAX_INTERVAL_SEC
        )
        updateSettings { current ->
            val map = com.example.overlay.FloatingNetActivityMetric.parseIntervalsCsv(
                current.floatingNetActivityMetricIntervalsCsv,
                defaultSec = current.floatingNetActivityIntervalSec
            ).toMutableMap()
            map[metric] = safe
            current.copy(
                floatingNetActivityMetricIntervalsCsv = com.example.overlay.FloatingNetActivityMetric.serializeIntervalsCsv(map)
            )
        }
    }

    fun previewMobileWarningOverlay(cycleUsedBytes: Long? = null): Boolean {
        val app = getApplication<android.app.Application>()
        if (!com.example.monitoring.PermissionChecker.hasOverlayPermission(app)) {
            return false
        }
        val s = settings.value
        val stepBytes = s.mobileRelativeWarningStepMb
            .coerceIn(
                com.example.domain.MobileDataCycleEngine.MIN_STEP_MB,
                com.example.domain.MobileDataCycleEngine.MAX_STEP_MB
            ).toLong() * com.example.domain.MobileDataCycleEngine.BYTES_PER_MB
        val allowanceBytes = (s.monthlyDataAllowanceGb.coerceAtLeast(0.1) *
            com.example.domain.MobileDataCycleEngine.BYTES_PER_GB).toLong().coerceAtLeast(1L)
        val liveNet = liveNetwork.value
        val liveMob = ((liveNet.todayMobileRxBytes ?: 0L).coerceAtLeast(0L) +
            (liveNet.todayMobileTxBytes ?: 0L).coerceAtLeast(0L))
        val cycle = com.example.domain.MobileDataCycleEngine.resolveBillingCycleWindow(s.billingCycleStartDay)
        val used = cycleUsedBytes ?: com.example.domain.MobileDataCycleEngine.computeCycleMobileBytes(
            dailyRows = cycleDailyAggregates.value,
            cycle = cycle,
            todayDate = TimeAndFormatUtils.todayLocalDate(),
            liveTodayMobileBytes = liveMob
        )
        val remaining = (allowanceBytes - used).coerceAtLeast(0L)
        val handled = bus.mobileWarningPreviewHandler?.invoke(
            stepBytes, used, liveMob, remaining, s.mobileRelativeWarningSide
        )
        if (handled == true) return true
        return com.example.overlay.MobileDataWarningOverlayController(app).show(
            stepDeltaBytes = stepBytes,
            cycleUsedBytes = used,
            todayMobileBytes = liveMob,
            remainingBytes = remaining,
            side = s.mobileRelativeWarningSide
        )
    }

    fun loadStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            val dbFile = getApplication<Application>().getDatabasePath(SupremeOnDatabase.DB_NAME)
            val s = settingsStore.getCurrent()
            val stats = StorageStatsSnapshot(
                dbSizeBytes = if (dbFile.exists()) dbFile.length() else 0L,
                rawForegroundCount = db.usageDao().countRawForegroundSessions(),
                rawScreenCount = db.usageDao().countRawScreenSessions(),
                rawBatterySampleCount = db.batteryDao().countAllRawSamples(),
                hourlyAppAggregateCount = db.usageDao().countHourlyAppAggregates(),
                hourlyDeviceAggregateCount = db.usageDao().countHourlyDeviceAggregates(),
                dailyAggregateCount = db.usageDao().countDailyAggregates(),
                batterySessionCount = db.batteryDao().countBatterySessions(),
                lastAggregationEpochMs = s.lastAggregationEpochMs,
                lastBackupEpochMs = s.lastBackupEpochMs,
                lastCleanupEpochMs = s.lastCleanupEpochMs,
                lastCleanupDeletedRows = s.lastCleanupDeletedRows,
                trueBatteryHourlyCount = db.trueBatteryDao().countHourlyAppRows(),
                estimatedHourlyAppCount = db.estimationDao().countEstimatedHourlyApps(),
                estimatedHourlyDeviceCount = db.estimationDao().countEstimatedHourlyDevices(),
                estimatedDailyCount = db.estimationDao().countEstimatedDaily(),
                estimatedTrueBatteryCount = db.estimationDao().countEstimatedTrueBatteryApps(),
                appProfileCount = db.estimationDao().countAppProfiles(),
                operationReportCount = db.estimationDao().countOperationReports()
            )
            _storageStats.value = stats
        }
    }

    fun runAggregationAndCleanupNow() {
        viewModelScope.launch {
            val agg = container.aggregationEngine.runAggregation()
            val cleaned = container.aggregationEngine.runSafe24HourCleanup()
            loadStorageStats()
            _refreshTick.value += 1
            _statusBanner.value = "Aggregated $agg session(s); safely cleaned $cleaned expired raw row(s)."
        }
    }

    fun exportUsbAndChargingCsv(uri: Uri) {
        viewModelScope.launch {
            container.backupAndExportManager.exportUsbAndChargingCsv(uri)
                .onSuccess { count -> _statusBanner.value = "Exported $count USB & Charging records to CSV." }
                .onFailure { err -> _statusBanner.value = "CSV export failed: ${err.message}" }
        }
    }

    fun exportDailySummaryCsv(uri: Uri) {
        viewModelScope.launch {
            container.backupAndExportManager.exportDailySummaryCsv(uri)
                .onSuccess { count -> _statusBanner.value = "Exported $count daily summary rows to CSV." }
                .onFailure { err -> _statusBanner.value = "Daily CSV export failed: ${err.message}" }
        }
    }

    fun createZipBackup(uri: Uri) {
        viewModelScope.launch {
            container.backupAndExportManager.createFullZipBackup(uri)
                .onSuccess { bytes ->
                    loadStorageStats()
                    _statusBanner.value = "Full ZIP backup saved (${bytes / 1024} KB, SHA-256 verified)."
                }
                .onFailure { err -> _statusBanner.value = "Backup failed: ${err.message}" }
        }
    }

    fun inspectRestoreZip(uri: Uri) {
        viewModelScope.launch {
            val result = container.backupAndExportManager.inspectZipBackup(uri)
            _pendingRestoreInspection.value = uri to result
        }
    }

    fun dismissRestoreDialog() {
        _pendingRestoreInspection.value = null
    }

    fun dismissRestoreReportDialog() {
        _lastRestoreReport.value = null
    }

    fun confirmRestoreFromZip(restoreSettings: Boolean = true) {
        val pending = _pendingRestoreInspection.value ?: return
        _pendingRestoreInspection.value = null
        viewModelScope.launch {
            container.backupAndExportManager.restoreFromZipBackup(
                uri = pending.first,
                restoreSettings = restoreSettings
            )
                .onSuccess { report ->
                    // Sync unsealed recovered gaps (H = (H_old ∪ R) \ M) and derived estimates
                    // against the merged backup + current app data. Sealed hours are never modified.
                    runCatching {
                        container.screenTimeRecoveryEngine.runRecovery(reason = "restore")
                    }
                    runCatching {
                        container.estimationCoordinator.recalculateNow(reason = "restore", forceFull = true)
                    }
                    bus.readOnlyRefreshHandler?.let { handler -> runCatching { handler.invoke() } }
                    pullLatestBusIntoUi()
                    weeklyAnalytics.invalidateCache()
                    _refreshTick.value += 1
                    loadStorageStats()
                    _lastRestoreReport.value = report
                    _statusBanner.value = report.summaryMessage
                }
                .onFailure { err -> _statusBanner.value = "Restore failed: ${err.message}" }
        }
    }

    /**
     * Independent selective history deletion with custom date range.
     * Deleting screen-time or battery history NEVER touches USB or charging history!
     * Choosing COMPLETE removes EVERY database entry for the selected date range across all tables
     * (including monitoring_events and orphaned app/USB identities) atomically inside a transaction
     * and aggregation lock so deleted days are completely absent unless re-imported via Restore.
     */
    fun deleteSelectiveHistory(
        category: HistoryDeleteCategory,
        startDate: String,
        endDate: String
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val dateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")
            val rawStart = startDate.trim()
            val rawEnd = endDate.trim()
            if (!dateRegex.matches(rawStart) || !dateRegex.matches(rawEnd)) {
                _statusBanner.value = "Invalid date format. Use YYYY-MM-DD."
                return@launch
            }
            val loDate = minOf(rawStart, rawEnd)
            val hiDate = maxOf(rawStart, rawEnd)
            val startMs = TimeAndFormatUtils.parseLocalDateStartMs(loDate)
            val endMs = TimeAndFormatUtils.parseLocalDateEndMs(hiDate)

            container.aggregationEngine.withAggregationLock {
                db.withTransaction {
                    when (category) {
                        HistoryDeleteCategory.APP_USAGE -> {
                            db.usageDao().deleteAppUsageInRange(loDate, hiDate)
                            db.usageDao().deleteRawForegroundInRange(loDate, hiDate)
                            db.recoveredScreenDao().clearAppCoverageInDateRange(loDate, hiDate)
                        }
                        HistoryDeleteCategory.SCREEN_TIME -> {
                            db.usageDao().deleteScreenTimeDeviceHourlyInRange(loDate, hiDate)
                            db.usageDao().deleteDailyAggregatesInRange(loDate, hiDate)
                            db.usageDao().deleteRawScreenInRange(loDate, hiDate)
                            db.recoveredScreenDao().clearDeviceCoverageInDateRange(loDate, hiDate)
                        }
                        HistoryDeleteCategory.BATTERY -> {
                            db.batteryDao().deleteCheckpointsCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.batteryDao().deleteDischargeSessionsInRange(loDate, hiDate)
                            db.batteryDao().deleteRawSamplesInRange(startMs, endMs)
                        }
                        HistoryDeleteCategory.BATTERY_HEALTH -> {
                            db.batteryDao().deleteHealthRecordsInRange(startMs, endMs)
                        }
                        HistoryDeleteCategory.TRUE_BATTERY_USE -> {
                            db.trueBatteryDao().deleteHourlyAppInDateRange(loDate, hiDate)
                            db.trueBatteryDao().deleteHourlyDeviceInDateRange(loDate, hiDate)
                        }
                        HistoryDeleteCategory.NETWORK -> {
                            db.usageDao().clearAppNetworkInRange(loDate, hiDate)
                            db.usageDao().clearDeviceNetworkHourlyInRange(loDate, hiDate)
                            db.usageDao().clearDeviceNetworkDailyInRange(loDate, hiDate)
                            db.networkMonitoringDao().deleteSamplesInWindow(startMs, endMs)
                            db.networkMonitoringDao().deleteClosedSessionsInWindowWithoutSamples(startMs, endMs)
                        }
                        HistoryDeleteCategory.USB -> {
                            db.usbAndPowerDao().deleteUsbEventsInRange(loDate, hiDate)
                            db.usbAndPowerDao().pruneOrphanedUsbDevices()
                        }
                        HistoryDeleteCategory.CHARGING -> {
                            db.batteryDao().deleteCheckpointsCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.batteryDao().deleteChargingSessionsInRange(loDate, hiDate)
                            db.usbAndPowerDao().deleteExternalPowerEventsInRange(loDate, hiDate)
                        }
                        HistoryDeleteCategory.COMPLETE -> {
                            db.usageDao().deleteAppUsageCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.usageDao().deleteRawForegroundCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.usageDao().deleteScreenTimeDeviceHourlyCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.usageDao().deleteDailyAggregatesInRange(loDate, hiDate)
                            db.usageDao().deleteRawScreenCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.trueBatteryDao().deleteHourlyAppCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.trueBatteryDao().deleteHourlyDeviceCompleteInRange(loDate, hiDate, startMs, endMs)
                            // Delete dependent battery sample, checkpoint & health rows BEFORE deleting battery_sessions
                            db.batteryDao().deleteCheckpointsCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.batteryDao().deleteRawSamplesCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.batteryDao().deleteHealthRecordsCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.batteryDao().deleteAllBatterySessionsCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.usbAndPowerDao().deleteUsbEventsCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.usbAndPowerDao().pruneOrphanedUsbDevices()
                            db.usbAndPowerDao().deleteExternalPowerEventsCompleteInRange(loDate, hiDate, startMs, endMs)
                            db.networkMonitoringDao().deleteSamplesInWindow(startMs, endMs)
                            db.networkMonitoringDao().deleteClosedSessionsInWindowWithoutSamples(startMs, endMs)
                            db.recoveredScreenDao().deleteRecoveredDataInRange(loDate, hiDate)
                            db.recoveredScreenDao().deleteCoverageHoursInDateRange(loDate, hiDate)
                            db.estimationDao().deleteEstimatedDataInRange(loDate, hiDate)
                            db.monitoringEventDao().deleteEventsInRange(startMs, endMs)
                            db.usageDao().pruneOrphanedAppIdentities()
                        }
                    }
                }
            }

            if (category == HistoryDeleteCategory.TRUE_BATTERY_USE || category == HistoryDeleteCategory.COMPLETE) {
                container.trueBatteryCollector.resetInMemoryTrackingAfterDelete()
            }

            val nowDeleteMs = System.currentTimeMillis()
            val todayStr = TimeAndFormatUtils.todayLocalDate(nowDeleteMs)
            val coversToday = loDate <= todayStr && todayStr <= hiDate
            val isCompleteDelete = category == HistoryDeleteCategory.COMPLETE
            if (isCompleteDelete || coversToday) {
                val handler = bus.historyResetHandler
                if (handler != null) {
                    runCatching { handler.invoke(category.name, loDate, hiDate, nowDeleteMs) }
                } else {
                    val resetScreen = isCompleteDelete || category == HistoryDeleteCategory.SCREEN_TIME
                    val resetApp = isCompleteDelete || category == HistoryDeleteCategory.APP_USAGE
                    val resetBat = isCompleteDelete || category == HistoryDeleteCategory.BATTERY
                    if (resetScreen || resetApp) {
                        runCatching {
                            settingsStore.updateOpenTrackingCheckpoints(0L, 0L, null, 0L, 0L)
                            settingsStore.updateLastUsageEventsReconcileMs(nowDeleteMs)
                        }
                    }
                    bus.resetLiveCountersForDelete(
                        todayDate = todayStr,
                        resetScreenTime = resetScreen,
                        resetAppUsage = resetApp,
                        resetBattery = resetBat
                    )
                }
                if (coversToday) {
                    bus.readOnlyRefreshHandler?.let { refresh -> runCatching { refresh.invoke() } }
                }
                pullLatestBusIntoUi()
            }
            loadStorageStats()
            weeklyAnalytics.invalidateCache()
            _refreshTick.value += 1
            val rangeLabel = if (loDate == hiDate) loDate else "$loDate to $hiDate"
            try {
                val reportJson = org.json.JSONObject().apply {
                    put("category", category.name)
                    put("categoryLabel", category.label)
                    put("startDate", loDate)
                    put("endDate", hiDate)
                    put("note", "Deleted ${category.label} for $rangeLabel.")
                }.toString()
                val report = OperationReportEntity(
                    type = OperationReportTypes.DELETE,
                    createdAtMs = System.currentTimeMillis(),
                    status = OperationReportStatuses.SUCCESS,
                    durationMs = 0L,
                    title = "Deleted ${category.label}",
                    summaryJson = reportJson
                )
                container.estimationRepository.saveOperationReport(report)
                _lastOperationReport.value = report
            } catch (_: Exception) {
            }
            if (category in setOf(
                    HistoryDeleteCategory.APP_USAGE,
                    HistoryDeleteCategory.SCREEN_TIME,
                    HistoryDeleteCategory.BATTERY,
                    HistoryDeleteCategory.TRUE_BATTERY_USE,
                    HistoryDeleteCategory.NETWORK
                )
            ) {
                container.estimationCoordinator.requestRecalculation(reason = "delete_${category.name.lowercase()}", forceFull = true)
            } else if (category == HistoryDeleteCategory.COMPLETE) {
                val remainingMeasured = withContext(Dispatchers.IO) {
                    db.usageDao().countHourlyAppAggregates() + db.usageDao().countHourlyDeviceAggregates()
                }
                if (remainingMeasured == 0) {
                    container.estimationRepository.deleteAllEstimatedData()
                }
                runCatching {
                    container.screenTimeRecoveryEngine.runRecovery(reason = "delete_complete")
                }
                container.estimationCoordinator.requestRecalculation(reason = "delete_complete", forceFull = true)
            }
            _statusBanner.value = if (category == HistoryDeleteCategory.COMPLETE) {
                "Deleted all history for $rangeLabel and refreshed recovery for any retained OS data."
            } else {
                "Deleted ${category.label} ($rangeLabel)."
            }
        }
    }
    // Custom Resource-Based App Ranking actions
    fun setResourceRankingEnabled(enabled: Boolean) {
        updateSettings { it.copy(resourceRankingEnabled = enabled) }
    }

    fun selectRankingPeriod(period: RankingPeriod) {
        _rankingPeriod.value = period
    }

    fun setRankingIncludeSystem(include: Boolean) {
        _rankingIncludeSystem.value = include
    }

    fun setRankingSearchQuery(query: String) {
        _rankingSearchQuery.value = query
    }

    fun updateRankingCoefficients(coeff: ResourceScoringCoefficients) {
        val clean = coeff.normalized()
        updateSettings { cur ->
            val profiles = ResourceRankingEngine.parseAllProfiles(cur.rankingProfilesJson)
            val matching = profiles.firstOrNull {
                !it.isBuiltIn && it.coefficients.normalized() == clean
            }
            cur.copy(
                rankingWeightScreenTimeA = clean.a,
                rankingWeightEnergyB = clean.b,
                rankingWeightMobileDataC = clean.c,
                rankingWeightWifiDataD = clean.d,
                rankingMultiplierE = clean.e,
                rankingActiveProfileId = matching?.id.orEmpty(),
                rankingProfilesJson = ResourceRankingEngine.serializeCustomProfiles(profiles)
            )
        }
    }

    fun selectRankingProfile(profileId: String) {
        updateSettings { cur ->
            val profiles = ResourceRankingEngine.parseAllProfiles(cur.rankingProfilesJson)
            val chosen = profiles.firstOrNull { it.id == profileId && !it.isBuiltIn } ?: return@updateSettings cur
            val c = chosen.coefficients.normalized()
            cur.copy(
                rankingActiveProfileId = chosen.id,
                rankingWeightScreenTimeA = c.a,
                rankingWeightEnergyB = c.b,
                rankingWeightMobileDataC = c.c,
                rankingWeightWifiDataD = c.d,
                rankingMultiplierE = c.e
            )
        }
    }

    fun saveCustomRankingProfile(profileName: String) {
        val cleanName = profileName.trim().take(36)
        if (cleanName.isEmpty()) return
        val slug = cleanName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "profile" }
        val newId = "user_${slug}_${System.currentTimeMillis() % 10000L}"
        updateSettings { cur ->
            val curCoeff = ResourceScoringCoefficients(
                a = cur.rankingWeightScreenTimeA,
                b = cur.rankingWeightEnergyB,
                c = cur.rankingWeightMobileDataC,
                d = cur.rankingWeightWifiDataD,
                e = cur.rankingMultiplierE
            ).normalized()
            val existing = ResourceRankingEngine.parseAllProfiles(cur.rankingProfilesJson)
            val updated = existing + RankingProfile(
                id = newId,
                name = cleanName,
                isBuiltIn = false,
                coefficients = curCoeff
            )
            cur.copy(
                rankingActiveProfileId = newId,
                rankingProfilesJson = ResourceRankingEngine.serializeCustomProfiles(updated)
            )
        }
    }

    fun deleteCustomRankingProfile(profileId: String) {
        updateSettings { cur ->
            val existing = ResourceRankingEngine.parseAllProfiles(cur.rankingProfilesJson)
            val target = existing.firstOrNull { it.id == profileId }
            if (target == null || target.isBuiltIn) return@updateSettings cur
            val updated = existing.filterNot { it.id == profileId }
            val wasActive = cur.rankingActiveProfileId == profileId
            val nextActive = if (wasActive) "" else cur.rankingActiveProfileId
            val d = ResourceScoringCoefficients.defaults()
            cur.copy(
                rankingActiveProfileId = nextActive,
                rankingProfilesJson = ResourceRankingEngine.serializeCustomProfiles(updated),
                rankingWeightScreenTimeA = if (wasActive) d.a else cur.rankingWeightScreenTimeA,
                rankingWeightEnergyB = if (wasActive) d.b else cur.rankingWeightEnergyB,
                rankingWeightMobileDataC = if (wasActive) d.c else cur.rankingWeightMobileDataC,
                rankingWeightWifiDataD = if (wasActive) d.d else cur.rankingWeightWifiDataD,
                rankingMultiplierE = if (wasActive) d.e else cur.rankingMultiplierE
            )
        }
    }

    fun restoreDefaultRankingCoefficients() {
        val d = ResourceScoringCoefficients.defaults()
        updateSettings { cur ->
            val profiles = ResourceRankingEngine.parseAllProfiles(cur.rankingProfilesJson)
            cur.copy(
                rankingWeightScreenTimeA = d.a,
                rankingWeightEnergyB = d.b,
                rankingWeightMobileDataC = d.c,
                rankingWeightWifiDataD = d.d,
                rankingMultiplierE = d.e,
                rankingActiveProfileId = "",
                rankingProfilesJson = ResourceRankingEngine.serializeCustomProfiles(profiles)
            )
        }
    }

    // ==================== TRUE BATTERY USE ====================

    val trueBatteryCollectionState: StateFlow<TrueBatteryCollectionState> =
        container.trueBatteryCollector.collectionState

    private val _trueBatteryPreset = MutableStateFlow(TrueBatteryFilterPreset.TODAY)
    val trueBatteryPreset: StateFlow<TrueBatteryFilterPreset> = _trueBatteryPreset.asStateFlow()

    private val _trueBatteryCustomStart = MutableStateFlow(TimeAndFormatUtils.todayLocalDate())
    val trueBatteryCustomStart: StateFlow<String> = _trueBatteryCustomStart.asStateFlow()

    private val _trueBatteryCustomEnd = MutableStateFlow(TimeAndFormatUtils.todayLocalDate())
    val trueBatteryCustomEnd: StateFlow<String> = _trueBatteryCustomEnd.asStateFlow()

    private val _trueBatteryViewMode = MutableStateFlow(TrueBatteryViewMode.COMBINED)
    val trueBatteryViewMode: StateFlow<TrueBatteryViewMode> = _trueBatteryViewMode.asStateFlow()

    private val _trueBatterySort = MutableStateFlow(TrueBatterySortOption.TOTAL_MAH)
    val trueBatterySort: StateFlow<TrueBatterySortOption> = _trueBatterySort.asStateFlow()

    private val _trueBatteryIncludeSystem = MutableStateFlow(false)
    val trueBatteryIncludeSystem: StateFlow<Boolean> = _trueBatteryIncludeSystem.asStateFlow()

    private val _trueBatterySearchQuery = MutableStateFlow("")
    val trueBatterySearchQuery: StateFlow<String> = _trueBatterySearchQuery.asStateFlow()

    private val _trueBatteryTrendGranularity = MutableStateFlow(TrueBatteryTrendGranularity.DAILY)
    val trueBatteryTrendGranularity: StateFlow<TrueBatteryTrendGranularity> = _trueBatteryTrendGranularity.asStateFlow()

    private val emptyTrueBatteryBundle = TrueBatteryRangeBundle(
        overview = TrueBatteryOverviewSummary(
            totalAttributableMah = 0.0,
            totalForegroundMah = 0.0,
            totalBackgroundMah = 0.0,
            totalEnergyJ = 0.0,
            activeAppsCount = 0,
            totalActiveDurationMs = 0L,
            averageMahPerHour = null,
            wholeDeviceDischargeMah = null,
            displayExcludedMah = null,
            systemServicesMah = null,
            unattributableMah = null,
            measuredSharePct = 0.0,
            cpuMah = null,
            gpuMah = null,
            networkMah = null,
            wakelockMah = null,
            otherResourceMah = null,
            dominantClassification = MeasurementQuality.UNAVAILABLE
        ),
        apps = emptyList(),
        appsByPackage = emptyMap(),
        rawHourlyApps = emptyList(),
        rawHourlyDevices = emptyList()
    )

    private val allTrueBatteryRowsFlow = _refreshTick
        .flatMapLatest {
            combine(
                container.effectiveUsageRepository.observeAllTrueBatteryApps(),
                container.effectiveUsageRepository.observeAllTrueBatteryDevices()
            ) { apps, devs -> apps to devs }
        }
        .gateDbByAutoRefresh(emptyList<com.example.data.db.TrueBatteryHourlyAppEntity>() to emptyList())

    private val trueBatteryFilterTriplet = combine(
        _trueBatteryPreset,
        _trueBatteryCustomStart,
        _trueBatteryCustomEnd,
        settings.map { it.installEpochMs }.distinctUntilChanged(),
        _refreshTick
    ) { preset, cStart, cEnd, installMs, _ ->
        Quadruple(preset, cStart, cEnd, installMs)
    }

    val trueBatteryTabBundle: StateFlow<TrueBatteryRangeBundle> = combine(
        allTrueBatteryRowsFlow,
        allAppIdentitiesFlow,
        trueBatteryFilterTriplet
    ) { (allApps, allDevices), identities, (preset, cStart, cEnd, installMs) ->
        val (filteredApps, filteredDevices) = TrueBatteryRepository.filterEntitiesForPreset(
            allApps = allApps,
            allDevices = allDevices,
            preset = preset,
            customStartDate = cStart,
            customEndDate = cEnd,
            installEpochMs = installMs
        )
        TrueBatteryRepository.buildRangeBundle(
            hourlyApps = filteredApps,
            hourlyDevices = filteredDevices,
            identitiesByPackage = identities.associateBy { it.packageName }
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyTrueBatteryBundle)

    val trueBatteryTabTrends: StateFlow<List<TrueBatteryTrendPoint>> = combine(
        trueBatteryTabBundle,
        _trueBatteryTrendGranularity
    ) { bundle, granularity ->
        TrueBatteryRepository.buildTrends(
            hourlyApps = bundle.rawHourlyApps,
            hourlyDevices = bundle.rawHourlyDevices,
            granularity = granularity
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    /**
     * Synchronized with [selectedPreset]/[customStartDate]/[customEndDate] so Usage -> By App and
     * Battery -> Apps always display exact matching numbers for the active date range.
     */
    val activeRangeTrueBatteryBundle: StateFlow<TrueBatteryRangeBundle> = combine(
        allTrueBatteryRowsFlow,
        allAppIdentitiesFlow,
        _selectedPreset,
        _customStartDate,
        _customEndDate
    ) { (allApps, allDevices), identities, preset, cStart, cEnd ->
        val (filteredApps, filteredDevices) = TrueBatteryRepository.filterEntitiesForDateRangePreset(
            allApps = allApps,
            allDevices = allDevices,
            preset = preset,
            customStartDate = cStart,
            customEndDate = cEnd,
            installEpochMs = settings.value.installEpochMs
        )
        TrueBatteryRepository.buildRangeBundle(
            hourlyApps = filteredApps,
            hourlyDevices = filteredDevices,
            identitiesByPackage = identities.associateBy { it.packageName }
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyTrueBatteryBundle)

    fun observeAppTrueBatteryLifetime(packageName: String): Flow<TrueBatteryAppSummary?> =
        combine(
            container.trueBatteryRepository.observeAppLifetimeHourly(packageName),
            db.estimationDao().observeAppTrueBatteryLifetimeHistory(packageName),
            screenTimeDisplayMode,
            allAppIdentitiesFlow
        ) { measured, estimated, mode, identities ->
            val rows = com.example.domain.UsageSummaryMerger.mergeTrueBatteryApps(measured, estimated, mode)
            if (rows.isEmpty()) null
            else TrueBatteryRepository.buildRangeBundle(
                hourlyApps = rows,
                hourlyDevices = emptyList(),
                identitiesByPackage = identities.associateBy { it.packageName }
            ).appsByPackage[packageName]
        }.flowOn(Dispatchers.Default)

    fun observeAppTrueBatteryHistoryBuckets(
        packageName: String,
        granularity: AppDetailHistoryGranularity
    ): Flow<List<TrueBatteryAppHistoryBucket>> =
        combine(
            container.trueBatteryRepository.observeAppLifetimeHourly(packageName),
            db.estimationDao().observeAppTrueBatteryLifetimeHistory(packageName),
            screenTimeDisplayMode
        ) { measured, estimated, mode ->
            val rows = com.example.domain.UsageSummaryMerger.mergeTrueBatteryApps(measured, estimated, mode)
            TrueBatteryRepository.buildAppHistoryBuckets(rows, granularity)
        }.flowOn(Dispatchers.Default)

    fun selectTrueBatteryPreset(preset: TrueBatteryFilterPreset) {
        _trueBatteryPreset.value = preset
    }

    fun applyTrueBatteryCustomRange(startDate: String, endDate: String) {
        if (startDate.length == 10 && endDate.length == 10) {
            _trueBatteryCustomStart.value = minOf(startDate, endDate)
            _trueBatteryCustomEnd.value = maxOf(startDate, endDate)
            _trueBatteryPreset.value = TrueBatteryFilterPreset.CUSTOM
        }
    }

    fun selectTrueBatteryViewMode(mode: TrueBatteryViewMode) {
        _trueBatteryViewMode.value = mode
    }

    fun selectTrueBatterySort(sort: TrueBatterySortOption) {
        _trueBatterySort.value = sort
    }

    fun setTrueBatteryIncludeSystem(include: Boolean) {
        _trueBatteryIncludeSystem.value = include
    }

    fun setTrueBatterySearchQuery(query: String) {
        _trueBatterySearchQuery.value = query
    }

    fun selectTrueBatteryTrendGranularity(granularity: TrueBatteryTrendGranularity) {
        _trueBatteryTrendGranularity.value = granularity
    }

    fun requestShizukuPermission() {
        val ok = container.shizukuClient.requestPermission()
        refreshPermissionsSnapshot()
        if (!ok) {
            _statusBanner.value = "Shizuku service is not running. Start Shizuku first or grant permissions via ADB."
        }
    }

    fun setScreenTimeDisplayMode(mode: ScreenTimeDisplayMode) {
        viewModelScope.launch {
            container.screenTimeRepository.setDisplayMode(mode)
        }
    }

    fun setIncludePreInstallHistory(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.update { it.copy(includePreInstallHistory = enabled) }
        }
    }

    fun setHideSystemAppsScreenTime(enabled: Boolean) {
        viewModelScope.launch {
            settingsStore.update { it.copy(hideSystemAppsScreenTime = enabled) }
            weeklyAnalytics.invalidateCache()
            _refreshTick.value += 1
        }
    }

    fun refreshSealStatus() {
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                runCatching { container.aggregationEngine.getSealStatus() }.getOrNull()
            }
            if (status != null) {
                _sealStatus.value = status
            }
        }
    }

    fun sealOlderThanTenDaysNow(onComplete: ((com.example.domain.SealResult?) -> Unit)? = null) {
        if (_sealingRunning.value) return
        viewModelScope.launch {
            _sealingRunning.value = true
            try {
                val result = withContext(Dispatchers.IO) {
                    container.aggregationEngine.sealAggregatedDataOlderThanTenDays()
                }
                val status = withContext(Dispatchers.IO) {
                    runCatching { container.aggregationEngine.getSealStatus() }.getOrNull()
                }
                if (status != null) _sealStatus.value = status
                _refreshTick.value += 1
                weeklyAnalytics.invalidateCache()
                _statusBanner.value = if (result.totalNewlySealed > 0) {
                    "Sealed ${result.newlySealedAppRows} app and ${result.newlySealedDeviceRows} device row(s) older than 10 days (< ${result.cutoffDate})."
                } else {
                    "History older than 10 days (< ${result.cutoffDate}) is sealed and locked."
                }
                onComplete?.invoke(result)
            } catch (e: Exception) {
                _statusBanner.value = "Sealing failed: ${e.message ?: "unexpected error"}"
                onComplete?.invoke(null)
            } finally {
                _sealingRunning.value = false
            }
        }
    }

    fun triggerManualScreenTimeRecovery() {
        viewModelScope.launch {
            val result = container.screenTimeRecoveryEngine.runRecovery(reason = "manual")
            _refreshTick.value += 1
            weeklyAnalytics.invalidateCache()
            _statusBanner.value = result.lastError ?: result.lastSummary.ifBlank { "Screen-time recovery check finished." }
        }
    }

    fun recalculateEstimatesNow(onComplete: ((Int) -> Unit)? = null) {
        viewModelScope.launch {
            _estimationRunning.value = true
            try {
                val outcome = container.estimationCoordinator.recalculateNow(reason = "manual", forceFull = true)
                _refreshTick.value += 1
                weeklyAnalytics.invalidateCache()
                loadStorageStats()
                refreshSealStatus()
                _statusBanner.value = if (outcome.status.equals("ERROR", ignoreCase = true) || outcome.status.equals("FAILED", ignoreCase = true)) {
                    outcome.message.ifBlank { "Estimation failed." }
                } else {
                    outcome.message.ifBlank { "Estimates updated (${outcome.rowsWritten} rows, ${outcome.appsProfiled} apps)." }
                }
                onComplete?.invoke(outcome.rowsWritten)
            } finally {
                _estimationRunning.value = false
            }
        }
    }

    /**
     * Manual repair for current day through the latest 7 days (all within the 10-day open window).
     * Runs sanitization, raw->hourly aggregation, screen-time & OS network recovery,
     * estimation recalculation, unsealed M/H reconciliation, and daily rollups.
     * Never modifies sealed rows older than 10 days or overwrites measured (M) data.
     */
    fun repairLastSevenDays(onComplete: ((Boolean) -> Unit)? = null) {
        if (_repairRunning.value) return
        viewModelScope.launch {
            _repairRunning.value = true
            _estimationRunning.value = true
            val startedMs = System.currentTimeMillis()
            try {
                val nowMs = System.currentTimeMillis()
                val todayCal = java.util.Calendar.getInstance().apply {
                    timeInMillis = TimeAndFormatUtils.startOfLocalDay(nowMs)
                }
                val last7Dates = linkedSetOf<String>()
                for (offset in 6 downTo 0) {
                    val cal = (todayCal.clone() as java.util.Calendar).apply {
                        add(java.util.Calendar.DAY_OF_YEAR, -offset)
                    }
                    last7Dates.add(TimeAndFormatUtils.formatLocalDate(cal.timeInMillis))
                }
                val earliestDate = last7Dates.first()
                val latestDate = last7Dates.last()
                val windowStartMs = TimeAndFormatUtils.parseLocalDateStartMs(earliestDate)
                val lookbackMs = (nowMs - windowStartMs).coerceAtLeast(7L * 24L * 3_600_000L)

                val sealResult = withContext(Dispatchers.IO) {
                    runCatching { container.aggregationEngine.sealAggregatedDataOlderThanTenDays(nowMs = nowMs) }.getOrNull()
                }
                val sanitized = withContext(Dispatchers.IO) {
                    runCatching { container.aggregationEngine.sanitizeCorruptedHourlyAggregates() }.getOrDefault(0)
                }
                val aggregated = withContext(Dispatchers.IO) {
                    container.aggregationEngine.runAggregation()
                }
                val recoveryResult = container.screenTimeRecoveryEngine.runRecovery(
                    reason = "manual_7d_repair",
                    lookbackMs = lookbackMs,
                    nowMs = nowMs
                )
                val estimationOutcome = container.estimationCoordinator.recalculateNow(
                    reason = "manual_7d_repair",
                    forceFull = true
                )
                val reconciledHours = withContext(Dispatchers.IO) {
                    container.aggregationEngine.reconcileUnsealedRecoveredForDates(last7Dates, nowMs = nowMs)
                }
                withContext(Dispatchers.IO) {
                    for (date in last7Dates) {
                        container.aggregationEngine.rebuildDailyAggregateForDate(date)
                    }
                }

                bus.readOnlyRefreshHandler?.let { handler -> runCatching { handler.invoke() } }
                pullLatestBusIntoUi()
                loadStorageStats()
                refreshSealStatus()
                weeklyAnalytics.invalidateCache()
                _refreshTick.value += 1

                val durationMs = (System.currentTimeMillis() - startedMs).coerceAtLeast(0L)
                val hasError = !recoveryResult.lastError.isNullOrBlank() ||
                    estimationOutcome.status.equals("ERROR", ignoreCase = true) ||
                    estimationOutcome.status.equals("FAILED", ignoreCase = true)
                val statusMsg = buildString {
                    append("Repaired $earliestDate → $latestDate: ")
                    append("$aggregated session(s) aggregated, $reconciledHours hour(s) reconciled, ")
                    append("${estimationOutcome.rowsWritten} estimate row(s) updated")
                    if (sanitized > 0) append(", $sanitized row(s) sanitized")
                    if (sealResult != null && sealResult.totalNewlySealed > 0) {
                        append(", ${sealResult.totalNewlySealed} row(s) sealed (>10d)")
                    }
                    append(".")
                    if (!recoveryResult.lastError.isNullOrBlank()) {
                        append(" Recovery note: ${recoveryResult.lastError}")
                    }
                }
                _lastRepairSummary.value = statusMsg
                _statusBanner.value = statusMsg

                val report = OperationReportEntity(
                    type = OperationReportTypes.REPAIR,
                    createdAtMs = System.currentTimeMillis(),
                    status = if (hasError) OperationReportStatuses.WARNING else OperationReportStatuses.SUCCESS,
                    durationMs = durationMs,
                    title = "7-Day Repair ($earliestDate → $latestDate)",
                    summaryJson = org.json.JSONObject().apply {
                        put("startDate", earliestDate)
                        put("endDate", latestDate)
                        put("sanitizedRows", sanitized)
                        put("sessionsAggregated", aggregated)
                        put("hoursReconciled", reconciledHours)
                        put("rowsWritten", estimationOutcome.rowsWritten)
                        put("appsProfiled", estimationOutcome.appsProfiled)
                        put("note", statusMsg)
                    }.toString()
                )
                runCatching {
                    container.estimationRepository.saveOperationReport(report)
                    _lastOperationReport.value = report
                }
                onComplete?.invoke(!hasError)
            } catch (e: Exception) {
                val errMsg = "7-day repair failed: ${e.message ?: "unexpected error"}"
                _lastRepairSummary.value = errMsg
                _statusBanner.value = errMsg
                onComplete?.invoke(false)
            } finally {
                _estimationRunning.value = false
                _repairRunning.value = false
            }
        }
    }

    fun deleteEstimatedDataOnly(onComplete: ((Int) -> Unit)? = null) {
        viewModelScope.launch {
            val deleted = container.estimationRepository.deleteAllEstimatedData()
            val report = OperationReportEntity(
                type = OperationReportTypes.DELETE,
                createdAtMs = System.currentTimeMillis(),
                status = OperationReportStatuses.SUCCESS,
                durationMs = 0L,
                title = "Deleted estimated data ($deleted rows)",
                summaryJson = org.json.JSONObject().apply {
                    put("deletedRows", deleted)
                    put("tier", "estimated_only")
                    put("note", "Removed derived estimated rows and cached profiles. Measured and recovered data kept intact.")
                }.toString()
            )
            container.estimationRepository.saveOperationReport(report)
            _lastOperationReport.value = report
            loadStorageStats()
            _refreshTick.value += 1
            weeklyAnalytics.invalidateCache()
            _statusBanner.value = "Deleted $deleted estimated row(s). Measured & recovered data kept intact."
            onComplete?.invoke(deleted)
        }
    }

    fun deleteRecoveredDataOnly(onComplete: ((Int) -> Unit)? = null) {
        viewModelScope.launch {
            val deleted = container.screenTimeRecoveryEngine.deleteRecoveredDataOnly()
            val report = OperationReportEntity(
                type = OperationReportTypes.DELETE,
                createdAtMs = System.currentTimeMillis(),
                status = OperationReportStatuses.SUCCESS,
                durationMs = 0L,
                title = "Deleted recovered + estimated data ($deleted rows)",
                summaryJson = org.json.JSONObject().apply {
                    put("deletedRows", deleted)
                    put("tier", "recovered_and_estimated")
                    put("note", "Removed recovered screen-time and derived estimated rows. Measured data kept intact.")
                }.toString()
            )
            container.estimationRepository.saveOperationReport(report)
            _lastOperationReport.value = report
            loadStorageStats()
            _refreshTick.value += 1
            weeklyAnalytics.invalidateCache()
            _statusBanner.value = "Deleted $deleted recovered & estimated row(s). Measured data was kept intact."
            onComplete?.invoke(deleted)
        }
    }

    fun deleteEstimatedDataInRange(
        startDate: String,
        endDate: String,
        onComplete: ((Int) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val dateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")
            val rawStart = startDate.trim()
            val rawEnd = endDate.trim()
            if (!dateRegex.matches(rawStart) || !dateRegex.matches(rawEnd)) {
                _statusBanner.value = "Invalid date format. Use YYYY-MM-DD."
                return@launch
            }
            val loDate = minOf(rawStart, rawEnd)
            val hiDate = maxOf(rawStart, rawEnd)
            val rangeLabel = if (loDate == hiDate) loDate else "$loDate to $hiDate"
            val deleted = container.estimationRepository.deleteEstimatedDataInRange(loDate, hiDate)
            val remainingEst = db.estimationDao().countEstimatedHourlyApps() + db.estimationDao().countEstimatedHourlyDevices()
            if (remainingEst == 0) {
                db.estimationDao().deleteAllAppProfiles()
                db.estimationDao().deleteDeviceProfile()
            }
            val report = OperationReportEntity(
                type = OperationReportTypes.DELETE,
                createdAtMs = System.currentTimeMillis(),
                status = OperationReportStatuses.SUCCESS,
                durationMs = 0L,
                title = "Deleted estimated data ($deleted rows)",
                summaryJson = org.json.JSONObject().apply {
                    put("deletedRows", deleted)
                    put("tier", "estimated_only")
                    put("startDate", loDate)
                    put("endDate", hiDate)
                    put("note", "Removed derived estimated rows for $rangeLabel. Rows outside range, measured, and recovered data kept intact.")
                }.toString()
            )
            container.estimationRepository.saveOperationReport(report)
            _lastOperationReport.value = report
            loadStorageStats()
            _refreshTick.value += 1
            weeklyAnalytics.invalidateCache()
            _statusBanner.value = "Deleted $deleted estimated row(s) for $rangeLabel. Other dates, measured & recovered data kept intact."
            onComplete?.invoke(deleted)
        }
    }

    fun deleteRecoveredDataInRange(
        startDate: String,
        endDate: String,
        onComplete: ((Int) -> Unit)? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val dateRegex = Regex("^\\d{4}-\\d{2}-\\d{2}$")
            val rawStart = startDate.trim()
            val rawEnd = endDate.trim()
            if (!dateRegex.matches(rawStart) || !dateRegex.matches(rawEnd)) {
                _statusBanner.value = "Invalid date format. Use YYYY-MM-DD."
                return@launch
            }
            val loDate = minOf(rawStart, rawEnd)
            val hiDate = maxOf(rawStart, rawEnd)
            val rangeLabel = if (loDate == hiDate) loDate else "$loDate to $hiDate"
            val deleted = container.screenTimeRecoveryEngine.deleteRecoveredDataInRange(loDate, hiDate)
            val report = OperationReportEntity(
                type = OperationReportTypes.DELETE,
                createdAtMs = System.currentTimeMillis(),
                status = OperationReportStatuses.SUCCESS,
                durationMs = 0L,
                title = "Deleted recovered + estimated data ($deleted rows)",
                summaryJson = org.json.JSONObject().apply {
                    put("deletedRows", deleted)
                    put("tier", "recovered_and_estimated")
                    put("startDate", loDate)
                    put("endDate", hiDate)
                    put("note", "Removed recovered screen-time and derived estimated rows for $rangeLabel. Other dates & measured data kept intact.")
                }.toString()
            )
            container.estimationRepository.saveOperationReport(report)
            _lastOperationReport.value = report
            loadStorageStats()
            _refreshTick.value += 1
            weeklyAnalytics.invalidateCache()
            _statusBanner.value = "Deleted $deleted recovered & estimated row(s) for $rangeLabel. Other dates & measured data kept intact."
            onComplete?.invoke(deleted)
        }
    }

    suspend fun loadDeleteRowStats(): Map<String, com.example.ui.screens.settings.DeleteRowStats> =
        withContext(Dispatchers.IO) {
            val sqlDb = db.openHelper.readableDatabase
            fun countSpan(sql: String, args: Array<Any> = emptyArray()): com.example.ui.screens.settings.DeleteRowStats {
                return try {
                    sqlDb.query(androidx.sqlite.db.SimpleSQLiteQuery(sql, args)).use { c ->
                        if (c.moveToFirst()) {
                            com.example.ui.screens.settings.DeleteRowStats(
                                rowCount = c.getInt(0),
                                minDate = if (c.columnCount > 1 && !c.isNull(1)) c.getString(1) else null,
                                maxDate = if (c.columnCount > 2 && !c.isNull(2)) c.getString(2) else null
                            )
                        } else com.example.ui.screens.settings.DeleteRowStats(0)
                    }
                } catch (_: Exception) {
                    com.example.ui.screens.settings.DeleteRowStats(0)
                }
            }
            val app = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM hourly_app_aggregates")
            val scr = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM daily_aggregates")
            val bat = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM battery_sessions WHERE sessionType = 'DISCHARGING'")
            val bh = countSpan("SELECT COUNT(*) FROM battery_health_records")
            val tb = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM true_battery_hourly_app")
            val netDev = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM hourly_device_aggregates WHERE wifiRxBytes IS NOT NULL OR wifiTxBytes IS NOT NULL OR mobileRxBytes IS NOT NULL OR mobileTxBytes IS NOT NULL")
            val netLive = countSpan("SELECT COUNT(*) FROM monitoring_samples")
            val net = com.example.ui.screens.settings.DeleteRowStats(
                rowCount = netDev.rowCount + netLive.rowCount,
                minDate = netDev.minDate,
                maxDate = netDev.maxDate
            )
            val usb = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM usb_connection_events")
            val chg = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM battery_sessions WHERE sessionType = 'CHARGING'")
            val est = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM estimated_hourly_app")
            val rec = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM recovered_hourly_app_screen")
            val cov = countSpan("SELECT COUNT(*), MIN(localDate), MAX(localDate) FROM measured_coverage_hours")
            val allCount = app.rowCount + scr.rowCount + bat.rowCount + chg.rowCount + tb.rowCount + usb.rowCount + est.rowCount + rec.rowCount + netLive.rowCount + cov.rowCount
            val minD = listOfNotNull(app.minDate, scr.minDate, bat.minDate, rec.minDate, est.minDate, cov.minDate).minOrNull()
            val maxD = listOfNotNull(app.maxDate, scr.maxDate, bat.maxDate, rec.maxDate, est.maxDate, cov.maxDate).maxOrNull()
            mapOf(
                HistoryDeleteCategory.COMPLETE.name to com.example.ui.screens.settings.DeleteRowStats(allCount, minD, maxD)
            )
        }

    suspend fun computeDeleteDryRunCounts(
        target: com.example.ui.screens.settings.DeleteTarget,
        startDate: String,
        endDate: String
    ): List<Pair<String, Int>> = withContext(Dispatchers.IO) {
        val lo = minOf(startDate.trim(), endDate.trim())
        val hi = maxOf(startDate.trim(), endDate.trim())
        val startMs = runCatching { TimeAndFormatUtils.parseLocalDateStartMs(lo) }.getOrDefault(0L)
        val endMs = runCatching { TimeAndFormatUtils.parseLocalDateEndMs(hi) }.getOrDefault(Long.MAX_VALUE)
        val sqlDb = db.openHelper.readableDatabase
        fun qCount(sql: String, args: Array<Any> = emptyArray()): Int = try {
            sqlDb.query(androidx.sqlite.db.SimpleSQLiteQuery(sql, args)).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        } catch (_: Exception) {
            0
        }
        val dateArgs = arrayOf<Any>(lo, hi)
        val tsArgs = arrayOf<Any>(startMs, endMs)
        val netWinArgs = arrayOf<Any>(endMs, startMs)
        when (target) {
            is com.example.ui.screens.settings.DeleteTarget.Measured -> listOf(
                "Hourly app aggregates" to qCount("SELECT COUNT(*) FROM hourly_app_aggregates WHERE localDate BETWEEN ? AND ?", dateArgs),
                "Hourly device aggregates" to qCount("SELECT COUNT(*) FROM hourly_device_aggregates WHERE localDate BETWEEN ? AND ?", dateArgs),
                "Daily aggregates" to qCount("SELECT COUNT(*) FROM daily_aggregates WHERE localDate BETWEEN ? AND ?", dateArgs),
                "Battery sessions" to qCount("SELECT COUNT(*) FROM battery_sessions WHERE localDate BETWEEN ? AND ?", dateArgs),
                "True Battery rows" to qCount("SELECT COUNT(*) FROM true_battery_hourly_app WHERE localDate BETWEEN ? AND ?", dateArgs),
                "USB & power events" to (qCount("SELECT COUNT(*) FROM usb_connection_events WHERE localDate BETWEEN ? AND ?", dateArgs) + qCount("SELECT COUNT(*) FROM external_power_events WHERE localDate BETWEEN ? AND ?", dateArgs)),
                "Live network history buckets" to qCount("SELECT COUNT(*) FROM monitoring_samples WHERE intervalStartMs <= ? AND intervalEndMs >= ?", netWinArgs),
                "Recovered screen-time rows" to (qCount("SELECT COUNT(*) FROM recovered_hourly_app_screen WHERE localDate BETWEEN ? AND ?", dateArgs) + qCount("SELECT COUNT(*) FROM recovered_hourly_device_screen WHERE localDate BETWEEN ? AND ?", dateArgs) + qCount("SELECT COUNT(*) FROM recovered_daily_screen WHERE localDate BETWEEN ? AND ?", dateArgs)),
                "Measured coverage ledger" to qCount("SELECT COUNT(*) FROM measured_coverage_hours WHERE localDate BETWEEN ? AND ?", dateArgs),
                "Derived estimated rows" to (qCount("SELECT COUNT(*) FROM estimated_hourly_app WHERE localDate BETWEEN ? AND ?", dateArgs) + qCount("SELECT COUNT(*) FROM estimated_hourly_device WHERE localDate BETWEEN ? AND ?", dateArgs) + qCount("SELECT COUNT(*) FROM estimated_daily WHERE localDate BETWEEN ? AND ?", dateArgs))
            )
        }
    }

    fun setTrueBatteryEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val prev = settingsStore.getCurrent().trueBatteryEnabled
            settingsStore.update { it.copy(trueBatteryEnabled = enabled) }
            if (enabled && !prev) {
                // Fresh start from zero the moment True Battery is switched back ON (keeps SQLite history)
                withContext(Dispatchers.IO) {
                    container.trueBatteryCollector.calibrateFreshStart()
                }
                _statusBanner.value = "True Battery enabled with fresh baseline (saved history preserved)"
            } else if (!enabled) {
                withContext(Dispatchers.IO) {
                    container.trueBatteryCollector.onDisabledStateChanged()
                }
                _statusBanner.value = "True Battery paused (zero background polling)"
            }
            _refreshTick.value += 1
        }
    }

    fun calibrateTrueBatteryFreshStart() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                container.trueBatteryCollector.calibrateFreshStart()
            }
            _refreshTick.value += 1
            _statusBanner.value = "True Battery calibrated to fresh start (saved SQLite history kept)"
        }
    }

    fun refreshTrueBatteryStatsNow() {
        viewModelScope.launch {
            refreshPermissionsSnapshot()
            if (!settingsStore.getCurrent().trueBatteryEnabled) {
                _statusBanner.value = "True Battery is switched OFF. Turn it ON to resume collection."
                return@launch
            }
            val updated = withContext(Dispatchers.IO) {
                container.trueBatteryCollector.collectDeltaTick()
            }
            loadStorageStats()
            _refreshTick.value += 1
            val st = container.trueBatteryCollector.collectionState.value
            _statusBanner.value = when {
                updated && st.isBaselineWaitingNextTick ->
                    "True Battery baseline captured (${st.activeClassification}) • Tap Sync again in a few seconds"
                updated -> "True Battery stats synced (${st.activeClassification})"
                else -> st.lastErrorMessage ?: "True Battery Use status checked (${st.activeClassification})."
            }
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)

private data class Quintuple<A, B, C, D, E>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
    val fifth: E
)

private data class RankingDbBundle(
    val periodRows: List<AppUsageSummaryRow>,
    val todayRows: List<AppUsageSummaryRow>,
    val yesterdayRows: List<AppUsageSummaryRow>,
    val weeklyRows: List<AppUsageSummaryRow>,
    val allTimeRows: List<AppUsageSummaryRow>
)

data class AppDetail24hPatternUiState(
    val metric: UsageMetricFilter = UsageMetricFilter.TIME,
    val deviceProfile: MetricTwentyFourHourProfile = MetricTwentyFourHourProfile(),
    val overlay: App24hContributionOverlay? = null,
    val summary: SelectedApp24hAnalyticsSummary? = null,
    val availableDates: List<String> = emptyList()
)
