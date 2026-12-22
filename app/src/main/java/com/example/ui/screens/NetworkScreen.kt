package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.NetworkTotalsSource
import com.example.domain.AppNetworkSortBy
import com.example.domain.AppNetworkTransportFilter
import com.example.domain.IntervalAppUsageSummary
import com.example.domain.MobileDataCycleEngine
import com.example.domain.NetworkSessionLifecycleEngine
import com.example.domain.SpeedDisplayUnit
import com.example.domain.TimeAndFormatUtils
import com.example.monitoring.NetworkAndUsageStatsReader
import com.example.monitoring.PermissionChecker
import com.example.ui.components.AdvancedNetworkDisabledCard
import com.example.ui.components.AdvancedNetworkToggleCard
import com.example.ui.components.AppIconBadge
import com.example.ui.components.AppNetworkDetailDialog
import com.example.ui.components.BatteryProgressBar
import com.example.ui.components.DateRangeFilterBar
import com.example.ui.components.DualNetworkBarChart
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GlobalLegendInfoButton
import com.example.ui.components.GuruSegmentedBar
import com.example.ui.components.HistoryRetentionBannerCard
import com.example.ui.components.HistorySessionThresholdFilterCard
import com.example.ui.components.IntervalPopupTarget
import com.example.ui.components.IntervalSampleDetailDialog
import com.example.ui.components.NetworkAllowanceProjectionCard
import com.example.ui.components.NetworkOverviewHeroCard
import com.example.ui.components.NetworkPeriodInsightsCard
import com.example.ui.components.NetworkTransportAndTetheringCard
import com.example.ui.components.NetworkTransportTogglesCard
import com.example.ui.components.LegendDot
import com.example.ui.components.MetricTile
import com.example.ui.components.MonitoringHistoryTimeFilterBar
import com.example.ui.components.MonitoringSessionOverviewCard
import com.example.ui.components.NetworkSortOrderToggleButton
import com.example.ui.components.NetworkViewFilterBar
import com.example.ui.components.QualityTag
import com.example.ui.components.RegisterLegendContext
import com.example.ui.components.SectionHeader
import com.example.ui.components.SegmentedDonutChart
import com.example.ui.components.TelemetryCard
import com.example.ui.components.computeNetworkPeriodInsights
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.NetworkSortOption
import com.example.ui.viewmodel.SupremeViewModel

@Composable
fun NetworkScreen(
    viewModel: SupremeViewModel,
    onOpenAppDetail: (String) -> Unit,
    onOpenNetworkSession: (String) -> Unit,
    contentPadding: PaddingValues
) {
    val tc = LocalTelemetryColors.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val selectedPreset by viewModel.selectedPreset.collectAsStateWithLifecycle()
    val customStart by viewModel.customStartDate.collectAsStateWithLifecycle()
    val customEnd by viewModel.customEndDate.collectAsStateWithLifecycle()
    val activeRange by viewModel.activeDateRange.collectAsStateWithLifecycle()
    val dailyRows by viewModel.rangeDailyAggregates.collectAsStateWithLifecycle()
    val appRows by viewModel.rangeAppUsage.collectAsStateWithLifecycle()
    val last30 by viewModel.last30DaysAggregates.collectAsStateWithLifecycle()
    val cycleDailyRows by viewModel.cycleDailyAggregates.collectAsStateWithLifecycle()

    val networkViewFilter by viewModel.networkViewFilter.collectAsStateWithLifecycle()
    val networkListSortOrder by viewModel.networkListSortOrder.collectAsStateWithLifecycle()
    val historyTimeFilter by viewModel.historyTimeFilter.collectAsStateWithLifecycle()
    val historyCustomStartMs by viewModel.historyCustomStartMs.collectAsStateWithLifecycle()
    val historyCustomEndMs by viewModel.historyCustomEndMs.collectAsStateWithLifecycle()
    val historySessionOverviews by viewModel.historySessionOverviews.collectAsStateWithLifecycle()
    val selectedAppNetUid by viewModel.selectedAppNetworkUid.collectAsStateWithLifecycle()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var livePaneTab by rememberSaveable { mutableIntStateOf(0) }
    RegisterLegendContext(
        when (selectedTab) {
            0 -> LegendContext.NETWORK_OVERVIEW
            1 -> if (livePaneTab == 1) LegendContext.NETWORK_LIVE_APPS else LegendContext.NETWORK_LIVE_SPEED
            2 -> LegendContext.NETWORK_HISTORY
            else -> LegendContext.NETWORK_SIGNAL
        }
    )
    var selectedIntervalIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var expandedLiveGroupKeys by rememberSaveable { mutableStateOf<Set<Int>>(emptySet()) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var includeSystem by rememberSaveable { mutableStateOf(true) }
    var sortOptName by rememberSaveable { mutableStateOf(NetworkSortOption.TOTAL.name) }
    val sortOpt = remember(sortOptName) {
        NetworkSortOption.entries.firstOrNull { it.name == sortOptName } ?: NetworkSortOption.TOTAL
    }
    var showAllowanceDialog by remember { mutableStateOf(false) }
    var showLocationRationaleDialog by remember { mutableStateOf(false) }
    var showPhoneRationaleDialog by remember { mutableStateOf(false) }
    var livePopupTarget by remember { mutableStateOf<IntervalPopupTarget?>(null) }
    var livePopupApps by remember { mutableStateOf<List<IntervalAppUsageSummary>>(emptyList()) }
    var livePopupLoading by remember { mutableStateOf(false) }

    LaunchedEffect(livePopupTarget, networkViewFilter) {
        val t = livePopupTarget
        if (t == null) {
            livePopupApps = emptyList()
            livePopupLoading = false
        } else {
            livePopupLoading = true
            livePopupApps = viewModel.loadTopAppsForIntervalPopup(
                sessionId = t.sessionId,
                startMs = t.startMs,
                endMs = t.endMs,
                viewFilter = networkViewFilter
            )
            livePopupLoading = false
        }
    }

    val speedUnit = remember(settings.advancedNetworkSpeedUnit) {
        SpeedDisplayUnit.fromKey(settings.advancedNetworkSpeedUnit)
    }

    // Collect overview-only liveNet only when on Overview tab, and Live sub-pane flows only when on that sub-pane
    val overviewLiveNet = if (selectedTab == 0) {
        viewModel.liveNetwork.collectAsStateWithLifecycle().value
    } else null

    val liveGroupingUiState = if (selectedTab == 1 && livePaneTab == 0 && settings.advancedNetworkMonitoringEnabled) {
        viewModel.liveGroupingUiState.collectAsStateWithLifecycle().value
    } else SupremeViewModel.LiveGroupingUiState()

    val needLiveAppAnalytics = selectedTab == 1 && (livePaneTab == 1 || selectedAppNetUid != null) && settings.advancedNetworkMonitoringEnabled
    val appNetworkBundle = if (needLiveAppAnalytics) {
        viewModel.appNetworkBundle.collectAsStateWithLifecycle().value
    } else com.example.domain.AppNetworkAnalyticsBundle()
    val liveAppNetSessionStartMs = if (needLiveAppAnalytics) {
        viewModel.liveAppNetSessionStartMs.collectAsStateWithLifecycle().value
    } else 0L
    val appNetTransportFilter = if (needLiveAppAnalytics) {
        viewModel.appNetTransportFilter.collectAsStateWithLifecycle().value
    } else AppNetworkTransportFilter.ALL
    val appNetSortBy = if (needLiveAppAnalytics) {
        viewModel.appNetSortBy.collectAsStateWithLifecycle().value
    } else AppNetworkSortBy.TOTAL
    val appNetIncludeSystem = if (needLiveAppAnalytics) {
        viewModel.appNetIncludeSystem.collectAsStateWithLifecycle().value
    } else true
    val appNetSearchQuery = if (needLiveAppAnalytics) {
        viewModel.appNetSearchQuery.collectAsStateWithLifecycle().value
    } else ""
    val appNetStatsAvailable = if (needLiveAppAnalytics) {
        viewModel.appNetStatsAvailable.collectAsStateWithLifecycle().value
    } else true
    val appNetLoading = if (needLiveAppAnalytics) {
        viewModel.appNetLoading.collectAsStateWithLifecycle().value
    } else false

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshAdvancedSignalNow()
    }

    val phonePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshAdvancedSignalNow()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionsSnapshot()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = selectedTab != 0 && selectedAppNetUid == null) {
        selectedTab = 0
    }

    val overviewListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val liveListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val historyListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val signalListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val activeListState = when (selectedTab) {
        0 -> overviewListState
        1 -> liveListState
        2 -> historyListState
        else -> signalListState
    }

    val todayOnly = activeRange.startDate == TimeAndFormatUtils.todayLocalDate() &&
        activeRange.endDate == TimeAndFormatUtils.todayLocalDate()
    val todayDailyRow = dailyRows.firstOrNull { it.localDate == TimeAndFormatUtils.todayLocalDate() }
    val liveSnapshotAvailable = overviewLiveNet?.statsAvailable == true
    val wifiDailySource = todayDailyRow?.wifiNetworkTotalsSource
        ?: todayDailyRow?.networkTotalsSource ?: NetworkTotalsSource.HOURLY_ROLLUP
    val mobileDailySource = todayDailyRow?.mobileNetworkTotalsSource
        ?: todayDailyRow?.networkTotalsSource ?: NetworkTotalsSource.HOURLY_ROLLUP
    fun useLiveTransportToday(
        deviceSummaryAvailable: Boolean,
        liveValueAvailable: Boolean,
        dailySource: String,
        dailyValueMissing: Boolean
    ): Boolean {
        if (!todayOnly || !liveSnapshotAvailable || !liveValueAvailable) return false
        if (deviceSummaryAvailable) return true
        // Keep a prior whole-device snapshot when the OS temporarily exposes only UID fallback.
        if ((dailySource == NetworkTotalsSource.OS_DEVICE_SUMMARY ||
                dailySource == NetworkTotalsSource.OS_MIXED_SUMMARY) && !dailyValueMissing
        ) return false
        return true
    }
    val useLiveWifiToday = useLiveTransportToday(
        overviewLiveNet?.wifiDeviceSummaryAvailable == true,
        overviewLiveNet?.todayWifiRxBytes != null || overviewLiveNet?.todayWifiTxBytes != null,
        wifiDailySource,
        todayDailyRow?.wifiRxBytes == null && todayDailyRow?.wifiTxBytes == null
    )
    val useLiveMobileToday = useLiveTransportToday(
        overviewLiveNet?.mobileDeviceSummaryAvailable == true,
        overviewLiveNet?.todayMobileRxBytes != null || overviewLiveNet?.todayMobileTxBytes != null,
        mobileDailySource,
        todayDailyRow?.mobileRxBytes == null && todayDailyRow?.mobileTxBytes == null
    )

    val wifiRx = if (useLiveWifiToday) overviewLiveNet?.todayWifiRxBytes
        else dailyRows.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            ?: overviewLiveNet?.todayWifiRxBytes
    val wifiTx = if (useLiveWifiToday) overviewLiveNet?.todayWifiTxBytes
        else dailyRows.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            ?: overviewLiveNet?.todayWifiTxBytes
    val mobRx = if (useLiveMobileToday) overviewLiveNet?.todayMobileRxBytes
        else dailyRows.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            ?: overviewLiveNet?.todayMobileRxBytes
    val mobTx = if (useLiveMobileToday) overviewLiveNet?.todayMobileTxBytes
        else dailyRows.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            ?: overviewLiveNet?.todayMobileTxBytes

    // UID_TETHERING is a subset of the whole-device transport totals, never a third transport.
    val tetherRow = remember(appRows) {
        appRows.firstOrNull { it.packageName == NetworkAndUsageStatsReader.PKG_TETHERING }
    }
    val rawTetherWifiRx = if (useLiveWifiToday) overviewLiveNet?.todayTetheringWifiRxBytes ?: 0L else tetherRow?.wifiRxBytes ?: 0L
    val rawTetherWifiTx = if (useLiveWifiToday) overviewLiveNet?.todayTetheringWifiTxBytes ?: 0L else tetherRow?.wifiTxBytes ?: 0L
    val rawTetherMobRx = if (useLiveMobileToday) overviewLiveNet?.todayTetheringMobileRxBytes ?: 0L else tetherRow?.mobileRxBytes ?: 0L
    val rawTetherMobTx = if (useLiveMobileToday) overviewLiveNet?.todayTetheringMobileTxBytes ?: 0L else tetherRow?.mobileTxBytes ?: 0L
    val tetherWifiRx = if (wifiRx != null) rawTetherWifiRx.coerceIn(0L, wifiRx.coerceAtLeast(0L)) else rawTetherWifiRx.coerceAtLeast(0L)
    val tetherWifiTx = if (wifiTx != null) rawTetherWifiTx.coerceIn(0L, wifiTx.coerceAtLeast(0L)) else rawTetherWifiTx.coerceAtLeast(0L)
    val tetherMobRx = if (mobRx != null) rawTetherMobRx.coerceIn(0L, mobRx.coerceAtLeast(0L)) else rawTetherMobRx.coerceAtLeast(0L)
    val tetherMobTx = if (mobTx != null) rawTetherMobTx.coerceIn(0L, mobTx.coerceAtLeast(0L)) else rawTetherMobTx.coerceAtLeast(0L)
    val totalTethering = tetherWifiRx + tetherWifiTx + tetherMobRx + tetherMobTx

    val totalRx = if (wifiRx == null && mobRx == null) null else (wifiRx ?: 0L) + (mobRx ?: 0L)
    val totalTx = if (wifiTx == null && mobTx == null) null else (wifiTx ?: 0L) + (mobTx ?: 0L)
    val totalWifi = if (wifiRx == null && wifiTx == null) null else (wifiRx ?: 0L) + (wifiTx ?: 0L)
    val totalMobile = if (mobRx == null && mobTx == null) null else (mobRx ?: 0L) + (mobTx ?: 0L)
    val combined = if (totalWifi == null && totalMobile == null) null else (totalWifi ?: 0L) + (totalMobile ?: 0L)

    val sessionsInActiveRange = remember(historySessionOverviews, activeRange.startDate, activeRange.endDate) {
        val startMs = runCatching { TimeAndFormatUtils.parseLocalDateStartMs(activeRange.startDate) }.getOrDefault(0L)
        val endMs = runCatching { TimeAndFormatUtils.parseLocalDateEndMs(activeRange.endDate) }.getOrDefault(Long.MAX_VALUE)
        historySessionOverviews.filter { sess ->
            val sEnd = sess.endTimeMs ?: System.currentTimeMillis()
            sEnd >= startMs && sess.startTimeMs <= endMs
        }
    }
    val periodInsights = remember(
        dailyRows, last30, activeRange.startDate, activeRange.endDate, combined, totalRx, totalTx, sessionsInActiveRange
    ) {
        computeNetworkPeriodInsights(
            dailyRows = dailyRows,
            last30Rows = last30,
            rangeStartDate = activeRange.startDate,
            rangeEndDate = activeRange.endDate,
            rangeCombinedBytes = combined,
            rangeRxBytes = totalRx,
            rangeTxBytes = totalTx,
            sessionsInRange = sessionsInActiveRange
        )
    }

    val billingCycleWindow = remember(settings.billingCycleStartDay) {
        MobileDataCycleEngine.resolveBillingCycleWindow(settings.billingCycleStartDay)
    }
    val liveTodayMobileBytes = remember(todayOnly, mobRx, mobTx) {
        if (todayOnly && (mobRx != null || mobTx != null)) {
            (mobRx ?: 0L).coerceAtLeast(0L) + (mobTx ?: 0L).coerceAtLeast(0L)
        } else null
    }
    val monthlyMobileUsed = remember(cycleDailyRows, billingCycleWindow, liveTodayMobileBytes) {
        MobileDataCycleEngine.computeCycleMobileBytes(
            dailyRows = cycleDailyRows,
            cycle = billingCycleWindow,
            todayDate = TimeAndFormatUtils.todayLocalDate(),
            liveTodayMobileBytes = liveTodayMobileBytes
        )
    }
    val filteredHistorySessionOverviews = remember(historySessionOverviews, settings.historySessionMinThresholdBytes) {
        MobileDataCycleEngine.filterSessionsByMinBytes(
            sessions = historySessionOverviews,
            minThresholdBytes = settings.historySessionMinThresholdBytes
        )
    }
    val retentionLabel = NetworkSessionLifecycleEngine.formatRetentionLabel(settings.liveNetworkRetentionDays)

    val filteredApps = remember(appRows, searchQuery, includeSystem, sortOpt) {
        val base = appRows.filter { row ->
            val sysOk = includeSystem || row.isSystemApp != true
            val hasNet = row.wifiRxBytes != null || row.wifiTxBytes != null ||
                row.mobileRxBytes != null || row.mobileTxBytes != null
            val label = row.appName ?: viewModel.getAppLabel(row.packageName)
            val match = searchQuery.isBlank() || label.contains(searchQuery, ignoreCase = true)
            sysOk && hasNet && match
        }
        when (sortOpt) {
            NetworkSortOption.TOTAL -> base.sortedByDescending {
                (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) + (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L)
            }
            NetworkSortOption.DOWNLOAD -> base.sortedByDescending { (it.wifiRxBytes ?: 0L) + (it.mobileRxBytes ?: 0L) }
            NetworkSortOption.UPLOAD -> base.sortedByDescending { (it.wifiTxBytes ?: 0L) + (it.mobileTxBytes ?: 0L) }
            NetworkSortOption.WIFI -> base.sortedByDescending { (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) }
            NetworkSortOption.MOBILE -> base.sortedByDescending { (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L) }
        }
    }

    val maxAdvItemBytes = remember(appNetworkBundle, appNetTransportFilter, appNetSortBy) {
        appNetworkBundle.items.maxOfOrNull { item ->
            when (appNetTransportFilter) {
                AppNetworkTransportFilter.ALL -> when (appNetSortBy) {
                    AppNetworkSortBy.TOTAL -> item.combinedTotalBytes
                    AppNetworkSortBy.MOBILE -> item.mobileTotalBytes
                    AppNetworkSortBy.WIFI -> item.wifiTotalBytes
                    AppNetworkSortBy.DOWNLOAD -> item.downloadTotalBytes
                    AppNetworkSortBy.UPLOAD -> item.uploadTotalBytes
                }
                AppNetworkTransportFilter.MOBILE -> when (appNetSortBy) {
                    AppNetworkSortBy.DOWNLOAD -> item.mobileRxBytes
                    AppNetworkSortBy.UPLOAD -> item.mobileTxBytes
                    else -> item.mobileTotalBytes
                }
                AppNetworkTransportFilter.WIFI -> when (appNetSortBy) {
                    AppNetworkSortBy.DOWNLOAD -> item.wifiRxBytes
                    AppNetworkSortBy.UPLOAD -> item.wifiTxBytes
                    else -> item.wifiTotalBytes
                }
            }
        }?.coerceAtLeast(1L) ?: 1L
    }

    LazyColumn(
        state = activeListState,
        modifier = Modifier.fillMaxSize().testTag("network_screen_list"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "network_header_tabs") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    title = "Network Analytics",
                    subtitle = when (selectedTab) {
                        0 -> "${activeRange.startDate} to ${activeRange.endDate}"
                        1 -> if (settings.advancedNetworkMonitoringEnabled) {
                            "Live speed, adaptive intervals & session app analytics"
                        } else {
                            "Advanced Live Monitoring OFF"
                        }
                        2 -> "${filteredHistorySessionOverviews.size}/${historySessionOverviews.size} session(s) • $retentionLabel rolling history"
                        else -> if (settings.advancedNetworkMonitoringEnabled) {
                            "Wi-Fi & cellular signal diagnostics"
                        } else {
                            "Signal Analyzer OFF"
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    NetworkHeaderConnectionTag(viewModel = viewModel)
                    GlobalLegendInfoButton()
                }
            }
            Spacer(Modifier.height(10.dp))
            GuruSegmentedBar(
                items = listOf("Overview", "Live", "History", "Signal"),
                selectedIndex = selectedTab.coerceIn(0, 3),
                onSelect = { selectedTab = it },
                testTags = listOf(
                    "network_tab_overview",
                    "network_tab_live",
                    "network_tab_history",
                    "network_tab_signal"
                ),
                activeColor = tc.cyan
            )
        }

        when (selectedTab) {
            0 -> {
                // OVERVIEW TAB — Preserves existing NetworkScreen cards with independent Wi-Fi / Mobile Data toggles
                item(key = "overview_transport_toggles") {
                    NetworkTransportTogglesCard(
                        wifiEnabled = settings.networkMonitorWifiEnabled,
                        mobileEnabled = settings.networkMonitorMobileEnabled,
                        onToggleWifi = viewModel::setNetworkMonitorWifiEnabled,
                        onToggleMobile = viewModel::setNetworkMonitorMobileEnabled
                    )
                }

                item(key = "overview_session_status", contentType = "status_card") {
                    LiveSessionStatusSection(
                        viewModel = viewModel,
                        masterEnabled = settings.networkMonitorWifiEnabled || settings.networkMonitorMobileEnabled
                    )
                }

                item(key = "overview_quality_summary", contentType = "quality_card") {
                    LiveOverviewQualitySection(
                        viewModel = viewModel,
                        masterEnabled = settings.networkMonitorWifiEnabled || settings.networkMonitorMobileEnabled,
                        speedUnit = speedUnit,
                        onOpenLiveSpeed = { selectedTab = 1 },
                        onOpenSignal = { selectedTab = 3 }
                    )
                }

                item(key = "overview_date_filter") {
                    val earliestNetworkDate = remember(last30, dailyRows, settings.installEpochMs) {
                        val today = TimeAndFormatUtils.todayLocalDate()
                        buildList {
                            last30.minOfOrNull { it.localDate }?.let { add(it) }
                            dailyRows.minOfOrNull { it.localDate }?.let { add(it) }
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
                        earliestDate = earliestNetworkDate
                    )
                }

                item(key = "overview_hero_summary") {
                    NetworkOverviewHeroCard(
                        combinedBytes = combined,
                        totalRxBytes = totalRx,
                        totalTxBytes = totalTx,
                        totalWifiBytes = totalWifi,
                        totalMobileBytes = totalMobile,
                        totalTetheringBytes = totalTethering,
                        isConnected = overviewLiveNet?.isConnected == true,
                        connectionType = overviewLiveNet?.connectionType ?: "Offline",
                        isMetered = overviewLiveNet?.isMetered == true,
                        priorDeltaPct = periodInsights.priorDeltaPct
                    )
                }

                item(key = "overview_transport_tethering") {
                    NetworkTransportAndTetheringCard(
                        wifiRx = wifiRx,
                        wifiTx = wifiTx,
                        mobRx = mobRx,
                        mobTx = mobTx,
                        tetherWifiRx = tetherWifiRx,
                        tetherWifiTx = tetherWifiTx,
                        tetherMobRx = tetherMobRx,
                        tetherMobTx = tetherMobTx,
                        combinedTotal = combined
                    )
                }

                item(key = "overview_period_insights") {
                    NetworkPeriodInsightsCard(
                        insights = periodInsights,
                        retentionDays = settings.liveNetworkRetentionDays
                    )
                }

                item(key = "overview_comparison_chart") {
                    TelemetryCard {
                        Text("Wi-Fi vs Mobile Timeline", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Daily OS-reported NetworkStatsManager totals (includes Hotspot & Tethering; no VPN interception).",
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            val slices = buildList {
                                add(tc.wifi to (totalWifi?.toDouble() ?: 0.0))
                                add(tc.mobile to (totalMobile?.toDouble() ?: 0.0))
                            }
                            SegmentedDonutChart(
                                slices = slices,
                                centerPrimary = TimeAndFormatUtils.formatBytes(combined),
                                centerSecondary = "total"
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                LegendDot(tc.wifi, "Wi-Fi: ${TimeAndFormatUtils.formatBytes(totalWifi)}")
                                LegendDot(tc.mobile, "Mobile: ${TimeAndFormatUtils.formatBytes(totalMobile)}")
                                if (totalTethering > 0L) {
                                    Text(
                                        text = "Hotspot ${TimeAndFormatUtils.formatBytes(totalTethering)} is included above, not added again.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = tc.textMuted
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        val sortedDays = dailyRows.sortedBy { it.localDate }
                        DualNetworkBarChart(
                            labels = sortedDays.map { it.localDate.takeLast(5) },
                            wifiBytes = sortedDays.map { (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) },
                            mobileBytes = sortedDays.map { (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L) }
                        )
                    }
                }

                item(key = "overview_mobile_allowance") {
                    val relWarnLabel = if (settings.mobileRelativeWarningEnabled) {
                        val sideLabel = if (settings.mobileRelativeWarningSide.equals(MobileDataCycleEngine.SIDE_LEFT, ignoreCase = true)) "Left" else "Right"
                        "Side alert every ${settings.mobileRelativeWarningStepMb} MB • $sideLabel"
                    } else null
                    NetworkAllowanceProjectionCard(
                        monthlyMobileUsed = monthlyMobileUsed,
                        allowanceGb = settings.monthlyDataAllowanceGb,
                        billingCycleStartDay = settings.billingCycleStartDay,
                        warningPct = settings.mobileDataWarningPct,
                        dailyAlertMb = settings.dailyDataAlertMb,
                        onEditAllowance = { showAllowanceDialog = true },
                        cycle = billingCycleWindow,
                        relativeWarningStatus = relWarnLabel
                    )
                }

                item(key = "overview_per_app_header") {
                    SectionHeader(title = "Per-Application Network Usage")
                    Spacer(Modifier.height(8.dp))
                    TelemetryCard(contentPadding = PaddingValues(12.dp)) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            placeholder = { Text("Search apps…") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Include system apps", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = includeSystem, onCheckedChange = { includeSystem = it })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            NetworkSortOption.entries.forEach { opt ->
                                FilterChip(
                                    selected = sortOpt == opt,
                                    onClick = { sortOptName = opt.name },
                                    label = { Text(opt.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }

                if (filteredApps.isEmpty()) {
                    item(key = "overview_per_app_empty") {
                        TelemetryCard {
                            EmptyTelemetryState(
                                icon = Icons.Filled.DataUsage,
                                title = if (overviewLiveNet?.statsAvailable != false) "No App Traffic In Period" else "Usage Access Required for Per-App Network",
                                subtitle = if (overviewLiveNet?.statsAvailable != false) {
                                    "Per-application Wi-Fi & mobile data will appear as traffic is recorded."
                                } else {
                                    "Grant Usage Access in Settings so Android NetworkStatsManager can report per-UID network usage."
                                }
                            )
                        }
                    }
                } else {
                    val maxBytes = filteredApps.maxOfOrNull {
                        (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) + (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L)
                    }?.coerceAtLeast(1L) ?: 1L

                    val totalAppSum = filteredApps.sumOf {
                        (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) + (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L)
                    }.coerceAtLeast(1L)

                    items(
                        items = filteredApps,
                        key = { "overview_${it.packageName}" },
                        contentType = { "overview_app_item" }
                    ) { app ->
                        val isTether = app.packageName == NetworkAndUsageStatsReader.PKG_TETHERING
                        val label = app.appName ?: viewModel.getAppLabel(app.packageName)
                        val iconDrawable = remember(app.packageName) {
                            if (NetworkAndUsageStatsReader.isVirtualSystemPackage(app.packageName)) null
                            else viewModel.getAppIcon(app.packageName)
                        }
                        val appWifi = (app.wifiRxBytes ?: 0L) + (app.wifiTxBytes ?: 0L)
                        val appMob = (app.mobileRxBytes ?: 0L) + (app.mobileTxBytes ?: 0L)
                        val appTot = appWifi + appMob
                        val relFrac = (appTot.toFloat() / maxBytes.toFloat()).coerceIn(0f, 1f)
                        val sharePct = ((appTot * 100.0) / totalAppSum.toDouble()).toInt().coerceIn(0, 100)
                        val accent = when {
                            isTether -> tc.amber
                            appWifi >= appMob -> tc.wifi
                            else -> tc.mobile
                        }
                        TelemetryCard(
                            onClick = { onOpenAppDetail(app.packageName) },
                            contentPadding = PaddingValues(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AppIconBadge(iconDrawable, label)
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            modifier = Modifier.weight(1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (isTether) {
                                                QualityTag(text = "Tether", accent = tc.amber)
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = TimeAndFormatUtils.formatBytes(appTot),
                                                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                                                color = if (isTether) tc.amber else tc.networkTotal
                                            )
                                            Text(
                                                text = "$sharePct% share",
                                                style = MonoValueSmall.copy(fontSize = 9.5.sp),
                                                color = tc.textMuted
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    BatteryProgressBar(fraction = relFrac, accent = accent, heightDp = 4)
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        text = "Wi-Fi ${TimeAndFormatUtils.formatBytes(appWifi)} (↓${TimeAndFormatUtils.formatBytes(app.wifiRxBytes)} ↑${TimeAndFormatUtils.formatBytes(app.wifiTxBytes)})",
                                        style = MonoValueSmall.copy(fontSize = 11.sp),
                                        color = tc.wifi
                                    )
                                    Text(
                                        text = "Mobile ${TimeAndFormatUtils.formatBytes(appMob)} (↓${TimeAndFormatUtils.formatBytes(app.mobileRxBytes)} ↑${TimeAndFormatUtils.formatBytes(app.mobileTxBytes)})",
                                        style = MonoValueSmall.copy(fontSize = 11.sp),
                                        color = tc.mobile
                                    )
                                }
                                Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = tc.textMuted, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            1 -> {
                networkLiveTabItems(
                    viewModel = viewModel,
                    settings = settings,
                    speedUnit = speedUnit,
                    context = context,
                    livePaneTab = livePaneTab,
                    onSelectLivePaneTab = { livePaneTab = it },
                    selectedIntervalIndex = selectedIntervalIndex,
                    onSelectInterval = { selectedIntervalIndex = it },
                    onInspectPopup = { target -> livePopupTarget = target },
                    expandedLiveGroupKeys = expandedLiveGroupKeys,
                    onToggleExpandGroup = { grpIdx ->
                        expandedLiveGroupKeys = if (grpIdx in expandedLiveGroupKeys) {
                            expandedLiveGroupKeys - grpIdx
                        } else {
                            expandedLiveGroupKeys + grpIdx
                        }
                    },
                    networkViewFilter = networkViewFilter,
                    networkListSortOrder = networkListSortOrder,
                    liveGroupingUiState = liveGroupingUiState,
                    appNetStatsAvailable = appNetStatsAvailable,
                    appNetLoading = appNetLoading,
                    appNetTransportFilter = appNetTransportFilter,
                    appNetSortBy = appNetSortBy,
                    appNetIncludeSystem = appNetIncludeSystem,
                    appNetSearchQuery = appNetSearchQuery,
                    liveAppNetSessionStartMs = liveAppNetSessionStartMs,
                    appNetworkBundleItems = appNetworkBundle.items,
                    appNetworkBundle = appNetworkBundle,
                    maxAdvItemBytes = maxAdvItemBytes
                )
            }

            2 -> {
                // HISTORY TAB — Strictly accessible even when Master Advanced Network Monitoring is OFF
                item(key = "history_retention_banner") {
                    HistoryRetentionBannerCard(
                        onPruneNow = viewModel::pruneSevenDayMonitoringHistoryNow,
                        retentionDays = settings.liveNetworkRetentionDays,
                        onChangeRetentionDays = viewModel::setLiveNetworkRetentionDays
                    )
                }
                item(key = "history_view_filter") {
                    NetworkViewFilterBar(
                        selected = networkViewFilter,
                        onSelect = viewModel::setNetworkViewFilter,
                        tagPrefix = "history_view_filter"
                    )
                }
                item(key = "history_time_filter") {
                    MonitoringHistoryTimeFilterBar(
                        selectedFilter = historyTimeFilter,
                        customStartMs = historyCustomStartMs,
                        customEndMs = historyCustomEndMs,
                        onSelectFilter = viewModel::setHistoryTimeFilter,
                        onApplyCustomWindow = viewModel::applyCustomHistoryWindow,
                        retentionDays = settings.liveNetworkRetentionDays
                    )
                }
                item(key = "history_threshold_filter") {
                    HistorySessionThresholdFilterCard(
                        minThresholdBytes = settings.historySessionMinThresholdBytes,
                        totalSessionCount = historySessionOverviews.size,
                        visibleSessionCount = filteredHistorySessionOverviews.size,
                        onChangeThresholdBytes = viewModel::setHistorySessionMinThresholdBytes
                    )
                }
                item(key = "history_section_header") {
                    val hiddenByThreshold = (historySessionOverviews.size - filteredHistorySessionOverviews.size).coerceAtLeast(0)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SectionHeader(
                            title = "Monitoring Sessions (${filteredHistorySessionOverviews.size})",
                            subtitle = buildString {
                                append("${networkViewFilter.label} view • ${historyTimeFilter.label}")
                                if (hiddenByThreshold > 0) append(" • $hiddenByThreshold hidden")
                                append(" • Tap any session for details")
                            },
                            modifier = Modifier.weight(1f)
                        )
                        NetworkSortOrderToggleButton(
                            sortOrder = networkListSortOrder,
                            onToggle = { viewModel.setNetworkListSortOrder(networkListSortOrder.toggled()) },
                            testTag = "history_session_sort_toggle"
                        )
                    }
                }
                if (filteredHistorySessionOverviews.isEmpty()) {
                    item(key = "history_empty") {
                        val hasHidden = historySessionOverviews.isNotEmpty() && settings.historySessionMinThresholdBytes > 0L
                        TelemetryCard {
                            EmptyTelemetryState(
                                icon = Icons.Filled.DataUsage,
                                title = if (hasHidden) "All Sessions Below Threshold" else "No Recorded Sessions in Window",
                                subtitle = if (hasHidden) {
                                    "${historySessionOverviews.size} session(s) are hidden because they are below ${MobileDataCycleEngine.formatThresholdChipLabel(settings.historySessionMinThresholdBytes)}."
                                } else {
                                    "Enable Advanced Network Monitoring to record continuous multi-transport sessions in 1-minute buckets for up to $retentionLabel."
                                }
                            )
                        }
                    }
                } else {
                    items(
                        items = filteredHistorySessionOverviews,
                        key = { "hist_sess_${it.sessionId}" }
                    ) { overview ->
                        MonitoringSessionOverviewCard(
                            overview = overview,
                            unit = speedUnit,
                            onClick = { onOpenNetworkSession(overview.sessionId) }
                        )
                    }
                }
            }

            else -> {
                // SIGNAL ANALYZER TAB
                if (!settings.networkMonitorWifiEnabled && !settings.networkMonitorMobileEnabled) {
                    item(key = "signal_disabled") {
                        NetworkTransportTogglesCard(
                            wifiEnabled = settings.networkMonitorWifiEnabled,
                            mobileEnabled = settings.networkMonitorMobileEnabled,
                            onToggleWifi = viewModel::setNetworkMonitorWifiEnabled,
                            onToggleMobile = viewModel::setNetworkMonitorMobileEnabled
                        )
                    }
                } else {
                    item(key = "signal_analyzer", contentType = "signal_analyzer") {
                        LiveSignalTabSection(
                            viewModel = viewModel,
                            context = context,
                            onShowLocationRationale = { showLocationRationaleDialog = true },
                            onShowPhoneRationale = { showPhoneRationaleDialog = true }
                        )
                    }
                }
            }
        }
    }

    // Selected App Network Detail Modal
    val detailItem = remember(selectedAppNetUid, appNetworkBundle) {
        selectedAppNetUid?.let { uid -> appNetworkBundle.items.firstOrNull { it.uid == uid } }
    }
    if (detailItem != null && settings.advancedNetworkMonitoringEnabled) {
        AppNetworkDetailDialog(
            item = detailItem,
            sessionStartMs = liveAppNetSessionStartMs,
            iconDrawable = detailItem.primaryPackageName.takeUnless { it.startsWith("system.uid.") }
                ?.let { viewModel.getAppIcon(it) },
            onOpenFullAppScreen = { pkg ->
                viewModel.closeAppNetworkDetail()
                onOpenAppDetail(pkg)
            },
            onDismiss = viewModel::closeAppNetworkDetail
        )
    }

    livePopupTarget?.let { target ->
        IntervalSampleDetailDialog(
            target = target,
            viewFilter = networkViewFilter,
            unit = speedUnit,
            topApps = livePopupApps,
            loadingApps = livePopupLoading,
            getAppIcon = viewModel::getAppIcon,
            onOpenAppDetail = { pkg ->
                livePopupTarget = null
                onOpenAppDetail(pkg)
            },
            onDismiss = { livePopupTarget = null }
        )
    }

    // Pre-request Location Permission Rationale Dialog
    if (showLocationRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showLocationRationaleDialog = false },
            title = { Text("Location Permission for Wi-Fi SSID") },
            text = {
                Text(
                    "Android restricts reading the connected Wi-Fi network name (SSID) unless Fine & Coarse Location permissions are granted. Supreme ON uses this strictly on-device for the Signal tab and never collects or transmits GPS location. You can decline and still view Wi-Fi RSSI, frequency, band, and link speeds.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLocationRationaleDialog = false
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    },
                    modifier = Modifier.testTag("confirm_location_rationale")
                ) { Text("Continue", color = tc.cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showLocationRationaleDialog = false }) { Text("Not Now") }
            }
        )
    }

    // Pre-request Phone State Permission Rationale Dialog
    if (showPhoneRationaleDialog) {
        AlertDialog(
            onDismissRequest = { showPhoneRationaleDialog = false },
            title = { Text("Phone Permission for Cellular Signal") },
            text = {
                Text(
                    "Android requires Read Phone State permission to identify the active cellular radio generation (2G / 3G / 4G LTE / 5G NR) and LTE/NR parameters like RSRP, RSRQ, and SINR. Supreme ON never makes calls or accesses call logs.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPhoneRationaleDialog = false
                        phonePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
                    },
                    modifier = Modifier.testTag("confirm_phone_rationale")
                ) { Text("Continue", color = tc.cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showPhoneRationaleDialog = false }) { Text("Not Now") }
            }
        )
    }

    if (showAllowanceDialog) {
        var gbIn by remember { mutableStateOf(settings.monthlyDataAllowanceGb.toString()) }
        var dayIn by remember { mutableStateOf(settings.billingCycleStartDay.toString()) }
        var warnIn by remember { mutableStateOf(settings.mobileDataWarningPct.toString()) }
        var dailyMbIn by remember { mutableStateOf(settings.dailyDataAlertMb.toString()) }
        var relEnabled by remember { mutableStateOf(settings.mobileRelativeWarningEnabled) }
        var relStepMbIn by remember { mutableStateOf(settings.mobileRelativeWarningStepMb.toString()) }
        var relSide by remember { mutableStateOf(MobileDataCycleEngine.normalizeSide(settings.mobileRelativeWarningSide)) }
        val overlayGranted = PermissionChecker.hasOverlayPermission(context)

        AlertDialog(
            onDismissRequest = { showAllowanceDialog = false },
            title = { Text("Data Usage Management") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = gbIn,
                        onValueChange = { gbIn = it },
                        label = { Text("Monthly Allowance (GB)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                    OutlinedTextField(
                        value = dayIn,
                        onValueChange = { dayIn = it.filter(Char::isDigit).take(2) },
                        label = { Text("Billing Start Day (1-28)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = warnIn,
                        onValueChange = { warnIn = it.filter(Char::isDigit).take(3) },
                        label = { Text("Warning Threshold (%)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = dailyMbIn,
                        onValueChange = { dailyMbIn = it.filter(Char::isDigit).take(6) },
                        label = { Text("Daily Alert Threshold (MB)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Relative Warning Overlay",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "Minimal side pill for 10s every X MB used",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                        }
                        Switch(
                            checked = relEnabled,
                            onCheckedChange = { relEnabled = it },
                            modifier = Modifier.testTag("dialog_relative_warning_switch")
                        )
                    }
                    if (relEnabled) {
                        OutlinedTextField(
                            value = relStepMbIn,
                            onValueChange = { relStepMbIn = it.filter(Char::isDigit).take(6) },
                            label = { Text("Warn Every (MB)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.testTag("dialog_relative_warning_mb_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = relSide == MobileDataCycleEngine.SIDE_LEFT,
                                onClick = { relSide = MobileDataCycleEngine.SIDE_LEFT },
                                label = { Text("Left edge") },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = relSide == MobileDataCycleEngine.SIDE_RIGHT,
                                onClick = { relSide = MobileDataCycleEngine.SIDE_RIGHT },
                                label = { Text("Right edge") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (!overlayGranted) {
                            TextButton(
                                onClick = { context.startActivity(PermissionChecker.overlaySettingsIntent(context)) },
                                modifier = Modifier.testTag("dialog_grant_overlay_button")
                            ) {
                                Text("Grant Display Over Apps permission", color = tc.amber)
                            }
                        } else {
                            TextButton(
                                onClick = {
                                    viewModel.updateSettings {
                                        it.copy(
                                            mobileRelativeWarningStepMb = relStepMbIn.toIntOrNull()
                                                ?.coerceIn(MobileDataCycleEngine.MIN_STEP_MB, MobileDataCycleEngine.MAX_STEP_MB)
                                                ?: it.mobileRelativeWarningStepMb,
                                            mobileRelativeWarningSide = relSide
                                        )
                                    }
                                    viewModel.previewMobileWarningOverlay(cycleUsedBytes = monthlyMobileUsed)
                                },
                                modifier = Modifier.testTag("dialog_preview_overlay_button")
                            ) {
                                Text("Preview 10s Side Overlay", color = tc.cyan)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.updateSettings {
                        it.copy(
                            monthlyDataAllowanceGb = gbIn.toDoubleOrNull()?.coerceIn(0.1, 2000.0) ?: it.monthlyDataAllowanceGb,
                            billingCycleStartDay = dayIn.toIntOrNull()?.coerceIn(1, 28) ?: it.billingCycleStartDay,
                            mobileDataWarningPct = warnIn.toIntOrNull()?.coerceIn(10, 100) ?: it.mobileDataWarningPct,
                            dailyDataAlertMb = dailyMbIn.toIntOrNull()?.coerceIn(50, 100000) ?: it.dailyDataAlertMb,
                            mobileRelativeWarningEnabled = relEnabled,
                            mobileRelativeWarningStepMb = relStepMbIn.toIntOrNull()
                                ?.coerceIn(MobileDataCycleEngine.MIN_STEP_MB, MobileDataCycleEngine.MAX_STEP_MB)
                                ?: it.mobileRelativeWarningStepMb,
                            mobileRelativeWarningSide = relSide
                        )
                    }
                    showAllowanceDialog = false
                }) { Text("Save", color = tc.cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showAllowanceDialog = false }) { Text("Cancel") }
            }
        )
    }
}
