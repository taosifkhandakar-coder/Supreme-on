package com.example.monitoring

import com.example.data.db.PowerSources
import com.example.data.db.SessionTypes
import com.example.domain.DischargePowerLedger
import com.example.overlay.OverlayStatus
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

enum class SubsystemStatus {
    ACTIVE,
    INACTIVE,
    RESTRICTED,
    PERMISSION_REQUIRED,
    UNAVAILABLE
}

data class LiveBatterySnapshot(
    val levelPct: Int = -1,
    val isCharging: Boolean = false,
    val statusLabel: String = "Unavailable",
    val healthLabel: String = "Unknown",
    val technology: String? = null,
    val isPresent: Boolean = true,
    val remainingChargeMah: Double? = null,
    val remainingEnergyWh: Double? = null,
    val currentChargeUah: Long? = null,
    val currentMa: Double? = null,
    val voltageV: Double? = null,
    val powerWatts: Double? = null,
    val temperatureC: Double? = null,
    val cycleCount: Int? = null,
    val powerSource: String = PowerSources.BATTERY,
    val systemTimeToFullMs: Long? = null,
    val activeSessionId: Long? = null,
    val activeSessionType: String = SessionTypes.DISCHARGING,
    val activeSessionStartTimeMs: Long = 0L,
    val activeSessionInitialPct: Int = -1,
    val activeSessionStartChargeUah: Long? = null,
    val activeSessionDurationMs: Long = 0L,
    val activeSessionScreenOnMs: Long = 0L,
    val activeSessionScreenOffMs: Long = 0L,
    val activeSessionDeltaMah: Double? = null,
    val activeSessionEnergyJ: Double? = null,
    val activeSessionScreenOnMah: Double? = null,
    val activeSessionScreenOffMah: Double? = null,
    val activeSessionScreenOnEnergyJ: Double = 0.0,
    val activeSessionScreenOffEnergyJ: Double = 0.0,
    val activeSessionAvgPowerW: Double? = null,
    val activeSessionPeakPowerW: Double? = null,
    val activeSessionScreenOnAvgPowerW: Double? = null,
    val activeSessionScreenOffAvgPowerW: Double? = null,
    val activeSessionAvgRateMahPerHr: Double? = null,
    val activeSessionScreenOnRateMahPerHr: Double? = null,
    val activeSessionScreenOffRateMahPerHr: Double? = null,
    val wholeDeviceAvgPower1mW: Double? = null,
    val wholeDeviceAvgPower5mW: Double? = null,
    val lastMeasurementEpochMs: Long = 0L,
    val chargeCounterSupported: Boolean = false
)

data class LiveForegroundSnapshot(
    val packageName: String? = null,
    val appName: String? = null,
    val sessionStartEpochMs: Long = 0L,
    val isScreenOn: Boolean = true,
    val accessibilityConnected: Boolean = false,
    val activeSessionElapsedMs: Long = 0L,
    val activeSessionMah: Double = 0.0,
    val activeSessionEnergyJ: Double = 0.0,
    val currentAppTodayMah: Double? = null,
    val currentAppTodayEnergyJ: Double = 0.0,
    val currentAppTodayFgMs: Long = 0L,
    val currentAppTodayOnBatteryMs: Long = 0L,
    val currentAppTodaySampleCount: Int = 0,
    val currentAppTodayAvgPowerW: Double? = null,
    val currentAppAvgPower1mW: Double? = null,
    val currentAppAvgPower5mW: Double? = null
)

data class LiveNetworkSnapshot(
    val connectionType: String = "Offline",
    val isConnected: Boolean = false,
    val isMetered: Boolean = false,
    val todayWifiRxBytes: Long? = null,
    val todayWifiTxBytes: Long? = null,
    val todayMobileRxBytes: Long? = null,
    val todayMobileTxBytes: Long? = null,
    val lastSyncEpochMs: Long = 0L,
    val statsAvailable: Boolean = false,
    val todayTetheringWifiRxBytes: Long? = null,
    val todayTetheringWifiTxBytes: Long? = null,
    val todayTetheringMobileRxBytes: Long? = null,
    val todayTetheringMobileTxBytes: Long? = null
)

data class Mode4SessionMetrics(
    val active: Boolean = false,
    val startedAtEpochMs: Long = 0L,
    val baselineDate: String = "",
    val baselineSotMs: Long = 0L,
    val baselineAppMah: Double = 0.0,
    val baselineAppEnergyJ: Double = 0.0,
    val baselineAppDurationMs: Long = 0L,
    // Whole-device screen-on energy accumulated strictly from activation (or local midnight roll)
    val deviceScreenOnEnergyJ: Double = 0.0,
    val deviceScreenOnCoveredMs: Long = 0L,
    val deviceScreenOnValidIntervals: Int = 0,
    // Legacy compatibility fields
    val consumedMah: Double = 0.0,
    val screenOnMs: Long = 0L,
    val totalEnergyJ: Double = 0.0
) {
    val avgPowerW: Double?
        get() = if (screenOnMs >= 1000L && totalEnergyJ > 0.0) {
            totalEnergyJ / (screenOnMs / 1000.0)
        } else null
}

data class TodayWholeDeviceCounters(
    val localDate: String = "",
    val screenOnMs: Long = 0L,
    val screenOnMah: Double? = null,
    val screenOnEnergyJ: Double = 0.0,
    val screenOnCoveredMs: Long = 0L,
    val screenOnValidIntervals: Int = 0,
    val totalDischargeMah: Double? = null,
    val totalDischargeEnergyJ: Double = 0.0,
    val totalAppAttributedMah: Double = 0.0,
    val totalAppAttributedEnergyJ: Double = 0.0,
    val totalAppOnBatteryMs: Long = 0L,
    val allAppAvgPowerW: Double? = null
) {
    val avgTotalPowerTodayScreenOnW: Double?
        get() = if (screenOnCoveredMs >= 10_000L && screenOnEnergyJ > 0.0) {
            screenOnEnergyJ / (screenOnCoveredMs / 1000.0)
        } else null
}

data class OverlayRuntimeSnapshot(
    val serviceRunning: Boolean = false,
    val timerStatus: OverlayStatus = OverlayStatus.OFF,
    val infoStatus: OverlayStatus = OverlayStatus.OFF,
    val netInfoStatus: OverlayStatus = OverlayStatus.OFF,
    val timerAttached: Boolean = false,
    val infoAttached: Boolean = false,
    val netInfoAttached: Boolean = false,
    val timerHeartbeatElapsedMs: Long = 0L,
    val infoHeartbeatElapsedMs: Long = 0L,
    val netInfoHeartbeatElapsedMs: Long = 0L,
    val timerLastError: String? = null,
    val infoLastError: String? = null,
    val netInfoLastError: String? = null
)

data class MonitoringHealthSnapshot(
    val serviceRunning: Boolean = false,
    val foregroundTracking: SubsystemStatus = SubsystemStatus.INACTIVE,
    val screenTimeTracking: SubsystemStatus = SubsystemStatus.INACTIVE,
    val batteryMonitoring: SubsystemStatus = SubsystemStatus.INACTIVE,
    val networkMonitoring: SubsystemStatus = SubsystemStatus.INACTIVE,
    val usbMonitoring: SubsystemStatus = SubsystemStatus.INACTIVE,
    val floatingTimerActive: Boolean = false,
    val floatingInfoActive: Boolean = false,
    val floatingNetInfoActive: Boolean = false,
    val lastCollectionEpochMs: Long = 0L,
    val permissions: PermissionStatusSnapshot = PermissionStatusSnapshot()
)

class LiveTelemetryBus {
    private val _battery = MutableStateFlow(LiveBatterySnapshot())
    val battery: StateFlow<LiveBatterySnapshot> = _battery.asStateFlow()

    private val _foreground = MutableStateFlow(LiveForegroundSnapshot())
    val foreground: StateFlow<LiveForegroundSnapshot> = _foreground.asStateFlow()

    private val _network = MutableStateFlow(LiveNetworkSnapshot())
    val network: StateFlow<LiveNetworkSnapshot> = _network.asStateFlow()

    private val _mode4 = MutableStateFlow(Mode4SessionMetrics())
    val mode4: StateFlow<Mode4SessionMetrics> = _mode4.asStateFlow()

    private val _dischargeLedger = MutableStateFlow(DischargePowerLedger())
    val dischargeLedger: StateFlow<DischargePowerLedger> = _dischargeLedger.asStateFlow()

    private val _todayCounters = MutableStateFlow(TodayWholeDeviceCounters())
    val todayCounters: StateFlow<TodayWholeDeviceCounters> = _todayCounters.asStateFlow()

    private val _overlayRuntime = MutableStateFlow(OverlayRuntimeSnapshot())
    val overlayRuntime: StateFlow<OverlayRuntimeSnapshot> = _overlayRuntime.asStateFlow()

    private val _health = MutableStateFlow(MonitoringHealthSnapshot())
    val health: StateFlow<MonitoringHealthSnapshot> = _health.asStateFlow()

    private val _todayScreenOnMs = MutableStateFlow(0L)
    val todayScreenOnMs: StateFlow<Long> = _todayScreenOnMs.asStateFlow()

    private val _todayScreenOnMah = MutableStateFlow<Double?>(null)
    val todayScreenOnMah: StateFlow<Double?> = _todayScreenOnMah.asStateFlow()

    private val _todayAllAppAvgPowerW = MutableStateFlow<Double?>(null)
    val todayAllAppAvgPowerW: StateFlow<Double?> = _todayAllAppAvgPowerW.asStateFlow()

    /**
     * Exact per-hour uncommitted screen-on milliseconds for the current open screen-on span on today's local date.
     * Always size 24 (index 0..23), never dumping previous hours into the current hour.
     */
    private val _liveOpenHourlyScreenOnMs = MutableStateFlow(List(24) { 0L })
    val liveOpenHourlyScreenOnMs: StateFlow<List<Long>> = _liveOpenHourlyScreenOnMs.asStateFlow()

    private val _isSupremeOnInForeground = MutableStateFlow(false)
    val isSupremeOnInForeground: StateFlow<Boolean> = _isSupremeOnInForeground.asStateFlow()

    @Volatile
    var accessibilityActiveWindowPkg: String? = null
        private set

    @Volatile
    var accessibilityResolvedAtMs: Long = 0L
        private set

    private val _foregroundChangeEvent = MutableSharedFlow<Pair<String, Long>>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val foregroundChangeEvent: SharedFlow<Pair<String, Long>> = _foregroundChangeEvent.asSharedFlow()

    /**
     * Direct in-process read-only refresh hook registered by SupremeMonitoringService.
     * Avoids Binder/FGS intent latency or OS throttling when the user taps Refresh or Auto-Refresh ticks.
     */
    @Volatile
    var readOnlyRefreshHandler: (suspend () -> Unit)? = null

    /**
     * Pre-backup quiesce hook registered by SupremeMonitoringService.
     * Terminates all active sessions/tracking, runs final aggregation, and executes the snapshot block while paused.
     */
    @Volatile
    var backupQuiesceHandler: (suspend (suspend (cutoffMs: Long) -> Unit) -> Unit)? = null

    /**
     * Post/during-restore quiesce hook registered by SupremeMonitoringService.
     * Flushes active sessions up to cutoffMs, executes the atomic restore merge while writers
     * are paused, reloads settings & committed caches, and resumes tracking seamlessly.
     */
    @Volatile
    var restoreQuiesceHandler: (suspend (suspend (cutoffMs: Long) -> Unit) -> Unit)? = null

    /**
     * Direct in-process reset hook registered by SupremeMonitoringService.
     * Invoked when the user deletes history so stale in-memory screen-on, foreground,
     * and battery session accumulators never bleed back into Measured totals after delete.
     */
    @Volatile
    var historyResetHandler: (suspend (category: String, loDate: String, hiDate: String, nowMs: Long) -> Unit)? = null

    fun resetLiveCountersForDelete(todayDate: String, resetScreenTime: Boolean, resetAppUsage: Boolean, resetBattery: Boolean) {
        if (resetScreenTime) {
            _todayScreenOnMs.value = 0L
            _liveOpenHourlyScreenOnMs.value = List(24) { 0L }
            _todayCounters.value = _todayCounters.value.copy(
                localDate = todayDate,
                screenOnMs = 0L
            )
        }
        if (resetAppUsage) {
            _foreground.value = _foreground.value.copy(
                activeSessionElapsedMs = 0L,
                activeSessionMah = 0.0,
                activeSessionEnergyJ = 0.0,
                currentAppTodayMah = 0.0,
                currentAppTodayEnergyJ = 0.0,
                currentAppTodayFgMs = 0L,
                currentAppTodayOnBatteryMs = 0L,
                currentAppTodaySampleCount = 0,
                currentAppTodayAvgPowerW = null,
                currentAppAvgPower1mW = null,
                currentAppAvgPower5mW = null
            )
            _todayCounters.value = _todayCounters.value.copy(
                localDate = todayDate,
                totalAppAttributedMah = 0.0,
                totalAppAttributedEnergyJ = 0.0,
                totalAppOnBatteryMs = 0L,
                allAppAvgPowerW = null
            )
            _todayAllAppAvgPowerW.value = null
        }
        if (resetBattery) {
            _todayScreenOnMah.value = null
            _battery.value = _battery.value.copy(
                activeSessionDeltaMah = null,
                activeSessionEnergyJ = null,
                activeSessionDurationMs = 0L
            )
            _dischargeLedger.value = DischargePowerLedger()
            _todayCounters.value = _todayCounters.value.copy(
                localDate = todayDate,
                screenOnMah = null,
                screenOnEnergyJ = 0.0,
                screenOnCoveredMs = 0L,
                screenOnValidIntervals = 0,
                totalDischargeMah = null,
                totalDischargeEnergyJ = 0.0
            )
        }
    }

    /**
     * Direct in-process preview hook for the compact relative mobile data warning side overlay.
     */
    @Volatile
    var mobileWarningPreviewHandler: ((stepDeltaBytes: Long, cycleUsedBytes: Long, todayMobileBytes: Long, remainingBytes: Long, side: String) -> Boolean)? = null

    fun updateBattery(snapshot: LiveBatterySnapshot) {
        _battery.value = snapshot
    }

    fun updateForeground(snapshot: LiveForegroundSnapshot) {
        _foreground.value = snapshot
    }

    private val imeFocusMsByPkg = ConcurrentHashMap<String, Long>()

    @Volatile
    private var lastImePulseMs: Long = 0L

    fun setAccessibilityResolution(packageName: String?, timestampMs: Long) {
        accessibilityActiveWindowPkg = packageName
        accessibilityResolvedAtMs = if (packageName != null) timestampMs else 0L
    }

    fun recordImeActivity(focusedPackage: String?, timestampMs: Long) {
        val pkg = focusedPackage?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val prev = lastImePulseMs
        val delta = if (prev in 1L until timestampMs) {
            (timestampMs - prev).coerceIn(100L, 2_000L)
        } else {
            500L
        }
        lastImePulseMs = timestampMs
        imeFocusMsByPkg[pkg] = (imeFocusMsByPkg[pkg] ?: 0L) + delta
    }

    fun consumeImeFocusWeights(): Map<String, Long> {
        if (imeFocusMsByPkg.isEmpty()) return emptyMap()
        val snapshot = LinkedHashMap<String, Long>(imeFocusMsByPkg.size)
        val keys = imeFocusMsByPkg.keys.toList()
        for (k in keys) {
            val v = imeFocusMsByPkg.remove(k)
            if (v != null && v > 0L) {
                snapshot[k] = v
            }
        }
        return snapshot
    }

    fun emitForegroundAppChange(packageName: String, timestampMs: Long) {
        _foregroundChangeEvent.tryEmit(packageName to timestampMs)
    }

    fun updateNetwork(snapshot: LiveNetworkSnapshot) {
        _network.value = snapshot
    }

    fun updateMode4(metrics: Mode4SessionMetrics) {
        _mode4.value = metrics
    }

    fun updateDischargeLedger(ledger: DischargePowerLedger) {
        _dischargeLedger.value = ledger
    }

    fun updateTodayCounters(counters: TodayWholeDeviceCounters) {
        _todayCounters.value = counters
        _todayScreenOnMs.value = counters.screenOnMs
        _todayScreenOnMah.value = counters.screenOnMah
        _todayAllAppAvgPowerW.value = counters.allAppAvgPowerW
    }

    fun updateLiveOpenHourlyScreenOn(hourly24: List<Long>) {
        if (hourly24.size == 24) {
            _liveOpenHourlyScreenOnMs.value = hourly24
        }
    }

    fun updateOverlayRuntime(transform: (OverlayRuntimeSnapshot) -> OverlayRuntimeSnapshot) {
        val next = transform(_overlayRuntime.value)
        _overlayRuntime.value = next
        _health.value = _health.value.copy(
            floatingTimerActive = next.timerAttached && next.timerStatus == OverlayStatus.ACTIVE,
            floatingInfoActive = next.infoAttached && next.infoStatus == OverlayStatus.ACTIVE,
            floatingNetInfoActive = next.netInfoAttached && next.netInfoStatus == OverlayStatus.ACTIVE
        )
    }

    fun setSupremeOnInForeground(inForeground: Boolean) {
        _isSupremeOnInForeground.value = inForeground
    }

    fun updateHealth(snapshot: MonitoringHealthSnapshot) {
        val ov = _overlayRuntime.value
        _health.value = snapshot.copy(
            floatingTimerActive = ov.timerAttached && ov.timerStatus == OverlayStatus.ACTIVE,
            floatingInfoActive = ov.infoAttached && ov.infoStatus == OverlayStatus.ACTIVE,
            floatingNetInfoActive = ov.netInfoAttached && ov.netInfoStatus == OverlayStatus.ACTIVE
        )
    }

    fun updateTodaySummaryCounters(screenOnMs: Long, screenOnMah: Double?, allAppAvgPowerW: Double?) {
        _todayScreenOnMs.value = screenOnMs
        _todayScreenOnMah.value = screenOnMah
        _todayAllAppAvgPowerW.value = allAppAvgPowerW
        _todayCounters.value = _todayCounters.value.copy(
            screenOnMs = screenOnMs,
            screenOnMah = screenOnMah,
            allAppAvgPowerW = allAppAvgPowerW
        )
    }
}
