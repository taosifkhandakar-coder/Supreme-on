package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.StandardTimePreset
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.resolveTimeFilter
import com.example.domain.stepBackward
import com.example.domain.stepForward
import com.example.ui.screens.TimelineDateRangePickerDialog
import com.example.ui.theme.LocalTelemetryColors

/**
 * The single unified time-filter control used across Supreme ON:
 * - Navigator row: « label » + subtitle date span
 * - 7 preset chips: Today · Last x days · This week · This month · This year · Lifetime · Date range
 * - Last x days opens a number dialog (1–3650, quick chips 7/30/90)
 * - Date range reuses TimelineDateRangePickerDialog
 */
@Composable
fun StandardTimeFilterBar(
    state: TimeFilterState,
    onStateChange: (TimeFilterState) -> Unit,
    earliestDate: String? = null,
    testTagPrefix: String = "time_filter",
    showNavigator: Boolean = true,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val todayDate = TimeAndFormatUtils.todayLocalDate()
    val resolved = remember(state, todayDate, earliestDate) {
        resolveTimeFilter(state, todayDate = todayDate, earliestDate = earliestDate)
    }

    var showLastXDialog by remember { mutableStateOf(false) }
    var showDateRangeDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (showNavigator) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = {
                        onStateChange(stepBackward(state, todayDate = todayDate, earliestDate = earliestDate))
                    },
                    enabled = resolved.canStepBackward,
                    modifier = Modifier.testTag("${testTagPrefix}_prev_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "Previous period",
                        tint = if (resolved.canStepBackward) tc.cyan else tc.textMuted.copy(alpha = 0.35f)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${testTagPrefix}_label")
                ) {
                    Text(
                        text = resolved.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = resolved.spanLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = {
                        onStateChange(stepForward(state, todayDate = todayDate, earliestDate = earliestDate))
                    },
                    enabled = resolved.canStepForward,
                    modifier = Modifier.testTag("${testTagPrefix}_next_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Next period",
                        tint = if (resolved.canStepForward) tc.cyan else tc.textMuted.copy(alpha = 0.35f)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StandardTimePreset.entries.forEach { preset ->
                val selected = state.type == preset
                val chipLabel = when (preset) {
                    StandardTimePreset.LAST_X_DAYS -> if (selected) "Last ${state.lastXDays}d" else "Last x days"
                    else -> preset.label
                }
                FilterChip(
                    selected = selected,
                    onClick = {
                        when (preset) {
                            StandardTimePreset.LAST_X_DAYS -> showLastXDialog = true
                            StandardTimePreset.DATE_RANGE -> showDateRangeDialog = true
                            else -> onStateChange(state.selectPreset(preset))
                        }
                    },
                    label = {
                        Text(
                            text = chipLabel,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1
                        )
                    },
                    leadingIcon = if (preset == StandardTimePreset.DATE_RANGE) {
                        {
                            Icon(
                                imageVector = Icons.Filled.CalendarMonth,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tc.cyan.copy(alpha = 0.2f),
                        selectedLabelColor = tc.cyan,
                        selectedLeadingIconColor = tc.cyan
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("${testTagPrefix}_preset_${preset.name.lowercase()}")
                )
            }
        }
    }

    if (showLastXDialog) {
        LastXDaysDialog(
            initialDays = state.lastXDays,
            onDismiss = { showLastXDialog = false },
            onConfirm = { days ->
                showLastXDialog = false
                onStateChange(
                    state.copy(
                        type = StandardTimePreset.LAST_X_DAYS,
                        lastXDays = days.coerceIn(1, 3650),
                        offset = 0
                    )
                )
            }
        )
    }

    if (showDateRangeDialog) {
        TimelineDateRangePickerDialog(
            initialStartDate = state.rangeStart?.takeIf { it.length == 10 } ?: resolved.startDate,
            initialEndDate = state.rangeEnd?.takeIf { it.length == 10 } ?: resolved.endDate,
            onDismiss = { showDateRangeDialog = false },
            onConfirmRange = { start, end ->
                showDateRangeDialog = false
                onStateChange(
                    state.copy(
                        type = StandardTimePreset.DATE_RANGE,
                        rangeStart = minOf(start, end),
                        rangeEnd = maxOf(start, end),
                        offset = 0
                    )
                )
            }
        )
    }
}

@Composable
private fun LastXDaysDialog(
    initialDays: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val tc = LocalTelemetryColors.current
    var text by remember { mutableStateOf(initialDays.coerceIn(1, 3650).toString()) }
    val parsed = text.toIntOrNull()
    val valid = parsed != null && parsed in 1..3650

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Last x days") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Choose how many trailing calendar days to include (1–3650).",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(7, 30, 90).forEach { quick ->
                        FilterChip(
                            selected = parsed == quick,
                            onClick = { text = quick.toString() },
                            label = { Text("${quick}d") },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("last_x_quick_$quick")
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { raw -> text = raw.filter { it.isDigit() }.take(4) },
                    label = { Text("Days") },
                    singleLine = true,
                    isError = !valid,
                    supportingText = if (!valid) {
                        { Text("Enter a number from 1 to 3650") }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("last_x_days_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (valid) onConfirm(parsed!!) },
                enabled = valid,
                modifier = Modifier.testTag("last_x_days_confirm")
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
