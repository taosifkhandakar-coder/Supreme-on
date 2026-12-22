package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.MonitoringHistoryTimeFilter
import com.example.domain.MonitoringMode
import com.example.domain.MonitoringSessionOverview
import com.example.domain.MonitoringSessionStatus
import com.example.domain.NetworkSessionLifecycleEngine
import com.example.domain.SpeedDisplayUnit
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimestampSpeedPoint
import com.example.domain.TransportTransitionEvent
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.util.Locale

@Composable
fun HistoryRetentionBannerCard(
    onPruneNow: () -> Unit,
    modifier: Modifier = Modifier,
    retentionDays: Int = NetworkSessionLifecycleEngine.RETENTION_DAYS.toInt(),
    onChangeRetentionDays: ((Int) -> Unit)? = null
) {
    val tc = LocalTelemetryColors.current
    val safeDays = NetworkSessionLifecycleEngine.clampRetentionDays(retentionDays)
    val label = NetworkSessionLifecycleEngine.formatRetentionLabel(safeDays)
    var showRetentionDialog by remember { mutableStateOf(false) }

    TelemetryCard(
        modifier = modifier.testTag("history_retention_banner_card"),
        borderColor = tc.cyan.copy(alpha = 0.35f),
        contentPadding = PaddingValues(13.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    GuruIconCircle(Icons.Filled.History, tc.cyan, size = 32.dp, iconSize = 17.dp)
                    Column {
                        Text("Rolling $label Session History", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "1-min buckets (Initial Bucket preserved). Configurable 1 day – 10 years, included in ZIP backup & restore.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onChangeRetentionDays != null) {
                    OutlinedButton(
                        onClick = { showRetentionDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("edit_history_retention_button")
                    ) {
                        Text(
                            text = "Retention: ${NetworkSessionLifecycleEngine.shortRetentionLabel(safeDays)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.cyan
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                OutlinedButton(
                    onClick = onPruneNow,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("prune_history_now_button")
                ) {
                    Icon(Icons.Filled.CleaningServices, contentDescription = "Prune expired history", modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Prune", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    if (showRetentionDialog && onChangeRetentionDays != null) {
        var daysText by remember(safeDays) { mutableStateOf(safeDays.toString()) }
        var error by remember { mutableStateOf<String?>(null) }
        val presets = listOf(1 to "1d", 7 to "7d", 30 to "30d", 90 to "90d", 365 to "1y", 1095 to "3y", 3650 to "10y")
        AlertDialog(
            onDismissRequest = { showRetentionDialog = false },
            title = { Text("Live Network Retention") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Choose how long 1-minute live network history is kept locally (1 day to 10 years).",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { (d, lbl) ->
                            FilterChip(
                                selected = daysText.toIntOrNull() == d,
                                onClick = { daysText = d.toString(); error = null },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = daysText,
                        onValueChange = { raw ->
                            daysText = raw.filter(Char::isDigit).take(4)
                            error = null
                        },
                        label = { Text("Days (1–3650)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.testTag("history_retention_days_input")
                    )
                    if (error != null) {
                        Text(error!!, style = MaterialTheme.typography.bodySmall, color = tc.coral)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val parsed = daysText.toIntOrNull()
                        if (parsed == null || parsed !in 1..3650) {
                            error = "Enter a number between 1 and 3650 days."
                            return@TextButton
                        }
                        onChangeRetentionDays(parsed)
                        showRetentionDialog = false
                    },
                    modifier = Modifier.testTag("history_retention_apply_button")
                ) { Text("Save", color = tc.cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showRetentionDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun MonitoringHistoryTimeFilterBar(
    selectedFilter: MonitoringHistoryTimeFilter,
    customStartMs: Long,
    customEndMs: Long,
    onSelectFilter: (MonitoringHistoryTimeFilter) -> Unit,
    onApplyCustomWindow: (Long, Long) -> Unit,
    modifier: Modifier = Modifier,
    retentionDays: Int = NetworkSessionLifecycleEngine.RETENTION_DAYS.toInt()
) {
    val tc = LocalTelemetryColors.current
    val safeRetentionDays = NetworkSessionLifecycleEngine.clampRetentionDays(retentionDays)
    val retentionLabel = NetworkSessionLifecycleEngine.formatRetentionLabel(safeRetentionDays)
    var showCustomDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        val todayStr = TimeAndFormatUtils.todayLocalDate()
        val mappedState = remember(selectedFilter, customStartMs, customEndMs) {
            when (selectedFilter) {
                MonitoringHistoryTimeFilter.TODAY -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.TODAY, offset = 0)
                MonitoringHistoryTimeFilter.LAST_24_HOURS -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.TODAY, offset = 0)
                MonitoringHistoryTimeFilter.LAST_7_DAYS -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LAST_X_DAYS, lastXDays = 7, offset = 0)
                MonitoringHistoryTimeFilter.CUSTOM -> com.example.domain.TimeFilterState(
                    type = com.example.domain.StandardTimePreset.DATE_RANGE,
                    rangeStart = TimeAndFormatUtils.formatLocalDate(customStartMs),
                    rangeEnd = TimeAndFormatUtils.formatLocalDate(customEndMs),
                    offset = 0
                )
            }
        }
        var localStateRaw by androidx.compose.runtime.saveable.rememberSaveable {
            mutableStateOf(mappedState.encode())
        }
        val localState = com.example.domain.TimeFilterState.decode(localStateRaw, fallback = mappedState)
        var lastSentFilter by remember { mutableStateOf<MonitoringHistoryTimeFilter?>(selectedFilter) }
        var lastSentStart by remember { mutableStateOf(customStartMs) }
        var lastSentEnd by remember { mutableStateOf(customEndMs) }

        androidx.compose.runtime.LaunchedEffect(selectedFilter, customStartMs, customEndMs) {
            val externalChanged = selectedFilter != lastSentFilter ||
                (selectedFilter == MonitoringHistoryTimeFilter.CUSTOM && (customStartMs != lastSentStart || customEndMs != lastSentEnd))
            if (externalChanged) {
                localStateRaw = mappedState.encode()
                lastSentFilter = selectedFilter
                lastSentStart = customStartMs
                lastSentEnd = customEndMs
            }
        }
        StandardTimeFilterBar(
            state = localState,
            onStateChange = { next ->
                localStateRaw = next.encode()
                val win = com.example.domain.resolveTimeFilter(next, todayDate = todayStr)
                when {
                    next.type == com.example.domain.StandardTimePreset.TODAY && next.offset == 0 ->
                        onSelectFilter(MonitoringHistoryTimeFilter.TODAY)
                    next.type == com.example.domain.StandardTimePreset.LAST_X_DAYS && next.lastXDays == 7 && next.offset == 0 ->
                        onSelectFilter(MonitoringHistoryTimeFilter.LAST_7_DAYS)
                    else -> {
                        lastSentFilter = MonitoringHistoryTimeFilter.CUSTOM
                        lastSentStart = win.startEpochMs
                        lastSentEnd = win.endEpochMs
                        onApplyCustomWindow(win.startEpochMs, win.endEpochMs)
                    }
                }
            },
            testTagPrefix = "history_time_filter"
        )
        if (selectedFilter == MonitoringHistoryTimeFilter.CUSTOM) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Custom window: ${TimeAndFormatUtils.formatDateTime(customStartMs)} – ${TimeAndFormatUtils.formatDateTime(customEndMs)}",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.cyan
            )
        }
    }

    if (showCustomDialog) {
        val maxHours = (safeRetentionDays.toLong() * 24L).coerceAtLeast(24L)
        var hoursBackText by remember { mutableStateOf("48") }
        var startDateText by remember {
            mutableStateOf(TimeAndFormatUtils.formatLocalDate(customStartMs))
        }
        var endDateText by remember {
            mutableStateOf(TimeAndFormatUtils.formatLocalDate(customEndMs))
        }
        var error by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Custom $retentionLabel Window") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Enter YYYY-MM-DD dates within the last $retentionLabel, or quick lookback hours.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                    OutlinedTextField(
                        value = startDateText,
                        onValueChange = { startDateText = it; error = null },
                        label = { Text("Start Date (YYYY-MM-DD)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = endDateText,
                        onValueChange = { endDateText = it; error = null },
                        label = { Text("End Date (YYYY-MM-DD)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = hoursBackText,
                        onValueChange = { raw ->
                            hoursBackText = raw.filter(Char::isDigit)
                            val hrs = hoursBackText.toLongOrNull()
                            if (hrs != null && hrs in 1L..maxHours) {
                                val now = System.currentTimeMillis()
                                startDateText = TimeAndFormatUtils.formatLocalDate(now - hrs * 3_600_000L)
                                endDateText = TimeAndFormatUtils.formatLocalDate(now)
                            }
                        },
                        label = { Text("Quick Lookback Hours (1–$maxHours)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    if (error != null) {
                        Text(error!!, style = MaterialTheme.typography.bodySmall, color = tc.coral)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val now = System.currentTimeMillis()
                    val cutoff = NetworkSessionLifecycleEngine.retentionCutoffMs(now, safeRetentionDays)
                    if (startDateText.length != 10 || endDateText.length != 10) {
                        error = "Dates must use YYYY-MM-DD format."
                        return@TextButton
                    }
                    val startMs = TimeAndFormatUtils.parseLocalDateStartMs(startDateText).coerceAtLeast(cutoff)
                    val endMs = TimeAndFormatUtils.parseLocalDateEndMs(endDateText).coerceAtMost(now)
                    if (endMs < startMs) {
                        error = "End date must be on or after start date."
                        return@TextButton
                    }
                    onApplyCustomWindow(startMs, endMs)
                    showCustomDialog = false
                }) { Text("Apply", color = tc.cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun HistorySessionThresholdFilterCard(
    minThresholdBytes: Long,
    totalSessionCount: Int,
    visibleSessionCount: Int,
    onChangeThresholdBytes: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val safeThreshold = minThresholdBytes.coerceAtLeast(0L)
    val hiddenCount = (totalSessionCount - visibleSessionCount).coerceAtLeast(0)
    val presetBytes = remember {
        listOf(
            0L,
            1L * com.example.domain.MobileDataCycleEngine.BYTES_PER_MB,
            10L * com.example.domain.MobileDataCycleEngine.BYTES_PER_MB,
            50L * com.example.domain.MobileDataCycleEngine.BYTES_PER_MB,
            100L * com.example.domain.MobileDataCycleEngine.BYTES_PER_MB,
            500L * com.example.domain.MobileDataCycleEngine.BYTES_PER_MB,
            1L * com.example.domain.MobileDataCycleEngine.BYTES_PER_GB
        )
    }
    var showCustomDialog by remember { mutableStateOf(false) }

    TelemetryCard(
        modifier = modifier.testTag("history_threshold_filter_card"),
        contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Minimum Session Data Filter",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = when {
                        safeThreshold <= 0L -> "Showing all $totalSessionCount session(s)"
                        hiddenCount > 0 -> "Hiding $hiddenCount below ${com.example.domain.MobileDataCycleEngine.formatThresholdChipLabel(safeThreshold)}"
                        else -> "Threshold active: ${com.example.domain.MobileDataCycleEngine.formatThresholdChipLabel(safeThreshold)} (all visible)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (safeThreshold > 0L) tc.cyan else tc.textMuted
                )
            }
            OutlinedButton(
                onClick = { showCustomDialog = true },
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("history_threshold_custom_button")
            ) {
                Text("Custom", style = MaterialTheme.typography.labelSmall, color = tc.cyan)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presetBytes.forEach { preset ->
                val label = com.example.domain.MobileDataCycleEngine.formatThresholdChipLabel(preset)
                val selected = safeThreshold == preset
                FilterChip(
                    selected = selected,
                    onClick = { onChangeThresholdBytes(preset) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tc.cyan.copy(alpha = 0.2f),
                        selectedLabelColor = tc.cyan
                    ),
                    modifier = Modifier.testTag("history_threshold_chip_$preset")
                )
            }
        }
    }

    if (showCustomDialog) {
        val currentMb = if (safeThreshold > 0L) {
            (safeThreshold / com.example.domain.MobileDataCycleEngine.BYTES_PER_MB).coerceAtLeast(1L).toString()
        } else {
            ""
        }
        var mbText by remember(safeThreshold) { mutableStateOf(currentMb) }
        var error by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Custom Data Threshold") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Hide sessions whose total data in the active transport view is below this value. Enter 0 to show all sessions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                    OutlinedTextField(
                        value = mbText,
                        onValueChange = { raw ->
                            mbText = raw.filter { it.isDigit() || it == '.' }.take(8)
                            error = null
                        },
                        label = { Text("Minimum Data (MB)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.testTag("history_threshold_mb_input")
                    )
                    if (error != null) {
                        Text(error!!, style = MaterialTheme.typography.bodySmall, color = tc.coral)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = mbText.trim()
                        if (trimmed.isEmpty() || trimmed == "0") {
                            onChangeThresholdBytes(0L)
                            showCustomDialog = false
                            return@TextButton
                        }
                        val mb = trimmed.toDoubleOrNull()
                        if (mb == null || mb < 0.0) {
                            error = "Enter a valid non-negative number in MB."
                            return@TextButton
                        }
                        val bytes = (mb * com.example.domain.MobileDataCycleEngine.BYTES_PER_MB).toLong().coerceAtLeast(0L)
                        onChangeThresholdBytes(bytes)
                        showCustomDialog = false
                    },
                    modifier = Modifier.testTag("history_threshold_apply_button")
                ) { Text("Apply", color = tc.cyan) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
fun MonitoringSessionOverviewCard(
    overview: MonitoringSessionOverview,
    unit: SpeedDisplayUnit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val statusAccent = when (overview.status) {
        MonitoringSessionStatus.ACTIVE -> tc.emerald
        MonitoringSessionStatus.WAITING_FOR_CONNECTION -> tc.amber
        MonitoringSessionStatus.INTERRUPTED -> tc.coral
        MonitoringSessionStatus.STOPPED_BY_USER -> tc.textMuted
        MonitoringSessionStatus.FINALIZED -> tc.cyan
        MonitoringSessionStatus.OFF -> tc.textMuted
    }
    val transportAccent = when {
        overview.hasWifi && overview.hasMobile -> tc.networkTotal
        overview.hasWifi -> tc.wifi
        overview.hasMobile -> tc.mobile
        else -> tc.textMuted
    }

    TelemetryCard(
        onClick = onClick,
        borderColor = if (overview.status.isOpen) statusAccent.copy(alpha = 0.45f) else null,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.testTag("history_session_card_${overview.sessionId}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    QualityTag(text = overview.status.label, accent = statusAccent)
                    QualityTag(text = overview.transportSummaryLabel, accent = transportAccent)
                    QualityTag(
                        text = if (overview.mode == MonitoringMode.KEEP_ON) "Keep ON" else "Mobile Only",
                        accent = tc.textMuted
                    )
                }
                Spacer(Modifier.height(6.dp))
                val startStr = TimeAndFormatUtils.formatDateTime(overview.startTimeMs)
                val endStr = overview.endTimeMs?.let { TimeAndFormatUtils.formatClockTime(it) } ?: "Ongoing"
                Text(
                    text = "$startStr – $endStr",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Session ${overview.sessionId.take(8)} • Confirmed ${TimeAndFormatUtils.formatDurationSeconds(overview.confirmedDurationMs)} (Wall ${TimeAndFormatUtils.formatDurationSeconds(overview.wallDurationMs)})",
                    style = MonoValueSmall.copy(fontSize = 10.5.sp),
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = TimeAndFormatUtils.formatBytes(overview.totalCombinedBytes),
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                    color = transportAccent
                )
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = "Open session details",
                    tint = tc.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "↓ ${TimeAndFormatUtils.formatBytes(overview.totalDownloadedBytes)} (${AdvancedNetworkEngine.formatSpeed(overview.avgDownloadBytesPerSec, unit)})",
                style = MonoValueSmall.copy(fontSize = 11.sp),
                color = tc.download
            )
            Text(
                text = "↑ ${TimeAndFormatUtils.formatBytes(overview.totalUploadedBytes)} (${AdvancedNetworkEngine.formatSpeed(overview.avgUploadBytesPerSec, unit)})",
                style = MonoValueSmall.copy(fontSize = 11.sp),
                color = tc.upload
            )
        }

        if (overview.ambiguousSampleCount > 0 || overview.unavailableSampleCount > 0 || overview.discontinuityCount > 0) {
            Spacer(Modifier.height(5.dp))
            Text(
                text = buildString {
                    append("${overview.confirmedSampleCount} verified")
                    if (overview.ambiguousSampleCount > 0) append(" • ${overview.ambiguousSampleCount} ambiguous")
                    if (overview.unavailableSampleCount > 0) append(" • ${overview.unavailableSampleCount} unavailable")
                    if (overview.discontinuityCount > 0) append(" • ${overview.discontinuityCount} discontinuities")
                },
                style = MonoValueSmall.copy(fontSize = 10.sp),
                color = tc.amber
            )
        }
    }
}

@Composable
fun TimestampSpeedLineChart(
    points: List<TimestampSpeedPoint>,
    unit: SpeedDisplayUnit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val downValues = remember(points, unit) {
        points.map { AdvancedNetworkEngine.convertSpeed(it.downloadBytesPerSec, unit) }
    }
    val upValues = remember(points, unit) {
        points.map { AdvancedNetworkEngine.convertSpeed(it.uploadBytesPerSec, unit) }
    }
    val rawPeak = maxOf(downValues.maxOrNull() ?: 0.0, upValues.maxOrNull() ?: 0.0)
    val (axisMax, axisTicks) = remember(rawPeak, unit) {
        AdvancedNetworkEngine.computeSpeedAxisTicks(rawPeak, unit, stepCount = 4)
    }

    TelemetryCard(modifier = modifier.testTag("session_timestamp_speed_chart")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Session Speed Timeline (${unit.label})", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "Peak ${String.format(Locale.US, "%.2f", rawPeak)} ${unit.label}",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.textMuted
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Breaks cleanly across offline grace periods, transport switches, and discontinuities without synthetic zero fill.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendDot(tc.download, "Download (${unit.label})")
            LegendDot(tc.upload, "Upload (${unit.label})")
        }
        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(186.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(tc.cardElevated.copy(alpha = 0.78f))
                .border(0.8.dp, tc.cardBorder.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                .padding(10.dp)
        ) {
            if (points.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No confirmable speed samples in the active filter.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            } else {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(44.dp)
                            .fillMaxHeight()
                            .padding(end = 6.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        axisTicks.forEach { tick ->
                            Text(
                                text = AdvancedNetworkEngine.formatAxisSpeed(tick),
                                style = MonoValueSmall.copy(fontSize = 9.5.sp),
                                color = tc.textMuted,
                                textAlign = TextAlign.End,
                                maxLines = 1
                            )
                        }
                    }

                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        val w = size.width
                        val h = size.height
                        val topPad = 6.dp.toPx()
                        val bottomPad = 6.dp.toPx()
                        val chartH = (h - topPad - bottomPad).coerceAtLeast(1f)
                        val baseBottomY = topPad + chartH

                        val tickCount = (axisTicks.size - 1).coerceAtLeast(1)
                        for (idx in 0..tickCount) {
                            val frac = idx.toFloat() / tickCount.toFloat()
                            val y = topPad + chartH * frac
                            drawLine(
                                color = tc.cardBorder.copy(alpha = if (idx == tickCount || idx == tickCount / 2) 0.55f else 0.30f),
                                start = Offset(0f, y),
                                end = Offset(w, y),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        val minTs = points.first().timestampMs
                        val spanMs = (points.last().timestampMs - minTs).coerceAtLeast(1L).toDouble()

                        fun drawSegmentedSeries(values: List<Double>, color: Color) {
                            val path = Path()
                            var segmentStarted = false
                            for (i in values.indices) {
                                val pt = points[i]
                                val x = if (points.size == 1) w / 2f else {
                                    ((pt.timestampMs - minTs) / spanMs).toFloat().coerceIn(0f, 1f) * w
                                }
                                val norm = (values[i] / axisMax).toFloat().coerceIn(0f, 1f)
                                val y = baseBottomY - (norm * chartH)
                                if (i == 0 || pt.breakBefore || !segmentStarted) {
                                    path.moveTo(x, y)
                                    segmentStarted = true
                                } else {
                                    path.lineTo(x, y)
                                }
                                drawCircle(color = color, radius = 2.4.dp.toPx(), center = Offset(x, y))
                            }
                            drawPath(
                                path = path,
                                color = color,
                                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }

                        drawSegmentedSeries(upValues, tc.upload)
                        drawSegmentedSeries(downValues, tc.download)
                    }
                }
            }
        }

        if (points.isNotEmpty()) {
            Spacer(Modifier.height(5.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 44.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = TimeAndFormatUtils.formatClockTime(points.first().timestampMs),
                    style = MonoValueSmall.copy(fontSize = 10.sp),
                    color = tc.textMuted
                )
                Text("${points.size} pts", style = MonoValueSmall.copy(fontSize = 9.5.sp), color = tc.textMuted)
                Text(
                    text = TimeAndFormatUtils.formatClockTime(points.last().timestampMs),
                    style = MonoValueSmall.copy(fontSize = 10.sp),
                    color = tc.cyan
                )
            }
        }
    }
}

@Composable
fun TransportTransitionTimelineCard(
    transitions: List<TransportTransitionEvent>,
    startTimeMs: Long,
    endTimeMs: Long?,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(modifier = modifier.testTag("transport_transition_timeline_card")) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GuruIconCircle(Icons.Filled.SwapHoriz, tc.cyan, size = 30.dp, iconSize = 16.dp)
            Column {
                Text("Transport Timeline", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${TimeAndFormatUtils.formatDateTime(startTimeMs)} → ${endTimeMs?.let { TimeAndFormatUtils.formatDateTime(it) } ?: "Active"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (transitions.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Schedule, contentDescription = null, tint = tc.textMuted, modifier = Modifier.size(16.dp))
                Text(
                    text = "Single continuous transport throughout this session window.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                transitions.forEach { ev ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = TimeAndFormatUtils.formatDateTime(ev.timestampMs),
                                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                                color = tc.textMuted
                            )
                            if (ev.note.isNotBlank()) {
                                Text(
                                    text = ev.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (ev.fromTransport != null) {
                                TransportBadgeChip(ev.fromTransport)
                                Text("→", style = MonoValueSmall, color = tc.textMuted)
                            }
                            TransportBadgeChip(ev.toTransport)
                        }
                    }
                }
            }
        }
    }
}
