package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.StandardTimePreset
import com.example.domain.TimeFilterState
import com.example.ui.theme.LocalTelemetryColors

/**
 * Per-package filter bundle for the App Intelligence screen (Part 5).
 * Holds the unified TimeFilterState for the 4 calendar-scoped cards:
 * 24h pattern, weekday average, 11-category ranking card, and cumulative curve.
 */
data class AppIntelligenceFilters(
    val pattern24h: TimeFilterState = DEFAULT,
    val weekdayAvg: TimeFilterState = DEFAULT,
    val ranking: TimeFilterState = DEFAULT,
    val cumulative: TimeFilterState = DEFAULT
) {
    /** True when all 4 cards share the exact same TimeFilterState. */
    val isSynced: Boolean
        get() = pattern24h == weekdayAvg && weekdayAvg == ranking && ranking == cumulative

    fun globalLabel(earliestDate: String? = null): String =
        if (isSynced) pattern24h.badgeLabel(earliestDate = earliestDate) else "Mixed"

    fun applyToAll(state: TimeFilterState): AppIntelligenceFilters = AppIntelligenceFilters(
        pattern24h = state,
        weekdayAvg = state,
        ranking = state,
        cumulative = state
    )

    fun reset(): AppIntelligenceFilters = AppIntelligenceFilters()

    companion object {
        val DEFAULT = TimeFilterState(type = StandardTimePreset.LIFETIME)

        val Saver: Saver<AppIntelligenceFilters, List<String>> = Saver(
            save = { f ->
                listOf(
                    f.pattern24h.encode(),
                    f.weekdayAvg.encode(),
                    f.ranking.encode(),
                    f.cumulative.encode()
                )
            },
            restore = { saved ->
                if (saved.size < 4) AppIntelligenceFilters()
                else AppIntelligenceFilters(
                    pattern24h = TimeFilterState.decode(saved[0], DEFAULT),
                    weekdayAvg = TimeFilterState.decode(saved[1], DEFAULT),
                    ranking = TimeFilterState.decode(saved[2], DEFAULT),
                    cumulative = TimeFilterState.decode(saved[3], DEFAULT)
                )
            }
        )
    }
}

/** Top-bar button next to Complete/Full chip showing active global filter or "Mixed". */
@Composable
fun AppIntelligenceGlobalFilterChip(
    filters: AppIntelligenceFilters,
    earliestDate: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val label = remember(filters, earliestDate) { filters.globalLabel(earliestDate) }
    val isMixed = !filters.isSynced
    val accent = if (isMixed) tc.amber else tc.cyan
    FilterChip(
        selected = true,
        onClick = onClick,
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.FilterList,
                contentDescription = "Global time filter",
                tint = accent
            )
        },
        label = { Text(label, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = accent.copy(alpha = 0.16f),
            selectedLabelColor = accent
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("app_detail_global_filter_chip")
    )
}

/** Bottom sheet allowing the user to apply one TimeFilterState to all 4 cards or reset to Lifetime. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppIntelligenceGlobalFilterSheet(
    filters: AppIntelligenceFilters,
    earliestDate: String?,
    onApplyAll: (TimeFilterState) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(filters) {
        mutableStateOf(if (filters.isSynced) filters.pattern24h else AppIntelligenceFilters.DEFAULT)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "App Time Filter",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (filters.isSynced) {
                    "Apply one time window across 24h pattern, weekday averages, rankings, and cumulative curve."
                } else {
                    "Cards currently use mixed windows. Apply a single window to sync all 4 cards."
                },
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
            StandardTimeFilterBar(
                state = draft,
                onStateChange = { draft = it },
                earliestDate = earliestDate,
                testTagPrefix = "app_global_filter"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onReset()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("app_global_filter_reset_btn")
                ) {
                    Text("Reset")
                }
                Button(
                    onClick = {
                        onApplyAll(draft)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("app_global_filter_apply_btn")
                ) {
                    Text("Apply to all", color = androidx.compose.ui.graphics.Color.Black, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
