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
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.GroupedIntervalEntry
import com.example.domain.IntervalAppUsageSummary
import com.example.domain.MonitoringMode
import com.example.domain.MonitoringSessionStatus
import com.example.domain.NetworkSortOrder
import com.example.domain.SpeedDisplayUnit
import com.example.domain.TimeAndFormatUtils
import com.example.ui.components.AdaptiveGroupingControlsCard
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GlobalLegendInfoButton
import com.example.ui.components.GuruHeroCard
import com.example.ui.components.GuruKvRow
import com.example.ui.components.HistorySampleIntervalSelectorBar
import com.example.ui.components.IntervalPopupTarget
import com.example.ui.components.IntervalSampleDetailDialog
import com.example.ui.components.LowTrafficGroupCard
import com.example.ui.components.MetricTile
import com.example.ui.components.NetworkSortOrderToggleButton
import com.example.ui.components.NetworkViewFilterBar
import com.example.ui.components.ProjectedIntervalRowCard
import com.example.ui.components.QualityTag
import com.example.ui.components.RegisterLegendContext
import com.example.ui.components.SectionHeader
import com.example.ui.components.SessionAppUsageCard
import com.example.ui.components.TelemetryCard
import com.example.ui.components.TimestampSpeedLineChart
import com.example.ui.components.TransportTransitionTimelineCard
import com.example.ui.components.toPopupTarget
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.SupremeViewModel

@Composable
fun NetworkSessionDetailScreen(
    sessionId: String,
    viewModel: SupremeViewModel,
    onBack: () -> Unit,
    onOpenAppDetail: (String) -> Unit,
    contentPadding: PaddingValues
) {
    BackHandler(onBack = onBack)
    RegisterLegendContext(LegendContext.NETWORK_SESSION_DETAIL)

    val tc = LocalTelemetryColors.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val viewFilter by viewModel.networkViewFilter.collectAsStateWithLifecycle()
    val displayMode by viewModel.networkIntervalDisplayMode.collectAsStateWithLifecycle()
    val thresholdBps by viewModel.networkGroupingThresholdBps.collectAsStateWithLifecycle()
    val sortOrder by viewModel.networkListSortOrder.collectAsStateWithLifecycle()
    val historyInterval by viewModel.historySampleInterval.collectAsStateWithLifecycle()
    val summary by remember(sessionId) { viewModel.observeNetworkSessionDetail(sessionId) }
        .collectAsStateWithLifecycle(null)
    val sessionAppUsage by remember(sessionId, viewFilter) {
        viewModel.observeNetworkSessionAppUsage(sessionId, viewFilter)
    }.collectAsStateWithLifecycle(emptyList())

    val unit = remember(settings.advancedNetworkSpeedUnit) {
        SpeedDisplayUnit.fromKey(settings.advancedNetworkSpeedUnit)
    }
    var expandedGroups by rememberSaveable(sessionId) { mutableStateOf<Set<Int>>(emptySet()) }
    var popupTarget by remember { mutableStateOf<IntervalPopupTarget?>(null) }
    var popupApps by remember { mutableStateOf<List<IntervalAppUsageSummary>>(emptyList()) }
    var popupLoading by remember { mutableStateOf(false) }
    val listState = rememberSaveable(sessionId, saver = LazyListState.Saver) { LazyListState() }

    LaunchedEffect(popupTarget, viewFilter) {
        val target = popupTarget
        if (target == null) {
            popupApps = emptyList()
            popupLoading = false
        } else {
            popupLoading = true
            popupApps = viewModel.loadTopAppsForIntervalPopup(
                sessionId = sessionId,
                startMs = target.startMs,
                endMs = target.endMs,
                viewFilter = viewFilter
            )
            popupLoading = false
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("network_session_detail_list"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "detail_top_bar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("network_session_detail_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Network History"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Session Details", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "ID ${sessionId.take(12)} • Read-only session analytics",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    summary?.let { s ->
                        val statusAccent = when (s.status) {
                            MonitoringSessionStatus.ACTIVE -> tc.emerald
                            MonitoringSessionStatus.WAITING_FOR_CONNECTION -> tc.amber
                            MonitoringSessionStatus.INTERRUPTED -> tc.coral
                            else -> tc.cyan
                        }
                        QualityTag(s.status.label, statusAccent)
                    }
                    GlobalLegendInfoButton()
                }
            }
        }

        item(key = "detail_view_filter") {
            NetworkViewFilterBar(
                selected = viewFilter,
                onSelect = viewModel::setNetworkViewFilter,
                tagPrefix = "session_detail_filter"
            )
        }

        val current = summary
        if (current == null) {
            item(key = "detail_missing") {
                TelemetryCard {
                    EmptyTelemetryState(
                        icon = Icons.Filled.DataUsage,
                        title = "Session Unavailable",
                        subtitle = "This session may have expired outside your configured live network retention window."
                    )
                }
            }
            return@LazyColumn
        }

        item(key = "detail_overview_hero") {
            GuruHeroCard(accent = tc.networkTotal) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${viewFilter.label} Total Traffic",
                            style = MaterialTheme.typography.labelMedium,
                            color = tc.textMuted
                        )
                        Text(
                            text = TimeAndFormatUtils.formatBytes(current.totalCombinedBytes),
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = tc.networkTotal
                        )
                    }
                    QualityTag(
                        text = if (current.mode == MonitoringMode.KEEP_ON) "Wi-Fi + Mobile Mode" else "Mobile Only Mode",
                        accent = tc.networkTotal
                    )
                }
                Spacer(Modifier.height(10.dp))
                GuruKvRow(
                    label = "Started",
                    value = TimeAndFormatUtils.formatDateTime(current.startTimeMs)
                )
                GuruKvRow(
                    label = "Ended",
                    value = current.endTimeMs?.let { TimeAndFormatUtils.formatDateTime(it) } ?: "Still Open"
                )
                GuruKvRow(
                    label = "Confirmed / Wall Duration",
                    value = "${TimeAndFormatUtils.formatDurationSeconds(current.confirmedDurationMs)} / ${TimeAndFormatUtils.formatDurationSeconds(current.wallDurationMs)}"
                )
                GuruKvRow(
                    label = "Samples & Integrity",
                    value = "${current.confirmedSampleCount} valid • ${current.ambiguousSampleCount} ambig • ${current.unavailableSampleCount} unavail • ${current.discontinuityCount} discont",
                    valueColor = if (current.ambiguousSampleCount > 0 || current.discontinuityCount > 0) tc.amber else tc.emerald
                )
            }
        }

        item(key = "detail_speed_metrics") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricTile(
                        label = "Download (${viewFilter.label})",
                        value = TimeAndFormatUtils.formatBytes(current.totalDownloadedBytes),
                        icon = Icons.Filled.ArrowDownward,
                        accent = tc.download,
                        badge = "Avg ${AdvancedNetworkEngine.formatSpeed(current.avgDownloadBytesPerSec, unit)} • Peak ${AdvancedNetworkEngine.formatSpeed(current.peakDownloadBytesPerSec, unit)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Upload (${viewFilter.label})",
                        value = TimeAndFormatUtils.formatBytes(current.totalUploadedBytes),
                        icon = Icons.Filled.ArrowUpward,
                        accent = tc.upload,
                        badge = "Avg ${AdvancedNetworkEngine.formatSpeed(current.avgUploadBytesPerSec, unit)} • Peak ${AdvancedNetworkEngine.formatSpeed(current.peakUploadBytesPerSec, unit)}",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricTile(
                        label = "Avg Combined Speed",
                        value = AdvancedNetworkEngine.formatSpeed(
                            current.avgDownloadBytesPerSec + current.avgUploadBytesPerSec,
                            unit
                        ),
                        icon = Icons.Filled.Speed,
                        accent = tc.cyan,
                        badge = "Weighted by confirmed duration",
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Transport Coverage",
                        value = when {
                            current.hasWifiData && current.hasMobileData -> "Wi-Fi + Mobile"
                            current.hasWifiData -> "Wi-Fi Only"
                            current.hasMobileData -> "Mobile Only"
                            else -> "None Confirmed"
                        },
                        icon = Icons.Filled.DataUsage,
                        accent = tc.networkTotal,
                        badge = "${current.wifiSampleCount} Wi-Fi • ${current.mobileSampleCount} Mobile",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item(key = "detail_transitions") {
            TransportTransitionTimelineCard(
                transitions = current.transitions,
                startTimeMs = current.startTimeMs,
                endTimeMs = current.endTimeMs
            )
        }

        item(key = "detail_speed_graph") {
            TimestampSpeedLineChart(
                points = current.graphPoints,
                unit = unit
            )
        }

        item(key = "detail_session_app_usage") {
            SessionAppUsageCard(
                apps = sessionAppUsage,
                viewFilter = viewFilter,
                getAppIcon = viewModel::getAppIcon,
                onOpenAppDetail = onOpenAppDetail
            )
        }

        item(key = "detail_history_interval_toggle") {
            HistorySampleIntervalSelectorBar(
                selected = historyInterval,
                onSelect = viewModel::selectHistorySampleInterval
            )
        }

        item(key = "detail_grouping_controls") {
            AdaptiveGroupingControlsCard(
                displayMode = displayMode,
                thresholdBps = thresholdBps,
                groupingResult = current.groupingResult,
                onSelectDisplayMode = viewModel::setNetworkIntervalDisplayMode,
                onApplyThresholdBps = viewModel::setNetworkGroupingThresholdBps
            )
        }

        item(key = "detail_samples_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    title = "Sample History (${current.groupingResult.totalProjectedCount})",
                    subtitle = "${historyInterval.label} buckets • ${viewFilter.label} • Tap row/card for top 5 apps",
                    modifier = Modifier.weight(1f)
                )
                NetworkSortOrderToggleButton(
                    sortOrder = sortOrder,
                    onToggle = { viewModel.setNetworkListSortOrder(sortOrder.toggled()) },
                    testTag = "session_detail_sort_toggle"
                )
            }
        }

        val entries = current.groupingResult.entries
        if (entries.isEmpty()) {
            item(key = "detail_samples_empty") {
                TelemetryCard {
                    EmptyTelemetryState(
                        icon = Icons.Filled.DataUsage,
                        title = "No Intervals To Display",
                        subtitle = "Adjust the transport view filter or interval display mode above."
                    )
                }
            }
        } else {
            val maxCombinedBytes = entries.maxOfOrNull { entry ->
                when (entry) {
                    is GroupedIntervalEntry.Single -> entry.sample.combinedBytes
                    is GroupedIntervalEntry.LowTrafficGroup -> entry.combinedBytes
                }
            }?.coerceAtLeast(1L) ?: 1L
            val orderedEntries = if (sortOrder == NetworkSortOrder.DESCENDING) {
                entries.asReversed()
            } else {
                entries
            }

            items(
                items = orderedEntries,
                key = { entry ->
                    when (entry) {
                        is GroupedIntervalEntry.Single -> "s_${entry.sample.intervalNumber}_${entry.sample.startMs}"
                        is GroupedIntervalEntry.LowTrafficGroup -> "g_${entry.groupIndex}_${entry.startMs}"
                    }
                }
            ) { entry ->
                when (entry) {
                    is GroupedIntervalEntry.Single -> ProjectedIntervalRowCard(
                        entry = entry,
                        unit = unit,
                        maxCombinedBytes = maxCombinedBytes,
                        onClick = { popupTarget = entry.sample.toPopupTarget(sessionId) }
                    )
                    is GroupedIntervalEntry.LowTrafficGroup -> LowTrafficGroupCard(
                        group = entry,
                        unit = unit,
                        maxCombinedBytes = maxCombinedBytes,
                        expanded = entry.groupIndex in expandedGroups,
                        sortOrder = sortOrder,
                        onToggleExpand = {
                            expandedGroups = if (entry.groupIndex in expandedGroups) {
                                expandedGroups - entry.groupIndex
                            } else {
                                expandedGroups + entry.groupIndex
                            }
                        },
                        onOpenGroupDetail = { popupTarget = entry.toPopupTarget(sessionId) },
                        onChildClick = { childSample ->
                            popupTarget = childSample.toPopupTarget(sessionId)
                        }
                    )
                }
            }
        }
    }

    popupTarget?.let { target ->
        IntervalSampleDetailDialog(
            target = target,
            viewFilter = viewFilter,
            unit = unit,
            topApps = popupApps,
            loadingApps = popupLoading,
            getAppIcon = viewModel::getAppIcon,
            onOpenAppDetail = { pkg ->
                popupTarget = null
                onOpenAppDetail(pkg)
            },
            onDismiss = { popupTarget = null }
        )
    }
}
