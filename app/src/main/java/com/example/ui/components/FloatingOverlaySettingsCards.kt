package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.prefs.SupremeSettings
import com.example.monitoring.OverlayRuntimeSnapshot
import com.example.monitoring.PermissionChecker
import com.example.overlay.FloatingNetActivityMath
import com.example.overlay.FloatingNetActivityMetric
import com.example.overlay.FloatingNetActivityStyle
import com.example.overlay.FormattedMetricParts
import com.example.overlay.InfoDisplayStyle
import com.example.overlay.InfoFieldCategory
import com.example.overlay.InfoWindowField
import com.example.overlay.OverlayColorUtils
import com.example.overlay.OverlayDisplayFormatter
import com.example.overlay.OverlayStatus
import com.example.overlay.TimerRowField
import com.example.overlay.TimerTimeFormat
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import kotlin.math.roundToInt

@Composable
fun FloatingTimerSettingsCard(
    settings: SupremeSettings,
    runtime: OverlayRuntimeSnapshot,
    onUpdateSettings: ((SupremeSettings) -> SupremeSettings) -> Unit
) {
    val context = LocalContext.current
    val tc = LocalTelemetryColors.current
    val hasOverlay = PermissionChecker.hasOverlayPermission(context)
    val hasUsage = PermissionChecker.hasUsageAccess(context)

    var editingRowSlot by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val statusAccent = overlayStatusColor(runtime.timerStatus)

    TelemetryCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                GuruIconCircle(Icons.Filled.Timer, statusAccent, size = 34.dp, iconSize = 18.dp)
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Floating Timer", style = MaterialTheme.typography.titleMedium)
                        QualityTag(runtime.timerStatus.label, statusAccent)
                    }
                    Text(
                        text = if (settings.timerTouchThrough) {
                            "Untouchable (pass-through) — unlock here or via notification"
                        } else {
                            "Touchable — drag to place • tap cycles modes • 3s hold toggles Mode 4"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Switch(
                checked = settings.floatingTimerEnabled,
                onCheckedChange = { enabled ->
                    if (enabled && !hasOverlay) {
                        runCatching { context.startActivity(PermissionChecker.overlaySettingsIntent(context)) }
                    } else {
                        onUpdateSettings { it.copy(floatingTimerEnabled = enabled) }
                    }
                },
                modifier = Modifier.testTag("toggle_floating_timer")
            )
        }

        if (!hasOverlay || !hasUsage) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (!hasOverlay) {
                    OutlinedButton(
                        onClick = { runCatching { context.startActivity(PermissionChecker.overlaySettingsIntent(context)) } },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Grant Overlay", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (!hasUsage) {
                    OutlinedButton(
                        onClick = { runCatching { context.startActivity(PermissionChecker.usageAccessSettingsIntent()) } },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Grant Usage Access", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        runtime.timerLastError?.let { err ->
            Spacer(Modifier.height(6.dp))
            Text("Diagnostic: $err", style = MaterialTheme.typography.labelSmall, color = tc.amber)
        }

        Spacer(Modifier.height(12.dp))

        val previewTextColor = remember(settings.timerTextColorHex) {
            Color(OverlayColorUtils.parseColorSafe(settings.timerTextColorHex, android.graphics.Color.parseColor("#EFF6FF")))
        }
        val previewBgColor = remember(settings.timerBgColorHex, settings.timerOpacity, settings.timerBgEnabled) {
            Color(OverlayColorUtils.parseColorSafe(settings.timerBgColorHex, android.graphics.Color.parseColor("#0C1A26")))
                .copy(alpha = if (settings.timerBgEnabled) settings.timerOpacity else 0f)
        }
        val previewFormat = settings.resolvedTimerTimeFormat()
        val timerStyle = settings.resolvedTimerDisplayStyle()
        val sampleLines = remember(settings.timerMode, settings.mode1Rows(), settings.mode2Rows(), previewFormat, timerStyle) {
            val hybrid = previewFormat == TimerTimeFormat.HYBRID
            val sampleTime = if (hybrid) "+14:28" else "00:14:28"
            val sampleLongTime = if (hybrid) "2:35" else "02:35:18"
            val rawLines = when (settings.timerMode) {
                3 -> listOf(
                    OverlayDisplayFormatter.format("DCG", FormattedMetricParts("412", " mAh"), timerStyle),
                    OverlayDisplayFormatter.format("SOT", FormattedMetricParts(sampleLongTime), timerStyle),
                    OverlayDisplayFormatter.format("W", FormattedMetricParts("2.14", " W"), timerStyle),
                    OverlayDisplayFormatter.format("TRN", FormattedMetricParts(if (hybrid) "5:12" else "05:12:40"), timerStyle)
                )
                4 -> listOf(
                    OverlayDisplayFormatter.format("SOT", FormattedMetricParts(sampleTime), timerStyle),
                    OverlayDisplayFormatter.format("BAT", FormattedMetricParts("86", " mAh"), timerStyle),
                    OverlayDisplayFormatter.format("W", FormattedMetricParts("1.92", " W"), timerStyle),
                    OverlayDisplayFormatter.format("TRN", FormattedMetricParts(if (hybrid) "6:04" else "06:04:10"), timerStyle)
                )
                else -> {
                    val rows = if (settings.timerMode == 2) settings.mode2Rows() else settings.mode1Rows()
                    rows.filter { it != TimerRowField.DO_NOT_DISPLAY }.map { f ->
                        val parts = when (f) {
                            TimerRowField.SCREEN_TIME_TODAY -> FormattedMetricParts(sampleLongTime)
                            TimerRowField.CURRENT_APP_USAGE_TODAY -> FormattedMetricParts(sampleTime)
                            TimerRowField.WHOLE_DEVICE_DISCHARGE_TODAY,
                            TimerRowField.CURRENT_APP_BATTERY_TODAY -> FormattedMetricParts("320", " mAh")
                            TimerRowField.EST_SCREEN_ON_REMAINING,
                            TimerRowField.EST_CURRENT_APP_REMAINING -> FormattedMetricParts(if (hybrid) "5:40" else "05:40:00")
                            else -> FormattedMetricParts("2.05", " W")
                        }
                        OverlayDisplayFormatter.format(f.icon, parts, timerStyle)
                    }.ifEmpty { listOf("—") }
                }
            }
            rawLines.mapIndexed { idx, line ->
                if (idx == 0) OverlayDisplayFormatter.formatTimerRow1(settings.timerMode, line) else line
            }
        }
        val capsuleRadius = (settings.timerTextSizeSp * 1.15f).dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(tc.cardElevated)
                .border(0.8.dp, tc.cardBorder.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(capsuleRadius))
                    .background(previewBgColor)
                    .border(
                        width = if (settings.timerBgEnabled) 0.dp else 1.dp,
                        color = if (settings.timerBgEnabled) Color.Transparent else tc.cardBorder,
                        shape = RoundedCornerShape(capsuleRadius)
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    sampleLines.forEach { line ->
                        Text(
                            text = line,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Bold,
                            fontSize = settings.timerTextSizeSp.sp,
                            color = previewTextColor.copy(alpha = if (settings.timerBgEnabled) 1f else settings.timerOpacity),
                            textAlign = TextAlign.Center,
                            maxLines = 1
                        )
                    }
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text("Touch Mode", style = MaterialTheme.typography.labelSmall, color = tc.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = !settings.timerTouchThrough,
                        onClick = { onUpdateSettings { it.copy(timerTouchThrough = false) } },
                        label = { Text("Touchable", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("timer_mode_touchable")
                    )
                    FilterChip(
                        selected = settings.timerTouchThrough,
                        onClick = { onUpdateSettings { it.copy(timerTouchThrough = true) } },
                        label = { Text("Untouchable", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("timer_mode_untouchable")
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("Display Style", style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            InfoDisplayStyle.entries.forEach { st ->
                FilterChip(
                    selected = timerStyle == st,
                    onClick = { onUpdateSettings { it.copy(timerDisplayStyle = st.key) } },
                    label = { Text(st.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("timer_display_style_${st.key.lowercase()}")
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Time Format", style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            TimerTimeFormat.entries.forEach { fmt ->
                FilterChip(
                    selected = previewFormat == fmt,
                    onClick = { onUpdateSettings { it.copy(timerTimeFormat = fmt.key) } },
                    label = { Text(fmt.label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
        Spacer(Modifier.height(8.dp))

        RowToggle(
            title = "Mode 3: Discharge Session Meter",
            subtitle = "Used mAh, session SOT, strict discharge power ledger & remaining time",
            checked = settings.timerDischargeMeterEnabled,
            onCheckedChange = { v -> onUpdateSettings { it.copy(timerDischargeMeterEnabled = v) } },
            tag = "toggle_timer_mode3"
        )
        RowToggle(
            title = "Mode 4: Normalized mAh Meter (3s Hold)",
            subtitle = if (settings.timerMode4Active) {
                "Active now — hold timer 3 seconds to exit & restore previous mode"
            } else {
                "Enabled for 3-second hold activation (captures fresh baselines)"
            },
            checked = settings.timerMahMeterEnabled,
            onCheckedChange = { v -> onUpdateSettings { it.copy(timerMahMeterEnabled = v) } },
            tag = "toggle_timer_mode4"
        )

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
        Spacer(Modifier.height(8.dp))

        Text("Mode 1 Rows (4 independent slots)", style = MaterialTheme.typography.titleSmall, color = tc.cyan)
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            settings.mode1Rows().forEachIndexed { idx, field ->
                TimerRowSelectorRow(
                    slotLabel = "Mode 1 · Row ${idx + 1}",
                    selectedLabel = field.label,
                    onClick = { editingRowSlot = 1 to idx }
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("Mode 2 Rows (4 independent slots)", style = MaterialTheme.typography.titleSmall, color = tc.emerald)
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            settings.mode2Rows().forEachIndexed { idx, field ->
                TimerRowSelectorRow(
                    slotLabel = "Mode 2 · Row ${idx + 1}",
                    selectedLabel = field.label,
                    onClick = { editingRowSlot = 2 to idx }
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
        Spacer(Modifier.height(8.dp))

        Text("Font Size: ${settings.timerTextSizeSp.roundToInt()} sp (5–22 sp)", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.timerTextSizeSp.coerceIn(5f, 22f),
            onValueChange = { v -> onUpdateSettings { it.copy(timerTextSizeSp = v.roundToInt().toFloat()) } },
            valueRange = 5f..22f
        )

        Text("Opacity: ${(settings.timerOpacity * 100).roundToInt()}% (15–100%)", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.timerOpacity.coerceIn(0.15f, 1.0f),
            onValueChange = { v -> onUpdateSettings { it.copy(timerOpacity = v) } },
            valueRange = 0.15f..1.0f
        )

        RowToggle(
            title = "Background Fill",
            subtitle = "Transparent floating text when OFF",
            checked = settings.timerBgEnabled,
            onCheckedChange = { v -> onUpdateSettings { it.copy(timerBgEnabled = v) } }
        )

        Spacer(Modifier.height(6.dp))
        ColorPickerRow(
            label = "Text Color",
            currentHex = settings.timerTextColorHex,
            presets = OverlayColorUtils.PRESET_TEXT_COLORS,
            onSelectHex = { hex -> onUpdateSettings { it.copy(timerTextColorHex = hex) } }
        )
        Spacer(Modifier.height(8.dp))
        ColorPickerRow(
            label = "Background Color",
            currentHex = settings.timerBgColorHex,
            presets = OverlayColorUtils.PRESET_BG_COLORS,
            onSelectHex = { hex -> onUpdateSettings { it.copy(timerBgColorHex = hex) } }
        )
    }

    editingRowSlot?.let { (mode, rowIdx) ->
        val currentField = if (mode == 1) settings.mode1Rows()[rowIdx] else settings.mode2Rows()[rowIdx]
        AlertDialog(
            onDismissRequest = { editingRowSlot = null },
            title = { Text("Mode $mode · Row ${rowIdx + 1}") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    TimerRowField.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onUpdateSettings { s ->
                                        when (mode to rowIdx) {
                                            1 to 0 -> s.copy(timerMode1Row1 = option.key)
                                            1 to 1 -> s.copy(timerMode1Row2 = option.key)
                                            1 to 2 -> s.copy(timerMode1Row3 = option.key)
                                            1 to 3 -> s.copy(timerMode1Row4 = option.key)
                                            2 to 0 -> s.copy(timerMode2Row1 = option.key)
                                            2 to 1 -> s.copy(timerMode2Row2 = option.key)
                                            2 to 2 -> s.copy(timerMode2Row3 = option.key)
                                            else -> s.copy(timerMode2Row4 = option.key)
                                        }
                                    }
                                    editingRowSlot = null
                                }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = option == currentField, onClick = null)
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { editingRowSlot = null }) { Text("Close") }
            }
        )
    }
}

@Composable
fun FloatingInfoWindowSettingsCard(
    settings: SupremeSettings,
    runtime: OverlayRuntimeSnapshot,
    onUpdateSettings: ((SupremeSettings) -> SupremeSettings) -> Unit
) {
    val context = LocalContext.current
    val tc = LocalTelemetryColors.current
    val hasOverlay = PermissionChecker.hasOverlayPermission(context)
    val selectedKeys = remember(settings.infoRowsCsv) {
        settings.selectedInfoFields().map { it.key }.toSet()
    }
    val expandedCategories = remember {
        mutableStateMapOf<InfoFieldCategory, Boolean>().apply {
            put(InfoFieldCategory.BATTERY_ELECTRICAL, true)
        }
    }

    val statusAccent = overlayStatusColor(runtime.infoStatus)

    TelemetryCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                GuruIconCircle(Icons.Filled.Layers, statusAccent, size = 34.dp, iconSize = 18.dp)
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Floating Info Window", style = MaterialTheme.typography.titleMedium)
                        QualityTag(runtime.infoStatus.label, statusAccent)
                    }
                    Text(
                        text = when {
                            settings.infoAutoCornerShift && settings.infoTouchThrough ->
                                "Auto Corner Shift • Untouchable • Battery fields need Overlay alone (${selectedKeys.size}/33)"
                            settings.infoAutoCornerShift ->
                                "Auto Corner Shift • Position locked to corner rotation (${selectedKeys.size}/33)"
                            settings.infoTouchThrough ->
                                "Untouchable (pass-through) • Battery fields need Overlay alone (${selectedKeys.size}/33)"
                            else ->
                                "Touchable (drag to place) • Battery fields need Overlay alone (${selectedKeys.size}/33)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Switch(
                checked = settings.floatingInfoEnabled,
                onCheckedChange = { enabled ->
                    if (enabled && !hasOverlay) {
                        runCatching { context.startActivity(PermissionChecker.overlaySettingsIntent(context)) }
                    } else {
                        onUpdateSettings { it.copy(floatingInfoEnabled = enabled) }
                    }
                },
                modifier = Modifier.testTag("toggle_floating_info")
            )
        }

        if (!hasOverlay) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { runCatching { context.startActivity(PermissionChecker.overlaySettingsIntent(context)) } },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Grant Display Over Other Apps Permission", style = MaterialTheme.typography.labelSmall)
            }
        }

        runtime.infoLastError?.let { err ->
            Spacer(Modifier.height(6.dp))
            Text("Diagnostic: $err", style = MaterialTheme.typography.labelSmall, color = tc.amber)
        }

        Spacer(Modifier.height(10.dp))
        Text("Display Style", style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
        val curStyle = settings.resolvedInfoDisplayStyle()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            InfoDisplayStyle.entries.forEach { st ->
                FilterChip(
                    selected = curStyle == st,
                    onClick = { onUpdateSettings { it.copy(infoDisplayStyle = st.key) } },
                    label = { Text(st.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("info_display_style_${st.key.lowercase()}")
                )
            }
        }

        val infoPreviewTextColor = remember(settings.infoTextColorHex) {
            Color(OverlayColorUtils.parseColorSafe(settings.infoTextColorHex, android.graphics.Color.parseColor("#EFF6FF")))
        }
        val infoPreviewBgColor = remember(settings.infoBgColorHex, settings.infoOpacity, settings.infoBgEnabled) {
            Color(OverlayColorUtils.parseColorSafe(settings.infoBgColorHex, android.graphics.Color.parseColor("#0C1A26")))
                .copy(alpha = if (settings.infoBgEnabled) settings.infoOpacity else 0f)
        }
        val infoSampleLines = remember(curStyle) {
            listOf(
                OverlayDisplayFormatter.format(InfoWindowField.BATTERY_PCT.symbol, FormattedMetricParts("84", "%"), curStyle),
                OverlayDisplayFormatter.format(InfoWindowField.CURRENT_POWER_W.symbol, FormattedMetricParts("2.14", " W"), curStyle),
                OverlayDisplayFormatter.format(InfoWindowField.BATTERY_TEMP_C.symbol, FormattedMetricParts("34.2", "°C"), curStyle)
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(infoPreviewBgColor)
                .border(
                    width = if (settings.infoBgEnabled) 0.dp else 1.dp,
                    color = if (settings.infoBgEnabled) Color.Transparent else tc.cardBorder,
                    shape = RoundedCornerShape(12.dp)
                )
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Column {
                infoSampleLines.forEach { line ->
                    Text(
                        text = line,
                        fontFamily = FontFamily.SansSerif,
                        fontSize = settings.infoTextSizeSp.sp,
                        color = infoPreviewTextColor.copy(alpha = if (settings.infoBgEnabled) 1f else settings.infoOpacity),
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text("Width: ${settings.infoWidthDp} dp (35–360 dp)", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.infoWidthDp.toFloat().coerceIn(35f, 360f),
            onValueChange = { v -> onUpdateSettings { it.copy(infoWidthDp = v.roundToInt()) } },
            valueRange = 35f..360f
        )

        Text("Height: ${settings.infoHeightDp} dp (35–360 dp)", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.infoHeightDp.toFloat().coerceIn(35f, 360f),
            onValueChange = { v -> onUpdateSettings { it.copy(infoHeightDp = v.roundToInt()) } },
            valueRange = 35f..360f
        )

        Text("Font Size: ${settings.infoTextSizeSp.roundToInt()} sp (5–22 sp)", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.infoTextSizeSp.coerceIn(5f, 22f),
            onValueChange = { v -> onUpdateSettings { it.copy(infoTextSizeSp = v.roundToInt().toFloat()) } },
            valueRange = 5f..22f
        )

        Text("Opacity: ${(settings.infoOpacity * 100).roundToInt()}% (15–100%)", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.infoOpacity.coerceIn(0.15f, 1.0f),
            onValueChange = { v -> onUpdateSettings { it.copy(infoOpacity = v) } },
            valueRange = 0.15f..1.0f
        )

        RowToggle(
            title = "Background Fill",
            subtitle = "Transparent text overlay when OFF",
            checked = settings.infoBgEnabled,
            onCheckedChange = { v -> onUpdateSettings { it.copy(infoBgEnabled = v) } }
        )

        Spacer(Modifier.height(6.dp))
        ColorPickerRow(
            label = "Text Color",
            currentHex = settings.infoTextColorHex,
            presets = OverlayColorUtils.PRESET_TEXT_COLORS,
            onSelectHex = { hex -> onUpdateSettings { it.copy(infoTextColorHex = hex) } }
        )
        Spacer(Modifier.height(8.dp))
        ColorPickerRow(
            label = "Background Color",
            currentHex = settings.infoBgColorHex,
            presets = OverlayColorUtils.PRESET_BG_COLORS,
            onSelectHex = { hex -> onUpdateSettings { it.copy(infoBgColorHex = hex) } }
        )

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
        Spacer(Modifier.height(8.dp))

        Text("Touch Mode", style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = !settings.infoTouchThrough,
                onClick = {
                    onUpdateSettings { it.copy(infoTouchThrough = false, infoNonTouchable = false) }
                },
                label = { Text("Touchable", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.weight(1f).testTag("info_mode_touchable")
            )
            FilterChip(
                selected = settings.infoTouchThrough,
                onClick = {
                    onUpdateSettings { it.copy(infoTouchThrough = true, infoNonTouchable = true) }
                },
                label = { Text("Untouchable", style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.weight(1f).testTag("info_mode_untouchable")
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = when {
                settings.infoTouchThrough ->
                    "Locked in place — touches pass straight through to apps underneath. Switch to Touchable (or tap Unlock Overlays in the notification) to move it."
                settings.infoAutoCornerShift ->
                    "Touchable — drag to place (detaches Auto Corner Shift), or switch to Untouchable to pass touches through."
                else ->
                    "Drag the Floating Info Window anywhere on screen, then switch to Untouchable to lock it there."
            },
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
        Spacer(Modifier.height(8.dp))

        RowToggle(
            title = "Auto Corner Shift",
            subtitle = if (settings.infoAutoCornerShift) {
                val cornerLabel = when (settings.infoCurrentCorner.coerceIn(0, 3)) {
                    0 -> "Bottom-Right"
                    1 -> "Top-Right"
                    2 -> "Top-Left"
                    else -> "Bottom-Left"
                }
                "Cycles BR → TR → TL → BL every ${settings.infoCornerIntervalMin.coerceIn(1, 60)} min • Current: $cornerLabel"
            } else {
                "Automatically rotate between screen corners (BR → TR → TL → BL)"
            },
            checked = settings.infoAutoCornerShift,
            onCheckedChange = { enabled ->
                onUpdateSettings { s ->
                    if (enabled) {
                        val nowElapsed = android.os.SystemClock.elapsedRealtime()
                        val intervalMs = s.infoCornerIntervalMin.coerceIn(1, 60) * 60_000L
                        val bootCount = runCatching {
                            android.provider.Settings.Global.getInt(
                                context.contentResolver,
                                android.provider.Settings.Global.BOOT_COUNT,
                                0
                            ).toLong()
                        }.getOrDefault(0L)
                        val bootId = if (bootCount > 0L) bootCount else ((System.currentTimeMillis() - nowElapsed) / 60_000L)
                        s.copy(
                            infoAutoCornerShift = true,
                            infoBootId = bootId,
                            infoNextCornerMoveElapsedMs = nowElapsed + intervalMs
                        )
                    } else {
                        s.copy(
                            infoAutoCornerShift = false,
                            infoNextCornerMoveElapsedMs = 0L
                        )
                    }
                }
            },
            tag = "info_corner_shift_toggle"
        )

        if (settings.infoAutoCornerShift) {
            val intervalMin = settings.infoCornerIntervalMin.coerceIn(1, 60)
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Shift Interval: $intervalMin min (1–60 min)",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
            Slider(
                value = intervalMin.toFloat(),
                onValueChange = { v ->
                    val nextMin = v.roundToInt().coerceIn(1, 60)
                    onUpdateSettings { s ->
                        val nowElapsed = android.os.SystemClock.elapsedRealtime()
                        s.copy(
                            infoCornerIntervalMin = nextMin,
                            infoCornerShiftSec = nextMin * 60,
                            infoNextCornerMoveElapsedMs = nowElapsed + nextMin * 60_000L
                        )
                    }
                },
                valueRange = 1f..60f,
                modifier = Modifier.testTag("info_corner_interval")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(1, 5, 10, 15, 30, 60).forEach { presetMin ->
                    FilterChip(
                        selected = intervalMin == presetMin,
                        onClick = {
                            onUpdateSettings { s ->
                                val nowElapsed = android.os.SystemClock.elapsedRealtime()
                                s.copy(
                                    infoCornerIntervalMin = presetMin,
                                    infoCornerShiftSec = presetMin * 60,
                                    infoNextCornerMoveElapsedMs = nowElapsed + presetMin * 60_000L
                                )
                            }
                        },
                        label = { Text("${presetMin}m", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("info_corner_interval_${presetMin}m")
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
        Spacer(Modifier.height(8.dp))

        Text("Displayed Information Fields (${selectedKeys.size} selected)", style = MaterialTheme.typography.titleSmall, color = tc.cyan)
        Spacer(Modifier.height(6.dp))

        InfoFieldCategory.entries.forEach { category ->
            val fieldsInCat = remember(category) { InfoWindowField.entries.filter { it.category == category } }
            val countSelected = fieldsInCat.count { it.key in selectedKeys }
            val expanded = expandedCategories[category] == true

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expandedCategories[category] = !expanded }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${category.title} ($countSelected/${fieldsInCat.size})",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse" else "Expand",
                    tint = tc.textMuted
                )
            }

            if (expanded) {
                fieldsInCat.forEach { field ->
                    val checked = field.key in selectedKeys
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                val nextList = InfoWindowField.entries
                                    .filter { f -> if (f == field) !checked else f.key in selectedKeys }
                                    .map { it.key }
                                onUpdateSettings { it.copy(infoRowsCsv = nextList.joinToString(",")) }
                            }
                            .padding(vertical = 2.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isNowChecked ->
                                val nextList = InfoWindowField.entries
                                    .filter { f -> if (f == field) isNowChecked else f.key in selectedKeys }
                                    .map { it.key }
                                onUpdateSettings { it.copy(infoRowsCsv = nextList.joinToString(",")) }
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(field.label, style = MaterialTheme.typography.bodySmall)
                            if (field.requiresUsageAccess) {
                                Text("Needs Usage Access", style = MaterialTheme.typography.labelSmall, color = tc.textMuted)
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.3f))
        }
    }
}

@Composable
private fun TimerRowSelectorRow(
    slotLabel: String,
    selectedLabel: String,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tc.cardElevated)
            .border(0.7.dp, tc.cardBorder.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(slotLabel, style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f).padding(start = 12.dp)
        ) {
            Text(
                text = selectedLabel,
                style = MonoValueSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = tc.textMuted, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun RowToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String? = null
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (tag != null) Modifier.testTag(tag) else Modifier
        )
    }
}

@Composable
private fun ColorPickerRow(
    label: String,
    currentHex: String,
    presets: List<String>,
    onSelectHex: (String) -> Unit
) {
    val tc = LocalTelemetryColors.current
    var hexInput by remember(currentHex) { mutableStateOf(currentHex) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            presets.forEach { preset ->
                val swatchColor = Color(OverlayColorUtils.parseColorSafe(preset, android.graphics.Color.WHITE))
                val selected = preset.equals(currentHex, ignoreCase = true)
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(swatchColor)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) tc.cyan else tc.cardBorder,
                            shape = CircleShape
                        )
                        .clickable {
                            hexInput = preset
                            onSelectHex(preset)
                        }
                )
            }
        }
        OutlinedTextField(
            value = hexInput,
            onValueChange = { raw ->
                hexInput = raw
                if (OverlayColorUtils.isValidHexColor(raw)) {
                    onSelectHex(raw.trim().uppercase())
                }
            },
            label = { Text("$label HEX (#RRGGBB or #AARRGGBB)") },
            singleLine = true,
            isError = hexInput.isNotEmpty() && !OverlayColorUtils.isValidHexColor(hexInput),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun overlayStatusColor(status: OverlayStatus): Color {
    val tc = LocalTelemetryColors.current
    return when (status) {
        OverlayStatus.ACTIVE -> tc.emerald
        OverlayStatus.STARTING, OverlayStatus.RECOVERING -> tc.cyan
        OverlayStatus.WAITING_FOR_PERMISSIONS, OverlayStatus.WAITING_FOR_SERVICE -> tc.amber
        OverlayStatus.FAILED -> tc.coral
        OverlayStatus.OFF -> tc.textMuted
    }
}

@Composable
fun FloatingNetActivitySettingsCard(
    settings: SupremeSettings,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectIntervalSec: (Int) -> Unit,
    onSelectStyle: (String) -> Unit = {},
    onToggleMetric: (FloatingNetActivityMetric) -> Unit = {},
    onSelectMetricIntervalSec: (FloatingNetActivityMetric, Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tc = LocalTelemetryColors.current
    val hasOverlay = PermissionChecker.hasOverlayPermission(context)
    val hasUsage = PermissionChecker.hasUsageAccess(context)
    val enabled = settings.floatingNetActivityEnabled
    val intervalSec = settings.floatingNetActivityIntervalSec.coerceIn(
        FloatingNetActivityMath.MIN_INTERVAL_SEC,
        FloatingNetActivityMath.MAX_INTERVAL_SEC
    )
    val activeStyle = FloatingNetActivityStyle.fromKey(settings.floatingNetActivityStyle)
    val selectedMetrics = remember(settings.floatingNetActivityMetricsCsv) {
        FloatingNetActivityMetric.parseSelectedCsv(settings.floatingNetActivityMetricsCsv)
    }
    val accent = when {
        !enabled -> tc.textMuted
        !hasOverlay || !hasUsage -> tc.amber
        else -> tc.cyan
    }
    val statusLabel = when {
        !enabled -> "OFF"
        !hasOverlay || !hasUsage -> "PERMS"
        else -> "ACTIVE"
    }

    TelemetryCard(modifier = modifier.testTag("settings_floating_net_activity_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                GuruIconCircle(Icons.Filled.Layers, accent, size = 34.dp, iconSize = 18.dp)
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "App Activity Indicator",
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        QualityTag(statusLabel, accent)
                    }
                    Text(
                        text = "Floating icon + bytes for the top app each interval • 5s concurrent animation",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("floating_net_activity_switch")
            )
        }

        if (enabled && (!hasOverlay || !hasUsage)) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!hasOverlay) {
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(PermissionChecker.overlaySettingsIntent(context)) }
                        },
                        modifier = Modifier.weight(1f).testTag("floating_net_activity_grant_overlay")
                    ) {
                        Text("Allow Overlay", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!hasUsage) {
                    OutlinedButton(
                        onClick = {
                            runCatching { context.startActivity(PermissionChecker.usageAccessSettingsIntent()) }
                        },
                        modifier = Modifier.weight(1f).testTag("floating_net_activity_grant_usage")
                    ) {
                        Text("Usage Access", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.25f))
        Spacer(Modifier.height(8.dp))

        Text(
            text = "Animation Style",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FloatingNetActivityStyle.entries.forEach { option ->
                FilterChip(
                    selected = activeStyle == option,
                    onClick = { onSelectStyle(option.key) },
                    label = { Text(option.label, maxLines = 1) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("floating_net_activity_style_${option.key.lowercase()}")
                )
            }
        }
        Text(
            text = if (activeStyle == FloatingNetActivityStyle.EDGE_GLIDE) {
                "Glides up along the bottom-right edge at smooth 30 FPS and fades out in 5s before 33% height (portrait) or 50% (landscape)."
            } else {
                "Curves upward & inward from the lower-right edge at smooth 30 FPS over 5s within 1/3 screen width."
            },
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.25f))
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Sampling Interval",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${intervalSec}s",
                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                color = tc.cyan
            )
        }
        Spacer(Modifier.height(6.dp))
        val presets = listOf(1, 3, 5, 10, 30, 60)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { sec ->
                FilterChip(
                    selected = intervalSec == sec,
                    onClick = { onSelectIntervalSec(sec) },
                    label = { Text("${sec}s") },
                    modifier = Modifier.testTag("floating_net_activity_preset_${sec}s")
                )
            }
        }
        Slider(
            value = intervalSec.toFloat(),
            onValueChange = { onSelectIntervalSec(it.roundToInt()) },
            valueRange = FloatingNetActivityMath.MIN_INTERVAL_SEC.toFloat()..FloatingNetActivityMath.MAX_INTERVAL_SEC.toFloat(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("floating_net_activity_interval_slider")
        )
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.25f))
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Displayed Metrics",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${selectedMetrics.size} / ${FloatingNetActivityMath.MAX_SELECTED_METRICS}",
                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                color = tc.cyan
            )
        }
        Spacer(Modifier.height(6.dp))
        val metricIntervals = remember(settings.floatingNetActivityMetricIntervalsCsv, intervalSec) {
            FloatingNetActivityMetric.parseIntervalsCsv(settings.floatingNetActivityMetricIntervalsCsv, intervalSec)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FloatingNetActivityMetric.entries.forEach { metric ->
                val isSelected = metric in selectedMetrics
                val metricSec = metricIntervals[metric] ?: intervalSec
                val helperTag = when {
                    metric.mobileOnly && metric.requiresActiveLiveMeter -> "${metric.symbol} Mobile + Live meter • ${metricSec}s"
                    metric.mobileOnly -> "${metric.symbol} Mobile only • ${metricSec}s"
                    metric == FloatingNetActivityMetric.INTERVAL_TOP_APP -> "App/Tether icon • ≥10 KB • ${metricSec}s"
                    else -> "${metric.symbol} Floating pill • ${metricSec}s"
                }
                val rowBg = if (isSelected) {
                    tc.cyan.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
                }
                val rowBorder = if (isSelected) {
                    tc.cyan.copy(alpha = 0.5f)
                } else {
                    tc.cardBorder.copy(alpha = 0.25f)
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = rowBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .border(1.dp, rowBorder, RoundedCornerShape(10.dp))
                        .clip(RoundedCornerShape(10.dp))
                        .testTag("floating_net_activity_metric_${metric.key.lowercase()}")
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { onToggleMetric(metric) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = { onToggleMetric(metric) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = metric.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = helperTag,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isSelected) tc.cyan else tc.textMuted,
                                    maxLines = 1
                                )
                            }
                        }
                        if (isSelected) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(1, 3, 5, 10, 15, 30, 60).forEach { sec ->
                                    FilterChip(
                                        selected = metricSec == sec,
                                        onClick = { onSelectMetricIntervalSec(metric, sec) },
                                        label = { Text("${sec}s", style = MaterialTheme.typography.labelSmall) },
                                        modifier = Modifier.testTag("floating_net_activity_interval_${metric.key.lowercase()}_${sec}s")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "All selected metrics float independently as symbol-only pills. Interval bytes under 10 KB are dropped. KB values show in green; MB/GB in white.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.25f))
        Spacer(Modifier.height(8.dp))

        Text(
            text = "Battery-friendly: runs at stable 30 FPS and pauses automatically when screen is off or when the active network monitor is disabled.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }
}

