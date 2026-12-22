package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ElectricBolt
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.OperationReportEntity
import com.example.data.db.OperationReportStatuses
import com.example.domain.BackupInspectionResult
import com.example.domain.RestoreCategorySummary
import com.example.domain.RestoreMergeReport
import com.example.domain.TimeAndFormatUtils
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import org.json.JSONObject

data class OperationReportCategoryRow(
    val category: String,
    val found: Int,
    val imported: Int,
    val preserved: Int,
    val skipped: Int,
    val conflicts: Int,
    val failed: Int,
    val splitSlices: Int = 0
)

data class OperationReportDisplayData(
    val title: String,
    val summary: String,
    val status: String, // SUCCESS, WARNING, FAILED
    val durationMs: Long = 0L,
    val statNew: Int? = null,
    val statPreserved: Int? = null,
    val statSkipped: Int? = null,
    val statProblems: Int? = null,
    val categories: List<OperationReportCategoryRow> = emptyList(),
    val coverageLine: String? = null,
    val coverageDetails: List<String> = emptyList(),
    val detailPairs: List<Pair<String, String>> = emptyList(),
    val checksumVerified: Boolean = false,
    val followUpActions: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
    val technicalDetails: List<String> = emptyList()
) {
    fun toPlainText(): String = buildString {
        appendLine("Supreme ON — $title")
        appendLine("Status: $status" + if (durationMs > 0L) " (${durationMs}ms)" else "")
        appendLine(summary)
        if (statNew != null || statPreserved != null || statSkipped != null || statProblems != null) {
            appendLine()
            appendLine("Totals: New=${statNew ?: 0}, Preserved=${statPreserved ?: 0}, Skipped=${statSkipped ?: 0}, Problems=${statProblems ?: 0}")
        }
        if (categories.isNotEmpty()) {
            appendLine()
            appendLine("Categories:")
            categories.forEach { c ->
                appendLine("- ${c.category}: found=${c.found}, new=${c.imported}, preserved=${c.preserved}, skipped=${c.skipped}, conflicts=${c.conflicts}, failed=${c.failed}")
            }
        }
        if (!coverageLine.isNullOrBlank()) {
            appendLine()
            appendLine("Coverage: $coverageLine")
            coverageDetails.forEach { appendLine("  • $it") }
        }
        if (detailPairs.isNotEmpty()) {
            appendLine()
            appendLine("Details:")
            detailPairs.forEach { (k, v) -> appendLine("- $k: $v") }
        }
        if (followUpActions.isNotEmpty()) {
            appendLine()
            appendLine("Follow-up:")
            followUpActions.forEach { appendLine("- $it") }
        }
        if (warnings.isNotEmpty()) {
            appendLine()
            appendLine("Warnings / Notes:")
            warnings.forEach { appendLine("- $it") }
        }
    }.trim()
}

fun BackupInspectionResult.toReportDisplayData(): OperationReportDisplayData {
    val p = preview
    val status = when {
        !valid -> OperationReportStatuses.FAILED
        p != null && (p.conflictingRecordsDetected > 0 || p.invalidOrUnsupportedRecords > 0) -> OperationReportStatuses.WARNING
        else -> OperationReportStatuses.SUCCESS
    }
    val cats = p?.categories.orEmpty()
        .filter { it.foundInBackup > 0 || it.toImport > 0 || it.conflictsDetected > 0 }
        .map { it.toReportRow() }
    val details = buildList {
        add("Created" to TimeAndFormatUtils.formatDateTime(createdAtEpochMs))
        add("App version" to appVersion.ifBlank { "—" })
        add("Schema version" to "v$schemaVersion (backup format v$backupFormatVersion)")
        add("Archive DB size" to TimeAndFormatUtils.formatBytes(dbSizeBytes))
        add("Settings in backup" to if (hasSettings) "$settingsCount saved preferences" else "Not included (legacy)")
    }
    val warnings = buildList {
        if (p != null && p.conflictingRecordsDetected > 0) {
            add("${p.conflictingRecordsDetected} interval(s) overlap existing measured data; existing measurements will be preserved.")
        }
        if (p != null && p.invalidOrUnsupportedRecords > 0) {
            add("${p.invalidOrUnsupportedRecords} unsupported or malformed record(s) will be safely skipped.")
        }
        if (p != null && p.finalizedOpenSessions > 0) {
            add("${p.finalizedOpenSessions} unclosed session(s) will be finalized cleanly during merge.")
        }
    }
    return OperationReportDisplayData(
        title = if (valid) "Restore Preview" else "Invalid Backup Archive",
        summary = summaryMessage,
        status = status,
        statNew = p?.newRecordsToImport,
        statPreserved = p?.existingRecordsToPreserve,
        statSkipped = p?.duplicateRecordsToSkip,
        statProblems = p?.let { it.conflictingRecordsDetected + it.invalidOrUnsupportedRecords },
        categories = cats,
        detailPairs = details,
        checksumVerified = valid,
        warnings = warnings
    )
}

fun RestoreMergeReport.toReportDisplayData(): OperationReportDisplayData {
    val problems = unresolvedConflicts + failedRecords + invalidOrUnsupported
    val status = when {
        failedRecords > 0 && successfullyImported == 0 -> OperationReportStatuses.FAILED
        problems > 0 -> OperationReportStatuses.WARNING
        else -> OperationReportStatuses.SUCCESS
    }
    val allDates = (datesWithNewHourlyData + datesWithNewBatteryOrUsb).sorted()
    val coverageLine = if (allDates.isNotEmpty()) {
        "${allDates.first()} → ${allDates.last()} (${allDates.size} day${if (allDates.size == 1) "" else "s"})"
    } else null
    val coverageDetails = buildList {
        if (datesWithNewHourlyData.isNotEmpty()) {
            add("New hourly usage/screen data: ${datesWithNewHourlyData.size} day(s)")
        }
        if (datesWithNewBatteryOrUsb.isNotEmpty()) {
            add("New battery or USB records: ${datesWithNewBatteryOrUsb.size} day(s)")
        }
    }
    val followUps = buildList {
        if (hasUnaggregatedRaw) add("Hourly/daily aggregation queued for imported raw sessions")
        if (finalizedOpenSessions > 0) add("Safely closed $finalizedOpenSessions open session(s)")
        add("Estimates recalculation triggered for Full mode")
        if (settingsRestored) add("Restored $restoredSettingsCount saved preference(s)")
    }
    val warnings = buildList {
        if (unresolvedConflicts > 0) add("$unresolvedConflicts conflicting record(s) kept existing measured data.")
        if (failedRecords > 0) add("$failedRecords record(s) failed to merge and were skipped.")
        if (invalidOrUnsupported > 0) add("$invalidOrUnsupported unsupported record(s) were ignored.")
    }
    return OperationReportDisplayData(
        title = when (status) {
            OperationReportStatuses.FAILED -> "Restore failed"
            OperationReportStatuses.WARNING -> "Completed with warnings"
            else -> "Restore completed"
        },
        summary = summaryMessage,
        status = status,
        statNew = successfullyImported,
        statPreserved = preservedExisting,
        statSkipped = skippedDuplicates,
        statProblems = problems,
        categories = categories.filter { it.foundInBackup > 0 || it.toImport > 0 }.map { it.toReportRow() },
        coverageLine = coverageLine,
        coverageDetails = coverageDetails,
        followUpActions = followUps,
        warnings = warnings
    )
}

fun OperationReportEntity.toReportDisplayData(): OperationReportDisplayData {
    val json = runCatching { JSONObject(summaryJson) }.getOrNull()
    val summary = json?.optString("note").takeUnless { it.isNullOrBlank() }
        ?: json?.optString("summaryMessage").takeUnless { it.isNullOrBlank() }
        ?: "$type report recorded at ${TimeAndFormatUtils.formatDateTime(createdAtMs)}."
    val detailPairs = buildList {
        add("Type" to type)
        add("Timestamp" to TimeAndFormatUtils.formatDateTime(createdAtMs))
        if (json != null) {
            if (json.has("dbSizeBytes")) {
                add("Backup size" to TimeAndFormatUtils.formatBytes(json.optLong("dbSizeBytes", 0L)))
            }
            if (json.has("bytesWritten")) {
                add("Archive size" to TimeAndFormatUtils.formatBytes(json.optLong("bytesWritten", 0L)))
            }
            if (json.has("sha256") && json.optString("sha256").isNotBlank()) {
                add("SHA-256" to json.optString("sha256").take(16) + "…")
            }
            if (json.has("dbSha256") && json.optString("dbSha256").isNotBlank()) {
                add("SHA-256" to json.optString("dbSha256").take(16) + "…")
            }
            if (json.has("categoryLabel")) add("Target" to json.optString("categoryLabel"))
            if (json.has("startDate") && json.has("endDate")) {
                add("Date range" to "${json.optString("startDate")} → ${json.optString("endDate")}")
            }
            if (json.has("deletedRows")) add("Rows removed" to json.optInt("deletedRows").toString())
            if (json.has("rowsWritten")) add("Rows written" to json.optInt("rowsWritten").toString())
            if (json.has("appsProfiled")) add("Apps profiled" to json.optInt("appsProfiled").toString())
            if (json.has("restoredSettingsCount") && json.optInt("restoredSettingsCount") > 0) {
                add("Settings restored" to json.optInt("restoredSettingsCount").toString())
            }
            if (json.has("totalRecords")) add("Total rows" to json.optInt("totalRecords").toString())
        }
    }
    val statNew = json?.let {
        when {
            it.has("successfullyImported") -> it.optInt("successfullyImported")
            it.has("rowsWritten") -> it.optInt("rowsWritten")
            it.has("totalRecords") -> it.optInt("totalRecords")
            it.has("deletedRows") -> it.optInt("deletedRows")
            else -> null
        }
    }
    val statPreserved = json?.takeIf { it.has("preservedExisting") }?.optInt("preservedExisting")
    val statSkipped = json?.takeIf { it.has("skippedDuplicates") }?.optInt("skippedDuplicates")
    val statProblems = json?.let {
        val p = it.optInt("unresolvedConflicts", 0) + it.optInt("failedRecords", 0) + it.optInt("invalidOrUnsupported", 0)
        if (it.has("unresolvedConflicts") || it.has("failedRecords") || it.has("invalidOrUnsupported")) p else null
    }
    val hasChecksum = json?.let {
        it.optString("sha256").isNotBlank() || it.optString("dbSha256").isNotBlank()
    } ?: false
    val rawTech = json?.let { listOf(it.toString(2)) }.orEmpty()
    val warnings = buildList {
        val err = json?.optString("error").orEmpty()
        if (err.isNotBlank()) add(err)
        if ((statProblems ?: 0) > 0) add("$statProblems conflict(s) or skipped record(s) recorded.")
    }
    return OperationReportDisplayData(
        title = title,
        summary = summary,
        status = status,
        durationMs = durationMs,
        statNew = statNew,
        statPreserved = statPreserved,
        statSkipped = statSkipped,
        statProblems = statProblems,
        detailPairs = detailPairs,
        checksumVerified = hasChecksum,
        warnings = warnings,
        technicalDetails = rawTech
    )
}

private fun RestoreCategorySummary.toReportRow() = OperationReportCategoryRow(
    category = category,
    found = foundInBackup,
    imported = toImport,
    preserved = preservedExisting,
    skipped = duplicatesSkipped,
    conflicts = conflictsDetected,
    failed = invalidOrUnsupported,
    splitSlices = splitSlices
)

@Composable
fun OperationReportView(
    data: OperationReportDisplayData,
    modifier: Modifier = Modifier,
    primaryButtonText: String = "Done",
    onPrimaryClick: () -> Unit,
    secondaryButtonText: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
    extraContent: (@Composable () -> Unit)? = null,
    testTagPrefix: String = "operation_report"
) {
    val tc = LocalTelemetryColors.current
    val context = LocalContext.current
    var warningsExpanded by remember { mutableStateOf(false) }
    var detailsExpanded by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    val (statusColor, statusIcon) = when (data.status) {
        OperationReportStatuses.FAILED -> tc.coral to Icons.Filled.Error
        OperationReportStatuses.WARNING -> tc.amber to Icons.Filled.WarningAmber
        else -> tc.emerald to Icons.Filled.CheckCircle
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .testTag("${testTagPrefix}_view"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Status banner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(statusColor.copy(alpha = 0.14f))
                .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(statusColor.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = statusIcon,
                    contentDescription = data.status,
                    tint = statusColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = data.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = statusColor
                )
                Text(
                    text = data.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (data.durationMs > 0L) {
                    Text(
                        text = "Duration: ${formatDurationShort(data.durationMs)}",
                        style = MonoValueSmall.copy(fontSize = 10.sp),
                        color = tc.textMuted
                    )
                }
            }
        }

        // 2. Totals row (4 compact stat tiles)
        if (data.statNew != null || data.statPreserved != null || data.statSkipped != null || data.statProblems != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ReportStatTile("New", data.statNew ?: 0, tc.emerald, Modifier.weight(1f))
                ReportStatTile("Preserved", data.statPreserved ?: 0, tc.cyan, Modifier.weight(1f))
                ReportStatTile("Skipped", data.statSkipped ?: 0, tc.textMuted, Modifier.weight(1f))
                ReportStatTile(
                    "Problems",
                    data.statProblems ?: 0,
                    if ((data.statProblems ?: 0) > 0) tc.coral else tc.textMuted,
                    Modifier.weight(1f)
                )
            }
        }

        if (extraContent != null) {
            extraContent()
        }

        // 3. Per-category breakdown with stacked bars & expandable rows
        if (data.categories.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tc.cardElevated)
                    .border(0.8.dp, tc.cardBorder.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "By Category",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = tc.textMuted
                )
                data.categories.forEachIndexed { idx, row ->
                    ExpandableCategoryRow(row)
                    if (idx < data.categories.lastIndex) {
                        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.3f))
                    }
                }
            }
        }

        // 4. Coverage
        if (!data.coverageLine.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tc.cardElevated)
                    .border(0.8.dp, tc.cyan.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("Coverage Span", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = tc.cyan)
                Text(data.coverageLine, style = MonoValueSmall, color = MaterialTheme.colorScheme.onSurface)
                data.coverageDetails.forEach { d ->
                    Text("• $d", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                }
            }
        }

        // 5. Details & checksum
        if (data.detailPairs.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tc.cardElevated)
                    .border(0.8.dp, tc.cardBorder.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Details",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = tc.textMuted
                    )
                    if (data.checksumVerified) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Filled.VerifiedUser, contentDescription = "SHA-256 verified", tint = tc.emerald, modifier = Modifier.size(14.dp))
                            Text("SHA-256 verified", style = MaterialTheme.typography.labelSmall, color = tc.emerald)
                        }
                    }
                }
                data.detailPairs.forEach { (k, v) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(k, style = MaterialTheme.typography.bodySmall, color = tc.textMuted, modifier = Modifier.padding(end = 8.dp))
                        Text(
                            text = v,
                            style = MonoValueSmall.copy(fontSize = 10.5.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 6. Automatic follow-up actions
        if (data.followUpActions.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tc.emerald.copy(alpha = 0.08f))
                    .border(0.8.dp, tc.emerald.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text("Automatic Follow-Up", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = tc.emerald)
                data.followUpActions.forEach { action ->
                    Text("✓ $action", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }

        // 7. Collapsible warnings
        if (data.warnings.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(tc.amber.copy(alpha = 0.10f))
                    .border(0.8.dp, tc.amber.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { warningsExpanded = !warningsExpanded }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Warnings & Conflicts (${data.warnings.size})",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = tc.amber
                    )
                    Icon(
                        imageVector = if (warningsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (warningsExpanded) "Collapse warnings" else "Expand warnings",
                        tint = tc.amber
                    )
                }
                AnimatedVisibility(visible = warningsExpanded) {
                    Column(
                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        data.warnings.forEach { w ->
                            Text("• $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }

        // Collapsible raw technical JSON (kept out of primary view)
        if (data.technicalDetails.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(tc.cardElevated.copy(alpha = 0.6f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { detailsExpanded = !detailsExpanded }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Raw Technical Details", style = MaterialTheme.typography.labelSmall, color = tc.textMuted)
                    Icon(
                        imageVector = if (detailsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (detailsExpanded) "Hide technical details" else "Show technical details",
                        tint = tc.textMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                AnimatedVisibility(visible = detailsExpanded) {
                    Text(
                        text = data.technicalDetails.joinToString("\n"),
                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                        color = tc.textMuted,
                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                    )
                }
            }
        }

        // 8. Action buttons: Copy, Share, Secondary, Primary
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Supreme ON Report", data.toPlainText()))
                    copiedFeedback = true
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).testTag("${testTagPrefix}_copy_btn")
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy report", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (copiedFeedback) "Copied" else "Copy", maxLines = 1)
            }
            OutlinedButton(
                onClick = {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Supreme ON — ${data.title}")
                        putExtra(Intent.EXTRA_TEXT, data.toPlainText())
                    }
                    runCatching { context.startActivity(Intent.createChooser(sendIntent, "Share report")) }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).testTag("${testTagPrefix}_share_btn")
            ) {
                Icon(Icons.Filled.Share, contentDescription = "Share report", modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Share", maxLines = 1)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (secondaryButtonText != null && onSecondaryClick != null) {
                TextButton(
                    onClick = onSecondaryClick,
                    modifier = Modifier.weight(1f).testTag("${testTagPrefix}_secondary_btn")
                ) {
                    Text(secondaryButtonText, maxLines = 1)
                }
            }
            Button(
                onClick = onPrimaryClick,
                colors = ButtonDefaults.buttonColors(containerColor = statusColor),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1.4f).testTag("${testTagPrefix}_primary_btn")
            ) {
                Text(
                    text = primaryButtonText,
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ReportStatTile(
    label: String,
    value: Int,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.10f))
            .border(0.8.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .padding(vertical = 7.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value.toString(),
            style = MonoValueSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = accent,
            maxLines = 1
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = tc.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ExpandableCategoryRow(row: OperationReportCategoryRow) {
    val tc = LocalTelemetryColors.current
    var expanded by remember { mutableStateOf(false) }
    val total = (row.imported + row.preserved + row.skipped + row.conflicts + row.failed).coerceAtLeast(1)
    val icon = categoryIcon(row.category)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(icon, contentDescription = null, tint = tc.cyan, modifier = Modifier.size(16.dp))
            Text(
                text = row.category,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "+${row.imported} / ${row.found}",
                style = MonoValueSmall.copy(fontSize = 10.sp),
                color = if (row.imported > 0) tc.emerald else tc.textMuted
            )
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = tc.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        // Thin proportional stacked bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(tc.cardBorder.copy(alpha = 0.25f))
        ) {
            if (row.imported > 0) {
                Box(Modifier.weight(row.imported.toFloat() / total).fillMaxHeight().background(tc.emerald))
            }
            if (row.preserved > 0) {
                Box(Modifier.weight(row.preserved.toFloat() / total).fillMaxHeight().background(tc.cyan))
            }
            if (row.skipped > 0) {
                Box(Modifier.weight(row.skipped.toFloat() / total).fillMaxHeight().background(tc.textMuted.copy(alpha = 0.55f)))
            }
            if (row.conflicts > 0) {
                Box(Modifier.weight(row.conflicts.toFloat() / total).fillMaxHeight().background(tc.amber))
            }
            if (row.failed > 0) {
                Box(Modifier.weight(row.failed.toFloat() / total).fillMaxHeight().background(tc.coral))
            }
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.padding(top = 6.dp, start = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text("New: ${row.imported}" + (if (row.splitSlices > 0) " (${row.splitSlices} split)" else ""), style = MaterialTheme.typography.labelSmall, color = tc.emerald)
                Text("Preserved existing: ${row.preserved} • Skipped dup: ${row.skipped}", style = MaterialTheme.typography.labelSmall, color = tc.textMuted)
                if (row.conflicts > 0 || row.failed > 0) {
                    Text("Conflicts: ${row.conflicts} • Failed: ${row.failed}", style = MaterialTheme.typography.labelSmall, color = tc.amber)
                }
            }
        }
    }
}

private fun categoryIcon(name: String): ImageVector {
    val l = name.lowercase()
    return when {
        l.contains("app") -> Icons.Filled.Apps
        l.contains("recovered") -> Icons.Filled.History
        l.contains("screen") -> Icons.Filled.Schedule
        l.contains("true battery") || l.contains("charging") || l.contains("power") -> Icons.Filled.ElectricBolt
        l.contains("battery") -> Icons.Filled.BatteryStd
        l.contains("net") || l.contains("wifi") -> Icons.Filled.Wifi
        l.contains("usb") -> Icons.Filled.Usb
        l.contains("setting") -> Icons.Filled.Settings
        else -> Icons.Filled.History
    }
}

private fun formatDurationShort(ms: Long): String {
    if (ms < 1_000L) return "${ms}ms"
    val sec = ms / 1000.0
    return String.format(java.util.Locale.US, "%.1fs", sec)
}
