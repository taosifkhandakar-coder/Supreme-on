package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.remember
import com.example.domain.AppNetworkAnalyticsBundle
import com.example.domain.AppNetworkAnalyticsItem
import com.example.domain.AppNetworkSortBy
import com.example.domain.AppNetworkTransportFilter
import com.example.domain.CellularSignalSnapshot
import com.example.domain.LiveSignalSnapshot
import com.example.domain.TimeAndFormatUtils
import com.example.domain.WifiSignalSnapshot
import com.example.monitoring.PermissionStatusSnapshot
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.theme.OledBackground
import java.util.Locale

@Composable
fun AppNetworkControlsCard(
    sessionStartMs: Long,
    transportFilter: AppNetworkTransportFilter,
    sortBy: AppNetworkSortBy,
    includeSystemApps: Boolean,
    searchQuery: String,
    bundle: AppNetworkAnalyticsBundle,
    loading: Boolean,
    onSelectTransportFilter: (AppNetworkTransportFilter) -> Unit,
    onSelectSortBy: (AppNetworkSortBy) -> Unit,
    onToggleIncludeSystem: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onResetSession: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current

    val availableSorts = remember(transportFilter) {
        when (transportFilter) {
            AppNetworkTransportFilter.ALL -> listOf(
                AppNetworkSortBy.TOTAL,
                AppNetworkSortBy.MOBILE,
                AppNetworkSortBy.WIFI,
                AppNetworkSortBy.DOWNLOAD,
                AppNetworkSortBy.UPLOAD
            )
            AppNetworkTransportFilter.MOBILE -> listOf(
                AppNetworkSortBy.MOBILE,
                AppNetworkSortBy.DOWNLOAD,
                AppNetworkSortBy.UPLOAD
            )
            AppNetworkTransportFilter.WIFI -> listOf(
                AppNetworkSortBy.WIFI,
                AppNetworkSortBy.DOWNLOAD,
                AppNetworkSortBy.UPLOAD
            )
        }
    }

    Column(modifier = modifier.fillMaxWidth().testTag("live_app_net_controls_card"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TelemetryCard(contentPadding = PaddingValues(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Live App Network Analytics", style = MaterialTheme.typography.titleMedium)
                        QualityTag("LIVE SESSION", tc.emerald)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = if (sessionStartMs > 0L) {
                            "Started ${TimeAndFormatUtils.formatClockTime(sessionStartMs)} • Session-only delta (no all-time history)"
                        } else {
                            "Session-only per-UID traffic while live monitoring is active"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onResetSession, modifier = Modifier.testTag("reset_app_net_session_button")) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = "Reset live app network session", tint = tc.amber)
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.testTag("refresh_app_net_button")) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh live app network analytics", tint = tc.cyan)
                    }
                }
            }
            if (loading) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = tc.cyan)
            }
            Spacer(Modifier.height(10.dp))

            // Sub-views: All / Mobile Data / Wi-Fi
            GuruSegmentedBar(
                items = listOf("All", "Mobile Data", "Wi-Fi"),
                selectedIndex = AppNetworkTransportFilter.entries.indexOf(transportFilter).coerceAtLeast(0),
                onSelect = { idx -> onSelectTransportFilter(AppNetworkTransportFilter.entries[idx]) },
                testTags = listOf("app_net_view_all", "app_net_view_mobile", "app_net_view_wifi"),
                activeColor = when (transportFilter) {
                    AppNetworkTransportFilter.MOBILE -> tc.mobile
                    AppNetworkTransportFilter.WIFI -> tc.wifi
                    AppNetworkTransportFilter.ALL -> tc.networkTotal
                }
            )

            Spacer(Modifier.height(8.dp))

            // Sort options
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                availableSorts.forEach { sort ->
                    FilterChip(
                        selected = sortBy == sort,
                        onClick = { onSelectSortBy(sort) },
                        label = { Text("Sort: ${sort.label}", style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("app_net_sort_${sort.name.lowercase()}")
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                placeholder = { Text("Search apps or packages…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("app_net_search_input")
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Include OS & system services", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = includeSystemApps, onCheckedChange = onToggleIncludeSystem)
            }
        }

        // Live Session Summary KPI Strip adapting to selected transport sub-view
        val primaryTotalLabel = when (transportFilter) {
            AppNetworkTransportFilter.ALL -> "Live Session Data"
            AppNetworkTransportFilter.MOBILE -> "Live Mobile Data"
            AppNetworkTransportFilter.WIFI -> "Live Wi-Fi Data"
        }
        val primaryTotalBytes = when (transportFilter) {
            AppNetworkTransportFilter.ALL -> bundle.totalCombinedBytes
            AppNetworkTransportFilter.MOBILE -> bundle.totalMobileBytes
            AppNetworkTransportFilter.WIFI -> bundle.totalWifiBytes
        }
        val periodDown = when (transportFilter) {
            AppNetworkTransportFilter.ALL -> bundle.totalDownloadBytes
            AppNetworkTransportFilter.MOBILE -> bundle.totalMobileRxBytes
            AppNetworkTransportFilter.WIFI -> bundle.totalWifiRxBytes
        }
        val periodUp = when (transportFilter) {
            AppNetworkTransportFilter.ALL -> bundle.totalUploadBytes
            AppNetworkTransportFilter.MOBILE -> bundle.totalMobileTxBytes
            AppNetworkTransportFilter.WIFI -> bundle.totalWifiTxBytes
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MetricTile(
                label = primaryTotalLabel,
                value = TimeAndFormatUtils.formatBytes(primaryTotalBytes),
                icon = Icons.Filled.DataUsage,
                accent = when (transportFilter) {
                    AppNetworkTransportFilter.MOBILE -> tc.mobile
                    AppNetworkTransportFilter.WIFI -> tc.wifi
                    AppNetworkTransportFilter.ALL -> tc.networkTotal
                },
                badge = "${bundle.items.size} active UID(s)",
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Live Down / Up Split",
                value = "↓ ${TimeAndFormatUtils.formatBytes(periodDown)}",
                icon = Icons.Filled.ArrowDownward,
                accent = tc.download,
                badge = "↑ ${TimeAndFormatUtils.formatBytes(periodUp)}",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun AppNetworkAnalyticsItemCard(
    item: AppNetworkAnalyticsItem,
    rank: Int,
    transportFilter: AppNetworkTransportFilter,
    sortBy: AppNetworkSortBy,
    maxMetricBytes: Long,
    iconDrawable: android.graphics.drawable.Drawable?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val primaryBytes = when (transportFilter) {
        AppNetworkTransportFilter.ALL -> when (sortBy) {
            AppNetworkSortBy.TOTAL -> item.combinedTotalBytes
            AppNetworkSortBy.MOBILE -> item.mobileTotalBytes
            AppNetworkSortBy.WIFI -> item.wifiTotalBytes
            AppNetworkSortBy.DOWNLOAD -> item.downloadTotalBytes
            AppNetworkSortBy.UPLOAD -> item.uploadTotalBytes
        }
        AppNetworkTransportFilter.MOBILE -> when (sortBy) {
            AppNetworkSortBy.DOWNLOAD -> item.mobileRxBytes
            AppNetworkSortBy.UPLOAD -> item.mobileTxBytes
            else -> item.mobileTotalBytes
        }
        AppNetworkTransportFilter.WIFI -> when (sortBy) {
            AppNetworkSortBy.DOWNLOAD -> item.wifiRxBytes
            AppNetworkSortBy.UPLOAD -> item.wifiTxBytes
            else -> item.wifiTotalBytes
        }
    }
    val accent = when (transportFilter) {
        AppNetworkTransportFilter.MOBILE -> tc.mobile
        AppNetworkTransportFilter.WIFI -> tc.wifi
        AppNetworkTransportFilter.ALL -> when (sortBy) {
            AppNetworkSortBy.MOBILE -> tc.mobile
            AppNetworkSortBy.WIFI -> tc.wifi
            AppNetworkSortBy.DOWNLOAD -> tc.download
            AppNetworkSortBy.UPLOAD -> tc.upload
            AppNetworkSortBy.TOTAL -> tc.networkTotal
        }
    }
    val frac = (primaryBytes.toFloat() / maxMetricBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)

    TelemetryCard(
        onClick = onClick,
        contentPadding = PaddingValues(14.dp),
        modifier = modifier.testTag("app_net_item_${item.uid}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AppIconBadge(iconDrawable, item.appName)
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "#$rank ${item.appName}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        QualityTag("${String.format(Locale.US, "%.1f", item.activeMetricSharePct)}%", accent)
                    }
                    Text(
                        text = TimeAndFormatUtils.formatBytes(primaryBytes),
                        style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                        color = accent
                    )
                }
                Spacer(Modifier.height(6.dp))
                BatteryProgressBar(fraction = frac, accent = accent, heightDp = 4)
                Spacer(Modifier.height(6.dp))

                when (transportFilter) {
                    AppNetworkTransportFilter.ALL -> {
                        Text(
                            text = "↓ ${TimeAndFormatUtils.formatBytes(item.downloadTotalBytes)}  •  ↑ ${TimeAndFormatUtils.formatBytes(item.uploadTotalBytes)}",
                            style = MonoValueSmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Wi-Fi ${TimeAndFormatUtils.formatBytes(item.wifiTotalBytes)} (${String.format(Locale.US, "%.1f", item.pctOfDeviceWifi)}%) • Mobile ${TimeAndFormatUtils.formatBytes(item.mobileTotalBytes)} (${String.format(Locale.US, "%.1f", item.pctOfDeviceMobile)}%)",
                            style = MonoValueSmall.copy(fontSize = 10.5.sp),
                            color = tc.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    AppNetworkTransportFilter.MOBILE -> {
                        Text(
                            text = "Mobile ↓ ${TimeAndFormatUtils.formatBytes(item.mobileRxBytes)}  •  ↑ ${TimeAndFormatUtils.formatBytes(item.mobileTxBytes)}  •  ${String.format(Locale.US, "%.1f", item.pctOfDeviceMobile)}% of device mobile",
                            style = MonoValueSmall.copy(fontSize = 11.sp),
                            color = tc.mobile
                        )
                    }
                    AppNetworkTransportFilter.WIFI -> {
                        Text(
                            text = "Wi-Fi ↓ ${TimeAndFormatUtils.formatBytes(item.wifiRxBytes)}  •  ↑ ${TimeAndFormatUtils.formatBytes(item.wifiTxBytes)}  •  ${String.format(Locale.US, "%.1f", item.pctOfDeviceWifi)}% of device Wi-Fi",
                            style = MonoValueSmall.copy(fontSize = 11.sp),
                            color = tc.wifi
                        )
                    }
                }
            }
            Icon(Icons.Filled.ChevronRight, contentDescription = "View app network details", tint = tc.textMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun AppNetworkDetailDialog(
    item: AppNetworkAnalyticsItem,
    sessionStartMs: Long,
    iconDrawable: android.graphics.drawable.Drawable?,
    onOpenFullAppScreen: (String) -> Unit,
    onDismiss: () -> Unit
) {
    BackHandler(onBack = onDismiss)
    val tc = LocalTelemetryColors.current

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .testTag("app_network_detail_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_app_network_detail")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close")
                    }
                    AppIconBadge(iconDrawable, item.appName)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.appName, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = if (item.sharedPackages.size > 1) {
                                "UID ${item.uid} • ${item.sharedPackages.size} shared packages"
                            } else {
                                "${item.primaryPackageName} • UID ${item.uid}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Total, Mobile, Wi-Fi breakdown cards
                GuruHeroCard(accent = tc.networkTotal) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (sessionStartMs > 0L) {
                                "Live Session Data (since ${TimeAndFormatUtils.formatClockTime(sessionStartMs)})"
                            } else {
                                "Live Session Data"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = tc.textMuted
                        )
                        QualityTag("${String.format(Locale.US, "%.1f", item.pctOfDeviceTotal)}% of Live Total", tc.networkTotal)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = TimeAndFormatUtils.formatBytes(item.combinedTotalBytes),
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = tc.networkTotal
                    )
                    Spacer(Modifier.height(8.dp))
                    GuruKvRow("Live Downloaded", "${TimeAndFormatUtils.formatBytes(item.downloadTotalBytes)} (${String.format(Locale.US, "%.1f", item.pctOfDeviceDownload)}%)", valueColor = tc.download)
                    GuruKvRow("Live Uploaded", "${TimeAndFormatUtils.formatBytes(item.uploadTotalBytes)} (${String.format(Locale.US, "%.1f", item.pctOfDeviceUpload)}%)", valueColor = tc.upload)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricTile(
                        label = "Mobile Data",
                        value = TimeAndFormatUtils.formatBytes(item.mobileTotalBytes),
                        icon = Icons.Filled.CellTower,
                        accent = tc.mobile,
                        badge = "${String.format(Locale.US, "%.1f", item.pctOfDeviceMobile)}% of live mobile",
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Wi-Fi Data",
                        value = TimeAndFormatUtils.formatBytes(item.wifiTotalBytes),
                        icon = Icons.Filled.Wifi,
                        accent = tc.wifi,
                        badge = "${String.format(Locale.US, "%.1f", item.pctOfDeviceWifi)}% of live Wi-Fi",
                        modifier = Modifier.weight(1f)
                    )
                }

                TelemetryCard {
                    Text("Live Session Transport Breakdown", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    GuruKvRow("Mobile Downloaded", TimeAndFormatUtils.formatBytes(item.mobileRxBytes), valueColor = tc.mobile)
                    GuruKvRow("Mobile Uploaded", TimeAndFormatUtils.formatBytes(item.mobileTxBytes), valueColor = tc.mobile)
                    HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.4f), modifier = Modifier.padding(vertical = 4.dp))
                    GuruKvRow("Wi-Fi Downloaded", TimeAndFormatUtils.formatBytes(item.wifiRxBytes), valueColor = tc.wifi)
                    GuruKvRow("Wi-Fi Uploaded", TimeAndFormatUtils.formatBytes(item.wifiTxBytes), valueColor = tc.wifi)
                    if (item.sharedPackages.size > 1) {
                        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.4f), modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            text = "Shared UID packages (${item.sharedPackages.size}): ${item.sharedPackages.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                }

                if (!item.primaryPackageName.startsWith("system.uid.")) {
                    OutlinedButton(
                        onClick = { onOpenFullAppScreen(item.primaryPackageName) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("Open Full App Telemetry (Screen, Battery & Usage)", color = tc.cyan)
                    }
                }
            }
        }
    }
}

@Composable
fun NetworkSignalAnalyzerSection(
    signal: LiveSignalSnapshot,
    permissions: PermissionStatusSnapshot,
    onRequestLocationPermission: () -> Unit,
    onRequestPhonePermission: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onRefreshSignal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Active Network Hero
        GuruHeroCard(accent = if (signal.isConnected) tc.emerald else tc.coral) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Active Default Transport", style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
                    Text(
                        text = signal.activeConnectionType,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (signal.isConnected) tc.emerald else tc.coral
                    )
                    if (signal.lastUpdatedEpochMs > 0L) {
                        Text(
                            text = "Updated ${TimeAndFormatUtils.formatClockTime(signal.lastUpdatedEpochMs)}" +
                                if (signal.isMetered) " • Metered" else " • Unmetered",
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                }
                IconButton(onClick = onRefreshSignal, modifier = Modifier.testTag("refresh_signal_button")) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh signal metrics", tint = tc.cyan)
                }
            }
        }

        // Contextual Permission Guides (shown cleanly ONLY when relevant permissions/location services are missing)
        if (!permissions.fineLocationGranted || !permissions.locationServicesEnabled) {
            TelemetryCard(borderColor = tc.amber.copy(alpha = 0.4f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GuruIconCircle(Icons.Filled.LocationOn, tc.amber, size = 32.dp, iconSize = 17.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (!permissions.fineLocationGranted) "Location Permission for Wi-Fi SSID" else "Device Location Services Off",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = if (!permissions.fineLocationGranted) {
                                "Android requires Location permission to reveal the connected Wi-Fi SSID name. RSSI signal strength, frequency, and link speed work without it."
                            } else {
                                "Enable device Location Services so Android can expose the connected Wi-Fi SSID."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (!permissions.fineLocationGranted) {
                        Button(
                            onClick = onRequestLocationPermission,
                            colors = ButtonDefaults.buttonColors(containerColor = tc.amber),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("grant_location_perm_button")
                        ) {
                            Text("Grant Location", color = OledBackground, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = onOpenAppSettings,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Settings")
                        }
                    } else {
                        OutlinedButton(
                            onClick = onOpenLocationSettings,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text("Open Location Settings", color = tc.amber)
                        }
                    }
                }
            }
        }

        if (!permissions.readPhoneStateGranted) {
            TelemetryCard(borderColor = tc.cyan.copy(alpha = 0.4f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GuruIconCircle(Icons.Filled.PhoneAndroid, tc.cyan, size = 32.dp, iconSize = 17.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Phone Permission for Cellular Tech", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Android requires Read Phone State permission to read exact cellular generation (2G/3G/4G/5G NR) and LTE/5G signal parameters.",
                            style = MaterialTheme.typography.bodySmall,
                            color = tc.textMuted
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onRequestPhonePermission,
                        colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("grant_phone_perm_button")
                    ) {
                        Text("Grant Phone", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = onOpenAppSettings,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Settings")
                    }
                }
            }
        }

        // Wi-Fi Signal Card
        WifiSignalDiagnosticsCard(wifi = signal.wifi)

        // Cellular Signal Card
        CellularSignalDiagnosticsCard(cellular = signal.cellular)

        // Clear distinction disclaimer
        TelemetryCard(contentPadding = PaddingValues(12.dp)) {
            Text(
                text = "Signal vs Link Speed vs Throughput: Signal strength (dBm) measures RF radio power; Wi-Fi Link Speed (Mbps) is the local PHY rate between phone and router; real internet speed is measured on the Live tab.",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
        }
    }
}

@Composable
private fun WifiSignalDiagnosticsCard(wifi: WifiSignalSnapshot) {
    val tc = LocalTelemetryColors.current
    val accent = if (wifi.connected) signalQualityColor(wifi.quality) else tc.textMuted
    TelemetryCard(
        modifier = Modifier.testTag("wifi_signal_card"),
        borderColor = if (wifi.connected) accent.copy(alpha = 0.35f) else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GuruIconCircle(Icons.Filled.Wifi, accent, size = 32.dp, iconSize = 17.dp)
                Column {
                    Text("Wi-Fi Signal Strength", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = when {
                            !wifi.connected -> "Not connected to Wi-Fi"
                            wifi.ssid != null -> "SSID: ${wifi.ssid}"
                            else -> wifi.ssidMissingReason ?: "SSID unavailable"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalBarsIndicator(bars = if (wifi.connected) wifi.signalBars else 0, activeColor = accent)
                QualityTag(if (wifi.connected) wifi.quality.label else "Inactive", accent)
            }
        }

        if (wifi.connected) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.4f))
            Spacer(Modifier.height(8.dp))
            GuruKvRow("RSSI", wifi.rssiDbm?.let { "$it dBm" } ?: "N/A", valueColor = accent)
            GuruKvRow(
                "Frequency & Band",
                when {
                    wifi.frequencyMhz != null && wifi.bandLabel != null -> "${wifi.frequencyMhz} MHz (${wifi.bandLabel})"
                    wifi.frequencyMhz != null -> "${wifi.frequencyMhz} MHz"
                    else -> "N/A"
                }
            )
            GuruKvRow("RX Link Speed", wifi.rxLinkSpeedMbps?.let { "$it Mbps" } ?: "N/A", valueColor = tc.wifi)
            GuruKvRow("TX Link Speed", wifi.txLinkSpeedMbps?.let { "$it Mbps" } ?: "N/A", valueColor = tc.wifi)
        }
    }
}

@Composable
private fun CellularSignalDiagnosticsCard(cellular: CellularSignalSnapshot) {
    val tc = LocalTelemetryColors.current
    val accent = if (cellular.connected) signalQualityColor(cellular.quality) else tc.textMuted
    TelemetryCard(
        modifier = Modifier.testTag("cellular_signal_card"),
        borderColor = if (cellular.isActiveDefaultNetwork) accent.copy(alpha = 0.35f) else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GuruIconCircle(Icons.Filled.CellTower, accent, size = 32.dp, iconSize = 17.dp)
                Column {
                    Text("Mobile / Cellular Signal", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = buildString {
                            append(cellular.carrierName ?: "Cellular Radio")
                            append(" • ")
                            append(if (cellular.isActiveDefaultNetwork) "Active Internet" else "Standby")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SignalBarsIndicator(bars = cellular.signalBars, activeColor = accent)
                QualityTag(cellular.quality.label, accent)
            }
        }

        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.4f))
        Spacer(Modifier.height(8.dp))
        GuruKvRow("Radio Technology", cellular.networkTechnology, valueColor = tc.mobile)
        GuruKvRow("Signal Strength", cellular.signalDbm?.let { "$it dBm" } ?: "N/A", valueColor = accent)

        // LTE radio metrics when available (or N/A)
        GuruKvRow("LTE RSRP / RSRQ", "${cellular.rsrpDbm?.let { "$it dBm" } ?: "N/A"}  •  ${cellular.rsrqDb?.let { "$it dB" } ?: "N/A"}")
        GuruKvRow("LTE RSSNR / SINR", cellular.sinrDb?.let { "$it dB" } ?: "N/A")

        // 5G NR metrics when available
        val hasNr = cellular.nrSsRsrpDbm != null || cellular.nrCsiRsrpDbm != null || cellular.networkTechnology.contains("5G")
        if (hasNr) {
            GuruKvRow("5G NR SS-RSRP / RSRQ", "${cellular.nrSsRsrpDbm?.let { "$it dBm" } ?: "N/A"}  •  ${cellular.nrSsRsrqDb?.let { "$it dB" } ?: "N/A"}")
            GuruKvRow("5G NR SS-SINR", cellular.nrSsSinrDb?.let { "$it dB" } ?: "N/A")
            GuruKvRow("5G NR CSI-RSRP / SINR", "${cellular.nrCsiRsrpDbm?.let { "$it dBm" } ?: "N/A"}  •  ${cellular.nrCsiSinrDb?.let { "$it dB" } ?: "N/A"}")
        }

        cellular.detailNote?.let { note ->
            Spacer(Modifier.height(6.dp))
            Text(note, style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
        }
    }
}

@Composable
fun SignalBarsIndicator(
    bars: Int,
    activeColor: Color,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val clamped = bars.coerceIn(0, 4)
    Canvas(modifier = modifier.size(width = 24.dp, height = 18.dp)) {
        val barCount = 4
        val gap = 2.dp.toPx()
        val barW = (size.width - gap * (barCount - 1)) / barCount
        for (i in 0 until barCount) {
            val frac = (i + 1) / 4f
            val h = size.height * (0.3f + 0.7f * frac)
            val x = i * (barW + gap)
            val y = size.height - h
            drawRoundRect(
                color = if (i < clamped) activeColor else tc.cardBorder.copy(alpha = 0.5f),
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            )
        }
    }
}
