package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.RecoveryOverviewSnapshot
import com.example.domain.RecoveryRunState
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.TimeAndFormatUtils
import com.example.ui.theme.LocalTelemetryColors

/**
 * Compact header mode pill opening a bottom sheet to switch Complete ↔ Full instantaneously.
 * Reserves a minimum 48.dp interactive touch target.
 */
@Composable
fun ScreenTimeModeChip(
    mode: ScreenTimeDisplayMode,
    hasRecoveredData: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val isFull = mode == ScreenTimeDisplayMode.FULL
    val accent = if (isFull && hasRecoveredData) tc.amber else tc.cyan
    val label = when {
        isFull -> "Full"
        else -> "Complete"
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("screen_time_mode_chip"),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isFull && hasRecoveredData) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(tc.amber)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent
            )
        }
    }
}

/**
 * Full-width segmented selector for Complete (Measured Only) vs Full (Measured + Recovered) mode.
 */
@Composable
fun ScreenTimeModeSegmentedControl(
    mode: ScreenTimeDisplayMode,
    onSelect: (ScreenTimeDisplayMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf(ScreenTimeDisplayMode.COMPLETE, ScreenTimeDisplayMode.FULL).forEach { option ->
            val selected = option == mode
            val accent = if (option == ScreenTimeDisplayMode.FULL) tc.amber else tc.cyan
            FilterChip(
                selected = selected,
                onClick = { onSelect(option) },
                label = {
                    Text(
                        text = if (option == ScreenTimeDisplayMode.COMPLETE) "Complete" else "Full",
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    )
                },
                leadingIcon = if (selected) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else null,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accent.copy(alpha = 0.2f),
                    selectedLabelColor = accent,
                    selectedLeadingIconColor = accent
                ),
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("screen_time_mode_${option.key.lowercase()}")
            )
        }
    }
}

/**
 * Bottom sheet switcher triggered by [ScreenTimeModeChip].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenTimeModeBottomSheet(
    mode: ScreenTimeDisplayMode,
    overview: RecoveryOverviewSnapshot,
    onSelectMode: (ScreenTimeDisplayMode) -> Unit,
    onOpenHelp: () -> Unit,
    onDismiss: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Screen-Time Display Mode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onOpenHelp) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = "What is recovered screen time?",
                        tint = tc.cyan
                    )
                }
            }
            ScreenTimeModeSegmentedControl(
                mode = mode,
                onSelect = { onSelectMode(it) }
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Complete (default): Shows only directly measured screen time recorded by Supreme ON.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
                Text(
                    text = "Full: Adds gap-only recovered screen time from Android Usage Events (shown with diagonal hatching). Battery mAh, energy, and drain rates always stay measured-only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            if (overview.hasAnyRecoveredData) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = tc.amber.copy(alpha = 0.1f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProvenanceLegendSwatch(isRecovered = true)
                        Text(
                            text = "Recovered stored: ${TimeAndFormatUtils.formatDurationSeconds(overview.totalRecoveredDeviceScreenOnMs)} screen-on · ${TimeAndFormatUtils.formatDurationSeconds(overview.totalRecoveredAppMs)} app time",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.amber
                        )
                    }
                }
            }
            TextButton(
                onClick = onOpenHelp,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text("What is recovered screen time?")
            }
        }
    }
}

/**
 * Dialog explaining recovered screen time, API 28+ device-window reconstruction, and measured-only invariants.
 */
@Composable
fun RecoveredScreenTimeHelpDialog(onDismiss: () -> Unit) {
    val tc = LocalTelemetryColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Complete vs Full mode") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "If Supreme ON was closed, killed by OEM battery saving, or before Usage Access was enabled, Android may still retain recent Usage Events (typically 7–10 days).",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "• Complete mode (default): Strictly measured data recorded directly by Supreme ON.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "• Full mode: Adds gap-only recovered screen time (Usage Events) and OS-recovered Wi-Fi/mobile data totals (NetworkStatsManager), plus statistically estimated battery mAh and energy (J) for those recovered windows (labeled \"est.\" with diagonal amber hatching). Network usage is never estimated.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "• Measured-only invariants: Live current, voltage, power, remaining-time predictions, drain rates, battery health, capacity, temperature, sessions, and USB logs NEVER use estimates or recovered data.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "• Protected baselines: Estimated and recovered records are stored in separate tables and are never read back when learning your app profiles.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProvenanceLegendSwatch(isRecovered = false)
                        Text("Measured", style = MaterialTheme.typography.labelSmall, color = tc.cyan)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProvenanceLegendSwatch(isRecovered = true)
                        Text("Recovered / est.", style = MaterialTheme.typography.labelSmall, color = tc.amber)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Got it") }
        }
    )
}

/**
 * Full-width one-tap segmented switch for Complete (measured only) vs Full (measured + recovered + estimated).
 * Preserves test tags screen_time_mode_complete and screen_time_mode_full.
 */
@Composable
fun ScreenTimeModeSegmentedSwitch(
    mode: ScreenTimeDisplayMode,
    onSelect: (ScreenTimeDisplayMode) -> Unit,
    onOpenHelp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = tc.cardElevated,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                .padding(3.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    Triple(ScreenTimeDisplayMode.COMPLETE, "Complete", "Measured only"),
                    Triple(ScreenTimeDisplayMode.FULL, "Full", "Measured + recovered + est.")
                ).forEach { (option, title, sub) ->
                    val selected = option == mode
                    val accent = if (option == ScreenTimeDisplayMode.FULL) tc.amber else tc.cyan
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(11.dp))
                            .background(if (selected) accent.copy(alpha = 0.18f) else Color.Transparent)
                            .border(
                                width = if (selected) 1.dp else 0.dp,
                                color = if (selected) accent.copy(alpha = 0.55f) else Color.Transparent,
                                shape = RoundedCornerShape(11.dp)
                            )
                            .clickable { onSelect(option) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("screen_time_mode_${option.key.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) accent else tc.textMuted,
                                maxLines = 1
                            )
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) accent.copy(alpha = 0.85f) else tc.textMuted.copy(alpha = 0.75f),
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (mode == ScreenTimeDisplayMode.COMPLETE) {
                    "Showing strictly measured data recorded by Supreme ON."
                } else {
                    "Showing measured data plus gap-only recovered & estimated (est.) values."
                },
                style = MaterialTheme.typography.labelSmall,
                color = tc.textMuted,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onOpenHelp,
                modifier = Modifier.testTag("home_mode_help_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                    contentDescription = "Explain Complete and Full mode",
                    tint = if (mode == ScreenTimeDisplayMode.FULL) tc.amber else tc.cyan,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Compact amber "est." badge for Full-mode rows containing estimated battery or energy values.
 */
@Composable
fun EstimatedTag(
    label: String = "est.",
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val base = modifier
        .let { if (onClick != null) it.minimumInteractiveComponentSize().clickable(onClick = onClick) else it }
        .clip(RoundedCornerShape(6.dp))
        .background(tc.amber.copy(alpha = 0.16f))
        .border(0.8.dp, tc.amber.copy(alpha = 0.48f), RoundedCornerShape(6.dp))
        .padding(horizontal = 5.dp, vertical = 1.dp)
    Box(modifier = base, contentAlignment = Alignment.Center) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tc.amber
        )
    }
}

/**
 * Dialog shown when a user taps an "est." badge or hatched amber bar to explain provenance.
 */
@Composable
fun EstimatedExplanationDialog(
    sourceDetail: String = "Derived from your measured per-app baselines with recency decay and category shrinkage.",
    confidenceLabel: String? = null,
    onDismiss: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Estimated value (est.)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = sourceDetail,
                    style = MaterialTheme.typography.bodySmall
                )
                if (!confidenceLabel.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ProvenanceLegendSwatch(isRecovered = true)
                        Text(
                            text = "Model confidence: $confidenceLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.amber,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Text(
                    text = "Switch back to Complete mode at any time to view strictly measured values. Estimates never overwrite measured rows.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Got it") }
        }
    )
}

/**
 * Full-mode status line displayed under the Home mode switch.
 */
@Composable
fun EstimationStatusLine(
    hasRecoveredData: Boolean,
    lastRunAtMs: Long,
    appsProfiled: Int,
    confidenceLabel: String,
    isRunning: Boolean,
    onRecoverClick: () -> Unit,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = tc.amber.copy(alpha = 0.09f),
        modifier = modifier
            .fillMaxWidth()
            .border(0.8.dp, tc.amber.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
            .clickable(onClick = if (hasRecoveredData) onInfoClick else onRecoverClick)
            .testTag("home_estimation_status_line")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (!hasRecoveredData) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = null,
                        tint = tc.amber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "No recovered gaps yet — scan Android Usage Events to backfill.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.textMuted
                    )
                }
                TextButton(
                    onClick = onRecoverClick,
                    modifier = Modifier.testTag("home_recover_past_btn")
                ) {
                    Text("Recover past screen time", color = tc.amber, fontWeight = FontWeight.SemiBold)
                }
            } else {
                val rel = if (lastRunAtMs > 0L) {
                    val diffMin = ((System.currentTimeMillis() - lastRunAtMs).coerceAtLeast(0L) / 60_000L)
                    when {
                        diffMin < 1L -> "just now"
                        diffMin < 60L -> "${diffMin}m ago"
                        diffMin < 1440L -> "${diffMin / 60L}h ago"
                        else -> "${diffMin / 1440L}d ago"
                    }
                } else null
                val text = when {
                    isRunning -> "Updating estimates from measured baselines…"
                    rel != null && appsProfiled > 0 -> "Estimates updated $rel • $appsProfiled apps • confidence $confidenceLabel"
                    else -> "Estimates ready to compute from your measured baselines"
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    ProvenanceLegendSwatch(isRecovered = true)
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.amber
                    )
                }
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = "About estimates",
                    tint = tc.amber,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Quiet OLED-dark hint shown in Complete mode ONLY when recovered data exists.
 */
@Composable
fun CompleteModeRecoveredHintBanner(
    recoveredMs: Long,
    onSwitchToFull: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (recoveredMs <= 0L) return
    val tc = LocalTelemetryColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = tc.amber.copy(alpha = 0.08f),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, tc.amber.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.History,
                    contentDescription = null,
                    tint = tc.amber,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${TimeAndFormatUtils.formatDurationSeconds(recoveredMs)} recovered hidden in Complete mode",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
            }
            TextButton(
                onClick = onSwitchToFull,
                modifier = Modifier.testTag("switch_to_full_banner_btn")
            ) {
                Text("View Full", color = tc.amber, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Subtle indicator shown in Full mode ONLY when recovered data exists.
 */
@Composable
fun FullModeProvenanceIndicator(
    recoveredMs: Long,
    conflictDaysCount: Int,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (recoveredMs <= 0L && conflictDaysCount <= 0) return
    val tc = LocalTelemetryColors.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = tc.amber.copy(alpha = 0.1f),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, tc.amber.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
            .clickable(onClick = onInfoClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ProvenanceLegendSwatch(isRecovered = true)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Full mode · includes ${TimeAndFormatUtils.formatDurationSeconds(recoveredMs)} recovered (hatched)",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.amber,
                    fontWeight = FontWeight.Medium
                )
                if (conflictDaysCount > 0) {
                    Text(
                        text = "$conflictDaysCount confirmed-zero day(s) have conflicting recovered events.",
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.textMuted
                    )
                }
            }
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = "About recovered screen time",
                tint = tc.amber,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * Small color-blind-safe swatch: solid for measured, diagonally hatched for recovered.
 */
@Composable
fun ProvenanceLegendSwatch(
    isRecovered: Boolean,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val color = if (isRecovered) tc.amber else tc.cyan
    Canvas(modifier = modifier.size(width = 14.dp, height = 10.dp)) {
        val corner = CornerRadius(3f, 3f)
        if (!isRecovered) {
            drawRoundRect(color = color, size = size, cornerRadius = corner)
        } else {
            drawRoundRect(color = color.copy(alpha = 0.28f), size = size, cornerRadius = corner)
            val clip = Path().apply {
                addRoundRect(RoundRect(Rect(Offset.Zero, size), corner))
            }
            clipPath(clip) {
                var x = -size.height
                while (x < size.width + size.height) {
                    drawLine(
                        color = color,
                        start = Offset(x, size.height),
                        end = Offset(x + size.height, 0f),
                        strokeWidth = 2.2f
                    )
                    x += 5.5f
                }
            }
        }
    }
}

/**
 * Color-blind-safe OLED-dark horizontal stacked bar showing solid measured + hatched recovered portions.
 */
@Composable
fun ProvenanceStackedBar(
    measuredMs: Long,
    recoveredMs: Long,
    mode: ScreenTimeDisplayMode,
    maxMs: Long,
    heightDp: Int = 8,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val trackColor = tc.textMuted.copy(alpha = 0.14f)
    val measuredColor = tc.cyan
    val recoveredColor = tc.amber
    val safeMax = maxMs.coerceAtLeast(1L).toFloat()
    val shownMeasured = measuredMs.coerceAtLeast(0L).toFloat()
    val shownRecovered = if (mode == ScreenTimeDisplayMode.FULL) recoveredMs.coerceAtLeast(0L).toFloat() else 0f

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
    ) {
        val r = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(color = trackColor, size = size, cornerRadius = r)

        val clip = Path().apply {
            addRoundRect(RoundRect(Rect(Offset.Zero, size), r))
        }
        clipPath(clip) {
            val mFrac = (shownMeasured / safeMax).coerceIn(0f, 1f)
            val rFrac = (shownRecovered / safeMax).coerceIn(0f, (1f - mFrac).coerceAtLeast(0f))
            val mWidth = size.width * mFrac
            val rWidth = size.width * rFrac

            if (mWidth > 0f) {
                drawRect(
                    color = measuredColor,
                    topLeft = Offset.Zero,
                    size = Size(mWidth, size.height)
                )
            }
            if (rWidth > 0f) {
                val startX = mWidth
                drawRect(
                    color = recoveredColor.copy(alpha = 0.3f),
                    topLeft = Offset(startX, 0f),
                    size = Size(rWidth, size.height)
                )
                val step = 10f
                var x = startX - size.height
                val endX = startX + rWidth + size.height
                while (x < endX) {
                    drawLine(
                        color = recoveredColor,
                        start = Offset(x, size.height),
                        end = Offset(x + size.height, 0f),
                        strokeWidth = 3f
                    )
                    x += step
                }
            }
        }
    }
}

/**
 * Floating-point variant of [ProvenanceStackedBar] for context-based sort indicators
 * (durations, sessions, mAh, energy J, bytes, rates, power, and ranking points).
 */
@Composable
fun ProvenanceRatioBar(
    measuredValue: Double,
    secondaryValue: Double,
    mode: ScreenTimeDisplayMode,
    maxValue: Double = (measuredValue + secondaryValue).coerceAtLeast(1e-9),
    heightDp: Int = 6,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val trackColor = tc.textMuted.copy(alpha = 0.14f)
    val measuredColor = tc.cyan
    val recoveredColor = tc.amber
    val safeMax = maxValue.coerceAtLeast(1e-9)
    val shownMeasured = measuredValue.coerceAtLeast(0.0)
    val shownSecondary = if (mode == ScreenTimeDisplayMode.FULL) secondaryValue.coerceAtLeast(0.0) else 0.0

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
    ) {
        val r = CornerRadius(size.height / 2f, size.height / 2f)
        drawRoundRect(color = trackColor, size = size, cornerRadius = r)

        val clip = Path().apply {
            addRoundRect(RoundRect(Rect(Offset.Zero, size), r))
        }
        clipPath(clip) {
            val mFrac = (shownMeasured / safeMax).toFloat().coerceIn(0f, 1f)
            val rFrac = (shownSecondary / safeMax).toFloat().coerceIn(0f, (1f - mFrac).coerceAtLeast(0f))
            val mWidth = size.width * mFrac
            val rWidth = size.width * rFrac

            if (mWidth > 0f) {
                drawRect(
                    color = measuredColor,
                    topLeft = Offset.Zero,
                    size = Size(mWidth, size.height)
                )
            }
            if (rWidth > 0f) {
                val startX = mWidth
                drawRect(
                    color = recoveredColor.copy(alpha = 0.3f),
                    topLeft = Offset(startX, 0f),
                    size = Size(rWidth, size.height)
                )
                val step = 10f
                var x = startX - size.height
                val endX = startX + rWidth + size.height
                while (x < endX) {
                    drawLine(
                        color = recoveredColor,
                        start = Offset(x, size.height),
                        end = Offset(x + size.height, 0f),
                        strokeWidth = 3f
                    )
                    x += step
                }
            }
        }
    }
}

/**
 * Tiny subtle tag marking battery/energy rates that always use measured-only denominators.
 */
@Composable
fun MeasuredOnlyTag(modifier: Modifier = Modifier) {
    val tc = LocalTelemetryColors.current
    Box(modifier = modifier) {
        QualityTag(text = "MEASURED ONLY", accent = tc.cyan)
    }
}

/**
 * Recovery status & controls card for SettingsScreen.
 */
@Composable
fun ScreenTimeRecoveryCard(
    mode: ScreenTimeDisplayMode,
    runState: RecoveryRunState,
    overview: RecoveryOverviewSnapshot,
    includePreInstallHistory: Boolean,
    hasUsageAccess: Boolean,
    onSelectMode: (ScreenTimeDisplayMode) -> Unit,
    onRunRecovery: () -> Unit,
    onTogglePreInstall: (Boolean) -> Unit,
    onOpenUsageAccess: () -> Unit,
    onShowHelp: () -> Unit,
    dailyDiagnosticsSummary: String? = null,
    hideSystemAppsScreenTime: Boolean = true,
    onToggleHideSystemApps: (Boolean) -> Unit = {}
) {
    val tc = LocalTelemetryColors.current

    TelemetryCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                GuruIconCircle(Icons.Filled.History, tc.amber, size = 34.dp, iconSize = 18.dp)
                Column {
                    Text(
                        text = "Screen-Time Mode & Recovery",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (mode == ScreenTimeDisplayMode.COMPLETE) "Showing measured only" else "Showing measured + recovered",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            IconButton(onClick = onShowHelp, modifier = Modifier.testTag("recovery_help_btn")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                    contentDescription = "What is recovered screen time?",
                    tint = tc.cyan
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        ScreenTimeModeSegmentedControl(
            mode = mode,
            onSelect = onSelectMode
        )

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Include pre-install history", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Allow recovery to scan Android events from before Supreme ON was installed (default OFF).",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            Switch(
                checked = includePreInstallHistory,
                onCheckedChange = onTogglePreInstall,
                modifier = Modifier.testTag("include_pre_install_switch")
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Hide system apps from screen time", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Exclude Settings, System Launcher, Package Installer, and OS components from screen-time totals and analysis so they match system reports (default ON).",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            Switch(
                checked = hideSystemAppsScreenTime,
                onCheckedChange = onToggleHideSystemApps,
                modifier = Modifier.testTag("hide_system_apps_switch")
            )
        }

        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Stored recovered: ${TimeAndFormatUtils.formatDurationSeconds(overview.totalRecoveredDeviceScreenOnMs)} screen-on · ${TimeAndFormatUtils.formatDurationSeconds(overview.totalRecoveredAppMs)} app",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (overview.hasAnyRecoveredData) tc.amber else tc.textMuted
                )
                if (!dailyDiagnosticsSummary.isNullOrBlank()) {
                    Text(
                        text = dailyDiagnosticsSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.cyan,
                        modifier = Modifier.testTag("screen_time_daily_diagnostics_line")
                    )
                }
                if (runState.earliestAvailableEventMs > 0L) {
                    Text(
                        text = "Earliest OS event seen: ${TimeAndFormatUtils.formatDateTime(runState.earliestAvailableEventMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.textMuted
                    )
                }
                if (runState.lastSummary.isNotBlank()) {
                    Text(
                        text = runState.lastSummary,
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.textMuted
                    )
                }
                if (!runState.deviceScreenEventsSupported) {
                    Text(
                        text = "Note: Device screen-on/off reconstruction requires Android 9+ (API 28+).",
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.amber
                    )
                }
                if (overview.conflictDaysCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WarningAmber,
                            contentDescription = null,
                            tint = tc.amber,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "${overview.conflictDaysCount} confirmed-zero day(s) conflict with recovered events.",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.amber
                        )
                    }
                }
                runState.lastError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.labelSmall,
                        color = tc.coral
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        if (!hasUsageAccess) {
            OutlinedButton(
                onClick = onOpenUsageAccess,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().minimumInteractiveComponentSize()
            ) {
                Text("Grant Usage Access to Enable Recovery")
            }
        } else {
            Button(
                onClick = onRunRecovery,
                enabled = !runState.isRunning,
                colors = ButtonDefaults.buttonColors(containerColor = tc.amber),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .testTag("recover_past_screen_time_btn")
            ) {
                if (runState.isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.Black
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = runState.progressLabel.ifBlank { "Recovering…" },
                        color = Color.Black
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Recover past screen time",
                        color = Color.Black,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
