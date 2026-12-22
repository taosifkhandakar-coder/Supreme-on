package com.example.ui.components

import android.graphics.drawable.Drawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.TrueBatteryFilterPreset
import com.example.domain.TrueBatteryRangeBundle
import com.example.domain.TrueBatteryTrendGranularity
import com.example.domain.TrueBatteryTrendPoint
import com.example.monitoring.TrueBatteryCollectionState
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.TrueBatterySortOption
import com.example.ui.viewmodel.TrueBatteryViewMode

fun LazyListScope.trueBatteryTabItems(
    collectionState: TrueBatteryCollectionState,
    bundle: TrueBatteryRangeBundle,
    trends: List<TrueBatteryTrendPoint>,
    selectedPreset: TrueBatteryFilterPreset,
    customStart: String,
    customEnd: String,
    viewMode: TrueBatteryViewMode,
    sortOption: TrueBatterySortOption,
    includeSystem: Boolean,
    searchQuery: String,
    trendGranularity: TrueBatteryTrendGranularity,
    onSelectPreset: (TrueBatteryFilterPreset) -> Unit,
    onApplyCustomRange: (String, String) -> Unit,
    onSelectViewMode: (TrueBatteryViewMode) -> Unit,
    onSelectSort: (TrueBatterySortOption) -> Unit,
    onToggleIncludeSystem: (Boolean) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectTrendGranularity: (TrueBatteryTrendGranularity) -> Unit,
    onRequestShizuku: () -> Unit,
    onRefreshNow: () -> Unit,
    onOpenAuthGuide: () -> Unit,
    onOpenAppDetail: (String) -> Unit,
    getAppIcon: (String) -> Drawable?,
    trueBatteryEnabled: Boolean = true,
    calibrationEpochMs: Long = 0L,
    onToggleTrueBattery: (Boolean) -> Unit = {},
    onCalibrateFreshStart: () -> Unit = {}
) {
    item(key = "true_bat_controls") {
        val tc = LocalTelemetryColors.current
        val calText = remember(calibrationEpochMs) {
            if (calibrationEpochMs > 0L) {
                val fmt = java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
                "Fresh baseline set ${fmt.format(java.util.Date(calibrationEpochMs))} (history kept)"
            } else {
                "Tracks incremental hardware battery drain without dumping history"
            }
        }
        TelemetryCard(contentPadding = PaddingValues(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("True Battery Engine", style = MaterialTheme.typography.titleMedium)
                        QualityTag(
                            if (trueBatteryEnabled) "ON" else "OFF",
                            if (trueBatteryEnabled) tc.emerald else tc.textMuted
                        )
                    }
                    Text(
                        text = if (trueBatteryEnabled) calText else "Completely paused — zero dumpsys polling or CPU wakeups",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
                Switch(
                    checked = trueBatteryEnabled,
                    onCheckedChange = onToggleTrueBattery,
                    modifier = Modifier.testTag("true_bat_master_switch")
                )
            }
            if (trueBatteryEnabled) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onCalibrateFreshStart,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("true_bat_calibrate_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.RestartAlt,
                        contentDescription = "Calibrate True Battery fresh start",
                        tint = tc.amber
                    )
                    Spacer(Modifier.padding(start = 6.dp))
                    Text(
                        text = "Calibrate Fresh Start (Keep History)",
                        style = MaterialTheme.typography.labelLarge,
                        color = tc.amber
                    )
                }
            }
        }
    }

    item(key = "true_bat_auth_banner") {
        TrueBatteryStatusBannerCard(
            collectionState = collectionState,
            overview = bundle.overview,
            onRequestShizuku = onRequestShizuku,
            onRefreshNow = onRefreshNow,
            onOpenAuthGuide = onOpenAuthGuide
        )
    }

    item(key = "true_bat_filter_bar") {
        TrueBatteryFilterStrip(
            selectedPreset = selectedPreset,
            customStart = customStart,
            customEnd = customEnd,
            onSelectPreset = onSelectPreset,
            onApplyCustomRange = onApplyCustomRange
        )
    }

    item(key = "true_bat_overview_hero") {
        TrueBatteryOverviewHeroCard(overview = bundle.overview)
    }

    item(key = "true_bat_trends") {
        TrueBatteryTrendsCard(
            trends = trends,
            granularity = trendGranularity,
            onSelectGranularity = onSelectTrendGranularity
        )
    }

    if (bundle.overview.cpuMah != null || bundle.overview.gpuMah != null ||
        bundle.overview.networkMah != null || bundle.overview.wakelockMah != null
    ) {
        item(key = "true_bat_drivers") {
            TrueBatteryResourceDriversCard(
                cpuMah = bundle.overview.cpuMah,
                gpuMah = bundle.overview.gpuMah,
                networkMah = bundle.overview.networkMah,
                wakelockMah = bundle.overview.wakelockMah,
                otherMah = bundle.overview.otherResourceMah
            )
        }
    }

    item(key = "true_bat_app_filters") {
        val tc = LocalTelemetryColors.current
        TelemetryCard(contentPadding = PaddingValues(12.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("Search True Battery apps…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("true_bat_search_input")
            )
            Spacer(Modifier.height(8.dp))
            GuruSegmentedBar(
                items = TrueBatteryViewMode.entries.map { it.label },
                selectedIndex = TrueBatteryViewMode.entries.indexOf(viewMode).coerceAtLeast(0),
                onSelect = { idx -> onSelectViewMode(TrueBatteryViewMode.entries[idx]) },
                testTags = listOf("true_bat_mode_combined", "true_bat_mode_fg", "true_bat_mode_bg"),
                activeColor = if (viewMode == TrueBatteryViewMode.FOREGROUND) tc.cyan else tc.amber
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Include system apps", style = MaterialTheme.typography.bodyMedium)
                Switch(
                    checked = includeSystem,
                    onCheckedChange = onToggleIncludeSystem,
                    modifier = Modifier.testTag("true_bat_sys_switch")
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TrueBatterySortOption.entries.forEach { opt ->
                    FilterChip(
                        selected = sortOption == opt,
                        onClick = { onSelectSort(opt) },
                        label = { Text(opt.label, style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = tc.amber.copy(alpha = 0.2f),
                            selectedLabelColor = tc.amber
                        ),
                        modifier = Modifier.testTag("true_bat_sort_${opt.name.lowercase()}")
                    )
                }
            }
        }
    }

    val filteredSorted = bundle.apps
        .asSequence()
        .filter { includeSystem || !it.isSystemApp }
        .filter { app ->
            searchQuery.isBlank() ||
                app.appName.contains(searchQuery, ignoreCase = true) ||
                app.packageName.contains(searchQuery, ignoreCase = true)
        }
        .filter { app ->
            when (viewMode) {
                TrueBatteryViewMode.COMBINED -> app.totalMah > 0.0
                TrueBatteryViewMode.FOREGROUND -> app.foregroundMah > 0.0
                TrueBatteryViewMode.BACKGROUND -> app.backgroundMah > 0.0
            }
        }
        .sortedByDescending { app ->
            when (sortOption) {
                TrueBatterySortOption.TOTAL_MAH -> app.totalMah
                TrueBatterySortOption.FOREGROUND_MAH -> app.foregroundMah
                TrueBatterySortOption.BACKGROUND_MAH -> app.backgroundMah
                TrueBatterySortOption.ENERGY_J -> app.totalEnergyJ
                TrueBatterySortOption.MAH_PER_HR -> app.mahPerHour ?: -1.0
                TrueBatterySortOption.ACTIVE_TIME -> app.activeDurationMs.toDouble()
            }
        }
        .toList()

    if (filteredSorted.isEmpty()) {
        item(key = "true_bat_empty_apps") {
            TelemetryCard {
                EmptyTelemetryState(
                    icon = Icons.Filled.Verified,
                    title = "No True Battery App Records Yet",
                    subtitle = "Measured daily per-app CPU, GPU, Radio & Wakelock totals record here while Shizuku or ADB access is active."
                )
            }
        }
    } else {
        val maxMah = filteredSorted.maxOf { app ->
            when (viewMode) {
                TrueBatteryViewMode.COMBINED -> app.totalMah
                TrueBatteryViewMode.FOREGROUND -> app.foregroundMah
                TrueBatteryViewMode.BACKGROUND -> app.backgroundMah
            }
        }.coerceAtLeast(1e-4)

        itemsIndexed(filteredSorted, key = { _, app -> "true_bat_${app.packageName}" }) { idx, app ->
            TrueBatteryRankedAppCard(
                rank = idx + 1,
                app = app,
                icon = getAppIcon(app.packageName),
                viewMode = viewMode,
                maxMetricMah = maxMah,
                onClick = { onOpenAppDetail(app.packageName) }
            )
        }
    }
}

@Composable
private fun TrueBatteryFilterStrip(
    selectedPreset: TrueBatteryFilterPreset,
    customStart: String,
    customEnd: String,
    onSelectPreset: (TrueBatteryFilterPreset) -> Unit,
    onApplyCustomRange: (String, String) -> Unit
) {
    val tc = LocalTelemetryColors.current
    var showCustomDialog by remember { mutableStateOf(false) }

    val todayStr = com.example.domain.TimeAndFormatUtils.todayLocalDate()
    val mappedState = remember(selectedPreset, customStart, customEnd) {
        when (selectedPreset) {
            TrueBatteryFilterPreset.TODAY -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.TODAY, offset = 0)
            TrueBatteryFilterPreset.YESTERDAY -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.TODAY, offset = -1)
            TrueBatteryFilterPreset.LAST_7_DAYS -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LAST_X_DAYS, lastXDays = 7, offset = 0)
            TrueBatteryFilterPreset.LAST_30_DAYS -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LAST_X_DAYS, lastXDays = 30, offset = 0)
            TrueBatteryFilterPreset.LAST_90_DAYS -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LAST_X_DAYS, lastXDays = 90, offset = 0)
            TrueBatteryFilterPreset.THIS_WEEK -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.THIS_WEEK, offset = 0)
            TrueBatteryFilterPreset.THIS_MONTH -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.THIS_MONTH, offset = 0)
            TrueBatteryFilterPreset.ALL_TIME -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LIFETIME, offset = 0)
            TrueBatteryFilterPreset.CUSTOM -> com.example.domain.TimeFilterState(
                type = com.example.domain.StandardTimePreset.DATE_RANGE,
                rangeStart = customStart,
                rangeEnd = customEnd,
                offset = 0
            )
        }
    }
    var localStateRaw by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(mappedState.encode())
    }
    val localState = com.example.domain.TimeFilterState.decode(localStateRaw, fallback = mappedState)
    var lastSentPreset by remember { mutableStateOf<TrueBatteryFilterPreset?>(selectedPreset) }
    var lastSentStart by remember { mutableStateOf(customStart) }
    var lastSentEnd by remember { mutableStateOf(customEnd) }

    androidx.compose.runtime.LaunchedEffect(selectedPreset, customStart, customEnd) {
        val externalChanged = selectedPreset != lastSentPreset ||
            (selectedPreset == TrueBatteryFilterPreset.CUSTOM && (customStart != lastSentStart || customEnd != lastSentEnd))
        if (externalChanged) {
            localStateRaw = mappedState.encode()
            lastSentPreset = selectedPreset
            lastSentStart = customStart
            lastSentEnd = customEnd
        }
    }

    StandardTimeFilterBar(
        state = localState,
        onStateChange = { next ->
            localStateRaw = next.encode()
            val win = com.example.domain.resolveTimeFilter(next, todayDate = todayStr)
            when {
                next.type == com.example.domain.StandardTimePreset.TODAY && next.offset == 0 ->
                    onSelectPreset(TrueBatteryFilterPreset.TODAY)
                next.type == com.example.domain.StandardTimePreset.TODAY && next.offset == -1 ->
                    onSelectPreset(TrueBatteryFilterPreset.YESTERDAY)
                next.type == com.example.domain.StandardTimePreset.LAST_X_DAYS && next.lastXDays == 7 && next.offset == 0 ->
                    onSelectPreset(TrueBatteryFilterPreset.LAST_7_DAYS)
                next.type == com.example.domain.StandardTimePreset.LAST_X_DAYS && next.lastXDays == 30 && next.offset == 0 ->
                    onSelectPreset(TrueBatteryFilterPreset.LAST_30_DAYS)
                next.type == com.example.domain.StandardTimePreset.LAST_X_DAYS && next.lastXDays == 90 && next.offset == 0 ->
                    onSelectPreset(TrueBatteryFilterPreset.LAST_90_DAYS)
                next.type == com.example.domain.StandardTimePreset.THIS_WEEK && next.offset == 0 ->
                    onSelectPreset(TrueBatteryFilterPreset.THIS_WEEK)
                next.type == com.example.domain.StandardTimePreset.THIS_MONTH && next.offset == 0 ->
                    onSelectPreset(TrueBatteryFilterPreset.THIS_MONTH)
                next.type == com.example.domain.StandardTimePreset.LIFETIME ->
                    onSelectPreset(TrueBatteryFilterPreset.ALL_TIME)
                else -> {
                    lastSentPreset = TrueBatteryFilterPreset.CUSTOM
                    lastSentStart = win.startDate
                    lastSentEnd = win.endDate
                    onApplyCustomRange(win.startDate, win.endDate)
                }
            }
        },
        testTagPrefix = "true_bat_filter"
    )

    if (showCustomDialog) {
        var startInput by remember { mutableStateOf(customStart) }
        var endInput by remember { mutableStateOf(customEnd) }
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("True Battery Custom Range") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = startInput,
                        onValueChange = { startInput = it },
                        label = { Text("Start Date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = endInput,
                        onValueChange = { endInput = it },
                        label = { Text("End Date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onApplyCustomRange(startInput.trim(), endInput.trim())
                    showCustomDialog = false
                }) { Text("Apply", color = tc.amber) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) { Text("Cancel") }
            }
        )
    }
}
