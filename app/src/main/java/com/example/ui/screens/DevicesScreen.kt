package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.DateRangePreset
import com.example.domain.TimeAndFormatUtils
import com.example.domain.UsbPortUsageCalculator
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GuruHeroCard
import com.example.ui.components.GuruIconCircle
import com.example.ui.components.GuruKvRow
import com.example.ui.components.GuruSegmentedBar
import com.example.ui.components.MetricTile
import com.example.ui.components.QualityTag
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryCard
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.SupremeViewModel

@Composable
fun DevicesScreen(
    viewModel: SupremeViewModel,
    contentPadding: PaddingValues
) {
    val tc = LocalTelemetryColors.current
    val usbDevices by viewModel.usbDevices.collectAsStateWithLifecycle()
    val usbEvents by viewModel.usbConnectionEvents.collectAsStateWithLifecycle()
    val powerEvents by viewModel.externalPowerEvents.collectAsStateWithLifecycle()

    var usbPeriodIndex by rememberSaveable { mutableIntStateOf(3) } // 0=Today, 1=Week, 2=Month, 3=Lifetime
    var selectedDeviceKey by rememberSaveable { mutableStateOf<String?>(null) }
    var dropdownExpanded by remember { mutableStateOf(false) }
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

    val csvExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            viewModel.exportUsbAndChargingCsv(uri)
        }
    }

    val todayRange = remember { TimeAndFormatUtils.resolveDateRange(DateRangePreset.TODAY) }
    val weekRange = remember { TimeAndFormatUtils.resolveDateRange(DateRangePreset.THIS_WEEK) }
    val monthRange = remember { TimeAndFormatUtils.resolveDateRange(DateRangePreset.THIS_MONTH) }

    val portSummary = remember(usbEvents, powerEvents, usbPeriodIndex, todayRange, weekRange, monthRange) {
        UsbPortUsageCalculator.computeSummary(
            usbEvents = usbEvents,
            powerEvents = powerEvents,
            periodIndex = usbPeriodIndex,
            todayStartDate = todayRange.startDate,
            weekStartDate = weekRange.startDate,
            monthStartDate = monthRange.startDate
        )
    }

    val activePeriodUsbEvents = remember(usbEvents, usbPeriodIndex, todayRange, weekRange, monthRange) {
        val filtered = when (usbPeriodIndex) {
            0 -> usbEvents.filter { it.localDate >= todayRange.startDate }
            1 -> usbEvents.filter { it.localDate >= weekRange.startDate }
            2 -> usbEvents.filter { it.localDate >= monthRange.startDate }
            else -> usbEvents
        }
        filtered.distinctBy { it.id }
    }
    val activePeriodPowerEvents = remember(powerEvents, usbPeriodIndex, todayRange, weekRange, monthRange) {
        val filtered = when (usbPeriodIndex) {
            0 -> powerEvents.filter { it.localDate >= todayRange.startDate }
            1 -> powerEvents.filter { it.localDate >= weekRange.startDate }
            2 -> powerEvents.filter { it.localDate >= monthRange.startDate }
            else -> powerEvents
        }
        filtered.distinctBy { it.id }.take(40)
    }

    val deviceMap = remember(usbDevices) { usbDevices.associateBy { it.deviceKey } }
    val selectedDevice = usbDevices.firstOrNull { it.deviceKey == selectedDeviceKey } ?: usbDevices.firstOrNull()

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().testTag("devices_screen_list"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "devices_header") {
            SectionHeader(
                title = "USB Port & External Power",
                subtitle = "Tracks every physical USB port use: wired charging plug-ins + USB peripherals",
                isScreenHeader = true
            )
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    val fileName = "supreme_on_usb_charging_${TimeAndFormatUtils.todayLocalDate()}.csv"
                    csvExportLauncher.launch(fileName)
                },
                colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("export_usb_charging_csv_button")
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(
                    text = "Export USB and Charging History as CSV",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        item(key = "usb_stats_card") {
            GuruHeroCard(accent = tc.usb) {
                Text("USB Port Usage Counter", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Counts every physical USB port insertion across wired charging cables (AC/USB) and USB host peripherals. Wireless charging is excluded from port wear.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
                Spacer(Modifier.height(10.dp))
                GuruSegmentedBar(
                    items = listOf("Today", "Week", "Month", "Lifetime"),
                    selectedIndex = usbPeriodIndex,
                    onSelect = { usbPeriodIndex = it },
                    testTags = listOf("usb_period_chip_0", "usb_period_chip_1", "usb_period_chip_2", "usb_period_chip_3"),
                    activeColor = tc.usb
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricTile(
                        label = "USB Port Uses",
                        value = "${portSummary.filterTotalUses}",
                        icon = Icons.Filled.Usb,
                        accent = tc.usb,
                        badge = "Today: ${portSummary.todayTotalUses} • Wk: ${portSummary.weekTotalUses} • Mo: ${portSummary.monthTotalUses}",
                        modifier = Modifier.weight(1f).testTag("usb_port_total_uses_tile")
                    )
                    MetricTile(
                        label = "Connected Now",
                        value = "${portSummary.activeTotalCount}",
                        icon = Icons.Filled.Power,
                        accent = if (portSummary.activeTotalCount > 0) tc.emerald else tc.textMuted,
                        badge = "Wired: ${portSummary.activeWiredChargingCount} • USB: ${portSummary.activeUsbPeripheralCount}",
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    MetricTile(
                        label = "Wired Charging",
                        value = "${portSummary.filterWiredChargingUses}",
                        icon = Icons.Filled.BatteryChargingFull,
                        accent = tc.emerald,
                        badge = "AC / USB cable plug-ins",
                        modifier = Modifier.weight(1f).testTag("usb_port_wired_charging_tile")
                    )
                    MetricTile(
                        label = "USB Peripherals",
                        value = "${portSummary.filterUsbPeripheralUses}",
                        icon = Icons.Filled.Usb,
                        accent = tc.usb,
                        badge = "${usbDevices.size} unique host devices",
                        modifier = Modifier.weight(1f).testTag("usb_port_peripherals_tile")
                    )
                }
            }
        }

        item(key = "usb_individual_card") {
            TelemetryCard {
                Text("Individual USB Device Tracking", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                if (usbDevices.isEmpty()) {
                    EmptyTelemetryState(
                        icon = Icons.Filled.Usb,
                        title = "No USB Peripherals Observed Yet",
                        subtitle = "Connect a USB audio adapter, keyboard, storage drive, or hub to inspect descriptors and history."
                    )
                } else {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { dropdownExpanded = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("usb_device_dropdown")
                        ) {
                            Text(
                                text = selectedDevice?.displayName ?: "Select USB Device",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Select device")
                        }
                        DropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            usbDevices.forEach { dev ->
                                DropdownMenuItem(
                                    text = { Text("${dev.displayName} (${dev.category})") },
                                    onClick = {
                                        selectedDeviceKey = dev.deviceKey
                                        dropdownExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    selectedDevice?.let { dev ->
                        val devEvents = usbEvents.filter { it.deviceKey == dev.deviceKey }
                        val durToday = devEvents.filter { it.localDate == todayRange.startDate }.sumOf { it.durationMs }
                        val durMonth = devEvents.filter { it.localDate >= monthRange.startDate }.sumOf { it.durationMs }
                        val durLife = devEvents.sumOf { it.durationMs }
                        val isConnectedNow = devEvents.any { it.detachedAt == null }

                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.4f))
                        Spacer(Modifier.height(6.dp))
                        GuruKvRow("Device Name", dev.displayName)
                        GuruKvRow("Vendor / Product ID", "0x${dev.vendorId.toString(16).uppercase()} / 0x${dev.productId.toString(16).uppercase()}")
                        GuruKvRow("Category", dev.category)
                        GuruKvRow(
                            "Identity Certainty",
                            if (dev.identityCertainty == "SERIAL_VERIFIED") "Serial Fingerprint Verified"
                            else "Path + VID/PID"
                        )
                        GuruKvRow("Insertions", "${dev.totalInsertions}")
                        GuruKvRow("Duration Today / Month", "${TimeAndFormatUtils.formatDurationSeconds(durToday)} / ${TimeAndFormatUtils.formatDurationSeconds(durMonth)}")
                        GuruKvRow("Lifetime Duration", TimeAndFormatUtils.formatDurationSeconds(durLife))
                        GuruKvRow("Current Status", if (isConnectedNow) "Connected" else "Disconnected", valueColor = if (isConnectedNow) tc.emerald else tc.textMuted)
                        GuruKvRow("Most Recent Event", TimeAndFormatUtils.formatDateTime(dev.lastSeenAt))
                    }
                }
            }
        }

        item(key = "usb_history_header") {
            SectionHeader(title = "USB Peripheral History", subtitle = "Direct detach vs estimated interruption disconnects")
        }
        if (activePeriodUsbEvents.isEmpty()) {
            item(key = "usb_history_empty") {
                TelemetryCard {
                    Text("No USB peripheral events in selected period.", style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
                }
            }
        } else {
            items(activePeriodUsbEvents.take(30), key = { "usb_ev_${it.id}" }) { ev ->
                val dev = deviceMap[ev.deviceKey]
                TelemetryCard(contentPadding = PaddingValues(13.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GuruIconCircle(Icons.Filled.Usb, tc.usb, size = 34.dp, iconSize = 18.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dev?.displayName ?: ev.deviceKey,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${TimeAndFormatUtils.formatDateTime(ev.attachedAt)} → ${ev.detachedAt?.let { TimeAndFormatUtils.formatClockTime(it) } ?: "Active"}",
                                style = MonoValueSmall,
                                color = tc.textMuted
                            )
                        }
                        when {
                            ev.detachedAt == null -> QualityTag("ACTIVE", tc.emerald)
                            ev.isEstimatedDisconnect -> QualityTag("ESTIMATED DETACH", tc.amber)
                            else -> Text(TimeAndFormatUtils.formatDurationSeconds(ev.durationMs), style = MonoValueSmall, color = tc.usb)
                        }
                    }
                }
            }
        }

        item(key = "power_history_header") {
            SectionHeader(
                title = "Charging & External Power Plug-ins",
                subtitle = "Wired AC/USB insertions count toward USB Port Uses; wireless is shown separately"
            )
        }
        if (activePeriodPowerEvents.isEmpty()) {
            item(key = "power_history_empty") {
                TelemetryCard {
                    EmptyTelemetryState(
                        icon = Icons.Filled.Power,
                        title = "No Charging Connections in Selected Period",
                        subtitle = "Plugging in an AC or USB charger increments your USB Port Usage counter and logs the session here."
                    )
                }
            }
        } else {
            items(activePeriodPowerEvents, key = { "ext_pwr_${it.id}" }) { pw ->
                val usesUsbPort = UsbPortUsageCalculator.isPhysicalUsbPortPowerSource(pw.powerSource)
                val accent = if (usesUsbPort) tc.emerald else tc.amber
                TelemetryCard(contentPadding = PaddingValues(13.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            GuruIconCircle(
                                icon = if (usesUsbPort) Icons.Filled.BatteryChargingFull else Icons.Filled.Sensors,
                                tint = accent,
                                size = 34.dp,
                                iconSize = 18.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Source: ${pw.powerSource} (${pw.initialPct}% → ${pw.finalPct}%)", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${TimeAndFormatUtils.formatDateTime(pw.startTime)} • ${TimeAndFormatUtils.formatDurationSeconds(pw.durationMs)} • Avg ${TimeAndFormatUtils.formatPowerW(pw.avgPowerW)}",
                                    style = MonoValueSmall,
                                    color = tc.textMuted,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (pw.endTime == null) QualityTag("ACTIVE", tc.emerald)
                            QualityTag(
                                if (usesUsbPort) "USB PORT" else "WIRELESS",
                                if (usesUsbPort) tc.usb else tc.amber
                            )
                        }
                    }
                }
            }
        }
    }
}
