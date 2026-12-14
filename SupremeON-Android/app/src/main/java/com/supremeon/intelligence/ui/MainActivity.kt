package com.supremeon.intelligence.ui

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.supremeon.intelligence.data.db.AppUsageRow
import com.supremeon.intelligence.data.db.BatterySessionRow
import com.supremeon.intelligence.data.db.SupremeOnDatabaseHelper
import com.supremeon.intelligence.data.db.UsbEventRow
import com.supremeon.intelligence.domain.BatteryPhysics
import com.supremeon.intelligence.service.BatteryMonitorService
import com.supremeon.intelligence.service.FloatingTimerOverlayService
import com.supremeon.intelligence.service.NetworkStatsMonitor
import com.supremeon.intelligence.service.NetworkTotals
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("supreme_on_prefs", Context.MODE_PRIVATE)
        if (prefs.getLong("install_epoch_ts", 0L) == 0L) {
            prefs.edit().putLong("install_epoch_ts", System.currentTimeMillis()).apply()
        }
        setContent {
            val oledScheme = darkColorScheme(
                background = Color(0xFF070A0F),
                surface = Color(0xFF0E141E),
                primary = Color(0xFF06B6D4),
                onBackground = Color(0xFFF1F5F9),
                onSurface = Color(0xFFF1F5F9)
            )
            MaterialTheme(colorScheme = oledScheme) {
                SupremeOnScreen()
            }
        }
    }
}

@Composable
fun SupremeOnScreen() {
    val context = LocalContext.current
    val dbHelper = remember { SupremeOnDatabaseHelper(context.applicationContext) }
    val prefs = remember { context.getSharedPreferences("supreme_on_prefs", Context.MODE_PRIVATE) }
    val installTs = remember { prefs.getLong("install_epoch_ts", System.currentTimeMillis()) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var refreshTick by remember { mutableLongStateOf(0L) }
    val destinations = listOf("Home", "Usage", "Battery", "Network", "Devices", "Settings")

    LaunchedEffect(Unit) {
        while (true) {
            refreshTick = System.currentTimeMillis()
            delay(5000L)
        }
    }

    val bm = remember { context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager }
    val pct = remember(refreshTick) { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }
    val uah = remember(refreshTick) { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) }
    val curUa = remember(refreshTick) { bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) }
    val battIntent = remember(refreshTick) { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }
    val voltageV = (battIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 3850) ?: 3850) / 1000.0
    val tempC = (battIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300) / 10.0
    val remMah = if (uah > 0) uah / 1000.0 else null
    val curMa = curUa / 1000.0
    val powerW = BatteryPhysics.computePowerWatts(voltageV, curMa)

    val screenOnMs = remember(refreshTick) { dbHelper.getTodayScreenOnMs(installTs) }
    val appUsage = remember(refreshTick) { dbHelper.getTodayAppUsage(installTs) }
    val sessions = remember(refreshTick) { dbHelper.getRecentBatterySessions(installTs) }
    val usbEvents = remember(refreshTick) { dbHelper.getRecentUsbEvents(installTs) }
    val netTotals = remember(refreshTick) {
        NetworkStatsMonitor.queryTotalsSince(context, installTs, System.currentTimeMillis())
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                destinations.forEachIndexed { idx, label ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Text(label.take(1)) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            Text(
                text = "Supreme ON — ${destinations[selectedTab]}",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(12.dp))

            when (selectedTab) {
                0 -> HomeTab(pct, remMah, curMa, voltageV, powerW, tempC, screenOnMs, netTotals, context)
                1 -> UsageTab(appUsage)
                2 -> BatteryTab(sessions)
                3 -> NetworkTab(netTotals)
                4 -> DevicesTab(usbEvents)
                else -> SettingsTab(context, dbHelper)
            }
        }
    }
}

@Composable
private fun HomeTab(
    pct: Int,
    remMah: Double?,
    curMa: Double,
    voltageV: Double,
    powerW: Double,
    tempC: Double,
    screenOnMs: Long,
    net: NetworkTotals,
    context: Context
) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0E141E))) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Live Battery Telemetry", color = Color(0xFF94A3B8))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "${pct}% · ${remMah?.toInt() ?: "--"} mAh remaining",
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        "Current: %.0f mA · %.2f V · %.2f W · %.1f °C".format(curMa, voltageV, powerW, tempC),
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFF06B6D4)
                    )
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0E141E))) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Today (Post-Install Clamped)", color = Color(0xFF94A3B8))
                    Spacer(Modifier.height(6.dp))
                    Text("Screen-On: ${BatteryPhysics.formatDurationFull(screenOnMs)}", fontFamily = FontFamily.Monospace)
                    Text(
                        "Wi-Fi: %.1f MB · Mobile: %.1f MB".format(
                            (net.wifiRxBytes + net.wifiTxBytes) / 1048576.0,
                            (net.mobileRxBytes + net.mobileTxBytes) / 1048576.0
                        ),
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    context.startForegroundService(Intent(context, BatteryMonitorService::class.java))
                }) { Text("Start Monitor") }
                OutlinedButton(onClick = {
                    if (Settings.canDrawOverlays(context)) {
                        context.startForegroundService(Intent(context, FloatingTimerOverlayService::class.java))
                    } else {
                        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                    }
                }) { Text("Floating Timer") }
            }
        }
    }
}

@Composable
private fun UsageTab(rows: List<AppUsageRow>) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (rows.isEmpty()) {
            item { Text("Enable Supreme Accessibility Service in Settings to record non-overlapping foreground app sessions.", color = Color(0xFF94A3B8)) }
        }
        items(rows) { row ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(row.packageName, color = Color(0xFFF1F5F9))
                Text(
                    "${BatteryPhysics.formatDurationFull(row.totalForegroundMs)} · ${row.sessionCount} sessions · %.1f mAh".format(row.attributedMah),
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF06B6D4)
                )
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp), color = Color(0xFF1B2433))
            }
        }
    }
}

@Composable
private fun BatteryTab(sessions: List<BatterySessionRow>) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (sessions.isEmpty()) {
            item { Text("Tap 'Start Monitor' on Home to record charging and discharging battery sessions.", color = Color(0xFF94A3B8)) }
        }
        items(sessions) { s ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("${s.type.uppercase()} · %.0f%% -> %.0f%%".format(s.initialPct, s.finalPct))
                Text(
                    "${BatteryPhysics.formatDurationFull(s.endTs - s.startTs)} · Avg %.2f W · ${s.estimatedMah?.toInt() ?: "--"} mAh".format(s.avgPowerW),
                    fontFamily = FontFamily.Monospace,
                    color = Color(0xFF06B6D4)
                )
                if (s.estimatedCapacityMah != null) {
                    Text("Qualified >=20pp Capacity Est: ${s.estimatedCapacityMah.toInt()} mAh", color = Color(0xFF10B981))
                }
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp), color = Color(0xFF1B2433))
            }
        }
    }
}

@Composable
private fun NetworkTab(net: NetworkTotals) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Wi-Fi Downloaded: %.2f MB".format(net.wifiRxBytes / 1048576.0), fontFamily = FontFamily.Monospace)
        Text("Wi-Fi Uploaded: %.2f MB".format(net.wifiTxBytes / 1048576.0), fontFamily = FontFamily.Monospace)
        Text("Mobile Downloaded: %.2f MB".format(net.mobileRxBytes / 1048576.0), fontFamily = FontFamily.Monospace)
        Text("Mobile Uploaded: %.2f MB".format(net.mobileTxBytes / 1048576.0), fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun DevicesTab(events: List<UsbEventRow>) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (events.isEmpty()) {
            item { Text("No USB peripheral attach/detach events logged since install.", color = Color(0xFF94A3B8)) }
        }
        items(events) { ev ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("${ev.deviceName} (${ev.vendorId}:${ev.productId})")
                Text(if (ev.detachTs == null) "Connected" else "Duration: ${BatteryPhysics.formatDurationFull(ev.detachTs - ev.attachTs)}", color = Color(0xFF06B6D4))
                HorizontalDivider(modifier = Modifier.padding(top = 8.dp), color = Color(0xFF1B2433))
            }
        }
    }
}

@Composable
private fun SettingsTab(context: Context, dbHelper: SupremeOnDatabaseHelper) {
    var status by remember { mutableStateOf("") }
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val usageMode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
    val usageGranted = usageMode == AppOpsManager.MODE_ALLOWED

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Permissions & Services", color = Color(0xFF94A3B8))
        }
        item {
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (usageGranted) "Usage Access: Granted" else "Grant Usage Access")
            }
        }
        item {
            Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) {
                Text("Enable Supreme Accessibility Service")
            }
        }
        item {
            Button(onClick = {
                context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            }, modifier = Modifier.fillMaxWidth()) {
                Text(if (Settings.canDrawOverlays(context)) "Overlay Permission: Granted" else "Grant Display Over Other Apps")
            }
        }
        item {
            Button(onClick = {
                context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Allow Unrestricted Background Battery")
            }
        }
        item {
            OutlinedButton(onClick = {
                val pruned = dbHelper.pruneExpiredRawSessions(System.currentTimeMillis())
                status = "Pruned $pruned expired (>24h) raw sessions."
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Run 24h Raw-Data Cleanup")
            }
        }
        if (status.isNotEmpty()) {
            item { Text(status, color = Color(0xFF06B6D4), fontFamily = FontFamily.Monospace) }
        }
    }
}
