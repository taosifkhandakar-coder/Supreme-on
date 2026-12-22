package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.AdaptiveNetworkGroupingEngine
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.GroupedIntervalEntry
import com.example.domain.GroupingResult
import com.example.domain.IntervalDisplayMode
import com.example.domain.MonitoringLiveStateSnapshot
import com.example.domain.MonitoringMode
import com.example.domain.MonitoringSessionStatus
import com.example.domain.NetworkSortOrder
import com.example.domain.NetworkViewFilter
import com.example.domain.SampleIntegrityStatus
import com.example.domain.SpeedDisplayUnit
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TransportAttribution
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.util.Locale

@Composable
fun NetworkTransportTogglesCard(
    wifiEnabled: Boolean,
    mobileEnabled: Boolean,
    onToggleWifi: (Boolean) -> Unit,
    onToggleMobile: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val anyEnabled = wifiEnabled || mobileEnabled
    TelemetryCard(
        modifier = modifier.testTag("network_transport_toggles_card"),
        borderColor = if (anyEnabled) tc.emerald.copy(alpha = 0.45f) else tc.cardBorder.copy(alpha = 0.75f),
        contentPadding = PaddingValues(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Live Network Monitoring",
                    style = MaterialTheme.typography.titleSmall
                )
                QualityTag(
                    text = when {
                        wifiEnabled && mobileEnabled -> "Wi-Fi + Mobile"
                        wifiEnabled -> "Wi-Fi Only"
                        mobileEnabled -> "Mobile Only"
                        else -> "Paused"
                    },
                    accent = when {
                        wifiEnabled && mobileEnabled -> tc.emerald
                        wifiEnabled -> tc.cyan
                        mobileEnabled -> tc.mobile
                        else -> tc.textMuted
                    }
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TransportToggleButton(
                    label = "Wi-Fi",
                    enabled = wifiEnabled,
                    activeColor = tc.cyan,
                    icon = Icons.Filled.Wifi,
                    onClick = { onToggleWifi(!wifiEnabled) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("network_toggle_wifi")
                )
                TransportToggleButton(
                    label = "Mobile Data",
                    enabled = mobileEnabled,
                    activeColor = tc.mobile,
                    icon = Icons.Filled.CellTower,
                    onClick = { onToggleMobile(!mobileEnabled) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("network_toggle_mobile")
                )
            }
            Text(
                text = when {
                    wifiEnabled && mobileEnabled ->
                        "Monitors both Wi-Fi and Mobile Data in one continuous session (120s reconnection grace if all internet drops)."
                    wifiEnabled ->
                        "Monitors Wi-Fi only. Polling pauses automatically on Mobile Data to save CPU and battery (120s grace on drop)."
                    mobileEnabled ->
                        "Monitors Mobile Data only. Polling pauses automatically on Wi-Fi to save CPU and battery (120s grace on drop)."
                    else ->
                        "Both toggles are OFF. Live network polling is fully stopped to save battery."
                },
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
        }
    }
}

@Composable
private fun TransportToggleButton(
    label: String,
    enabled: Boolean,
    activeColor: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    androidx.compose.material3.Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (enabled) activeColor.copy(alpha = 0.18f) else tc.cardElevated,
        border = androidx.compose.foundation.BorderStroke(
            width = if (enabled) 1.4.dp else 0.9.dp,
            color = if (enabled) activeColor else tc.cardBorder
        ),
        modifier = modifier.height(48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = "$label monitoring ${if (enabled) "enabled" else "disabled"}",
                tint = if (enabled) activeColor else tc.textMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (enabled) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (enabled) MaterialTheme.colorScheme.onSurface else tc.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun MonitoringSessionStatusCard(
    liveState: MonitoringLiveStateSnapshot,
    masterEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val statusAccent = when {
        !masterEnabled -> tc.textMuted
        liveState.status == MonitoringSessionStatus.ACTIVE -> tc.emerald
        liveState.status == MonitoringSessionStatus.WAITING_FOR_CONNECTION -> tc.amber
        liveState.status == MonitoringSessionStatus.INTERRUPTED -> tc.coral
        else -> tc.cyan
    }
    val statusIcon = when {
        !masterEnabled -> Icons.Filled.PowerSettingsNew
        liveState.status == MonitoringSessionStatus.WAITING_FOR_CONNECTION -> Icons.Filled.HourglassBottom
        liveState.status == MonitoringSessionStatus.INTERRUPTED -> Icons.Filled.WarningAmber
        else -> Icons.Filled.RadioButtonChecked
    }
    val graceCountdown = liveState.graceRemainingSec?.let { sec ->
        val min = sec / 60
        val rem = sec % 60
        String.format(Locale.US, "%02d:%02d", min, rem)
    }

    TelemetryCard(
        modifier = modifier.testTag("monitoring_session_status_card"),
        borderColor = statusAccent.copy(alpha = 0.45f),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                GuruIconCircle(
                    icon = statusIcon,
                    tint = statusAccent,
                    size = 34.dp,
                    iconSize = 18.dp
                )
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val badgeLabel = when {
                            !masterEnabled -> "STOPPED"
                            liveState.status == MonitoringSessionStatus.WAITING_FOR_CONNECTION && graceCountdown != null ->
                                "WAITING • $graceCountdown"
                            liveState.isSpeedStale && liveState.status == MonitoringSessionStatus.ACTIVE ->
                                "${liveState.connectionState.label} • STALE"
                            else -> liveState.connectionState.label
                        }
                        QualityTag(text = badgeLabel, accent = statusAccent)
                        QualityTag(
                            text = "Mode: ${liveState.mode.label}",
                            accent = tc.cyan
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    val sessionSummary = if (!masterEnabled) {
                        "Master switch is OFF (saved session history stays available in History tab)."
                    } else if (liveState.sessionId != null && liveState.sessionStartTimeMs > 0L) {
                        "Session ${liveState.sessionId.take(8)} • Started ${TimeAndFormatUtils.formatClockTime(liveState.sessionStartTimeMs)} • Elapsed ${TimeAndFormatUtils.formatDurationSeconds(liveState.elapsedDurationMs)}"
                    } else {
                        "Idle • Waiting for qualifying internet connection"
                    }
                    Text(
                        text = sessionSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            if (masterEnabled) {
                TransportBadgeChip(transport = liveState.activeTransport)
            }
        }

        if (masterEnabled && (!liveState.statusNote.isNullOrBlank() || liveState.simultaneousNetworksActive || liveState.discontinuityCount > 0)) {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (liveState.simultaneousNetworksActive) {
                    Text(
                        text = "Simultaneous Wi-Fi + Mobile active — TrafficStats separates cellular and Wi-Fi usage accurately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.cyan
                    )
                }
                liveState.graceReason?.takeIf { liveState.status == MonitoringSessionStatus.WAITING_FOR_CONNECTION }?.let { reason ->
                    Text(
                        text = "$reason • Fixed 120s reconnection grace active (same session resumes if reconnected in time).",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.amber
                    )
                }
                liveState.statusNote?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
        }
    }
}

@Composable
fun NetworkViewFilterBar(
    selected: NetworkViewFilter,
    onSelect: (NetworkViewFilter) -> Unit,
    tagPrefix: String,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val items = listOf("Combined", "Wi-Fi", "Mobile Data")
    val selectedIdx = when (selected) {
        NetworkViewFilter.COMBINED -> 0
        NetworkViewFilter.WIFI -> 1
        NetworkViewFilter.MOBILE -> 2
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Filled.FilterList, contentDescription = null, tint = tc.cyan, modifier = Modifier.size(15.dp))
            Text(
                text = "Read-Only Transport View",
                style = MaterialTheme.typography.labelMedium,
                color = tc.textMuted
            )
        }
        Spacer(Modifier.height(6.dp))
        GuruSegmentedBar(
            items = items,
            selectedIndex = selectedIdx,
            onSelect = { idx ->
                val next = when (idx) {
                    1 -> NetworkViewFilter.WIFI
                    2 -> NetworkViewFilter.MOBILE
                    else -> NetworkViewFilter.COMBINED
                }
                onSelect(next)
            },
            testTags = listOf(
                "${tagPrefix}_combined",
                "${tagPrefix}_wifi",
                "${tagPrefix}_mobile"
            ),
            activeColor = when (selected) {
                NetworkViewFilter.WIFI -> tc.wifi
                NetworkViewFilter.MOBILE -> tc.mobile
                NetworkViewFilter.COMBINED -> tc.networkTotal
            }
        )
    }
}

@Composable
fun AdaptiveGroupingControlsCard(
    displayMode: IntervalDisplayMode,
    thresholdBps: Long,
    groupingResult: GroupingResult,
    onSelectDisplayMode: (IntervalDisplayMode) -> Unit,
    onApplyThresholdBps: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    var showCustomDialog by remember { mutableStateOf(false) }
    val presets = remember {
        listOf(
            500_000L to "0.5 Mbps",
            1_000_000L to "1 Mbps",
            2_000_000L to "2 Mbps",
            5_000_000L to "5 Mbps"
        )
    }
    val bytesPerSec = thresholdBps / 8.0

    TelemetryCard(
        modifier = modifier.testTag("adaptive_grouping_controls_card"),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GuruIconCircle(Icons.Filled.Layers, tc.cyan, size = 30.dp, iconSize = 16.dp)
                Column {
                    Text("Adaptive Interval Grouping", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Presentation-only • Raw intervals stay intact",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            QualityTag(
                text = AdaptiveNetworkGroupingEngine.formatThresholdBps(thresholdBps),
                accent = tc.cyan
            )
        }

        Spacer(Modifier.height(10.dp))
        GuruSegmentedBar(
            items = listOf("Show All", "Smart Group", "Active Only"),
            selectedIndex = when (displayMode) {
                IntervalDisplayMode.SHOW_ALL -> 0
                IntervalDisplayMode.SMART_GROUPING -> 1
                IntervalDisplayMode.ACTIVE_ONLY -> 2
            },
            onSelect = { idx ->
                val next = when (idx) {
                    0 -> IntervalDisplayMode.SHOW_ALL
                    1 -> IntervalDisplayMode.SMART_GROUPING
                    else -> IntervalDisplayMode.ACTIVE_ONLY
                }
                onSelectDisplayMode(next)
            },
            testTags = listOf(
                "display_mode_show_all",
                "display_mode_smart_grouping",
                "display_mode_active_only"
            ),
            activeColor = tc.cyan
        )

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Low-traffic threshold (${TimeAndFormatUtils.formatBytes(bytesPerSec.toLong())}/s)",
                style = MaterialTheme.typography.labelMedium,
                color = tc.textMuted
            )
            Text(
                text = when (displayMode) {
                    IntervalDisplayMode.SHOW_ALL -> "${groupingResult.totalProjectedCount} raw"
                    IntervalDisplayMode.SMART_GROUPING -> "${groupingResult.lowTrafficGroupCount} groups (${groupingResult.groupedIntervalCount} intervals)"
                    IntervalDisplayMode.ACTIVE_ONLY -> "${groupingResult.visibleIntervalCount} active • ${groupingResult.suppressedLowTrafficCount} hidden"
                },
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.cyan
            )
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            presets.forEach { (bps, label) ->
                val selected = thresholdBps == bps
                FilterChip(
                    selected = selected,
                    onClick = { onApplyThresholdBps(bps) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tc.cyan.copy(alpha = 0.2f),
                        selectedLabelColor = tc.cyan
                    ),
                    modifier = Modifier.testTag("threshold_preset_$bps")
                )
            }
            OutlinedButton(
                onClick = { showCustomDialog = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("threshold_custom_button")
            ) {
                Icon(Icons.Filled.Tune, contentDescription = "Custom threshold", modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("Custom", style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    if (showCustomDialog) {
        var mbpsInput by remember {
            mutableStateOf(String.format(Locale.US, "%.2f", thresholdBps / 1_000_000.0).trimEnd('0').trimEnd('.'))
        }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Low-Traffic Threshold") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Intervals with combined download + upload below (duration × threshold / 8) qualify as low-traffic. Uses decimal SI (1 Mbps = 125 KB/s).",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                    OutlinedTextField(
                        value = mbpsInput,
                        onValueChange = { raw ->
                            mbpsInput = raw
                            err = if (raw.isNotEmpty() && AdaptiveNetworkGroupingEngine.parseThresholdMbps(raw) == null) {
                                "Enter a value between 0.01 and 10000 Mbps."
                            } else null
                        },
                        label = { Text("Threshold (Mbps)") },
                        singleLine = true,
                        isError = err != null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        supportingText = {
                            val parsed = AdaptiveNetworkGroupingEngine.parseThresholdMbps(mbpsInput)
                            Text(
                                text = err ?: parsed?.let {
                                    "60s interval threshold: ${TimeAndFormatUtils.formatBytes(AdaptiveNetworkGroupingEngine.computeThresholdBytes(60_000L, it).toLong())}"
                                } ?: "Example: 0.5, 1, 2.5",
                                color = if (err != null) tc.coral else tc.textMuted
                            )
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = AdaptiveNetworkGroupingEngine.parseThresholdMbps(mbpsInput)
                        if (parsed != null) {
                            onApplyThresholdBps(parsed)
                            showCustomDialog = false
                        } else {
                            err = "Enter a value between 0.01 and 10000 Mbps."
                        }
                    }
                ) { Text("Apply", color = tc.cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun NetworkSortOrderToggleButton(
    sortOrder: NetworkSortOrder,
    onToggle: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val isDesc = sortOrder == NetworkSortOrder.DESCENDING
    OutlinedButton(
        onClick = onToggle,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = modifier
            .height(48.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = if (isDesc) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
            contentDescription = "Sort order: ${sortOrder.label}. Tap to switch.",
            tint = tc.cyan,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = sortOrder.label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = tc.cyan,
            maxLines = 1
        )
    }
}

@Composable
fun LowTrafficGroupCard(
    group: GroupedIntervalEntry.LowTrafficGroup,
    unit: SpeedDisplayUnit,
    maxCombinedBytes: Long,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onOpenGroupDetail: (() -> Unit)? = null,
    onChildClick: ((com.example.domain.ProjectedSample) -> Unit)? = null,
    sortOrder: NetworkSortOrder = NetworkSortOrder.DESCENDING,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val transportAccent = transportAccentColor(group.transportType)
    val frac = (group.combinedBytes.toFloat() / maxCombinedBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)

    TelemetryCard(
        onClick = onOpenGroupDetail ?: onToggleExpand,
        borderColor = tc.amber.copy(alpha = 0.40f),
        containerColor = tc.cardElevated.copy(alpha = 0.72f),
        contentPadding = PaddingValues(13.dp),
        modifier = modifier.testTag("low_traffic_group_card_${group.groupIndex}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp)
            ) {
                QualityTag(
                    text = "${group.intervalCount} low-traffic intervals",
                    accent = tc.amber
                )
                TransportBadgeChip(transport = group.transportType)
            }
            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier.testTag("expand_low_traffic_group_${group.groupIndex}")
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse grouped intervals" else "Expand grouped intervals",
                    tint = tc.amber
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${TimeAndFormatUtils.formatClockTime(group.startMs)} – ${TimeAndFormatUtils.formatClockTime(group.endMs)} (${TimeAndFormatUtils.formatDurationSeconds(group.totalElapsedMs)})",
                style = MonoValueSmall.copy(fontSize = 11.sp),
                color = tc.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Text(
                text = TimeAndFormatUtils.formatBytes(group.combinedBytes),
                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.5.sp),
                color = tc.amber
            )
        }

        Spacer(Modifier.height(6.dp))
        BatteryProgressBar(fraction = frac, accent = transportAccent, heightDp = 4)
        Spacer(Modifier.height(6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "↓ ${TimeAndFormatUtils.formatBytes(group.downloadedBytes)} (${AdvancedNetworkEngine.formatSpeed(group.avgDownloadBytesPerSec, unit)})",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "↑ ${TimeAndFormatUtils.formatBytes(group.uploadedBytes)} (${AdvancedNetworkEngine.formatSpeed(group.avgUploadBytesPerSec, unit)})",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.textMuted
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
                val orderedChildren = if (sortOrder == NetworkSortOrder.DESCENDING) {
                    group.items.asReversed()
                } else {
                    group.items
                }
                orderedChildren.forEach { child ->
                    ProjectedIntervalRowCard(
                        entry = child,
                        unit = unit,
                        maxCombinedBytes = maxCombinedBytes,
                        isHighlighted = false,
                        onClick = onChildClick?.let { cb -> { cb(child.sample) } },
                        compact = true
                    )
                }
            }
        }
    }
}

@Composable
fun ProjectedIntervalRowCard(
    entry: GroupedIntervalEntry.Single,
    unit: SpeedDisplayUnit,
    maxCombinedBytes: Long,
    isHighlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val s = entry.sample
    val transportAccent = transportAccentColor(s.effectiveTransport)
    val accent = when {
        isHighlighted -> tc.amber
        !s.isConfirmable -> tc.coral
        else -> transportAccent
    }
    val frac = if (s.isConfirmable) {
        (s.combinedBytes.toFloat() / maxCombinedBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    } else 0f

    TelemetryCard(
        onClick = onClick,
        borderColor = when {
            isHighlighted -> tc.amber.copy(alpha = 0.6f)
            !s.isConfirmable -> tc.coral.copy(alpha = 0.45f)
            s.isPostRecovery || s.isInitialBucket -> tc.amber.copy(alpha = 0.4f)
            else -> null
        },
        containerColor = if (compact) tc.cardElevated.copy(alpha = 0.55f) else null,
        contentPadding = PaddingValues(if (compact) 11.dp else 13.dp),
        modifier = modifier.testTag("projected_interval_row_${s.intervalNumber}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp)
            ) {
                Text(
                    text = "#${s.intervalNumber}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
                Text(
                    text = "${TimeAndFormatUtils.formatClockTime(s.startMs)} – ${TimeAndFormatUtils.formatClockTime(s.endMs)}",
                    style = MonoValueSmall.copy(fontSize = 11.sp),
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                TransportBadgeChip(transport = s.effectiveTransport)
            }
            Text(
                text = if (s.isConfirmable) TimeAndFormatUtils.formatBytes(s.combinedBytes) else s.effectiveTransport.label,
                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                color = accent
            )
        }

        if (s.isInitialBucket || s.integrityStatus != SampleIntegrityStatus.VALID || s.isPostRecovery || s.isLowTraffic) {
            Spacer(Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (s.isInitialBucket) {
                    QualityTag(text = s.bucketLabel ?: "Initial Bucket", accent = tc.amber)
                }
                if (s.integrityStatus != SampleIntegrityStatus.VALID) {
                    QualityTag(text = s.integrityStatus.label, accent = tc.coral)
                }
                if (s.isPostRecovery) {
                    QualityTag(text = "Post-Recovery", accent = tc.amber)
                }
                if (s.isLowTraffic) {
                    QualityTag(text = "Low Traffic", accent = tc.textMuted)
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        BatteryProgressBar(fraction = frac, accent = accent, heightDp = 4)
        Spacer(Modifier.height(6.dp))

        if (s.isConfirmable) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "↓ ${TimeAndFormatUtils.formatBytes(s.downloadedBytes)} (${AdvancedNetworkEngine.formatSpeed(s.avgDownloadBytesPerSec, unit)})",
                    style = MonoValueSmall.copy(fontSize = 10.5.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "↑ ${TimeAndFormatUtils.formatBytes(s.uploadedBytes)} (${AdvancedNetworkEngine.formatSpeed(s.avgUploadBytesPerSec, unit)})",
                    style = MonoValueSmall.copy(fontSize = 10.5.sp),
                    color = tc.textMuted
                )
            }
        } else {
            Text(
                text = "Excluded from confirmed totals (${s.integrityStatus.label}) • Duration ${TimeAndFormatUtils.formatDurationSeconds(s.actualDurationMs)}",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = tc.coral
            )
        }
    }
}

@Composable
fun TransportBadgeChip(
    transport: TransportAttribution,
    modifier: Modifier = Modifier
) {
    val accent = transportAccentColor(transport)
    val label = when (transport) {
        TransportAttribution.WIFI -> "Wi-Fi"
        TransportAttribution.MOBILE -> "Mobile"
        TransportAttribution.BOTH -> "Wi-Fi+Mob"
        TransportAttribution.AMBIGUOUS -> "Ambiguous"
        TransportAttribution.UNAVAILABLE -> "Unavailable"
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(0.7.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (transport == TransportAttribution.WIFI) {
                Icon(Icons.Filled.Wifi, contentDescription = null, tint = accent, modifier = Modifier.size(11.dp))
            } else if (transport == TransportAttribution.MOBILE) {
                Icon(Icons.Filled.CellTower, contentDescription = null, tint = accent, modifier = Modifier.size(11.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
fun transportAccentColor(transport: TransportAttribution): Color {
    val tc = LocalTelemetryColors.current
    return when (transport) {
        TransportAttribution.WIFI -> tc.wifi
        TransportAttribution.MOBILE -> tc.mobile
        TransportAttribution.BOTH -> tc.networkTotal
        TransportAttribution.AMBIGUOUS -> tc.amber
        TransportAttribution.UNAVAILABLE -> tc.textMuted
    }
}
