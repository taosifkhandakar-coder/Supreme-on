package com.example.ui.components

import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.GroupedIntervalEntry
import com.example.domain.HistorySampleIntervalOption
import com.example.domain.IntervalAppUsageSummary
import com.example.domain.NetworkViewFilter
import com.example.domain.ProjectedSample
import com.example.domain.SampleIntegrityStatus
import com.example.domain.SpeedDisplayUnit
import com.example.domain.SpeedIntervalRecord
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TransportAttribution
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall

data class IntervalPopupTarget(
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val actualDurationMs: Long,
    val transportType: TransportAttribution,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val avgDownloadBytesPerSec: Double,
    val avgUploadBytesPerSec: Double,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val isInitialBucket: Boolean = false,
    val bucketLabel: String? = null,
    val integrityStatus: SampleIntegrityStatus = SampleIntegrityStatus.VALID,
    val isGroup: Boolean = false,
    val groupIntervalCount: Int = 1,
    val sessionId: String? = null
) {
    val combinedBytes: Long get() = downloadedBytes + uploadedBytes
}

fun ProjectedSample.toPopupTarget(sessionId: String?): IntervalPopupTarget = IntervalPopupTarget(
    title = if (isInitialBucket) "Interval #$intervalNumber (${bucketLabel ?: "Initial Bucket"})" else "Interval #$intervalNumber",
    startMs = startMs,
    endMs = endMs,
    actualDurationMs = actualDurationMs,
    transportType = effectiveTransport,
    downloadedBytes = downloadedBytes,
    uploadedBytes = uploadedBytes,
    avgDownloadBytesPerSec = avgDownloadBytesPerSec,
    avgUploadBytesPerSec = avgUploadBytesPerSec,
    wifiRxBytes = source.wifiRxBytes,
    wifiTxBytes = source.wifiTxBytes,
    mobileRxBytes = source.mobileRxBytes,
    mobileTxBytes = source.mobileTxBytes,
    isInitialBucket = isInitialBucket,
    bucketLabel = bucketLabel,
    integrityStatus = integrityStatus,
    isGroup = false,
    groupIntervalCount = 1,
    sessionId = sessionId ?: source.sessionId
)

fun GroupedIntervalEntry.LowTrafficGroup.toPopupTarget(sessionId: String?): IntervalPopupTarget {
    val hasInitial = items.any { it.sample.isInitialBucket }
    val wifiRx = items.mapNotNull { it.sample.source.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
    val wifiTx = items.mapNotNull { it.sample.source.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
    val mobRx = items.mapNotNull { it.sample.source.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
    val mobTx = items.mapNotNull { it.sample.source.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
    return IntervalPopupTarget(
        title = "Smart Group ($intervalCount low-traffic intervals)",
        startMs = startMs,
        endMs = endMs,
        actualDurationMs = totalElapsedMs,
        transportType = transportType,
        downloadedBytes = downloadedBytes,
        uploadedBytes = uploadedBytes,
        avgDownloadBytesPerSec = avgDownloadBytesPerSec,
        avgUploadBytesPerSec = avgUploadBytesPerSec,
        wifiRxBytes = wifiRx,
        wifiTxBytes = wifiTx,
        mobileRxBytes = mobRx,
        mobileTxBytes = mobTx,
        isInitialBucket = hasInitial,
        bucketLabel = if (hasInitial) "Includes Initial Bucket" else null,
        integrityStatus = SampleIntegrityStatus.VALID,
        isGroup = true,
        groupIntervalCount = intervalCount,
        sessionId = sessionId ?: items.firstOrNull()?.sample?.source?.sessionId
    )
}

fun SpeedIntervalRecord.toPopupTarget(sessionId: String?): IntervalPopupTarget = IntervalPopupTarget(
    title = if (isInitialBucket) "Interval #$intervalIndex (${bucketLabel ?: "Initial Bucket"})" else "Interval #$intervalIndex",
    startMs = startMs,
    endMs = endMs,
    actualDurationMs = elapsedDurationMs,
    transportType = transportType,
    downloadedBytes = downloadedBytes,
    uploadedBytes = uploadedBytes,
    avgDownloadBytesPerSec = avgDownloadBytesPerSec,
    avgUploadBytesPerSec = avgUploadBytesPerSec,
    wifiRxBytes = wifiRxBytes,
    wifiTxBytes = wifiTxBytes,
    mobileRxBytes = mobileRxBytes,
    mobileTxBytes = mobileTxBytes,
    isInitialBucket = isInitialBucket,
    bucketLabel = bucketLabel,
    integrityStatus = integrityStatus,
    isGroup = false,
    groupIntervalCount = 1,
    sessionId = sessionId
)

@Composable
fun HistorySampleIntervalSelectorBar(
    selected: HistorySampleIntervalOption,
    onSelect: (HistorySampleIntervalOption) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Filled.Schedule, contentDescription = null, tint = tc.cyan, modifier = Modifier.size(15.dp))
            Text(
                text = "History Sample Interval (Min 1m)",
                style = MaterialTheme.typography.labelMedium,
                color = tc.textMuted
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HistorySampleIntervalOption.entries.forEach { opt ->
                val isSel = selected == opt
                FilterChip(
                    selected = isSel,
                    onClick = { onSelect(opt) },
                    label = { Text(opt.label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = tc.cyan.copy(alpha = 0.22f),
                        selectedLabelColor = tc.cyan
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("history_interval_chip_${opt.seconds}")
                )
            }
        }
    }
}

@Composable
fun SessionAppUsageCard(
    apps: List<IntervalAppUsageSummary>,
    viewFilter: NetworkViewFilter,
    getAppIcon: (String) -> Drawable?,
    onOpenAppDetail: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val filterAccent = when (viewFilter) {
        NetworkViewFilter.WIFI -> tc.wifi
        NetworkViewFilter.MOBILE -> tc.mobile
        NetworkViewFilter.COMBINED -> tc.networkTotal
    }
    var showAll by rememberSaveable { mutableStateOf(false) }
    val visibleApps = remember(apps, showAll) {
        if (showAll) apps else apps.take(8)
    }
    val maxBytes = remember(apps, viewFilter) {
        apps.maxOfOrNull { it.totalBytesForFilter(viewFilter) }?.coerceAtLeast(1L) ?: 1L
    }

    TelemetryCard(modifier = modifier.testTag("session_app_usage_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                GuruIconCircle(Icons.Filled.Apps, tc.cyan, size = 32.dp, iconSize = 17.dp)
                Column {
                    Text("Per-App Session Usage", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${apps.size} app(s) with verified ${viewFilter.label} traffic",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            if (apps.isNotEmpty()) {
                QualityTag("${apps.size} apps", tc.cyan)
            }
        }

        Spacer(Modifier.height(10.dp))
        if (apps.isEmpty()) {
            Text(
                text = "No per-app traffic checkpoints were recorded for this session (ensure Usage Access is granted during monitoring).",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visibleApps.forEachIndexed { idx, app ->
                    val (rx, tx) = app.bytesForFilter(viewFilter)
                    val total = rx + tx
                    val frac = (total.toFloat() / maxBytes.toFloat()).coerceIn(0f, 1f)
                    val canOpen = app.packageName.isNotBlank() && !app.packageName.startsWith("system.uid.")
                    val iconDrawable = remember(app.packageName) {
                        if (canOpen) getAppIcon(app.packageName) else null
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(tc.cardElevated.copy(alpha = 0.65f))
                            .border(0.7.dp, tc.cardBorder.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                            .let { base ->
                                if (canOpen) base.clickable { onOpenAppDetail(app.packageName) } else base
                            }
                            .padding(10.dp)
                            .testTag("session_app_usage_row_${app.uid}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AppIconBadge(drawable = iconDrawable, appName = app.appName, sizeDp = 34)
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${idx + 1}. ${app.appName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 6.dp)
                                    )
                                    Text(
                                        text = TimeAndFormatUtils.formatBytes(total),
                                        style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                                        color = filterAccent
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                BatteryProgressBar(fraction = frac, accent = filterAccent, heightDp = 4)
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "↓ ${TimeAndFormatUtils.formatBytes(rx)}  •  ↑ ${TimeAndFormatUtils.formatBytes(tx)}",
                                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                                        color = tc.textMuted
                                    )
                                    if (viewFilter == NetworkViewFilter.COMBINED && (app.wifiTotalBytes > 0L || app.mobileTotalBytes > 0L)) {
                                        Text(
                                            text = "W ${TimeAndFormatUtils.formatBytes(app.wifiTotalBytes)} / M ${TimeAndFormatUtils.formatBytes(app.mobileTotalBytes)}",
                                            style = MonoValueSmall.copy(fontSize = 10.sp),
                                            color = tc.textMuted
                                        )
                                    }
                                }
                            }
                            if (canOpen) {
                                Icon(
                                    imageVector = Icons.Filled.ChevronRight,
                                    contentDescription = "Open ${app.appName} details",
                                    tint = tc.textMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
            if (apps.size > 8) {
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { showAll = !showAll },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(
                        text = if (showAll) "Show Top 8" else "Show All ${apps.size} Apps",
                        color = tc.cyan
                    )
                }
            }
        }
    }
}

@Composable
fun IntervalSampleDetailDialog(
    target: IntervalPopupTarget,
    viewFilter: NetworkViewFilter,
    unit: SpeedDisplayUnit,
    topApps: List<IntervalAppUsageSummary>,
    loadingApps: Boolean,
    getAppIcon: (String) -> Drawable?,
    onOpenAppDetail: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val filterAccent = when (viewFilter) {
        NetworkViewFilter.WIFI -> tc.wifi
        NetworkViewFilter.MOBILE -> tc.mobile
        NetworkViewFilter.COMBINED -> tc.networkTotal
    }
    val maxAppBytes = remember(topApps, viewFilter, target.combinedBytes) {
        maxOf(
            topApps.maxOfOrNull { it.totalBytesForFilter(viewFilter) } ?: 0L,
            target.combinedBytes
        ).coerceAtLeast(1L)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = target.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TransportBadgeChip(transport = target.transportType)
                    if (target.isInitialBucket) {
                        QualityTag(target.bucketLabel ?: "Initial Bucket", tc.amber)
                    }
                    if (target.integrityStatus != SampleIntegrityStatus.VALID) {
                        QualityTag(target.integrityStatus.label, tc.coral)
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${TimeAndFormatUtils.formatClockTime(target.startMs)} – ${TimeAndFormatUtils.formatClockTime(target.endMs)} • Duration ${TimeAndFormatUtils.formatDurationSeconds(target.actualDurationMs)}",
                    style = MonoValueSmall.copy(fontSize = 11.sp),
                    color = tc.textMuted
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(tc.cardElevated.copy(alpha = 0.72f))
                        .border(0.7.dp, tc.cardBorder.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    GuruKvRow(
                        label = "Combined Total",
                        value = TimeAndFormatUtils.formatBytes(target.combinedBytes),
                        valueColor = tc.networkTotal
                    )
                    GuruKvRow(
                        label = "Download",
                        value = "${TimeAndFormatUtils.formatBytes(target.downloadedBytes)} (${AdvancedNetworkEngine.formatSpeed(target.avgDownloadBytesPerSec, unit)})",
                        valueColor = tc.download
                    )
                    GuruKvRow(
                        label = "Upload",
                        value = "${TimeAndFormatUtils.formatBytes(target.uploadedBytes)} (${AdvancedNetworkEngine.formatSpeed(target.avgUploadBytesPerSec, unit)})",
                        valueColor = tc.upload
                    )
                    if (target.wifiRxBytes != null || target.wifiTxBytes != null) {
                        val wTot = (target.wifiRxBytes ?: 0L) + (target.wifiTxBytes ?: 0L)
                        GuruKvRow(
                            label = "Wi-Fi",
                            value = "${TimeAndFormatUtils.formatBytes(wTot)} (↓${TimeAndFormatUtils.formatBytes(target.wifiRxBytes)} ↑${TimeAndFormatUtils.formatBytes(target.wifiTxBytes)})",
                            valueColor = tc.wifi
                        )
                    }
                    if (target.mobileRxBytes != null || target.mobileTxBytes != null) {
                        val mTot = (target.mobileRxBytes ?: 0L) + (target.mobileTxBytes ?: 0L)
                        GuruKvRow(
                            label = "Mobile Data",
                            value = "${TimeAndFormatUtils.formatBytes(mTot)} (↓${TimeAndFormatUtils.formatBytes(target.mobileRxBytes)} ↑${TimeAndFormatUtils.formatBytes(target.mobileTxBytes)})",
                            valueColor = tc.mobile
                        )
                    }
                }

                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))

                Text(
                    text = "Top 5 Apps in Interval (${viewFilter.label})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )

                when {
                    loadingApps -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = tc.cyan)
                            Text("Loading per-app interval data…", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                        }
                    }
                    topApps.isEmpty() -> {
                        Text(
                            text = "No per-app traffic recorded during this interval window.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                    else -> {
                        topApps.take(5).forEachIndexed { idx, app ->
                            val (rx, tx) = app.bytesForFilter(viewFilter)
                            val appTotal = rx + tx
                            val frac = (appTotal.toFloat() / maxAppBytes.toFloat()).coerceIn(0f, 1f)
                            val canOpen = app.packageName.isNotBlank() && !app.packageName.startsWith("system.uid.")
                            val iconDrawable = remember(app.packageName) {
                                if (canOpen) getAppIcon(app.packageName) else null
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tc.cardElevated.copy(alpha = 0.55f))
                                    .border(0.7.dp, tc.cardBorder.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                                    .let { base ->
                                        if (canOpen) base.clickable { onOpenAppDetail(app.packageName) } else base
                                    }
                                    .padding(8.dp)
                                    .testTag("interval_popup_app_row_$idx")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    AppIconBadge(drawable = iconDrawable, appName = app.appName, sizeDp = 30)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = "#${idx + 1} ${app.appName}",
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                                            )
                                            Text(
                                                text = TimeAndFormatUtils.formatBytes(appTotal),
                                                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
                                                color = filterAccent
                                            )
                                        }
                                        Spacer(Modifier.height(3.dp))
                                        BatteryProgressBar(fraction = frac, accent = filterAccent, heightDp = 3)
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = "↓ ${TimeAndFormatUtils.formatBytes(rx)} • ↑ ${TimeAndFormatUtils.formatBytes(tx)}",
                                            style = MonoValueSmall.copy(fontSize = 10.sp),
                                            color = tc.textMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("interval_popup_close")) {
                Text("Close", color = tc.cyan)
            }
        }
    )
}
