package com.example.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.prefs.SupremeSettings
import com.example.domain.AdaptiveNetworkGroupingEngine
import com.example.domain.AppNetworkSortBy
import com.example.domain.AppNetworkTransportFilter
import com.example.domain.GroupedIntervalEntry
import com.example.domain.NetworkSortOrder
import com.example.domain.NetworkViewFilter
import com.example.domain.SpeedDisplayUnit
import com.example.monitoring.PermissionChecker
import com.example.overlay.OverlayStatus
import com.example.ui.components.AdaptiveGroupingControlsCard
import com.example.ui.components.AdvancedNetworkDisabledCard
import com.example.ui.components.AppNetworkAnalyticsItemCard
import com.example.ui.components.AppNetworkControlsCard
import com.example.ui.components.DownloadVolumeOverTimeCard
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.GuruSegmentedBar
import com.example.ui.components.IntervalPopupTarget
import com.example.ui.components.NetworkTransportTogglesCard
import com.example.ui.components.LiveIntervalHistoryCard
import com.example.ui.components.LiveNetworkFloatingWindowCard
import com.example.ui.components.LiveSpeedIntervalControlCard
import com.example.ui.components.LiveSpeedTelemetryCards
import com.example.ui.components.LowTrafficGroupCard
import com.example.ui.components.MonitoringSessionStatusCard
import com.example.ui.components.NetworkQualityOverviewCard
import com.example.ui.components.NetworkSignalAnalyzerSection
import com.example.ui.components.NetworkSortOrderToggleButton
import com.example.ui.components.NetworkViewFilterBar
import com.example.ui.components.ProjectedIntervalRowCard
import com.example.ui.components.QualityTag
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryCard
import com.example.ui.components.toPopupTarget
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.OledBackground
import com.example.ui.viewmodel.SupremeViewModel

@Composable
fun NetworkHeaderConnectionTag(viewModel: SupremeViewModel) {
    val tc = LocalTelemetryColors.current
    val liveNet by viewModel.liveNetwork.collectAsStateWithLifecycle()
    QualityTag(
        text = "${liveNet.connectionType}${if (liveNet.isMetered) " (Metered)" else ""}",
        accent = if (liveNet.isConnected) tc.wifi else tc.coral
    )
}

@Composable
fun LiveSessionStatusSection(
    viewModel: SupremeViewModel,
    masterEnabled: Boolean
) {
    val monitoringLiveState by viewModel.monitoringLiveState.collectAsStateWithLifecycle()
    MonitoringSessionStatusCard(
        liveState = monitoringLiveState,
        masterEnabled = masterEnabled
    )
}

@Composable
fun LiveOverviewQualitySection(
    viewModel: SupremeViewModel,
    masterEnabled: Boolean,
    speedUnit: SpeedDisplayUnit,
    onOpenLiveSpeed: () -> Unit,
    onOpenSignal: () -> Unit
) {
    val presentation by viewModel.liveMeterPresentation.collectAsStateWithLifecycle()
    val liveSignal by viewModel.liveSignalSnapshot.collectAsStateWithLifecycle()
    NetworkQualityOverviewCard(
        enabled = masterEnabled,
        speed = presentation.speed,
        signal = liveSignal,
        unit = presentation.unit,
        presentation = presentation,
        onEnable = { viewModel.setAdvancedNetworkMonitoringEnabled(true) },
        onOpenLiveSpeed = onOpenLiveSpeed,
        onOpenSignal = onOpenSignal
    )
}

@Composable
fun LiveSignalTabSection(
    viewModel: SupremeViewModel,
    context: Context,
    onShowLocationRationale: () -> Unit,
    onShowPhoneRationale: () -> Unit
) {
    val liveSignal by viewModel.liveSignalSnapshot.collectAsStateWithLifecycle()
    val health by viewModel.monitoringHealth.collectAsStateWithLifecycle()
    NetworkSignalAnalyzerSection(
        signal = liveSignal,
        permissions = health.permissions,
        onRequestLocationPermission = onShowLocationRationale,
        onRequestPhonePermission = onShowPhoneRationale,
        onOpenLocationSettings = {
            runCatching { context.startActivity(PermissionChecker.locationSourceSettingsIntent()) }
        },
        onOpenAppSettings = {
            runCatching { context.startActivity(PermissionChecker.appDetailsSettingsIntent(context)) }
        },
        onRefreshSignal = viewModel::refreshAdvancedSignalNow
    )
}

@Composable
private fun LiveFloatingWindowSection(
    viewModel: SupremeViewModel,
    settings: SupremeSettings,
    context: Context
) {
    val health by viewModel.monitoringHealth.collectAsStateWithLifecycle()
    val overlayRuntime by viewModel.overlayRuntime.collectAsStateWithLifecycle()
    val netOverlayStatus = when {
        !settings.floatingNetInfoEnabled -> OverlayStatus.OFF
        !health.permissions.overlayGranted -> OverlayStatus.WAITING_FOR_PERMISSIONS
        overlayRuntime.netInfoStatus != OverlayStatus.OFF -> overlayRuntime.netInfoStatus
        else -> OverlayStatus.STARTING
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LiveNetworkFloatingWindowCard(
            settings = settings,
            overlayPermissionGranted = health.permissions.overlayGranted,
            overlayStatus = netOverlayStatus,
            onToggleEnabled = viewModel::setFloatingNetInfoEnabled,
            onRequestOverlayPermission = {
                runCatching { context.startActivity(PermissionChecker.overlaySettingsIntent(context)) }
            },
            onToggleField = viewModel::toggleNetInfoField,
            onUpdateAppearance = viewModel::updateNetInfoAppearance,
            onResetPosition = viewModel::resetNetInfoPosition,
            onToggleTouchThrough = viewModel::setNetInfoTouchThrough,
            onSelectSizePreset = viewModel::setNetInfoSizePreset,
            onToggleExpanded = viewModel::setNetInfoExpanded,
            onTogglePinned = viewModel::setNetInfoPinned,
            onSelectCornerMode = viewModel::setNetInfoCornerMode
        )
        com.example.ui.components.FloatingNetActivitySettingsCard(
            settings = settings,
            onToggleEnabled = viewModel::setFloatingNetActivityEnabled,
            onSelectIntervalSec = viewModel::setFloatingNetActivityIntervalSec,
            onSelectStyle = viewModel::setFloatingNetActivityStyle,
            onToggleMetric = viewModel::toggleFloatingNetActivityMetric,
            onSelectMetricIntervalSec = viewModel::setFloatingNetActivityMetricIntervalSec
        )
    }
}

@Composable
private fun LiveSpeedTelemetrySection(
    viewModel: SupremeViewModel,
    speedUnit: SpeedDisplayUnit
) {
    val presentation by viewModel.liveMeterPresentation.collectAsStateWithLifecycle()
    val liveSignal by viewModel.liveSignalSnapshot.collectAsStateWithLifecycle()
    LiveSpeedTelemetryCards(
        speed = presentation.speed,
        unit = presentation.unit,
        connectionType = liveSignal.activeConnectionType,
        presentation = presentation,
        onSelectUnit = viewModel::setAdvancedSpeedUnit
    )
}

@Composable
private fun CumulativeVolumeSection(
    viewModel: SupremeViewModel
) {
    val snapshot by viewModel.cumulativeVolumeSnapshot.collectAsStateWithLifecycle()
    val selectedRange by viewModel.cumulativeVolumeRange.collectAsStateWithLifecycle()
    val selectedMetric by viewModel.cumulativeVolumeMetric.collectAsStateWithLifecycle()
    DownloadVolumeOverTimeCard(
        snapshot = snapshot,
        selectedRange = selectedRange,
        selectedMetric = selectedMetric,
        onSelectRange = viewModel::setCumulativeVolumeRange,
        onSelectMetric = viewModel::setCumulativeVolumeMetric
    )
}

@Composable
private fun LiveIntervalChartSection(
    viewModel: SupremeViewModel,
    speedUnit: SpeedDisplayUnit,
    selectedIntervalIndex: Int?,
    onSelectInterval: (Int?) -> Unit,
    onInspectPopup: (IntervalPopupTarget) -> Unit
) {
    val presentation by viewModel.liveMeterPresentation.collectAsStateWithLifecycle()
    LiveIntervalHistoryCard(
        speed = presentation.speed,
        unit = presentation.unit,
        presentation = presentation,
        selectedIntervalIndex = selectedIntervalIndex,
        onSelectInterval = onSelectInterval,
        onInspectPopup = { rec ->
            onInspectPopup(rec.toPopupTarget(viewModel.monitoringLiveState.value.sessionId))
        }
    )
}

fun LazyListScope.networkLiveTabItems(
    viewModel: SupremeViewModel,
    settings: SupremeSettings,
    speedUnit: SpeedDisplayUnit,
    context: Context,
    livePaneTab: Int,
    onSelectLivePaneTab: (Int) -> Unit,
    selectedIntervalIndex: Int?,
    onSelectInterval: (Int?) -> Unit,
    onInspectPopup: (IntervalPopupTarget) -> Unit,
    expandedLiveGroupKeys: Set<Int>,
    onToggleExpandGroup: (Int) -> Unit,
    networkViewFilter: NetworkViewFilter,
    networkListSortOrder: NetworkSortOrder,
    liveGroupingUiState: SupremeViewModel.LiveGroupingUiState,
    appNetStatsAvailable: Boolean,
    appNetLoading: Boolean,
    appNetTransportFilter: AppNetworkTransportFilter,
    appNetSortBy: AppNetworkSortBy,
    appNetIncludeSystem: Boolean,
    appNetSearchQuery: String,
    liveAppNetSessionStartMs: Long,
    appNetworkBundleItems: List<com.example.domain.AppNetworkAnalyticsItem>,
    appNetworkBundle: com.example.domain.AppNetworkAnalyticsBundle,
    maxAdvItemBytes: Long
) {
    val anyTransportEnabled = settings.networkMonitorWifiEnabled || settings.networkMonitorMobileEnabled
    item(key = "live_session_status", contentType = "status_card") {
        LiveSessionStatusSection(viewModel = viewModel, masterEnabled = anyTransportEnabled)
    }
    item(key = "live_transport_toggles", contentType = "card") {
        NetworkTransportTogglesCard(
            wifiEnabled = settings.networkMonitorWifiEnabled,
            mobileEnabled = settings.networkMonitorMobileEnabled,
            onToggleWifi = viewModel::setNetworkMonitorWifiEnabled,
            onToggleMobile = viewModel::setNetworkMonitorMobileEnabled
        )
    }
    if (!anyTransportEnabled) {
        item(key = "live_net_floating_window", contentType = "floating_card") {
            LiveFloatingWindowSection(viewModel = viewModel, settings = settings, context = context)
        }
        return
    }
    item(key = "live_speed_controls", contentType = "controls") {
        LiveSpeedIntervalControlCard(
            intervalSec = settings.advancedNetworkSpeedIntervalSec,
            unit = speedUnit,
            onApplyInterval = viewModel::setAdvancedSpeedIntervalSeconds,
            onSelectUnit = viewModel::setAdvancedSpeedUnit
        )
    }
    item(key = "live_net_floating_window", contentType = "floating_card") {
        LiveFloatingWindowSection(viewModel = viewModel, settings = settings, context = context)
    }
    item(key = "live_speed_telemetry", contentType = "speed_graph") {
        LiveSpeedTelemetrySection(viewModel = viewModel, speedUnit = speedUnit)
    }
    item(key = "live_cumulative_volume", contentType = "cumulative_volume") {
        CumulativeVolumeSection(viewModel = viewModel)
    }
    item(key = "live_interval_chart", contentType = "interval_chart") {
        LiveIntervalChartSection(
            viewModel = viewModel,
            speedUnit = speedUnit,
            selectedIntervalIndex = selectedIntervalIndex,
            onSelectInterval = onSelectInterval,
            onInspectPopup = onInspectPopup
        )
    }

    // Side-by-side switch directly above Adaptive Interval Grouping to switch between Interval Samples & Live Network Analytics
    item(key = "live_pane_switcher", contentType = "switcher") {
        val tc = LocalTelemetryColors.current
        Column(modifier = Modifier.fillMaxWidth()) {
            SectionHeader(
                title = "Live Inspection Mode",
                subtitle = "Switch between adaptive interval samples and live-session app analytics"
            )
            Spacer(Modifier.height(8.dp))
            GuruSegmentedBar(
                items = listOf("Interval Samples", "Live Network Analytics"),
                selectedIndex = livePaneTab.coerceIn(0, 1),
                onSelect = onSelectLivePaneTab,
                testTags = listOf("live_switch_intervals", "live_switch_app_analytics"),
                activeColor = tc.cyan
            )
        }
    }

    if (livePaneTab == 0) {
        item(key = "live_view_filter", contentType = "filter_bar") {
            NetworkViewFilterBar(
                selected = networkViewFilter,
                onSelect = viewModel::setNetworkViewFilter,
                tagPrefix = "live_view_filter"
            )
        }
        item(key = "live_grouping_controls", contentType = "grouping_controls") {
            val intervalDisplayMode by viewModel.networkIntervalDisplayMode.collectAsStateWithLifecycle()
            val groupingThresholdBps by viewModel.networkGroupingThresholdBps.collectAsStateWithLifecycle()
            AdaptiveGroupingControlsCard(
                displayMode = intervalDisplayMode,
                thresholdBps = groupingThresholdBps,
                groupingResult = liveGroupingUiState.groupingResult,
                onSelectDisplayMode = viewModel::setNetworkIntervalDisplayMode,
                onApplyThresholdBps = viewModel::setNetworkGroupingThresholdBps
            )
        }

        if (liveGroupingUiState.orderedEntries.isNotEmpty()) {
            item(key = "live_interval_list_header", contentType = "header") {
                val intervalDisplayMode by viewModel.networkIntervalDisplayMode.collectAsStateWithLifecycle()
                val groupingThresholdBps by viewModel.networkGroupingThresholdBps.collectAsStateWithLifecycle()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(
                        title = "Interval Samples (${liveGroupingUiState.groupingResult.totalProjectedCount})",
                        subtitle = "${networkViewFilter.label} view • ${intervalDisplayMode.label} • Threshold ${AdaptiveNetworkGroupingEngine.formatThresholdBps(groupingThresholdBps)}",
                        modifier = Modifier.weight(1f)
                    )
                    NetworkSortOrderToggleButton(
                        sortOrder = networkListSortOrder,
                        onToggle = { viewModel.setNetworkListSortOrder(networkListSortOrder.toggled()) },
                        testTag = "live_interval_sort_toggle"
                    )
                }
            }

            items(
                items = liveGroupingUiState.orderedEntries,
                key = { entry ->
                    when (entry) {
                        is GroupedIntervalEntry.Single -> "live_s_${entry.sample.intervalNumber}_${entry.sample.startMs}"
                        is GroupedIntervalEntry.LowTrafficGroup -> "live_g_${entry.groupIndex}_${entry.startMs}"
                    }
                },
                contentType = { entry ->
                    when (entry) {
                        is GroupedIntervalEntry.Single -> "interval_single"
                        is GroupedIntervalEntry.LowTrafficGroup -> "interval_group"
                    }
                }
            ) { entry ->
                when (entry) {
                    is GroupedIntervalEntry.Single -> ProjectedIntervalRowCard(
                        entry = entry,
                        unit = speedUnit,
                        maxCombinedBytes = liveGroupingUiState.maxEntryCombinedBytes,
                        isHighlighted = selectedIntervalIndex == entry.sample.intervalNumber,
                        onClick = {
                            onSelectInterval(entry.sample.intervalNumber)
                            onInspectPopup(
                                entry.sample.toPopupTarget(viewModel.monitoringLiveState.value.sessionId)
                            )
                        }
                    )
                    is GroupedIntervalEntry.LowTrafficGroup -> LowTrafficGroupCard(
                        group = entry,
                        unit = speedUnit,
                        maxCombinedBytes = liveGroupingUiState.maxEntryCombinedBytes,
                        expanded = entry.groupIndex in expandedLiveGroupKeys,
                        sortOrder = networkListSortOrder,
                        onToggleExpand = { onToggleExpandGroup(entry.groupIndex) },
                        onOpenGroupDetail = {
                            onInspectPopup(
                                entry.toPopupTarget(viewModel.monitoringLiveState.value.sessionId)
                            )
                        },
                        onChildClick = { childSample ->
                            onInspectPopup(
                                childSample.toPopupTarget(viewModel.monitoringLiveState.value.sessionId)
                            )
                        }
                    )
                }
            }
        }
    } else {
        item(key = "live_app_analytics_section_header", contentType = "header") {
            SectionHeader(
                title = "Live Session App Analytics",
                subtitle = "Tracks per-app network usage strictly during this active live session"
            )
        }
        item(key = "app_analytics_controls", contentType = "controls") {
            AppNetworkControlsCard(
                sessionStartMs = liveAppNetSessionStartMs,
                transportFilter = appNetTransportFilter,
                sortBy = appNetSortBy,
                includeSystemApps = appNetIncludeSystem,
                searchQuery = appNetSearchQuery,
                bundle = appNetworkBundle,
                loading = appNetLoading,
                onSelectTransportFilter = viewModel::selectAppNetTransport,
                onSelectSortBy = viewModel::selectAppNetSort,
                onToggleIncludeSystem = viewModel::setAppNetIncludeSystem,
                onSearchQueryChange = viewModel::setAppNetSearchQuery,
                onRefresh = viewModel::refreshAppNetworkAnalytics,
                onResetSession = viewModel::resetLiveAppNetworkSession
            )
        }

        if (!appNetStatsAvailable) {
            item(key = "app_analytics_permission_missing", contentType = "card") {
                val tc = LocalTelemetryColors.current
                TelemetryCard(borderColor = tc.amber.copy(alpha = 0.45f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        GuruIconCircle(Icons.Filled.Security, tc.amber, size = 34.dp, iconSize = 18.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Usage Access Required", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Android restricts NetworkStatsManager per-app queries until Usage Access is granted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            runCatching {
                                context.startActivity(PermissionChecker.usageAccessSettingsIntent())
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tc.amber),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("grant_usage_access_app_net_button")
                    ) {
                        Text(
                            text = "Grant Usage Access in Settings",
                            color = OledBackground,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        } else if (appNetworkBundleItems.isEmpty() && !appNetLoading) {
            item(key = "app_analytics_empty", contentType = "card") {
                TelemetryCard {
                    EmptyTelemetryState(
                        icon = Icons.Filled.DataUsage,
                        title = "No Live Session App Traffic Yet",
                        subtitle = "Per-app traffic generated while Advanced Network Monitoring is active will appear here as apps use the network."
                    )
                }
            }
        } else {
            itemsIndexed(
                items = appNetworkBundleItems,
                key = { _, item -> "adv_uid_${item.uid}" },
                contentType = { _, _ -> "app_net_item" }
            ) { idx, item ->
                val iconDrawable = remember(item.primaryPackageName) {
                    item.primaryPackageName
                        .takeUnless { it.startsWith("system.uid.") }
                        ?.let { viewModel.getAppIcon(it) }
                }
                AppNetworkAnalyticsItemCard(
                    item = item,
                    rank = idx + 1,
                    transportFilter = appNetTransportFilter,
                    sortBy = appNetSortBy,
                    maxMetricBytes = maxAdvItemBytes,
                    iconDrawable = iconDrawable,
                    onClick = { viewModel.openAppNetworkDetail(item.uid) }
                )
            }
        }
    }
}
