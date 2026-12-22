package com.example.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.db.OperationReportEntity
import com.example.data.db.OperationReportStatuses
import com.example.data.prefs.SupremeSettings
import com.example.domain.StorageStatsSnapshot
import com.example.domain.TimeAndFormatUtils
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.GuruKvRow
import com.example.ui.components.QualityTag
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall

@Composable
fun BackupStorageCategoryPage(
    storage: StorageStatsSnapshot?,
    settings: SupremeSettings,
    backupReports: List<OperationReportEntity>,
    onRunAggregation: () -> Unit,
    onExportDailyCsv: () -> Unit,
    onExportUsbCsv: () -> Unit,
    onCreateZipBackup: () -> Unit,
    onRestoreZip: () -> Unit,
    onOpenReport: (OperationReportEntity) -> Unit
) {
    val tc = LocalTelemetryColors.current
    val effectiveLastBackupMs = listOfNotNull(
        storage?.lastBackupEpochMs?.takeIf { it > 0L },
        settings.lastBackupEpochMs.takeIf { it > 0L },
        backupReports.firstOrNull()?.createdAtMs?.takeIf { it > 0L }
    ).maxOrNull() ?: 0L

    SectionHeader(title = "Backup & Storage", subtitle = "Database stats, CSV exports & SHA-256 ZIP backups")

    TelemetryCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GuruIconCircle(Icons.Filled.Storage, tc.cyan, size = 32.dp, iconSize = 17.dp)
            Text("Storage & Data Management", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
        storage?.let { st ->
            GuruKvRow("SQLite Database Size", TimeAndFormatUtils.formatBytes(st.dbSizeBytes))
            GuruKvRow("Temporary Raw Rows (>24h)", "${st.rawForegroundCount + st.rawScreenCount} sess • ${st.rawBatterySampleCount} samples")
            GuruKvRow("Permanent Aggregates", "${st.hourlyAppAggregateCount} hr-app • ${st.hourlyDeviceAggregateCount} hr-dev • ${st.dailyAggregateCount} days")
            GuruKvRow("Derived Estimates (rebuildable)", "${st.estimatedHourlyAppCount} app • ${st.estimatedHourlyDeviceCount} dev • ${st.estimatedDailyCount} days")
            GuruKvRow("True Battery Rows", "${st.trueBatteryHourlyCount} measured • ${st.estimatedTrueBatteryCount} est.")
            GuruKvRow("App Profiles & Reports", "${st.appProfileCount} profiles • ${st.operationReportCount} reports")
            GuruKvRow("Permanent Battery Sessions", "${st.batterySessionCount} sessions")
            GuruKvRow("Last Aggregation", if (st.lastAggregationEpochMs > 0) TimeAndFormatUtils.formatDateTime(st.lastAggregationEpochMs) else "Pending")
            GuruKvRow("Last 24h Cleanup", if (st.lastCleanupEpochMs > 0) "${TimeAndFormatUtils.formatDateTime(st.lastCleanupEpochMs)} (${st.lastCleanupDeletedRows})" else "Never")
        }
        GuruKvRow(
            "Last ZIP Backup",
            if (effectiveLastBackupMs > 0L) TimeAndFormatUtils.formatDateTime(effectiveLastBackupMs) else "Never"
        )

        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onRunAggregation,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("run_aggregation_cleanup_button")
        ) {
            Icon(Icons.Filled.CleaningServices, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Run Hourly/Daily Aggregation & 24h Cleanup")
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onExportDailyCsv,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).testTag("export_daily_csv_button")
            ) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Daily CSV")
            }
            OutlinedButton(
                onClick = onExportUsbCsv,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("USB CSV")
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = onCreateZipBackup,
                colors = ButtonDefaults.buttonColors(containerColor = tc.emerald),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).testTag("create_zip_backup_button")
            ) {
                Icon(Icons.Filled.Backup, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondary)
                Spacer(Modifier.width(4.dp))
                Text("ZIP Backup", color = MaterialTheme.colorScheme.onSecondary, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onRestoreZip,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).testTag("restore_zip_backup_button")
            ) {
                Icon(Icons.Filled.Restore, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Restore ZIP")
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Daily CSV exports measured, recovered, estimated, and full columns separately. ZIP backups preserve measured & recovered tables; estimates are rebuilt automatically after restore.",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
    }

    // Backup history list (newest first) from operation_reports
    TelemetryCard(modifier = Modifier.testTag("settings_backup_history_card")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GuruIconCircle(Icons.Filled.History, tc.emerald, size = 28.dp, iconSize = 15.dp)
            Text("Backup History", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        if (backupReports.isEmpty()) {
            Text(
                text = "No ZIP backups recorded yet. Tap ZIP Backup above to create a verified archive.",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
        } else {
            backupReports.forEachIndexed { idx, rep ->
                val accent = when (rep.status) {
                    OperationReportStatuses.FAILED -> tc.coral
                    OperationReportStatuses.WARNING -> tc.amber
                    else -> tc.emerald
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenReport(rep) }
                        .padding(vertical = 8.dp)
                        .testTag("backup_history_item_$idx"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = rep.title,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = TimeAndFormatUtils.formatDateTime(rep.createdAtMs),
                            style = MonoValueSmall,
                            color = tc.textMuted
                        )
                    }
                    QualityTag(rep.status, accent)
                }
                if (idx < backupReports.lastIndex) {
                    HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.35f))
                }
            }
        }
    }
}
