package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.monitoring.PermissionChecker
import com.example.ui.components.BatteryProgressBar
import com.example.ui.components.GlobalLegendInfoButton
import com.example.ui.components.GuruHeroCard
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.QualityTag
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.SupremeViewModel

@Composable
fun PermissionWizardScreen(
    viewModel: SupremeViewModel,
    onFinish: () -> Unit,
    contentPadding: PaddingValues
) {
    BackHandler(onBack = onFinish)

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val tc = LocalTelemetryColors.current
    val health by viewModel.monitoringHealth.collectAsStateWithLifecycle()
    val perms = health.permissions

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionsSnapshot()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissionsSnapshot()
    }

    val grantedCount = listOf(
        perms.accessibilityEnabled,
        perms.usageAccessGranted,
        perms.notificationsGranted,
        perms.overlayGranted,
        perms.ignoringBatteryOptimizations
    ).count { it }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("permission_wizard_screen"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            GuruHeroCard(accent = if (grantedCount == 5) tc.emerald else tc.cyan) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SUPREME ON Setup",
                        style = MaterialTheme.typography.headlineMedium,
                        color = tc.cyan,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        QualityTag("$grantedCount / 5 Ready", if (grantedCount == 5) tc.emerald else tc.cyan)
                        GlobalLegendInfoButton()
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Grant only the permissions needed for the monitoring modules you want. Supreme ON operates 100% offline, never collects typed text or screen contents, and starts tracking strictly from installation onward.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
                Spacer(Modifier.height(12.dp))
                BatteryProgressBar(
                    fraction = grantedCount / 5f,
                    accent = if (grantedCount == 5) tc.emerald else tc.cyan,
                    heightDp = 6
                )
            }
        }

        item {
            PermissionStepCard(
                icon = Icons.Filled.AccessibilityNew,
                title = "1. Accessibility Service (Foreground Tracker)",
                why = "Detects the single focused foreground app in real time for accurate screen-time & battery attribution. Strictly collects package name only (canRetrieveWindowContent=false) and completely pauses when the screen is off.",
                granted = perms.accessibilityEnabled,
                actionLabel = if (perms.accessibilityEnabled) "Manage" else "Enable Accessibility",
                testTag = "wizard_accessibility_btn",
                onAction = {
                    runCatching { context.startActivity(PermissionChecker.accessibilitySettingsIntent()) }
                }
            )
        }

        item {
            PermissionStepCard(
                icon = Icons.Filled.DataUsage,
                title = "2. Usage Access (Network & Reconciliation)",
                why = "Required by Android's NetworkStatsManager to read per-app Wi-Fi & mobile data without any VPN, and by UsageEvents for historical verification.",
                granted = perms.usageAccessGranted,
                actionLabel = if (perms.usageAccessGranted) "Manage" else "Grant Usage Access",
                testTag = "wizard_usage_btn",
                onAction = {
                    runCatching { context.startActivity(PermissionChecker.usageAccessSettingsIntent()) }
                }
            )
        }

        item {
            PermissionStepCard(
                icon = Icons.Filled.Notifications,
                title = "3. Notifications",
                why = "Displays the low-priority ongoing telemetry status notification and optional battery temperature or mobile-data threshold alerts.",
                granted = perms.notificationsGranted,
                actionLabel = if (perms.notificationsGranted) "Granted" else "Allow Notifications",
                testTag = "wizard_notif_btn",
                onAction = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            )
        }

        item {
            PermissionStepCard(
                icon = Icons.Filled.Layers,
                title = "4. Display Over Other Apps (Optional)",
                why = "Enables the customizable 4-mode Floating Timer and Floating Information Window above other apps. Not required if you only use the main dashboard.",
                granted = perms.overlayGranted,
                actionLabel = if (perms.overlayGranted) "Manage" else "Allow Overlay",
                testTag = "wizard_overlay_btn",
                onAction = {
                    runCatching { context.startActivity(PermissionChecker.overlaySettingsIntent(context)) }
                }
            )
        }

        item {
            PermissionStepCard(
                icon = Icons.Filled.BatterySaver,
                title = "5. Background Reliability (Battery Optimization & OEMs)",
                why = "Prevents Android and OEM battery managers from stopping continuous tracking. Set Battery to 'Unrestricted' / 'No restrictions' — Xiaomi/HyperOS/MIUI: enable Autostart; Samsung: add to Never sleeping apps; OnePlus/Oppo/Vivo/Realme: allow Background activity & Auto-launch.",
                granted = perms.ignoringBatteryOptimizations,
                actionLabel = if (perms.ignoringBatteryOptimizations) "App Info" else "Disable Optimization",
                testTag = "wizard_battery_opt_btn",
                onAction = {
                    val intent = if (perms.ignoringBatteryOptimizations) {
                        PermissionChecker.appDetailsSettingsIntent(context)
                    } else {
                        PermissionChecker.batteryOptimizationSettingsIntent(context)
                    }
                    runCatching { context.startActivity(intent) }
                }
            )
        }

        item {
            val trueHardwareGranted = perms.shizukuPermissionGranted ||
                (perms.batteryStatsPermissionGranted && perms.dumpPermissionGranted)
            PermissionStepCard(
                icon = Icons.Filled.Terminal,
                title = "6. Hardware Battery Stats (Optional • Shizuku / ADB)",
                why = "Unlocks direct Measured per-UID CPU, GPU, Network & Wakelock hardware energy via Shizuku (recommended on Redmi / HyperOS) or ADB without root. When not granted yet, True Battery Use cleanly displays Calibrated Estimates.",
                granted = trueHardwareGranted,
                actionLabel = when {
                    trueHardwareGranted -> "Hardware Stats Connected"
                    perms.shizukuRunning -> "Authorize via Shizuku"
                    perms.shizukuInstalled -> "Open Shizuku App"
                    else -> "Refresh / Grant Later in Battery Tab"
                },
                testTag = "wizard_true_battery_btn",
                onAction = {
                    when {
                        perms.shizukuRunning && !perms.shizukuPermissionGranted -> {
                            viewModel.requestShizukuPermission()
                        }
                        perms.shizukuInstalled && !perms.shizukuRunning -> {
                            PermissionChecker.shizukuLaunchIntent(context)?.let {
                                runCatching { context.startActivity(it) }
                            }
                        }
                        else -> viewModel.refreshTrueBatteryStatsNow()
                    }
                }
            )
        }

        item {
            TelemetryCard(borderColor = tc.emerald.copy(alpha = 0.35f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GuruIconCircle(Icons.Filled.Security, tc.emerald, size = 32.dp, iconSize = 17.dp)
                    Text("Privacy & Offline Guarantee", style = MaterialTheme.typography.titleSmall)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "• Zero internet permission required for core telemetry.\n• Zero collection of passwords, messages, keystrokes, or screen content.\n• All raw sessions auto-clean 24 hours after permanent hourly/daily summarization.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }

        item {
            Button(
                onClick = {
                    viewModel.updateSettings { it.copy(wizardCompleted = true) }
                    onFinish()
                },
                colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("wizard_finish_button")
            ) {
                Text(
                    text = "Continue to Supreme ON Dashboard",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun PermissionStepCard(
    icon: ImageVector,
    title: String,
    why: String,
    granted: Boolean,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val accent = if (granted) tc.emerald else tc.cyan
    TelemetryCard(borderColor = if (granted) tc.emerald.copy(alpha = 0.35f) else null) {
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
                GuruIconCircle(icon, accent, size = 34.dp, iconSize = 18.dp)
                Text(title, style = MaterialTheme.typography.titleSmall)
            }
            if (granted) {
                QualityTag("GRANTED", tc.emerald)
            } else {
                QualityTag("REQUIRED", tc.amber)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(why, style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onAction,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag(testTag)
        ) {
            if (granted) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = tc.emerald)
                Spacer(Modifier.padding(horizontal = 4.dp))
            }
            Text(actionLabel)
        }
    }
}
