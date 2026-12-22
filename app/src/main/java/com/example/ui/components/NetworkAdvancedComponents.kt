package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.prefs.SupremeSettings
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.CumulativeVolumeMetric
import com.example.domain.CumulativeVolumeRange
import com.example.domain.CumulativeVolumeSnapshot
import com.example.domain.LiveSignalSnapshot
import com.example.domain.LiveMeterPresentationState
import com.example.domain.RollingSpeedSnapshot
import com.example.domain.SignalQualityRating
import com.example.domain.SpeedDisplayUnit
import com.example.domain.SpeedIntervalRecord
import com.example.domain.TimeAndFormatUtils
import com.example.overlay.LiveNetworkInfoField
import com.example.overlay.NetInfoCornerMode
import com.example.overlay.NetInfoSizePreset
import com.example.overlay.OverlayStatus
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.theme.OledBackground
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AdvancedNetworkToggleCard(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(
        modifier = modifier.testTag("advanced_network_toggle_card"),
        borderColor = if (enabled) tc.cyan.copy(alpha = 0.45f) else tc.cardBorder.copy(alpha = 0.8f),
        contentPadding = PaddingValues(14.dp)
    ) {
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
                GuruIconCircle(
                    icon = Icons.Filled.NetworkCheck,
                    tint = if (enabled) tc.cyan else tc.textMuted,
                    size = 34.dp,
                    iconSize = 18.dp
                )
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Advanced Network Monitoring",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        QualityTag(
                            text = if (enabled) "ON" else "OFF",
                            accent = if (enabled) tc.emerald else tc.textMuted
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Enables live network speed monitoring, network signal analysis, and additional app-wise network analytics.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggle,
                modifier = Modifier.testTag("advanced_network_monitoring_switch")
            )
        }
    }
}

@Composable
fun AdvancedNetworkDisabledCard(
    featureTitle: String,
    featureDescription: String,
    onEnable: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(modifier = modifier.testTag("advanced_network_disabled_card")) {
        EmptyTelemetryState(
            icon = Icons.Filled.PowerSettingsNew,
            title = "$featureTitle is Disabled",
            subtitle = featureDescription
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onEnable,
            colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("enable_advanced_network_button")
        ) {
            Text(
                text = "Enable Advanced Network Monitoring",
                color = MaterialTheme.colorScheme.onPrimary,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun NetworkQualityOverviewCard(
    enabled: Boolean,
    speed: RollingSpeedSnapshot,
    signal: LiveSignalSnapshot,
    unit: SpeedDisplayUnit,
    onEnable: () -> Unit,
    onOpenLiveSpeed: () -> Unit,
    onOpenSignal: () -> Unit,
    modifier: Modifier = Modifier,
    presentation: LiveMeterPresentationState? = null
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(
        modifier = modifier.testTag("network_quality_overview_card"),
        borderColor = if (enabled) tc.cyan.copy(alpha = 0.35f) else null
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GuruIconCircle(Icons.Filled.Speed, tc.cyan, size = 30.dp, iconSize = 16.dp)
                Column {
                    Text("Network Quality Overview", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (enabled) {
                            "Device-wide rolling ${AdvancedNetworkEngine.formatIntervalHuman(speed.intervalSec)} & signal"
                        } else {
                            "Optional real-time speed & signal telemetry"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            if (enabled) {
                QualityTag(
                    text = signal.activeConnectionType,
                    accent = if (signal.isConnected) tc.emerald else tc.coral
                )
            } else {
                QualityTag("DISABLED", tc.textMuted)
            }
        }

        Spacer(Modifier.height(10.dp))

        if (!enabled) {
            Text(
                text = "Turn on Advanced Network Monitoring to view live download/upload speeds, combined throughput, rolling transferred data, and Wi-Fi/cellular signal strength.",
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onEnable,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text("Enable Advanced Network Monitoring", color = tc.cyan, fontWeight = FontWeight.SemiBold)
            }
            return@TelemetryCard
        }

        val activeDbm: Int?
        val activeQuality: SignalQualityRating
        val techOrBand: String
        when (signal.activeConnectionType) {
            "Wi-Fi" -> {
                activeDbm = signal.wifi.rssiDbm
                activeQuality = signal.wifi.quality
                val band = signal.wifi.bandLabel
                val freq = signal.wifi.frequencyMhz?.let { "$it MHz" }
                techOrBand = listOfNotNull(band, freq).joinToString(" • ").ifEmpty { "Wi-Fi" }
            }
            "Mobile Data" -> {
                activeDbm = signal.cellular.signalDbm
                activeQuality = signal.cellular.quality
                techOrBand = signal.cellular.networkTechnology
            }
            else -> {
                activeDbm = null
                activeQuality = SignalQualityRating.UNAVAILABLE
                techOrBand = signal.activeConnectionType
            }
        }

        val sigAccent = signalQualityColor(activeQuality)
        val intervalLbl = AdvancedNetworkEngine.formatIntervalHuman(speed.intervalSec)

        val shared = presentation ?: remember(speed, unit) {
            LiveMeterPresentationState.fromSnapshot(speed, unit)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MetricTile(
                label = "Avg Download",
                value = shared.formattedAvgDown,
                icon = Icons.Filled.ArrowDownward,
                accent = tc.download,
                badge = "In $intervalLbl: ${TimeAndFormatUtils.formatBytes(speed.totalDownloadedBytes)}",
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Avg Upload",
                value = shared.formattedAvgUp,
                icon = Icons.Filled.ArrowUpward,
                accent = tc.upload,
                badge = "In $intervalLbl: ${TimeAndFormatUtils.formatBytes(speed.totalUploadedBytes)}",
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MetricTile(
                label = "Combined Speed",
                value = shared.formattedAvgCombined,
                icon = Icons.Filled.DataUsage,
                accent = tc.networkTotal,
                badge = if (speed.isSpeedStale) "Stale — waiting" else if (speed.isWarmUp) "Warm-up ${(speed.collectedDurationMs / 1000L)}s/${speed.intervalSec}s" else "Full $intervalLbl window",
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Signal Strength",
                value = activeDbm?.let { "$it dBm" } ?: "Unavailable",
                icon = Icons.Filled.SignalCellularAlt,
                accent = sigAccent,
                badge = "${activeQuality.label} • $techOrBand",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = onOpenLiveSpeed,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Text("Live Speed", style = MaterialTheme.typography.labelMedium, color = tc.cyan)
            }
            OutlinedButton(
                onClick = onOpenSignal,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).height(48.dp)
            ) {
                Text("Signal Details", style = MaterialTheme.typography.labelMedium, color = sigAccent)
            }
        }
    }
}

@Composable
fun LiveSpeedIntervalControlCard(
    intervalSec: Int,
    unit: SpeedDisplayUnit,
    onApplyInterval: (Int) -> Unit,
    onSelectUnit: (SpeedDisplayUnit) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    var inputText by remember(intervalSec) { mutableStateOf(intervalSec.toString()) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(intervalSec) {
        inputText = intervalSec.toString()
        errorMessage = null
    }

    val parsedPreview = remember(inputText) { AdvancedNetworkEngine.parseSpeedIntervalSeconds(inputText) }

    TelemetryCard(modifier = modifier.testTag("live_speed_controls_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GuruIconCircle(Icons.Filled.Timer, tc.cyan, size = 30.dp, iconSize = 16.dp)
                Column {
                    Text("Rolling Window & Unit", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "Active window: ${AdvancedNetworkEngine.formatIntervalHuman(intervalSec)} (preserves buffered samples)",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { raw ->
                    inputText = raw
                    errorMessage = if (raw.isNotEmpty() && AdvancedNetworkEngine.parseSpeedIntervalSeconds(raw) == null) {
                        "Enter a whole number between 1 and 3600 seconds."
                    } else null
                },
                label = { Text("Window (1 – 3600 sec)") },
                placeholder = { Text("e.g. 10, 60, 600, 3600") },
                singleLine = true,
                isError = errorMessage != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                supportingText = {
                    val txt = errorMessage ?: parsedPreview?.let {
                        "= ${AdvancedNetworkEngine.formatIntervalHuman(it)}"
                    } ?: "Whole seconds (1s to 1 hour)"
                    Text(
                        text = txt,
                        color = if (errorMessage != null) tc.coral else tc.textMuted
                    )
                },
                modifier = Modifier.weight(1f).testTag("speed_interval_input")
            )
            Button(
                onClick = {
                    val valid = AdvancedNetworkEngine.parseSpeedIntervalSeconds(inputText)
                    if (valid != null) {
                        errorMessage = null
                        onApplyInterval(valid)
                    } else {
                        errorMessage = "Enter a whole number between 1 and 3600 seconds."
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = tc.cyan),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .padding(top = 4.dp)
                    .height(52.dp)
                    .testTag("apply_speed_interval_button")
            ) {
                Text("Apply", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(Modifier.height(6.dp))
        Text("Speed Unit", style = MaterialTheme.typography.labelMedium, color = tc.textMuted)
        Spacer(Modifier.height(6.dp))
        GuruSegmentedBar(
            items = listOf("Mbps (Megabits/s)", "MB/s (Megabytes/s)"),
            selectedIndex = if (unit == SpeedDisplayUnit.MBPS) 0 else 1,
            onSelect = { idx ->
                onSelectUnit(if (idx == 0) SpeedDisplayUnit.MBPS else SpeedDisplayUnit.MB_PER_SEC)
            },
            testTags = listOf("speed_unit_mbps", "speed_unit_mb_per_sec"),
            activeColor = tc.cyan
        )
    }
}

@Composable
fun LiveSpeedTelemetryCards(
    speed: RollingSpeedSnapshot,
    unit: SpeedDisplayUnit,
    connectionType: String,
    onSelectUnit: (SpeedDisplayUnit) -> Unit = {},
    modifier: Modifier = Modifier,
    presentation: LiveMeterPresentationState? = null
) {
    val tc = LocalTelemetryColors.current
    val shared = presentation ?: remember(speed, unit) {
        LiveMeterPresentationState.fromSnapshot(speed, unit)
    }
    val intervalHuman = AdvancedNetworkEngine.formatIntervalHuman(speed.intervalSec)
    val collectedSec = (speed.collectedDurationMs / 1000L).coerceAtMost(speed.intervalSec.toLong())

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!speed.trafficStatsSupported) {
            TelemetryCard(borderColor = tc.coral.copy(alpha = 0.4f)) {
                Text(
                    text = "Device TrafficStats counters are unsupported on this hardware/OS build.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.coral
                )
            }
        } else if (speed.isWarmUp) {
            TelemetryCard(borderColor = tc.amber.copy(alpha = 0.4f), contentPadding = PaddingValues(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Warm-up window ($collectedSec / ${speed.intervalSec}s collected)",
                        style = MaterialTheme.typography.labelLarge,
                        color = tc.amber
                    )
                    QualityTag("WARM-UP", tc.amber)
                }
                Spacer(Modifier.height(6.dp))
                BatteryProgressBar(
                    fraction = (collectedSec.toFloat() / speed.intervalSec.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
                    accent = tc.amber,
                    heightDp = 5
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Rolling averages and totals reflect the active partial window collected so far without dropping buffered samples.",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }

        // Combined & Connection Summary Hero
        GuruHeroCard(accent = tc.networkTotal) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Combined Throughput (${speed.viewFilter.label} • $intervalHuman avg)",
                        style = MaterialTheme.typography.labelMedium,
                        color = tc.textMuted
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = shared.formattedAvgCombined,
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = tc.networkTotal
                    )
                }
                QualityTag(
                    text = if (speed.isSpeedStale) "STALE" else connectionType,
                    accent = if (speed.isSpeedStale) tc.amber else if (connectionType == "Offline") tc.coral else tc.emerald
                )
            }
            Spacer(Modifier.height(8.dp))
            GuruKvRow(
                label = "Transferred in $intervalHuman",
                value = TimeAndFormatUtils.formatBytes(speed.totalCombinedBytes),
                valueColor = MaterialTheme.colorScheme.onSurface
            )
            GuruKvRow(
                label = "Instantaneous (1s tick)",
                value = if (speed.isSpeedStale) "— (stale / waiting)" else "↓ ${shared.formattedInstDown}  •  ↑ ${shared.formattedInstUp}",
                valueColor = tc.textMuted
            )
            if (speed.ambiguousSampleCount > 0 || speed.unavailableSampleCount > 0) {
                GuruKvRow(
                    label = "Excluded intervals",
                    value = "${speed.ambiguousSampleCount} ambiguous • ${speed.unavailableSampleCount} unavailable",
                    valueColor = tc.amber
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Scope: ${speed.viewFilter.label} view over shared session TrafficStats counters (1 MB/s = 8 Mbps).",
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = tc.textMuted
            )
        }

        // Separate Download & Upload Rolling Average + Rolling Totals
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            MetricTile(
                label = "Avg Download",
                value = shared.formattedAvgDown,
                icon = Icons.Filled.ArrowDownward,
                accent = tc.download,
                badge = "Total: ${TimeAndFormatUtils.formatBytes(speed.totalDownloadedBytes)}",
                modifier = Modifier.weight(1f).testTag("live_speed_avg_down")
            )
            MetricTile(
                label = "Avg Upload",
                value = shared.formattedAvgUp,
                icon = Icons.Filled.ArrowUpward,
                accent = tc.upload,
                badge = "Total: ${TimeAndFormatUtils.formatBytes(speed.totalUploadedBytes)}",
                modifier = Modifier.weight(1f).testTag("live_speed_avg_up")
            )
        }

        // Live Dual-Series Graph (reuses shared precomputed presentation)
        LiveSpeedCanvasChart(
            speed = speed,
            unit = unit,
            onSelectUnit = onSelectUnit,
            presentation = shared
        )
    }
}

@Composable
private fun rememberStableAxisScale(
    rawPeak: Double,
    sampleTimestampMs: Long,
    unit: SpeedDisplayUnit,
    intervalSec: Int
): Triple<Double, List<Double>, Float> {
    var hysteresisState by remember(unit, intervalSec) {
        mutableStateOf(
            AdvancedNetworkEngine.updateSpeedAxisHysteresis(
                previous = null,
                rawPeak = rawPeak,
                nowMs = sampleTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                unit = unit,
                stepCount = 4
            )
        )
    }

    LaunchedEffect(rawPeak, sampleTimestampMs, unit, intervalSec) {
        val ts = sampleTimestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
        hysteresisState = AdvancedNetworkEngine.updateSpeedAxisHysteresis(
            previous = hysteresisState,
            rawPeak = rawPeak,
            nowMs = ts,
            unit = unit,
            stepCount = 4
        )
    }

    val animatedAxisMax by animateFloatAsState(
        targetValue = hysteresisState.heldMax.toFloat().coerceAtLeast(0.001f),
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "chartAxisScale"
    )
    return Triple(hysteresisState.heldMax, hysteresisState.axisTicks, animatedAxisMax)
}

@Composable
fun LiveSpeedCanvasChart(
    speed: RollingSpeedSnapshot,
    unit: SpeedDisplayUnit,
    onSelectUnit: (SpeedDisplayUnit) -> Unit = {},
    modifier: Modifier = Modifier,
    presentation: LiveMeterPresentationState? = null
) {
    val tc = LocalTelemetryColors.current
    val dlColor = Color(0xFF22D3EE) // Vivid cyan/teal for Download
    val ulColor = Color(0xFFC084FC) // Softer purple/magenta for Upload

    val shared = presentation ?: remember(speed, unit) {
        LiveMeterPresentationState.fromSnapshot(speed, unit)
    }
    val pts = shared.speed.graphPoints
    val downValues = shared.graphDownValues
    val upValues = shared.graphUpValues
    val peakDownIdx = shared.peakDownIdx
    val peakDownVal = shared.peakDownVal
    val peakUpVal = shared.peakUpVal
    val rawPeak = shared.graphRawPeak
    val latestTimestampMs = shared.latestTimestampMs

    val (_, axisTicks, animatedAxisMax) = rememberStableAxisScale(
        rawPeak = rawPeak,
        sampleTimestampMs = latestTimestampMs,
        unit = unit,
        intervalSec = speed.intervalSec
    )
    val graphWindowSec = speed.intervalSec.coerceAtLeast(30)
    val graphWindowMs = graphWindowSec * 1000L

    val hasActiveTraffic = (speed.instDownloadBytesPerSec + speed.instUploadBytesPerSec) > 128.0
    val pulseTransition = rememberInfiniteTransition(label = "liveSpeedPulse")
    val pulsePhase by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "endpointPulse"
    )
    val effectivePulse = if (hasActiveTraffic) pulsePhase else 0.2f

    val latestDownTarget = remember(speed.instDownloadBytesPerSec, downValues, unit) {
        (downValues.lastOrNull() ?: AdvancedNetworkEngine.convertSpeed(speed.instDownloadBytesPerSec, unit)).toFloat()
    }
    val latestUpTarget = remember(speed.instUploadBytesPerSec, upValues, unit) {
        (upValues.lastOrNull() ?: AdvancedNetworkEngine.convertSpeed(speed.instUploadBytesPerSec, unit)).toFloat()
    }
    val smoothLatestDown by animateFloatAsState(
        targetValue = latestDownTarget,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "smoothLatestDown"
    )
    val smoothLatestUp by animateFloatAsState(
        targetValue = latestUpTarget,
        animationSpec = tween(durationMillis = 450, easing = FastOutSlowInEasing),
        label = "smoothLatestUp"
    )
    val newPointAlpha by animateFloatAsState(
        targetValue = if (pts.isNotEmpty()) 1f else 0f,
        animationSpec = tween(durationMillis = 280),
        label = "newPointFade"
    )

    // Lifecycle-gated display frame clock for silky 60/120Hz scrolling WITHOUT changing sampling rate
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var displayNowMs by remember { mutableLongStateOf(latestTimestampMs) }
    val latestSampleMsState by rememberUpdatedState(latestTimestampMs)
    LaunchedEffect(isResumed, pts.isNotEmpty()) {
        if (!isResumed || pts.isEmpty()) return@LaunchedEffect
        while (true) {
            withFrameNanos {
                val sampleMs = latestSampleMsState
                val wallNow = System.currentTimeMillis()
                // Stay tightly anchored to real sampling time (caps drift if service pauses/sleeps)
                val target = if (sampleMs > 0L) {
                    wallNow.coerceIn(sampleMs, sampleMs + 1_350L)
                } else {
                    wallNow
                }
                if (target > displayNowMs || target < displayNowMs - 5_000L) {
                    displayNowMs = target
                }
            }
        }
    }

    // Pre-allocated Path & scratch buffers to eliminate per-frame GC allocations
    val downLinePath = remember { Path() }
    val downFillPath = remember { Path() }
    val upLinePath = remember { Path() }
    val upFillPath = remember { Path() }
    val segPointsScratch = remember { ArrayList<Offset>(128) }

    val liveSpeedBadgeText = remember(speed.instDownloadBytesPerSec, unit) {
        "↓ ${AdvancedNetworkEngine.formatSpeed(speed.instDownloadBytesPerSec, unit)}"
    }

    val startRelLabel = remember(graphWindowSec) {
        AdvancedNetworkEngine.formatCompactRelativeTime(graphWindowSec)
    }
    val midRelLabel = remember(graphWindowSec) {
        AdvancedNetworkEngine.formatCompactRelativeTime((graphWindowSec / 2).coerceAtLeast(1))
    }

    // Soft rounded card with subtle border glow
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("live_speed_graph_card"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 0.9.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    dlColor.copy(alpha = if (hasActiveTraffic) 0.45f else 0.25f),
                    ulColor.copy(alpha = 0.22f),
                    tc.cardBorder.copy(alpha = 0.65f)
                )
            )
        ),
        tonalElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            dlColor.copy(alpha = 0.055f),
                            Color.Transparent,
                            ulColor.copy(alpha = 0.03f)
                        )
                    )
                )
                .padding(16.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header with inline unit toggle (MB/s <-> Mbps)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (hasActiveTraffic) dlColor else tc.textMuted.copy(alpha = 0.5f))
                            )
                            Text("Live Speed Graph", style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "${AdvancedNetworkEngine.formatIntervalHuman(graphWindowSec)} curve • Peak ${String.format(Locale.US, "%.2f", rawPeak)} ${unit.label}",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = tc.textMuted
                        )
                    }

                    // Instant unit toggle pill directly on chart
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(tc.cardElevated)
                            .border(0.8.dp, tc.cardBorder.copy(alpha = 0.85f), RoundedCornerShape(50))
                            .padding(2.dp)
                            .testTag("graph_unit_toggle"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SpeedDisplayUnit.entries.forEach { option ->
                            val selected = option == unit
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (selected) dlColor.copy(alpha = 0.20f) else Color.Transparent)
                                    .border(
                                        width = if (selected) 0.7.dp else 0.dp,
                                        color = if (selected) dlColor.copy(alpha = 0.55f) else Color.Transparent,
                                        shape = RoundedCornerShape(50)
                                    )
                                    .minimumInteractiveComponentSize()
                                    .clickable { onSelectUnit(option) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                    .testTag("graph_unit_${option.key}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = option.label,
                                    style = MonoValueSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) dlColor else tc.textMuted
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        LegendDot(dlColor, "↓ Download (${unit.label})")
                        LegendDot(ulColor, "↑ Upload (${unit.label})")
                    }
                    Text(
                        text = "↑ ${AdvancedNetworkEngine.formatSpeed(speed.instUploadBytesPerSec, unit)}",
                        style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = ulColor
                    )
                }
                Spacer(Modifier.height(10.dp))

                // Chart viewport with subtle inner shadow and thin border glow
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(204.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(tc.cardElevated.copy(alpha = 0.85f))
                        .border(
                            width = 0.8.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    dlColor.copy(alpha = 0.24f),
                                    tc.cardBorder.copy(alpha = 0.65f)
                                )
                            ),
                            shape = RoundedCornerShape(16.dp)
                        )
                ) {
                    // Subtle top & bottom inner shadow for glass depth
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.22f),
                                        Color.Transparent,
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.14f)
                                    )
                                )
                            )
                    )

                    if (pts.size < 2) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "Collecting initial 1-second samples for live speed curve…",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(42.dp)
                                    .fillMaxHeight()
                                    .padding(end = 6.dp)
                                    .testTag("live_speed_y_axis"),
                                verticalArrangement = Arrangement.SpaceBetween,
                                horizontalAlignment = Alignment.End
                            ) {
                                axisTicks.forEach { tick ->
                                    Text(
                                        text = AdvancedNetworkEngine.formatAxisSpeed(tick),
                                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                                        color = tc.textMuted.copy(alpha = 0.85f),
                                        textAlign = TextAlign.End,
                                        maxLines = 1
                                    )
                                }
                            }

                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                val density = LocalDensity.current
                                val boxW = with(density) { maxWidth.toPx() }
                                val boxH = with(density) { maxHeight.toPx() }
                                val topPadPx = with(density) { 10.dp.toPx() }
                                val bottomPadPx = with(density) { 8.dp.toPx() }
                                val chartHPx = (boxH - topPadPx - bottomPadPx).coerceAtLeast(1f)
                                val baseBottomYPx = topPadPx + chartHPx

                                val windowEndMs = if (displayNowMs >= latestTimestampMs && latestTimestampMs > 0L) {
                                    displayNowMs
                                } else {
                                    latestTimestampMs
                                }
                                val windowStartMs = windowEndMs - graphWindowMs
                                val spanMs = graphWindowMs.coerceAtLeast(1L).toDouble()

                                // Include 1 leading point before the left edge so entering curves clip seamlessly at x=0
                                val firstVisibleIdx = remember(pts, windowStartMs) {
                                    val idx = pts.indexOfFirst { it.timestampMs >= windowStartMs }
                                    if (idx <= 0) 0 else idx - 1
                                }

                                val downCoords = remember(pts, downValues, smoothLatestDown, animatedAxisMax, boxW, boxH, windowStartMs, spanMs, firstVisibleIdx) {
                                    val out = ArrayList<Offset>((pts.size - firstVisibleIdx).coerceAtLeast(1) + 1)
                                    for (i in firstVisibleIdx until pts.size) {
                                        val x = ((pts[i].timestampMs - windowStartMs) / spanMs).toFloat() * boxW
                                        val v = if (i == pts.lastIndex) smoothLatestDown.toDouble() else downValues[i]
                                        val norm = (v / animatedAxisMax.toDouble()).toFloat().coerceIn(0f, 1f)
                                        out.add(Offset(x, baseBottomYPx - (norm * chartHPx)))
                                    }
                                    if (out.isNotEmpty() && boxW - out.last().x > 0.5f && windowEndMs > pts.last().timestampMs) {
                                        val norm = (smoothLatestDown.toDouble() / animatedAxisMax.toDouble()).toFloat().coerceIn(0f, 1f)
                                        out.add(Offset(boxW, baseBottomYPx - (norm * chartHPx)))
                                    }
                                    out
                                }
                                val upCoords = remember(pts, upValues, smoothLatestUp, animatedAxisMax, boxW, boxH, windowStartMs, spanMs, firstVisibleIdx) {
                                    val out = ArrayList<Offset>((pts.size - firstVisibleIdx).coerceAtLeast(1) + 1)
                                    for (i in firstVisibleIdx until pts.size) {
                                        val x = ((pts[i].timestampMs - windowStartMs) / spanMs).toFloat() * boxW
                                        val v = if (i == pts.lastIndex) smoothLatestUp.toDouble() else upValues[i]
                                        val norm = (v / animatedAxisMax.toDouble()).toFloat().coerceIn(0f, 1f)
                                        out.add(Offset(x, baseBottomYPx - (norm * chartHPx)))
                                    }
                                    if (out.isNotEmpty() && boxW - out.last().x > 0.5f && windowEndMs > pts.last().timestampMs) {
                                        val norm = (smoothLatestUp.toDouble() / animatedAxisMax.toDouble()).toFloat().coerceIn(0f, 1f)
                                        out.add(Offset(boxW, baseBottomYPx - (norm * chartHPx)))
                                    }
                                    out
                                }
                                val visiblePeakIdx = if (peakDownIdx >= firstVisibleIdx) peakDownIdx - firstVisibleIdx else -1

                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val w = size.width
                                    val h = size.height
                                    val topPad = 10.dp.toPx()
                                    val bottomPad = 8.dp.toPx()
                                    val chartH = (h - topPad - bottomPad).coerceAtLeast(1f)
                                    val baseBottomY = topPad + chartH

                                    // Ultra-subtle dashed horizontal grid lines
                                    val tickCount = (axisTicks.size - 1).coerceAtLeast(1)
                                    val gridDash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                                    for (idx in 0..tickCount) {
                                        val frac = idx.toFloat() / tickCount.toFloat()
                                        val y = topPad + chartH * frac
                                        drawLine(
                                            color = tc.cardBorder.copy(alpha = if (idx == tickCount) 0.36f else 0.16f),
                                            start = Offset(0f, y),
                                            end = Offset(w, y),
                                            strokeWidth = 0.85.dp.toPx(),
                                            pathEffect = if (idx == tickCount) null else gridDash
                                        )
                                    }

                                    fun drawMonotoneCurve(
                                        coords: List<Offset>,
                                        linePath: Path,
                                        fillPath: Path,
                                        color: Color,
                                        topGradientAlpha: Float,
                                        strokeWidthDp: Float,
                                        drawEndBloom: Boolean
                                    ) {
                                        if (coords.isEmpty()) return
                                        linePath.reset()
                                        fillPath.reset()
                                        segPointsScratch.clear()

                                        fun flushSegment() {
                                            if (segPointsScratch.isEmpty()) return
                                            val first = segPointsScratch.first()
                                            linePath.moveTo(first.x, first.y)
                                            fillPath.moveTo(first.x, baseBottomY)
                                            fillPath.lineTo(first.x, first.y)
                                            if (segPointsScratch.size >= 2) {
                                                val xs = FloatArray(segPointsScratch.size) { segPointsScratch[it].x }
                                                val ys = FloatArray(segPointsScratch.size) { segPointsScratch[it].y }
                                                val cubicSegments = AdvancedNetworkEngine.computeMonotoneCubicSegments(
                                                    xs = xs,
                                                    ys = ys,
                                                    minY = topPad,
                                                    maxY = baseBottomY
                                                )
                                                for (seg in cubicSegments) {
                                                    linePath.cubicTo(
                                                        seg.c1x, seg.c1y,
                                                        seg.c2x, seg.c2y,
                                                        seg.x1, seg.y1
                                                    )
                                                    fillPath.cubicTo(
                                                        seg.c1x, seg.c1y,
                                                        seg.c2x, seg.c2y,
                                                        seg.x1, seg.y1
                                                    )
                                                }
                                            }
                                            val last = segPointsScratch.last()
                                            fillPath.lineTo(last.x, baseBottomY)
                                            fillPath.close()
                                            segPointsScratch.clear()
                                        }

                                        val sampleCount = pts.size - firstVisibleIdx
                                        for (i in coords.indices) {
                                            val ptsIdx = firstVisibleIdx + i
                                            if (i > 0 && i < sampleCount && ptsIdx in pts.indices && pts[ptsIdx].breakBefore) {
                                                flushSegment()
                                            }
                                            segPointsScratch.add(coords[i])
                                        }
                                        flushSegment()

                                        // Clip strictly at viewport bounds so expired points glide off pixel-by-pixel
                                        clipRect(left = 0f, top = 0f, right = w, bottom = h) {
                                            drawPath(
                                                path = fillPath,
                                                brush = Brush.verticalGradient(
                                                    colors = listOf(
                                                        color.copy(alpha = topGradientAlpha * newPointAlpha),
                                                        color.copy(alpha = topGradientAlpha * 0.25f * newPointAlpha),
                                                        Color.Transparent
                                                    ),
                                                    startY = topPad,
                                                    endY = baseBottomY
                                                )
                                            )

                                            // Soft outer glow stroke under active curve
                                            drawPath(
                                                path = linePath,
                                                color = color.copy(alpha = 0.22f * newPointAlpha),
                                                style = Stroke(
                                                    width = (strokeWidthDp + 3.2f).dp.toPx(),
                                                    cap = StrokeCap.Round,
                                                    join = StrokeJoin.Round
                                                )
                                            )
                                            drawPath(
                                                path = linePath,
                                                color = color.copy(alpha = newPointAlpha),
                                                style = Stroke(
                                                    width = strokeWidthDp.dp.toPx(),
                                                    cap = StrokeCap.Round,
                                                    join = StrokeJoin.Round
                                                )
                                            )
                                        }

                                        if (drawEndBloom) {
                                            val endPt = coords.last()
                                            val outerRadius = (6.5f + 4.5f * effectivePulse).dp.toPx()
                                            drawCircle(
                                                brush = Brush.radialGradient(
                                                    colors = listOf(
                                                        color.copy(alpha = (0.42f + 0.24f * effectivePulse) * newPointAlpha),
                                                        Color.Transparent
                                                    ),
                                                    center = endPt,
                                                    radius = outerRadius
                                                ),
                                                radius = outerRadius,
                                                center = endPt
                                            )
                                            drawCircle(
                                                color = color.copy(alpha = newPointAlpha),
                                                radius = 3.2.dp.toPx(),
                                                center = endPt
                                            )
                                            drawCircle(
                                                color = Color.White.copy(alpha = 0.85f * newPointAlpha),
                                                radius = 1.4.dp.toPx(),
                                                center = endPt
                                            )
                                        }
                                    }

                                    // Upload curve (purple/magenta) underneath Download curve (cyan/teal)
                                    drawMonotoneCurve(
                                        coords = upCoords,
                                        linePath = upLinePath,
                                        fillPath = upFillPath,
                                        color = ulColor,
                                        topGradientAlpha = 0.18f,
                                        strokeWidthDp = 1.9f,
                                        drawEndBloom = true
                                    )
                                    drawMonotoneCurve(
                                        coords = downCoords,
                                        linePath = downLinePath,
                                        fillPath = downFillPath,
                                        color = dlColor,
                                        topGradientAlpha = 0.30f,
                                        strokeWidthDp = 2.4f,
                                        drawEndBloom = true
                                    )

                                    // Real-time Peak Marker glowing dot (only while visible inside viewport)
                                    if (visiblePeakIdx in downCoords.indices && peakDownVal > 0.001) {
                                        val pk = downCoords[visiblePeakIdx]
                                        if (pk.x >= 0f && pk.x <= w) {
                                            val pkColor = tc.amber
                                            drawCircle(
                                                brush = Brush.radialGradient(
                                                    colors = listOf(pkColor.copy(alpha = 0.45f), Color.Transparent),
                                                    center = pk,
                                                    radius = 8.dp.toPx()
                                                ),
                                                radius = 8.dp.toPx(),
                                                center = pk
                                            )
                                            drawCircle(
                                                color = pkColor,
                                                radius = 3.dp.toPx(),
                                                center = pk
                                            )
                                            drawCircle(
                                                color = Color.White.copy(alpha = 0.9f),
                                                radius = 1.2.dp.toPx(),
                                                center = pk
                                            )
                                        }
                                    }
                                }

                                // Real-time Peak tiny floating label cleanly clamped (hidden once scrolled off-left)
                                val visiblePeakPt = if (visiblePeakIdx in downCoords.indices && peakDownVal > 0.001) {
                                    downCoords[visiblePeakIdx].takeIf { it.x >= 0f && it.x <= boxW }
                                } else null
                                if (visiblePeakPt != null) {
                                    val pk = visiblePeakPt
                                    val peakBadgeW = with(density) { 86.dp.toPx() }
                                    val peakBadgeH = with(density) { 20.dp.toPx() }
                                    val px = (pk.x - peakBadgeW * 0.5f).coerceIn(4f, (boxW - peakBadgeW - 4f).coerceAtLeast(4f))
                                    val py = (pk.y - peakBadgeH - with(density) { 6.dp.toPx() }).coerceIn(2f, (boxH - peakBadgeH - 2f).coerceAtLeast(2f))
                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(px.roundToInt(), py.roundToInt()) }
                                            .clip(RoundedCornerShape(50))
                                            .background(tc.amber.copy(alpha = 0.16f))
                                            .border(0.7.dp, tc.amber.copy(alpha = 0.55f), RoundedCornerShape(50))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = "Peak ${String.format(Locale.US, "%.2f", peakDownVal)}",
                                            style = MonoValueSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                            color = tc.amber,
                                            maxLines = 1
                                        )
                                    }
                                }

                                // Floating current speed badge near the latest point
                                val endPt = downCoords.lastOrNull()
                                if (endPt != null) {
                                    val badgeW = with(density) { 104.dp.toPx() }
                                    val badgeH = with(density) { 24.dp.toPx() }
                                    val pad = with(density) { 8.dp.toPx() }
                                    val bx = (endPt.x - badgeW - pad).coerceIn(4f, (boxW - badgeW - 4f).coerceAtLeast(4f))
                                    val preferredBy = (endPt.y - badgeH / 2f).coerceIn(4f, (boxH - badgeH - 4f).coerceAtLeast(4f))
                                    // Avoid colliding with peak badge if latest point is also near peak
                                    val peakY = visiblePeakPt?.y ?: -999f
                                    val by = if (visiblePeakPt != null && peakDownIdx >= pts.lastIndex - 4 && abs(preferredBy - peakY) < badgeH) {
                                        (endPt.y + pad).coerceIn(4f, (boxH - badgeH - 4f).coerceAtLeast(4f))
                                    } else preferredBy

                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(bx.roundToInt(), by.roundToInt()) }
                                            .clip(RoundedCornerShape(50))
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.90f))
                                            .border(0.8.dp, dlColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                            .testTag("live_speed_floating_badge")
                                    ) {
                                        Text(
                                            text = liveSpeedBadgeText,
                                            style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = dlColor,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                // Clean relative time axis ("-1h", "-30m", "Now")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 42.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = startRelLabel,
                        style = MonoValueSmall.copy(fontSize = 10.sp),
                        color = tc.textMuted
                    )
                    Text(
                        text = midRelLabel,
                        style = MonoValueSmall.copy(fontSize = 10.sp),
                        color = tc.textMuted
                    )
                    Text(
                        text = "Now",
                        style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = dlColor
                    )
                }

                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.30f), modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Session: ↓ ${TimeAndFormatUtils.formatBytes(speed.sessionDownloadedBytes)}  ↑ ${TimeAndFormatUtils.formatBytes(speed.sessionUploadedBytes)}",
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = tc.textMuted
                    )
                    Text(
                        text = "Peak ↓ ${AdvancedNetworkEngine.formatSpeed(speed.sessionPeakDownloadBytesPerSec, unit)}",
                        style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = dlColor
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadVolumeOverTimeCard(
    snapshot: CumulativeVolumeSnapshot,
    selectedRange: CumulativeVolumeRange,
    selectedMetric: CumulativeVolumeMetric,
    onSelectRange: (CumulativeVolumeRange) -> Unit,
    onSelectMetric: (CumulativeVolumeMetric) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val accentColor = when (selectedMetric) {
        CumulativeVolumeMetric.DOWNLOAD -> Color(0xFF22D3EE)
        CumulativeVolumeMetric.UPLOAD -> Color(0xFFC084FC)
        CumulativeVolumeMetric.COMBINED -> tc.networkTotal
    }

    val pts = snapshot.points
    val (targetByteMax, byteTicks) = remember(snapshot.totalBytes) {
        AdvancedNetworkEngine.computeByteAxisTicks(snapshot.totalBytes, stepCount = 4)
    }
    val animatedByteMax by animateFloatAsState(
        targetValue = targetByteMax.toFloat().coerceAtLeast(1024f),
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "cumulativeByteAxisMax"
    )

    // Single stable MutableState instance so pointerInput(Unit) never writes to a stale state after filter changes.
    var inspectedTimestampMs by remember {
        mutableStateOf<Long?>(null)
    }
    LaunchedEffect(selectedRange, selectedMetric, snapshot.viewFilter) {
        inspectedTimestampMs = null
    }
    val clampedInspectedIdx = inspectedTimestampMs?.let { targetMs ->
        if (pts.isEmpty()) null else {
            var lo = 0
            var hi = pts.lastIndex
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val ts = pts[mid].timestampMs
                when {
                    ts < targetMs -> lo = mid + 1
                    ts > targetMs -> hi = mid - 1
                    else -> { lo = mid; break }
                }
            }
            val r = lo.coerceIn(0, pts.lastIndex)
            val l = (lo - 1).coerceIn(0, pts.lastIndex)
            if (abs(targetMs - pts[l].timestampMs) <= abs(pts[r].timestampMs - targetMs)) l else r
        }
    }
    val inspectedPoint = clampedInspectedIdx?.let { pts[it] }

    val hasActiveVolume = snapshot.totalBytes > 0L
    val pulseTransition = rememberInfiniteTransition(label = "cumulativeEndPulse")
    val pulsePhase by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cumulativeEndpointPulse"
    )
    val effectivePulse = if (hasActiveVolume) pulsePhase else 0.2f

    val endpointBadgeText = remember(snapshot.metric, snapshot.totalBytes) {
        "${snapshot.metric.arrow} ${TimeAndFormatUtils.formatBytes(snapshot.totalBytes)}"
    }

    val spanMs = (snapshot.endMs - snapshot.startMs).coerceAtLeast(1L)
    val showSecondsOnAxis = spanMs <= 10 * 60_000L
    val axisTimeFormatter = remember(showSecondsOnAxis) {
        SimpleDateFormat(if (showSecondsOnAxis) "HH:mm:ss" else "HH:mm", Locale.getDefault())
    }
    val inspectTimeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    val startLabel = remember(snapshot.startMs, showSecondsOnAxis) {
        if (snapshot.startMs > 0L) axisTimeFormatter.format(Date(snapshot.startMs)) else "Start"
    }
    val midLabel = remember(snapshot.startMs, snapshot.endMs, showSecondsOnAxis) {
        if (snapshot.startMs > 0L && snapshot.endMs > snapshot.startMs) {
            axisTimeFormatter.format(Date((snapshot.startMs + snapshot.endMs) / 2L))
        } else "Mid"
    }

    val chartTitle = when (selectedMetric) {
        CumulativeVolumeMetric.DOWNLOAD -> "Download Volume Over Time"
        CumulativeVolumeMetric.UPLOAD -> "Upload Volume Over Time"
        CumulativeVolumeMetric.COMBINED -> "Total Data Volume Over Time"
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("cumulative_volume_card"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 0.9.dp,
            brush = Brush.linearGradient(
                colors = listOf(
                    accentColor.copy(alpha = if (hasActiveVolume) 0.45f else 0.24f),
                    tc.cardBorder.copy(alpha = 0.65f)
                )
            )
        ),
        tonalElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.055f),
                            Color.Transparent
                        )
                    )
                )
                .padding(16.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header with live / inspect badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (hasActiveVolume) accentColor else tc.textMuted.copy(alpha = 0.5f))
                            )
                            Text(chartTitle, style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            text = "${selectedRange.label} • ${snapshot.viewFilter.label} • Cumulative ${TimeAndFormatUtils.formatBytes(snapshot.totalBytes)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = tc.textMuted
                        )
                    }

                    if (inspectedPoint != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accentColor.copy(alpha = 0.16f))
                                .border(0.8.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .minimumInteractiveComponentSize()
                                .clickable { inspectedTimestampMs = null }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("cumulative_back_to_live_btn"),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Exit inspection",
                                    tint = accentColor,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "LIVE",
                                    style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = accentColor
                                )
                            }
                        }
                    } else {
                        QualityTag(
                            text = "LIVE",
                            accent = if (snapshot.hasSession) accentColor else tc.textMuted
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Metric Selector (Download default, Upload, Combined)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(tc.cardElevated)
                        .border(0.8.dp, tc.cardBorder.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
                        .padding(3.dp)
                        .testTag("cumulative_metric_selector"),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    CumulativeVolumeMetric.entries.forEach { metricOpt ->
                        val isSel = metricOpt == selectedMetric
                        val pillAccent = when (metricOpt) {
                            CumulativeVolumeMetric.DOWNLOAD -> Color(0xFF22D3EE)
                            CumulativeVolumeMetric.UPLOAD -> Color(0xFFC084FC)
                            CumulativeVolumeMetric.COMBINED -> tc.networkTotal
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (isSel) pillAccent.copy(alpha = 0.18f) else Color.Transparent)
                                .border(
                                    width = if (isSel) 0.8.dp else 0.dp,
                                    color = if (isSel) pillAccent.copy(alpha = 0.55f) else Color.Transparent,
                                    shape = RoundedCornerShape(9.dp)
                                )
                                .minimumInteractiveComponentSize()
                                .clickable { onSelectMetric(metricOpt) }
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                                .testTag("cumulative_metric_${metricOpt.key}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${metricOpt.arrow} ${metricOpt.label}",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (isSel) pillAccent else tc.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Time Range Selector (5m, 15m, 1h, 6h, 24h, Current Session default)
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cumulative_range_selector"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CumulativeVolumeRange.entries.forEach { rangeOpt ->
                        val isSel = rangeOpt == selectedRange
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (isSel) accentColor.copy(alpha = 0.18f) else tc.cardElevated)
                                .border(
                                    width = 0.8.dp,
                                    color = if (isSel) accentColor.copy(alpha = 0.65f) else tc.cardBorder.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(50)
                                )
                                .minimumInteractiveComponentSize()
                                .clickable { onSelectRange(rangeOpt) }
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                                .testTag("cumulative_range_${rangeOpt.key}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = rangeOpt.label,
                                style = MonoValueSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (isSel) accentColor else tc.textMuted,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Inspection banner when user taps or scrubs horizontally across curve
                AnimatedVisibility(visible = inspectedPoint != null) {
                    inspectedPoint?.let { pt ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(accentColor.copy(alpha = 0.12f))
                                .border(0.8.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("cumulative_inspect_readout"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = inspectTimeFormatter.format(Date(pt.timestampMs)),
                                style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${selectedMetric.arrow} ${TimeAndFormatUtils.formatBytes(pt.cumulativeBytes)}",
                                style = MonoValueSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold),
                                color = accentColor
                            )
                            Text(
                                text = "+${TimeAndFormatUtils.formatBytes(pt.intervalDeltaBytes)}",
                                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                                color = tc.textMuted
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Chart viewport matching Live Speed Graph aesthetic
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(204.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(tc.cardElevated.copy(alpha = 0.85f))
                        .border(
                            width = 0.8.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    accentColor.copy(alpha = 0.24f),
                                    tc.cardBorder.copy(alpha = 0.65f)
                                )
                            ),
                            shape = RoundedCornerShape(16.dp)
                        )
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Black.copy(alpha = 0.22f),
                                        Color.Transparent,
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.14f)
                                    )
                                )
                            )
                    )

                    if (pts.size < 2) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = "Waiting for cumulative transfer intervals…",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(54.dp)
                                    .fillMaxHeight()
                                    .padding(end = 6.dp)
                                    .testTag("cumulative_volume_y_axis"),
                                verticalArrangement = Arrangement.SpaceBetween,
                                horizontalAlignment = Alignment.End
                            ) {
                                byteTicks.forEach { tickBytes ->
                                    Text(
                                        text = AdvancedNetworkEngine.formatAxisBytes(tickBytes),
                                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                                        color = tc.textMuted.copy(alpha = 0.85f),
                                        textAlign = TextAlign.End,
                                        maxLines = 1
                                    )
                                }
                            }

                            BoxWithConstraints(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                val density = LocalDensity.current
                                val boxW = with(density) { maxWidth.toPx() }
                                val boxH = with(density) { maxHeight.toPx() }
                                val topPadPx = with(density) { 10.dp.toPx() }
                                val bottomPadPx = with(density) { 8.dp.toPx() }
                                val chartHPx = (boxH - topPadPx - bottomPadPx).coerceAtLeast(1f)
                                val baseBottomYPx = topPadPx + chartHPx

                                val coords = remember(pts, snapshot.startMs, spanMs, animatedByteMax, boxW, boxH) {
                                    pts.map { pt ->
                                        val xFrac = ((pt.timestampMs - snapshot.startMs).toDouble() / spanMs.toDouble())
                                            .toFloat()
                                            .coerceIn(0f, 1f)
                                        val yFrac = (pt.cumulativeBytes.toDouble() / animatedByteMax.toDouble())
                                            .toFloat()
                                            .coerceIn(0f, 1f)
                                        Offset(xFrac * boxW, baseBottomYPx - yFrac * chartHPx)
                                    }
                                }

                                val latestPts by rememberUpdatedState(pts)
                                val latestStartMs by rememberUpdatedState(snapshot.startMs)
                                val latestSpanMs by rememberUpdatedState(spanMs)
                                val latestBoxW by rememberUpdatedState(boxW)

                                fun updateInspectionAtX(touchX: Float) {
                                    val pList = latestPts
                                    val w = latestBoxW.coerceAtLeast(1f)
                                    if (pList.isEmpty()) return
                                    val frac = (touchX / w).coerceIn(0f, 1f)
                                    val targetMs = latestStartMs + (frac.toDouble() * latestSpanMs.toDouble()).toLong()
                                    var lo = 0
                                    var hi = pList.lastIndex
                                    while (lo <= hi) {
                                        val mid = (lo + hi) ushr 1
                                        val ts = pList[mid].timestampMs
                                        when {
                                            ts < targetMs -> lo = mid + 1
                                            ts > targetMs -> hi = mid - 1
                                            else -> { inspectedTimestampMs = ts; return }
                                        }
                                    }
                                    val r = lo.coerceIn(0, pList.lastIndex)
                                    val l = (lo - 1).coerceIn(0, pList.lastIndex)
                                    val best = if (abs(targetMs - pList[l].timestampMs) <= abs(pList[r].timestampMs - targetMs)) l else r
                                    inspectedTimestampMs = pList[best].timestampMs
                                }

                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {
                                            detectTapGestures(
                                                onTap = { offset ->
                                                    updateInspectionAtX(offset.x)
                                                }
                                            )
                                        }
                                        .pointerInput(Unit) {
                                            detectHorizontalDragGestures(
                                                onDragStart = { offset ->
                                                    updateInspectionAtX(offset.x)
                                                },
                                                onHorizontalDrag = { change, _ ->
                                                    change.consume()
                                                    updateInspectionAtX(change.position.x)
                                                }
                                            )
                                        }
                                ) {
                                    val w = size.width
                                    val h = size.height
                                    val topPad = 10.dp.toPx()
                                    val bottomPad = 8.dp.toPx()
                                    val chartH = (h - topPad - bottomPad).coerceAtLeast(1f)
                                    val baseBottomY = topPad + chartH

                                    val tickCount = (byteTicks.size - 1).coerceAtLeast(1)
                                    val gridDash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                                    for (idx in 0..tickCount) {
                                        val frac = idx.toFloat() / tickCount.toFloat()
                                        val y = topPad + chartH * frac
                                        drawLine(
                                            color = tc.cardBorder.copy(alpha = if (idx == tickCount) 0.36f else 0.16f),
                                            start = Offset(0f, y),
                                            end = Offset(w, y),
                                            strokeWidth = 0.85.dp.toPx(),
                                            pathEffect = if (idx == tickCount) null else gridDash
                                        )
                                    }

                                    if (coords.size >= 2) {
                                        val xs = FloatArray(coords.size) { coords[it].x }
                                        val ys = FloatArray(coords.size) { coords[it].y }
                                        val cubicSegments = AdvancedNetworkEngine.computeMonotoneCubicSegments(
                                            xs = xs,
                                            ys = ys,
                                            minY = topPad,
                                            maxY = baseBottomY
                                        )
                                        val linePath = Path().apply {
                                            moveTo(coords.first().x, coords.first().y)
                                            for (seg in cubicSegments) {
                                                cubicTo(seg.c1x, seg.c1y, seg.c2x, seg.c2y, seg.x1, seg.y1)
                                            }
                                        }
                                        val fillPath = Path().apply {
                                            moveTo(coords.first().x, baseBottomY)
                                            lineTo(coords.first().x, coords.first().y)
                                            for (seg in cubicSegments) {
                                                cubicTo(seg.c1x, seg.c1y, seg.c2x, seg.c2y, seg.x1, seg.y1)
                                            }
                                            lineTo(coords.last().x, baseBottomY)
                                            close()
                                        }

                                        drawPath(
                                            path = fillPath,
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    accentColor.copy(alpha = 0.32f),
                                                    accentColor.copy(alpha = 0.08f),
                                                    Color.Transparent
                                                ),
                                                startY = topPad,
                                                endY = baseBottomY
                                            )
                                        )
                                        drawPath(
                                            path = linePath,
                                            color = accentColor.copy(alpha = 0.22f),
                                            style = Stroke(
                                                width = 5.2.dp.toPx(),
                                                cap = StrokeCap.Round,
                                                join = StrokeJoin.Round
                                            )
                                        )
                                        drawPath(
                                            path = linePath,
                                            color = accentColor,
                                            style = Stroke(
                                                width = 2.4.dp.toPx(),
                                                cap = StrokeCap.Round,
                                                join = StrokeJoin.Round
                                            )
                                        )
                                    }

                                    // Vertical inspection cursor & highlighted dot
                                    if (clampedInspectedIdx != null && clampedInspectedIdx in coords.indices) {
                                        val selPt = coords[clampedInspectedIdx]
                                        drawLine(
                                            color = accentColor.copy(alpha = 0.7f),
                                            start = Offset(selPt.x, topPad),
                                            end = Offset(selPt.x, baseBottomY),
                                            strokeWidth = 1.2.dp.toPx(),
                                            pathEffect = gridDash
                                        )
                                        drawCircle(
                                            color = accentColor.copy(alpha = 0.30f),
                                            radius = 7.dp.toPx(),
                                            center = selPt
                                        )
                                        drawCircle(
                                            color = accentColor,
                                            radius = 3.5.dp.toPx(),
                                            center = selPt
                                        )
                                        drawCircle(
                                            color = Color.White,
                                            radius = 1.5.dp.toPx(),
                                            center = selPt
                                        )
                                    }

                                    // Pulsing endpoint bloom
                                    val endPt = coords.last()
                                    val outerRadius = (6.5f + 4.5f * effectivePulse).dp.toPx()
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            colors = listOf(
                                                accentColor.copy(alpha = 0.42f + 0.24f * effectivePulse),
                                                Color.Transparent
                                            ),
                                            center = endPt,
                                            radius = outerRadius
                                        ),
                                        radius = outerRadius,
                                        center = endPt
                                    )
                                    drawCircle(color = accentColor, radius = 3.3.dp.toPx(), center = endPt)
                                    drawCircle(color = Color.White.copy(alpha = 0.9f), radius = 1.4.dp.toPx(), center = endPt)
                                }

                                // Mandatory floating endpoint badge clamped cleanly within chart viewport
                                val endPt = coords.lastOrNull()
                                if (endPt != null) {
                                    var badgeW by remember { mutableFloatStateOf(with(density) { 96.dp.toPx() }) }
                                    var badgeH by remember { mutableFloatStateOf(with(density) { 24.dp.toPx() }) }
                                    val (bx, by) = AdvancedNetworkEngine.computeClampedBadgeOffsetPx(
                                        anchorX = endPt.x,
                                        anchorY = endPt.y,
                                        badgeWidth = badgeW,
                                        badgeHeight = badgeH,
                                        containerWidth = boxW,
                                        containerHeight = boxH,
                                        marginPx = with(density) { 4.dp.toPx() },
                                        gapPx = with(density) { 8.dp.toPx() }
                                    )

                                    Box(
                                        modifier = Modifier
                                            .offset { IntOffset(bx.roundToInt(), by.roundToInt()) }
                                            .onSizeChanged { sz ->
                                                badgeW = sz.width.toFloat()
                                                badgeH = sz.height.toFloat()
                                            }
                                            .clip(RoundedCornerShape(50))
                                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                                            .border(0.9.dp, accentColor.copy(alpha = 0.65f), RoundedCornerShape(50))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                            .testTag("cumulative_endpoint_badge")
                                    ) {
                                        Text(
                                            text = endpointBadgeText,
                                            style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                            color = accentColor,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 54.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = startLabel,
                        style = MonoValueSmall.copy(fontSize = 10.sp),
                        color = tc.textMuted
                    )
                    Text(
                        text = midLabel,
                        style = MonoValueSmall.copy(fontSize = 10.sp),
                        color = tc.textMuted
                    )
                    Text(
                        text = "Now",
                        style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        color = accentColor
                    )
                }

                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.30f), modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (snapshot.discontinuityCount > 0) {
                            "Tap or drag curve to inspect • ${snapshot.discontinuityCount} link transition(s)"
                        } else {
                            "Tap or drag curve to inspect exact volume & timestamp"
                        },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                        color = tc.textMuted,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Text(
                        text = endpointBadgeText,
                        style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = accentColor
                    )
                }
            }
        }
    }
}

@Composable
fun LiveIntervalHistoryCard(
    speed: RollingSpeedSnapshot,
    unit: SpeedDisplayUnit,
    selectedIntervalIndex: Int?,
    onSelectInterval: (Int?) -> Unit,
    onInspectPopup: ((SpeedIntervalRecord) -> Unit)? = null,
    modifier: Modifier = Modifier,
    presentation: LiveMeterPresentationState? = null
) {
    val tc = LocalTelemetryColors.current
    val shared = presentation ?: remember(speed, unit) {
        LiveMeterPresentationState.fromSnapshot(speed, unit)
    }
    val allIntervals = shared.speed.intervalHistory
    val chartIntervals = shared.chartIntervals
    val latestFourIntervals = shared.latestFourIntervals
    val intervalHuman = AdvancedNetworkEngine.formatIntervalHuman(speed.intervalSec)

    val downSpeeds = shared.intervalDownSpeeds
    val upSpeeds = shared.intervalUpSpeeds
    val rawPeak = shared.intervalRawPeak
    val latestIntervalTs = shared.latestTimestampMs
    val (_, axisTicks, animatedAxisMax) = rememberStableAxisScale(
        rawPeak = rawPeak,
        sampleTimestampMs = latestIntervalTs,
        unit = unit,
        intervalSec = speed.intervalSec
    )
    val inspected = remember(allIntervals, selectedIntervalIndex) {
        selectedIntervalIndex?.let { idx -> allIntervals.firstOrNull { it.intervalIndex == idx } }
            ?: allIntervals.lastOrNull()
    }

    TelemetryCard(modifier = modifier.testTag("live_interval_history_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Interval Download & Speed Chart", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Each bar = 1 $intervalHuman bucket (${speed.viewFilter.label}) • Tap a bar to inspect",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            QualityTag(
                text = "${allIntervals.size} interval${if (allIntervals.size == 1) "" else "s"}",
                accent = tc.cyan
            )
        }

        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LegendDot(tc.download, "Avg Download (${unit.label})")
            LegendDot(tc.upload, "Avg Upload (${unit.label})")
        }
        Spacer(Modifier.height(10.dp))

        if (chartIntervals.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tc.cardElevated.copy(alpha = 0.78f))
                    .border(0.8.dp, tc.cardBorder.copy(alpha = 0.8f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Interval buckets will appear as live monitoring collects samples…",
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        } else {
            // Keep consistent bar width across 1s..3600s when fewer than 16 buckets exist by right-aligning slots
            val totalSlots = maxOf(chartIntervals.size, 16)
            val emptyLeadSlots = totalSlots - chartIntervals.size

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(186.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tc.cardElevated.copy(alpha = 0.78f))
                    .border(0.8.dp, tc.cardBorder.copy(alpha = 0.8f), RoundedCornerShape(14.dp))
                    .padding(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .width(44.dp)
                            .fillMaxHeight()
                            .padding(end = 6.dp)
                            .testTag("live_interval_y_axis"),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        axisTicks.forEach { tick ->
                            Text(
                                text = AdvancedNetworkEngine.formatAxisSpeed(tick),
                                style = MonoValueSmall.copy(fontSize = 9.5.sp),
                                color = tc.textMuted,
                                textAlign = TextAlign.End,
                                maxLines = 1
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val topPad = 6.dp.toPx()
                            val bottomPad = 6.dp.toPx()
                            val chartH = (h - topPad - bottomPad).coerceAtLeast(1f)
                            val baseBottomY = topPad + chartH

                            val tickCount = (axisTicks.size - 1).coerceAtLeast(1)
                            for (idx in 0..tickCount) {
                                val frac = idx.toFloat() / tickCount.toFloat()
                                val y = topPad + chartH * frac
                                drawLine(
                                    color = tc.cardBorder.copy(alpha = if (idx == tickCount || idx == tickCount / 2) 0.55f else 0.30f),
                                    start = Offset(0f, y),
                                    end = Offset(w, y),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }

                            val count = chartIntervals.size
                            val slotW = w / totalSlots.toFloat()
                            val groupGap = (slotW * 0.24f).coerceIn(2.dp.toPx(), 6.dp.toPx())
                            val usableSlotW = (slotW - groupGap).coerceAtLeast(3.dp.toPx())
                            val downBarW = (usableSlotW * 0.64f).coerceAtLeast(2.dp.toPx())
                            val upBarW = (usableSlotW - downBarW).coerceAtLeast(1.dp.toPx())

                            for (i in 0 until count) {
                                val rec = chartIntervals[i]
                                val slotIdx = emptyLeadSlots + i
                                val xStart = slotIdx * slotW + groupGap / 2f
                                val downRatio = (downSpeeds[i] / animatedAxisMax.toDouble()).toFloat().coerceIn(0f, 1f)
                                val upRatio = (upSpeeds[i] / animatedAxisMax.toDouble()).toFloat().coerceIn(0f, 1f)
                                val downH = if (downSpeeds[i] > 0.0) maxOf(3.dp.toPx(), downRatio * chartH) else 2.dp.toPx()
                                val upH = if (upSpeeds[i] > 0.0) maxOf(2.dp.toPx(), upRatio * chartH) else 0f

                                val isSel = selectedIntervalIndex == rec.intervalIndex
                                val downColor = when {
                                    isSel -> tc.amber
                                    rec.isActiveCurrent -> tc.emerald
                                    else -> tc.download
                                }

                                drawRoundRect(
                                    color = downColor.copy(alpha = if (isSel || rec.isActiveCurrent) 0.96f else 0.84f),
                                    topLeft = Offset(xStart, baseBottomY - downH),
                                    size = Size(downBarW, downH),
                                    cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
                                )
                                if (upH > 0f) {
                                    drawRoundRect(
                                        color = tc.upload.copy(alpha = 0.88f),
                                        topLeft = Offset(xStart + downBarW, baseBottomY - upH),
                                        size = Size(upBarW, upH),
                                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                                    )
                                }
                            }
                        }

                        Row(modifier = Modifier.fillMaxSize()) {
                            if (emptyLeadSlots > 0) {
                                Spacer(modifier = Modifier.weight(emptyLeadSlots.toFloat()))
                            }
                            chartIntervals.forEach { rec ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable {
                                            onSelectInterval(
                                                if (selectedIntervalIndex == rec.intervalIndex) null else rec.intervalIndex
                                            )
                                        }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(5.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 44.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "#${chartIntervals.first().intervalIndex}",
                    style = MonoValueSmall.copy(fontSize = 10.sp),
                    color = tc.textMuted
                )
                Text(
                    text = "Y-axis: ${unit.label}${if (allIntervals.size > chartIntervals.size) " • Latest ${chartIntervals.size}" else ""}",
                    style = MonoValueSmall.copy(fontSize = 9.5.sp),
                    color = tc.textMuted
                )
                Text(
                    text = "#${chartIntervals.last().intervalIndex}",
                    style = MonoValueSmall.copy(fontSize = 10.sp),
                    color = tc.emerald
                )
            }

            if (inspected != null) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(tc.cardElevated)
                        .border(0.8.dp, tc.cardBorder, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Interval #${inspected.intervalIndex}${if (inspected.isActiveCurrent) " • LIVE" else ""}",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (inspected.isActiveCurrent) tc.emerald else tc.cyan
                        )
                        Text(
                            text = "${TimeAndFormatUtils.formatClockTime(inspected.startMs)} – ${TimeAndFormatUtils.formatClockTime(inspected.endMs)}",
                            style = MonoValueSmall.copy(fontSize = 10.5.sp),
                            color = tc.textMuted
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "↓ ${TimeAndFormatUtils.formatBytes(inspected.downloadedBytes)} • ↑ ${TimeAndFormatUtils.formatBytes(inspected.uploadedBytes)}",
                            style = MonoValueSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 11.5.sp),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Avg ↓ ${AdvancedNetworkEngine.formatSpeed(inspected.avgDownloadBytesPerSec, unit)} • ↑ ${AdvancedNetworkEngine.formatSpeed(inspected.avgUploadBytesPerSec, unit)}",
                            style = MonoValueSmall.copy(fontSize = 10.5.sp),
                            color = tc.cyan
                        )
                    }
                }
            }

            if (latestFourIntervals.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Latest 4 Interval Samples",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "1 $intervalHuman / sample",
                        style = MonoValueSmall.copy(fontSize = 10.sp),
                        color = tc.textMuted
                    )
                }
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().testTag("latest_four_intervals_list"),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    latestFourIntervals.forEach { rec ->
                        val isSel = selectedIntervalIndex == rec.intervalIndex
                        val rowAccent = when {
                            isSel -> tc.amber
                            rec.isActiveCurrent -> tc.emerald
                            else -> tc.download
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSel || rec.isActiveCurrent) rowAccent.copy(alpha = 0.10f)
                                    else tc.cardElevated.copy(alpha = 0.65f)
                                )
                                .border(
                                    0.7.dp,
                                    if (isSel || rec.isActiveCurrent) rowAccent.copy(alpha = 0.45f) else tc.cardBorder.copy(alpha = 0.65f),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    onSelectInterval(rec.intervalIndex)
                                    onInspectPopup?.invoke(rec)
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f).padding(end = 6.dp)
                            ) {
                                Text(
                                    text = "#${rec.intervalIndex}",
                                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
                                    color = rowAccent
                                )
                                if (rec.isActiveCurrent) {
                                    QualityTag("LIVE", tc.emerald)
                                }
                                if (rec.isInitialBucket) {
                                    QualityTag(rec.bucketLabel ?: "Initial Bucket", tc.amber)
                                }
                                Text(
                                    text = "${TimeAndFormatUtils.formatClockTime(rec.startMs)}–${TimeAndFormatUtils.formatClockTime(rec.endMs)}",
                                    style = MonoValueSmall.copy(fontSize = 10.sp),
                                    color = tc.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "↓ ${TimeAndFormatUtils.formatBytes(rec.downloadedBytes)} • ↑ ${TimeAndFormatUtils.formatBytes(rec.uploadedBytes)}",
                                    style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Avg ↓ ${AdvancedNetworkEngine.formatSpeed(rec.avgDownloadBytesPerSec, unit)}",
                                    style = MonoValueSmall.copy(fontSize = 9.5.sp),
                                    color = rowAccent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SpeedIntervalRowCard(
    record: SpeedIntervalRecord,
    unit: SpeedDisplayUnit,
    maxDownloadBytes: Long,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val accent = when {
        isSelected -> tc.amber
        record.isActiveCurrent -> tc.emerald
        else -> tc.cyan
    }
    val frac = (record.downloadedBytes.toFloat() / maxDownloadBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)

    TelemetryCard(
        onClick = onClick,
        borderColor = if (isSelected || record.isActiveCurrent) accent.copy(alpha = 0.45f) else null,
        contentPadding = PaddingValues(13.dp),
        modifier = modifier.testTag("speed_interval_row_${record.intervalIndex}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                Text(
                    text = "#${record.intervalIndex}",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
                Text(
                    text = "${TimeAndFormatUtils.formatClockTime(record.startMs)} – ${TimeAndFormatUtils.formatClockTime(record.endMs)}",
                    style = MonoValueSmall.copy(fontSize = 11.sp),
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (record.isActiveCurrent) {
                    QualityTag("LIVE", tc.emerald)
                }
                if (record.isInitialBucket) {
                    QualityTag(record.bucketLabel ?: "Initial Bucket", tc.amber)
                }
            }
            Text(
                text = "↓ ${TimeAndFormatUtils.formatBytes(record.downloadedBytes)}",
                style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.5.sp),
                color = accent
            )
        }
        Spacer(Modifier.height(6.dp))
        BatteryProgressBar(fraction = frac, accent = accent, heightDp = 4)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Avg Speed: ${AdvancedNetworkEngine.formatSpeed(record.avgDownloadBytesPerSec, unit)}",
                style = MonoValueSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "↑ ${TimeAndFormatUtils.formatBytes(record.uploadedBytes)} (${AdvancedNetworkEngine.formatSpeed(record.avgUploadBytesPerSec, unit)})",
                style = MonoValueSmall.copy(fontSize = 10.5.sp),
                color = tc.textMuted
            )
        }
    }
}

@Composable
fun signalQualityColor(rating: SignalQualityRating): Color {
    val tc = LocalTelemetryColors.current
    return when (rating) {
        SignalQualityRating.EXCELLENT -> tc.emerald
        SignalQualityRating.GOOD -> tc.cyan
        SignalQualityRating.FAIR -> tc.amber
        SignalQualityRating.WEAK -> tc.coral
        SignalQualityRating.UNAVAILABLE -> tc.textMuted
    }
}

private fun iconForNetInfoField(field: LiveNetworkInfoField) = when (field) {
    LiveNetworkInfoField.CONNECTION_TYPE -> Icons.Filled.SignalCellularAlt
    LiveNetworkInfoField.INSTANT_SPEED -> Icons.Filled.Speed
    LiveNetworkInfoField.INSTANT_DOWNLOAD -> Icons.Filled.ArrowDownward
    LiveNetworkInfoField.INSTANT_UPLOAD -> Icons.Filled.ArrowUpward
    LiveNetworkInfoField.SESSION_TOTAL_DATA -> Icons.Filled.DataUsage
    LiveNetworkInfoField.SESSION_TIMER -> Icons.Filled.Timer
    LiveNetworkInfoField.SESSION_PEAK_SPEED -> Icons.Filled.ShowChart
    LiveNetworkInfoField.MINI_SPARKLINE -> Icons.Filled.ShowChart
    LiveNetworkInfoField.AVG_SPEED -> Icons.Filled.Speed
    LiveNetworkInfoField.WINDOW_TRANSFERRED -> Icons.Filled.DataUsage
    LiveNetworkInfoField.SIGNAL_STRENGTH -> Icons.Filled.SignalCellularAlt
    LiveNetworkInfoField.NETWORK_TECH -> Icons.Filled.NetworkCheck
    LiveNetworkInfoField.TODAY_DATA_USED -> Icons.Filled.DataUsage
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveNetworkFloatingWindowCard(
    settings: SupremeSettings,
    overlayPermissionGranted: Boolean,
    overlayStatus: OverlayStatus,
    onToggleEnabled: (Boolean) -> Unit,
    onRequestOverlayPermission: () -> Unit,
    onToggleField: (LiveNetworkInfoField) -> Unit,
    onUpdateAppearance: (widthDp: Int?, heightDp: Int?, textSizeSp: Float?, opacity: Float?) -> Unit,
    onResetPosition: () -> Unit,
    onToggleTouchThrough: (Boolean) -> Unit = {},
    onSelectSizePreset: (NetInfoSizePreset) -> Unit = {},
    onToggleExpanded: (Boolean) -> Unit = {},
    onTogglePinned: (Boolean) -> Unit = {},
    onSelectCornerMode: (NetInfoCornerMode) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val enabled = settings.floatingNetInfoEnabled
    val selectedFields = remember(settings.netInfoRowsCsv) {
        LiveNetworkInfoField.parseSelectedCsv(settings.netInfoRowsCsv).toSet()
    }
    val activePreset = settings.resolvedNetInfoSizePreset()
    val activeCorner = settings.resolvedNetInfoCornerMode()

    var widthSlider by remember(settings.netInfoWidthDp) { mutableStateOf(settings.netInfoWidthDp.toFloat()) }
    var textSlider by remember(settings.netInfoTextSizeSp) { mutableStateOf(settings.netInfoTextSizeSp) }
    var opacitySlider by remember(settings.netInfoOpacity) { mutableStateOf(settings.netInfoOpacity) }

    val statusLabel = when {
        !enabled -> "OFF"
        !overlayPermissionGranted -> "PERMISSION"
        overlayStatus == OverlayStatus.ACTIVE && settings.netInfoTouchThrough -> "PASS-THROUGH"
        overlayStatus == OverlayStatus.ACTIVE -> "ACTIVE"
        overlayStatus == OverlayStatus.FAILED -> "ERROR"
        else -> "STARTING"
    }
    val statusAccent = when {
        !enabled -> tc.textMuted
        !overlayPermissionGranted -> tc.amber
        overlayStatus == OverlayStatus.ACTIVE && settings.netInfoTouchThrough -> tc.amber
        overlayStatus == OverlayStatus.ACTIVE -> tc.emerald
        overlayStatus == OverlayStatus.FAILED -> tc.coral
        else -> tc.cyan
    }

    TelemetryCard(
        borderColor = if (enabled) tc.cyan.copy(alpha = 0.45f) else null,
        contentPadding = PaddingValues(15.dp),
        modifier = modifier.testTag("live_net_floating_window_card")
    ) {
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
                GuruIconCircle(
                    icon = if (settings.netInfoTouchThrough) Icons.Filled.VisibilityOff else Icons.Filled.OpenWith,
                    tint = if (enabled) statusAccent else tc.textMuted,
                    size = 34.dp,
                    iconSize = 18.dp
                )
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Floating Live Network HUD",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        QualityTag(text = statusLabel, accent = statusAccent)
                    }
                    Text(
                        text = if (settings.netInfoTouchThrough) {
                            "Touch-through active • Tap HUD notification to unlock"
                        } else {
                            "Double-tap HUD to expand • Long-press to open Network"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onToggleEnabled,
                modifier = Modifier.testTag("floating_net_info_switch")
            )
        }

        AnimatedVisibility(visible = enabled) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (!overlayPermissionGranted) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = onRequestOverlayPermission,
                        colors = ButtonDefaults.buttonColors(containerColor = tc.amber),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("grant_overlay_net_info_button")
                    ) {
                        Text(
                            text = "Allow Display Over Other Apps",
                            color = OledBackground,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                // Live interactive glass HUD preview
                FloatingHudMiniPreview(
                    opacity = opacitySlider,
                    sizePreset = activePreset,
                    expanded = settings.netInfoExpanded,
                    touchThrough = settings.netInfoTouchThrough,
                    pinned = settings.netInfoPinned,
                    selectedFields = selectedFields,
                    speedUnitLabel = SpeedDisplayUnit.fromKey(settings.advancedNetworkSpeedUnit).label,
                    onClick = { onToggleExpanded(!settings.netInfoExpanded) }
                )

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
                Spacer(Modifier.height(10.dp))

                // Touch-Through Mode toggle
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
                        Icon(
                            imageVector = if (settings.netInfoTouchThrough) Icons.Filled.VisibilityOff else Icons.Filled.TouchApp,
                            contentDescription = null,
                            tint = if (settings.netInfoTouchThrough) tc.amber else tc.cyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text("Touch-Through Mode", style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = "Clicks pass through HUD to apps underneath",
                                style = MaterialTheme.typography.bodySmall,
                                color = tc.textMuted
                            )
                        }
                    }
                    Switch(
                        checked = settings.netInfoTouchThrough,
                        onCheckedChange = onToggleTouchThrough,
                        modifier = Modifier.testTag("net_info_touch_through_switch")
                    )
                }

                Spacer(Modifier.height(8.dp))
                // Expanded details + Pin Lock row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = { onToggleExpanded(!settings.netInfoExpanded) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (settings.netInfoExpanded) tc.cyan.copy(alpha = 0.14f) else tc.cardElevated,
                        border = BorderStroke(
                            0.8.dp,
                            if (settings.netInfoExpanded) tc.cyan.copy(alpha = 0.48f) else tc.cardBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("net_info_expanded_switch")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (settings.netInfoExpanded) Icons.Filled.UnfoldLess else Icons.Filled.UnfoldMore,
                                contentDescription = null,
                                tint = if (settings.netInfoExpanded) tc.cyan else tc.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (settings.netInfoExpanded) "Expanded" else "Compact",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (settings.netInfoExpanded) tc.cyan else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Surface(
                        onClick = { onTogglePinned(!settings.netInfoPinned) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (settings.netInfoPinned) tc.cyan.copy(alpha = 0.14f) else tc.cardElevated,
                        border = BorderStroke(
                            0.8.dp,
                            if (settings.netInfoPinned) tc.cyan.copy(alpha = 0.48f) else tc.cardBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("net_info_pinned_switch")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (settings.netInfoPinned) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                contentDescription = null,
                                tint = if (settings.netInfoPinned) tc.cyan else tc.textMuted,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (settings.netInfoPinned) "Pinned" else "Unlocked",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (settings.netInfoPinned) tc.cyan else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                // Size Presets
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Size Preset", style = MaterialTheme.typography.labelLarge)
                    Text(
                        text = activePreset.label,
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = tc.cyan
                    )
                }
                Spacer(Modifier.height(6.dp))
                val selectablePresets = NetInfoSizePreset.SELECTABLE
                val selectedPresetIdx = selectablePresets.indexOf(activePreset)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    selectablePresets.forEachIndexed { idx, preset ->
                        val isSel = selectedPresetIdx == idx
                        Surface(
                            onClick = { onSelectSizePreset(preset) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSel) tc.cyan.copy(alpha = 0.20f) else tc.cardElevated,
                            border = BorderStroke(
                                0.8.dp,
                                if (isSel) tc.cyan else tc.cardBorder
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("net_info_size_${preset.key}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = preset.label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (isSel) tc.cyan else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                // Corner Snap & Pin Position
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Filled.PushPin, contentDescription = null, tint = tc.cyan, modifier = Modifier.size(15.dp))
                        Text("Corner Anchor", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onResetPosition,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("reset_net_info_position_btn")
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = "Reset floating window position", modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset Pos", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    NetInfoCornerMode.entries.forEach { corner ->
                        val isSel = corner == activeCorner
                        FilterChip(
                            selected = isSel,
                            onClick = { onSelectCornerMode(corner) },
                            label = { Text(corner.shortLabel, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = tc.cyan.copy(alpha = 0.20f),
                                selectedLabelColor = tc.cyan
                            ),
                            modifier = Modifier.testTag("net_info_corner_${corner.key}")
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Filled.Tune, contentDescription = null, tint = tc.cyan, modifier = Modifier.size(16.dp))
                        Text("Visible Elements", style = MaterialTheme.typography.labelLarge)
                    }
                    Text(
                        text = "${selectedFields.size} active",
                        style = MonoValueSmall.copy(fontSize = 10.5.sp),
                        color = tc.cyan
                    )
                }
                Spacer(Modifier.height(6.dp))

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LiveNetworkInfoField.entries.forEach { field ->
                        val isSelected = field in selectedFields
                        FilterChip(
                            selected = isSelected,
                            onClick = { onToggleField(field) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isSelected) Icons.Filled.Check else iconForNetInfoField(field),
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                            },
                            label = { Text(field.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = tc.cyan.copy(alpha = 0.20f),
                                selectedLabelColor = tc.cyan,
                                selectedLeadingIconColor = tc.cyan
                            ),
                            modifier = Modifier.testTag("net_info_field_${field.key}")
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.45f))
                Spacer(Modifier.height(10.dp))

                Text("Opacity & Fine Tuning", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                NetInfoAppearanceSlider(
                    label = "Glass Opacity",
                    valueText = "${(opacitySlider * 100f).roundToInt()}%",
                    value = opacitySlider,
                    valueRange = 0.15f..1.0f,
                    onValueChange = { opacitySlider = it },
                    onValueChangeFinished = {
                        onUpdateAppearance(null, null, null, opacitySlider)
                    }
                )
                NetInfoAppearanceSlider(
                    label = "Width",
                    valueText = "${widthSlider.roundToInt()} dp",
                    value = widthSlider,
                    valueRange = 120f..380f,
                    onValueChange = { widthSlider = it },
                    onValueChangeFinished = {
                        onUpdateAppearance(widthSlider.roundToInt(), null, textSlider, opacitySlider)
                    }
                )
                NetInfoAppearanceSlider(
                    label = "Text Size",
                    valueText = String.format(Locale.US, "%.1f sp", textSlider),
                    value = textSlider,
                    valueRange = 7f..22f,
                    onValueChange = { textSlider = it },
                    onValueChangeFinished = {
                        onUpdateAppearance(widthSlider.roundToInt(), null, textSlider, opacitySlider)
                    }
                )
            }
        }
    }
}

@Composable
private fun FloatingHudMiniPreview(
    opacity: Float,
    sizePreset: NetInfoSizePreset,
    expanded: Boolean,
    touchThrough: Boolean,
    pinned: Boolean,
    selectedFields: Set<LiveNetworkInfoField>,
    speedUnitLabel: String,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val glassAlpha = opacity.coerceIn(0.20f, 1.0f)
    val previewShape = RoundedCornerShape(16.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(previewShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0C1624).copy(alpha = glassAlpha),
                        Color(0xFF070D18).copy(alpha = (glassAlpha + 0.08f).coerceAtMost(1f))
                    )
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        tc.cyan.copy(alpha = 0.65f),
                        tc.upload.copy(alpha = 0.35f)
                    )
                ),
                previewShape
            )
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("net_info_hud_preview")
    ) {
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Section 1: Balanced DOWNLOAD & UPLOAD columns (toolbar-free)
            if (LiveNetworkInfoField.INSTANT_SPEED in selectedFields ||
                LiveNetworkInfoField.INSTANT_DOWNLOAD in selectedFields ||
                LiveNetworkInfoField.INSTANT_UPLOAD in selectedFields
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DOWNLOAD",
                            style = MonoValueSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold),
                            color = Color(0xFF22D3EE).copy(alpha = 0.85f)
                        )
                        Text(
                            text = "↓ 12.4 $speedUnitLabel",
                            style = MonoValueSmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                            color = Color(0xFFF8FAFC)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        Text(
                            text = "UPLOAD",
                            style = MonoValueSmall.copy(fontSize = 8.5.sp, fontWeight = FontWeight.SemiBold),
                            color = Color(0xFFC084FC).copy(alpha = 0.85f)
                        )
                        Text(
                            text = "↑ 2.18 $speedUnitLabel",
                            style = MonoValueSmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                            color = Color(0xFFE9D5FF)
                        )
                    }
                }
            }

            // Section 2: Dual-line miniature sparkline
            if (LiveNetworkInfoField.MINI_SPARKLINE in selectedFields) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (expanded) 26.dp else 18.dp)
                ) {
                    val dlFracs = listOf(0.20f, 0.35f, 0.28f, 0.62f, 0.52f, 0.84f, 0.72f)
                    val ulFracs = listOf(0.10f, 0.14f, 0.22f, 0.18f, 0.30f, 0.26f, 0.36f)
                    val dlPath = Path()
                    val ulPath = Path()
                    dlFracs.forEachIndexed { i, frac ->
                        val px = size.width * (i.toFloat() / (dlFracs.size - 1))
                        val py = size.height * (1f - frac)
                        if (i == 0) dlPath.moveTo(px, py) else dlPath.lineTo(px, py)
                    }
                    ulFracs.forEachIndexed { i, frac ->
                        val px = size.width * (i.toFloat() / (ulFracs.size - 1))
                        val py = size.height * (1f - frac)
                        if (i == 0) ulPath.moveTo(px, py) else ulPath.lineTo(px, py)
                    }
                    drawPath(ulPath, color = tc.upload.copy(alpha = 0.85f), style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round))
                    drawPath(dlPath, color = tc.download, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
                }
            }

            // Section 3: Session Total Data + Session Duration
            if (LiveNetworkInfoField.SESSION_TOTAL_DATA in selectedFields ||
                LiveNetworkInfoField.SESSION_TIMER in selectedFields
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (LiveNetworkInfoField.SESSION_TOTAL_DATA in selectedFields) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Filled.DataUsage, contentDescription = null, tint = tc.cyan, modifier = Modifier.size(11.dp))
                            Text("148.2 MB", style = MonoValueSmall.copy(fontSize = 10.sp), color = Color(0xFFCBD5E1))
                        }
                    }
                    if (LiveNetworkInfoField.SESSION_TIMER in selectedFields) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Filled.Timer, contentDescription = null, tint = tc.textMuted, modifier = Modifier.size(11.dp))
                            Text("00:24:18", style = MonoValueSmall.copy(fontSize = 10.sp), color = Color(0xFFCBD5E1))
                        }
                    }
                }
            }

            // Section 4: Cleanly aligned additional stats
            if (expanded) {
                Text(
                    text = "Peak ↓ 18.6 ↑ 4.2 $speedUnitLabel  •  ${sizePreset.label}${if (touchThrough) " • Pass-Through" else ""}${if (pinned) " • Pinned" else ""}",
                    style = MonoValueSmall.copy(fontSize = 9.5.sp),
                    color = tc.amber
                )
            }
        }
    }
}

@Composable
private fun NetInfoAppearanceSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = tc.textMuted)
            Text(valueText, style = MonoValueSmall.copy(fontSize = 11.sp), color = tc.cyan)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange
        )
    }
}

