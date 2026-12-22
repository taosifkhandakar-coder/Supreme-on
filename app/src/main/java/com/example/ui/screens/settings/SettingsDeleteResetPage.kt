package com.example.ui.screens.settings

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.TimeAndFormatUtils
import com.example.domain.WeeklyCalendarUtils
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.HistoryDeleteCategory
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class DeleteScopePreset(val label: String) {
    TODAY("Today"),
    LAST_7("Last 7 days"),
    LAST_30("Last 30 days"),
    ALL_TIME("All time"),
    CUSTOM("Custom range")
}

sealed interface DeleteTarget {
    val key: String
    val title: String
    val removesDesc: String
    val keepsDesc: String
    val sideEffectNote: String
    val supportsDateScope: Boolean

    data class Measured(
        val category: HistoryDeleteCategory,
        override val title: String,
        override val removesDesc: String,
        override val keepsDesc: String,
        override val sideEffectNote: String,
        val icon: ImageVector
    ) : DeleteTarget {
        override val key: String = category.name
        override val supportsDateScope: Boolean = true
    }
}

data class DeleteRowStats(
    val rowCount: Int,
    val minDate: String? = null,
    val maxDate: String? = null
)

@Composable
fun DeleteResetCategoryPage(
    lastBackupEpochMs: Long,
    onLoadLiveStats: suspend () -> Map<String, DeleteRowStats>,
    onComputeDryRun: suspend (DeleteTarget, String, String) -> List<Pair<String, Int>>,
    onExecuteDelete: (DeleteTarget, String, String) -> Unit,
    onCreateBackupFirst: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val today = remember { TimeAndFormatUtils.todayLocalDate() }
    var scopePreset by remember { mutableStateOf(DeleteScopePreset.ALL_TIME) }
    var customStart by remember { mutableStateOf(WeeklyCalendarUtils.shiftLocalDate(today, -29)) }
    var customEnd by remember { mutableStateOf(today) }
    var liveStats by remember { mutableStateOf<Map<String, DeleteRowStats>>(emptyMap()) }
    var statsRefreshNonce by remember { mutableIntStateOf(0) }
    var pendingTarget by remember { mutableStateOf<DeleteTarget?>(null) }
    val pageScope = androidx.compose.runtime.rememberCoroutineScope()

    LaunchedEffect(statsRefreshNonce) {
        liveStats = onLoadLiveStats()
    }

    val earliestLiveDate = remember(liveStats) {
        liveStats.values.mapNotNull { it.minDate }.filter { it.length == 10 }.minOrNull()
    }
    val allTimeStart = remember(earliestLiveDate) {
        if (earliestLiveDate != null && earliestLiveDate < "2000-01-01") earliestLiveDate else "2000-01-01"
    }

    val (resolvedStart, resolvedEnd) = when (scopePreset) {
        DeleteScopePreset.TODAY -> today to today
        DeleteScopePreset.LAST_7 -> WeeklyCalendarUtils.shiftLocalDate(today, -6) to today
        DeleteScopePreset.LAST_30 -> WeeklyCalendarUtils.shiftLocalDate(today, -29) to today
        DeleteScopePreset.ALL_TIME -> allTimeStart to today
        DeleteScopePreset.CUSTOM -> {
            val s = customStart.trim()
            val e = customEnd.trim()
            if (s <= e) s to e else e to s
        }
    }
    val datePattern = Regex("""\d{4}-\d{2}-\d{2}""")
    val datesValid = datePattern.matches(resolvedStart) && datePattern.matches(resolvedEnd) && resolvedStart <= resolvedEnd
    val backupIsStaleOrMissing = lastBackupEpochMs <= 0L || (System.currentTimeMillis() - lastBackupEpochMs) > 24L * 3_600_000L

    val everythingTarget = remember {
        DeleteTarget.Measured(
            HistoryDeleteCategory.COMPLETE,
            "Delete complete monitoring history",
            "Erases ALL measured, recovered, estimated, coverage ledger & log entries for the selected date range.",
            "Settings, preferences & rows outside the selected range are preserved.",
            "After deleting, recovery and estimation re-run for data Android still retains in its system buffer. Single-category deletion is disabled to keep all metrics synchronized.",
            Icons.Filled.DeleteForever
        )
    }

    SectionHeader(
        title = "Delete & Reset",
        subtitle = "Complete deletion only (all categories together) for your selected date range"
    )

    // Inline scope chips
    TelemetryCard {
        Text("Deletion Scope", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(6.dp))
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            DeleteScopePreset.entries.forEach { preset ->
                FilterChip(
                    selected = scopePreset == preset,
                    onClick = { scopePreset = preset },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("delete_scope_${preset.name.lowercase()}")
                )
            }
        }
        if (scopePreset == DeleteScopePreset.CUSTOM) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = customStart,
                    onValueChange = { customStart = it },
                    label = { Text("From") },
                    singleLine = true,
                    isError = !datesValid,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = customEnd,
                    onValueChange = { customEnd = it },
                    label = { Text("To") },
                    singleLine = true,
                    isError = !datesValid,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Text(
            text = "Active range: $resolvedStart → $resolvedEnd",
            style = MonoValueSmall,
            color = if (datesValid) tc.cyan else tc.coral,
            modifier = Modifier.padding(top = 6.dp)
        )
    }

    // Complete delete only (all categories together for selected date range)
    TelemetryCard(borderColor = tc.coral.copy(alpha = 0.55f)) {
        Text(
            "Complete History Delete",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = tc.coral
        )
        Text(
            text = "All categories are deleted together to keep screen time, apps, battery, network & estimates strictly in sync.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
        Spacer(Modifier.height(8.dp))
        DeleteTargetRow(
            target = everythingTarget,
            icon = everythingTarget.icon,
            stats = liveStats[everythingTarget.key],
            enabled = datesValid,
            onDeleteClick = { pendingTarget = everythingTarget }
        )
    }

    // Dry-run confirmation dialog with backup nudge + checkbox + hold-to-confirm
    pendingTarget?.let { target ->
        var dryRunCounts by remember(target, resolvedStart, resolvedEnd) { mutableStateOf<List<Pair<String, Int>>?>(null) }
        var securityAck by remember(target) { mutableStateOf(false) }
        var isHolding by remember(target) { mutableStateOf(false) }
        var holdProgress by remember(target) { mutableFloatStateOf(0f) }
        var secondsRemaining by remember(target) { mutableIntStateOf(5) }
        val haptic = LocalHapticFeedback.current

        LaunchedEffect(target, resolvedStart, resolvedEnd) {
            dryRunCounts = onComputeDryRun(target, resolvedStart, resolvedEnd)
        }

        LaunchedEffect(isHolding, securityAck) {
            if (!isHolding || !securityAck) {
                holdProgress = 0f
                secondsRemaining = 5
                return@LaunchedEffect
            }
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            val holdDurationMs = 5_000L
            val startedAtMs = SystemClock.elapsedRealtime()
            while (isHolding && securityAck) {
                val elapsed = SystemClock.elapsedRealtime() - startedAtMs
                holdProgress = (elapsed.toFloat() / holdDurationMs.toFloat()).coerceIn(0f, 1f)
                secondsRemaining = (((holdDurationMs - elapsed) + 999L) / 1000L).toInt().coerceIn(0, 5)
                if (elapsed >= holdDurationMs) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onExecuteDelete(target, resolvedStart, resolvedEnd)
                    pendingTarget = null
                    pageScope.launch {
                        delay(500L)
                        statsRefreshNonce += 1
                    }
                    break
                }
                delay(16L)
            }
        }

        AlertDialog(
            onDismissRequest = {
                isHolding = false
                pendingTarget = null
            },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Security, contentDescription = "Confirm deletion", tint = tc.coral)
                    Text("Confirm Deletion", color = tc.coral)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(target.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    if (target.supportsDateScope) {
                        Text("Range: $resolvedStart → $resolvedEnd", style = MonoValueSmall, color = tc.coral)
                    } else {
                        Text("Scope: All derived records", style = MonoValueSmall, color = tc.amber)
                    }

                    // Dry-run exact counts per table
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(tc.cardElevated)
                            .border(0.8.dp, tc.cardBorder, RoundedCornerShape(10.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text("Dry-run impact", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = tc.textMuted)
                        val counts = dryRunCounts
                        if (counts == null) {
                            Text("Counting affected rows…", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                        } else if (counts.isEmpty()) {
                            Text("0 rows matched", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                        } else {
                            counts.forEach { (tbl, cnt) ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(tbl, style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                                    Text("$cnt rows", style = MonoValueSmall, color = if (cnt > 0) tc.coral else tc.textMuted)
                                }
                            }
                        }
                    }

                    // Side effects notice
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(tc.amber.copy(alpha = 0.10f))
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = tc.amber, modifier = Modifier.size(16.dp))
                        Text(target.sideEffectNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }

                    // Backup nudge if none or >24h old
                    if (backupIsStaleOrMissing) {
                        Button(
                            onClick = {
                                isHolding = false
                                pendingTarget = null
                                onCreateBackupFirst()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tc.emerald),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().testTag("delete_create_backup_first_btn")
                        ) {
                            Icon(Icons.Filled.Backup, contentDescription = null, tint = Color.Black, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Create backup first", color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Acknowledgement checkbox
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(tc.cardElevated)
                            .border(0.8.dp, if (securityAck) tc.coral.copy(alpha = 0.55f) else tc.cardBorder, RoundedCornerShape(12.dp))
                            .clickable {
                                securityAck = !securityAck
                                if (!securityAck) isHolding = false
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("delete_security_checkbox"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = securityAck,
                            onCheckedChange = {
                                securityAck = it
                                if (!it) isHolding = false
                            },
                            colors = CheckboxDefaults.colors(checkedColor = tc.coral, checkmarkColor = Color.White)
                        )
                        Text(
                            "I understand this permanently erases the selected data",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    // Hold 5s button
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (securityAck) tc.coral.copy(alpha = 0.14f) else tc.cardElevated.copy(alpha = 0.55f))
                            .border(1.dp, if (securityAck) tc.coral else tc.cardBorder.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                            .pointerInput(securityAck, target, resolvedStart, resolvedEnd) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (!securityAck) return@awaitEachGesture
                                    down.consume()
                                    isHolding = true
                                    try {
                                        waitForUpOrCancellation()
                                    } finally {
                                        isHolding = false
                                    }
                                }
                            }
                            .testTag("delete_hold_5s_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        if (holdProgress > 0f) {
                            Box(modifier = Modifier.matchParentSize().align(Alignment.CenterStart)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(holdProgress)
                                        .fillMaxHeight()
                                        .background(tc.coral.copy(alpha = 0.45f))
                                )
                            }
                        }
                        Text(
                            text = when {
                                !securityAck -> "Check confirmation above to unlock"
                                isHolding -> "Keep holding • Deleting in ${secondsRemaining}s"
                                else -> "Tap & Hold 5s to Delete Permanently"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 12.5.sp),
                            color = if (securityAck) tc.coral else tc.textMuted
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = {
                        isHolding = false
                        pendingTarget = null
                    },
                    modifier = Modifier.testTag("delete_step2_cancel")
                ) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DeleteTargetRow(
    target: DeleteTarget,
    icon: ImageVector,
    stats: DeleteRowStats?,
    enabled: Boolean,
    onDeleteClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GuruIconCircle(icon, tc.textMuted, size = 30.dp, iconSize = 16.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(target.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                Text(target.removesDesc, style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                val keepsText = if (target.keepsDesc.startsWith("Keeps", ignoreCase = true)) {
                    target.keepsDesc
                } else {
                    "Keeps: ${target.keepsDesc}"
                }
                Text(keepsText, style = MaterialTheme.typography.labelSmall, color = tc.emerald)
                stats?.let { st ->
                    val span = if (!st.minDate.isNullOrBlank() && !st.maxDate.isNullOrBlank()) " • ${st.minDate} → ${st.maxDate}" else ""
                    Text("${st.rowCount} rows$span", style = MonoValueSmall.copy(fontSize = 10.sp), color = tc.cyan)
                }
            }
            OutlinedButton(
                onClick = onDeleteClick,
                enabled = enabled,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = tc.coral),
                modifier = Modifier.testTag("delete_btn_${target.key.lowercase()}")
            ) {
                Text("Delete", color = if (enabled) tc.coral else tc.textMuted)
            }
        }
    }
}
