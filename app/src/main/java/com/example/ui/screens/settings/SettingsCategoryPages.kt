package com.example.ui.screens.settings

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.MonitoringEventEntity
import com.example.data.prefs.SupremeSettings
import com.example.domain.EstimationStatus
import com.example.domain.RecoveryOverviewSnapshot
import com.example.domain.RecoveryRunState
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.TimeAndFormatUtils
import com.example.monitoring.MonitoringHealthSnapshot
import com.example.monitoring.OverlayRuntimeSnapshot
import com.example.ui.components.FloatingInfoWindowSettingsCard
import com.example.ui.components.FloatingTimerSettingsCard
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.GuruKvRow
import com.example.ui.components.QualityTag
import com.example.ui.components.ScreenTimeRecoveryCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.theme.ThemeSwatchGraphite
import com.example.ui.theme.ThemeSwatchLight
import com.example.ui.theme.ThemeSwatchOled
import java.util.Locale

@Composable
fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    testTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(end = 8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
fun ExpandableAdvancedCard(
    title: String = "Advanced options",
    content: @Composable () -> Unit
) {
    val tc = LocalTelemetryColors.current
    var expanded by remember { mutableStateOf(false) }
    TelemetryCard(borderColor = tc.cardBorder.copy(alpha = 0.55f)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { expanded = !expanded },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = tc.textMuted)
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                tint = tc.textMuted
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
            }
        }
    }
}

@Composable
fun PermissionsCategoryPage(
    health: MonitoringHealthSnapshot,
    onOpenPermissionWizard: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val perms = health.permissions
    SectionHeader(title = "Access & Reliability", subtitle = "Required permissions & background stability")
    TelemetryCard {
        Button(
            onClick = onOpenPermissionWizard,
            colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_open_wizard_button")
        ) {
            Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
            Spacer(Modifier.width(6.dp))
            Text("Open Permission Setup Wizard & Guide", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        GuruKvRow("Usage Access", if (perms.usageAccessGranted) "Granted" else "Missing")
        GuruKvRow("Accessibility", if (perms.accessibilityEnabled) "Enabled" else "Off")
        GuruKvRow("Notifications", if (perms.notificationsGranted) "Granted" else "Off")
        GuruKvRow("Display Over Apps", if (perms.overlayGranted) "Granted" else "Off")
        GuruKvRow("Battery Optimization Bypass", if (perms.ignoringBatteryOptimizations) "Unrestricted" else "Restricted")
    }
    TelemetryCard {
        Text("Background Reliability Tips", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(6.dp))
        Text(
            text = "On devices with aggressive OEM battery managers (Xiaomi, Samsung, OnePlus, Oppo, Vivo), lock Supreme ON in Recents and set battery usage to Unrestricted so monitoring survives screen-off periods.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }
}

@Composable
fun AppearanceCategoryPage(
    settings: SupremeSettings,
    onUpdateSettings: ((SupremeSettings) -> SupremeSettings) -> Unit
) {
    val tc = LocalTelemetryColors.current
    SectionHeader(title = "Theme & Refresh", subtitle = "OLED Dark default for minimal power draw")
    TelemetryCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GuruIconCircle(Icons.Filled.Palette, tc.cyan, size = 28.dp, iconSize = 15.dp)
            Column {
                Text("Display Theme", style = MaterialTheme.typography.titleSmall)
                Text("OLED Black recommended for AMOLED battery savings", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val themes = listOf(
                Triple("OLED_DARK", "OLED Black", ThemeSwatchOled),
                Triple("DARK", "Graphite", ThemeSwatchGraphite),
                Triple("LIGHT", "Light", ThemeSwatchLight)
            )
            themes.forEach { (key, label, swatch) ->
                val selected = settings.themeMode == key
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) tc.cyan.copy(alpha = 0.14f) else tc.cardElevated)
                        .border(
                            width = if (selected) 1.4.dp else 0.8.dp,
                            color = if (selected) tc.cyan else tc.cardBorder.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { onUpdateSettings { it.copy(themeMode = key) } }
                        .padding(vertical = 10.dp, horizontal = 8.dp)
                        .testTag("theme_${key.lowercase()}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(swatch)
                            .border(1.dp, if (selected) tc.cyan else tc.cardBorder, CircleShape)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
                        color = if (selected) tc.cyan else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
    TelemetryCard {
        SettingsToggleRow("Automatic UI Refresh", settings.autoUiRefreshEnabled) { v ->
            onUpdateSettings { it.copy(autoUiRefreshEnabled = v) }
        }
        Text(
            text = "Background monitoring continues independently when Auto UI Refresh is off. Use the global floating refresh button anytime.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }
}

@Composable
fun MonitoringCategoryPage(
    settings: SupremeSettings,
    onUpdateSettings: ((SupremeSettings) -> SupremeSettings) -> Unit
) {
    val tc = LocalTelemetryColors.current
    var capacityInput by remember(settings.designCapacityMah) {
        mutableStateOf(settings.designCapacityMah.toInt().toString())
    }
    SectionHeader(title = "Subsystems", subtitle = "Independent monitors never block each other")
    TelemetryCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuruIconCircle(Icons.Filled.Tune, tc.emerald, size = 32.dp, iconSize = 17.dp)
            Text("Independent Monitoring Controls", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
        SettingsToggleRow("Application Foreground Tracking", settings.foregroundTrackingEnabled) { v ->
            onUpdateSettings { it.copy(foregroundTrackingEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("Screen-Time Tracking", settings.screenTimeTrackingEnabled) { v ->
            onUpdateSettings { it.copy(screenTimeTrackingEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("Battery Telemetry Monitoring", settings.batteryMonitoringEnabled) { v ->
            onUpdateSettings { it.copy(batteryMonitoringEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("Network Usage Monitoring", settings.networkMonitoringEnabled) { v ->
            onUpdateSettings { it.copy(networkMonitoringEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("USB Peripheral Monitoring", settings.usbMonitoringEnabled) { v ->
            onUpdateSettings { it.copy(usbMonitoringEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("Automatic Recovery (Boot / Restart)", settings.autoRecoveryEnabled) { v ->
            onUpdateSettings { it.copy(autoRecoveryEnabled = v) }
        }
    }
    ExpandableAdvancedCard("Sampling & Design Capacity") {
        Text("Battery sampling interval: ${settings.batterySamplingIntervalSec}s", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.batterySamplingIntervalSec.toFloat(),
            onValueChange = { v -> onUpdateSettings { it.copy(batterySamplingIntervalSec = v.toInt().coerceIn(1, 60)) } },
            valueRange = 1f..60f
        )
        SettingsToggleRow("Adaptive Low-Power Sampling", settings.adaptiveLowPowerSampling) { v ->
            onUpdateSettings { it.copy(adaptiveLowPowerSampling = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = capacityInput,
                onValueChange = { capacityInput = it.filter(Char::isDigit) },
                label = { Text("Design capacity (mAh)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    val v = capacityInput.toDoubleOrNull()?.coerceIn(500.0, 30000.0)
                    if (v != null) onUpdateSettings { it.copy(designCapacityMah = v) }
                },
                shape = RoundedCornerShape(12.dp)
            ) { Text("Save") }
        }
        Text(
            text = "Changing design capacity triggers automatic estimate recalculation for Full mode.",
            style = MaterialTheme.typography.labelSmall,
            color = tc.textMuted
        )
    }
}

@Composable
fun ScreenTimeRecoveryCategoryPage(
    screenTimeMode: ScreenTimeDisplayMode,
    recoveryRunState: RecoveryRunState,
    recoveryOverview: RecoveryOverviewSnapshot,
    estimationStatus: EstimationStatus?,
    estimationRunning: Boolean,
    settings: SupremeSettings,
    hasUsageAccess: Boolean,
    dailyDiagnosticsSummary: String,
    onSelectMode: (ScreenTimeDisplayMode) -> Unit,
    onRunRecovery: () -> Unit,
    onTogglePreInstall: (Boolean) -> Unit,
    onToggleHideSystemApps: (Boolean) -> Unit = {},
    onRecalculateEstimates: () -> Unit,
    repairRunning: Boolean = false,
    lastRepairSummary: String? = null,
    onRepairLast7Days: () -> Unit = {},
    sealStatus: com.example.domain.SealStatusSnapshot? = null,
    sealingRunning: Boolean = false,
    onSealOldDataNow: () -> Unit = {},
    onOpenUsageAccess: () -> Unit,
    onShowHelp: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    SectionHeader(title = "Mode & Recovery", subtitle = "Complete (measured only) vs Full (measured + recovered + estimated)")
    ScreenTimeRecoveryCard(
        mode = screenTimeMode,
        runState = recoveryRunState,
        overview = recoveryOverview,
        includePreInstallHistory = settings.includePreInstallHistory,
        hasUsageAccess = hasUsageAccess,
        onSelectMode = onSelectMode,
        onRunRecovery = onRunRecovery,
        onTogglePreInstall = onTogglePreInstall,
        onOpenUsageAccess = onOpenUsageAccess,
        onShowHelp = onShowHelp,
        dailyDiagnosticsSummary = dailyDiagnosticsSummary,
        hideSystemAppsScreenTime = settings.hideSystemAppsScreenTime,
        onToggleHideSystemApps = onToggleHideSystemApps
    )
    TelemetryCard(borderColor = tc.amber.copy(alpha = 0.35f)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuruIconCircle(Icons.Filled.History, tc.amber, size = 32.dp, iconSize = 17.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text("Derived Usage Estimates", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Used only in Full mode • Measured baselines & sealed history (>10d) are never recalculated",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        val es = estimationStatus
        if (es != null) {
            GuruKvRow("Engine status", es.status)
            GuruKvRow(
                "Last recalculated",
                if (es.lastRunAtMs > 0L) TimeAndFormatUtils.formatDateTime(es.lastRunAtMs) else "Not yet run"
            )
            GuruKvRow("Apps profiled", es.appsProfiled.toString())
            GuruKvRow("Estimated rows", es.rowsWritten.toString())
            GuruKvRow("Avg confidence", "${es.confidenceLabel} (${String.format(Locale.US, "%.0f%%", es.avgConfidence * 100)})")
            if (!es.lastError.isNullOrBlank()) {
                Text(es.lastError, style = MaterialTheme.typography.bodySmall, color = tc.coral)
            }
        } else {
            GuruKvRow("Engine status", "Not yet run")
            Text(
                text = "Tap Recalculate now to derive estimates for recovered screen-time hours.",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onRecalculateEstimates,
            enabled = !estimationRunning,
            colors = ButtonDefaults.buttonColors(containerColor = tc.amber),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_recalculate_estimates_btn")
        ) {
            if (estimationRunning) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(8.dp))
                Text("Recalculating…", color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(6.dp))
                Text("Recalculate now", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
            }
        }
    }
    TelemetryCard(borderColor = tc.cyan.copy(alpha = 0.35f)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuruIconCircle(Icons.Filled.Build, tc.cyan, size = 32.dp, iconSize = 17.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text("Repair Last 7 Days", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Recalculate, reconcile, re-recover, and rebuild per-app hourly aggregates (current day to 7 days back). Sealed history older than 10 days is never altered.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }
        if (!lastRepairSummary.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = lastRepairSummary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onRepairLast7Days,
            enabled = !repairRunning && !estimationRunning,
            colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .semantics {
                    contentDescription = "Repair last 7 days of hourly measured and recovered data"
                }
                .testTag("repair_last_7_days_button")
        ) {
            if (repairRunning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text("Repairing 7 days…", color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Icon(Icons.Filled.Build, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(6.dp))
                Text("Repair Last 7 Days", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
            }
        }
    }
    TelemetryCard(borderColor = tc.emerald.copy(alpha = 0.35f)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuruIconCircle(Icons.Filled.Lock, tc.emerald, size = 32.dp, iconSize = 17.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text("Sealed History (>10 Days)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Permanently locks measured and recovered hourly rows older than 10 days so no repair, recalculation, or overwrite can alter them.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        val sealedCutoff = sealStatus?.sealedCutoffDate
            ?: settings.sealedUntilEpochMs.takeIf { it > 0L }?.let { TimeAndFormatUtils.formatLocalDate(it) }
        GuruKvRow("Sealed before", sealedCutoff ?: "Not yet sealed")
        GuruKvRow("Locked hourly rows", (sealStatus?.totalSealedRows ?: 0).toString())
        val overdue = sealStatus?.totalUnsealedOverTenDaysRows ?: 0
        GuruKvRow("Unsealed >10d rows", overdue.toString())
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onSealOldDataNow,
            enabled = !sealingRunning && !repairRunning && !estimationRunning,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .semantics {
                    contentDescription = "Seal aggregated history older than 10 days"
                }
                .testTag("seal_old_data_button")
        ) {
            if (sealingRunning) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = tc.emerald)
                Spacer(Modifier.width(8.dp))
                Text("Sealing…", color = tc.emerald)
            } else {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = tc.emerald)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (overdue > 0) "Seal $overdue overdue row(s) now" else "Seal older than 10 days now",
                    color = tc.emerald,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
fun FloatingOverlaysCategoryPage(
    settings: SupremeSettings,
    runtime: OverlayRuntimeSnapshot,
    onUpdateSettings: ((SupremeSettings) -> SupremeSettings) -> Unit
) {
    val tc = LocalTelemetryColors.current
    SectionHeader(title = "Floating Overlays", subtitle = "On-screen timer, telemetry & app activity indicators")
    TelemetryCard(modifier = Modifier.testTag("quick_overlay_visibility_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Quick Show / Hide", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Instantly show or disappear Floating Timer and Floating Info Window",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            if (settings.floatingTimerEnabled || settings.floatingInfoEnabled) {
                OutlinedButton(
                    onClick = {
                        onUpdateSettings {
                            it.copy(
                                floatingTimerEnabled = false,
                                floatingInfoEnabled = false
                            )
                        }
                    },
                    modifier = Modifier.testTag("hide_both_overlays_button")
                ) {
                    Text("Hide Both", maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        SettingsToggleRow(
            label = "Floating Timer Visible",
            checked = settings.floatingTimerEnabled,
            testTag = "quick_toggle_floating_timer",
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(floatingTimerEnabled = enabled) } }
        )
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.25f))
        SettingsToggleRow(
            label = "Floating Info Window Visible",
            checked = settings.floatingInfoEnabled,
            testTag = "quick_toggle_floating_info",
            onCheckedChange = { enabled -> onUpdateSettings { it.copy(floatingInfoEnabled = enabled) } }
        )
    }
    FloatingTimerSettingsCard(settings = settings, runtime = runtime, onUpdateSettings = onUpdateSettings)
    FloatingInfoWindowSettingsCard(settings = settings, runtime = runtime, onUpdateSettings = onUpdateSettings)
    com.example.ui.components.FloatingNetActivitySettingsCard(
        settings = settings,
        onToggleEnabled = { enabled -> onUpdateSettings { it.copy(floatingNetActivityEnabled = enabled) } },
        onSelectIntervalSec = { sec ->
            val safe = sec.coerceIn(
                com.example.overlay.FloatingNetActivityMath.MIN_INTERVAL_SEC,
                com.example.overlay.FloatingNetActivityMath.MAX_INTERVAL_SEC
            )
            onUpdateSettings { it.copy(floatingNetActivityIntervalSec = safe) }
        },
        onSelectStyle = { styleKey ->
            val safe = com.example.overlay.FloatingNetActivityStyle.fromKey(styleKey).key
            onUpdateSettings { it.copy(floatingNetActivityStyle = safe) }
        },
        onToggleMetric = { metric ->
            onUpdateSettings { current ->
                val parsed = com.example.overlay.FloatingNetActivityMetric.parseSelectedCsv(
                    current.floatingNetActivityMetricsCsv
                )
                val updated = com.example.overlay.FloatingNetActivityMetric.toggleMetric(parsed, metric)
                current.copy(
                    floatingNetActivityMetricsCsv = com.example.overlay.FloatingNetActivityMetric.serializeCsv(updated)
                )
            }
        },
        onSelectMetricIntervalSec = { metric, sec ->
            val safe = sec.coerceIn(
                com.example.overlay.FloatingNetActivityMath.MIN_INTERVAL_SEC,
                com.example.overlay.FloatingNetActivityMath.MAX_INTERVAL_SEC
            )
            onUpdateSettings { current ->
                val map = com.example.overlay.FloatingNetActivityMetric.parseIntervalsCsv(
                    current.floatingNetActivityMetricIntervalsCsv,
                    defaultSec = current.floatingNetActivityIntervalSec
                ).toMutableMap()
                map[metric] = safe
                current.copy(
                    floatingNetActivityMetricIntervalsCsv = com.example.overlay.FloatingNetActivityMetric.serializeIntervalsCsv(map)
                )
            }
        }
    )
}

@Composable
fun NetworkLimitsCategoryPage(
    settings: SupremeSettings,
    onSetWifiEnabled: (Boolean) -> Unit,
    onSetMobileEnabled: (Boolean) -> Unit,
    onUpdateSettings: ((SupremeSettings) -> SupremeSettings) -> Unit,
    overlayGranted: Boolean = false,
    onPreviewMobileWarning: () -> Unit = {}
) {
    val tc = LocalTelemetryColors.current
    var allowanceText by remember(settings.monthlyDataAllowanceGb) {
        mutableStateOf(String.format(Locale.US, "%.1f", settings.monthlyDataAllowanceGb))
    }
    SectionHeader(title = "Transports & Limits", subtitle = "Independent Wi-Fi / Mobile monitoring & monthly budget")
    TelemetryCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuruIconCircle(Icons.Filled.Wifi, tc.emerald, size = 32.dp, iconSize = 17.dp)
            Text("Live Transport Monitors", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        SettingsToggleRow(
            label = "Live Network Monitoring — Wi-Fi",
            checked = settings.networkMonitorWifiEnabled,
            testTag = "settings_network_monitor_wifi_switch",
            onCheckedChange = onSetWifiEnabled
        )
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.25f))
        SettingsToggleRow(
            label = "Live Network Monitoring — Mobile Data",
            checked = settings.networkMonitorMobileEnabled,
            testTag = "settings_network_monitor_mobile_switch",
            onCheckedChange = onSetMobileEnabled
        )
        Text(
            text = "Only enabled transports are polled (fixed 120s reconnection grace). When the active connection's toggle is OFF, polling pauses to save CPU and battery.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }
    TelemetryCard(modifier = Modifier.testTag("settings_live_net_retention_card")) {
        val currentDays = com.example.domain.NetworkSessionLifecycleEngine.clampRetentionDays(settings.liveNetworkRetentionDays)
        var retentionText by remember(currentDays) { mutableStateOf(currentDays.toString()) }
        var retentionError by remember { mutableStateOf<String?>(null) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuruIconCircle(Icons.Filled.History, tc.cyan, size = 32.dp, iconSize = 17.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text("Live Network History Retention", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Current: ${com.example.domain.NetworkSessionLifecycleEngine.formatRetentionLabel(currentDays)} (1 day – 10 years)",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.cyan
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val presets = listOf(1 to "1d", 7 to "7d", 30 to "30d", 90 to "90d", 365 to "1y", 1095 to "3y", 3650 to "10y")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            presets.forEach { (days, label) ->
                FilterChip(
                    selected = currentDays == days,
                    onClick = {
                        retentionError = null
                        retentionText = days.toString()
                        onUpdateSettings { it.copy(liveNetworkRetentionDays = days) }
                    },
                    label = { Text(label) },
                    modifier = Modifier.testTag("settings_retention_chip_$label")
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = retentionText,
                onValueChange = { raw ->
                    retentionText = raw.filter(Char::isDigit).take(4)
                    retentionError = null
                },
                label = { Text("Custom days (1–3650)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_retention_days_input")
            )
            OutlinedButton(
                onClick = {
                    val parsed = retentionText.toIntOrNull()
                    if (parsed == null || parsed !in 1..3650) {
                        retentionError = "Enter 1 to 3650 days."
                    } else {
                        retentionError = null
                        onUpdateSettings { it.copy(liveNetworkRetentionDays = parsed) }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("settings_retention_save_button")
            ) { Text("Save") }
        }
        if (retentionError != null) {
            Spacer(Modifier.height(4.dp))
            Text(retentionError!!, style = MaterialTheme.typography.bodySmall, color = tc.coral)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Steady-state live samples aggregate into 1-minute buckets to keep storage compact; only the mid-minute Initial Bucket uses short checkpoints before compacting.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }
    TelemetryCard {
        Text("Data Allowance & Alerts", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = allowanceText,
                onValueChange = { allowanceText = it },
                label = { Text("Monthly allowance (GB)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    val v = allowanceText.toDoubleOrNull()?.coerceIn(0.5, 2000.0)
                    if (v != null) onUpdateSettings { it.copy(monthlyDataAllowanceGb = v) }
                },
                shape = RoundedCornerShape(12.dp)
            ) { Text("Save") }
        }
        Spacer(Modifier.height(6.dp))
        Text("Billing cycle start day: ${settings.billingCycleStartDay}", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.billingCycleStartDay.toFloat(),
            onValueChange = { v -> onUpdateSettings { it.copy(billingCycleStartDay = v.toInt().coerceIn(1, 28)) } },
            valueRange = 1f..28f
        )
        Text("Warning threshold: ${settings.mobileDataWarningPct}%", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.mobileDataWarningPct.toFloat(),
            onValueChange = { v -> onUpdateSettings { it.copy(mobileDataWarningPct = v.toInt().coerceIn(10, 100)) } },
            valueRange = 10f..100f
        )
    }
    TelemetryCard(modifier = Modifier.testTag("settings_relative_mobile_warning_card")) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val currentStepMb = settings.mobileRelativeWarningStepMb.coerceIn(
            com.example.domain.MobileDataCycleEngine.MIN_STEP_MB,
            com.example.domain.MobileDataCycleEngine.MAX_STEP_MB
        )
        val currentSide = com.example.domain.MobileDataCycleEngine.normalizeSide(settings.mobileRelativeWarningSide)
        var stepText by remember(currentStepMb) { mutableStateOf(currentStepMb.toString()) }
        var stepError by remember { mutableStateOf<String?>(null) }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuruIconCircle(Icons.Filled.NotificationsActive, tc.cyan, size = 32.dp, iconSize = 17.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text("Relative Mobile Data Warning", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Compact side overlay for 10s every +$currentStepMb MB used (never rotates or covers center)",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        SettingsToggleRow(
            label = "Enable Side Warning Overlay",
            checked = settings.mobileRelativeWarningEnabled,
            testTag = "settings_relative_warning_switch",
            onCheckedChange = { enabled ->
                onUpdateSettings { it.copy(mobileRelativeWarningEnabled = enabled) }
            }
        )
        Spacer(Modifier.height(6.dp))
        val stepPresets = listOf(50, 100, 250, 500, 1024)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            stepPresets.forEach { mb ->
                val label = if (mb >= 1024) "${mb / 1024} GB" else "$mb MB"
                FilterChip(
                    selected = currentStepMb == mb,
                    onClick = {
                        stepError = null
                        stepText = mb.toString()
                        onUpdateSettings { it.copy(mobileRelativeWarningStepMb = mb) }
                    },
                    label = { Text(label) },
                    modifier = Modifier.testTag("settings_rel_warn_preset_$mb")
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = stepText,
                onValueChange = { raw ->
                    stepText = raw.filter(Char::isDigit).take(6)
                    stepError = null
                },
                label = { Text("Warn every (MB)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_rel_warn_mb_input")
            )
            OutlinedButton(
                onClick = {
                    val parsed = stepText.toIntOrNull()
                    if (parsed == null || parsed !in com.example.domain.MobileDataCycleEngine.MIN_STEP_MB..com.example.domain.MobileDataCycleEngine.MAX_STEP_MB) {
                        stepError = "Enter 1 to 102400 MB."
                    } else {
                        stepError = null
                        onUpdateSettings { it.copy(mobileRelativeWarningStepMb = parsed) }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("settings_rel_warn_save_button")
            ) { Text("Save") }
        }
        if (stepError != null) {
            Spacer(Modifier.height(4.dp))
            Text(stepError!!, style = MaterialTheme.typography.bodySmall, color = tc.coral)
        }
        Spacer(Modifier.height(8.dp))
        Text("Screen edge side", style = MaterialTheme.typography.labelSmall, color = tc.textMuted)
        Spacer(Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = currentSide == com.example.domain.MobileDataCycleEngine.SIDE_LEFT,
                onClick = { onUpdateSettings { it.copy(mobileRelativeWarningSide = com.example.domain.MobileDataCycleEngine.SIDE_LEFT) } },
                label = { Text("Left Edge") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_rel_warn_side_left")
            )
            FilterChip(
                selected = currentSide == com.example.domain.MobileDataCycleEngine.SIDE_RIGHT,
                onClick = { onUpdateSettings { it.copy(mobileRelativeWarningSide = com.example.domain.MobileDataCycleEngine.SIDE_RIGHT) } },
                label = { Text("Right Edge") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("settings_rel_warn_side_right")
            )
        }
        Spacer(Modifier.height(8.dp))
        if (!overlayGranted) {
            OutlinedButton(
                onClick = { context.startActivity(com.example.monitoring.PermissionChecker.overlaySettingsIntent(context)) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("settings_rel_warn_grant_overlay")
            ) {
                Text("Grant Display Over Apps Permission", color = tc.amber)
            }
        } else {
            OutlinedButton(
                onClick = onPreviewMobileWarning,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("settings_rel_warn_preview_button")
            ) {
                Text("Preview 10s Side Overlay", color = tc.cyan)
            }
        }
    }
    ExpandableAdvancedCard("Speed Unit & Polling") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("MBPS" to "Mbps", "MB_PER_SEC" to "MB/s").forEach { (key, lbl) ->
                val sel = settings.advancedNetworkSpeedUnit == key
                OutlinedButton(
                    onClick = { onUpdateSettings { it.copy(advancedNetworkSpeedUnit = key) } },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(lbl, color = if (sel) tc.cyan else tc.textMuted, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
        Text("Speed polling interval: ${settings.advancedNetworkSpeedIntervalSec}s", style = MaterialTheme.typography.bodySmall)
        Slider(
            value = settings.advancedNetworkSpeedIntervalSec.toFloat(),
            onValueChange = { v -> onUpdateSettings { it.copy(advancedNetworkSpeedIntervalSec = v.toInt().coerceIn(1, 60)) } },
            valueRange = 1f..60f
        )
    }
}

@Composable
fun RankingsAlertsCategoryPage(
    settings: SupremeSettings,
    onSetResourceRankingEnabled: (Boolean) -> Unit,
    onUpdateSettings: ((SupremeSettings) -> SupremeSettings) -> Unit
) {
    val tc = LocalTelemetryColors.current
    SectionHeader(title = "Rankings & Alerts", subtitle = "Custom formula weights & optional threshold notifications")
    TelemetryCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuruIconCircle(Icons.Filled.Speed, tc.cyan, size = 32.dp, iconSize = 17.dp)
            Text("Resource Ranking System", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(6.dp))
        SettingsToggleRow(
            label = "Resource Ranking System",
            checked = settings.resourceRankingEnabled,
            testTag = "settings_resource_ranking_switch",
            onCheckedChange = onSetResourceRankingEnabled
        )
        Text(
            text = "Optional custom-formula app leaderboard & achievements. Disabling suspends ranking calculations without stopping core monitors.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }
    TelemetryCard {
        val currentMin = settings.rankingMinOnBatteryMinutes.coerceIn(0, 120)
        val badgeText = if (currentMin == 0) "No min" else "${currentMin}m"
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
                GuruIconCircle(Icons.Filled.Tune, tc.emerald, size = 32.dp, iconSize = 17.dp)
                Column {
                    Text("Min Time to Be Ranked", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Foreground on battery required for 11-category rankings",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            QualityTag(text = badgeText, accent = if (currentMin == 0) tc.amber else tc.emerald)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(0, 5, 10, 15, 30).forEach { preset ->
                FilterChip(
                    selected = currentMin == preset,
                    onClick = { onUpdateSettings { it.copy(rankingMinOnBatteryMinutes = preset) } },
                    label = { Text(if (preset == 0) "No min" else "${preset}m") },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("settings_ranking_min_preset_$preset")
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (currentMin == 0) {
                "Every active app joins rankings immediately."
            } else {
                "Apps under ${currentMin}m on battery remain Unranked below ranked apps."
            },
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
        Slider(
            value = currentMin.coerceAtMost(60).toFloat(),
            onValueChange = { v ->
                val mins = v.toInt().coerceIn(0, 60)
                onUpdateSettings { it.copy(rankingMinOnBatteryMinutes = mins) }
            },
            valueRange = 0f..60f,
            steps = 59,
            modifier = Modifier.testTag("settings_ranking_min_slider")
        )
    }
    ExpandableAdvancedCard("Ranking Weights (A–E)") {
        GuruKvRow("A — Screen time weight", String.format(Locale.US, "%.2f", settings.rankingWeightScreenTimeA))
        GuruKvRow("B — Energy weight", String.format(Locale.US, "%.2f", settings.rankingWeightEnergyB))
        GuruKvRow("C — Mobile data weight", String.format(Locale.US, "%.2f", settings.rankingWeightMobileDataC))
        GuruKvRow("D — Wi-Fi data weight", String.format(Locale.US, "%.2f", settings.rankingWeightWifiDataD))
        GuruKvRow("E — Multiplier", String.format(Locale.US, "%.2f", settings.rankingMultiplierE))
        Text("Adjust weights interactively in Usage → Rankings.", style = MaterialTheme.typography.labelSmall, color = tc.textMuted)
    }
    TelemetryCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GuruIconCircle(Icons.Filled.NotificationsActive, tc.amber, size = 32.dp, iconSize = 17.dp)
            Text("Optional Threshold Alerts", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        SettingsToggleRow("High Battery Temp Alert (${settings.alertHighBatteryTempC.toInt()}°C)", settings.alertTempEnabled) { v ->
            onUpdateSettings { it.copy(alertTempEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("Unusual Battery Discharge Alert", settings.alertUnusualDischargeEnabled) { v ->
            onUpdateSettings { it.copy(alertUnusualDischargeEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("Excessive Daily Screen Time Alert", settings.alertScreenTimeEnabled) { v ->
            onUpdateSettings { it.copy(alertScreenTimeEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("High Mobile Data Alert", settings.alertHighDataEnabled) { v ->
            onUpdateSettings { it.copy(alertHighDataEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("Monitoring Interruption & Recovery Alerts", settings.alertMonitoringInterruptionEnabled) { v ->
            onUpdateSettings { it.copy(alertMonitoringInterruptionEnabled = v) }
        }
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
        SettingsToggleRow("Permission Revocation Alert", settings.alertPermissionRevocationEnabled) { v ->
            onUpdateSettings { it.copy(alertPermissionRevocationEnabled = v) }
        }
    }
}

@Composable
fun LogAboutCategoryPage(
    events: List<MonitoringEventEntity>
) {
    val tc = LocalTelemetryColors.current
    SectionHeader(title = "Activity Log & About", subtitle = "Engine events, privacy & offline architecture")
    TelemetryCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GuruIconCircle(Icons.Filled.Info, tc.cyan, size = 28.dp, iconSize = 15.dp)
            Text("About Supreme ON", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        GuruKvRow("Network access", "100% Offline (no INTERNET permission)")
        GuruKvRow("Data storage", "Local Room SQLite v7")
        Text(
            text = "All telemetry, recovery, estimation, and backup features run strictly on your device. No analytics or data ever leave this phone.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
    TelemetryCard {
        Text("Recovery & Engine Activity Log", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        if (events.isEmpty()) {
            Text("No events logged yet.", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
        } else {
            events.take(20).forEachIndexed { idx, ev ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("${ev.category} • ${TimeAndFormatUtils.formatDateTime(ev.timestamp)}", style = MonoValueSmall, color = tc.cyan)
                        Text(ev.message, style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                    }
                    QualityTag(ev.status, if (ev.status == "OK") tc.emerald else tc.amber)
                }
                if (idx < minOf(19, events.lastIndex)) {
                    HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
                }
            }
        }
    }
}
