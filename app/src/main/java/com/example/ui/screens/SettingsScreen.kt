package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.db.OperationReportEntity
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.ScreenTimeReconciler
import com.example.domain.TimeAndFormatUtils
import com.example.ui.components.OperationReportView
import com.example.ui.components.RecoveredScreenTimeHelpDialog
import com.example.ui.components.toReportDisplayData
import com.example.ui.screens.settings.AppearanceCategoryPage
import com.example.ui.screens.settings.BackupStorageCategoryPage
import com.example.ui.screens.settings.DeleteResetCategoryPage
import com.example.ui.screens.settings.DeleteTarget
import com.example.ui.screens.settings.FloatingOverlaysCategoryPage
import com.example.ui.screens.settings.LogAboutCategoryPage
import com.example.ui.screens.settings.MonitoringCategoryPage
import com.example.ui.screens.settings.NetworkLimitsCategoryPage
import com.example.ui.screens.settings.PermissionsCategoryPage
import com.example.ui.screens.settings.RankingsAlertsCategoryPage
import com.example.ui.screens.settings.ScreenTimeRecoveryCategoryPage
import com.example.ui.screens.settings.SettingsHubScreen
import com.example.ui.screens.settings.SettingsPage
import com.example.ui.screens.settings.SettingsToggleRow
import com.example.ui.screens.settings.buildSettingsCategoryEntries
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.SupremeViewModel
import java.util.Locale

@Composable
fun SettingsScreen(
    viewModel: SupremeViewModel,
    onOpenPermissionWizard: () -> Unit,
    contentPadding: PaddingValues,
    initialPageKey: String? = null,
    onConsumeInitialPageKey: () -> Unit = {}
) {
    val tc = LocalTelemetryColors.current
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val overlayRuntime by viewModel.overlayRuntime.collectAsStateWithLifecycle()
    val storage by viewModel.storageStats.collectAsStateWithLifecycle()
    val events by viewModel.monitoringEvents.collectAsStateWithLifecycle()
    val pendingRestore by viewModel.pendingRestoreInspection.collectAsStateWithLifecycle()
    val lastRestoreReport by viewModel.lastRestoreReport.collectAsStateWithLifecycle()
    val lastOperationReport by viewModel.lastOperationReport.collectAsStateWithLifecycle()
    val backupReports by viewModel.backupOperationReports.collectAsStateWithLifecycle()
    val screenTimeMode by viewModel.screenTimeDisplayMode.collectAsStateWithLifecycle()
    val recoveryOverview by viewModel.recoveryOverview.collectAsStateWithLifecycle()
    val recoveryRunState by viewModel.recoveryRunState.collectAsStateWithLifecycle()
    val estimationStatus by viewModel.estimationStatus.collectAsStateWithLifecycle()
    val estimationRunning by viewModel.estimationRunning.collectAsStateWithLifecycle()
    val repairRunning by viewModel.repairRunning.collectAsStateWithLifecycle()
    val lastRepairSummary by viewModel.lastRepairSummary.collectAsStateWithLifecycle()
    val sealStatus by viewModel.sealStatus.collectAsStateWithLifecycle()
    val sealingRunning by viewModel.sealingRunning.collectAsStateWithLifecycle()
    val health by viewModel.monitoringHealth.collectAsStateWithLifecycle()
    val todayCounters by viewModel.todayCounters.collectAsStateWithLifecycle()
    val recTodayDev by viewModel.recoveredHourlyDeviceForToday.collectAsStateWithLifecycle()

    var currentPageName by rememberSaveable { mutableStateOf(SettingsPage.HUB.name) }
    val currentPage = remember(currentPageName) {
        runCatching { SettingsPage.valueOf(currentPageName) }.getOrDefault(SettingsPage.HUB)
    }

    LaunchedEffect(initialPageKey) {
        val target = SettingsPage.fromDeepLinkKey(initialPageKey)
        if (target != null) {
            currentPageName = target.name
            onConsumeInitialPageKey()
        }
    }

    // Separate scroll state per page
    val hubListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val pageScrollStates = remember { mutableStateMapOf<SettingsPage, androidx.compose.foundation.ScrollState>() }

    var showRecoveryHelp by remember { mutableStateOf(false) }
    var inspectedReport by remember { mutableStateOf<OperationReportEntity?>(null) }

    val dailyDiagnosticsSummary = remember(todayCounters, recTodayDev) {
        val mMs = todayCounters.screenOnMs.coerceAtLeast(0L)
        val rMs = recTodayDev.sumOf { it.screenOnMs.coerceAtLeast(0L) }
        val osMs = recTodayDev.sumOf { it.osScreenOnMs.coerceAtLeast(0L) }
        val appsMs = todayCounters.totalAppOnBatteryMs.coerceAtLeast(0L)
        val fullMs = (mMs + rMs).coerceAtMost(
            ScreenTimeReconciler.dayLengthMs(TimeAndFormatUtils.todayLocalDate())
        )
        val unattrMs = (mMs - appsMs).coerceAtLeast(0L)
        "Today diag: measured ${TimeAndFormatUtils.formatDurationSeconds(mMs)} / " +
            "recovered ${TimeAndFormatUtils.formatDurationSeconds(rMs)} / " +
            "OS ceiling ${if (osMs > 0L) TimeAndFormatUtils.formatDurationSeconds(osMs) else "—"} / " +
            "unattributed ${TimeAndFormatUtils.formatDurationSeconds(unattrMs)} (Full ${TimeAndFormatUtils.formatDurationSeconds(fullMs)})"
    }

    LaunchedEffect(Unit) {
        viewModel.loadStorageStats()
        viewModel.refreshSealStatus()
    }

    val dailyCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let(viewModel::exportDailySummaryCsv) }

    val usbCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri -> uri?.let(viewModel::exportUsbAndChargingCsv) }

    val zipBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> uri?.let(viewModel::createZipBackup) }

    val zipRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::inspectRestoreZip) }

    BackHandler(enabled = currentPage != SettingsPage.HUB) {
        currentPageName = SettingsPage.HUB.name
    }

    val effectiveLastBackupMs = listOfNotNull(
        storage?.lastBackupEpochMs?.takeIf { it > 0L },
        settings.lastBackupEpochMs.takeIf { it > 0L },
        backupReports.firstOrNull()?.createdAtMs?.takeIf { it > 0L }
    ).maxOrNull() ?: 0L

    val entries = buildSettingsCategoryEntries(
        permissionsStatus = buildString {
            val perms = health.permissions
            val grantedCount = listOf(
                perms.usageAccessGranted,
                perms.accessibilityEnabled,
                perms.notificationsGranted,
                perms.overlayGranted,
                perms.ignoringBatteryOptimizations
            ).count { it }
            append("$grantedCount/5 key permissions active")
        },
        themeStatus = "${settings.themeMode.replace('_', ' ')} • Auto refresh ${if (settings.autoUiRefreshEnabled) "ON" else "OFF"}",
        monitoringStatus = buildString {
            val active = listOf(
                settings.foregroundTrackingEnabled,
                settings.screenTimeTrackingEnabled,
                settings.batteryMonitoringEnabled,
                settings.networkMonitoringEnabled,
                settings.usbMonitoringEnabled
            ).count { it }
            append("$active/5 engines active • ${settings.batterySamplingIntervalSec}s sampling")
        },
        recoveryStatus = if (screenTimeMode == ScreenTimeDisplayMode.FULL) {
            val es = estimationStatus
            if (es != null) {
                "Full mode • ${es.appsProfiled} apps • ${es.confidenceLabel} confidence"
            } else {
                "Full mode • Estimates not yet computed"
            }
        } else {
            "Complete mode (measured only)"
        },
        overlaysStatus = "Timer ${if (settings.floatingTimerEnabled) "ON" else "OFF"} • Info ${if (settings.floatingInfoEnabled) "ON" else "OFF"}",
        networkStatus = "Wi-Fi ${if (settings.networkMonitorWifiEnabled) "ON" else "OFF"} • Mobile ${if (settings.networkMonitorMobileEnabled) "ON" else "OFF"} • ${String.format(Locale.US, "%.0f", settings.monthlyDataAllowanceGb)} GB",
        rankingsAlertsStatus = "Rankings ${if (settings.resourceRankingEnabled) "ON" else "OFF"} • ${listOf(settings.alertTempEnabled, settings.alertUnusualDischargeEnabled, settings.alertScreenTimeEnabled, settings.alertHighDataEnabled, settings.alertMonitoringInterruptionEnabled).count { it }} alerts",
        storageStatus = storage?.let { "${TimeAndFormatUtils.formatBytes(it.dbSizeBytes)} • ${backupReports.size} backup(s)" } ?: "Loading storage stats…",
        deleteStatus = "3-tier deletion with dry-run & backup check",
        logStatus = "${events.size} event(s) • 100% offline • SQLite v7"
    )

    if (currentPage == SettingsPage.HUB) {
        SettingsHubScreen(
            entries = entries,
            listState = hubListState,
            contentPadding = contentPadding,
            onOpenPage = { page -> currentPageName = page.name }
        )
    } else {
        val pageScroll = pageScrollStates.getOrPut(currentPage) { androidx.compose.foundation.ScrollState(0) }
        val layoutDirection = LocalLayoutDirection.current
        val startPad = contentPadding.calculateLeftPadding(layoutDirection)
        val endPad = contentPadding.calculateRightPadding(layoutDirection)
        val topPad = contentPadding.calculateTopPadding()
        val bottomPad = contentPadding.calculateBottomPadding()
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            // Sub-page top bar with back arrow and title
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = endPad, top = topPad, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { currentPageName = SettingsPage.HUB.name },
                    modifier = Modifier.testTag("settings_subpage_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Settings",
                        tint = tc.cyan
                    )
                }
                Text(
                    text = currentPage.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            // Bottom contentPadding MUST sit inside verticalScroll so content scrolls behind the floating nav bar (no black strip)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(pageScroll)
                    .padding(
                        start = startPad,
                        end = endPad,
                        top = 6.dp,
                        bottom = bottomPad + 16.dp
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (currentPage) {
                    SettingsPage.PERMISSIONS -> PermissionsCategoryPage(
                        health = health,
                        onOpenPermissionWizard = onOpenPermissionWizard
                    )

                    SettingsPage.APPEARANCE -> AppearanceCategoryPage(
                        settings = settings,
                        onUpdateSettings = viewModel::updateSettings
                    )

                    SettingsPage.MONITORING -> MonitoringCategoryPage(
                        settings = settings,
                        onUpdateSettings = viewModel::updateSettings
                    )

                    SettingsPage.SCREEN_TIME_RECOVERY -> ScreenTimeRecoveryCategoryPage(
                        screenTimeMode = screenTimeMode,
                        recoveryRunState = recoveryRunState,
                        recoveryOverview = recoveryOverview,
                        estimationStatus = estimationStatus,
                        estimationRunning = estimationRunning,
                        settings = settings,
                        hasUsageAccess = health.permissions.usageAccessGranted,
                        dailyDiagnosticsSummary = dailyDiagnosticsSummary,
                        onSelectMode = viewModel::setScreenTimeDisplayMode,
                        onRunRecovery = viewModel::triggerManualScreenTimeRecovery,
                        onTogglePreInstall = viewModel::setIncludePreInstallHistory,
                        onToggleHideSystemApps = viewModel::setHideSystemAppsScreenTime,
                        onRecalculateEstimates = { viewModel.recalculateEstimatesNow() },
                        repairRunning = repairRunning,
                        lastRepairSummary = lastRepairSummary,
                        onRepairLast7Days = { viewModel.repairLastSevenDays() },
                        sealStatus = sealStatus,
                        sealingRunning = sealingRunning,
                        onSealOldDataNow = { viewModel.sealOlderThanTenDaysNow() },
                        onOpenUsageAccess = onOpenPermissionWizard,
                        onShowHelp = { showRecoveryHelp = true }
                    )

                    SettingsPage.FLOATING_OVERLAYS -> FloatingOverlaysCategoryPage(
                        settings = settings,
                        runtime = overlayRuntime,
                        onUpdateSettings = viewModel::updateSettings
                    )

                    SettingsPage.NETWORK_LIMITS -> NetworkLimitsCategoryPage(
                        settings = settings,
                        onSetWifiEnabled = viewModel::setNetworkMonitorWifiEnabled,
                        onSetMobileEnabled = viewModel::setNetworkMonitorMobileEnabled,
                        onUpdateSettings = viewModel::updateSettings,
                        overlayGranted = health.permissions.overlayGranted,
                        onPreviewMobileWarning = { viewModel.previewMobileWarningOverlay() }
                    )

                    SettingsPage.RANKINGS_ALERTS -> RankingsAlertsCategoryPage(
                        settings = settings,
                        onSetResourceRankingEnabled = viewModel::setResourceRankingEnabled,
                        onUpdateSettings = viewModel::updateSettings
                    )

                    SettingsPage.BACKUP_STORAGE -> BackupStorageCategoryPage(
                        storage = storage,
                        settings = settings,
                        backupReports = backupReports,
                        onRunAggregation = viewModel::runAggregationAndCleanupNow,
                        onExportDailyCsv = { dailyCsvLauncher.launch("supreme_on_daily_${TimeAndFormatUtils.todayLocalDate()}.csv") },
                        onExportUsbCsv = { usbCsvLauncher.launch("supreme_on_usb_charging_${TimeAndFormatUtils.todayLocalDate()}.csv") },
                        onCreateZipBackup = { zipBackupLauncher.launch("supreme_on_backup_${TimeAndFormatUtils.todayLocalDate()}.zip") },
                        onRestoreZip = { zipRestoreLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                        onOpenReport = { inspectedReport = it },
                        repairRunning = repairRunning,
                        lastRepairSummary = lastRepairSummary,
                        onRepairHistoricalData = { viewModel.repairLastSevenDays() }
                    )

                    SettingsPage.DELETE_RESET -> DeleteResetCategoryPage(
                        lastBackupEpochMs = effectiveLastBackupMs,
                        onLoadLiveStats = { viewModel.loadDeleteRowStats() },
                        onComputeDryRun = { target, s, e -> viewModel.computeDeleteDryRunCounts(target, s, e) },
                        onExecuteDelete = { target, s, e ->
                            when (target) {
                                is DeleteTarget.Measured -> viewModel.deleteSelectiveHistory(target.category, s, e)
                            }
                        },
                        onCreateBackupFirst = {
                            zipBackupLauncher.launch("supreme_on_backup_${TimeAndFormatUtils.todayLocalDate()}.zip")
                        }
                    )

                    SettingsPage.LOG_ABOUT -> LogAboutCategoryPage(events = events)
                    SettingsPage.HUB -> {}
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showRecoveryHelp) {
        RecoveredScreenTimeHelpDialog(onDismiss = { showRecoveryHelp = false })
    }

    // Restore Preview using OperationReportView
    pendingRestore?.let { (_, inspection) ->
        val preview = inspection.preview
        var restoreSettings by remember(inspection.createdAtEpochMs, inspection.dbSizeBytes) {
            mutableStateOf(inspection.hasSettings)
        }
        val canConfirm = inspection.valid && preview != null &&
            (!preview.isEmptyBackup || (inspection.hasSettings && restoreSettings))
        val reportData = remember(inspection) { inspection.toReportDisplayData() }
        AlertDialog(
            onDismissRequest = viewModel::dismissRestoreDialog,
            title = { Text(if (inspection.valid) "Backup Merge Preview" else "Invalid Backup Archive") },
            text = {
                OperationReportView(
                    data = reportData,
                    primaryButtonText = if (canConfirm) {
                        if (preview?.isEmptyBackup == true) "Restore Settings" else "Merge & Restore"
                    } else "Close",
                    onPrimaryClick = {
                        if (canConfirm) {
                            viewModel.confirmRestoreFromZip(restoreSettings = restoreSettings)
                        } else {
                            viewModel.dismissRestoreDialog()
                        }
                    },
                    secondaryButtonText = if (canConfirm) "Cancel" else null,
                    onSecondaryClick = if (canConfirm) viewModel::dismissRestoreDialog else null,
                    extraContent = {
                        if (inspection.valid && inspection.hasSettings) {
                            SettingsToggleRow(
                                label = "Restore app settings (${inspection.settingsCount} saved)",
                                checked = restoreSettings,
                                testTag = "restore_settings_toggle",
                                onCheckedChange = { restoreSettings = it }
                            )
                        }
                    },
                    testTagPrefix = "restore_preview"
                )
            },
            confirmButton = {}
        )
    }

    // Restore Result Report using OperationReportView
    lastRestoreReport?.let { report ->
        val data = remember(report) { report.toReportDisplayData() }
        AlertDialog(
            onDismissRequest = viewModel::dismissRestoreReportDialog,
            title = { Text("Restore Merge Report") },
            text = {
                OperationReportView(
                    data = data,
                    primaryButtonText = "Done",
                    onPrimaryClick = viewModel::dismissRestoreReportDialog,
                    testTagPrefix = "restore_result"
                )
            },
            confirmButton = {}
        )
    }

    // Operation report dialog (delete results, backup creation, etc.)
    val activeOpReport = inspectedReport ?: lastOperationReport
    activeOpReport?.let { rep ->
        val data = remember(rep) { rep.toReportDisplayData() }
        val dismiss = {
            if (inspectedReport != null) {
                inspectedReport = null
            } else {
                viewModel.clearLastOperationReport()
            }
        }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(rep.type.lowercase().replaceFirstChar { it.uppercase() } + " Report") },
            text = {
                OperationReportView(
                    data = data,
                    primaryButtonText = "Done",
                    onPrimaryClick = dismiss,
                    testTagPrefix = "op_report"
                )
            },
            confirmButton = {}
        )
    }
}
