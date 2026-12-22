package com.example.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.LocalTelemetryColors

enum class SettingsPage(
    val title: String,
    val keywords: String
) {
    HUB("Settings", ""),
    PERMISSIONS("Permissions & Setup", "permissions usage access wizard oem battery optimization background reliability"),
    APPEARANCE("Appearance & Refresh", "theme oled graphite light dark color ui refresh auto"),
    MONITORING("Monitoring Engines", "foreground screen time battery network usb sampling interval low power capacity"),
    SCREEN_TIME_RECOVERY("Screen Time, Recovery & Estimates", "complete full mode recover past history pre-install diagnostics estimation recalculate"),
    FLOATING_OVERLAYS("Floating Overlays", "floating timer info window overlay network bubble"),
    NETWORK_LIMITS("Network & Data Limits", "wifi mobile data allowance billing cycle warning alert unit speed"),
    RANKINGS_ALERTS("Rankings & Alerts", "resource ranking weights profile threshold alert temp discharge screen time interruption"),
    BACKUP_STORAGE("Backup, Export & Storage", "storage database cleanup aggregation csv export zip backup restore history"),
    DELETE_RESET("Delete & Reset", "delete erase clear reset danger history measured recovered estimated"),
    LOG_ABOUT("Activity Log & About", "activity log events recovery about version privacy offline");

    companion object {
        fun fromDeepLinkKey(key: String?): SettingsPage? = when (key?.uppercase()) {
            "PERMISSIONS", "PERMISSIONS_SETUP" -> PERMISSIONS
            "APPEARANCE" -> APPEARANCE
            "MONITORING", "MONITORING_ENGINES" -> MONITORING
            "SCREEN_TIME_RECOVERY", "RECOVERY" -> SCREEN_TIME_RECOVERY
            "FLOATING_OVERLAYS", "OVERLAYS" -> FLOATING_OVERLAYS
            "NETWORK_LIMITS", "NETWORK" -> NETWORK_LIMITS
            "RANKINGS_ALERTS", "ALERTS", "RANKINGS" -> RANKINGS_ALERTS
            "BACKUP_STORAGE", "STORAGE", "BACKUP" -> BACKUP_STORAGE
            "DELETE_RESET", "DELETE" -> DELETE_RESET
            "LOG_ABOUT", "ABOUT", "LOG" -> LOG_ABOUT
            else -> null
        }
    }
}

data class SettingsCategoryEntry(
    val page: SettingsPage,
    val icon: ImageVector,
    val accent: Color,
    val liveStatus: String
)

@Composable
fun SettingsHubScreen(
    entries: List<SettingsCategoryEntry>,
    listState: LazyListState,
    contentPadding: PaddingValues,
    onOpenPage: (SettingsPage) -> Unit
) {
    val tc = LocalTelemetryColors.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val filtered = if (searchQuery.isBlank()) {
        entries
    } else {
        val q = searchQuery.trim().lowercase()
        entries.filter { e ->
            e.page.title.lowercase().contains(q) ||
                e.page.keywords.lowercase().contains(q) ||
                e.liveStatus.lowercase().contains(q)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("settings_screen_list"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "settings_hub_header") {
            SectionHeader(
                title = "Settings & Data Control",
                subtitle = "100% offline • Independent monitoring, recovery & privacy",
                isScreenHeader = true
            )
        }

        item(key = "settings_hub_search") {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search settings…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search settings") },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("settings_search_field")
            )
        }

        if (filtered.isEmpty()) {
            item(key = "settings_hub_empty") {
                TelemetryCard {
                    Text(
                        text = "No settings categories match \"$searchQuery\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
        } else {
            items(filtered, key = { it.page.name }) { entry ->
                TelemetryCard(
                    borderColor = if (entry.page == SettingsPage.DELETE_RESET) tc.coral.copy(alpha = 0.35f) else tc.cardBorder.copy(alpha = 0.55f),
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier
                        .clickable { onOpenPage(entry.page) }
                        .testTag("settings_cat_${entry.page.name.lowercase()}")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GuruIconCircle(entry.icon, entry.accent, size = 38.dp, iconSize = 19.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.page.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (entry.page == SettingsPage.DELETE_RESET) tc.coral else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = entry.liveStatus,
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Open ${entry.page.title}",
                            tint = tc.textMuted,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun buildSettingsCategoryEntries(
    permissionsStatus: String,
    themeStatus: String,
    monitoringStatus: String,
    recoveryStatus: String,
    overlaysStatus: String,
    networkStatus: String,
    rankingsAlertsStatus: String,
    storageStatus: String,
    deleteStatus: String,
    logStatus: String
): List<SettingsCategoryEntry> {
    val tc = LocalTelemetryColors.current
    return listOf(
        SettingsCategoryEntry(SettingsPage.PERMISSIONS, Icons.Filled.Security, tc.cyan, permissionsStatus),
        SettingsCategoryEntry(SettingsPage.APPEARANCE, Icons.Filled.Palette, tc.cyan, themeStatus),
        SettingsCategoryEntry(SettingsPage.MONITORING, Icons.Filled.Tune, tc.emerald, monitoringStatus),
        SettingsCategoryEntry(SettingsPage.SCREEN_TIME_RECOVERY, Icons.Filled.History, tc.amber, recoveryStatus),
        SettingsCategoryEntry(SettingsPage.FLOATING_OVERLAYS, Icons.Filled.Layers, tc.cyan, overlaysStatus),
        SettingsCategoryEntry(SettingsPage.NETWORK_LIMITS, Icons.Filled.Wifi, tc.emerald, networkStatus),
        SettingsCategoryEntry(SettingsPage.RANKINGS_ALERTS, Icons.Filled.NotificationsActive, tc.amber, rankingsAlertsStatus),
        SettingsCategoryEntry(SettingsPage.BACKUP_STORAGE, Icons.Filled.Storage, tc.cyan, storageStatus),
        SettingsCategoryEntry(SettingsPage.DELETE_RESET, Icons.Filled.DeleteForever, tc.coral, deleteStatus),
        SettingsCategoryEntry(SettingsPage.LOG_ABOUT, Icons.Filled.Info, tc.textMuted, logStatus)
    )
}
