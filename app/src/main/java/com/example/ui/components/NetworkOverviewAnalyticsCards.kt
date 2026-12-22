package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.db.DailyAggregateEntity
import com.example.domain.MonitoringSessionOverview
import com.example.domain.TimeAndFormatUtils
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure calculation summary of period network analytics derived strictly from OS-reported aggregates.
 */
data class NetworkPeriodInsights(
    val dayCount: Int,
    val activeTrafficDays: Int,
    val dailyAverageBytes: Long?,
    val peakDayDate: String?,
    val peakDayBytes: Long?,
    val downloadSharePct: Int?,
    val uploadSharePct: Int?,
    val priorDeltaPct: Int?,
    val sessionCountInRange: Int,
    val totalSessionDurationMs: Long,
    val longestSessionDurationMs: Long,
    val totalTransportTransitions: Int
)

fun computeNetworkPeriodInsights(
    dailyRows: List<DailyAggregateEntity>,
    last30Rows: List<DailyAggregateEntity>,
    rangeStartDate: String,
    rangeEndDate: String,
    rangeCombinedBytes: Long?,
    rangeRxBytes: Long?,
    rangeTxBytes: Long?,
    sessionsInRange: List<MonitoringSessionOverview>
): NetworkPeriodInsights {
    val byDayTotal = dailyRows.mapNotNull { row ->
        val hasAny = row.wifiRxBytes != null || row.wifiTxBytes != null ||
            row.mobileRxBytes != null || row.mobileTxBytes != null
        if (!hasAny) null else {
            val tot = (row.wifiRxBytes ?: 0L) + (row.wifiTxBytes ?: 0L) +
                (row.mobileRxBytes ?: 0L) + (row.mobileTxBytes ?: 0L)
            row.localDate to tot
        }
    }
    val daySpan = try {
        val sMs = TimeAndFormatUtils.parseLocalDateStartMs(rangeStartDate)
        val eMs = TimeAndFormatUtils.parseLocalDateStartMs(rangeEndDate)
        (((eMs - sMs) / 86_400_000L).toInt() + 1).coerceAtLeast(1)
    } catch (_: Exception) {
        dailyRows.size.coerceAtLeast(1)
    }
    val activeDays = byDayTotal.count { it.second > 0L }
    val peak = byDayTotal.maxByOrNull { it.second }?.takeIf { it.second > 0L }
    val dailyAvg = rangeCombinedBytes?.let { it / daySpan.toLong() }

    val totalVol = ((rangeRxBytes ?: 0L) + (rangeTxBytes ?: 0L))
    val dlPct = if (totalVol > 0L && rangeRxBytes != null) ((rangeRxBytes * 100.0) / totalVol).roundToInt() else null
    val ulPct = if (dlPct != null) (100 - dlPct).coerceIn(0, 100) else null

    val priorDeltaPct = try {
        if (rangeCombinedBytes != null && daySpan in 1..15) {
            val startMs = TimeAndFormatUtils.parseLocalDateStartMs(rangeStartDate)
            val prevEndDate = TimeAndFormatUtils.formatLocalDate(startMs - 86_400_000L)
            val prevStartDate = TimeAndFormatUtils.formatLocalDate(startMs - daySpan.toLong() * 86_400_000L)
            val prevRows = last30Rows.filter { it.localDate in prevStartDate..prevEndDate }
            val hasPrior = prevRows.any {
                it.wifiRxBytes != null || it.wifiTxBytes != null ||
                    it.mobileRxBytes != null || it.mobileTxBytes != null
            }
            if (hasPrior) {
                val prevTotal = prevRows.sumOf {
                    (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) +
                        (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L)
                }
                if (prevTotal > 0L) {
                    (((rangeCombinedBytes - prevTotal) * 100.0) / prevTotal).roundToInt()
                } else null
            } else null
        } else null
    } catch (_: Exception) {
        null
    }

    val totalSessDur = sessionsInRange.sumOf { it.confirmedDurationMs }
    val longestSessDur = sessionsInRange.maxOfOrNull { it.confirmedDurationMs } ?: 0L
    val transitions = sessionsInRange.sumOf { it.discontinuityCount }

    return NetworkPeriodInsights(
        dayCount = daySpan,
        activeTrafficDays = activeDays,
        dailyAverageBytes = dailyAvg,
        peakDayDate = peak?.first,
        peakDayBytes = peak?.second,
        downloadSharePct = dlPct,
        uploadSharePct = ulPct,
        priorDeltaPct = priorDeltaPct,
        sessionCountInRange = sessionsInRange.size,
        totalSessionDurationMs = totalSessDur,
        longestSessionDurationMs = longestSessDur,
        totalTransportTransitions = transitions
    )
}

@Composable
fun NetworkOverviewHeroCard(
    combinedBytes: Long?,
    totalRxBytes: Long?,
    totalTxBytes: Long?,
    totalWifiBytes: Long?,
    totalMobileBytes: Long?,
    totalTetheringBytes: Long,
    isConnected: Boolean,
    connectionType: String,
    isMetered: Boolean,
    priorDeltaPct: Int?,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val safeCombined = (combinedBytes ?: 0L).coerceAtLeast(0L)
    val safeRx = (totalRxBytes ?: 0L).coerceAtLeast(0L)
    val safeTx = (totalTxBytes ?: 0L).coerceAtLeast(0L)
    val dirSum = (safeRx + safeTx).coerceAtLeast(1L)
    val dlFraction = if (safeRx + safeTx > 0L) (safeRx.toFloat() / dirSum.toFloat()).coerceIn(0f, 1f) else 0.5f

    // Tethering is a subset of totalWifi/totalMobile (UID_TETHERING), so show exclusive shares cleanly
    val onDeviceBytes = (safeCombined - totalTetheringBytes).coerceAtLeast(0L)
    val wifiShare = if (safeCombined > 0L) ((totalWifiBytes ?: 0L).toFloat() / safeCombined.toFloat()).coerceIn(0f, 1f) else 0f
    val mobShare = if (safeCombined > 0L) ((totalMobileBytes ?: 0L).toFloat() / safeCombined.toFloat()).coerceIn(0f, 1f) else 0f
    val tetherShare = if (safeCombined > 0L) (totalTetheringBytes.toFloat() / safeCombined.toFloat()).coerceIn(0f, 1f) else 0f

    GuruHeroCard(
        accent = tc.networkTotal,
        modifier = modifier.testTag("network_overview_hero_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "TOTAL DATA CONSUMED",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted,
                    letterSpacing = 0.8.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = TimeAndFormatUtils.formatBytes(combinedBytes),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    color = tc.networkTotal
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QualityTag(
                        text = if (isConnected) "$connectionType${if (isMetered) " • Metered" else ""}" else "Offline",
                        accent = if (isConnected) tc.emerald else tc.coral
                    )
                    if (priorDeltaPct != null) {
                        val up = priorDeltaPct >= 0
                        val sign = if (up) "+" else ""
                        QualityTag(
                            text = "$sign$priorDeltaPct% vs prior",
                            accent = if (up) tc.amber else tc.emerald
                        )
                    }
                }
            }
            GuruIconCircle(Icons.Filled.DataUsage, tc.networkTotal, size = 40.dp, iconSize = 20.dp)
        }

        Spacer(Modifier.height(12.dp))

        // Download / Upload split bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Filled.ArrowDownward, contentDescription = "Download", tint = tc.download, modifier = Modifier.size(13.dp))
                Text(
                    text = "${TimeAndFormatUtils.formatBytes(totalRxBytes)} (${if (safeRx + safeTx > 0L) (dlFraction * 100f).roundToInt() else 0}%)",
                    style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = tc.download
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "${TimeAndFormatUtils.formatBytes(totalTxBytes)} (${if (safeRx + safeTx > 0L) (100 - (dlFraction * 100f).roundToInt()) else 0}%)",
                    style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = tc.upload
                )
                Icon(Icons.Filled.ArrowUpward, contentDescription = "Upload", tint = tc.upload, modifier = Modifier.size(13.dp))
            }
        }
        Spacer(Modifier.height(5.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(tc.cardBorder.copy(alpha = 0.25f))
        ) {
            if (safeRx + safeTx > 0L) {
                Box(
                    modifier = Modifier
                        .weight(dlFraction.coerceAtLeast(0.01f))
                        .fillMaxHeight()
                        .background(tc.download)
                )
                if (safeTx > 0L) {
                    Box(
                        modifier = Modifier
                            .weight((1f - dlFraction).coerceAtLeast(0.01f))
                            .fillMaxHeight()
                            .background(tc.upload)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Transport share summary chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CompactShareChip(
                label = "Wi-Fi",
                pct = (wifiShare * 100f).roundToInt(),
                color = tc.wifi,
                modifier = Modifier.weight(1f)
            )
            CompactShareChip(
                label = "Mobile",
                pct = (mobShare * 100f).roundToInt(),
                color = tc.mobile,
                modifier = Modifier.weight(1f)
            )
            CompactShareChip(
                label = "Tether",
                pct = (tetherShare * 100f).roundToInt(),
                color = tc.amber,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "OS-Reported • NetworkStatsManager (never estimated)",
                style = MaterialTheme.typography.labelSmall,
                color = tc.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (totalTetheringBytes > 0L) {
                Text(
                    text = "Apps ${TimeAndFormatUtils.formatBytes(onDeviceBytes)}",
                    style = MonoValueSmall.copy(fontSize = 10.sp),
                    color = tc.textMuted,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun CompactShareChip(
    label: String,
    pct: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(label, style = MaterialTheme.typography.labelSmall, color = tc.textMuted, maxLines = 1)
        }
        Text(
            text = "$pct%",
            style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
            color = color
        )
    }
}

@Composable
fun NetworkTransportAndTetheringCard(
    wifiRx: Long?,
    wifiTx: Long?,
    mobRx: Long?,
    mobTx: Long?,
    tetherWifiRx: Long,
    tetherWifiTx: Long,
    tetherMobRx: Long,
    tetherMobTx: Long,
    combinedTotal: Long?,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val wifiTot = if (wifiRx == null && wifiTx == null) null else (wifiRx ?: 0L) + (wifiTx ?: 0L)
    val mobTot = if (mobRx == null && mobTx == null) null else (mobRx ?: 0L) + (mobTx ?: 0L)
    val tetherRx = tetherWifiRx + tetherMobRx
    val tetherTx = tetherWifiTx + tetherMobTx
    val tetherTot = tetherRx + tetherTx
    val denom = (combinedTotal ?: 0L).coerceAtLeast(1L)

    TelemetryCard(
        modifier = modifier.testTag("network_transport_tethering_card"),
        contentPadding = PaddingValues(14.dp)
    ) {
        Text("Transport & Tethering Breakdown", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "Includes Hotspot & Tethering (OS UID_TETHERING) inside combined totals",
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted
        )
        Spacer(Modifier.height(10.dp))

        TransportBreakdownRow(
            icon = Icons.Filled.Wifi,
            label = "Wi-Fi",
            accent = tc.wifi,
            totalBytes = wifiTot,
            rxBytes = wifiRx,
            txBytes = wifiTx,
            shareFraction = ((wifiTot ?: 0L).toFloat() / denom.toFloat()).coerceIn(0f, 1f),
            detailNote = null
        )
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.2f))
        Spacer(Modifier.height(8.dp))

        TransportBreakdownRow(
            icon = Icons.Filled.CellTower,
            label = "Mobile Data",
            accent = tc.mobile,
            totalBytes = mobTot,
            rxBytes = mobRx,
            txBytes = mobTx,
            shareFraction = ((mobTot ?: 0L).toFloat() / denom.toFloat()).coerceIn(0f, 1f),
            detailNote = null
        )
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.2f))
        Spacer(Modifier.height(8.dp))

        val tetherNote = when {
            tetherTot <= 0L -> "No hotspot / tethering traffic in selected range"
            (tetherWifiRx + tetherWifiTx) > 0L && (tetherMobRx + tetherMobTx) > 0L ->
                "Mobile ${TimeAndFormatUtils.formatBytes(tetherMobRx + tetherMobTx)} • Wi-Fi ${TimeAndFormatUtils.formatBytes(tetherWifiRx + tetherWifiTx)}"
            (tetherMobRx + tetherMobTx) > 0L -> "Via Mobile Data hotspot/tether"
            else -> "Via Wi-Fi tethering"
        }
        TransportBreakdownRow(
            icon = Icons.Filled.Router,
            label = "Hotspot & Tethering",
            accent = tc.amber,
            totalBytes = tetherTot,
            rxBytes = tetherRx,
            txBytes = tetherTx,
            shareFraction = (tetherTot.toFloat() / denom.toFloat()).coerceIn(0f, 1f),
            detailNote = tetherNote
        )
    }
}

@Composable
private fun TransportBreakdownRow(
    icon: ImageVector,
    label: String,
    accent: Color,
    totalBytes: Long?,
    rxBytes: Long?,
    txBytes: Long?,
    shareFraction: Float,
    detailNote: String?
) {
    val tc = LocalTelemetryColors.current
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GuruIconCircle(icon, accent, size = 30.dp, iconSize = 16.dp)
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = TimeAndFormatUtils.formatBytes(totalBytes),
                        style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                        color = accent
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "↓${TimeAndFormatUtils.formatBytes(rxBytes)}  ↑${TimeAndFormatUtils.formatBytes(txBytes)}",
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = tc.textMuted
                    )
                    Text(
                        text = "${(shareFraction * 100f).roundToInt()}%",
                        style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = accent
                    )
                }
            }
        }
        BatteryProgressBar(fraction = shareFraction, accent = accent, heightDp = 5)
        if (!detailNote.isNullOrBlank()) {
            Text(
                text = detailNote,
                style = MaterialTheme.typography.labelSmall,
                color = tc.textMuted
            )
        }
    }
}

@Composable
fun NetworkPeriodInsightsCard(
    insights: NetworkPeriodInsights,
    retentionDays: Int,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(
        modifier = modifier.testTag("network_period_insights_card"),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GuruIconCircle(Icons.Filled.Insights, tc.cyan, size = 32.dp, iconSize = 17.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text("Period Insights & Efficiency", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${insights.dayCount}-day window • 1-min live buckets (${com.example.domain.NetworkSessionLifecycleEngine.shortRetentionLabel(retentionDays)} retention)",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightMiniStat(
                label = "Daily Avg",
                value = TimeAndFormatUtils.formatBytes(insights.dailyAverageBytes),
                sub = "${insights.activeTrafficDays}/${insights.dayCount} active days",
                accent = tc.cyan,
                modifier = Modifier.weight(1f)
            )
            InsightMiniStat(
                label = "Peak Day",
                value = TimeAndFormatUtils.formatBytes(insights.peakDayBytes),
                sub = insights.peakDayDate ?: "No traffic yet",
                accent = tc.networkTotal,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val deltaText = insights.priorDeltaPct?.let { d ->
                val sign = if (d >= 0) "+" else ""
                "$sign$d%"
            } ?: "—"
            val deltaAccent = when {
                insights.priorDeltaPct == null -> tc.textMuted
                insights.priorDeltaPct <= 0 -> tc.emerald
                else -> tc.amber
            }
            InsightMiniStat(
                label = "vs Prior Period",
                value = deltaText,
                sub = "Equal ${insights.dayCount}d window",
                accent = deltaAccent,
                modifier = Modifier.weight(1f)
            )
            InsightMiniStat(
                label = "↓ / ↑ Ratio",
                value = if (insights.downloadSharePct != null) {
                    "${insights.downloadSharePct}% / ${insights.uploadSharePct}%"
                } else "—",
                sub = "Download vs Upload",
                accent = tc.download,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.2f))
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Timeline, contentDescription = null, tint = tc.emerald, modifier = Modifier.size(15.dp))
                Text(
                    text = "Live Sessions: ${insights.sessionCountInRange}",
                    style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Text(
                text = "Monitored ${TimeAndFormatUtils.formatDurationSeconds(insights.totalSessionDurationMs)}",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.emerald
            )
        }
        if (insights.sessionCountInRange > 0) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Longest: ${TimeAndFormatUtils.formatDurationSeconds(insights.longestSessionDurationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
                Text(
                    text = "Transport switches: ${insights.totalTransportTransitions}",
                    style = MaterialTheme.typography.labelSmall,
                    color = tc.textMuted
                )
            }
        }
    }
}

@Composable
private fun InsightMiniStat(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = tc.textMuted, maxLines = 1)
        Text(
            text = value,
            style = MonoValueSmall.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(sub, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = tc.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun NetworkAllowanceProjectionCard(
    monthlyMobileUsed: Long,
    allowanceGb: Double,
    billingCycleStartDay: Int,
    warningPct: Int,
    dailyAlertMb: Int,
    onEditAllowance: () -> Unit,
    modifier: Modifier = Modifier,
    cycle: com.example.domain.MobileDataCycleEngine.BillingCycleWindow =
        com.example.domain.MobileDataCycleEngine.resolveBillingCycleWindow(billingCycleStartDay),
    relativeWarningStatus: String? = null
) {
    val tc = LocalTelemetryColors.current
    val allowanceBytes = (allowanceGb * 1_073_741_824.0).toLong().coerceAtLeast(1L)
    val progress = (monthlyMobileUsed.toFloat() / allowanceBytes.toFloat()).coerceIn(0f, 1f)
    val remaining = (allowanceBytes - monthlyMobileUsed).coerceAtLeast(0L)
    val warnHit = progress * 100f >= warningPct
    val accent = if (warnHit) tc.coral else tc.mobile

    val elapsedDays = cycle.elapsedDays.coerceAtLeast(1)
    val totalDays = cycle.totalCycleDays.coerceAtLeast(1)
    val remainingDays = cycle.remainingDays.coerceAtLeast(0)
    val avgDailyBurn = monthlyMobileUsed / elapsedDays.toLong()
    val projectedCycleEnd = avgDailyBurn * totalDays.toLong()
    val dailyBudgetLeft = if (remainingDays > 0) remaining / remainingDays.toLong() else remaining
    val willExceed = projectedCycleEnd > allowanceBytes

    TelemetryCard(modifier = modifier.testTag("network_allowance_projection_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Mobile Data Allowance & Forecast", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Cycle ${cycle.startDate} → ${cycle.endDate} • $elapsedDays/$totalDays elapsed • Warn at $warningPct% • Daily alert $dailyAlertMb MB",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            IconButton(onClick = onEditAllowance, modifier = Modifier.testTag("edit_data_allowance_button")) {
                Icon(Icons.Filled.Edit, contentDescription = "Configure data allowance", tint = tc.cyan)
            }
        }
        if (!relativeWarningStatus.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            QualityTag(text = relativeWarningStatus, accent = tc.emerald)
        }
        Spacer(Modifier.height(8.dp))
        BatteryProgressBar(fraction = progress, accent = accent, heightDp = 8)
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = "Used: ${TimeAndFormatUtils.formatBytes(monthlyMobileUsed)} (${(progress * 100f).roundToInt()}%)",
                style = MonoValueSmall
            )
            Text(
                text = "Left: ${TimeAndFormatUtils.formatBytes(remaining)} of ${String.format(Locale.US, "%.1f", allowanceGb)} GB",
                style = MonoValueSmall,
                color = tc.cyan
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InsightMiniStat(
                label = "Avg Daily Burn",
                value = "${TimeAndFormatUtils.formatBytes(avgDailyBurn)}/d",
                sub = "Budget ${TimeAndFormatUtils.formatBytes(dailyBudgetLeft)}/d",
                accent = tc.mobile,
                modifier = Modifier.weight(1f)
            )
            InsightMiniStat(
                label = "Projected Cycle End",
                value = TimeAndFormatUtils.formatBytes(projectedCycleEnd),
                sub = if (willExceed) "Above plan ($remainingDays d left)" else "On track ($remainingDays d left)",
                accent = if (willExceed) tc.coral else tc.emerald,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
