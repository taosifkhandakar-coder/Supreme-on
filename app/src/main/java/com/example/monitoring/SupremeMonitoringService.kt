package com.example.monitoring

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.room.withTransaction
import com.example.MainActivity
import com.example.R
import com.example.SupremeOnApplication
import com.example.data.db.BatteryHealthRecordEntity
import com.example.data.db.BatterySessionCheckpointEntity
import com.example.data.db.BatterySessionEntity
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.MonitoringEventEntity
import com.example.data.db.PowerSources
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.SessionTypes
import com.example.data.prefs.SupremeSettings
import com.example.domain.BatteryMathEngine
import com.example.domain.DischargePowerLedger
import com.example.domain.IncrementalBatteryReducer
import com.example.domain.MobileDataCycleEngine
import com.example.domain.RollingEnergyInterval
import com.example.domain.SessionContinuityEngine
import com.example.domain.TimeAndFormatUtils
import com.example.overlay.FloatingNetActivityIndicatorController
import com.example.overlay.MobileDataWarningOverlayController
import java.util.ArrayDeque
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs

class SupremeMonitoringService : Service() {

    companion object {
        const val CHANNEL_MONITOR = "supreme_on_monitor"
        const val CHANNEL_ALERTS = "supreme_on_alerts"
        const val NOTIF_ID_MONITOR = 1001
        const val NOTIF_ID_TEMP_ALERT = 1002
        const val ACTION_TRIGGER_SYNC = "com.example.action.TRIGGER_SYNC"
        const val ACTION_REFRESH_READONLY = "com.example.action.REFRESH_READONLY"
        const val MAX_TAIL_SAMPLES = 16

        fun start(context: Context) {
            val intent = Intent(context, SupremeMonitoringService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        /**
         * Requests a strictly read-only UI snapshot refresh (never inserts samples or alters stored history).
         */
        fun requestReadOnlyRefresh(context: Context) {
            val intent = Intent(context, SupremeMonitoringService::class.java).apply {
                action = ACTION_REFRESH_READONLY
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                try {
                    context.startService(intent)
                } catch (_: Exception) {
                }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stateMutex = Mutex()

    private lateinit var appContainer: com.example.AppContainer
    private lateinit var usbController: UsbMonitorController
    private lateinit var mobileWarningOverlay: MobileDataWarningOverlayController
    private lateinit var floatingNetActivity: FloatingNetActivityIndicatorController

    private var currentSettings: SupremeSettings = SupremeSettings()
    private var samplingJob: Job? = null
    private var maintenanceJob: Job? = null
    private var liveTickerJob: Job? = null
    private var powerModeNetJob: Job? = null

    // Cached committed DB totals for today (reloaded on aggregation/day-change, avoiding DB queries every second)
    private var cachedTodayDate: String = ""
    private var cachedTodayCommittedScreenOnMs: Long = 0L
    private var cachedTodayCommittedAppFgMs: Long = 0L
    private var cachedTodayCommittedAppOnBatMs: Long = 0L
    private var cachedTodayCommittedAppMah: Double = 0.0
    private var cachedTodayCommittedAppEnergyJ: Double = 0.0
    private var cachedTodayCommittedDevDischargeMah: Double = 0.0
    private var cachedTodayCommittedDevTotalEnergyJ: Double = 0.0
    private var cachedCurAppCommittedFgMs: Long = 0L
    private var cachedCurAppCommittedOnBatMs: Long = 0L
    private var cachedCurAppCommittedMah: Double = 0.0
    private var cachedCurAppCommittedEnergyJ: Double = 0.0
    private var cachedCurAppCommittedSamples: Int = 0
    private var cachedCurAppPkg: String? = null

    // Live today whole-device screen-on energy ledger (resets cleanly on local midnight)
    private var todayWholeDeviceDate: String = ""
    private var todayScreenOnEnergyJ: Double = 0.0
    private var todayScreenOnCoveredMs: Long = 0L
    private var todayScreenOnValidIntervals: Int = 0
    private var todayLiveDischargeMah: Double = 0.0
    private var todayLiveDischargeEnergyJ: Double = 0.0

    // Rolling 6-minute in-memory energy ring buffer for 1m & 5m overlap-weighted power windows
    private val rollingIntervals = ArrayDeque<RollingEnergyInterval>()

    // Separate strict Mode 3 discharge-session power ledger (1 ms .. 10,000 ms consecutive intervals only)
    private var dischargePowerLedger = DischargePowerLedger()

    // Screen-on / Screen-off boundary tracking
    private var isScreenOn: Boolean = true
    private var screenStateStartMs: Long = 0L
    private var lastScreenOffAccountedMs: Long = 0L
    private var screenOffStartChargeUah: Long? = null
    private var screenOffStartLevelPct: Int? = null
    private var screenOffHadCharging: Boolean = false

    // Single-application foreground interval tracking
    private var activeFgPackage: String? = null
    private var activeFgStartMs: Long = 0L
    private var activeFgOnBatteryMs: Long = 0L
    private var activeFgChargingMs: Long = 0L
    private var activeFgMah: Double = 0.0
    private var activeFgEnergyJ: Double = 0.0
    private var activeFgSampleCount: Int = 0
    private var lastFgTickMs: Long = 0L
    private var lastClosedFgEndMs: Long = 0L

    // Live battery session tracking with segment-isolated continuity accumulators (Fix 3)
    // and bounded tail buffer + Room v8 incremental checkpoint (replaces unbounded sample list).
    private var activeSession: BatterySessionEntity? = null
    private val activeSessionTailSamples = ArrayDeque<RawBatterySampleEntity>(MAX_TAIL_SAMPLES)
    private var activeSessionCheckpoint: BatterySessionCheckpointEntity? = null
    private var segmentStartMs: Long = 0L
    private var segmentBaseDurationMs: Long = 0L
    private var segmentStartChargeMah: Double? = null
    private var segmentBaseDeltaMah: Double? = null
    private var activeSessionStartChargeUah: Long? = null
    private var lastSampleTimestampMs: Long = 0L
    private var lastSamplePowerW: Double? = null
    private var lastSampleCurrentMicroAmps: Long? = null
    private var lastSampleChargeUah: Long? = null
    private var lastTempAlertMs: Long = 0L
    private var lastNetworkSyncMs: Long = 0L
    private var lastNetworkSyncedDate: String = ""
    private var lastUsageEventsReconcileMs: Long = 0L
    private var lastTrueBatteryCollectMs: Long = 0L
    private var lastKnownUsageAccessGranted: Boolean = false
    private var lastAutoRecoveryMs: Long = 0L

    private var chargingWakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var lastBroadcastPowerSource: String? = null

    @Volatile
    private var lastBroadcastDirection: String? = null

    @Volatile
    private var startupRecovered: Boolean = false

    @Volatile
    private var receiversRegistered: Boolean = false

    @Volatile
    private var lastExplicitPowerBroadcastMs: Long = 0L

    @Volatile
    private var isBackupQuiescing: Boolean = false

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (isBackupQuiescing) return
            val now = System.currentTimeMillis()
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    serviceScope.launch { handleScreenOff(now) }
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    serviceScope.launch { handleScreenOn(now) }
                }
                Intent.ACTION_POWER_CONNECTED -> {
                    lastExplicitPowerBroadcastMs = now
                    lastBroadcastDirection = SessionTypes.CHARGING
                    updateChargingWakeLock(onCharge = true)
                    serviceScope.launch {
                        collectBatterySample(
                            now = now,
                            forceEvent = true,
                            broadcastDirectionHint = SessionTypes.CHARGING
                        )
                        // Keep all background services active while charging (screen ON or OFF)
                        syncPowerSavingMode(isOnCharge = true, delayFirstSample = !isScreenOn)
                        // Re-read after OEM sticky-intent settle delay to capture true powerSource & current
                        delay(900L)
                        collectBatterySample(System.currentTimeMillis(), forceEvent = true)
                        syncPowerSavingMode(isOnCharge = isDeviceCurrentlyOnCharge())
                    }
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    lastExplicitPowerBroadcastMs = now
                    lastBroadcastDirection = SessionTypes.DISCHARGING
                    serviceScope.launch {
                        collectBatterySample(
                            now = now,
                            forceEvent = true,
                            broadcastDirectionHint = SessionTypes.DISCHARGING
                        )
                        delay(900L)
                        collectBatterySample(System.currentTimeMillis(), forceEvent = true)
                        // Pause all background services only if screen is still OFF and device is now on battery
                        syncPowerSavingMode(isOnCharge = isDeviceCurrentlyOnCharge())
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    if (!startupRecovered || (now - lastExplicitPowerBroadcastMs) < 900L) {
                        return
                    }
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                    val src = mapPluggedToPowerSource(plugged)
                    val dir = SessionContinuityEngine.resolveChargingDirection(
                        batteryStatus = status,
                        powerSource = src,
                        currentSessionType = activeSession?.sessionType
                    )
                    // Only trigger an immediate collection if charging direction or power source changed
                    // (catches plug/unplug instantaneously even when screen is OFF, with zero polling waste)
                    if (dir != lastBroadcastDirection || src != lastBroadcastPowerSource) {
                        lastBroadcastDirection = dir
                        lastBroadcastPowerSource = src
                        serviceScope.launch {
                            collectBatterySample(now, forceEvent = true)
                            syncPowerSavingMode(isOnCharge = isDeviceCurrentlyOnCharge())
                        }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = extractUsbDevice(intent)
                    if (device != null && currentSettings.usbMonitoringEnabled) {
                        serviceScope.launch { usbController.onUsbDeviceAttached(device, now) }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = extractUsbDevice(intent)
                    if (device != null && currentSettings.usbMonitoringEnabled) {
                        serviceScope.launch { usbController.onUsbDeviceDetached(device, now) }
                    }
                }
            }
        }
    }

    private fun mapPluggedToPowerSource(plugged: Int): String = when {
        (plugged and BatteryManager.BATTERY_PLUGGED_AC) != 0 -> PowerSources.AC
        (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0 -> PowerSources.USB
        (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 -> PowerSources.WIRELESS
        plugged != 0 -> PowerSources.OTHER
        else -> PowerSources.BATTERY
    }

    @Suppress("DEPRECATION")
    private fun extractUsbDevice(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    override fun onCreate() {
        super.onCreate()
        appContainer = (application as SupremeOnApplication).container
        usbController = UsbMonitorController(this, appContainer.database)
        mobileWarningOverlay = MobileDataWarningOverlayController(this)
        floatingNetActivity = FloatingNetActivityIndicatorController(
            context = this,
            statsReader = appContainer.networkAndUsageReader,
            advancedNetworkMonitor = appContainer.advancedNetworkMonitor,
            telemetryBus = appContainer.telemetryBus
        )

        createNotificationChannels()
        startForegroundCompat()

        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        isScreenOn = pm?.isInteractive ?: true
        screenStateStartMs = System.currentTimeMillis()
        lastScreenOffAccountedMs = if (isScreenOn) 0L else screenStateStartMs
        lastUsageEventsReconcileMs = 0L
        chargingWakeLock = pm?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SupremeON:ChargingTelemetryWakeLock"
        )?.apply {
            setReferenceCounted(false)
        }

        // Register direct in-process read-only refresh callback (immune to FGS Intent delays)
        appContainer.telemetryBus.readOnlyRefreshHandler = {
            performReadOnlySnapshotRefresh()
        }
        appContainer.telemetryBus.backupQuiesceHandler = { snapshotBlock ->
            performBackupQuiesceAndSnapshot(snapshotBlock, reloadSettingsOnResume = false)
        }
        appContainer.telemetryBus.restoreQuiesceHandler = { restoreBlock ->
            performBackupQuiesceAndSnapshot(restoreBlock, reloadSettingsOnResume = true)
        }
        appContainer.telemetryBus.historyResetHandler = { category, loDate, hiDate, resetNow ->
            resetInMemoryStateAfterDelete(category, loDate, hiDate, resetNow)
        }
        appContainer.telemetryBus.mobileWarningPreviewHandler = { deltaBytes, cycleUsed, todayMobile, remaining, side ->
            mobileWarningOverlay.show(
                stepDeltaBytes = deltaBytes,
                cycleUsedBytes = cycleUsed,
                todayMobileBytes = todayMobile,
                remainingBytes = remaining,
                side = side
            )
        }

        serviceScope.launch {
            runCatching { appContainer.settingsStore.ensureInstallTimestamp() }
            currentSettings = runCatching { appContainer.settingsStore.getCurrent() }
                .getOrDefault(SupremeSettings())

            // Reconcile USB devices on startup (marks any disconnected devices as estimated)
            if (currentSettings.usbMonitoringEnabled) {
                runCatching { usbController.reconcileConnectedDevices() }
            }

            // CRITICAL: Strictly recover/evaluate interrupted sessions BEFORE registering sticky
            // battery receivers or starting sampling loops so no early sample can race ahead and split a session.
            runCatching { recoverInterruptedSessionsOnStartup() }
            runCatching { repairCorruptedChargingSessions() }
            runCatching {
                appContainer.advancedNetworkMonitor.setRetentionDays(currentSettings.liveNetworkRetentionDays)
                appContainer.advancedNetworkMonitor.recoverOnStartupTransports(
                    wifiEnabled = currentSettings.networkMonitorWifiEnabled,
                    mobileEnabled = currentSettings.networkMonitorMobileEnabled,
                    intervalSec = currentSettings.advancedNetworkSpeedIntervalSec,
                    initialViewFilter = com.example.domain.NetworkViewFilter.fromKey(currentSettings.networkViewFilter)
                )
            }

            // Repair any legacy corrupted hourly buckets (> 60m/hr double-aggregation or 2x mAh inflation)
            runCatching { appContainer.aggregationEngine.sanitizeCorruptedHourlyAggregates() }
            runCatching { appContainer.trueBatteryCollector.sanitizeCorruptedRecords() }

            // Hydrate persisted Mode 4 normalized meter state if active
            if (currentSettings.timerMode4Active && currentSettings.timerMahMeterEnabled) {
                val todayStr = TimeAndFormatUtils.todayLocalDate()
                val sameDay = currentSettings.timerMode4BaselineDate == todayStr
                appContainer.telemetryBus.updateMode4(
                    Mode4SessionMetrics(
                        active = true,
                        startedAtEpochMs = currentSettings.timerMode4StartEpochMs,
                        baselineDate = todayStr,
                        baselineSotMs = if (sameDay) currentSettings.timerMode4BaselineSotMs else 0L,
                        baselineAppMah = if (sameDay) currentSettings.timerMode4BaselineAppMah else 0.0,
                        baselineAppEnergyJ = if (sameDay) currentSettings.timerMode4BaselineAppEnergyJ else 0.0,
                        baselineAppDurationMs = if (sameDay) currentSettings.timerMode4BaselineAppDurationMs else 0L
                    )
                )
            }

            // Register receivers ONLY after startup continuity recovery has established activeSession
            registerReceivers()
            runCatching { appContainer.shizukuClient.registerListeners() }

            // Initial immediate sample & live foreground detection so UI has real readings instantly
            val initNow = System.currentTimeMillis()
            runCatching { collectBatterySample(initNow, forceEvent = true) }
            runCatching { syncLiveForegroundApp(initNow) }
            runCatching { refreshNetworkAndTodayCounters() }
            runCatching {
                // A2: Run post-restart reconciliation even when Accessibility is enabled (gap-only & idempotent)
                reconcileUsageEventsIfRestricted(forceEvenWithAccessibility = true)
            }
            // Part B: Automatic startup screen-time recovery (non-blocking, runs under aggregation lock)
            lastKnownUsageAccessGranted = PermissionChecker.hasUsageAccess(this@SupremeMonitoringService)
            if (lastKnownUsageAccessGranted) {
                launch {
                    runCatching {
                        appContainer.screenTimeRecoveryEngine.runRecovery(reason = "startup")
                        lastAutoRecoveryMs = System.currentTimeMillis()
                    }
                }
            }
            if (currentSettings.trueBatteryEnabled) {
                runCatching {
                    appContainer.trueBatteryCollector.collectDeltaTick(initNow)
                    lastTrueBatteryCollectMs = initNow
                }
            }
            runCatching { publishHealthStatus() }

            // Start or pause background loops based on current screen & charging state
            syncPowerSavingMode(isOnCharge = isDeviceCurrentlyOnCharge())

            // Observe settings changes
            launch {
                appContainer.settingsStore.settingsFlow.collectLatest { updated ->
                    val samplingChanged = updated.batterySamplingIntervalSec != currentSettings.batterySamplingIntervalSec ||
                        updated.adaptiveLowPowerSampling != currentSettings.adaptiveLowPowerSampling ||
                        updated.batteryMonitoringEnabled != currentSettings.batteryMonitoringEnabled
                    currentSettings = updated
                    appContainer.advancedNetworkMonitor.configureTransports(
                        wifiEnabled = updated.networkMonitorWifiEnabled,
                        mobileEnabled = updated.networkMonitorMobileEnabled,
                        intervalSec = updated.advancedNetworkSpeedIntervalSec,
                        floatingOverlayPreview = updated.floatingNetInfoEnabled
                    )
                    appContainer.advancedNetworkMonitor.setRetentionDays(updated.liveNetworkRetentionDays)
                    appContainer.advancedNetworkMonitor.setViewFilter(
                        com.example.domain.NetworkViewFilter.fromKey(updated.networkViewFilter)
                    )
                    if (::floatingNetActivity.isInitialized) {
                        floatingNetActivity.configure(
                            enabled = updated.floatingNetActivityEnabled,
                            intervalSec = updated.floatingNetActivityIntervalSec,
                            isScreenOn = isScreenOn,
                            styleKey = updated.floatingNetActivityStyle,
                            metricsCsv = updated.floatingNetActivityMetricsCsv,
                            metricIntervalsCsv = updated.floatingNetActivityMetricIntervalsCsv,
                            wifiMonitorEnabled = updated.networkMonitorWifiEnabled,
                            mobileMonitorEnabled = updated.networkMonitorMobileEnabled
                        )
                    }
                    publishHealthStatus()
                    if (samplingChanged) {
                        if (isScreenOn || isDeviceCurrentlyOnCharge()) {
                            restartSamplingLoop()
                        } else {
                            syncPowerSavingMode(isOnCharge = false)
                        }
                    }
                }
            }

            // Observe foreground app changes from AccessibilityService & Activity lifecycle sequentially
            // (MUST use collect — never collectLatest — so rapid window events cannot cancel an in-flight session commit)
            launch {
                appContainer.telemetryBus.foregroundChangeEvent.collect { ev ->
                    if (!isBackupQuiescing && currentSettings.foregroundTrackingEnabled) {
                        runCatching { handleForegroundTransition(ev.first, ev.second) }
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TRIGGER_SYNC -> {
                serviceScope.launch {
                    val syncNow = System.currentTimeMillis()
                    collectBatterySample(syncNow, forceEvent = true)
                    refreshNetworkAndTodayCounters(forceNetworkRead = true)
                    appContainer.aggregationEngine.runAggregation()
                    if (currentSettings.trueBatteryEnabled) {
                        runCatching {
                            if (appContainer.trueBatteryCollector.collectDeltaTick(syncNow)) {
                                lastTrueBatteryCollectMs = syncNow
                            }
                        }
                    }
                    reloadTodayCommittedCache()
                    publishLiveCountersTick(System.currentTimeMillis())
                    publishHealthStatus()
                }
            }
            ACTION_REFRESH_READONLY -> {
                serviceScope.launch {
                    performReadOnlySnapshotRefresh()
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (currentSettings.autoRecoveryEnabled) {
            serviceScope.launch {
                appContainer.database.monitoringEventDao().insert(
                    MonitoringEventEntity(
                        timestamp = System.currentTimeMillis(),
                        category = "RECOVERY",
                        status = "OK",
                        message = "App task removed from recents; background telemetry service remains active."
                    )
                )
            }
        }
    }

    override fun onDestroy() {
        releaseChargingWakeLock()
        if (receiversRegistered) {
            receiversRegistered = false
            try {
                unregisterReceiver(systemReceiver)
            } catch (_: Exception) {
            }
        }
        val bus = appContainer.telemetryBus
        bus.readOnlyRefreshHandler = null
        bus.backupQuiesceHandler = null
        bus.restoreQuiesceHandler = null
        bus.mobileWarningPreviewHandler = null
        if (::mobileWarningOverlay.isInitialized) {
            mobileWarningOverlay.dismiss()
        }
        if (::floatingNetActivity.isInitialized) {
            floatingNetActivity.dispose()
        }
        runCatching { appContainer.shizukuClient.unregisterListeners() }
        bus.updateHealth(bus.health.value.copy(serviceRunning = false))
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::floatingNetActivity.isInitialized) {
            floatingNetActivity.onConfigurationChanged()
        }
    }

    private fun startForegroundCompat() {
        val notification = buildMonitorNotification("Monitoring battery, screen time & device telemetry")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID_MONITOR,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID_MONITOR, notification)
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val monChannel = NotificationChannel(
                CHANNEL_MONITOR,
                getString(R.string.notif_channel_monitor_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_monitor_desc)
                setShowBadge(false)
            }
            val alertChannel = NotificationChannel(
                CHANNEL_ALERTS,
                getString(R.string.notif_channel_alerts_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.notif_channel_alerts_desc)
            }
            nm.createNotificationChannel(monChannel)
            nm.createNotificationChannel(alertChannel)
        }
    }

    private fun buildMonitorNotification(contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_supreme_on)
            .setContentTitle("Supreme ON Active")
            .setContentText(contentText)
            .setContentIntent(pi)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    private fun registerReceivers() {
        if (receiversRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(systemReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(systemReceiver, filter)
        }
        receiversRegistered = true
    }

    /**
     * Startup recovery for battery sessions & external power events after app close / service restart:
     * Enforces the exact 120-second continuity rule using each session's true last-observed timestamp
     * (never inflating duration across an unobserved app-closed gap and never falsely resuming > 120s).
     */
    private suspend fun recoverInterruptedSessionsOnStartup() = stateMutex.withLock {
        if (!startupRecovered) {
            recoverInterruptedSessionsLocked(System.currentTimeMillis())
        }
    }

    private suspend fun recoverInterruptedSessionsLocked(nowInit: Long) {
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        val screenCurrentlyOn = pm?.isInteractive ?: true
        val cp = runCatching {
            appContainer.settingsStore.readOpenTrackingCheckpoints()
        }.getOrDefault(com.example.data.prefs.SettingsStore.OpenTrackingCheckpoints())
        val savedCursor = runCatching {
            appContainer.settingsStore.readLastUsageEventsReconcileMs()
        }.getOrDefault(0L)
        if (savedCursor > 0L) {
            lastUsageEventsReconcileMs = savedCursor
        }

        // A3: Recover interrupted open foreground app session using gap-only insert (never inventing energy/charge state)
        if (cp.fgPackage.isNotBlank() && cp.fgStartMs > 0L && cp.fgAliveMs > cp.fgStartMs && currentSettings.foregroundTrackingEnabled) {
            val boundedFgEnd = minOf(cp.fgAliveMs, nowInit)
            if (boundedFgEnd - cp.fgStartMs >= 500L) {
                runCatching {
                    appContainer.database.usageDao().insertForegroundSessionGapOnly(
                        RawForegroundSessionEntity(
                            packageName = cp.fgPackage,
                            startTime = cp.fgStartMs,
                            endTime = boundedFgEnd,
                            localDate = TimeAndFormatUtils.formatLocalDate(cp.fgStartMs),
                            hourStartEpoch = TimeAndFormatUtils.startOfLocalHour(cp.fgStartMs),
                            onBatteryDurationMs = 0L,
                            chargingDurationMs = 0L,
                            attributedMah = null,
                            attributedEnergyJ = null,
                            sampleCount = 0,
                            measurementQuality = MeasurementQuality.PARTIAL,
                            isAggregated = false
                        )
                    )
                }
            }
        }

        if (cp.screenStartMs > 0L && cp.screenAliveMs > cp.screenStartMs && currentSettings.screenTimeTrackingEnabled) {
            val boundedEnd = minOf(cp.screenAliveMs, nowInit)
            if (boundedEnd - cp.screenStartMs >= 1_000L) {
                runCatching {
                    appContainer.database.usageDao().insertScreenSessionGapOnly(
                        RawScreenSessionEntity(
                            type = SessionTypes.SCREEN_ON,
                            startTime = cp.screenStartMs,
                            endTime = boundedEnd,
                            localDate = TimeAndFormatUtils.formatLocalDate(cp.screenStartMs),
                            startChargeUah = null,
                            endChargeUah = null,
                            startLevelPct = null,
                            endLevelPct = null,
                            hadChargingInterruption = false,
                            deviceDischargeMah = null,
                            deviceEnergyJ = null,
                            quality = MeasurementQuality.MEASURED,
                            isAggregated = false
                        )
                    )
                }
            }
        }
        isScreenOn = screenCurrentlyOn
        screenStateStartMs = nowInit
        lastScreenOffAccountedMs = if (screenCurrentlyOn) 0L else nowInit
        runCatching {
            appContainer.settingsStore.updateOpenTrackingCheckpoints(
                screenStartMs = if (screenCurrentlyOn) nowInit else 0L,
                screenAliveMs = if (screenCurrentlyOn) nowInit else 0L,
                fgPackage = null,
                fgStartMs = 0L,
                fgAliveMs = 0L
            )
        }
        appContainer.telemetryBus.updateForeground(
            appContainer.telemetryBus.foreground.value.copy(isScreenOn = screenCurrentlyOn)
        )

        val r0 = readHardwareBattery(nowInit)
        if (!screenCurrentlyOn) {
            screenOffStartChargeUah = r0.chargeCounterUah
            screenOffStartLevelPct = r0.levelPct
            screenOffHadCharging = r0.isCharging
        } else {
            screenOffStartChargeUah = null
            screenOffStartLevelPct = null
            screenOffHadCharging = false
        }
        val currentDir = SessionContinuityEngine.resolveChargingDirection(
            batteryStatus = r0.statusInt,
            powerSource = r0.powerSource,
            currentMicroAmps = r0.currentMicroAmps
        )
        lastBroadcastDirection = currentDir
        lastBroadcastPowerSource = r0.powerSource

        val batteryDao = appContainer.database.batteryDao()
        val usbDao = appContainer.database.usbAndPowerDao()

        // Reconcile any stale open ExternalPowerEvent if cable was unplugged while app was closed
        val openPower = usbDao.getActiveExternalPowerEvent()
        if (openPower != null && r0.powerSource == PowerSources.BATTERY) {
            val inferredEnd = (openPower.startTime + openPower.durationMs).coerceIn(openPower.startTime, nowInit)
            usbDao.updateExternalPowerEvent(
                openPower.copy(
                    endTime = inferredEnd,
                    durationMs = (inferredEnd - openPower.startTime).coerceAtLeast(0L)
                )
            )
        }

        val allOpen = batteryDao.getAllActiveSessions()
        if (allOpen.isEmpty()) {
            activeSession = null
            startupRecovered = true
            return
        }

        // Clean up any extra older unfinalized sessions (defensive against prior crashes)
        for (extra in allOpen.drop(1)) {
            val extraLastSample = batteryDao.getLatestSampleTimestampForSession(extra.id)
            val extraEnd = SessionContinuityEngine.resolveEffectiveLastTimestampMs(
                startTimeMs = extra.startTime,
                endTimeMs = extra.endTime,
                durationMs = extra.durationMs,
                totalGapMs = extra.totalGapMs,
                latestSampleTimestampMs = extraLastSample,
                nowMs = nowInit
            )
            finalizeBatterySessionLocked(
                session = extra,
                endTimeMs = extraEnd,
                batteryDao = batteryDao,
                overrideFinalDurationMs = extra.durationMs
            )
        }

        val restored = allOpen.first()
        val lastSampleTs = batteryDao.getLatestSampleTimestampForSession(restored.id)
        val lastObservedMs = SessionContinuityEngine.resolveEffectiveLastTimestampMs(
            startTimeMs = restored.startTime,
            endTimeMs = restored.endTime,
            durationMs = restored.durationMs,
            totalGapMs = restored.totalGapMs,
            latestSampleTimestampMs = lastSampleTs,
            nowMs = nowInit
        )

        val recovery = SessionContinuityEngine.evaluateStartupRecovery(
            restoredSessionType = restored.sessionType,
            lastObservedTimestampMs = lastObservedMs,
            currentDirection = currentDir,
            nowMs = nowInit
        )

        if (recovery.action == SessionContinuityEngine.StartupAction.RESUME_UNFINALIZED_IN_PLACE) {
            val updatedRestored = if (recovery.unobservedGapMs > 5_000L) {
                restored.copy(
                    gapCount = restored.gapCount + 1,
                    totalGapMs = restored.totalGapMs + recovery.unobservedGapMs
                ).also { batteryDao.updateSession(it) }
            } else {
                restored
            }
            activeSession = updatedRestored
            activeSessionTailSamples.clear()
            activeSessionCheckpoint = loadOrRebuildCheckpointLocked(updatedRestored, batteryDao, nowInit)
            segmentStartMs = nowInit
            segmentBaseDurationMs = updatedRestored.durationMs
            segmentStartChargeMah = r0.chargeCounterUah?.div(1000.0)
                ?: updatedRestored.finalChargeMah
                ?: updatedRestored.initialChargeMah
            segmentBaseDeltaMah = updatedRestored.deltaMah
            activeSessionStartChargeUah = updatedRestored.initialChargeMah?.times(1000.0)?.toLong() ?: r0.chargeCounterUah
            lastSampleTimestampMs = nowInit
            lastSamplePowerW = null
            lastSampleCurrentMicroAmps = null
            lastSampleChargeUah = r0.chargeCounterUah
            if (!isScreenOn) lastScreenOffAccountedMs = nowInit
            if (updatedRestored.sessionType == SessionTypes.DISCHARGING) {
                dischargePowerLedger = DischargePowerLedger(sessionId = updatedRestored.id)
            }
        } else {
            // Direction changed while closed OR unobserved gap > 120s:
            // Finalize at true lastObservedMs (NEVER nowInit!) so 120s continuity checks stay exact.
            finalizeBatterySessionLocked(
                session = restored,
                endTimeMs = lastObservedMs,
                batteryDao = batteryDao,
                overrideFinalDurationMs = restored.durationMs
            )
            activeSession = null
            activeSessionTailSamples.clear()
            activeSessionCheckpoint = null
        }
        updateChargingWakeLock(currentDir == SessionTypes.CHARGING || r0.powerSource != PowerSources.BATTERY)
        startupRecovered = true
    }

    private fun isDeviceCurrentlyOnCharge(): Boolean {
        val sessCharging = activeSession?.sessionType == SessionTypes.CHARGING
        val bcastCharging = lastBroadcastDirection == SessionTypes.CHARGING
        val extPower = lastBroadcastPowerSource != null && lastBroadcastPowerSource != PowerSources.BATTERY
        return sessCharging || bcastCharging || extPower
    }

    private fun updateChargingWakeLock(onCharge: Boolean) {
        val wl = chargingWakeLock ?: return
        try {
            if (onCharge && currentSettings.batteryMonitoringEnabled) {
                // Acquire/renew 60-minute partial wake lock so CPU & sampling stay active while screen off on charge
                wl.acquire(60 * 60_000L)
            } else if (wl.isHeld) {
                wl.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseChargingWakeLock() {
        try {
            if (chargingWakeLock?.isHeld == true) {
                chargingWakeLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Repairs historical charging sessions whose screen-off mAh / energy were previously cleared
     * by the discharging-only boundary flag (`screenOffMahUnavailable = true`).
     */
    private suspend fun repairCorruptedChargingSessions() {
        val batteryDao = appContainer.database.batteryDao()
        val chargingSessions = batteryDao.getAllBatterySessionsSync()
            .filter { it.sessionType == SessionTypes.CHARGING }
        for (sess in chargingSessions) {
            val needsRepair = sess.screenOffMahUnavailable ||
                sess.boundaryScreenOffMah != null ||
                sess.boundaryScreenOffEnergyJ != null ||
                (sess.screenOffMs > 0L && (sess.screenOffMah == null || sess.screenOffEnergyJ == null))
            if (!needsRepair) continue

            val cleaned = sess.copy(
                boundaryScreenOffMah = null,
                boundaryScreenOffEnergyJ = null,
                screenOffMahUnavailable = false
            )
            val samples = batteryDao.getSamplesForSession(sess.id)
            var nextOnMah = cleaned.screenOnMah
            var nextOffMah = cleaned.screenOffMah
            var nextOnEnergyJ = cleaned.screenOnEnergyJ
            var nextOffEnergyJ = cleaned.screenOffEnergyJ
            var nextOnAvgW = cleaned.screenOnAvgPowerW
            var nextOffAvgW = cleaned.screenOffAvgPowerW
            var nextOnMinW = cleaned.screenOnMinPowerW
            var nextOnMaxW = cleaned.screenOnMaxPowerW
            var nextOffMinW = cleaned.screenOffMinPowerW
            var nextOffMaxW = cleaned.screenOffMaxPowerW

            if (samples.size >= 2) {
                val pb = BatteryMathEngine.computeSessionPowerBreakdown(samples, isCharging = true)
                val (sOnMah, sOffMah) = BatteryMathEngine.resolveSessionBoundaryMahSplit(
                    totalSessionMah = cleaned.deltaMah,
                    sampleScreenOnMah = pb.screenOnMah ?: cleaned.screenOnMah,
                    sampleScreenOffMah = pb.screenOffMah ?: cleaned.screenOffMah,
                    boundaryScreenOffMah = null,
                    screenOffMahUnavailable = false
                )
                nextOnMah = sOnMah ?: nextOnMah
                nextOffMah = sOffMah ?: nextOffMah
                nextOnEnergyJ = pb.screenOnEnergyJ ?: nextOnEnergyJ
                nextOffEnergyJ = pb.screenOffEnergyJ ?: nextOffEnergyJ
                nextOnAvgW = pb.screenOnAvgW ?: nextOnAvgW
                nextOffAvgW = pb.screenOffAvgW ?: nextOffAvgW
                nextOnMinW = pb.screenOnMinW ?: nextOnMinW
                nextOnMaxW = pb.screenOnMaxW ?: nextOnMaxW
                nextOffMinW = pb.screenOffMinW ?: nextOffMinW
                nextOffMaxW = pb.screenOffMaxW ?: nextOffMaxW
            }

            if (cleaned.screenOffMs > 0L && (nextOffMah == null || nextOffEnergyJ == null)) {
                val split = BatteryMathEngine.computeSessionScreenSplit(
                    cleaned.copy(
                        screenOnMah = nextOnMah,
                        screenOffMah = nextOffMah,
                        screenOnEnergyJ = nextOnEnergyJ,
                        screenOffEnergyJ = nextOffEnergyJ,
                        screenOnAvgPowerW = nextOnAvgW,
                        screenOffAvgPowerW = nextOffAvgW
                    ),
                    designCapacityMah = currentSettings.designCapacityMah
                )
                if (nextOnMah == null) nextOnMah = split.screenOnMah
                if (nextOffMah == null) nextOffMah = split.screenOffMah
                if (nextOnEnergyJ == null) nextOnEnergyJ = split.screenOnEnergyJ
                if (nextOffEnergyJ == null) nextOffEnergyJ = split.screenOffEnergyJ
            }

            val repaired = cleaned.copy(
                screenOnMah = nextOnMah,
                screenOffMah = nextOffMah,
                screenOnEnergyJ = nextOnEnergyJ,
                screenOffEnergyJ = nextOffEnergyJ,
                screenOnAvgPowerW = nextOnAvgW,
                screenOffAvgPowerW = nextOffAvgW,
                screenOnMinPowerW = nextOnMinW,
                screenOnMaxPowerW = nextOnMaxW,
                screenOffMinPowerW = nextOffMinW,
                screenOffMaxPowerW = nextOffMaxW
            )
            if (repaired != sess) {
                batteryDao.updateSession(repaired)
            }
        }
    }

    /**
     * Enforces the battery-saving background execution policy:
     * - Screen OFF & NOT charging: pause all repeating loops and network monitoring to save battery.
     * - Screen ON OR charging (screen ON or OFF): keep all monitoring services active and wake lock renewed.
     */
    private fun syncPowerSavingMode(
        isOnCharge: Boolean,
        delayFirstSample: Boolean = false
    ) {
        if (isBackupQuiescing) return
        val shouldPause = !isScreenOn && !isOnCharge
        if (shouldPause) {
            samplingJob?.cancel()
            samplingJob = null
            liveTickerJob?.cancel()
            liveTickerJob = null
            maintenanceJob?.cancel()
            maintenanceJob = null
            releaseChargingWakeLock()
            powerModeNetJob?.cancel()
            powerModeNetJob = serviceScope.launch {
                runCatching { appContainer.advancedNetworkMonitor.setScreenOffPaused(true) }
            }
        } else {
            powerModeNetJob?.cancel()
            powerModeNetJob = serviceScope.launch {
                runCatching { appContainer.advancedNetworkMonitor.setScreenOffPaused(false) }
            }
            updateChargingWakeLock(isOnCharge)
            if (samplingJob?.isActive != true || delayFirstSample) {
                restartSamplingLoop(delayFirst = delayFirstSample)
            }
            if (liveTickerJob?.isActive != true) {
                startLiveTickerLoop()
            }
            if (maintenanceJob?.isActive != true) {
                startMaintenanceLoop()
            }
        }
    }

    private fun restartSamplingLoop(delayFirst: Boolean = false) {
        samplingJob?.cancel()
        if (isBackupQuiescing) return
        if (!isScreenOn && !isDeviceCurrentlyOnCharge()) return
        samplingJob = serviceScope.launch {
            if (delayFirst) {
                delay(computeEffectiveSamplingIntervalMs())
            }
            while (isActive && !isBackupQuiescing) {
                val now = System.currentTimeMillis()
                val onCharge = isDeviceCurrentlyOnCharge()
                if (!isScreenOn && !onCharge) {
                    break
                }
                if (onCharge) {
                    updateChargingWakeLock(onCharge = true)
                }
                if (currentSettings.batteryMonitoringEnabled) {
                    collectBatterySample(now, forceEvent = false)
                }
                val intervalMs = computeEffectiveSamplingIntervalMs(onCharge)
                delay(intervalMs)
            }
        }
    }

    private fun computeEffectiveSamplingIntervalMs(onCharge: Boolean = isDeviceCurrentlyOnCharge()): Long {
        val configuredMs = currentSettings.batterySamplingIntervalSec.coerceIn(1, 60) * 1000L
        if (!isScreenOn && !onCharge) {
            return 60_000L // Screen-off on battery: low-power boundary measurement
        }
        return configuredMs
    }

    private fun startLiveTickerLoop() {
        liveTickerJob?.cancel()
        if (isBackupQuiescing) return
        liveTickerJob = serviceScope.launch {
            runCatching { reloadTodayCommittedCache() }
            var tick = 0
            while (isActive && !isBackupQuiescing) {
                try {
                    val now = System.currentTimeMillis()
                    val pm = getSystemService(POWER_SERVICE) as? PowerManager
                    if (pm != null && pm.isInteractive && !isScreenOn) {
                        handleScreenOn(now)
                    } else if (pm != null && !pm.isInteractive && isScreenOn) {
                        // Guard against OEMs (e.g. MIUI/HyperOS) delaying or dropping ACTION_SCREEN_OFF
                        handleScreenOff(now)
                    }
                    val onCharge = isDeviceCurrentlyOnCharge()
                    if (isScreenOn) {
                        // Periodic 2-second foreground reconciliation respecting Accessibility multi-window focus
                        if (tick % 2 == 0) {
                            syncLiveForegroundApp(now)
                        }
                        // Persist uncommitted SCREEN_ON + active foreground app checkpoints in ONE single DataStore edit every 15s (A3/A8)
                        if (tick % 15 == 14 && (screenStateStartMs > 0L || activeFgPackage != null)) {
                            runCatching {
                                appContainer.settingsStore.updateOpenTrackingCheckpoints(
                                    screenStartMs = screenStateStartMs,
                                    screenAliveMs = if (screenStateStartMs > 0L) now else 0L,
                                    fgPackage = activeFgPackage,
                                    fgStartMs = if (activeFgPackage != null) activeFgStartMs else 0L,
                                    fgAliveMs = if (activeFgPackage != null && activeFgStartMs > 0L) now else 0L
                                )
                            }
                        }
                        // Fix 2: flush completed prior hour(s) of the open screen-on span when crossing an hour boundary
                        flushCompletedScreenOnHoursIfCrossed(now)
                    }
                    if (isScreenOn || onCharge) {
                        val todayStr = TimeAndFormatUtils.todayLocalDate(now)
                        if (todayStr != cachedTodayDate) {
                            reloadTodayCommittedCache()
                        }
                        rollTodayAndMode4AtMidnightIfNeeded(todayStr)
                        publishLiveCountersTick(now)
                    }
                } catch (_: Exception) {
                }
                tick++
                delay(1000L)
            }
        }
    }

    /**
     * Authoritative real-time foreground app resolver:
     * 1. When AccessibilityService is connected and resolved a multi-window target (including floating
     *    or split-screen windows over Launcher or Supreme ON), preserve it rather than overwriting it.
     * 2. Only fall back to Supreme ON self-attribution or Android UsageEvents when Accessibility is
     *    not actively holding a focused non-Launcher window.
     */
    private suspend fun syncLiveForegroundApp(now: Long) {
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        if (pm != null && !pm.isInteractive) {
            if (isScreenOn) handleScreenOff(now)
            return
        }
        if (!isScreenOn || !currentSettings.foregroundTrackingEnabled) return

        val bus = appContainer.telemetryBus
        val a11yConnected = bus.foreground.value.accessibilityConnected
        val a11yPkg = bus.accessibilityActiveWindowPkg

        val resolvedPkg = when {
            a11yConnected && !a11yPkg.isNullOrBlank() -> {
                if (InputMethodFilter.isLauncherPackage(this, a11yPkg) && bus.isSupremeOnInForeground.value) {
                    packageName
                } else {
                    a11yPkg
                }
            }
            bus.isSupremeOnInForeground.value -> {
                packageName
            }
            PermissionChecker.hasUsageAccess(this) -> {
                val usagePkg = appContainer.networkAndUsageReader.queryCurrentForegroundPackage(now)
                if (!usagePkg.isNullOrBlank() && !InputMethodFilter.isLauncherPackage(this, usagePkg)) {
                    usagePkg
                } else {
                    a11yPkg ?: usagePkg
                }
            }
            else -> a11yPkg
        }
        if (resolvedPkg.isNullOrBlank()) return
        if (InputMethodFilter.isKeyboardPackage(this, resolvedPkg) ||
            InputMethodFilter.isIgnoredSystemUiPackage(resolvedPkg)
        ) return
        if (resolvedPkg != activeFgPackage) {
            handleForegroundTransition(resolvedPkg, now)
        }
    }

    /**
     * Fix 2: When the screen stays continuously ON across an hour boundary (or midnight),
     * commit the completed previous hour(s) immediately into raw_screen_sessions and advance
     * screenStateStartMs to the start of the current local hour.
     */
    private suspend fun flushCompletedScreenOnHoursIfCrossed(now: Long) {
        if (!isScreenOn || !currentSettings.screenTimeTrackingEnabled || screenStateStartMs <= 0L) return
        val currentHourStart = TimeAndFormatUtils.startOfLocalHour(now)
        if (screenStateStartMs >= currentHourStart) return
        var flushed = false
        stateMutex.withLock {
            if (!isScreenOn || screenStateStartMs >= currentHourStart) return@withLock
            appContainer.database.usageDao().insertRawScreenSession(
                RawScreenSessionEntity(
                    type = SessionTypes.SCREEN_ON,
                    startTime = screenStateStartMs,
                    endTime = currentHourStart,
                    localDate = TimeAndFormatUtils.formatLocalDate(screenStateStartMs),
                    startChargeUah = null,
                    endChargeUah = lastSampleChargeUah,
                    startLevelPct = null,
                    endLevelPct = appContainer.telemetryBus.battery.value.levelPct.takeIf { it >= 0 },
                    hadChargingInterruption = false,
                    deviceDischargeMah = null,
                    deviceEnergyJ = null,
                    quality = MeasurementQuality.MEASURED,
                    isAggregated = false
                )
            )
            screenStateStartMs = currentHourStart
            flushed = true
        }
        if (flushed) {
            runCatching { appContainer.settingsStore.updateOpenScreenOnCheckpoint(screenStateStartMs, now) }
            runCatching { appContainer.aggregationEngine.runAggregation() }
            if (currentSettings.trueBatteryEnabled) {
                runCatching {
                    if (appContainer.trueBatteryCollector.collectDeltaTick(now)) {
                        lastTrueBatteryCollectMs = now
                    }
                }
            }
            runCatching { reloadTodayCommittedCache() }
        }
    }

    private suspend fun rollTodayAndMode4AtMidnightIfNeeded(todayStr: String) {
        if (todayWholeDeviceDate != todayStr) {
            todayWholeDeviceDate = todayStr
            todayScreenOnEnergyJ = 0.0
            todayScreenOnCoveredMs = 0L
            todayScreenOnValidIntervals = 0
            todayLiveDischargeMah = 0.0
            todayLiveDischargeEnergyJ = 0.0
        }
        val m4 = appContainer.telemetryBus.mode4.value
        if (m4.active && m4.baselineDate.isNotEmpty() && m4.baselineDate != todayStr) {
            appContainer.telemetryBus.updateMode4(
                m4.copy(
                    baselineDate = todayStr,
                    baselineSotMs = 0L,
                    baselineAppMah = 0.0,
                    baselineAppEnergyJ = 0.0,
                    baselineAppDurationMs = 0L,
                    deviceScreenOnEnergyJ = 0.0,
                    deviceScreenOnCoveredMs = 0L,
                    deviceScreenOnValidIntervals = 0,
                    consumedMah = 0.0,
                    screenOnMs = 0L,
                    totalEnergyJ = 0.0
                )
            )
            runCatching {
                appContainer.settingsStore.update {
                    it.copy(
                        timerMode4BaselineDate = todayStr,
                        timerMode4BaselineSotMs = 0L,
                        timerMode4BaselineAppMah = 0.0,
                        timerMode4BaselineAppEnergyJ = 0.0,
                        timerMode4BaselineAppDurationMs = 0L
                    )
                }
            }
        }
    }

    private fun startMaintenanceLoop() {
        maintenanceJob?.cancel()
        if (isBackupQuiescing) return
        maintenanceJob = serviceScope.launch {
            var tickCount = 0
            while (isActive && !isBackupQuiescing) {
                delay(15_000L) // Every 15s while screen ON or charging
                if (isBackupQuiescing) break
                val onCharge = isDeviceCurrentlyOnCharge()
                if (!isScreenOn && !onCharge) break
                if (onCharge) {
                    updateChargingWakeLock(onCharge = true)
                }
                tickCount++
                try {
                    val loopNow = System.currentTimeMillis()
                    if (isScreenOn) {
                        reconcileUsageEventsIfRestricted()
                        appContainer.aggregationEngine.runAggregation()
                        refreshNetworkAndTodayCounters(forceNetworkRead = false)
                        reloadTodayCommittedCache()
                        publishLiveCountersTick(loopNow)
                    } else if (onCharge) {
                        publishLiveCountersTick(loopNow)
                    }
                    // Independent 60s True Battery Use delta collection (only while enabled)
                    if (currentSettings.trueBatteryEnabled && loopNow - lastTrueBatteryCollectMs >= 60_000L) {
                        if (appContainer.trueBatteryCollector.collectDeltaTick(loopNow)) {
                            lastTrueBatteryCollectMs = loopNow
                        }
                    }
                    if (tickCount % 12 == 0) { // Every 3 minutes: advance seal watermark (if due) then run retention cleanup
                        val sealTarget = TimeAndFormatUtils.startOfLocalDay(
                            loopNow - com.example.domain.AggregationAndCleanupEngine.RAW_SESSION_RETENTION_MS
                        )
                        val sealAttempt = runCatching {
                            appContainer.aggregationEngine.tryAdvanceSealWatermark(
                                nowMs = loopNow,
                                runRecovery = {
                                    if (!PermissionChecker.hasUsageAccess(this@SupremeMonitoringService)) {
                                        false
                                    } else {
                                        val rec = appContainer.screenTimeRecoveryEngine.runRecovery(
                                            reason = "seal_watermark",
                                            nowMs = loopNow
                                        )
                                        rec.lastError == null
                                    }
                                },
                                runEstimation = {
                                    val est = appContainer.estimationCoordinator.recalculateNow(
                                        reason = "seal_watermark",
                                        forceFull = false
                                    )
                                    est.status != com.example.data.db.EstimationStatuses.ERROR
                                }
                            )
                        }
                        val currentSealedMs = appContainer.settingsStore.getCurrent().sealedUntilEpochMs
                        val maxSafeSessionCutoff = if (sealAttempt.isSuccess && currentSealedMs >= sealTarget) {
                            null
                        } else {
                            currentSealedMs
                        }
                        appContainer.aggregationEngine.runSafe24HourCleanup(
                            nowMs = loopNow,
                            maxSessionCutoffMs = maxSafeSessionCutoff
                        )
                    }
                    if (tickCount % 80 == 0) { // Every ~20 minutes: enforce configured live network history retention (1d–10y)
                        runCatching {
                            appContainer.networkSessionRepository.pruneRollingSevenDayHistory(
                                retentionDays = currentSettings.liveNetworkRetentionDays
                            )
                        }
                    }
                    if (tickCount % 120 == 0 && PermissionChecker.hasUsageAccess(this@SupremeMonitoringService)) {
                        // Every ~30 minutes: low-cost automatic screen-time gap recovery
                        if (loopNow - lastAutoRecoveryMs >= 25 * 60_000L) {
                            lastAutoRecoveryMs = loopNow
                            serviceScope.launch {
                                runCatching {
                                    appContainer.screenTimeRecoveryEngine.runRecovery(reason = "periodic")
                                }
                            }
                        }
                    }
                    publishHealthStatus()
                } catch (_: Exception) {
                }
            }
        }
    }

    /**
     * Reconciles missed foreground app intervals strictly >= installEpochMs from UsageEvents.
     * - Persists cursor in DataStore (A2) so gaps across restarts are repaired even with Accessibility on.
     * - Uses a 2-minute rolling overlap window + gap-only @Transaction inserts (A4) so live data wins.
     * - Never invents charging state, mAh, or energy on reconciled rows (A5).
     */
    private suspend fun reconcileUsageEventsIfRestricted(forceEvenWithAccessibility: Boolean = false) {
        if (!currentSettings.foregroundTrackingEnabled) return
        if (!PermissionChecker.hasUsageAccess(this)) return
        val a11yEnabled = PermissionChecker.isAccessibilityServiceEnabled(this)
        if (!forceEvenWithAccessibility && activeFgPackage != null && a11yEnabled) return
        val now = System.currentTimeMillis()
        val installMs = appContainer.settingsStore.ensureInstallTimestamp()
        val persistedCursor = if (lastUsageEventsReconcileMs > 0L) {
            lastUsageEventsReconcileMs
        } else {
            runCatching { appContainer.settingsStore.readLastUsageEventsReconcileMs() }.getOrDefault(0L)
        }
        // Historical backfill before monitoring started (or after Delete All Complete Data) belongs
        // strictly in Recovered (H), NEVER as PARTIAL rows in Measured (M).
        if (persistedCursor <= 0L) {
            lastUsageEventsReconcileMs = now
            runCatching { appContainer.settingsStore.updateLastUsageEventsReconcileMs(now) }
            return
        }
        val baseSince = persistedCursor
        val overlapMs = 2 * 60_000L
        val since = maxOf(baseSince - overlapMs, installMs)
        if (now - baseSince < 5_000L && !forceEvenWithAccessibility) return

        // Avoid emitting still-open app that is already being tracked live in memory
        val confirmedEndPkg = if (activeFgPackage == null && isScreenOn) {
            appContainer.networkAndUsageReader.queryCurrentForegroundPackage(now)
        } else null
        val snapshot = appContainer.networkAndUsageReader.readUsageRecoverySnapshot(
            sinceMs = since,
            untilMs = now,
            confirmedOpenPackageAtEnd = confirmedEndPkg,
            isScreenOnAtEnd = isScreenOn
        )
        val intervals = snapshot.appIntervals
        val usageDao = appContainer.database.usageDao()

        // A1/A4: In Usage-Access-only mode or post-restart gap, insert strictly uncovered gaps with null energy/charge split
        if (intervals.isNotEmpty() && (!a11yEnabled || forceEvenWithAccessibility || activeFgPackage == null)) {
            for (iv in intervals) {
                val id = appContainer.networkAndUsageReader.resolveAppIdentity(iv.packageName, iv.endTime)
                usageDao.upsertAppIdentity(id)
                usageDao.insertForegroundSessionGapOnly(
                    RawForegroundSessionEntity(
                        packageName = iv.packageName,
                        startTime = iv.startTime,
                        endTime = iv.endTime,
                        localDate = TimeAndFormatUtils.formatLocalDate(iv.startTime),
                        hourStartEpoch = TimeAndFormatUtils.startOfLocalHour(iv.startTime),
                        onBatteryDurationMs = 0L,
                        chargingDurationMs = 0L,
                        attributedMah = null,
                        attributedEnergyJ = null,
                        sampleCount = 0,
                        measurementQuality = MeasurementQuality.PARTIAL,
                        isAggregated = false
                    )
                )
            }
        }
        // Advance persisted cursor safely (leave small margin if an app might still be active without close event)
        val nextCursor = if (intervals.isNotEmpty()) {
            maxOf(baseSince, intervals.maxOf { it.endTime })
        } else {
            maxOf(baseSince, now - if (a11yEnabled) 15_000L else 0L)
        }
        lastUsageEventsReconcileMs = nextCursor
        runCatching { appContainer.settingsStore.updateLastUsageEventsReconcileMs(nextCursor) }
    }

    /**
     * Strictly read-only refresh triggered by Global Refresh button or UI Auto-Refresh:
     * - Reads live hardware battery values for UI WITHOUT inserting a raw sample or mutating sessions
     * - Aggregates only already-completed pending raw sessions (idempotent)
     * - Reads current network connection & today's NetworkStatsManager totals (no DB writes)
     * - Publishes fresh live elapsed screen-on, active app, and session durations
     */
    private suspend fun performReadOnlySnapshotRefresh() {
        val now = System.currentTimeMillis()
        val pm = getSystemService(POWER_SERVICE) as? PowerManager
        if (pm != null && pm.isInteractive && !isScreenOn) {
            runCatching { handleScreenOn(now) }
        } else if (pm != null && !pm.isInteractive && isScreenOn) {
            runCatching { handleScreenOff(now) }
        }

        // 1. Aggregate any already-completed raw sessions (idempotent, never creates samples)
        runCatching { appContainer.aggregationEngine.runAggregation() }

        // 2. Read fresh hardware battery telemetry WITHOUT persisting a new raw sample
        val r = readHardwareBattery(now)
        val curSess = activeSession
        val liveSessionDur = if (curSess != null) {
            SessionContinuityEngine.computeSegmentIsolatedDurationMs(segmentBaseDurationMs, segmentStartMs, now)
        } else 0L
        val currentMah = r.chargeCounterUah?.div(1000.0)
        val existingBat = appContainer.telemetryBus.battery.value
        val liveDeltaMah = if (curSess != null) {
            SessionContinuityEngine.computeSegmentIsolatedDeltaMah(
                baseDeltaMah = segmentBaseDeltaMah,
                segmentStartChargeMah = segmentStartChargeMah,
                currentChargeMah = currentMah,
                isCharging = curSess.sessionType == SessionTypes.CHARGING,
                fallbackAccumulatedMah = curSess.deltaMah
            )
        } else {
            existingBat.activeSessionDeltaMah
        }
        val liveDir = SessionContinuityEngine.resolveChargingDirection(
            batteryStatus = r.statusInt,
            powerSource = r.powerSource,
            currentMicroAmps = r.currentMicroAmps,
            currentSessionType = curSess?.sessionType
        )
        val liveSessOnMs = if (curSess != null) {
            val extraOn = if (isScreenOn && lastSampleTimestampMs > 0L) (now - lastSampleTimestampMs).coerceAtLeast(0L) else 0L
            curSess.screenOnMs + extraOn
        } else 0L
        val liveSessOffMs = if (curSess != null) {
            val extraOff = if (!isScreenOn && lastScreenOffAccountedMs > 0L) (now - lastScreenOffAccountedMs).coerceAtLeast(0L) else 0L
            curSess.screenOffMs + extraOff
        } else 0L
        val liveEffectiveDurMs = if (curSess != null) {
            if (curSess.sessionType == SessionTypes.CHARGING && curSess.plateauExcludedMs > 0L) {
                (liveSessionDur - curSess.plateauExcludedMs).coerceAtLeast(0L)
            } else liveSessionDur
        } else 0L
        val resolvedDeltaMah = liveDeltaMah ?: existingBat.activeSessionDeltaMah
        val liveRateMahH = BatteryMathEngine.computeAverageCurrentMa(resolvedDeltaMah, liveEffectiveDurMs)
            ?: curSess?.avgCurrentMa
            ?: existingBat.activeSessionAvgRateMahPerHr
        val liveOnMah = curSess?.screenOnMah ?: existingBat.activeSessionScreenOnMah
        val liveOffMah = curSess?.screenOffMah ?: existingBat.activeSessionScreenOffMah
        val sameSessionAsExisting = curSess != null && existingBat.activeSessionId == curSess.id
        val liveOnRate = BatteryMathEngine.computeAverageCurrentMa(liveOnMah, liveSessOnMs)
            ?: if (sameSessionAsExisting) existingBat.activeSessionScreenOnRateMahPerHr else null
        val liveOffRate = BatteryMathEngine.computeAverageCurrentMa(liveOffMah, liveSessOffMs)
            ?: if (sameSessionAsExisting) existingBat.activeSessionScreenOffRateMahPerHr else null
        appContainer.telemetryBus.updateBattery(
            existingBat.copy(
                levelPct = r.levelPct,
                isCharging = liveDir == SessionTypes.CHARGING,
                statusLabel = r.statusLabel,
                healthLabel = r.healthLabel,
                technology = r.technology,
                isPresent = r.isPresent,
                remainingChargeMah = currentMah,
                remainingEnergyWh = r.remainingEnergyWh,
                currentChargeUah = r.chargeCounterUah,
                currentMa = r.currentMicroAmps?.div(1000.0),
                voltageV = r.voltageMv?.div(1000.0),
                powerWatts = r.powerWatts,
                temperatureC = r.tempTenthsC?.div(10.0),
                cycleCount = r.cycleCount,
                powerSource = r.powerSource,
                systemTimeToFullMs = r.systemTimeToFullMs,
                activeSessionStartTimeMs = curSess?.startTime ?: existingBat.activeSessionStartTimeMs,
                activeSessionInitialPct = curSess?.initialPct ?: existingBat.activeSessionInitialPct,
                activeSessionDurationMs = liveSessionDur,
                activeSessionScreenOnMs = liveSessOnMs,
                activeSessionScreenOffMs = liveSessOffMs,
                activeSessionDeltaMah = resolvedDeltaMah,
                activeSessionEnergyJ = curSess?.totalEnergyJ ?: existingBat.activeSessionEnergyJ,
                activeSessionAvgPowerW = curSess?.avgPowerW ?: existingBat.activeSessionAvgPowerW,
                activeSessionPeakPowerW = curSess?.maxPowerW ?: existingBat.activeSessionPeakPowerW,
                activeSessionScreenOnMah = liveOnMah,
                activeSessionScreenOffMah = liveOffMah,
                activeSessionScreenOnEnergyJ = curSess?.screenOnEnergyJ ?: existingBat.activeSessionScreenOnEnergyJ,
                activeSessionScreenOffEnergyJ = curSess?.screenOffEnergyJ ?: existingBat.activeSessionScreenOffEnergyJ,
                activeSessionScreenOnAvgPowerW = curSess?.screenOnAvgPowerW ?: existingBat.activeSessionScreenOnAvgPowerW,
                activeSessionScreenOffAvgPowerW = curSess?.screenOffAvgPowerW ?: existingBat.activeSessionScreenOffAvgPowerW,
                activeSessionAvgRateMahPerHr = liveRateMahH,
                activeSessionScreenOnRateMahPerHr = liveOnRate,
                activeSessionScreenOffRateMahPerHr = liveOffRate,
                lastMeasurementEpochMs = now,
                chargeCounterSupported = r.chargeCounterUah != null
            )
        )

        // 3. Read fresh network stats strictly read-only (no DB writes) & publish live counters
        runCatching { refreshNetworkAndTodayCounters(forceNetworkRead = true, persistToDb = false) }
        runCatching { reloadTodayCommittedCache() }
        publishLiveCountersTick(now)
        publishHealthStatus()
    }

    /**
     * Resets in-memory live tracking accumulators and DataStore checkpoints immediately after
     * a user-initiated delete so pre-delete screen-on / foreground / battery time can never
     * reappear inside Measured (M) or double-count alongside Recovered (H).
     */
    private suspend fun resetInMemoryStateAfterDelete(
        category: String,
        loDate: String,
        hiDate: String,
        now: Long
    ) = stateMutex.withLock {
        val todayStr = TimeAndFormatUtils.todayLocalDate(now)
        val coversToday = loDate <= todayStr && todayStr <= hiDate
        val isComplete = category == "COMPLETE"
        val resetScreen = isComplete || (category == "SCREEN_TIME" && coversToday)
        val resetApp = isComplete || (category == "APP_USAGE" && coversToday)
        val resetBat = isComplete || (category == "BATTERY" && coversToday)

        if (isComplete || resetScreen || resetApp) {
            lastUsageEventsReconcileMs = now
            runCatching { appContainer.settingsStore.updateLastUsageEventsReconcileMs(now) }
        }
        if (resetScreen) {
            screenStateStartMs = now
            lastScreenOffAccountedMs = if (isScreenOn) 0L else now
            cachedTodayCommittedScreenOnMs = 0L
        }
        if (resetApp) {
            activeFgStartMs = if (isScreenOn && activeFgPackage != null) now else 0L
            activeFgMah = 0.0
            activeFgEnergyJ = 0.0
            activeFgOnBatteryMs = 0L
            activeFgChargingMs = 0L
            lastFgTickMs = if (activeFgStartMs > 0L) now else 0L
            lastClosedFgEndMs = now
            cachedTodayCommittedAppFgMs = 0L
            cachedTodayCommittedAppOnBatMs = 0L
            cachedTodayCommittedAppMah = 0.0
            cachedTodayCommittedAppEnergyJ = 0.0
            cachedCurAppCommittedFgMs = 0L
            cachedCurAppCommittedOnBatMs = 0L
            cachedCurAppCommittedMah = 0.0
            cachedCurAppCommittedEnergyJ = 0.0
            cachedCurAppCommittedSamples = 0
        }
        if (resetBat) {
            activeSession = null
            activeSessionCheckpoint = null
            activeSessionTailSamples.clear()
            segmentBaseDurationMs = 0L
            segmentStartMs = 0L
            segmentBaseDeltaMah = 0.0
            segmentStartChargeMah = null
            lastSampleTimestampMs = 0L
            lastSamplePowerW = null
            lastSampleCurrentMicroAmps = null
            dischargePowerLedger = DischargePowerLedger()
            cachedTodayCommittedDevDischargeMah = 0.0
            cachedTodayCommittedDevTotalEnergyJ = 0.0
            todayLiveDischargeMah = 0.0
            todayLiveDischargeEnergyJ = 0.0
            todayScreenOnEnergyJ = 0.0
            todayScreenOnCoveredMs = 0L
            todayScreenOnValidIntervals = 0
        }
        if (resetScreen || resetApp) {
            runCatching {
                appContainer.settingsStore.updateOpenTrackingCheckpoints(
                    screenStartMs = if (isScreenOn && currentSettings.screenTimeTrackingEnabled) now else 0L,
                    screenAliveMs = if (isScreenOn && currentSettings.screenTimeTrackingEnabled) now else 0L,
                    fgPackage = if (resetApp) null else activeFgPackage,
                    fgStartMs = if (resetApp) 0L else activeFgStartMs,
                    fgAliveMs = if (resetApp) 0L else lastFgTickMs
                )
            }
        }
        appContainer.telemetryBus.resetLiveCountersForDelete(
            todayDate = todayStr,
            resetScreenTime = resetScreen,
            resetAppUsage = resetApp,
            resetBattery = resetBat
        )
        runCatching { reloadTodayCommittedCache() }
        publishLiveCountersTick(now)
    }

    private suspend fun reloadTodayCommittedCache() {
        val now = System.currentTimeMillis()
        val todayStr = TimeAndFormatUtils.todayLocalDate(now)
        val usageDao = appContainer.database.usageDao()
        val todayAppRows = usageDao.getHourlyAppAggregatesForDate(todayStr)
        val todayDevRows = usageDao.getHourlyDeviceAggregatesForDateSync(todayStr)

        cachedTodayDate = todayStr
        cachedTodayCommittedScreenOnMs = todayDevRows.sumOf { it.screenOnMs }
        cachedTodayCommittedAppFgMs = todayAppRows.sumOf { it.totalForegroundMs }
        cachedTodayCommittedAppOnBatMs = todayAppRows.sumOf { it.onBatteryForegroundMs }
        cachedTodayCommittedAppMah = todayAppRows.mapNotNull { it.attributedMah }.sum()
        cachedTodayCommittedAppEnergyJ = todayAppRows.mapNotNull { it.attributedEnergyJ }.sum()
        cachedTodayCommittedDevDischargeMah = todayDevRows.mapNotNull { it.wholeDeviceDischargeMah }.sum()
        cachedTodayCommittedDevTotalEnergyJ = todayDevRows.mapNotNull { it.totalEnergyJ }.sum()

        if (todayWholeDeviceDate != todayStr) {
            todayWholeDeviceDate = todayStr
            todayScreenOnEnergyJ = cachedTodayCommittedAppEnergyJ
            todayScreenOnCoveredMs = cachedTodayCommittedAppOnBatMs
            todayScreenOnValidIntervals = if (cachedTodayCommittedAppEnergyJ > 0.0) 2 else 0
            todayLiveDischargeMah = 0.0
            todayLiveDischargeEnergyJ = 0.0
        }

        val curPkg = activeFgPackage
        cachedCurAppPkg = curPkg
        if (curPkg != null) {
            val curRows = todayAppRows.filter { it.packageName == curPkg }
            cachedCurAppCommittedFgMs = curRows.sumOf { it.totalForegroundMs }
            cachedCurAppCommittedOnBatMs = curRows.sumOf { it.onBatteryForegroundMs }
            cachedCurAppCommittedMah = curRows.mapNotNull { it.attributedMah }.sum()
            cachedCurAppCommittedEnergyJ = curRows.mapNotNull { it.attributedEnergyJ }.sum()
            cachedCurAppCommittedSamples = curRows.sumOf { it.sessionCount * 2 }
        } else {
            cachedCurAppCommittedFgMs = 0L
            cachedCurAppCommittedOnBatMs = 0L
            cachedCurAppCommittedMah = 0.0
            cachedCurAppCommittedEnergyJ = 0.0
            cachedCurAppCommittedSamples = 0
        }
    }

    private fun publishLiveCountersTick(now: Long) {
        val todayStr = TimeAndFormatUtils.todayLocalDate(now)

        // Fix 2: split open screen-on span accurately across local hour buckets (NEVER dump into current hour!)
        val openHourly24 = MutableList(24) { 0L }
        var activeScreenOnTodayMs = 0L
        if (isScreenOn && screenStateStartMs > 0L && now > screenStateStartMs) {
            val slices = TimeAndFormatUtils.splitAcrossLocalHours(screenStateStartMs, now)
            for (slice in slices) {
                if (slice.localDate == todayStr && slice.hourOfDay in 0..23) {
                    openHourly24[slice.hourOfDay] = (openHourly24[slice.hourOfDay] + slice.durationMs)
                        .coerceAtMost(3_600_000L)
                    activeScreenOnTodayMs += slice.durationMs
                }
            }
        }
        appContainer.telemetryBus.updateLiveOpenHourlyScreenOn(openHourly24)

        val activeFgExtra = if (isScreenOn && activeFgPackage != null && activeFgStartMs > 0L) {
            (now - activeFgStartMs).coerceAtLeast(0L)
        } else 0L

        // Invariant I3: screen-on is the single source of truth; foreground app time never raises screen-on.
        val screenOnTotal = (cachedTodayCommittedScreenOnMs + activeScreenOnTodayMs).coerceAtLeast(0L)
        val totalAppMah = cachedTodayCommittedAppMah + activeFgMah
        val totalAppEnergyJ = cachedTodayCommittedAppEnergyJ + activeFgEnergyJ
        val isChargingNow = appContainer.telemetryBus.battery.value.isCharging
        val extraOnBatMs = if (!isChargingNow && activeFgPackage != null && lastFgTickMs > 0L) {
            (now - lastFgTickMs).coerceAtLeast(0L)
        } else 0L
        val totalAppOnBatMs = cachedTodayCommittedAppOnBatMs + activeFgOnBatteryMs + extraOnBatMs
        val allAppAvgPowerW = BatteryMathEngine.computeAveragePowerWatts(
            if (totalAppEnergyJ > 0.0) totalAppEnergyJ else null,
            totalAppOnBatMs
        )

        val totalDevDischargeMah = maxOf(cachedTodayCommittedDevDischargeMah, todayLiveDischargeMah, totalAppMah)
        val totalDevEnergyJ = maxOf(cachedTodayCommittedDevTotalEnergyJ, todayLiveDischargeEnergyJ, totalAppEnergyJ)

        appContainer.telemetryBus.updateTodayCounters(
            TodayWholeDeviceCounters(
                localDate = todayStr,
                screenOnMs = screenOnTotal,
                screenOnMah = if (totalAppMah > 0.0) totalAppMah else null,
                screenOnEnergyJ = maxOf(todayScreenOnEnergyJ, totalAppEnergyJ),
                screenOnCoveredMs = maxOf(todayScreenOnCoveredMs, totalAppOnBatMs),
                screenOnValidIntervals = todayScreenOnValidIntervals,
                totalDischargeMah = if (totalDevDischargeMah > 0.0) totalDevDischargeMah else null,
                totalDischargeEnergyJ = totalDevEnergyJ,
                totalAppAttributedMah = totalAppMah,
                totalAppAttributedEnergyJ = totalAppEnergyJ,
                totalAppOnBatteryMs = totalAppOnBatMs,
                allAppAvgPowerW = allAppAvgPowerW
            )
        )

        // Rolling 1m & 5m overlap-weighted power windows from single shared interval buffer
        val intervalsSnapshot = synchronized(rollingIntervals) { rollingIntervals.toList() }
        val dev1mW = BatteryMathEngine.computeRollingPowerWatts(intervalsSnapshot, now, 60_000L, null, dischargingOnly = true)
        val dev5mW = BatteryMathEngine.computeRollingPowerWatts(intervalsSnapshot, now, 300_000L, null, dischargingOnly = true)

        // Advance active battery session duration smoothly every second (segment-isolated!)
        activeSession?.let { sess ->
            val curBat = appContainer.telemetryBus.battery.value
            val sessDur = SessionContinuityEngine.computeSegmentIsolatedDurationMs(segmentBaseDurationMs, segmentStartMs, now)
            val extraOn = if (isScreenOn && lastSampleTimestampMs > 0L) (now - lastSampleTimestampMs).coerceAtLeast(0L) else 0L
            val extraOff = if (!isScreenOn && lastScreenOffAccountedMs > 0L) (now - lastScreenOffAccountedMs).coerceAtLeast(0L) else 0L
            val sessOnMs = sess.screenOnMs + extraOn
            val sessOffMs = sess.screenOffMs + extraOff
            val effectiveActiveDurMs = if (sess.sessionType == SessionTypes.CHARGING && sess.plateauExcludedMs > 0L) {
                (sessDur - sess.plateauExcludedMs).coerceAtLeast(0L)
            } else {
                sessDur
            }
            val sessRateMahH = BatteryMathEngine.computeAverageCurrentMa(sess.deltaMah, effectiveActiveDurMs)
                ?: sess.avgCurrentMa
            val sessOnAvgW = sess.screenOnAvgPowerW ?: BatteryMathEngine.computeAveragePowerWatts(sess.screenOnEnergyJ, sessOnMs)
            val sessOffAvgW = sess.screenOffAvgPowerW ?: BatteryMathEngine.computeAveragePowerWatts(sess.screenOffEnergyJ, sessOffMs)
            val sameSession = curBat.activeSessionId == sess.id
            val sessOnRate = BatteryMathEngine.computeAverageCurrentMa(sess.screenOnMah, sessOnMs)
                ?: if (sameSession) curBat.activeSessionScreenOnRateMahPerHr else null
            val sessOffRate = BatteryMathEngine.computeAverageCurrentMa(sess.screenOffMah, sessOffMs)
                ?: if (sameSession) curBat.activeSessionScreenOffRateMahPerHr else null
            appContainer.telemetryBus.updateBattery(
                curBat.copy(
                    activeSessionDurationMs = sessDur,
                    activeSessionScreenOnMs = sessOnMs,
                    activeSessionScreenOffMs = sessOffMs,
                    activeSessionAvgRateMahPerHr = sessRateMahH,
                    activeSessionScreenOnAvgPowerW = sessOnAvgW,
                    activeSessionScreenOffAvgPowerW = sessOffAvgW,
                    activeSessionScreenOnRateMahPerHr = sessOnRate,
                    activeSessionScreenOffRateMahPerHr = sessOffRate,
                    wholeDeviceAvgPower1mW = dev1mW,
                    wholeDeviceAvgPower5mW = dev5mW
                )
            )
        } ?: run {
            val curBat = appContainer.telemetryBus.battery.value
            appContainer.telemetryBus.updateBattery(
                curBat.copy(
                    wholeDeviceAvgPower1mW = dev1mW,
                    wholeDeviceAvgPower5mW = dev5mW
                )
            )
        }

        // Update live active foreground app snapshot
        val curPkg = activeFgPackage
        val curFg = appContainer.telemetryBus.foreground.value
        if (curPkg != null) {
            val curAppFgMs = cachedCurAppCommittedFgMs + activeFgExtra
            val curAppOnBatMs = cachedCurAppCommittedOnBatMs + activeFgOnBatteryMs + extraOnBatMs
            val curAppMah = cachedCurAppCommittedMah + activeFgMah
            val curAppEnergy = cachedCurAppCommittedEnergyJ + activeFgEnergyJ
            val curAppSamples = cachedCurAppCommittedSamples + activeFgSampleCount
            val curAvgW = BatteryMathEngine.computeAveragePowerWatts(
                if (curAppEnergy > 0.0) curAppEnergy else null,
                curAppOnBatMs
            )
            val app1mW = BatteryMathEngine.computeRollingPowerWatts(intervalsSnapshot, now, 60_000L, curPkg, dischargingOnly = true, screenOnOnly = true)
            val app5mW = BatteryMathEngine.computeRollingPowerWatts(intervalsSnapshot, now, 300_000L, curPkg, dischargingOnly = true, screenOnOnly = true)
            appContainer.telemetryBus.updateForeground(
                curFg.copy(
                    packageName = curPkg,
                    isScreenOn = isScreenOn,
                    activeSessionElapsedMs = activeFgExtra,
                    activeSessionMah = activeFgMah,
                    activeSessionEnergyJ = activeFgEnergyJ,
                    currentAppTodayMah = if (curAppMah > 0.0) curAppMah else null,
                    currentAppTodayEnergyJ = curAppEnergy,
                    currentAppTodayFgMs = curAppFgMs,
                    currentAppTodayOnBatteryMs = curAppOnBatMs,
                    currentAppTodaySampleCount = curAppSamples,
                    currentAppTodayAvgPowerW = curAvgW,
                    currentAppAvgPower1mW = app1mW,
                    currentAppAvgPower5mW = app5mW
                )
            )
        } else if (curFg.activeSessionElapsedMs != 0L) {
            appContainer.telemetryBus.updateForeground(
                curFg.copy(
                    activeSessionElapsedMs = 0L,
                    activeSessionMah = 0.0,
                    activeSessionEnergyJ = 0.0,
                    currentAppAvgPower1mW = null,
                    currentAppAvgPower5mW = null
                )
            )
        }
    }

    /**
     * Screen-off boundary:
     * 1. Close active application foreground interval.
     * 2. Record last valid battery measurement.
     * 3. Stop screen-on application attribution.
     * 4. Record screen-off timestamp & start screen-off interval.
     */
    private suspend fun handleScreenOff(now: Long): Unit = stateMutex.withLock {
        if (isBackupQuiescing) return@withLock
        handleScreenOffLocked(now, triggerAsyncPostSync = true)
    }

    private suspend fun handleScreenOffLocked(now: Long, triggerAsyncPostSync: Boolean = true) {
        if (!isScreenOn) return
        // Flush the trailing screen-on battery interval unconditionally (even < 500ms) so brief ON drain never leaks into OFF.
        if (currentSettings.batteryMonitoringEnabled &&
            activeSession != null &&
            lastSampleTimestampMs > 0L &&
            now > lastSampleTimestampMs
        ) {
            collectBatterySampleLocked(
                now = now,
                forceEvent = false,
                broadcastDirectionHint = null,
                syncScreenStateFromPm = false,
                persistRawSample = true
            )
        }
        // Capture final screen-on battery reading before stopping
        val reading = readHardwareBattery(now)
        // Persist an explicit screen-OFF boundary anchor sample so [offBoundary, ...] is owned by OFF.
        activeSession?.takeIf { currentSettings.batteryMonitoringEnabled }?.let { sess ->
            val anchorTs = maxOf(now, lastSampleTimestampMs + 1L)
            persistBoundaryAnchorSampleLocked(
                session = sess,
                reading = reading,
                timestampMs = anchorTs,
                sampleIsScreenOn = false
            )
            lastSampleTimestampMs = anchorTs
            lastSampleChargeUah = reading.chargeCounterUah
            lastSamplePowerW = reading.powerWatts
            lastSampleCurrentMicroAmps = reading.currentMicroAmps
        }

        // 1. Close active app interval
        closeActiveForegroundIntervalLocked(now)

        // 2. Save completed SCREEN_ON raw session
        if (currentSettings.screenTimeTrackingEnabled && now > screenStateStartMs) {
            appContainer.database.usageDao().insertRawScreenSession(
                RawScreenSessionEntity(
                    type = SessionTypes.SCREEN_ON,
                    startTime = screenStateStartMs,
                    endTime = now,
                    localDate = TimeAndFormatUtils.formatLocalDate(screenStateStartMs),
                    startChargeUah = null,
                    endChargeUah = reading.chargeCounterUah,
                    startLevelPct = null,
                    endLevelPct = reading.levelPct,
                    hadChargingInterruption = false,
                    deviceDischargeMah = null,
                    deviceEnergyJ = null,
                    quality = MeasurementQuality.MEASURED,
                    isAggregated = false
                )
            )
        }

        // 3 & 4. Pause attribution & store screen-off boundary measurements
        isScreenOn = false
        if (::floatingNetActivity.isInitialized) {
            floatingNetActivity.onScreenOff()
        }
        screenStateStartMs = now
        lastScreenOffAccountedMs = now
        val onChargeAtOff = isDeviceCurrentlyOnCharge() || reading.isCharging || reading.powerSource != PowerSources.BATTERY
        screenOffStartChargeUah = reading.chargeCounterUah
        screenOffStartLevelPct = reading.levelPct
        screenOffHadCharging = onChargeAtOff
        runCatching {
            appContainer.settingsStore.updateOpenTrackingCheckpoints(
                screenStartMs = 0L,
                screenAliveMs = 0L,
                fgPackage = null,
                fgStartMs = 0L,
                fgAliveMs = 0L
            )
        }
        syncPowerSavingMode(isOnCharge = onChargeAtOff)

        appContainer.telemetryBus.setAccessibilityResolution(null, 0L)
        appContainer.telemetryBus.updateForeground(
            appContainer.telemetryBus.foreground.value.copy(
                isScreenOn = false,
                packageName = null
            )
        )

        if (triggerAsyncPostSync) {
            serviceScope.launch {
                appContainer.aggregationEngine.runAggregation()
                reloadTodayCommittedCache()
                publishLiveCountersTick(System.currentTimeMillis())
            }
        }
    }

    /**
     * Screen-on boundary:
     * 1. Record first valid battery measurement.
     * 2. Calculate device-level screen-off discharge from boundary remaining mAh (NEVER attributed to apps).
     * 3. Reinitialize foreground detection & start new SCREEN_ON session.
     */
    private suspend fun handleScreenOn(now: Long): Unit = stateMutex.withLock {
        if (isBackupQuiescing) return@withLock
        handleScreenOnLocked(now, triggerAsyncPostSync = true)
    }

    private suspend fun handleScreenOnLocked(now: Long, triggerAsyncPostSync: Boolean = true) {
        if (isScreenOn) return
        val reading = readHardwareBattery(now)
        val wakeNetSyncStartMs = screenStateStartMs
        val isChargingSession = activeSession?.sessionType == SessionTypes.CHARGING
        if (reading.isCharging || isChargingSession) {
            screenOffHadCharging = true
        }

        val offDurationMs = (now - screenStateStartMs).coerceAtLeast(0L)
        val boundaryDelta = BatteryMathEngine.computeScreenOffBoundaryDischarge(
            startChargeUah = screenOffStartChargeUah,
            endChargeUah = reading.chargeCounterUah,
            startLevelPct = screenOffStartLevelPct,
            endLevelPct = reading.levelPct,
            hadChargingInterruption = screenOffHadCharging
        )

        val estOffEnergyJ = if (boundaryDelta.dischargeMah != null && reading.voltageMv != null && reading.voltageMv > 0) {
            boundaryDelta.dischargeMah * (reading.voltageMv / 1000.0) * 3.6
        } else null

        if (currentSettings.screenTimeTrackingEnabled && offDurationMs >= 1000L) {
            appContainer.database.usageDao().insertRawScreenSession(
                RawScreenSessionEntity(
                    type = SessionTypes.SCREEN_OFF,
                    startTime = screenStateStartMs,
                    endTime = now,
                    localDate = TimeAndFormatUtils.formatLocalDate(screenStateStartMs),
                    startChargeUah = screenOffStartChargeUah,
                    endChargeUah = reading.chargeCounterUah,
                    startLevelPct = screenOffStartLevelPct,
                    endLevelPct = reading.levelPct,
                    hadChargingInterruption = screenOffHadCharging,
                    deviceDischargeMah = if (screenOffHadCharging) null else boundaryDelta.dischargeMah,
                    deviceEnergyJ = if (screenOffHadCharging) null else estOffEnergyJ,
                    quality = if (screenOffHadCharging) MeasurementQuality.PARTIAL else boundaryDelta.quality,
                    isAggregated = false
                )
            )
        }

        // Persist an explicit wake boundary sample (isScreenOn = true) BEFORE flipping live state,
        // so [lastOffSample, wakeAnchor] uses prevIsScreenOn = false (OFF) and [wakeAnchor, ...] uses true (ON).
        activeSession?.takeIf { currentSettings.batteryMonitoringEnabled }?.let { sess ->
            val wakeAnchorTs = maxOf(now, lastSampleTimestampMs + 1L)
            persistBoundaryAnchorSampleLocked(
                session = sess,
                reading = reading,
                timestampMs = wakeAnchorTs,
                sampleIsScreenOn = true
            )
            val sessOffStart = maxOf(screenStateStartMs, lastScreenOffAccountedMs, sess.startTime)
            val remainingOffForSession = (now - sessOffStart).coerceAtLeast(0L)
            val nextIntervalCount = sess.screenOffIntervalCount + 1

            val updated = if (sess.sessionType == SessionTypes.CHARGING) {
                // Charging sessions are actively sampled while screen is off: preserve sample-integrated
                // screenOffMah & screenOffEnergyJ and never stamp discharging boundary flags on them.
                sess.copy(
                    screenOffMs = sess.screenOffMs + remainingOffForSession,
                    boundaryScreenOffMah = null,
                    boundaryScreenOffEnergyJ = null,
                    screenOffMahUnavailable = false,
                    screenOffIntervalCount = nextIntervalCount
                ).also { upd ->
                    activeSessionCheckpoint = activeSessionCheckpoint?.takeIf { it.sessionId == upd.id }?.copy(
                        boundaryScreenOffMah = null,
                        boundaryScreenOffEnergyJ = null,
                        screenOffMahUnavailable = false,
                        screenOffIntervalCount = nextIntervalCount,
                        updatedAtMs = now
                    )?.also { appContainer.database.batteryDao().upsertCheckpoint(it) }
                }
            } else {
                val validBoundary = !screenOffHadCharging && boundaryDelta.dischargeMah != null
                val nextBoundaryOffMah: Double?
                val nextBoundaryOffEnergyJ: Double?
                val nextUnavailable: Boolean
                if (validBoundary && !sess.screenOffMahUnavailable) {
                    nextBoundaryOffMah = addNullable(sess.boundaryScreenOffMah, boundaryDelta.dischargeMah)
                    nextBoundaryOffEnergyJ = addNullable(sess.boundaryScreenOffEnergyJ, estOffEnergyJ)
                    nextUnavailable = false
                } else {
                    // Missing charge counter or charging interruption: mark OFF mAh unavailable; never shift to ON.
                    nextBoundaryOffMah = null
                    nextBoundaryOffEnergyJ = null
                    nextUnavailable = true
                }
                val endChargeMah = reading.chargeCounterUah?.div(1000.0) ?: sess.finalChargeMah
                val updatedDeltaMah = SessionContinuityEngine.computeSegmentIsolatedDeltaMah(
                    baseDeltaMah = segmentBaseDeltaMah,
                    segmentStartChargeMah = segmentStartChargeMah,
                    currentChargeMah = endChargeMah,
                    isCharging = false,
                    fallbackAccumulatedMah = sess.deltaMah
                ) ?: sess.deltaMah
                val (resolvedOnMah, resolvedOffMah) = BatteryMathEngine.resolveSessionBoundaryMahSplit(
                    totalSessionMah = updatedDeltaMah,
                    sampleScreenOnMah = sess.screenOnMah,
                    sampleScreenOffMah = null,
                    boundaryScreenOffMah = nextBoundaryOffMah,
                    screenOffMahUnavailable = nextUnavailable
                )
                sess.copy(
                    finalPct = reading.levelPct.takeIf { it >= 0 } ?: sess.finalPct,
                    finalChargeMah = endChargeMah,
                    deltaMah = updatedDeltaMah,
                    screenOffMs = sess.screenOffMs + remainingOffForSession,
                    screenOnMah = resolvedOnMah,
                    screenOffMah = resolvedOffMah,
                    screenOffEnergyJ = if (nextUnavailable) null else nextBoundaryOffEnergyJ,
                    boundaryScreenOffMah = nextBoundaryOffMah,
                    boundaryScreenOffEnergyJ = nextBoundaryOffEnergyJ,
                    screenOffMahUnavailable = nextUnavailable,
                    screenOffIntervalCount = nextIntervalCount
                ).also { upd ->
                    activeSessionCheckpoint = activeSessionCheckpoint?.takeIf { it.sessionId == upd.id }?.copy(
                        boundaryScreenOffMah = nextBoundaryOffMah,
                        boundaryScreenOffEnergyJ = nextBoundaryOffEnergyJ,
                        screenOffMahUnavailable = nextUnavailable,
                        screenOffIntervalCount = nextIntervalCount,
                        updatedAtMs = now
                    )?.also { appContainer.database.batteryDao().upsertCheckpoint(it) }
                }
            }
            activeSession = updated
            appContainer.database.batteryDao().updateSession(updated)
            lastSampleTimestampMs = wakeAnchorTs
        } ?: run {
            lastSampleTimestampMs = now
        }

        isScreenOn = true
        if (::floatingNetActivity.isInitialized) {
            floatingNetActivity.onScreenOn()
        }
        screenStateStartMs = now
        lastScreenOffAccountedMs = 0L
        screenOffStartChargeUah = null
        screenOffStartLevelPct = null
        screenOffHadCharging = false
        lastSampleChargeUah = reading.chargeCounterUah
        lastSamplePowerW = reading.powerWatts
        lastSampleCurrentMicroAmps = reading.currentMicroAmps
        runCatching { appContainer.settingsStore.updateOpenScreenOnCheckpoint(now, now) }

        appContainer.telemetryBus.updateForeground(
            appContainer.telemetryBus.foreground.value.copy(isScreenOn = true)
        )

        if (triggerAsyncPostSync) {
            syncPowerSavingMode(isOnCharge = isDeviceCurrentlyOnCharge())
            serviceScope.launch {
                appContainer.aggregationEngine.runAggregation()
                reloadTodayCommittedCache()
                collectBatterySample(System.currentTimeMillis(), forceEvent = true)
                // Always sync OS hourly network buckets on wake so screen-off Wi-Fi & mobile usage
                // is attributed to the actual apps at the actual timeline hours.
                if (currentSettings.networkMonitoringEnabled) {
                    runCatching {
                        refreshNetworkAndTodayCounters(
                            forceNetworkRead = true,
                            sinceEpochMs = wakeNetSyncStartMs
                        )
                    }
                } else {
                    publishLiveCountersTick(System.currentTimeMillis())
                }
            }
        }
    }

    /**
     * Single-application foreground attribution transition:
     * Immediately closes previous app A and starts new app B with zero overlap.
     */
    private suspend fun handleForegroundTransition(newPackage: String, timestampMs: Long) {
        if (isBackupQuiescing || !isScreenOn || !currentSettings.foregroundTrackingEnabled) return
        // Never attribute screen-on time, sessions, mAh, or energy to keyboards/IMEs or SystemUI chrome
        if (InputMethodFilter.isKeyboardPackage(this, newPackage) ||
            InputMethodFilter.isIgnoredSystemUiPackage(newPackage)
        ) return

        // Do not let spurious System Launcher events overwrite Supreme ON when its Activity is resumed;
        // when Accessibility is connected, trust its focus resolver directly instead of stale UsageEvents.
        val effectivePackage = if (InputMethodFilter.isLauncherPackage(this, newPackage)) {
            if (appContainer.telemetryBus.isSupremeOnInForeground.value) {
                packageName
            } else if (!appContainer.telemetryBus.foreground.value.accessibilityConnected &&
                PermissionChecker.hasUsageAccess(this)
            ) {
                val verified = appContainer.networkAndUsageReader.queryCurrentForegroundPackage(timestampMs)
                if (!verified.isNullOrBlank() && !InputMethodFilter.isLauncherPackage(this, verified)) {
                    verified
                } else {
                    newPackage
                }
            } else {
                newPackage
            }
        } else {
            newPackage
        }

        if (effectivePackage == activeFgPackage) return

        // A8: Resolve PackageManager app identity OUTSIDE stateMutex to avoid blocking battery/screen transitions
        val identity = appContainer.networkAndUsageReader.resolveAppIdentity(effectivePackage, timestampMs)

        stateMutex.withLock {
            if (isBackupQuiescing || !isScreenOn || !currentSettings.foregroundTrackingEnabled) return@withLock
            if (effectivePackage == activeFgPackage) return@withLock

            val effectiveTs = maxOf(timestampMs, lastClosedFgEndMs, activeFgStartMs)
            // Flush elapsed battery/energy slice [lastSampleTimestampMs, effectiveTs] to the previous focused app
            // BEFORE switching attribution so battery drain never bleeds across focus switches.
            if (currentSettings.batteryMonitoringEnabled &&
                activeFgPackage != null &&
                activeSession != null &&
                lastSampleTimestampMs > 0L &&
                effectiveTs > lastSampleTimestampMs &&
                (effectiveTs - lastSampleTimestampMs) >= 250L
            ) {
                collectBatterySampleLocked(
                    now = effectiveTs,
                    forceEvent = false,
                    broadcastDirectionHint = null,
                    syncScreenStateFromPm = false,
                    persistRawSample = (effectiveTs - lastSampleTimestampMs) >= 1_000L
                )
            }
            val hadPrevious = activeFgPackage != null
            closeActiveForegroundIntervalLocked(effectiveTs)

            // Ensure app identity is recorded (preserving firstSeenAt & existing labels)
            appContainer.database.usageDao().upsertAppIdentity(identity.copy(lastSeenAt = effectiveTs))

            val startTs = maxOf(effectiveTs, lastClosedFgEndMs)
            activeFgPackage = effectivePackage
            activeFgStartMs = startTs
            lastFgTickMs = startTs
            activeFgOnBatteryMs = 0L
            activeFgChargingMs = 0L
            activeFgMah = 0.0
            activeFgEnergyJ = 0.0
            activeFgSampleCount = 0

            appContainer.telemetryBus.updateForeground(
                appContainer.telemetryBus.foreground.value.copy(
                    packageName = effectivePackage,
                    appName = identity.appName,
                    sessionStartEpochMs = startTs,
                    isScreenOn = true,
                    activeSessionElapsedMs = 0L,
                    activeSessionMah = 0.0,
                    activeSessionEnergyJ = 0.0
                )
            )

            // Immediately aggregate the just-completed app session so UI updates live without waiting for screen-off!
            if (hadPrevious) {
                serviceScope.launch {
                    appContainer.aggregationEngine.runAggregation()
                    reloadTodayCommittedCache()
                    publishLiveCountersTick(System.currentTimeMillis())
                }
            } else {
                serviceScope.launch {
                    reloadTodayCommittedCache()
                    publishLiveCountersTick(System.currentTimeMillis())
                }
            }
        }
    }

    private suspend fun closeActiveForegroundIntervalLocked(endMs: Long) {
        val pkg = activeFgPackage ?: return
        val startMs = maxOf(activeFgStartMs, lastClosedFgEndMs)
        val effectiveEndMs = maxOf(endMs, startMs)
        val remainderMs = (effectiveEndMs - lastFgTickMs).coerceAtLeast(0L)
        val isCharging = appContainer.telemetryBus.battery.value.isCharging
        val capturedOnBat = activeFgOnBatteryMs + if (!isCharging) remainderMs else 0L
        val capturedChg = activeFgChargingMs + if (isCharging) remainderMs else 0L
        val capturedMah = activeFgMah
        val capturedEnergyJ = activeFgEnergyJ
        val capturedSamples = activeFgSampleCount

        // CRITICAL: Clear active state BEFORE suspending on DB insert so cancellation or re-entry
        // can NEVER commit the same foreground interval twice.
        activeFgPackage = null
        activeFgStartMs = 0L
        activeFgOnBatteryMs = 0L
        activeFgChargingMs = 0L
        activeFgMah = 0.0
        activeFgEnergyJ = 0.0
        activeFgSampleCount = 0
        lastFgTickMs = 0L
        if (effectiveEndMs > lastClosedFgEndMs) {
            lastClosedFgEndMs = effectiveEndMs
        }

        if (effectiveEndMs > startMs && (effectiveEndMs - startMs) >= 500L) {
            val totalDur = effectiveEndMs - startMs
            val onBat = capturedOnBat.coerceAtMost(totalDur)
            val chg = capturedChg.coerceAtMost(totalDur - onBat)
            val hasBatterySamples = capturedSamples > 0 && onBat > 0L

            withContext(NonCancellable) {
                appContainer.database.usageDao().insertRawForegroundSession(
                    RawForegroundSessionEntity(
                        packageName = pkg,
                        startTime = startMs,
                        endTime = effectiveEndMs,
                        localDate = TimeAndFormatUtils.formatLocalDate(startMs),
                        hourStartEpoch = TimeAndFormatUtils.startOfLocalHour(startMs),
                        onBatteryDurationMs = onBat,
                        chargingDurationMs = chg,
                        attributedMah = if (hasBatterySamples) capturedMah else null,
                        attributedEnergyJ = if (hasBatterySamples) capturedEnergyJ else null,
                        sampleCount = capturedSamples,
                        measurementQuality = if (hasBatterySamples) MeasurementQuality.ESTIMATED else MeasurementQuality.PARTIAL,
                        isAggregated = false
                    )
                )
            }
        }
    }

    private data class HardwareBatteryReading(
        val timestamp: Long,
        val levelPct: Int,
        val statusInt: Int,
        val isCharging: Boolean,
        val statusLabel: String,
        val healthLabel: String,
        val technology: String?,
        val isPresent: Boolean,
        val powerSource: String,
        val chargeCounterUah: Long?,
        val remainingEnergyWh: Double?,
        val currentMicroAmps: Long?,
        val voltageMv: Int?,
        val powerWatts: Double?,
        val tempTenthsC: Int?,
        val cycleCount: Int?,
        val systemTimeToFullMs: Long?
    )

    private fun readHardwareBattery(now: Long): HardwareBatteryReading {
        val batteryIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bm = getSystemService(BATTERY_SERVICE) as BatteryManager

        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) ((level * 100) / scale).coerceIn(0, 100) else -1

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val statusLabel = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> "Unavailable"
        }

        val healthInt = batteryIntent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
            ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val healthLabel = when (healthInt) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Unknown"
        }
        val technology = batteryIntent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY)
            ?.trim()?.takeIf { it.isNotEmpty() }
        val isPresent = batteryIntent?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ?: true

        val plugged = batteryIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val powerSource = when {
            (plugged and BatteryManager.BATTERY_PLUGGED_AC) != 0 -> PowerSources.AC
            (plugged and BatteryManager.BATTERY_PLUGGED_USB) != 0 -> PowerSources.USB
            (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 -> PowerSources.WIRELESS
            plugged != 0 -> PowerSources.OTHER
            else -> PowerSources.BATTERY
        }

        val voltageMv = batteryIntent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
        val tempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it > -500 && it < 1500 }

        val cycleCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            batteryIntent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 }
        } else null

        val rawChargeCounter = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        val chargeCounterUah = if (rawChargeCounter != Long.MIN_VALUE && rawChargeCounter > 0L) rawChargeCounter else null

        val rawEnergyCounterNwh = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
        val remainingEnergyWh = when {
            rawEnergyCounterNwh != Long.MIN_VALUE && rawEnergyCounterNwh > 0L ->
                rawEnergyCounterNwh / 1_000_000_000.0
            chargeCounterUah != null && voltageMv != null ->
                (chargeCounterUah / 1000.0) * (voltageMv / 1000.0) / 1000.0
            else -> null
        }

        val systemTimeToFullMs = if (isCharging && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { bm.computeChargeTimeRemaining() }.getOrNull()?.takeIf { it > 0L }
        } else null

        // Part F: Prefer BATTERY_PROPERTY_CURRENT_AVERAGE with BATTERY_PROPERTY_CURRENT_NOW fallback,
        // preserving explicit 0L (idle/stopped at 80% or 100% while plugged in) as 0 mA instead of null
        val rawCurrentAvg = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        val rawCurrentNow = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val chosenRawCurrent = when {
            rawCurrentAvg != Long.MIN_VALUE && rawCurrentAvg != 0L -> rawCurrentAvg
            rawCurrentNow != Long.MIN_VALUE && rawCurrentNow != 0L -> rawCurrentNow
            rawCurrentAvg == 0L || rawCurrentNow == 0L -> 0L
            else -> null
        }
        val currentMicroAmps = chosenRawCurrent?.let { raw ->
            // Normalize devices that report mA instead of uA (heuristically |val| < 12000 on modern phones)
            if (abs(raw) < 12_000L) raw * 1000L else raw
        }

        val powerWatts = BatteryMathEngine.computePowerWatts(voltageMv, currentMicroAmps)

        return HardwareBatteryReading(
            timestamp = now,
            levelPct = pct,
            statusInt = status,
            isCharging = isCharging,
            statusLabel = statusLabel,
            healthLabel = healthLabel,
            technology = technology,
            isPresent = isPresent,
            powerSource = powerSource,
            chargeCounterUah = chargeCounterUah,
            remainingEnergyWh = remainingEnergyWh,
            currentMicroAmps = currentMicroAmps,
            voltageMv = voltageMv,
            powerWatts = powerWatts,
            tempTenthsC = tempTenths,
            cycleCount = cycleCount,
            systemTimeToFullMs = systemTimeToFullMs
        )
    }

    private suspend fun collectBatterySample(
        now: Long,
        forceEvent: Boolean,
        broadcastDirectionHint: String? = null
    ) = stateMutex.withLock {
        collectBatterySampleLocked(
            now = now,
            forceEvent = forceEvent,
            broadcastDirectionHint = broadcastDirectionHint,
            syncScreenStateFromPm = true,
            persistRawSample = true
        )
    }

    private suspend fun collectBatterySampleLocked(
        now: Long,
        forceEvent: Boolean,
        broadcastDirectionHint: String? = null,
        syncScreenStateFromPm: Boolean = true,
        persistRawSample: Boolean = true
    ) {
        if (isBackupQuiescing) return
        // Guarantee startup continuity recovery has ALWAYS run before any sample (e.g. early ACTION_TRIGGER_SYNC)
        if (!startupRecovered) {
            recoverInterruptedSessionsLocked(now)
        }

        if (syncScreenStateFromPm) {
            val pm = getSystemService(POWER_SERVICE) as? PowerManager
            if (pm != null && !pm.isInteractive && isScreenOn) {
                handleScreenOffLocked(now, triggerAsyncPostSync = false)
            } else if (pm != null && pm.isInteractive && !isScreenOn) {
                handleScreenOnLocked(now, triggerAsyncPostSync = false)
            }
        }

        val r = readHardwareBattery(now)
        val todayStr = TimeAndFormatUtils.todayLocalDate(now)
        if (todayWholeDeviceDate != todayStr) {
            todayWholeDeviceDate = todayStr
            todayScreenOnEnergyJ = 0.0
            todayScreenOnCoveredMs = 0L
            todayScreenOnValidIntervals = 0
            todayLiveDischargeMah = 0.0
            todayLiveDischargeEnergyJ = 0.0
        }

        val desiredType = SessionContinuityEngine.resolveChargingDirection(
            batteryStatus = r.statusInt,
            powerSource = r.powerSource,
            currentMicroAmps = r.currentMicroAmps,
            currentSessionType = activeSession?.sessionType,
            broadcastDirectionHint = broadcastDirectionHint
        )
        val isChargingDir = desiredType == SessionTypes.CHARGING
        lastBroadcastDirection = desiredType
        lastBroadcastPowerSource = r.powerSource
        updateChargingWakeLock(isChargingDir || r.powerSource != PowerSources.BATTERY)

        val batteryDao = appContainer.database.batteryDao()
        val usbDao = appContainer.database.usbAndPowerDao()

        // Track independent External Power Event (separate from USB peripherals)
        handleExternalPowerEventLocked(r, usbDao)

        // Strict 2-Minute (120-Second) Charging / Discharging Continuity Rule
        var session = activeSession
        var justTransitioned = false
        if (session == null || session.sessionType != desiredType) {
            justTransitioned = true
            // Finalize previous session of the opposite type using segment-isolated duration
            if (session != null) {
                val finalizedPrev = if (!isScreenOn &&
                    session.sessionType == SessionTypes.DISCHARGING &&
                    desiredType == SessionTypes.CHARGING &&
                    !screenOffHadCharging &&
                    screenStateStartMs > 0L
                ) {
                    // Plugged in during a pure discharging screen-off span [T_off, T_plug]:
                    // close that span with exact boundary delta Q_off - Q_plug before finalizing!
                    closeDischargingScreenOffSpanLocked(now, r, session)
                } else if (!isScreenOn &&
                    session.sessionType == SessionTypes.CHARGING &&
                    desiredType == SessionTypes.DISCHARGING &&
                    screenStateStartMs > 0L
                ) {
                    // Unplugged while screen is still off: record the charging screen-off span
                    // without attributing charge gain as discharge, then re-anchor for pure discharging.
                    val offDurMs = (now - screenStateStartMs).coerceAtLeast(0L)
                    if (currentSettings.screenTimeTrackingEnabled && offDurMs >= 1_000L) {
                        appContainer.database.usageDao().insertRawScreenSession(
                            RawScreenSessionEntity(
                                type = SessionTypes.SCREEN_OFF,
                                startTime = screenStateStartMs,
                                endTime = now,
                                localDate = TimeAndFormatUtils.formatLocalDate(screenStateStartMs),
                                startChargeUah = screenOffStartChargeUah,
                                endChargeUah = r.chargeCounterUah,
                                startLevelPct = screenOffStartLevelPct,
                                endLevelPct = r.levelPct.takeIf { it >= 0 },
                                hadChargingInterruption = true,
                                deviceDischargeMah = null,
                                deviceEnergyJ = null,
                                quality = MeasurementQuality.PARTIAL,
                                isAggregated = false
                            )
                        )
                    }
                    screenStateStartMs = now
                    lastScreenOffAccountedMs = now
                    screenOffStartChargeUah = r.chargeCounterUah
                    screenOffStartLevelPct = r.levelPct.takeIf { it >= 0 }
                    screenOffHadCharging = false
                    session
                } else {
                    session
                }
                finalizeBatterySessionLocked(finalizedPrev, now, batteryDao)
                session = null
            }
            if (isChargingDir && !isScreenOn) {
                screenOffHadCharging = true
            }

            // Evaluate strict <= 120,000 ms timestamp continuity for the latest session of desiredType
            // (resolving effective end timestamp even if that session was left unfinalized by an abrupt kill)
            val latestSame = batteryDao.getLatestSessionOfType(desiredType)
            val effectiveLatestEndMs = latestSame?.let { s ->
                val latestSampleTs = if (s.endTime == null) {
                    batteryDao.getLatestSampleTimestampForSession(s.id)
                } else null
                SessionContinuityEngine.resolveEffectiveLastTimestampMs(
                    startTimeMs = s.startTime,
                    endTimeMs = s.endTime,
                    durationMs = s.durationMs,
                    totalGapMs = s.totalGapMs,
                    latestSampleTimestampMs = latestSampleTs,
                    nowMs = now
                )
            }
            val decision = SessionContinuityEngine.evaluateTransition(
                desiredType = desiredType,
                latestSameTypeSessionId = latestSame?.id,
                latestSameTypeEndTimeMs = effectiveLatestEndMs,
                nowMs = now
            )

            val initMah = r.chargeCounterUah?.div(1000.0)
            if (decision.action == SessionContinuityEngine.Action.RESUME_EXISTING && latestSame != null) {
                // Remove premature capacity health record from the paused session (will be re-evaluated at final end)
                batteryDao.deleteHealthRecordForSession(latestSame.id)
                val recordGap = latestSame.isFinalized || decision.gapMs > 5_000L
                session = latestSame.copy(
                    endTime = null,
                    isFinalized = false,
                    gapCount = if (recordGap) latestSame.gapCount + 1 else latestSame.gapCount,
                    totalGapMs = if (recordGap) latestSame.totalGapMs + decision.gapMs else latestSame.totalGapMs
                )
                batteryDao.updateSession(session)
                activeSessionTailSamples.clear()
                activeSessionCheckpoint = loadOrRebuildCheckpointLocked(session, batteryDao, now)

                // Segment-isolated baselines: opposite-direction interruption is NEVER added to duration, mAh, or energy
                segmentStartMs = now
                segmentBaseDurationMs = latestSame.durationMs
                segmentStartChargeMah = initMah
                segmentBaseDeltaMah = latestSame.deltaMah
                activeSessionStartChargeUah = latestSame.initialChargeMah?.times(1000.0)?.toLong() ?: r.chargeCounterUah

                if (!isChargingDir) {
                    dischargePowerLedger = if (dischargePowerLedger.sessionId == session.id) {
                        dischargePowerLedger.resetBoundaryForResume(now)
                    } else {
                        DischargePowerLedger(sessionId = session.id)
                    }
                }
            } else {
                // If an older same-type session was left unfinalized and exceeded 120s, finalize it cleanly first
                if (latestSame != null && !latestSame.isFinalized && effectiveLatestEndMs != null) {
                    finalizeBatterySessionLocked(
                        session = latestSame,
                        endTimeMs = effectiveLatestEndMs,
                        batteryDao = batteryDao,
                        overrideFinalDurationMs = latestSame.durationMs
                    )
                }
                val newSess = BatterySessionEntity(
                    sessionType = desiredType,
                    startTime = now,
                    endTime = null,
                    localDate = todayStr,
                    initialPct = r.levelPct.coerceAtLeast(0),
                    finalPct = r.levelPct.coerceAtLeast(0),
                    initialChargeMah = initMah,
                    finalChargeMah = initMah,
                    deltaMah = 0.0,
                    durationMs = 0L,
                    activeDurationMs = 0L,
                    screenOnMs = 0L,
                    screenOffMs = 0L,
                    screenOnMah = 0.0,
                    screenOffMah = 0.0,
                    screenOnEnergyJ = 0.0,
                    screenOffEnergyJ = 0.0,
                    powerSource = r.powerSource,
                    avgCurrentMa = r.currentMicroAmps?.let { abs(it) / 1000.0 },
                    avgPowerW = r.powerWatts,
                    minPowerW = r.powerWatts,
                    maxPowerW = r.powerWatts,
                    screenOnMinPowerW = if (isScreenOn) r.powerWatts else null,
                    screenOnAvgPowerW = if (isScreenOn) r.powerWatts else null,
                    screenOnMaxPowerW = if (isScreenOn) r.powerWatts else null,
                    screenOffMinPowerW = if (!isScreenOn) r.powerWatts else null,
                    screenOffAvgPowerW = if (!isScreenOn) r.powerWatts else null,
                    screenOffMaxPowerW = if (!isScreenOn) r.powerWatts else null,
                    totalEnergyJ = 0.0,
                    avgTempC = r.tempTenthsC?.div(10.0),
                    sampleCount = 0,
                    isFinalized = false
                )
                val insertedId = batteryDao.insertSession(newSess)
                session = newSess.copy(id = insertedId)
                activeSessionTailSamples.clear()
                activeSessionCheckpoint = IncrementalBatteryReducer.emptyCheckpoint(
                    sessionId = insertedId,
                    isCharging = isChargingDir,
                    nowMs = now
                ).also { batteryDao.upsertCheckpoint(it) }

                segmentStartMs = now
                segmentBaseDurationMs = 0L
                segmentStartChargeMah = initMah
                segmentBaseDeltaMah = 0.0
                activeSessionStartChargeUah = r.chargeCounterUah

                if (!isChargingDir) {
                    dischargePowerLedger = DischargePowerLedger(sessionId = insertedId)
                }
            }
            activeSession = session
            // Reset integration boundary on any session start/resume so opposite-direction energy is NEVER leaked
            lastSampleTimestampMs = now
            lastSamplePowerW = null
            lastSampleCurrentMicroAmps = null
            lastSampleChargeUah = r.chargeCounterUah
            if (!isScreenOn) {
                lastScreenOffAccountedMs = now
            }
        }

        // Compute delta since last sample (excluding unobserved gaps > 120s and transition boundaries)
        val dtMs = if (!justTransitioned && lastSampleTimestampMs > 0L && now > lastSampleTimestampMs) {
            now - lastSampleTimestampMs
        } else 0L
        val gapBeforeMs = if (dtMs > BatteryMathEngine.MAX_VALID_INTEGRATION_GAP_MS) dtMs else 0L
        val validDtMs = if (gapBeforeMs == 0L) dtMs else 0L

        val rawStepEnergyJ = BatteryMathEngine.integrateEnergyJoules(lastSamplePowerW, r.powerWatts, validDtMs)
        // Compute per-interval mAh consistently from continuous trapezoidal current integration (matching rawStepEnergyJ).
        // CRITICAL: Never mix quantized CHARGE_COUNTER step drops with current*dt fallback in the same accumulator,
        // because CHARGE_COUNTER stays flat between fuel-gauge ticks (triggering current*dt) and then drops by the
        // entire multi-sample sum on tick (double-counting mAh by ~2.0x!). Only use CHARGE_COUNTER deltas when
        // both hardware current and power sensors are unavailable.
        val prevCurrentMa = lastSampleCurrentMicroAmps?.let { abs(it) / 1000.0 }
        val curCurrentMa = r.currentMicroAmps?.let { abs(it) / 1000.0 }
        val stepMah = when {
            validDtMs <= 0L -> null
            prevCurrentMa != null && curCurrentMa != null -> {
                0.5 * (prevCurrentMa + curCurrentMa) * (validDtMs / 3_600_000.0)
            }
            curCurrentMa != null -> {
                curCurrentMa * (validDtMs / 3_600_000.0)
            }
            rawStepEnergyJ != null && r.voltageMv != null && r.voltageMv > 0 -> {
                rawStepEnergyJ / ((r.voltageMv / 1000.0) * 3.6)
            }
            !isChargingDir && lastSampleChargeUah != null && r.chargeCounterUah != null &&
                lastSampleChargeUah!! > r.chargeCounterUah -> {
                (lastSampleChargeUah!! - r.chargeCounterUah) / 1000.0
            }
            isChargingDir && lastSampleChargeUah != null && r.chargeCounterUah != null &&
                r.chargeCounterUah > lastSampleChargeUah!! -> {
                (r.chargeCounterUah - lastSampleChargeUah!!) / 1000.0
            }
            else -> null
        }
        val stepEnergyJ = rawStepEnergyJ ?: if (stepMah != null && stepMah > 0.0 && r.voltageMv != null && r.voltageMv > 0) {
            stepMah * (r.voltageMv / 1000.0) * 3.6
        } else null

        // Record into 6-minute rolling energy interval ring buffer (single shared collector)
        if (stepEnergyJ != null && stepEnergyJ > 0.0 && validDtMs > 0L && lastSampleTimestampMs > 0L) {
            synchronized(rollingIntervals) {
                rollingIntervals.addLast(
                    RollingEnergyInterval(
                        startMs = lastSampleTimestampMs,
                        endMs = now,
                        energyJoules = stepEnergyJ,
                        isCharging = isChargingDir,
                        isScreenOn = isScreenOn,
                        packageName = if (isScreenOn) activeFgPackage else null
                    )
                )
                val cutoff = now - 360_000L
                while (rollingIntervals.isNotEmpty() && rollingIntervals.first().endMs < cutoff) {
                    rollingIntervals.removeFirst()
                }
            }
        }

        // Separate strict Mode 3 discharge power ledger (discharging sessions only, 1 ms .. 10,000 ms)
        if (!isChargingDir) {
            dischargePowerLedger = dischargePowerLedger.recordSample(session.id, now, r.powerWatts)
            appContainer.telemetryBus.updateDischargeLedger(dischargePowerLedger)
        } else {
            // Do not wipe a paused discharge ledger (it may resume within <= 120s); just publish current snapshot
            appContainer.telemetryBus.updateDischargeLedger(dischargePowerLedger)
        }

        // Accumulate today's whole-device screen-on and total discharge counters
        if (!isChargingDir && validDtMs > 0L) {
            if (stepMah != null && stepMah > 0.0) todayLiveDischargeMah += stepMah
            if (stepEnergyJ != null && stepEnergyJ > 0.0) todayLiveDischargeEnergyJ += stepEnergyJ
            if (isScreenOn && stepEnergyJ != null && stepEnergyJ > 0.0) {
                todayScreenOnEnergyJ += stepEnergyJ
                todayScreenOnCoveredMs += validDtMs
                todayScreenOnValidIntervals++
            }
        }

        // Prepare raw battery sample (skip DB insert on sub-second transition flushes to avoid sample noise)
        val pendingRawSample: RawBatterySampleEntity? = if (persistRawSample) {
            RawBatterySampleEntity(
                sessionId = session.id,
                timestamp = now,
                levelPct = r.levelPct.coerceAtLeast(0),
                chargeCounterUah = r.chargeCounterUah,
                currentMicroAmps = r.currentMicroAmps,
                voltageMv = r.voltageMv,
                powerWatts = r.powerWatts,
                tempTenthsC = r.tempTenthsC,
                isCharging = isChargingDir,
                powerSource = r.powerSource,
                isScreenOn = isScreenOn,
                foregroundPackage = if (isScreenOn) activeFgPackage else null,
                gapBeforeMs = gapBeforeMs
            )
        } else null

        // Attribute step discharge to the SINGLE active focused app (ONLY when screen ON & NOT charging!)
        val stepFgDtMs = if (lastFgTickMs > 0L) {
            minOf(validDtMs, (now - lastFgTickMs).coerceAtLeast(0L))
        } else validDtMs
        if (isScreenOn && activeFgPackage != null && stepFgDtMs > 0L) {
            if (isChargingDir) {
                activeFgChargingMs += stepFgDtMs
            } else {
                activeFgOnBatteryMs += stepFgDtMs
                if (stepMah != null) {
                    activeFgMah += stepMah
                    activeFgSampleCount++
                }
                if (stepEnergyJ != null) {
                    activeFgEnergyJ += stepEnergyJ
                }
            }
            lastFgTickMs = now
        }

        // Update Mode 4 whole-device screen-on energy strictly since activation (or midnight roll)
        val m4 = appContainer.telemetryBus.mode4.value
        if (m4.active && isScreenOn && !isChargingDir && validDtMs > 0L) {
            val addedJ = stepEnergyJ ?: 0.0
            appContainer.telemetryBus.updateMode4(
                m4.copy(
                    deviceScreenOnEnergyJ = m4.deviceScreenOnEnergyJ + addedJ,
                    deviceScreenOnCoveredMs = m4.deviceScreenOnCoveredMs + if (addedJ > 0.0) validDtMs else 0L,
                    deviceScreenOnValidIntervals = m4.deviceScreenOnValidIntervals + if (addedJ > 0.0) 1 else 0,
                    consumedMah = m4.consumedMah + (stepMah ?: 0.0),
                    screenOnMs = m4.screenOnMs + validDtMs,
                    totalEnergyJ = m4.totalEnergyJ + addedJ
                )
            )
        }

        // Advance O(1) incremental checkpoint & persist sample + session + checkpoint atomically.
        // Sub-second non-persisted flushes reuse the existing checkpoint breakdown so watermarks stay exact.
        var insertedSampleForTail: RawBatterySampleEntity? = null
        var committedCheckpoint: BatterySessionCheckpointEntity? = null
        var runningResult: RunningSessionUpdate
        val currentMah = r.chargeCounterUah?.div(1000.0)
        if (pendingRawSample != null) {
            val db = appContainer.database
            var txResult = buildRunningSessionUpdate(
                session = session,
                reading = r,
                powerBreakdown = IncrementalBatteryReducer.toBreakdown(
                    activeSessionCheckpoint ?: IncrementalBatteryReducer.emptyCheckpoint(session.id, isChargingDir, now)
                ),
                isChargingDir = isChargingDir,
                isScreenOn = isScreenOn,
                now = now,
                validDtMs = validDtMs,
                stepMah = stepMah,
                stepEnergyJ = stepEnergyJ,
                incrementSampleCount = true
            )
            db.withTransaction {
                val insertedSampleId = batteryDao.insertSample(pendingRawSample)
                val persistedSample = pendingRawSample.copy(id = insertedSampleId)
                insertedSampleForTail = persistedSample

                val baseCkpt = activeSessionCheckpoint?.takeIf {
                    it.sessionId == session.id && it.isCharging == isChargingDir
                } ?: loadOrRebuildCheckpointLocked(session, batteryDao, now)

                val nextCkpt = when (val step = IncrementalBatteryReducer.advance(baseCkpt, persistedSample, nowMs = now)) {
                    is IncrementalBatteryReducer.StepResult.Updated -> step.checkpoint
                    is IncrementalBatteryReducer.StepResult.IgnoredDuplicate -> step.checkpoint
                    is IncrementalBatteryReducer.StepResult.NeedsRebuild -> {
                        val allSamples = batteryDao.getSamplesForSession(session.id)
                        IncrementalBatteryReducer.rebuildFromSamples(
                            sessionId = session.id,
                            samples = allSamples,
                            isCharging = isChargingDir,
                            nowMs = now,
                            boundaryScreenOffMah = if (isChargingDir) null else session.boundaryScreenOffMah,
                            boundaryScreenOffEnergyJ = if (isChargingDir) null else session.boundaryScreenOffEnergyJ,
                            screenOffMahUnavailable = if (isChargingDir) false else session.screenOffMahUnavailable,
                            screenOffIntervalCount = session.screenOffIntervalCount
                        )
                    }
                }
                committedCheckpoint = nextCkpt
                val bd = IncrementalBatteryReducer.toBreakdown(nextCkpt)
                txResult = buildRunningSessionUpdate(
                    session = session,
                    reading = r,
                    powerBreakdown = bd,
                    isChargingDir = isChargingDir,
                    isScreenOn = isScreenOn,
                    now = now,
                    validDtMs = validDtMs,
                    stepMah = stepMah,
                    stepEnergyJ = stepEnergyJ,
                    incrementSampleCount = true
                )
                batteryDao.updateSession(txResult.session)
                batteryDao.upsertCheckpoint(nextCkpt)
            }
            runningResult = txResult
        } else {
            val curCkpt = activeSessionCheckpoint?.takeIf { it.sessionId == session.id }
                ?: loadOrRebuildCheckpointLocked(session, batteryDao, now)
            committedCheckpoint = curCkpt
            val bd = IncrementalBatteryReducer.toBreakdown(curCkpt)
            runningResult = buildRunningSessionUpdate(
                session = session,
                reading = r,
                powerBreakdown = bd,
                isChargingDir = isChargingDir,
                isScreenOn = isScreenOn,
                now = now,
                validDtMs = validDtMs,
                stepMah = stepMah,
                stepEnergyJ = stepEnergyJ,
                incrementSampleCount = false
            )
            batteryDao.updateSession(runningResult.session)
        }
        if (runningResult.updatedScreenOffAccountedMs != null) {
            lastScreenOffAccountedMs = runningResult.updatedScreenOffAccountedMs!!
        }
        insertedSampleForTail?.let { recordTailSample(it) }
        activeSessionCheckpoint = committedCheckpoint
        val updatedSess = runningResult.session
        val runningAvgCurrentMa = runningResult.runningAvgCurrentMa
        val runningOnRateMahH = runningResult.runningOnRateMahH
        val runningOffRateMahH = runningResult.runningOffRateMahH
        activeSession = updatedSess

        lastSampleTimestampMs = now
        lastSamplePowerW = r.powerWatts
        lastSampleCurrentMicroAmps = r.currentMicroAmps
        lastSampleChargeUah = r.chargeCounterUah

        // Publish live snapshot to UI & Overlays
        val signedCurrentMa = r.currentMicroAmps?.div(1000.0)
        val intervalsSnapshot = synchronized(rollingIntervals) { rollingIntervals.toList() }
        val dev1mW = BatteryMathEngine.computeRollingPowerWatts(intervalsSnapshot, now, 60_000L, null, dischargingOnly = true)
        val dev5mW = BatteryMathEngine.computeRollingPowerWatts(intervalsSnapshot, now, 300_000L, null, dischargingOnly = true)
        appContainer.telemetryBus.updateBattery(
            LiveBatterySnapshot(
                levelPct = r.levelPct,
                isCharging = isChargingDir,
                statusLabel = r.statusLabel,
                healthLabel = r.healthLabel,
                technology = r.technology,
                isPresent = r.isPresent,
                remainingChargeMah = currentMah,
                remainingEnergyWh = r.remainingEnergyWh,
                currentChargeUah = r.chargeCounterUah,
                currentMa = signedCurrentMa,
                voltageV = r.voltageMv?.div(1000.0),
                powerWatts = r.powerWatts,
                temperatureC = r.tempTenthsC?.div(10.0),
                cycleCount = r.cycleCount,
                powerSource = r.powerSource,
                systemTimeToFullMs = r.systemTimeToFullMs,
                activeSessionId = updatedSess.id,
                activeSessionType = updatedSess.sessionType,
                activeSessionStartTimeMs = updatedSess.startTime,
                activeSessionInitialPct = updatedSess.initialPct,
                activeSessionStartChargeUah = activeSessionStartChargeUah,
                activeSessionDurationMs = updatedSess.durationMs,
                activeSessionScreenOnMs = updatedSess.screenOnMs,
                activeSessionScreenOffMs = updatedSess.screenOffMs,
                activeSessionDeltaMah = updatedSess.deltaMah,
                activeSessionEnergyJ = updatedSess.totalEnergyJ,
                activeSessionScreenOnMah = updatedSess.screenOnMah,
                activeSessionScreenOffMah = updatedSess.screenOffMah,
                activeSessionScreenOnEnergyJ = updatedSess.screenOnEnergyJ ?: 0.0,
                activeSessionScreenOffEnergyJ = updatedSess.screenOffEnergyJ ?: 0.0,
                activeSessionAvgPowerW = updatedSess.avgPowerW,
                activeSessionPeakPowerW = updatedSess.maxPowerW,
                activeSessionScreenOnAvgPowerW = updatedSess.screenOnAvgPowerW,
                activeSessionScreenOffAvgPowerW = updatedSess.screenOffAvgPowerW,
                activeSessionAvgRateMahPerHr = runningAvgCurrentMa,
                activeSessionScreenOnRateMahPerHr = runningOnRateMahH,
                activeSessionScreenOffRateMahPerHr = runningOffRateMahH,
                wholeDeviceAvgPower1mW = dev1mW,
                wholeDeviceAvgPower5mW = dev5mW,
                lastMeasurementEpochMs = now,
                chargeCounterSupported = r.chargeCounterUah != null
            )
        )
        val curHealth = appContainer.telemetryBus.health.value
        appContainer.telemetryBus.updateHealth(
            curHealth.copy(
                serviceRunning = true,
                lastCollectionEpochMs = now
            )
        )

        // Optional thermal alert
        val tempC = r.tempTenthsC?.div(10.0)
        if (currentSettings.alertTempEnabled && tempC != null && tempC >= currentSettings.alertHighBatteryTempC &&
            (now - lastTempAlertMs) > 600_000L
        ) {
            lastTempAlertMs = now
            postAlertNotification(
                NOTIF_ID_TEMP_ALERT,
                "High Battery Temperature (${"%.1f".format(tempC)}°C)",
                "Battery temperature exceeded your ${currentSettings.alertHighBatteryTempC.toInt()}°C threshold."
            )
        }
    }

    /**
     * Closes a pure discharging screen-off interval `[T_off, T_plug]` when external power is
     * connected while the screen is still off. Calculates the exact boundary-sample discharge
     * delta (`Q_off - Q_plug`), records the `SCREEN_OFF` row without charging interruption,
     * updates the discharging session BEFORE finalization, re-anchors screen-off tracking for the
     * upcoming charging segment, and triggers a network sync for the completed sleep span.
     */
    private suspend fun closeDischargingScreenOffSpanLocked(
        now: Long,
        reading: HardwareBatteryReading,
        session: BatterySessionEntity
    ): BatterySessionEntity {
        val prevOffStartMs = screenStateStartMs
        val offDurationMs = (now - prevOffStartMs).coerceAtLeast(0L)
        val boundaryDelta = BatteryMathEngine.computeScreenOffBoundaryDischarge(
            startChargeUah = screenOffStartChargeUah,
            endChargeUah = reading.chargeCounterUah,
            startLevelPct = screenOffStartLevelPct,
            endLevelPct = reading.levelPct,
            hadChargingInterruption = false
        )
        val estOffEnergyJ = if (boundaryDelta.dischargeMah != null &&
            reading.voltageMv != null && reading.voltageMv > 0
        ) {
            boundaryDelta.dischargeMah * (reading.voltageMv / 1000.0) * 3.6
        } else null

        if (currentSettings.screenTimeTrackingEnabled && offDurationMs >= 1_000L) {
            appContainer.database.usageDao().insertRawScreenSession(
                RawScreenSessionEntity(
                    type = SessionTypes.SCREEN_OFF,
                    startTime = prevOffStartMs,
                    endTime = now,
                    localDate = TimeAndFormatUtils.formatLocalDate(prevOffStartMs),
                    startChargeUah = screenOffStartChargeUah,
                    endChargeUah = reading.chargeCounterUah,
                    startLevelPct = screenOffStartLevelPct,
                    endLevelPct = reading.levelPct.takeIf { it >= 0 },
                    hadChargingInterruption = false,
                    deviceDischargeMah = boundaryDelta.dischargeMah,
                    deviceEnergyJ = estOffEnergyJ,
                    quality = boundaryDelta.quality,
                    isAggregated = false
                )
            )
        }

        val sessOffStart = maxOf(prevOffStartMs, lastScreenOffAccountedMs, session.startTime)
        val remainingOffForSession = (now - sessOffStart).coerceAtLeast(0L)
        val nextIntervalCount = session.screenOffIntervalCount + 1
        val validBoundary = boundaryDelta.dischargeMah != null
        val nextBoundaryOffMah: Double?
        val nextBoundaryOffEnergyJ: Double?
        val nextUnavailable: Boolean
        if (validBoundary && !session.screenOffMahUnavailable) {
            nextBoundaryOffMah = addNullable(session.boundaryScreenOffMah, boundaryDelta.dischargeMah)
            nextBoundaryOffEnergyJ = addNullable(session.boundaryScreenOffEnergyJ, estOffEnergyJ)
            nextUnavailable = false
        } else {
            nextBoundaryOffMah = null
            nextBoundaryOffEnergyJ = null
            nextUnavailable = true
        }

        val endChargeMah = reading.chargeCounterUah?.div(1000.0) ?: session.finalChargeMah
        val updatedDeltaMah = SessionContinuityEngine.computeSegmentIsolatedDeltaMah(
            baseDeltaMah = segmentBaseDeltaMah,
            segmentStartChargeMah = segmentStartChargeMah,
            currentChargeMah = endChargeMah,
            isCharging = false,
            fallbackAccumulatedMah = session.deltaMah
        ) ?: session.deltaMah
        val (resolvedOnMah, resolvedOffMah) = BatteryMathEngine.resolveSessionBoundaryMahSplit(
            totalSessionMah = updatedDeltaMah,
            sampleScreenOnMah = session.screenOnMah,
            sampleScreenOffMah = null,
            boundaryScreenOffMah = nextBoundaryOffMah,
            screenOffMahUnavailable = nextUnavailable
        )

        val updatedSession = session.copy(
            finalPct = reading.levelPct.takeIf { it >= 0 } ?: session.finalPct,
            finalChargeMah = endChargeMah,
            deltaMah = updatedDeltaMah,
            screenOffMs = session.screenOffMs + remainingOffForSession,
            screenOnMah = resolvedOnMah,
            screenOffMah = resolvedOffMah,
            screenOffEnergyJ = if (nextUnavailable) null else nextBoundaryOffEnergyJ,
            boundaryScreenOffMah = nextBoundaryOffMah,
            boundaryScreenOffEnergyJ = nextBoundaryOffEnergyJ,
            screenOffMahUnavailable = nextUnavailable,
            screenOffIntervalCount = nextIntervalCount
        )

        // Prevent finalizeBatterySessionLocked from double-counting remainingOffForSession
        lastScreenOffAccountedMs = now

        // Re-anchor screen-off tracking cleanly for the incoming charging segment [T_plug, ...]
        screenStateStartMs = now
        screenOffStartChargeUah = reading.chargeCounterUah
        screenOffStartLevelPct = reading.levelPct.takeIf { it >= 0 }
        screenOffHadCharging = true

        if (currentSettings.networkMonitoringEnabled && prevOffStartMs > 0L) {
            serviceScope.launch {
                runCatching { appContainer.aggregationEngine.runAggregation() }
                runCatching {
                    refreshNetworkAndTodayCounters(
                        forceNetworkRead = true,
                        sinceEpochMs = prevOffStartMs
                    )
                }
            }
        }
        return updatedSession
    }

    private suspend fun finalizeBatterySessionLocked(
        session: BatterySessionEntity,
        endTimeMs: Long,
        batteryDao: com.example.data.db.BatteryDao,
        overrideFinalDurationMs: Long? = null
    ) {
        val samples = batteryDao.getSamplesForSession(session.id)
        val isCharging = session.sessionType == SessionTypes.CHARGING
        val powerBreakdown = BatteryMathEngine.computeSessionPowerBreakdown(samples, isCharging)
        val compressedProfile = BatteryMathEngine.compressSessionProfile(samples)

        val capacityEval = BatteryMathEngine.evaluateSessionCapacity(
            isCharging = isCharging,
            initialPct = session.initialPct,
            finalPct = session.finalPct,
            initialChargeMah = session.initialChargeMah,
            finalChargeMah = session.finalChargeMah
        )

        // Segment-isolated duration so opposite-direction interruptions or app-closed gaps NEVER inflate session duration
        val finalDurationMs = overrideFinalDurationMs ?: SessionContinuityEngine.computeSegmentIsolatedDurationMs(
            baseDurationMs = segmentBaseDurationMs,
            segmentStartMs = segmentStartMs,
            nowMs = endTimeMs
        )
        val rawFinalScreenOffMs = if (!isScreenOn && overrideFinalDurationMs == null && session.id == activeSession?.id) {
            val sessOffStart = maxOf(screenStateStartMs, lastScreenOffAccountedMs, session.startTime)
            val extraOff = (endTimeMs - sessOffStart).coerceAtLeast(0L)
            lastScreenOffAccountedMs = endTimeMs
            session.screenOffMs + extraOff
        } else {
            session.screenOffMs
        }
        val finalScreenOnMs = session.screenOnMs.coerceIn(0L, finalDurationMs)
        val finalScreenOffMs = rawFinalScreenOffMs.coerceIn(0L, (finalDurationMs - finalScreenOnMs).coerceAtLeast(0L))
        val finalActiveDurMs = (finalDurationMs - powerBreakdown.plateauExcludedMs).coerceAtLeast(0L)
        val finalTotalEnergyJ = if (isCharging) {
            powerBreakdown.activeEnergyJ ?: session.totalEnergyJ
        } else {
            session.totalEnergyJ
        }
        val effectiveCurrentDurMs = if (isCharging && finalActiveDurMs > 0L) finalActiveDurMs else finalDurationMs
        val finalAvgCurrentMa = BatteryMathEngine.computeAverageCurrentMa(session.deltaMah, effectiveCurrentDurMs)
            ?: powerBreakdown.activeCurrentMa
            ?: session.avgCurrentMa
        val finalScreenOnEnergyJ = powerBreakdown.screenOnEnergyJ ?: session.screenOnEnergyJ
        val effectiveBoundaryOffMah = if (isCharging) null else session.boundaryScreenOffMah
        val effectiveBoundaryOffEnergyJ = if (isCharging) null else session.boundaryScreenOffEnergyJ
        val effectiveOffUnavailable = if (isCharging) false else session.screenOffMahUnavailable
        val finalScreenOffEnergyJ = when {
            effectiveOffUnavailable -> null
            effectiveBoundaryOffEnergyJ != null -> effectiveBoundaryOffEnergyJ
            else -> powerBreakdown.screenOffEnergyJ ?: session.screenOffEnergyJ
        }
        val totalSessMah = session.deltaMah
        val (finalScreenOnMah, finalScreenOffMah) = BatteryMathEngine.resolveSessionBoundaryMahSplit(
            totalSessionMah = totalSessMah,
            sampleScreenOnMah = powerBreakdown.screenOnMah ?: session.screenOnMah,
            sampleScreenOffMah = powerBreakdown.screenOffMah ?: session.screenOffMah,
            boundaryScreenOffMah = effectiveBoundaryOffMah,
            screenOffMahUnavailable = effectiveOffUnavailable
        )

        val fallbackScreenOffAvgW = BatteryMathEngine.computeAveragePowerWatts(finalScreenOffEnergyJ, finalScreenOffMs)

        val finalized = session.copy(
            endTime = endTimeMs,
            durationMs = finalDurationMs,
            activeDurationMs = finalActiveDurMs,
            screenOnMs = finalScreenOnMs,
            screenOffMs = finalScreenOffMs,
            screenOnMah = finalScreenOnMah,
            screenOffMah = finalScreenOffMah,
            screenOnEnergyJ = finalScreenOnEnergyJ,
            screenOffEnergyJ = finalScreenOffEnergyJ,
            totalEnergyJ = finalTotalEnergyJ,
            avgCurrentMa = finalAvgCurrentMa,
            avgPowerW = powerBreakdown.overallAvgW ?: session.avgPowerW,
            minPowerW = powerBreakdown.overallMinW ?: session.minPowerW,
            maxPowerW = powerBreakdown.overallMaxW ?: session.maxPowerW,
            screenOnMinPowerW = powerBreakdown.screenOnMinW,
            screenOnAvgPowerW = powerBreakdown.screenOnAvgW ?: session.screenOnAvgPowerW,
            screenOnMaxPowerW = powerBreakdown.screenOnMaxW,
            screenOffMinPowerW = powerBreakdown.screenOffMinW,
            screenOffAvgPowerW = powerBreakdown.screenOffAvgW ?: fallbackScreenOffAvgW,
            screenOffMaxPowerW = powerBreakdown.screenOffMaxW,
            plateauExcludedMs = powerBreakdown.plateauExcludedMs,
            plateauUncertain = powerBreakdown.plateauUncertain,
            avgTempC = powerBreakdown.avgTempC ?: session.avgTempC,
            capacityEligible = capacityEval.eligible,
            estimatedCapacityMah = capacityEval.estimatedCapacityMah,
            eligibilityReason = capacityEval.reason,
            compressedProfileJson = compressedProfile,
            boundaryScreenOffMah = effectiveBoundaryOffMah,
            boundaryScreenOffEnergyJ = effectiveBoundaryOffEnergyJ,
            screenOffMahUnavailable = effectiveOffUnavailable,
            isFinalized = true
        )
        val ckptForDriftCheck = if (session.id == activeSession?.id) activeSessionCheckpoint else null
        val driftReport = ckptForDriftCheck?.takeIf { it.sampleCount > 0 && it.isCharging == isCharging }?.let { ckpt ->
            IncrementalBatteryReducer.compareWithFullScan(
                incremental = IncrementalBatteryReducer.toBreakdown(ckpt),
                fullScan = powerBreakdown
            )
        }

        appContainer.database.withTransaction {
            batteryDao.updateSession(finalized)
            batteryDao.deleteCheckpointForSession(session.id)
            if (driftReport != null && driftReport.hasDrift) {
                appContainer.database.monitoringEventDao().insert(
                    MonitoringEventEntity(
                        timestamp = endTimeMs,
                        category = "BATTERY_INCR_DRIFT",
                        status = "WARN",
                        message = "Session #${session.id} drift verified & corrected by full scan: ${driftReport.summary}"
                    )
                )
            }
            if (capacityEval.eligible && capacityEval.estimatedCapacityMah != null && capacityEval.deltaMah != null) {
                batteryDao.insertHealthRecord(
                    BatteryHealthRecordEntity(
                        sessionId = finalized.id,
                        sessionType = finalized.sessionType,
                        timestamp = endTimeMs,
                        deltaMah = capacityEval.deltaMah,
                        deltaPct = capacityEval.deltaPct,
                        estimatedCapacityMah = capacityEval.estimatedCapacityMah,
                        quality = MeasurementQuality.MEASURED,
                        isOutlier = false
                    )
                )
            }
        }
        if (session.id == activeSession?.id) {
            activeSessionTailSamples.clear()
            activeSessionCheckpoint = null
        }
    }

    /**
     * Pre-backup quiesce protocol:
     * 1. Stop sampling/ticker/maintenance loops immediately.
     * 2. Cleanly terminate every active session (battery, network, external power, USB),
     *    stop foreground-time and screen-time tracking up to [cutoffMs], and flush TrueBattery delta.
     * 3. Run final aggregation so all hourly/daily aggregates reflect completed sessions up to [cutoffMs].
     * 4. Execute [snapshotBlock] while everything remains paused, then cleanly resume post-cutoff.
     */
    private suspend fun performBackupQuiesceAndSnapshot(
        snapshotBlock: suspend (cutoffMs: Long) -> Unit,
        reloadSettingsOnResume: Boolean = false
    ) {
        isBackupQuiescing = true
        val oldSampling = samplingJob
        val oldTicker = liveTickerJob
        val oldMaintenance = maintenanceJob
        samplingJob = null
        liveTickerJob = null
        oldMaintenance?.cancel()
        maintenanceJob = null
        oldSampling?.cancel()
        oldTicker?.cancel()
        runCatching { oldSampling?.join() }
        runCatching { oldTicker?.join() }
        runCatching { oldMaintenance?.join() }

        var cutoffMs = System.currentTimeMillis()
        try {
            stateMutex.withLock {
                cutoffMs = System.currentTimeMillis()
                val batteryDao = appContainer.database.batteryDao()
                val usbDao = appContainer.database.usbAndPowerDao()
                val usageDao = appContainer.database.usageDao()

                // 1. Flush any open battery/foreground/screen slice cleanly at cutoffMs
                val reading = readHardwareBattery(cutoffMs)
                val lastFgPkgAtCutoff = if (isScreenOn) activeFgPackage else null
                if (activeFgPackage != null) {
                    closeActiveForegroundIntervalLocked(cutoffMs)
                }
                if (isScreenOn) {
                    if (currentSettings.screenTimeTrackingEnabled &&
                        screenStateStartMs > 0L &&
                        cutoffMs > screenStateStartMs
                    ) {
                        usageDao.insertRawScreenSession(
                            RawScreenSessionEntity(
                                type = SessionTypes.SCREEN_ON,
                                startTime = screenStateStartMs,
                                endTime = cutoffMs,
                                localDate = TimeAndFormatUtils.formatLocalDate(screenStateStartMs),
                                startChargeUah = null,
                                endChargeUah = reading.chargeCounterUah,
                                startLevelPct = null,
                                endLevelPct = reading.levelPct.takeIf { it >= 0 },
                                hadChargingInterruption = false,
                                deviceDischargeMah = null,
                                deviceEnergyJ = null,
                                quality = MeasurementQuality.MEASURED,
                                isAggregated = false
                            )
                        )
                    }
                } else if (currentSettings.screenTimeTrackingEnabled &&
                    screenStateStartMs > 0L &&
                    (cutoffMs - screenStateStartMs) >= 1_000L
                ) {
                    val boundaryDelta = BatteryMathEngine.computeScreenOffBoundaryDischarge(
                        startChargeUah = screenOffStartChargeUah,
                        endChargeUah = reading.chargeCounterUah,
                        startLevelPct = screenOffStartLevelPct,
                        endLevelPct = reading.levelPct,
                        hadChargingInterruption = screenOffHadCharging
                    )
                    val estOffEnergyJ = if (boundaryDelta.dischargeMah != null &&
                        reading.voltageMv != null && reading.voltageMv > 0
                    ) {
                        boundaryDelta.dischargeMah * (reading.voltageMv / 1000.0) * 3.6
                    } else null
                    usageDao.insertRawScreenSession(
                        RawScreenSessionEntity(
                            type = SessionTypes.SCREEN_OFF,
                            startTime = screenStateStartMs,
                            endTime = cutoffMs,
                            localDate = TimeAndFormatUtils.formatLocalDate(screenStateStartMs),
                            startChargeUah = screenOffStartChargeUah,
                            endChargeUah = reading.chargeCounterUah,
                            startLevelPct = screenOffStartLevelPct,
                            endLevelPct = reading.levelPct.takeIf { it >= 0 },
                            hadChargingInterruption = screenOffHadCharging,
                            deviceDischargeMah = boundaryDelta.dischargeMah,
                            deviceEnergyJ = estOffEnergyJ,
                            quality = boundaryDelta.quality,
                            isAggregated = false
                        )
                    )
                }
                // Clear both screen-on and foreground checkpoints so post-crash recovery cannot double-count
                runCatching {
                    appContainer.settingsStore.updateOpenTrackingCheckpoints(0L, 0L, null, 0L, 0L)
                }

                appContainer.telemetryBus.setAccessibilityResolution(null, 0L)
                appContainer.telemetryBus.updateForeground(
                    appContainer.telemetryBus.foreground.value.copy(
                        packageName = null,
                        appName = null,
                        activeSessionElapsedMs = 0L,
                        activeSessionMah = 0.0,
                        activeSessionEnergyJ = 0.0
                    )
                )

                // 2. Capture a final hardware battery sample up to exact cutoffMs, then finalize active & stray sessions
                activeSession?.let { active ->
                    val isChargingDir = active.sessionType == SessionTypes.CHARGING
                    val finalChargeMah = reading.chargeCounterUah?.div(1000.0) ?: active.finalChargeMah
                    val finalPct = reading.levelPct.takeIf { it >= 0 } ?: active.finalPct
                    val updatedSampleCount = if (cutoffMs > lastSampleTimestampMs) {
                        val gapBeforeMs = if (lastSampleTimestampMs > 0L) {
                            val dt = (cutoffMs - lastSampleTimestampMs).coerceAtLeast(0L)
                            if (dt > BatteryMathEngine.MAX_VALID_INTEGRATION_GAP_MS) dt else 0L
                        } else 0L
                        val finalSample = RawBatterySampleEntity(
                            sessionId = active.id,
                            timestamp = cutoffMs,
                            levelPct = finalPct.coerceAtLeast(0),
                            chargeCounterUah = reading.chargeCounterUah,
                            currentMicroAmps = reading.currentMicroAmps,
                            voltageMv = reading.voltageMv,
                            powerWatts = reading.powerWatts,
                            tempTenthsC = reading.tempTenthsC,
                            isCharging = isChargingDir,
                            powerSource = reading.powerSource,
                            isScreenOn = isScreenOn,
                            foregroundPackage = lastFgPkgAtCutoff,
                            gapBeforeMs = gapBeforeMs
                        )
                        val insertedId = batteryDao.insertSample(finalSample)
                        recordTailSample(finalSample.copy(id = insertedId))
                        active.sampleCount + 1
                    } else {
                        active.sampleCount
                    }
                    val updatedDeltaMah = when {
                        segmentStartChargeMah != null && finalChargeMah != null -> {
                            val segDelta = if (isChargingDir) {
                                (finalChargeMah - segmentStartChargeMah!!).coerceAtLeast(0.0)
                            } else {
                                (segmentStartChargeMah!! - finalChargeMah).coerceAtLeast(0.0)
                            }
                            (segmentBaseDeltaMah ?: 0.0) + segDelta
                        }
                        else -> active.deltaMah
                    }
                    val refreshedActive = active.copy(
                        finalPct = finalPct,
                        finalChargeMah = finalChargeMah,
                        deltaMah = updatedDeltaMah,
                        sampleCount = updatedSampleCount
                    )
                    finalizeBatterySessionLocked(
                        session = refreshedActive,
                        endTimeMs = cutoffMs,
                        batteryDao = batteryDao
                    )
                    activeSession = null
                }
                for (stray in batteryDao.getAllActiveSessions()) {
                    finalizeBatterySessionLocked(
                        session = stray,
                        endTimeMs = maxOf(cutoffMs, stray.startTime),
                        batteryDao = batteryDao,
                        overrideFinalDurationMs = (maxOf(cutoffMs, stray.startTime) - stray.startTime).coerceAtLeast(0L)
                    )
                }
                segmentStartMs = 0L
                segmentBaseDurationMs = 0L
                segmentStartChargeMah = null
                segmentBaseDeltaMah = null
                activeSessionStartChargeUah = null
                lastSampleTimestampMs = 0L
                lastSamplePowerW = null
                lastSampleCurrentMicroAmps = null
                dischargePowerLedger = DischargePowerLedger()

                // 3. Close any open External Power event & open USB peripheral connections
                usbDao.getActiveExternalPowerEvent()?.let { activePower ->
                    val endAt = maxOf(cutoffMs, activePower.startTime)
                    usbDao.updateExternalPowerEvent(
                        activePower.copy(
                            endTime = endAt,
                            finalPct = reading.levelPct.takeIf { it >= 0 } ?: activePower.finalPct,
                            durationMs = (endAt - activePower.startTime).coerceAtLeast(0L)
                        )
                    )
                }
                usbController.closeAllOpenConnectionsForBackup(cutoffMs)

                // 4. Finalize active network monitoring session & compact samples up to cutoffMs
                appContainer.advancedNetworkMonitor.finalizeForBackupQuiesce(cutoffMs)

                // 5. Final True Battery delta tick & final aggregation up to cutoffMs
                if (currentSettings.trueBatteryEnabled) {
                    runCatching { appContainer.trueBatteryCollector.collectDeltaTick(cutoffMs) }
                    lastTrueBatteryCollectMs = cutoffMs
                }
                appContainer.aggregationEngine.runAggregation()
                runCatching { reloadTodayCommittedCache() }

                // 6. Take backup snapshot or execute atomic restore strictly inside the paused window
                snapshotBlock(cutoffMs)
            }
        } finally {
            // 7. Re-anchor tracking strictly AFTER cutoffMs and resume enabled monitors
            val resumeNow = maxOf(System.currentTimeMillis(), cutoffMs + 1L)
            stateMutex.withLock {
                if (reloadSettingsOnResume) {
                    currentSettings = runCatching { appContainer.settingsStore.getCurrent() }
                        .getOrDefault(currentSettings)
                    runCatching { reloadTodayCommittedCache() }
                }
                val pm = getSystemService(POWER_SERVICE) as? PowerManager
                isScreenOn = pm?.isInteractive ?: true
                screenStateStartMs = resumeNow
                lastScreenOffAccountedMs = if (isScreenOn) 0L else resumeNow
                lastClosedFgEndMs = maxOf(lastClosedFgEndMs, resumeNow)
                lastSampleTimestampMs = 0L
                val postReading = readHardwareBattery(resumeNow)
                screenOffStartChargeUah = if (isScreenOn) null else postReading.chargeCounterUah
                screenOffStartLevelPct = if (isScreenOn) null else postReading.levelPct.takeIf { it >= 0 }
                screenOffHadCharging = !isScreenOn && postReading.isCharging
                lastSampleChargeUah = postReading.chargeCounterUah
                if (isScreenOn && currentSettings.screenTimeTrackingEnabled) {
                    runCatching { appContainer.settingsStore.updateOpenScreenOnCheckpoint(resumeNow, resumeNow) }
                }
            }
            if (currentSettings.usbMonitoringEnabled) {
                runCatching { usbController.reconcileConnectedDevices(resumeNow) }
            }
            appContainer.advancedNetworkMonitor.resumeAfterBackupQuiesceIfEnabled()
            isBackupQuiescing = false
            syncPowerSavingMode(isOnCharge = isDeviceCurrentlyOnCharge())
        }
    }

    private suspend fun handleExternalPowerEventLocked(
        r: HardwareBatteryReading,
        usbDao: com.example.data.db.UsbAndPowerDao
    ) {
        val activePower = usbDao.getActiveExternalPowerEvent()
        val pluggedIn = r.powerSource != PowerSources.BATTERY

        if (pluggedIn) {
            if (activePower == null) {
                usbDao.insertExternalPowerEvent(
                    ExternalPowerEventEntity(
                        powerSource = r.powerSource,
                        startTime = r.timestamp,
                        endTime = null,
                        localDate = TimeAndFormatUtils.formatLocalDate(r.timestamp),
                        initialPct = r.levelPct.coerceAtLeast(0),
                        finalPct = r.levelPct.coerceAtLeast(0),
                        durationMs = 0L,
                        avgPowerW = r.powerWatts,
                        energyJ = 0.0
                    )
                )
            } else if (activePower.powerSource != r.powerSource) {
                // Power source switched (e.g., wireless pad -> wired USB cable): close old and record new insertion
                usbDao.updateExternalPowerEvent(
                    activePower.copy(
                        endTime = r.timestamp,
                        finalPct = r.levelPct.coerceAtLeast(0),
                        durationMs = (r.timestamp - activePower.startTime).coerceAtLeast(0L)
                    )
                )
                usbDao.insertExternalPowerEvent(
                    ExternalPowerEventEntity(
                        powerSource = r.powerSource,
                        startTime = r.timestamp,
                        endTime = null,
                        localDate = TimeAndFormatUtils.formatLocalDate(r.timestamp),
                        initialPct = r.levelPct.coerceAtLeast(0),
                        finalPct = r.levelPct.coerceAtLeast(0),
                        durationMs = 0L,
                        avgPowerW = r.powerWatts,
                        energyJ = 0.0
                    )
                )
            } else {
                usbDao.updateExternalPowerEvent(
                    activePower.copy(
                        finalPct = r.levelPct.coerceAtLeast(0),
                        durationMs = (r.timestamp - activePower.startTime).coerceAtLeast(0L),
                        avgPowerW = r.powerWatts ?: activePower.avgPowerW
                    )
                )
            }
        } else if (activePower != null) {
            usbDao.updateExternalPowerEvent(
                activePower.copy(
                    endTime = r.timestamp,
                    finalPct = r.levelPct.coerceAtLeast(0),
                    durationMs = (r.timestamp - activePower.startTime).coerceAtLeast(0L)
                )
            )
        }
    }

    private suspend fun refreshNetworkAndTodayCounters(
        forceNetworkRead: Boolean = false,
        persistToDb: Boolean = true,
        sinceEpochMs: Long = 0L
    ) {
        val now = System.currentTimeMillis()
        val installMs = appContainer.settingsStore.ensureInstallTimestamp()
        val (connType, connected, metered) = appContainer.networkAndUsageReader.readCurrentConnectionStatus()

        val todayStartMs = maxOf(TimeAndFormatUtils.startOfLocalDay(now), installMs)

        var wifiRx: Long? = null
        var wifiTx: Long? = null
        var mobRx: Long? = null
        var mobTx: Long? = null
        var tetherWifiRx: Long? = null
        var tetherWifiTx: Long? = null
        var tetherMobRx: Long? = null
        var tetherMobTx: Long? = null
        var statsAvail = false

        if (currentSettings.networkMonitoringEnabled && now > todayStartMs) {
            val netTotals = appContainer.networkAndUsageReader.readNetworkTotalsInWindow(
                startMs = todayStartMs,
                endMs = now,
                installEpochMs = installMs
            )
            wifiRx = netTotals.wifiRxBytes
            wifiTx = netTotals.wifiTxBytes
            mobRx = netTotals.mobileRxBytes
            mobTx = netTotals.mobileTxBytes
            tetherWifiRx = if (netTotals.statsAvailable) netTotals.tetheringWifiRxBytes else null
            tetherWifiTx = if (netTotals.statsAvailable) netTotals.tetheringWifiTxBytes else null
            tetherMobRx = if (netTotals.statsAvailable) netTotals.tetheringMobileRxBytes else null
            tetherMobTx = if (netTotals.statsAvailable) netTotals.tetheringMobileTxBytes else null
            statsAvail = netTotals.statsAvailable

            // Sync true per-hour OS network buckets (including midnight rollover for yesterday and long sleeps)
            // instead of dumping cumulative deltas into the current wake-up hour.
            if (persistToDb && statsAvail && (forceNetworkRead || (now - lastNetworkSyncMs) >= 30_000L)) {
                val todayStr = TimeAndFormatUtils.todayLocalDate(now)
                val includeYesterday = lastNetworkSyncedDate.isEmpty() || lastNetworkSyncedDate != todayStr
                val syncedHourly = syncRecentHourlyNetworkBuckets(
                    now = now,
                    installMs = installMs,
                    includeYesterday = includeYesterday,
                    sinceEpochMs = sinceEpochMs
                )
                if (!syncedHourly) {
                    persistNetworkToTodayAggregates(now, netTotals)
                }
                lastNetworkSyncedDate = todayStr
                lastNetworkSyncMs = now
            }
        }

        appContainer.telemetryBus.updateNetwork(
            LiveNetworkSnapshot(
                connectionType = connType,
                isConnected = connected,
                isMetered = metered,
                todayWifiRxBytes = wifiRx,
                todayWifiTxBytes = wifiTx,
                todayMobileRxBytes = mobRx,
                todayMobileTxBytes = mobTx,
                lastSyncEpochMs = now,
                statsAvailable = statsAvail,
                todayTetheringWifiRxBytes = tetherWifiRx,
                todayTetheringWifiTxBytes = tetherWifiTx,
                todayTetheringMobileRxBytes = tetherMobRx,
                todayTetheringMobileTxBytes = tetherMobTx
            )
        )

        // Evaluate relative mobile data warning milestone strictly when screen is ON
        // so wake-up emits a single aggregated warning with actual consumed bytes.
        if (persistToDb && statsAvail && isScreenOn && currentSettings.mobileRelativeWarningEnabled) {
            runCatching {
                checkMobileRelativeWarning(
                    nowMs = now,
                    liveTodayMobileBytes = (mobRx ?: 0L).coerceAtLeast(0L) + (mobTx ?: 0L).coerceAtLeast(0L)
                )
            }
        }

        reloadTodayCommittedCache()
        publishLiveCountersTick(now)
    }

    private suspend fun checkMobileRelativeWarning(
        nowMs: Long,
        liveTodayMobileBytes: Long
    ) {
        val s = currentSettings
        if (!s.mobileRelativeWarningEnabled || !isScreenOn) return
        val cycle = MobileDataCycleEngine.resolveBillingCycleWindow(s.billingCycleStartDay, nowMs)
        val todayDate = TimeAndFormatUtils.todayLocalDate(nowMs)
        val cycleRows = appContainer.database.usageDao()
            .getDailyAggregatesInRangeSync(cycle.startDate, cycle.endDate)
        val cycleUsed = MobileDataCycleEngine.computeCycleMobileBytes(
            dailyRows = cycleRows,
            cycle = cycle,
            todayDate = todayDate,
            liveTodayMobileBytes = liveTodayMobileBytes
        )
        val eval = MobileDataCycleEngine.evaluateRelativeWarning(
            enabled = true,
            stepMb = s.mobileRelativeWarningStepMb,
            allowanceGb = s.monthlyDataAllowanceGb,
            cycleStartDate = cycle.startDate,
            savedCycleStartDate = s.mobileRelativeWarningCycleStart,
            lastAlertedBytes = s.mobileRelativeWarningLastAlertedBytes,
            currentCycleMobileBytes = cycleUsed
        )
        if (eval.shouldPersistBaseline) {
            appContainer.settingsStore.update { cur ->
                cur.copy(
                    mobileRelativeWarningCycleStart = eval.nextCycleStartDate,
                    mobileRelativeWarningLastAlertedBytes = eval.nextBaselineBytes
                )
            }
        }
        if (eval.shouldTrigger && PermissionChecker.hasOverlayPermission(this)) {
            mobileWarningOverlay.show(
                stepDeltaBytes = eval.triggeredDeltaBytes,
                cycleUsedBytes = cycleUsed,
                todayMobileBytes = liveTodayMobileBytes,
                remainingBytes = eval.remainingBytes,
                side = s.mobileRelativeWarningSide
            )
        }
    }

    private suspend fun persistNetworkToTodayAggregates(
        now: Long,
        netTotals: DeviceNetworkWindowTotals
    ) = appContainer.aggregationEngine.withAggregationLock {
        val usageDao = appContainer.database.usageDao()
        val todayStr = TimeAndFormatUtils.todayLocalDate(now)
        val hourStart = TimeAndFormatUtils.startOfLocalHour(now)
        val parts = todayStr.split("-")
        if (parts.size != 3) return@withAggregationLock
        val year = parts[0].toInt()
        val month = parts[1].toInt()
        val day = parts[2].toInt()
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
        val hourOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY)

        // Store cumulative today network snapshot in current daily aggregate cleanly without double-counting
        val existingDev = usageDao.getHourlyDeviceAggregate(hourStart)
        val otherHours = usageDao.getHourlyDeviceAggregatesForDateSync(todayStr)
            .filter { it.hourStartEpoch != hourStart }
        val priorWifiRx = otherHours.mapNotNull { it.wifiRxBytes }.sum()
        val priorWifiTx = otherHours.mapNotNull { it.wifiTxBytes }.sum()
        val priorMobRx = otherHours.mapNotNull { it.mobileRxBytes }.sum()
        val priorMobTx = otherHours.mapNotNull { it.mobileTxBytes }.sum()

        val deltaWifiRx = netTotals.wifiRxBytes?.let { (it - priorWifiRx).coerceAtLeast(0L) }
        val deltaWifiTx = netTotals.wifiTxBytes?.let { (it - priorWifiTx).coerceAtLeast(0L) }
        val deltaMobRx = netTotals.mobileRxBytes?.let { (it - priorMobRx).coerceAtLeast(0L) }
        val deltaMobTx = netTotals.mobileTxBytes?.let { (it - priorMobTx).coerceAtLeast(0L) }

        val updatedDev = (existingDev ?: HourlyDeviceAggregateEntity(
            hourStartEpoch = hourStart,
            localDate = todayStr,
            year = year,
            month = month,
            dayOfMonth = day,
            hourOfDay = hourOfDay,
            screenOnMs = 0L,
            screenOffMs = 0L,
            wholeDeviceDischargeMah = null,
            screenOnDischargeMah = null,
            screenOffDischargeMah = null,
            appAttributedMah = null,
            unallocatedMah = null,
            reconciliationAdjustmentMah = null,
            totalEnergyJ = null,
            screenOffEnergyJ = null,
            wifiRxBytes = null,
            wifiTxBytes = null,
            mobileRxBytes = null,
            mobileTxBytes = null,
            quality = MeasurementQuality.MEASURED
        )).copy(
            wifiRxBytes = deltaWifiRx,
            wifiTxBytes = deltaWifiTx,
            mobileRxBytes = deltaMobRx,
            mobileTxBytes = deltaMobTx
        )
        val devChanged = existingDev == null ||
            existingDev.wifiRxBytes != deltaWifiRx ||
            existingDev.wifiTxBytes != deltaWifiTx ||
            existingDev.mobileRxBytes != deltaMobRx ||
            existingDev.mobileTxBytes != deltaMobTx

        if (devChanged) {
            usageDao.upsertMeasuredHourlyDevicePreservingRecovered(updatedDev)
        }

        // Load all today's hourly app rows ONCE (avoids O(N^2) DB reads per UID)
        val todayAppRowsByPkg = usageDao.getHourlyAppAggregatesForDate(todayStr)
            .groupBy { it.packageName }
        var anyAppChanged = false

        // Attribute per-UID network totals (including virtual UIDs such as UID_TETHERING / UID_REMOVED)
        for ((uid, totals) in netTotals.perUid) {
            if (totals.totalBytes <= 0L) continue
            val pkgs = appContainer.networkAndUsageReader.getPackageNamesForUid(uid)
            val primaryPkg = NetworkAndUsageStatsReader.resolveUidPackageKey(uid, pkgs) ?: continue

            val pkgTodayRows = todayAppRowsByPkg[primaryPkg].orEmpty()
            val curAppHour = pkgTodayRows.firstOrNull { it.hourStartEpoch == hourStart }

            var pWrx = 0L
            var pWtx = 0L
            var pMrx = 0L
            var pMtx = 0L
            for (r in pkgTodayRows) {
                if (r.hourStartEpoch == hourStart) continue
                pWrx += r.wifiRxBytes ?: 0L
                pWtx += r.wifiTxBytes ?: 0L
                pMrx += r.mobileRxBytes ?: 0L
                pMtx += r.mobileTxBytes ?: 0L
            }

            val nextWrx = (totals.wifiRxBytes - pWrx).coerceAtLeast(0L)
            val nextWtx = (totals.wifiTxBytes - pWtx).coerceAtLeast(0L)
            val nextMrx = (totals.mobileRxBytes - pMrx).coerceAtLeast(0L)
            val nextMtx = (totals.mobileTxBytes - pMtx).coerceAtLeast(0L)

            val rowChanged = curAppHour == null ||
                curAppHour.wifiRxBytes != nextWrx ||
                curAppHour.wifiTxBytes != nextWtx ||
                curAppHour.mobileRxBytes != nextMrx ||
                curAppHour.mobileTxBytes != nextMtx

            if (!rowChanged) continue

            if (pkgTodayRows.isEmpty()) {
                val identity = appContainer.networkAndUsageReader.resolveAppIdentity(primaryPkg, now)
                usageDao.upsertAppIdentity(identity)
            }

            val updatedApp = (curAppHour ?: HourlyAppAggregateEntity(
                packageName = primaryPkg,
                hourStartEpoch = hourStart,
                localDate = todayStr,
                year = year,
                month = month,
                dayOfMonth = day,
                hourOfDay = hourOfDay,
                totalForegroundMs = 0L,
                onBatteryForegroundMs = 0L,
                chargingForegroundMs = 0L,
                sessionCount = 0,
                launchCount = 0,
                attributedMah = null,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                measurementQuality = MeasurementQuality.MEASURED
            )).copy(
                wifiRxBytes = nextWrx,
                wifiTxBytes = nextWtx,
                mobileRxBytes = nextMrx,
                mobileTxBytes = nextMtx
            )
            usageDao.upsertMeasuredHourlyAppPreservingRecovered(updatedApp)
            anyAppChanged = true
        }

        if (devChanged || anyAppChanged) {
            appContainer.aggregationEngine.rebuildDailyAggregateForDate(todayStr)
            appContainer.aggregationEngine.onMeasuredDataChanged?.invoke("network_sync")
        }
    }

    /**
     * Syncs genuine OS per-hour Wi-Fi & Mobile buckets for today (and yesterday on first sync
     * or midnight rollover) directly into permanent hourly_device_aggregates and hourly_app_aggregates.
     * Returns true if OS hourly snapshots were returned and processed, false to trigger cumulative fallback.
     */
    private suspend fun syncRecentHourlyNetworkBuckets(
        now: Long,
        installMs: Long,
        includeYesterday: Boolean,
        sinceEpochMs: Long = 0L
    ): Boolean {
        val todayStartMs = maxOf(TimeAndFormatUtils.startOfLocalDay(now), installMs)
        val defaultStartMs = if (includeYesterday) {
            maxOf(TimeAndFormatUtils.startOfLocalDay(todayStartMs - 1_000L), installMs)
        } else {
            todayStartMs
        }
        val maxLookbackMs = TimeAndFormatUtils.startOfLocalDay(now - 7L * 86_400_000L)
        val syncStartMs = if (sinceEpochMs > 0L) {
            val sleepDayStartMs = TimeAndFormatUtils.startOfLocalDay(sinceEpochMs)
            maxOf(minOf(defaultStartMs, sleepDayStartMs), installMs, maxLookbackMs)
        } else {
            defaultStartMs
        }
        if (now <= syncStartMs) return false

        val targetHours = TimeAndFormatUtils.splitAcrossLocalHours(syncStartMs, now)
            .map { it.hourStartEpoch }
            .toSet()
        if (targetHours.isEmpty()) return false

        val snapshots = appContainer.networkAndUsageReader.readHistoricalHourlyNetworkBuckets(
            startMs = syncStartMs,
            endMs = now,
            targetHours = targetHours
        )
        if (!NetworkAndUsageStatsReader.hasCompleteDeviceHourlySnapshots(targetHours, snapshots)) {
            // A partial hourly read must not be committed as a complete daily history. Let the
            // cumulative device-total path handle this refresh instead.
            return false
        }

        val affectedDates = mutableSetOf<String>()
        var anyChanged = false
        val currentHourStart = TimeAndFormatUtils.startOfLocalHour(now)

        appContainer.aggregationEngine.withAggregationLock {
            val usageDao = appContainer.database.usageDao()
            val allHourKeys = snapshots.keys.sorted()
            val minHour = allHourKeys.first()
            val maxHour = allHourKeys.last()
            val existingDevs = usageDao.getHourlyDeviceAggregatesInEpochRange(minHour, maxHour)
                .associateBy { it.hourStartEpoch }
            val existingAppsByHourPkg = usageDao.getHourlyAppAggregatesInEpochRange(minHour, maxHour)
                .associateBy { it.hourStartEpoch to it.packageName }

            for (hourStart in allHourKeys) {
                val snap = snapshots[hourStart] ?: continue
                val dateStr = TimeAndFormatUtils.formatLocalDate(hourStart)
                val parts = dateStr.split("-")
                if (parts.size != 3) continue
                val year = parts[0].toIntOrNull() ?: continue
                val month = parts[1].toIntOrNull() ?: continue
                val day = parts[2].toIntOrNull() ?: continue
                val cal = java.util.Calendar.getInstance().apply { timeInMillis = hourStart }
                val hourOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY)
                val isSealed = currentSettings.sealedUntilEpochMs > 0L &&
                    hourStart < currentSettings.sealedUntilEpochMs

                // Unsealed hours accept authoritative clipped OS readings so previously inflated
                // multi-hour buckets self-heal down to true OS totals. Sealed hours only fill NULLs.
                fun mergeByte(existing: Long?, incoming: Long?): Long? = when {
                    incoming == null -> existing
                    existing == null -> incoming
                    isSealed -> existing
                    else -> incoming
                }

                val existingDev = existingDevs[hourStart]
                val nextDevWRx = mergeByte(existingDev?.wifiRxBytes, snap.deviceWifiRxBytes)
                val nextDevWTx = mergeByte(existingDev?.wifiTxBytes, snap.deviceWifiTxBytes)
                val nextDevMRx = mergeByte(existingDev?.mobileRxBytes, snap.deviceMobileRxBytes)
                val nextDevMTx = mergeByte(existingDev?.mobileTxBytes, snap.deviceMobileTxBytes)
                val devChanged = existingDev == null ||
                    existingDev.wifiRxBytes != nextDevWRx ||
                    existingDev.wifiTxBytes != nextDevWTx ||
                    existingDev.mobileRxBytes != nextDevMRx ||
                    existingDev.mobileTxBytes != nextDevMTx

                if (devChanged) {
                    usageDao.upsertMeasuredHourlyDevicePreservingRecovered(
                        (existingDev ?: HourlyDeviceAggregateEntity(
                            hourStartEpoch = hourStart,
                            localDate = dateStr,
                            year = year,
                            month = month,
                            dayOfMonth = day,
                            hourOfDay = hourOfDay,
                            screenOnMs = 0L,
                            screenOffMs = 0L,
                            wholeDeviceDischargeMah = null,
                            screenOnDischargeMah = null,
                            screenOffDischargeMah = null,
                            appAttributedMah = null,
                            unallocatedMah = null,
                            reconciliationAdjustmentMah = null,
                            totalEnergyJ = null,
                            screenOffEnergyJ = null,
                            wifiRxBytes = null,
                            wifiTxBytes = null,
                            mobileRxBytes = null,
                            mobileTxBytes = null,
                            quality = MeasurementQuality.MEASURED
                        )).copy(
                            wifiRxBytes = nextDevWRx,
                            wifiTxBytes = nextDevWTx,
                            mobileRxBytes = nextDevMRx,
                            mobileTxBytes = nextDevMTx
                        )
                    )
                    affectedDates.add(dateStr)
                    anyChanged = true
                }

                // Write only transports whose UID queries completed. If one transport is
                // incomplete, preserve its existing app fields instead of overwriting them.
                val wifiUidComplete = snap.hasCompleteWifiUidAttribution
                val mobileUidComplete = snap.hasCompleteMobileUidAttribution
                if (wifiUidComplete || mobileUidComplete) {
                    for ((primaryPkg, bytes) in snap.byPackage) {
                        val hasCompleteIncomingBytes =
                            (wifiUidComplete && (bytes.wifiRxBytes != null || bytes.wifiTxBytes != null)) ||
                                (mobileUidComplete && (bytes.mobileRxBytes != null || bytes.mobileTxBytes != null))
                        if (!hasCompleteIncomingBytes) continue

                        val curApp = existingAppsByHourPkg[hourStart to primaryPkg]
                        val nextWRx = if (wifiUidComplete) {
                            mergeByte(curApp?.wifiRxBytes, bytes.wifiRxBytes)
                        } else curApp?.wifiRxBytes
                        val nextWTx = if (wifiUidComplete) {
                            mergeByte(curApp?.wifiTxBytes, bytes.wifiTxBytes)
                        } else curApp?.wifiTxBytes
                        val nextMRx = if (mobileUidComplete) {
                            mergeByte(curApp?.mobileRxBytes, bytes.mobileRxBytes)
                        } else curApp?.mobileRxBytes
                        val nextMTx = if (mobileUidComplete) {
                            mergeByte(curApp?.mobileTxBytes, bytes.mobileTxBytes)
                        } else curApp?.mobileTxBytes
                        val appChanged = curApp == null ||
                            curApp.wifiRxBytes != nextWRx ||
                            curApp.wifiTxBytes != nextWTx ||
                            curApp.mobileRxBytes != nextMRx ||
                            curApp.mobileTxBytes != nextMTx

                        if (!appChanged) continue

                        if (curApp == null) {
                            val identity = appContainer.networkAndUsageReader.resolveAppIdentity(primaryPkg, now)
                            usageDao.upsertAppIdentity(identity)
                        }
                        usageDao.upsertMeasuredHourlyAppPreservingRecovered(
                            (curApp ?: HourlyAppAggregateEntity(
                                packageName = primaryPkg,
                                hourStartEpoch = hourStart,
                                localDate = dateStr,
                                year = year,
                                month = month,
                                dayOfMonth = day,
                                hourOfDay = hourOfDay,
                                totalForegroundMs = 0L,
                                onBatteryForegroundMs = 0L,
                                chargingForegroundMs = 0L,
                                sessionCount = 0,
                                launchCount = 0,
                                attributedMah = null,
                                attributedEnergyJ = null,
                                wifiRxBytes = null,
                                wifiTxBytes = null,
                                mobileRxBytes = null,
                                mobileTxBytes = null,
                                measurementQuality = MeasurementQuality.MEASURED
                            )).copy(
                                wifiRxBytes = nextWRx,
                                wifiTxBytes = nextWTx,
                                mobileRxBytes = nextMRx,
                                mobileTxBytes = nextMTx
                            )
                        )
                        affectedDates.add(dateStr)
                        anyChanged = true
                    }
                }

            }

            for (date in affectedDates) {
                appContainer.aggregationEngine.rebuildDailyAggregateForDate(date)
            }
        }

        if (anyChanged) {
            appContainer.aggregationEngine.onMeasuredDataChanged?.invoke("network_sync")
        }
        return true
    }

    private fun publishHealthStatus() {
        val perms = PermissionChecker.inspectAll(this)
        if (perms.usageAccessGranted && !lastKnownUsageAccessGranted) {
            lastKnownUsageAccessGranted = true
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastAutoRecoveryMs >= 30_000L) {
                lastAutoRecoveryMs = nowMs
                serviceScope.launch {
                    runCatching {
                        appContainer.screenTimeRecoveryEngine.runRecovery(reason = "usage_access_granted")
                    }
                }
            }
        } else if (!perms.usageAccessGranted) {
            lastKnownUsageAccessGranted = false
        }
        val fgStatus = when {
            !currentSettings.foregroundTrackingEnabled -> SubsystemStatus.INACTIVE
            perms.accessibilityEnabled -> SubsystemStatus.ACTIVE
            perms.usageAccessGranted -> SubsystemStatus.RESTRICTED
            else -> SubsystemStatus.PERMISSION_REQUIRED
        }
        val netStatus = when {
            !currentSettings.networkMonitoringEnabled -> SubsystemStatus.INACTIVE
            perms.usageAccessGranted -> SubsystemStatus.ACTIVE
            else -> SubsystemStatus.PERMISSION_REQUIRED
        }
        appContainer.telemetryBus.updateHealth(
            MonitoringHealthSnapshot(
                serviceRunning = true,
                foregroundTracking = fgStatus,
                screenTimeTracking = if (currentSettings.screenTimeTrackingEnabled) SubsystemStatus.ACTIVE else SubsystemStatus.INACTIVE,
                batteryMonitoring = if (currentSettings.batteryMonitoringEnabled) SubsystemStatus.ACTIVE else SubsystemStatus.INACTIVE,
                networkMonitoring = netStatus,
                usbMonitoring = if (currentSettings.usbMonitoringEnabled) SubsystemStatus.ACTIVE else SubsystemStatus.INACTIVE,
                floatingTimerActive = currentSettings.floatingTimerEnabled && perms.overlayGranted,
                floatingInfoActive = currentSettings.floatingInfoEnabled && perms.overlayGranted,
                floatingNetInfoActive = currentSettings.floatingNetInfoEnabled && perms.overlayGranted,
                lastCollectionEpochMs = appContainer.telemetryBus.battery.value.lastMeasurementEpochMs,
                permissions = perms
            )
        )
    }

    private fun postAlertNotification(id: Int, title: String, text: String) {
        if (!PermissionChecker.hasNotificationPermission(this)) return
        val nm = getSystemService(NotificationManager::class.java)
        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        nm.notify(id, notif)
    }

    private data class RunningSessionUpdate(
        val session: BatterySessionEntity,
        val runningAvgCurrentMa: Double?,
        val runningOnRateMahH: Double?,
        val runningOffRateMahH: Double?,
        val updatedScreenOffAccountedMs: Long?
    )

    private fun recordTailSample(sample: RawBatterySampleEntity) {
        while (activeSessionTailSamples.size >= MAX_TAIL_SAMPLES) {
            activeSessionTailSamples.removeFirst()
        }
        activeSessionTailSamples.addLast(sample)
    }

    private suspend fun loadOrRebuildCheckpointLocked(
        session: BatterySessionEntity,
        batteryDao: com.example.data.db.BatteryDao,
        nowMs: Long
    ): BatterySessionCheckpointEntity {
        val isCharging = session.sessionType == SessionTypes.CHARGING
        val existing = batteryDao.getCheckpointForSession(session.id)
        val watermark = batteryDao.getSampleWatermarkForSession(session.id)
        if (IncrementalBatteryReducer.isCheckpointValidForWatermark(existing, watermark, isCharging)) {
            return existing!!
        }
        val rebuilt = if (watermark.sampleCount == 0) {
            IncrementalBatteryReducer.emptyCheckpoint(session.id, isCharging, nowMs).copy(
                boundaryScreenOffMah = if (isCharging) null else session.boundaryScreenOffMah,
                boundaryScreenOffEnergyJ = if (isCharging) null else session.boundaryScreenOffEnergyJ,
                screenOffMahUnavailable = if (isCharging) false else session.screenOffMahUnavailable,
                screenOffIntervalCount = session.screenOffIntervalCount
            )
        } else {
            val allSamples = batteryDao.getSamplesForSession(session.id)
            IncrementalBatteryReducer.rebuildFromSamples(
                sessionId = session.id,
                samples = allSamples,
                isCharging = isCharging,
                nowMs = nowMs,
                boundaryScreenOffMah = if (isCharging) null else session.boundaryScreenOffMah,
                boundaryScreenOffEnergyJ = if (isCharging) null else session.boundaryScreenOffEnergyJ,
                screenOffMahUnavailable = if (isCharging) false else session.screenOffMahUnavailable,
                screenOffIntervalCount = session.screenOffIntervalCount
            )
        }
        batteryDao.upsertCheckpoint(rebuilt)
        return rebuilt
    }

    private suspend fun persistBoundaryAnchorSampleLocked(
        session: BatterySessionEntity,
        reading: HardwareBatteryReading,
        timestampMs: Long,
        sampleIsScreenOn: Boolean
    ) {
        val batteryDao = appContainer.database.batteryDao()
        val isChargingDir = session.sessionType == SessionTypes.CHARGING
        val sample = RawBatterySampleEntity(
            sessionId = session.id,
            timestamp = timestampMs,
            levelPct = reading.levelPct.coerceAtLeast(0),
            chargeCounterUah = reading.chargeCounterUah,
            currentMicroAmps = reading.currentMicroAmps,
            voltageMv = reading.voltageMv,
            powerWatts = reading.powerWatts,
            tempTenthsC = reading.tempTenthsC,
            isCharging = isChargingDir,
            powerSource = reading.powerSource,
            isScreenOn = sampleIsScreenOn,
            foregroundPackage = null,
            gapBeforeMs = 0L
        )
        runCatching {
            appContainer.database.withTransaction {
                val insertedId = batteryDao.insertSample(sample)
                val persisted = sample.copy(id = insertedId)
                recordTailSample(persisted)
                val baseCkpt = activeSessionCheckpoint?.takeIf {
                    it.sessionId == session.id && it.isCharging == isChargingDir
                } ?: loadOrRebuildCheckpointLocked(session, batteryDao, timestampMs)
                val nextCkpt = when (val step = IncrementalBatteryReducer.advance(baseCkpt, persisted, nowMs = timestampMs)) {
                    is IncrementalBatteryReducer.StepResult.Updated -> step.checkpoint
                    is IncrementalBatteryReducer.StepResult.IgnoredDuplicate -> step.checkpoint
                    is IncrementalBatteryReducer.StepResult.NeedsRebuild -> {
                        val allSamples = batteryDao.getSamplesForSession(session.id)
                        IncrementalBatteryReducer.rebuildFromSamples(
                            sessionId = session.id,
                            samples = allSamples,
                            isCharging = isChargingDir,
                            nowMs = timestampMs,
                            boundaryScreenOffMah = if (isChargingDir) null else session.boundaryScreenOffMah,
                            boundaryScreenOffEnergyJ = if (isChargingDir) null else session.boundaryScreenOffEnergyJ,
                            screenOffMahUnavailable = if (isChargingDir) false else session.screenOffMahUnavailable,
                            screenOffIntervalCount = session.screenOffIntervalCount
                        )
                    }
                }
                batteryDao.upsertCheckpoint(nextCkpt)
                activeSessionCheckpoint = nextCkpt
            }
        }
    }

    private fun buildRunningSessionUpdate(
        session: BatterySessionEntity,
        reading: HardwareBatteryReading,
        powerBreakdown: com.example.domain.ChargingPowerBreakdown,
        isChargingDir: Boolean,
        isScreenOn: Boolean,
        now: Long,
        validDtMs: Long,
        stepMah: Double?,
        stepEnergyJ: Double?,
        incrementSampleCount: Boolean
    ): RunningSessionUpdate {
        val currentMah = reading.chargeCounterUah?.div(1000.0)
        val deltaMahIsolated = SessionContinuityEngine.computeSegmentIsolatedDeltaMah(
            baseDeltaMah = segmentBaseDeltaMah,
            segmentStartChargeMah = segmentStartChargeMah,
            currentChargeMah = currentMah,
            isCharging = isChargingDir,
            fallbackAccumulatedMah = addNullable(session.deltaMah, stepMah)
        )
        val newDurationMs = SessionContinuityEngine.computeSegmentIsolatedDurationMs(
            baseDurationMs = segmentBaseDurationMs,
            segmentStartMs = segmentStartMs,
            nowMs = now
        )
        val newActiveDurationMs = (newDurationMs - powerBreakdown.plateauExcludedMs).coerceAtLeast(0L)
        val newScreenOnMs = session.screenOnMs + if (isScreenOn) validDtMs else 0L
        var nextScreenOffAccounted: Long? = null
        val newScreenOffMs = if (!isScreenOn && validDtMs > 0L) {
            nextScreenOffAccounted = now
            session.screenOffMs + validDtMs
        } else {
            if (!isScreenOn && lastScreenOffAccountedMs == 0L) nextScreenOffAccounted = now
            session.screenOffMs
        }
        val newTotalEnergyJ = if (isChargingDir) {
            powerBreakdown.activeEnergyJ ?: addNullable(session.totalEnergyJ, stepEnergyJ)
        } else {
            addNullable(session.totalEnergyJ, stepEnergyJ)
        }
        val newScreenOnEnergyJ = powerBreakdown.screenOnEnergyJ
            ?: if (isScreenOn) addNullable(session.screenOnEnergyJ, stepEnergyJ) else session.screenOnEnergyJ
        val effectiveBoundaryOffMah = if (isChargingDir) null else session.boundaryScreenOffMah
        val effectiveBoundaryOffEnergyJ = if (isChargingDir) null else session.boundaryScreenOffEnergyJ
        val effectiveOffUnavailable = if (isChargingDir) false else session.screenOffMahUnavailable
        val newScreenOffEnergyJ = when {
            effectiveOffUnavailable -> null
            effectiveBoundaryOffEnergyJ != null -> effectiveBoundaryOffEnergyJ
            else -> powerBreakdown.screenOffEnergyJ
                ?: if (!isScreenOn) addNullable(session.screenOffEnergyJ, stepEnergyJ) else session.screenOffEnergyJ
        }
        val rawStepOnMah = if (isScreenOn) addNullable(session.screenOnMah, stepMah) else session.screenOnMah
        val rawStepOffMah = if (!isScreenOn) addNullable(session.screenOffMah, stepMah) else session.screenOffMah
        val (newScreenOnMah, newScreenOffMah) = BatteryMathEngine.resolveSessionBoundaryMahSplit(
            totalSessionMah = deltaMahIsolated,
            sampleScreenOnMah = powerBreakdown.screenOnMah ?: rawStepOnMah,
            sampleScreenOffMah = powerBreakdown.screenOffMah ?: rawStepOffMah,
            boundaryScreenOffMah = effectiveBoundaryOffMah,
            screenOffMahUnavailable = effectiveOffUnavailable
        )

        val newSampleCount = if (incrementSampleCount) session.sampleCount + 1 else session.sampleCount
        val runningAvgPowerW = powerBreakdown.overallAvgW
            ?: BatteryMathEngine.computeAveragePowerWatts(newTotalEnergyJ, newActiveDurationMs)
            ?: reading.powerWatts
        val runningScreenOnAvgPowerW = powerBreakdown.screenOnAvgW
            ?: BatteryMathEngine.computeAveragePowerWatts(newScreenOnEnergyJ, newScreenOnMs)
            ?: if (isScreenOn) reading.powerWatts else session.screenOnAvgPowerW
        val runningScreenOffAvgPowerW = powerBreakdown.screenOffAvgW
            ?: BatteryMathEngine.computeAveragePowerWatts(newScreenOffEnergyJ, newScreenOffMs)
            ?: if (!isScreenOn) reading.powerWatts else session.screenOffAvgPowerW
        val effectiveCurrentDurMs = if (isChargingDir && newActiveDurationMs > 0L) newActiveDurationMs else newDurationMs
        val runningAvgCurrentMa = BatteryMathEngine.computeAverageCurrentMa(deltaMahIsolated, effectiveCurrentDurMs)
            ?: powerBreakdown.activeCurrentMa
            ?: reading.currentMicroAmps?.let { abs(it) / 1000.0 }
        val runningOnRateMahH = BatteryMathEngine.computeAverageCurrentMa(newScreenOnMah, newScreenOnMs)
            ?: powerBreakdown.screenOnRateMahPerHr
        val runningOffRateMahH = BatteryMathEngine.computeAverageCurrentMa(newScreenOffMah, newScreenOffMs)
            ?: powerBreakdown.screenOffRateMahPerHr

        return RunningSessionUpdate(
            session = session.copy(
                finalPct = reading.levelPct.coerceAtLeast(0),
                finalChargeMah = currentMah ?: session.finalChargeMah,
                deltaMah = deltaMahIsolated,
                durationMs = newDurationMs,
                activeDurationMs = newActiveDurationMs,
                screenOnMs = newScreenOnMs,
                screenOffMs = newScreenOffMs,
                screenOnMah = newScreenOnMah,
                screenOffMah = newScreenOffMah,
                screenOnEnergyJ = newScreenOnEnergyJ,
                screenOffEnergyJ = newScreenOffEnergyJ,
                powerSource = reading.powerSource,
                avgCurrentMa = runningAvgCurrentMa,
                avgPowerW = runningAvgPowerW,
                minPowerW = powerBreakdown.overallMinW ?: minNullable(session.minPowerW, reading.powerWatts),
                maxPowerW = powerBreakdown.overallMaxW ?: maxNullable(session.maxPowerW, reading.powerWatts),
                screenOnMinPowerW = powerBreakdown.screenOnMinW ?: session.screenOnMinPowerW,
                screenOnAvgPowerW = runningScreenOnAvgPowerW,
                screenOnMaxPowerW = powerBreakdown.screenOnMaxW ?: session.screenOnMaxPowerW,
                screenOffMinPowerW = powerBreakdown.screenOffMinW ?: session.screenOffMinPowerW,
                screenOffAvgPowerW = runningScreenOffAvgPowerW,
                screenOffMaxPowerW = powerBreakdown.screenOffMaxW ?: session.screenOffMaxPowerW,
                plateauExcludedMs = powerBreakdown.plateauExcludedMs,
                plateauUncertain = powerBreakdown.plateauUncertain,
                totalEnergyJ = newTotalEnergyJ,
                avgTempC = powerBreakdown.avgTempC ?: reading.tempTenthsC?.div(10.0) ?: session.avgTempC,
                boundaryScreenOffMah = effectiveBoundaryOffMah,
                boundaryScreenOffEnergyJ = effectiveBoundaryOffEnergyJ,
                screenOffMahUnavailable = effectiveOffUnavailable,
                sampleCount = newSampleCount
            ),
            runningAvgCurrentMa = runningAvgCurrentMa,
            runningOnRateMahH = runningOnRateMahH,
            runningOffRateMahH = runningOffRateMahH,
            updatedScreenOffAccountedMs = nextScreenOffAccounted
        )
    }

    private fun addNullable(a: Double?, b: Double?): Double? = when {
        a == null && b == null -> null
        a == null -> b
        b == null -> a
        else -> a + b
    }

    private fun minNullable(a: Double?, b: Double?): Double? = when {
        a == null -> b
        b == null -> a
        else -> minOf(a, b)
    }

    private fun maxNullable(a: Double?, b: Double?): Double? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }
}
