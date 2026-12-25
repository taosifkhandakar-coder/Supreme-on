package com.example.monitoring

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.CellInfo
import android.telephony.CellSignalStrength
import android.telephony.CellSignalStrengthCdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthWcdma
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import com.example.data.db.MonitoringIntervalAppUsageEntity
import com.example.data.db.MonitoringSessionAppUsageEntity
import com.example.data.db.MonitoringSessionEntity
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.CellularSignalSnapshot
import com.example.domain.IntervalAppUsageSummary
import com.example.domain.LiveSignalSnapshot
import com.example.domain.MonitoringLiveStateSnapshot
import com.example.domain.MonitoringMode
import com.example.domain.MonitoringSessionStatus
import com.example.domain.NetworkConnectionState
import com.example.domain.NetworkSamplePoint
import com.example.domain.NetworkSessionLifecycleEngine
import com.example.domain.NetworkSessionRepository
import com.example.domain.NetworkViewFilter
import com.example.domain.RollingSpeedBuffer
import com.example.domain.RollingSpeedSnapshot
import com.example.domain.SampleIntegrityStatus
import com.example.domain.SignalQualityRating
import com.example.domain.SpeedDeltaInterval
import com.example.domain.TrafficCounterSample
import com.example.domain.TransportAttribution
import com.example.domain.TransportTransitionEvent
import com.example.domain.UidNetworkBaseline
import com.example.domain.WifiSignalSnapshot
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Unified single-session Advanced Network Monitor & Signal Analyzer.
 *
 * Guarantees:
 * - At most ONE active monitoring session (`ACTIVE` or `WAITING_FOR_CONNECTION`), ONE session ID,
 *   and ONE shared chronological sample timeline regardless of Wi-Fi <-> Mobile Data transitions.
 * - Fixed 120-second reconnection grace period across qualifying connectivity loss (never logs offline gaps as zero).
 * - Mode A (`keepOn == true`) monitors on Wi-Fi OR Mobile Data; Mode B (`keepOn == false`) monitors only Mobile Data.
 * - Master OFF stops and finalizes any active session immediately with ZERO grace period.
 * - Persistent history checkpoints flush every 6 seconds within `:00`-aligned minute windows
 *   (starting with a mid-minute "Initial Bucket" when needed) and compact completed minutes into 60s minimum buckets.
 */
class AdvancedNetworkMonitor(
    private val context: Context,
    private val sessionRepository: NetworkSessionRepository? = null,
    private val statsReader: NetworkAndUsageStatsReader? = null
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private val rollingBuffer = RollingSpeedBuffer()

    private val _speedSnapshot = MutableStateFlow(RollingSpeedSnapshot(enabled = false))
    val speedSnapshot: StateFlow<RollingSpeedSnapshot> = _speedSnapshot.asStateFlow()

    private val _signalSnapshot = MutableStateFlow(LiveSignalSnapshot(enabled = false))
    val signalSnapshot: StateFlow<LiveSignalSnapshot> = _signalSnapshot.asStateFlow()

    private val _liveStateSnapshot = MutableStateFlow(MonitoringLiveStateSnapshot())
    val liveStateSnapshot: StateFlow<MonitoringLiveStateSnapshot> = _liveStateSnapshot.asStateFlow()

    @Volatile
    private var isMasterEnabled: Boolean = false

    @Volatile
    private var isWifiMonitorEnabled: Boolean = false

    @Volatile
    private var isMobileMonitorEnabled: Boolean = false

    @Volatile
    private var isOverlayPreviewEnabled: Boolean = false

    @Volatile
    private var isKeepMonitoringOn: Boolean = false

    @Volatile
    private var currentIntervalSec: Int = 10

    @Volatile
    private var currentViewFilter: NetworkViewFilter = NetworkViewFilter.COMBINED

    @Volatile
    private var liveRetentionDays: Int = NetworkSessionLifecycleEngine.RETENTION_DAYS.toInt()

    fun setRetentionDays(days: Int) {
        liveRetentionDays = NetworkSessionLifecycleEngine.clampRetentionDays(days)
    }

    @Volatile
    private var activeConnectionKey: String = "Offline"

    @Volatile
    private var lastWifiInfoFromCallback: WifiInfo? = null

    @Volatile
    private var lastSignalStrength: SignalStrength? = null

    // Event-driven network state cache maintained by ConnectivityManager.NetworkCallback
    // (eliminates continuous cm.allNetworks IPC polling on every tick)
    private data class TrackedNetworkEntry(
        val capabilities: NetworkCapabilities?,
        val linkProperties: LinkProperties?
    )
    private val trackedNetworks = ConcurrentHashMap<Network, TrackedNetworkEntry>()
    @Volatile
    private var activeDefaultNetwork: Network? = null
    @Volatile
    private var switchingUntilEpochMs: Long = 0L
    @Volatile
    private var lastObservedConnectionState: NetworkConnectionState = NetworkConnectionState.STOPPED

    // Multi-network tracking so simultaneous Wi-Fi + Mobile / VPN / interface switches are observed accurately
    private val activeWifiNetworks = mutableSetOf<Network>()
    private val activeMobileNetworks = mutableSetOf<Network>()
    private val activeOtherNetworks = mutableSetOf<Network>()
    private val activeVpnNetworks = mutableSetOf<Network>()

    // Persistent single-session runtime state
    private var recoveredOnStartup: Boolean = false
    private var activeSessionId: String? = null
    private var activeSessionStatus: MonitoringSessionStatus = MonitoringSessionStatus.OFF
    private var activeSessionStartMs: Long = 0L
    private var activeLastTransport: TransportAttribution? = null
    private var activeLastVerifiedSampleAtMs: Long = 0L
    private var activeGraceStartedAtMs: Long? = null
    private var activeGraceDeadlineMs: Long? = null
    private var activeGraceReason: String? = null
    private var activeDiscontinuityCount: Int = 0
    private var activeTransitions: MutableList<TransportTransitionEvent> = mutableListOf()
    private var activeSessionCreatedAtMs: Long = 0L
    private var nextSampleIsPostRecovery: Boolean = false

    // Counter tracking for interval persistence (aligned cleanly to configured intervalSec)
    private var prevTotalRxBytes: Long? = null
    private var prevTotalTxBytes: Long? = null
    private var prevMobileRxBytes: Long? = null
    private var prevMobileTxBytes: Long? = null
    private var prevInterfaceName: String? = null
    private var prevTickTimestampMs: Long = 0L

    // Monotonic reconciled counters fed into RollingSpeedBuffer so cellular-only 464xlat / split counters stay exact
    private var rollingTotalRxAccum: Long = 0L
    private var rollingTotalTxAccum: Long = 0L
    private var rollingMobRxAccum: Long = 0L
    private var rollingMobTxAccum: Long = 0L

    // Open 6-second micro-checkpoint accumulator strictly aligned inside current minute/Initial Bucket
    private var openBucketStartMs: Long = 0L
    private var openBucketEndMs: Long = 0L
    private var openBucketMinuteEndMs: Long = 0L
    private var openBucketMinuteStartMs: Long = 0L
    private var openBucketIsInitial: Boolean = false
    private var openBucketLabel: String? = null
    private var openBucketDownloadedBytes: Long = 0L
    private var openBucketUploadedBytes: Long = 0L
    private var openBucketWifiRxBytes: Long = 0L
    private var openBucketWifiTxBytes: Long = 0L
    private var openBucketMobileRxBytes: Long = 0L
    private var openBucketMobileTxBytes: Long = 0L
    private var openBucketTransport: TransportAttribution? = null
    private var openBucketIntegrity: SampleIntegrityStatus = SampleIntegrityStatus.VALID
    private var openBucketNetworkKey: String = ""
    private var openBucketWifiSsid: String? = null
    private var openBucketPostRecovery: Boolean = false
    private var openBucketConfirmedTickCount: Int = 0
    private var openBucketConfirmedDurationMs: Long = 0L

    private val pendingDbSamples = mutableListOf<NetworkSamplePoint>()
    private var lastDbFlushMs: Long = 0L
    private var lastRetentionPruneMs: Long = 0L

    // Asynchronous non-blocking per-app attribution snapshots (session baseline + rolling checkpoint)
    private val appUsageStateLock = Any()
    private var appUsageSessionId: String? = null
    private var appBaselineByUid: Map<Int, UidNetworkBaseline> = emptyMap()
    private var appLastCheckpointByUid: Map<Int, UidNetworkBaseline> = emptyMap()
    private var appLastCheckpointAtMs: Long = 0L
    private var appMetadataByUid: Map<Int, Triple<String, String, Boolean>> = emptyMap() // pkg, name, isSystem
    @Volatile
    private var lastAppUsageJob: Job? = null

    @Volatile
    private var backupPaused: Boolean = false

    @Volatile
    private var screenOffPaused: Boolean = false

    private val wakeSamplingChannel = Channel<Unit>(Channel.CONFLATED)
    private var samplingJob: Job? = null
    private var defaultCallbackRegistered: Boolean = false
    private var wifiCallbackRegistered: Boolean = false
    private var cellularCallbackRegistered: Boolean = false
    private var telephonyCallbackRegistered: Boolean = false
    private var networkCallbackRegistered: Boolean = false
    private var defaultNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var wifiNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var cellularNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var telephonyCallback: Any? = null

    @Suppress("DEPRECATION")
    private var phoneStateListener: PhoneStateListener? = null

    private val connectivityManager: ConnectivityManager?
        get() = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val wifiManager: WifiManager?
        get() = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val telephonyManager: TelephonyManager?
        get() = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager

    /** Backwards-compatible helper overload. */
    fun configure(enabled: Boolean, intervalSec: Int) {
        configureTransports(
            wifiEnabled = enabled && isWifiMonitorEnabled,
            mobileEnabled = enabled,
            intervalSec = intervalSec,
            floatingOverlayPreview = isOverlayPreviewEnabled
        )
    }

    fun configure(
        masterEnabled: Boolean,
        keepOn: Boolean,
        intervalSec: Int,
        floatingOverlayPreview: Boolean = isOverlayPreviewEnabled
    ) {
        configureTransports(
            wifiEnabled = masterEnabled && keepOn,
            mobileEnabled = masterEnabled,
            intervalSec = intervalSec,
            floatingOverlayPreview = floatingOverlayPreview
        )
    }

    fun configureTransports(
        wifiEnabled: Boolean,
        mobileEnabled: Boolean,
        intervalSec: Int,
        floatingOverlayPreview: Boolean = isOverlayPreviewEnabled
    ) {
        val clampedInterval = intervalSec.coerceIn(
            AdvancedNetworkEngine.MIN_INTERVAL_SEC,
            AdvancedNetworkEngine.MAX_INTERVAL_SEC
        )
        scope.launch {
            lifecycleMutex.withLock {
                configureLocked(
                    wifiEnabled = wifiEnabled,
                    mobileEnabled = mobileEnabled,
                    intervalSec = clampedInterval,
                    floatingOverlayPreview = floatingOverlayPreview
                )
            }
        }
    }

    fun setViewFilter(viewFilter: NetworkViewFilter) {
        currentViewFilter = viewFilter
        if (isMasterEnabled || isOverlayPreviewEnabled) {
            val now = System.currentTimeMillis()
            val conn = inspectConnectivityState()
            val connState = resolveCurrentConnectionState(now, conn)
            _speedSnapshot.value = rollingBuffer.computeSnapshot(
                intervalSec = currentIntervalSec,
                nowMs = now,
                enabled = true,
                trafficStatsSupported = _speedSnapshot.value.trafficStatsSupported,
                viewFilter = viewFilter,
                alignToWallClockMinutes = true,
                connectionState = connState,
                forceStale = !connState.isActive
            )
        }
    }

    suspend fun recoverOnStartup(
        masterEnabled: Boolean,
        keepOn: Boolean,
        intervalSec: Int,
        initialViewFilter: NetworkViewFilter = NetworkViewFilter.COMBINED
    ) {
        recoverOnStartupTransports(
            wifiEnabled = masterEnabled && keepOn,
            mobileEnabled = masterEnabled,
            intervalSec = intervalSec,
            initialViewFilter = initialViewFilter
        )
    }

    suspend fun recoverOnStartupTransports(
        wifiEnabled: Boolean,
        mobileEnabled: Boolean,
        intervalSec: Int,
        initialViewFilter: NetworkViewFilter = NetworkViewFilter.COMBINED
    ) {
        currentViewFilter = initialViewFilter
        val clampedInterval = intervalSec.coerceIn(
            AdvancedNetworkEngine.MIN_INTERVAL_SEC,
            AdvancedNetworkEngine.MAX_INTERVAL_SEC
        )
        lifecycleMutex.withLock {
            if (!recoveredOnStartup) {
                performStartupRecoveryLocked(
                    wifiEnabled = wifiEnabled,
                    mobileEnabled = mobileEnabled,
                    nowMs = System.currentTimeMillis()
                )
                recoveredOnStartup = true
            }
            configureLocked(
                wifiEnabled = wifiEnabled,
                mobileEnabled = mobileEnabled,
                intervalSec = clampedInterval,
                floatingOverlayPreview = isOverlayPreviewEnabled
            )
        }
    }

    fun refreshSignalNow() {
        if (!isMasterEnabled && !isOverlayPreviewEnabled) return
        scope.launch {
            publishSignalSnapshot()
        }
    }

    fun getCumulativeIntervalsSnapshot(): List<SpeedDeltaInterval> =
        rollingBuffer.getIntervalsSnapshot()

    private fun currentMonitoringMode(): MonitoringMode =
        MonitoringMode.fromTransportToggles(isWifiMonitorEnabled, isMobileMonitorEnabled)

    private suspend fun configureLocked(
        wifiEnabled: Boolean,
        mobileEnabled: Boolean,
        intervalSec: Int,
        floatingOverlayPreview: Boolean
    ) {
        val masterEnabled = wifiEnabled || mobileEnabled
        val wasAnyRunning = isMasterEnabled || isOverlayPreviewEnabled
        val wasMasterEnabled = isMasterEnabled
        val wasWifiEnabled = isWifiMonitorEnabled
        val wasMobileEnabled = isMobileMonitorEnabled
        val prevInterval = currentIntervalSec

        isWifiMonitorEnabled = wifiEnabled
        isMobileMonitorEnabled = mobileEnabled
        isMasterEnabled = masterEnabled
        isKeepMonitoringOn = wifiEnabled && mobileEnabled
        currentIntervalSec = intervalSec
        isOverlayPreviewEnabled = floatingOverlayPreview

        val now = System.currentTimeMillis()

        // Ensure startup recovery always runs at least once before mutating sessions
        if (!recoveredOnStartup && sessionRepository != null) {
            performStartupRecoveryLocked(wifiEnabled = wifiEnabled, mobileEnabled = mobileEnabled, nowMs = now)
            recoveredOnStartup = true
        }

        if (wasMasterEnabled && !masterEnabled) {
            // Both Wi-Fi & Mobile toggles OFF -> immediately stop & finalize active session with ZERO grace period
            finalizeActiveSessionLocked(
                finalStatus = MonitoringSessionStatus.STOPPED_BY_USER,
                endTimeMs = if (activeSessionStatus == MonitoringSessionStatus.WAITING_FOR_CONNECTION && activeLastVerifiedSampleAtMs > 0L) {
                    activeLastVerifiedSampleAtMs
                } else {
                    now
                },
                reason = "Network monitoring turned OFF",
                nowMs = now
            )
        }

        // If Master enabled with an active session and interval changed mid-session, flush open bucket cleanly
        if (masterEnabled && wasMasterEnabled && prevInterval != intervalSec && openBucketStartMs > 0L) {
            flushOpenBucketToPendingLocked(now)
            flushPendingDbSamplesLocked(now, force = true)
        }

        val anyRunningNow = masterEnabled || floatingOverlayPreview
        if (!anyRunningNow) {
            stopCallbacksAndSamplingLocked()
            return
        }

        if (!wasAnyRunning) {
            if (!masterEnabled || activeSessionId == null) {
                rollingBuffer.reset()
            }
            lastWifiInfoFromCallback = null
            lastSignalStrength = null
            startCallbacksAndSamplingLocked()
        } else if (!screenOffPaused && !backupPaused) {
            // Reconcile independent transport & telephony callbacks immediately when toggles change
            reconcileCallbacksLocked()
            val conn = inspectConnectivityState()
            val connState = resolveCurrentConnectionState(now, conn)
            _speedSnapshot.value = rollingBuffer.computeSnapshot(
                intervalSec = currentIntervalSec,
                nowMs = now,
                enabled = connState.isActive || floatingOverlayPreview,
                trafficStatsSupported = _speedSnapshot.value.trafficStatsSupported,
                viewFilter = currentViewFilter,
                alignToWallClockMinutes = true,
                connectionState = connState,
                forceStale = !connState.isActive
            )
            publishLiveStateLocked(now, conn)
            if (wasWifiEnabled != wifiEnabled || wasMobileEnabled != mobileEnabled) {
                wakeSamplingChannel.trySend(Unit)
            }
        }
    }

    private suspend fun performStartupRecoveryLocked(
        wifiEnabled: Boolean,
        mobileEnabled: Boolean,
        nowMs: Long
    ) {
        val repo = sessionRepository ?: return
        runCatching { repo.pruneRollingSevenDayHistory(nowMs, liveRetentionDays) }
        lastRetentionPruneMs = nowMs

        val openSessions = repo.getOpenSessions()
        if (openSessions.isEmpty()) {
            resetSessionStateVariables()
            return
        }

        val masterEnabled = wifiEnabled || mobileEnabled
        val mode = MonitoringMode.fromTransportToggles(wifiEnabled, mobileEnabled)
        val conn = inspectConnectivityState()

        // Defensively close any secondary stray open sessions
        for (extra in openSessions.drop(1)) {
            val anchorEnd = maxOf(extra.startTimeMs, extra.lastVerifiedSampleAtMs)
            repo.finalizeSession(
                sessionId = extra.sessionId,
                finalStatus = MonitoringSessionStatus.INTERRUPTED,
                endTimeMs = anchorEnd,
                reason = "Closed duplicate open session on startup recovery",
                nowMs = nowMs
            )
        }

        val primary = openSessions.first()
        val persistedStatus = MonitoringSessionStatus.fromKey(primary.status)
        val outcome = NetworkSessionLifecycleEngine.evaluateStartupRecovery(
            sessionId = primary.sessionId,
            masterEnabled = masterEnabled,
            mode = mode,
            persistedStatus = persistedStatus,
            sessionStartTimeMs = primary.startTimeMs,
            lastVerifiedSampleAtMs = primary.lastVerifiedSampleAtMs,
            persistedGraceStartedAtMs = primary.graceStartedAtMs,
            persistedGraceDeadlineMs = primary.graceDeadlineMs,
            currentHasWifi = conn.hasWifiInternet,
            currentHasMobile = conn.hasMobileInternet,
            nowMs = nowMs
        )

        val restoredTransitions = repo.decodeTransitionsJson(primary.transportTransitionsJson).toMutableList()

        when (outcome) {
            is NetworkSessionLifecycleEngine.StartupRecoveryOutcome.FinalizeInterruptedOrExpired -> {
                runCatching {
                    repo.compactSessionSamplesToMinuteMinimum(
                        sessionId = primary.sessionId,
                        completedBeforeMs = Long.MAX_VALUE,
                        sessionStartMs = primary.startTimeMs
                    )
                }
                repo.finalizeSession(
                    sessionId = primary.sessionId,
                    finalStatus = outcome.finalStatus,
                    endTimeMs = outcome.endTimeMs,
                    reason = outcome.reason,
                    transitions = restoredTransitions,
                    nowMs = nowMs
                )
                resetSessionStateVariables()
            }

            is NetworkSessionLifecycleEngine.StartupRecoveryOutcome.ResumeActive -> {
                activeSessionId = primary.sessionId
                activeSessionStatus = MonitoringSessionStatus.ACTIVE
                activeSessionStartMs = primary.startTimeMs
                activeCreatedAndRestoreCommon(primary, restoredTransitions)
                activeGraceStartedAtMs = null
                activeGraceDeadlineMs = null
                activeGraceReason = null
                if (outcome.markPostRecoveryDiscontinuity) {
                    activeDiscontinuityCount += 1
                    nextSampleIsPostRecovery = true
                    restoredTransitions.add(
                        TransportTransitionEvent(
                            timestampMs = nowMs,
                            fromTransport = activeLastTransport,
                            toTransport = conn.preferredTransport,
                            note = "Service recovered after restart"
                        )
                    )
                    activeTransitions = restoredTransitions
                }
                repo.upsertSession(
                    primary.copy(
                        status = MonitoringSessionStatus.ACTIVE.key,
                        monitoringMode = mode.key,
                        graceStartedAtMs = null,
                        graceDeadlineMs = null,
                        graceReason = null,
                        transportTransitionsJson = repo.encodeTransitionsJson(activeTransitions),
                        discontinuityCount = activeDiscontinuityCount,
                        updatedAtMs = nowMs
                    )
                )
                runCatching {
                    repo.compactSessionSamplesToMinuteMinimum(
                        sessionId = primary.sessionId,
                        completedBeforeMs = NetworkSessionLifecycleEngine.minuteFloorMs(nowMs),
                        sessionStartMs = primary.startTimeMs
                    )
                }
                captureAppUsageBaselineAsync(primary.sessionId, primary.startTimeMs, mergeExisting = true)
                seedRollingBufferFromDbLocked(primary.sessionId, primary.startTimeMs)
                publishLiveStateLocked(nowMs, conn)
            }

            is NetworkSessionLifecycleEngine.StartupRecoveryOutcome.EnterOrKeepGrace -> {
                activeSessionId = primary.sessionId
                activeSessionStatus = MonitoringSessionStatus.WAITING_FOR_CONNECTION
                activeSessionStartMs = primary.startTimeMs
                activeCreatedAndRestoreCommon(primary, restoredTransitions)
                activeGraceStartedAtMs = outcome.graceStartedAtMs
                activeGraceDeadlineMs = outcome.graceDeadlineMs
                activeGraceReason = outcome.reason
                nextSampleIsPostRecovery = true
                repo.upsertSession(
                    primary.copy(
                        status = MonitoringSessionStatus.WAITING_FOR_CONNECTION.key,
                        monitoringMode = mode.key,
                        graceStartedAtMs = outcome.graceStartedAtMs,
                        graceDeadlineMs = outcome.graceDeadlineMs,
                        graceReason = outcome.reason,
                        updatedAtMs = nowMs
                    )
                )
                seedRollingBufferFromDbLocked(primary.sessionId, primary.startTimeMs)
                publishLiveStateLocked(nowMs, conn)
            }

            NetworkSessionLifecycleEngine.StartupRecoveryOutcome.StartFreshOrIdle -> {
                resetSessionStateVariables()
            }
        }
    }

    private fun activeCreatedAndRestoreCommon(
        primary: MonitoringSessionEntity,
        restoredTransitions: MutableList<TransportTransitionEvent>
    ) {
        activeLastTransport = TransportAttribution.fromKey(primary.lastActiveTransport)
        activeLastVerifiedSampleAtMs = primary.lastVerifiedSampleAtMs
        activeDiscontinuityCount = primary.discontinuityCount
        activeTransitions = restoredTransitions
        activeSessionCreatedAtMs = primary.createdAtMs
    }

    private suspend fun seedRollingBufferFromDbLocked(sessionId: String, sessionStartMs: Long) {
        val repo = sessionRepository ?: return
        val recentSamples = runCatching { repo.getRecentSamplesForSession(sessionId, 2_000) }.getOrDefault(emptyList())
        val restoredDeltas = recentSamples.mapNotNull { s ->
            if (s.actualDurationMs <= 0L) return@mapNotNull null
            val sec = s.actualDurationMs / 1000.0
            SpeedDeltaInterval(
                timestampMs = s.intervalEndMs,
                dtMs = s.actualDurationMs,
                rxDeltaBytes = s.downloadedBytes,
                txDeltaBytes = s.uploadedBytes,
                rxBytesPerSec = s.downloadedBytes / sec,
                txBytesPerSec = s.uploadedBytes / sec,
                transportType = s.transportType,
                integrityStatus = s.integrityStatus,
                wifiRxDeltaBytes = s.wifiRxBytes,
                wifiTxDeltaBytes = s.wifiTxBytes,
                mobileRxDeltaBytes = s.mobileRxBytes,
                mobileTxDeltaBytes = s.mobileTxBytes
            )
        }
        rollingBuffer.seedSessionAnchorAndIntervals(sessionStartMs, restoredDeltas)
    }

    private fun resolveCurrentConnectionState(nowMs: Long, conn: ConnectivityEvaluation): NetworkConnectionState {
        val isSwitching = nowMs < switchingUntilEpochMs
        val effectiveWifiEnabled = isWifiMonitorEnabled || isOverlayPreviewEnabled
        val effectiveMobileEnabled = isMobileMonitorEnabled || isOverlayPreviewEnabled
        val state = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = effectiveWifiEnabled,
            mobileEnabled = effectiveMobileEnabled,
            hasWifiInternet = conn.hasWifiInternet,
            hasMobileInternet = conn.hasMobileInternet,
            isSwitching = isSwitching
        )
        lastObservedConnectionState = state
        return state
    }

    private fun startCallbacksAndSamplingLocked() {
        if (backupPaused || screenOffPaused) return
        reconcileCallbacksLocked()
        scope.launch { publishSignalSnapshot() }

        samplingJob?.cancel()
        samplingJob = scope.launch {
            while (isActive && !backupPaused && !screenOffPaused && (isMasterEnabled || isOverlayPreviewEnabled)) {
                val now = System.currentTimeMillis()
                val conn = inspectConnectivityState()
                activeConnectionKey = conn.connectionKey
                val qualifyingNow = NetworkSessionLifecycleEngine.isNetworkQualifying(
                    wifiEnabled = isWifiMonitorEnabled,
                    mobileEnabled = isMobileMonitorEnabled,
                    hasWifiInternet = conn.hasWifiInternet,
                    hasMobileInternet = conn.hasMobileInternet
                )

                // Power-save gate: if active transport is NOT enabled (and no floating preview needs ticks),
                // avoid polling TrafficStats every second! Wake instantly via ConnectivityManager callbacks.
                if (!isOverlayPreviewEnabled && !qualifyingNow && activeSessionId == null) {
                    lifecycleMutex.withLock {
                        prevTotalRxBytes = null
                        prevTotalTxBytes = null
                        prevMobileRxBytes = null
                        prevMobileTxBytes = null
                        prevInterfaceName = null
                        prevTickTimestampMs = 0L
                        switchingUntilEpochMs = 0L
                        publishLiveStateLocked(now, conn)
                        _speedSnapshot.value = rollingBuffer.computeSnapshot(
                            intervalSec = currentIntervalSec,
                            nowMs = now,
                            enabled = false,
                            trafficStatsSupported = _speedSnapshot.value.trafficStatsSupported,
                            viewFilter = currentViewFilter,
                            alignToWallClockMinutes = true,
                            connectionState = NetworkConnectionState.STOPPED,
                            forceStale = true
                        )
                    }
                    // Suspend completely until connectivity or transport toggles change
                    wakeSamplingChannel.receive()
                    continue
                }

                // If waiting in grace period on a disabled transport/offline, mark speed stale immediately
                // and sleep until deadline or wake signal (never write fake zero samples to DB)
                if (!isOverlayPreviewEnabled && !qualifyingNow &&
                    activeSessionStatus == MonitoringSessionStatus.WAITING_FOR_CONNECTION &&
                    activeGraceDeadlineMs != null
                ) {
                    val waitMs = (activeGraceDeadlineMs!! - now).coerceAtLeast(0L)
                    if (waitMs > 1_000L) {
                        lifecycleMutex.withLock {
                            prevTotalRxBytes = null
                            prevTotalTxBytes = null
                            prevMobileRxBytes = null
                            prevMobileTxBytes = null
                            prevTickTimestampMs = 0L
                            publishLiveStateLocked(now, conn)
                            _speedSnapshot.value = rollingBuffer.computeSnapshot(
                                intervalSec = currentIntervalSec,
                                nowMs = now,
                                enabled = true,
                                trafficStatsSupported = _speedSnapshot.value.trafficStatsSupported,
                                viewFilter = currentViewFilter,
                                alignToWallClockMinutes = true,
                                connectionState = NetworkConnectionState.STOPPED,
                                forceStale = true
                            )
                        }
                        withTimeoutOrNull(minOf(waitMs, 30_000L)) {
                            wakeSamplingChannel.receive()
                        }
                        continue
                    }
                }

                val totalRx = TrafficStats.getTotalRxBytes()
                val totalTx = TrafficStats.getTotalTxBytes()
                val supported = totalRx != TrafficStats.UNSUPPORTED.toLong() &&
                    totalTx != TrafficStats.UNSUPPORTED.toLong()
                val mobRxRaw = TrafficStats.getMobileRxBytes()
                val mobTxRaw = TrafficStats.getMobileTxBytes()
                val mobSupported = mobRxRaw != TrafficStats.UNSUPPORTED.toLong() &&
                    mobTxRaw != TrafficStats.UNSUPPORTED.toLong()

                lifecycleMutex.withLock {
                    if (backupPaused || screenOffPaused || (!isMasterEnabled && !isOverlayPreviewEnabled)) return@withLock

                    processTickLocked(
                        nowMs = now,
                        conn = conn,
                        countersSupported = supported,
                        totalRxBytes = totalRx,
                        totalTxBytes = totalTx,
                        mobileRxBytes = if (mobSupported) mobRxRaw else null,
                        mobileTxBytes = if (mobSupported) mobTxRaw else null
                    )
                }

                publishSignalSnapshot(now, conn)
                withTimeoutOrNull(1_000L) {
                    wakeSamplingChannel.receive()
                }
            }
        }
    }

    private suspend fun processTickLocked(
        nowMs: Long,
        conn: ConnectivityEvaluation,
        countersSupported: Boolean,
        totalRxBytes: Long,
        totalTxBytes: Long,
        mobileRxBytes: Long?,
        mobileTxBytes: Long?
    ) {
        val prevRx = prevTotalRxBytes
        val prevTx = prevTotalTxBytes
        val prevMobRx = prevMobileRxBytes
        val prevMobTx = prevMobileTxBytes
        val prevIface = prevInterfaceName

        val interfaceChanged = NetworkSessionLifecycleEngine.shouldResetCounterBaselineOnTransition(
            previousTransport = activeLastTransport,
            currentTransport = conn.preferredTransport,
            previousInterface = prevIface,
            currentInterface = conn.interfaceName
        )
        if (interfaceChanged && activeLastTransport != null &&
            activeLastTransport != TransportAttribution.UNAVAILABLE &&
            conn.preferredTransport != TransportAttribution.UNAVAILABLE
        ) {
            switchingUntilEpochMs = nowMs + 1_500L
        }

        val dtTickMs = if (prevTickTimestampMs > 0L) (nowMs - prevTickTimestampMs).coerceAtLeast(0L) else 0L
        val largeTickGap = dtTickMs > 15_000L

        val mobileSupported = mobileRxBytes != null && mobileTxBytes != null
        val reconciled = AdvancedNetworkEngine.resolveEffectiveTrafficDeltas(
            hasWifiInternet = conn.hasWifiInternet,
            hasMobileInternet = conn.hasMobileInternet,
            hasOtherInternet = conn.hasOtherInternet,
            hasVpnActive = conn.hasVpnActive,
            interfaceChanged = interfaceChanged,
            largeTickGap = largeTickGap,
            preferredTransportHint = conn.preferredTransport,
            totalSupported = countersSupported,
            prevTotalRx = prevRx,
            prevTotalTx = prevTx,
            currTotalRx = totalRxBytes,
            currTotalTx = totalTxBytes,
            mobileSupported = mobileSupported,
            prevMobileRx = prevMobRx,
            prevMobileTx = prevMobTx,
            currMobileRx = mobileRxBytes,
            currMobileTx = mobileTxBytes
        )

        val sampleTransport = reconciled.transport
        val sampleIntegrity = reconciled.integrity
        val tickRxDelta = reconciled.totalRxDelta
        val tickTxDelta = reconciled.totalTxDelta
        val tickWifiRx = reconciled.wifiRxDelta
        val tickWifiTx = reconciled.wifiTxDelta
        val tickMobRx = reconciled.mobileRxDelta
        val tickMobTx = reconciled.mobileTxDelta

        if (countersSupported) {
            prevTotalRxBytes = totalRxBytes
            prevTotalTxBytes = totalTxBytes
        }
        if (mobileSupported) {
            prevMobileRxBytes = mobileRxBytes
            prevMobileTxBytes = mobileTxBytes
        }
        if (conn.interfaceName != null) {
            prevInterfaceName = conn.interfaceName
        }

        // 1. Update live in-memory RollingSpeedBuffer using monotonic reconciled counters
        if (reconciled.countersSupported) {
            val rollingIntegrity = when {
                largeTickGap -> SampleIntegrityStatus.DISCONTINUITY
                reconciled.totalCounterReset && sampleIntegrity == SampleIntegrityStatus.COUNTER_RESET ->
                    SampleIntegrityStatus.COUNTER_RESET
                else -> sampleIntegrity
            }
            if (rollingIntegrity == SampleIntegrityStatus.VALID) {
                rollingTotalRxAccum += tickRxDelta
                rollingTotalTxAccum += tickTxDelta
                rollingMobRxAccum += tickMobRx
                rollingMobTxAccum += tickMobTx
            }
            rollingBuffer.recordSample(
                TrafficCounterSample(
                    timestampMs = nowMs,
                    totalRxBytes = rollingTotalRxAccum,
                    totalTxBytes = rollingTotalTxAccum,
                    connectionKey = conn.connectionKey,
                    transportType = sampleTransport,
                    integrityStatus = rollingIntegrity,
                    mobileRxBytes = if (mobileSupported) rollingMobRxAccum else null,
                    mobileTxBytes = if (mobileSupported) rollingMobTxAccum else null
                )
            )
        }

        // 2. Drive unified single-session persistent lifecycle when Master switch is ON
        if (isMasterEnabled) {
            val mode = currentMonitoringMode()
            val step = NetworkSessionLifecycleEngine.evaluateStep(
                masterEnabled = true,
                mode = mode,
                hasWifiInternet = conn.hasWifiInternet,
                hasMobileInternet = conn.hasMobileInternet,
                hasOtherInternet = conn.hasOtherInternet,
                activeSessionId = activeSessionId,
                activeStatus = activeSessionStatus,
                activeSessionStartMs = activeSessionStartMs,
                lastActiveTransport = activeLastTransport,
                lastVerifiedSampleAtMs = activeLastVerifiedSampleAtMs,
                graceStartedAtMs = activeGraceStartedAtMs,
                graceDeadlineMs = activeGraceDeadlineMs,
                nowMs = nowMs,
                resolvedCurrentTransport = conn.preferredTransport
            )

            when (step) {
                is NetworkSessionLifecycleEngine.LifecycleTransition.StartNewSession -> {
                    startNewSessionLocked(
                        sessionId = step.sessionId,
                        startTimeMs = step.startTimeMs,
                        mode = step.mode,
                        initialTransport = step.initialTransport,
                        conn = conn
                    )
                    rollingBuffer.setSessionStartAnchor(step.startTimeMs)
                }

                is NetworkSessionLifecycleEngine.LifecycleTransition.ContinueActive -> {
                    if (step.resumedFromGrace) {
                        activeSessionStatus = MonitoringSessionStatus.ACTIVE
                        activeGraceStartedAtMs = null
                        activeGraceDeadlineMs = null
                        activeGraceReason = null
                        nextSampleIsPostRecovery = true
                        activeDiscontinuityCount += 1
                        activeTransitions.add(
                            TransportTransitionEvent(
                                timestampMs = nowMs,
                                fromTransport = step.previousTransport,
                                toTransport = step.newTransport,
                                note = "Resumed inside 120s grace period"
                            )
                        )
                        resetOpenBucketStateLocked()
                    } else if (step.transportSwitched) {
                        // Direct Wi-Fi <-> Mobile Data switch in same session (zero grace period)
                        flushOpenBucketToPendingLocked(nowMs)
                        activeDiscontinuityCount += 1
                        activeTransitions.add(
                            TransportTransitionEvent(
                                timestampMs = nowMs,
                                fromTransport = step.previousTransport,
                                toTransport = step.newTransport,
                                note = "Switched transport within same session"
                            )
                        )
                    }
                    activeSessionStatus = MonitoringSessionStatus.ACTIVE
                    if (step.newTransport != TransportAttribution.UNAVAILABLE) {
                        activeLastTransport = step.newTransport
                    }
                    accumulateActiveTickIntoBucketLocked(
                        nowMs = nowMs,
                        prevTickMs = prevTickTimestampMs,
                        tickRxDelta = tickRxDelta,
                        tickTxDelta = tickTxDelta,
                        tickWifiRx = tickWifiRx,
                        tickWifiTx = tickWifiTx,
                        tickMobRx = tickMobRx,
                        tickMobTx = tickMobTx,
                        sampleTransport = sampleTransport,
                        sampleIntegrity = sampleIntegrity,
                        conn = conn
                    )
                    activeLastVerifiedSampleAtMs = nowMs
                    persistPeriodCheckpointIfDueLocked(nowMs)
                }

                is NetworkSessionLifecycleEngine.LifecycleTransition.EnterWaitingForConnection -> {
                    flushOpenBucketToPendingLocked(nowMs)
                    activeSessionStatus = MonitoringSessionStatus.WAITING_FOR_CONNECTION
                    activeGraceStartedAtMs = step.graceStartedAtMs
                    activeGraceDeadlineMs = step.graceDeadlineMs
                    activeGraceReason = step.reason
                    flushPendingDbSamplesLocked(nowMs, force = true)
                }

                is NetworkSessionLifecycleEngine.LifecycleTransition.StayWaitingForConnection -> {
                    activeSessionStatus = MonitoringSessionStatus.WAITING_FOR_CONNECTION
                    // Do not record zero/fake samples while waiting; only keep countdown live
                }

                is NetworkSessionLifecycleEngine.LifecycleTransition.FinalizeSession -> {
                    finalizeActiveSessionLocked(
                        finalStatus = step.finalStatus,
                        endTimeMs = step.endTimeMs,
                        reason = step.reason,
                        nowMs = nowMs
                    )
                    // If network is still/newly qualifying and master is enabled (e.g., 24h rollover or reconnect after grace), start fresh session immediately
                    if (isMasterEnabled && NetworkSessionLifecycleEngine.isNetworkQualifying(mode, conn.hasWifiInternet, conn.hasMobileInternet)) {
                        val freshId = NetworkSessionLifecycleEngine.newSessionId()
                        val initTransport = conn.preferredTransport
                        rollingBuffer.reset()
                        startNewSessionLocked(
                            sessionId = freshId,
                            startTimeMs = nowMs,
                            mode = mode,
                            initialTransport = initTransport,
                            conn = conn
                        )
                        rollingBuffer.setSessionStartAnchor(nowMs)
                    }
                }

                NetworkSessionLifecycleEngine.LifecycleTransition.StayIdle -> Unit
            }

            if (nowMs - lastRetentionPruneMs >= 1_800_000L) {
                runCatching { sessionRepository?.pruneRollingSevenDayHistory(nowMs, liveRetentionDays) }
                lastRetentionPruneMs = nowMs
            }
        }

        prevTickTimestampMs = nowMs

        val connState = resolveCurrentConnectionState(nowMs, conn)
        _speedSnapshot.value = rollingBuffer.computeSnapshot(
            intervalSec = currentIntervalSec,
            nowMs = nowMs,
            enabled = true,
            trafficStatsSupported = reconciled.countersSupported,
            viewFilter = currentViewFilter,
            alignToWallClockMinutes = true,
            connectionState = connState,
            forceStale = !connState.isActive || !reconciled.countersSupported
        )
        publishLiveStateLocked(nowMs, conn)
    }

    private suspend fun startNewSessionLocked(
        sessionId: String,
        startTimeMs: Long,
        mode: MonitoringMode,
        initialTransport: TransportAttribution,
        conn: ConnectivityEvaluation
    ) {
        activeSessionId = sessionId
        activeSessionStatus = MonitoringSessionStatus.ACTIVE
        activeSessionStartMs = startTimeMs
        activeLastTransport = initialTransport
        activeLastVerifiedSampleAtMs = startTimeMs
        activeGraceStartedAtMs = null
        activeGraceDeadlineMs = null
        activeGraceReason = null
        activeDiscontinuityCount = 0
        activeSessionCreatedAtMs = startTimeMs
        nextSampleIsPostRecovery = false
        activeTransitions = mutableListOf(
            TransportTransitionEvent(
                timestampMs = startTimeMs,
                fromTransport = null,
                toTransport = initialTransport,
                note = "Monitoring session started (${mode.label})"
            )
        )
        resetOpenBucketStateLocked()
        lastDbFlushMs = startTimeMs
        val entity = buildCurrentSessionEntity(nowMs = startTimeMs, mode = mode)
        if (entity != null) {
            runCatching { sessionRepository?.upsertSession(entity) }
        }
        captureAppUsageBaselineAsync(sessionId, startTimeMs, mergeExisting = false)
    }

    private suspend fun accumulateActiveTickIntoBucketLocked(
        nowMs: Long,
        prevTickMs: Long,
        tickRxDelta: Long,
        tickTxDelta: Long,
        tickWifiRx: Long,
        tickWifiTx: Long,
        tickMobRx: Long,
        tickMobTx: Long,
        sampleTransport: TransportAttribution,
        sampleIntegrity: SampleIntegrityStatus,
        conn: ConnectivityEvaluation
    ) {
        val sid = activeSessionId ?: return
        val microWindowMs = NetworkSessionLifecycleEngine.HISTORY_MICRO_FLUSH_SEC * 1000L
        val tickDtMs = if (prevTickMs > 0L && (nowMs - prevTickMs) in 1L..15_000L) {
            nowMs - prevTickMs
        } else {
            1_000L
        }
        val tickStart = (nowMs - tickDtMs).coerceAtLeast(activeSessionStartMs)
        val isConfirmedValid = sampleIntegrity == SampleIntegrityStatus.VALID &&
            (sampleTransport == TransportAttribution.WIFI ||
                sampleTransport == TransportAttribution.MOBILE ||
                sampleTransport == TransportAttribution.BOTH)

        // Check if open minute / Initial Bucket boundary was reached or crossed
        if (openBucketStartMs > 0L && openBucketMinuteEndMs > 0L && nowMs >= openBucketMinuteEndMs) {
            val completedEndMs = openBucketMinuteEndMs
            val completedStartMs = openBucketMinuteStartMs
            val wasInitialBucket = openBucketIsInitial
            flushOpenBucketToPendingLocked(completedEndMs)
            flushPendingDbSamplesLocked(nowMs, force = true)
            // Initial Bucket writes 6s checkpoints (current way) so compact it once it finishes;
            // steady-state full-minute buckets are already written as a single 60s row.
            if (wasInitialBucket) {
                runCatching {
                    sessionRepository?.compactSessionSamplesToMinuteMinimum(
                        sessionId = sid,
                        completedBeforeMs = completedEndMs,
                        sessionStartMs = activeSessionStartMs
                    )
                }
            }
            captureAppUsageCheckpointAsync(sid, completedStartMs, completedEndMs)
        }

        if (!isConfirmedValid) {
            if (openBucketStartMs > 0L && openBucketIsInitial && (nowMs - openBucketStartMs) >= microWindowMs) {
                flushOpenBucketToPendingLocked(minOf(nowMs, openBucketStartMs + microWindowMs))
            }
            return
        }

        val currentBounds = NetworkSessionLifecycleEngine.resolveHistoryBucketBounds(
            sessionStartMs = activeSessionStartMs,
            pointTimestampMs = maxOf(tickStart, activeSessionStartMs)
        )

        if (openBucketStartMs > 0L) {
            val bucketAge = nowMs - openBucketStartMs
            val transportChanged = openBucketTransport != null && openBucketTransport != sampleTransport
            if (transportChanged || (openBucketIsInitial && bucketAge >= microWindowMs)) {
                flushOpenBucketToPendingLocked(minOf(nowMs, openBucketMinuteEndMs.takeIf { it > 0L } ?: nowMs))
            }
        }

        if (openBucketStartMs == 0L) {
            openBucketStartMs = maxOf(tickStart, currentBounds.startMs)
            openBucketEndMs = nowMs
            openBucketMinuteStartMs = currentBounds.startMs
            openBucketMinuteEndMs = currentBounds.endMs
            openBucketIsInitial = currentBounds.isInitialBucket
            openBucketLabel = currentBounds.bucketLabel
            openBucketTransport = sampleTransport
            openBucketIntegrity = SampleIntegrityStatus.VALID
            openBucketNetworkKey = conn.connectionKey
            openBucketWifiSsid = conn.wifiSsid
            openBucketPostRecovery = nextSampleIsPostRecovery
            nextSampleIsPostRecovery = false
            openBucketDownloadedBytes = 0L
            openBucketUploadedBytes = 0L
            openBucketWifiRxBytes = 0L
            openBucketWifiTxBytes = 0L
            openBucketMobileRxBytes = 0L
            openBucketMobileTxBytes = 0L
            openBucketConfirmedTickCount = 0
            openBucketConfirmedDurationMs = 0L
        } else {
            openBucketEndMs = nowMs
            if (!conn.wifiSsid.isNullOrBlank()) openBucketWifiSsid = conn.wifiSsid
        }

        openBucketDownloadedBytes += tickRxDelta
        openBucketUploadedBytes += tickTxDelta
        openBucketWifiRxBytes += tickWifiRx
        openBucketWifiTxBytes += tickWifiTx
        openBucketMobileRxBytes += tickMobRx
        openBucketMobileTxBytes += tickMobTx
        openBucketConfirmedTickCount += 1
        openBucketConfirmedDurationMs += tickDtMs

        // Keep 6-second checkpoint flush ONLY for the mid-minute Initial Bucket.
        // Full-minute buckets aggregate in memory and persist as one finalized 1-minute sample at boundary.
        if (openBucketIsInitial && (nowMs - openBucketStartMs) >= microWindowMs) {
            flushOpenBucketToPendingLocked(nowMs)
        }
    }

    private fun flushOpenBucketToPendingLocked(endTimeMs: Long) {
        val sid = activeSessionId ?: run {
            resetOpenBucketStateLocked()
            return
        }
        val confirmedTransport = openBucketTransport
        if (openBucketStartMs <= 0L || openBucketConfirmedTickCount <= 0 || openBucketConfirmedDurationMs <= 0L ||
            (confirmedTransport != TransportAttribution.WIFI &&
                confirmedTransport != TransportAttribution.MOBILE &&
                confirmedTransport != TransportAttribution.BOTH)
        ) {
            resetOpenBucketStateLocked()
            return
        }
        val actualEnd = maxOf(endTimeMs, openBucketEndMs, openBucketStartMs + 1L)
        val durationMs = openBucketConfirmedDurationMs.coerceAtLeast(1L)
        val hasWifi = confirmedTransport == TransportAttribution.WIFI || confirmedTransport == TransportAttribution.BOTH
        val hasMob = confirmedTransport == TransportAttribution.MOBILE || confirmedTransport == TransportAttribution.BOTH
        val intervalSec = if (openBucketIsInitial) {
            NetworkSessionLifecycleEngine.HISTORY_MICRO_FLUSH_SEC
        } else {
            NetworkSessionLifecycleEngine.HISTORY_BUCKET_MIN_SEC
        }

        pendingDbSamples.add(
            NetworkSamplePoint(
                sessionId = sid,
                timestampMs = actualEnd,
                intervalStartMs = openBucketStartMs,
                intervalEndMs = actualEnd,
                actualDurationMs = durationMs,
                configuredIntervalSec = intervalSec,
                downloadedBytes = openBucketDownloadedBytes,
                uploadedBytes = openBucketUploadedBytes,
                wifiRxBytes = if (hasWifi) openBucketWifiRxBytes else null,
                wifiTxBytes = if (hasWifi) openBucketWifiTxBytes else null,
                mobileRxBytes = if (hasMob) openBucketMobileRxBytes else null,
                mobileTxBytes = if (hasMob) openBucketMobileTxBytes else null,
                transportType = confirmedTransport,
                integrityStatus = SampleIntegrityStatus.VALID,
                networkKey = openBucketNetworkKey,
                wifiSsid = openBucketWifiSsid,
                isPostRecovery = openBucketPostRecovery,
                isInitialBucket = openBucketIsInitial,
                bucketLabel = openBucketLabel
            )
        )
        resetOpenBucketStateLocked()
    }

    private fun resetOpenBucketStateLocked() {
        openBucketStartMs = 0L
        openBucketEndMs = 0L
        openBucketMinuteStartMs = 0L
        openBucketMinuteEndMs = 0L
        openBucketIsInitial = false
        openBucketLabel = null
        openBucketDownloadedBytes = 0L
        openBucketUploadedBytes = 0L
        openBucketWifiRxBytes = 0L
        openBucketWifiTxBytes = 0L
        openBucketMobileRxBytes = 0L
        openBucketMobileTxBytes = 0L
        openBucketTransport = null
        openBucketIntegrity = SampleIntegrityStatus.VALID
        openBucketNetworkKey = ""
        openBucketWifiSsid = null
        openBucketPostRecovery = false
        openBucketConfirmedTickCount = 0
        openBucketConfirmedDurationMs = 0L
    }

    private suspend fun persistPeriodCheckpointIfDueLocked(nowMs: Long) {
        val touchIntervalMs = if (openBucketIsInitial) 6_000L else 30_000L
        if (pendingDbSamples.isNotEmpty() || (nowMs - lastDbFlushMs) >= touchIntervalMs) {
            flushPendingDbSamplesLocked(nowMs, force = true)
        }
    }

    private suspend fun flushPendingDbSamplesLocked(nowMs: Long, force: Boolean) {
        val repo = sessionRepository ?: return
        if (!force && pendingDbSamples.isEmpty()) return
        val mode = currentMonitoringMode()
        val sessionEntity = buildCurrentSessionEntity(nowMs, mode)
        if (sessionEntity != null) {
            val batch = pendingDbSamples.toList()
            pendingDbSamples.clear()
            runCatching { repo.persistBatchAndTouchSession(sessionEntity, batch) }
            lastDbFlushMs = nowMs
        } else {
            pendingDbSamples.clear()
        }
    }

    suspend fun finalizeForBackupQuiesce(cutoffMs: Long) {
        backupPaused = true
        val oldJob = samplingJob
        samplingJob = null
        oldJob?.cancel()
        runCatching { oldJob?.join() }

        lifecycleMutex.withLock {
            if (activeSessionId != null && activeSessionStatus.isOpen) {
                finalizeActiveSessionLocked(
                    finalStatus = MonitoringSessionStatus.FINALIZED,
                    endTimeMs = cutoffMs,
                    reason = "Ended cleanly for backup",
                    nowMs = cutoffMs
                )
            }
            prevTotalRxBytes = null
            prevTotalTxBytes = null
            prevMobileRxBytes = null
            prevMobileTxBytes = null
            prevTickTimestampMs = 0L
        }
        // Wait for any in-flight per-app checkpoint flush triggered during finalization
        runCatching { lastAppUsageJob?.join() }
    }

    fun resumeAfterBackupQuiesceIfEnabled() {
        backupPaused = false
        if (screenOffPaused || (!isMasterEnabled && !isOverlayPreviewEnabled)) return
        scope.launch {
            lifecycleMutex.withLock {
                if (!backupPaused && !screenOffPaused && (isMasterEnabled || isOverlayPreviewEnabled)) {
                    startCallbacksAndSamplingLocked()
                    wakeSamplingChannel.trySend(Unit)
                }
            }
        }
    }

    /**
     * Pauses all network polling and OS connectivity/telephony callbacks while the screen is off
     * and the device is NOT charging (saving battery). Resumes seamlessly when screen turns on OR
     * when external charging power is connected while screen remains off.
     */
    suspend fun setScreenOffPaused(paused: Boolean) {
        if (paused) {
            if (screenOffPaused) return
            screenOffPaused = true
            val oldJob = samplingJob
            samplingJob = null
            oldJob?.cancel()
            runCatching { oldJob?.join() }
            lifecycleMutex.withLock {
                val now = System.currentTimeMillis()
                if (activeSessionId != null && activeSessionStatus.isOpen) {
                    flushOpenBucketToPendingLocked(now)
                    flushPendingDbSamplesLocked(now, force = true)
                }
                prevTotalRxBytes = null
                prevTotalTxBytes = null
                prevMobileRxBytes = null
                prevMobileTxBytes = null
                prevTickTimestampMs = 0L
                nextSampleIsPostRecovery = true
                unregisterNetworkCallbacks()
                unregisterTelephonySignalCallbacks()
            }
        } else {
            if (!screenOffPaused) return
            screenOffPaused = false
            if (backupPaused || (!isMasterEnabled && !isOverlayPreviewEnabled)) return
            lifecycleMutex.withLock {
                if (!screenOffPaused && !backupPaused && (isMasterEnabled || isOverlayPreviewEnabled)) {
                    prevTotalRxBytes = null
                    prevTotalTxBytes = null
                    prevMobileRxBytes = null
                    prevMobileTxBytes = null
                    prevTickTimestampMs = 0L
                    nextSampleIsPostRecovery = true
                    startCallbacksAndSamplingLocked()
                    wakeSamplingChannel.trySend(Unit)
                }
            }
        }
    }

    private suspend fun finalizeActiveSessionLocked(
        finalStatus: MonitoringSessionStatus,
        endTimeMs: Long,
        reason: String?,
        nowMs: Long
    ) {
        val sid = activeSessionId ?: return
        val sessStartMs = activeSessionStartMs
        val lastWindowStart = if (openBucketMinuteStartMs > 0L) openBucketMinuteStartMs else {
            NetworkSessionLifecycleEngine.resolveHistoryBucketBounds(sessStartMs, endTimeMs).startMs
        }
        flushOpenBucketToPendingLocked(endTimeMs)
        flushPendingDbSamplesLocked(nowMs, force = true)
        runCatching {
            sessionRepository?.compactSessionSamplesToMinuteMinimum(
                sessionId = sid,
                completedBeforeMs = Long.MAX_VALUE,
                sessionStartMs = sessStartMs
            )
            sessionRepository?.finalizeSession(
                sessionId = sid,
                finalStatus = finalStatus,
                endTimeMs = endTimeMs,
                reason = reason,
                transitions = activeTransitions,
                nowMs = nowMs
            )
        }
        captureAppUsageCheckpointAsync(
            sessionId = sid,
            windowStartMs = lastWindowStart,
            windowEndMs = endTimeMs.coerceAtLeast(lastWindowStart + 1L),
            sessionStartMs = sessStartMs
        )
        resetSessionStateVariables()
        rollingBuffer.reset()
        publishLiveStateLocked(nowMs, inspectConnectivityState())
    }

    private fun captureAppUsageBaselineAsync(
        sessionId: String,
        sessionStartMs: Long,
        mergeExisting: Boolean
    ) {
        val reader = statsReader ?: return
        ioScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val dayStart = maxOf(0L, sessionStartMs - 86_400_000L)
                val (ok, rows) = reader.readDetailedAppNetworkUsageInWindow(
                    startMs = dayStart,
                    endMs = now,
                    installEpochMs = 0L
                )
                if (!ok) return@runCatching
                val map = rows.associate { r ->
                    r.uid to UidNetworkBaseline(r.wifiRxBytes, r.wifiTxBytes, r.mobileRxBytes, r.mobileTxBytes)
                }
                val meta = rows.associate { r ->
                    r.uid to Triple(r.primaryPackageName, r.appName, r.isSystemApp)
                }
                synchronized(appUsageStateLock) {
                    appUsageSessionId = sessionId
                    if (!mergeExisting || appBaselineByUid.isEmpty()) {
                        appBaselineByUid = map
                    }
                    appLastCheckpointByUid = map
                    appLastCheckpointAtMs = sessionStartMs
                    appMetadataByUid = appMetadataByUid + meta
                }
            }
        }
    }

    private fun captureAppUsageCheckpointAsync(
        sessionId: String,
        windowStartMs: Long,
        windowEndMs: Long,
        sessionStartMs: Long = activeSessionStartMs
    ) {
        val reader = statsReader ?: return
        val repo = sessionRepository ?: return
        if (windowEndMs <= windowStartMs) return

        val (baselineMap, prevCheckpointMap) = synchronized(appUsageStateLock) {
            if (appUsageSessionId != sessionId) {
                return
            }
            appBaselineByUid to appLastCheckpointByUid
        }

        lastAppUsageJob = ioScope.launch {
            runCatching {
                val now = System.currentTimeMillis()
                val dayStart = maxOf(
                    0L,
                    sessionStartMs.takeIf { it > 0L }?.minus(86_400_000L) ?: (windowStartMs - 86_400_000L)
                )
                val (ok, currentRows) = reader.readDetailedAppNetworkUsageInWindow(
                    startMs = dayStart,
                    endMs = now,
                    installEpochMs = 0L
                )
                if (!ok || currentRows.isEmpty()) return@runCatching

                val nextCheckpointMap = currentRows.associate { r ->
                    r.uid to UidNetworkBaseline(r.wifiRxBytes, r.wifiTxBytes, r.mobileRxBytes, r.mobileTxBytes)
                }
                val updatedMeta = currentRows.associate { r ->
                    r.uid to Triple(r.primaryPackageName, r.appName, r.isSystemApp)
                }

                val intervalDeltas = AdvancedNetworkEngine.computeLiveSessionUidDeltas(prevCheckpointMap, currentRows)
                val sessionDeltas = AdvancedNetworkEngine.computeLiveSessionUidDeltas(baselineMap, currentRows)

                val intervalEntities = intervalDeltas.map { rec ->
                    MonitoringIntervalAppUsageEntity(
                        sessionId = sessionId,
                        intervalStartMs = windowStartMs,
                        intervalEndMs = windowEndMs,
                        uid = rec.uid,
                        packageName = rec.primaryPackageName,
                        appName = rec.appName,
                        isSystemApp = rec.isSystemApp,
                        wifiRxBytes = rec.wifiRxBytes,
                        wifiTxBytes = rec.wifiTxBytes,
                        mobileRxBytes = rec.mobileRxBytes,
                        mobileTxBytes = rec.mobileTxBytes
                    )
                }
                val sessionEntities = sessionDeltas.map { rec ->
                    MonitoringSessionAppUsageEntity(
                        sessionId = sessionId,
                        uid = rec.uid,
                        packageName = rec.primaryPackageName,
                        appName = rec.appName,
                        isSystemApp = rec.isSystemApp,
                        wifiRxBytes = rec.wifiRxBytes,
                        wifiTxBytes = rec.wifiTxBytes,
                        mobileRxBytes = rec.mobileRxBytes,
                        mobileTxBytes = rec.mobileTxBytes,
                        updatedAtMs = now
                    )
                }

                repo.saveSessionAndIntervalAppUsage(sessionEntities, intervalEntities)

                synchronized(appUsageStateLock) {
                    if (appUsageSessionId == sessionId) {
                        appLastCheckpointByUid = nextCheckpointMap
                        appLastCheckpointAtMs = windowEndMs
                        appMetadataByUid = appMetadataByUid + updatedMeta
                    }
                }
            }
        }
    }

    suspend fun getLiveOpenMinuteTopApps(
        viewFilter: NetworkViewFilter,
        limit: Int = 5
    ): List<IntervalAppUsageSummary> = withContext(Dispatchers.IO) {
        val reader = statsReader ?: return@withContext emptyList()
        val (sid, sessStart, prevCheckpointMap) = synchronized(appUsageStateLock) {
            Triple(appUsageSessionId, activeSessionStartMs, appLastCheckpointByUid)
        }
        if (sid == null) return@withContext emptyList()
        val now = System.currentTimeMillis()
        val dayStart = maxOf(0L, sessStart.takeIf { it > 0L }?.minus(86_400_000L) ?: (now - 86_400_000L))
        val (ok, currentRows) = reader.readDetailedAppNetworkUsageInWindow(
            startMs = dayStart,
            endMs = now,
            installEpochMs = 0L
        )
        if (!ok || currentRows.isEmpty()) return@withContext emptyList()
        val deltas = AdvancedNetworkEngine.computeLiveSessionUidDeltas(prevCheckpointMap, currentRows)
        deltas.mapNotNull { rec ->
            val filteredBytes = when (viewFilter) {
                NetworkViewFilter.COMBINED -> rec.wifiRxBytes + rec.wifiTxBytes + rec.mobileRxBytes + rec.mobileTxBytes
                NetworkViewFilter.WIFI -> rec.wifiRxBytes + rec.wifiTxBytes
                NetworkViewFilter.MOBILE -> rec.mobileRxBytes + rec.mobileTxBytes
            }
            if (filteredBytes <= 0L) return@mapNotNull null
            IntervalAppUsageSummary(
                uid = rec.uid,
                packageName = rec.primaryPackageName,
                appName = rec.appName,
                isSystemApp = rec.isSystemApp,
                wifiRxBytes = rec.wifiRxBytes,
                wifiTxBytes = rec.wifiTxBytes,
                mobileRxBytes = rec.mobileRxBytes,
                mobileTxBytes = rec.mobileTxBytes
            )
        }.sortedByDescending { item ->
            when (viewFilter) {
                NetworkViewFilter.COMBINED -> item.combinedTotalBytes
                NetworkViewFilter.WIFI -> item.wifiTotalBytes
                NetworkViewFilter.MOBILE -> item.mobileTotalBytes
            }
        }.take(limit)
    }

    private fun buildCurrentSessionEntity(nowMs: Long, mode: MonitoringMode): MonitoringSessionEntity? {
        val sid = activeSessionId ?: return null
        val repo = sessionRepository
        return MonitoringSessionEntity(
            sessionId = sid,
            startTimeMs = activeSessionStartMs,
            endTimeMs = if (activeSessionStatus.isOpen) null else activeLastVerifiedSampleAtMs,
            status = activeSessionStatus.key,
            monitoringMode = mode.key,
            graceStartedAtMs = activeGraceStartedAtMs,
            graceDeadlineMs = activeGraceDeadlineMs,
            graceReason = activeGraceReason,
            lastVerifiedSampleAtMs = activeLastVerifiedSampleAtMs.coerceAtLeast(activeSessionStartMs),
            lastActiveTransport = (activeLastTransport ?: TransportAttribution.UNAVAILABLE).key,
            transportTransitionsJson = repo?.encodeTransitionsJson(activeTransitions) ?: "[]",
            discontinuityCount = activeDiscontinuityCount,
            createdAtMs = activeSessionCreatedAtMs.takeIf { it > 0L } ?: activeSessionStartMs,
            updatedAtMs = nowMs
        )
    }

    private fun resetSessionStateVariables() {
        activeSessionId = null
        activeSessionStatus = MonitoringSessionStatus.OFF
        activeSessionStartMs = 0L
        activeLastTransport = null
        activeLastVerifiedSampleAtMs = 0L
        activeGraceStartedAtMs = null
        activeGraceDeadlineMs = null
        activeGraceReason = null
        activeDiscontinuityCount = 0
        activeTransitions.clear()
        activeSessionCreatedAtMs = 0L
        nextSampleIsPostRecovery = false
        resetOpenBucketStateLocked()
        pendingDbSamples.clear()
        rollingTotalRxAccum = 0L
        rollingTotalTxAccum = 0L
        rollingMobRxAccum = 0L
        rollingMobTxAccum = 0L
        synchronized(appUsageStateLock) {
            appUsageSessionId = null
            appBaselineByUid = emptyMap()
            appLastCheckpointByUid = emptyMap()
            appLastCheckpointAtMs = 0L
        }
    }

    private fun stopCallbacksAndSamplingLocked() {
        samplingJob?.cancel()
        samplingJob = null
        unregisterNetworkCallbacks()
        unregisterTelephonySignalCallbacks()
        rollingBuffer.reset()
        lastWifiInfoFromCallback = null
        lastSignalStrength = null
        activeConnectionKey = "Offline"
        switchingUntilEpochMs = 0L
        lastObservedConnectionState = NetworkConnectionState.STOPPED
        prevTotalRxBytes = null
        prevTotalTxBytes = null
        prevMobileRxBytes = null
        prevMobileTxBytes = null
        prevInterfaceName = null
        prevTickTimestampMs = 0L
        rollingTotalRxAccum = 0L
        rollingTotalTxAccum = 0L
        rollingMobRxAccum = 0L
        rollingMobTxAccum = 0L
        _speedSnapshot.value = RollingSpeedSnapshot(
            enabled = false,
            intervalSec = currentIntervalSec,
            viewFilter = currentViewFilter,
            connectionState = NetworkConnectionState.STOPPED,
            isSpeedStale = true
        )
        _signalSnapshot.value = LiveSignalSnapshot(enabled = false)
        _liveStateSnapshot.value = MonitoringLiveStateSnapshot(
            status = MonitoringSessionStatus.OFF,
            connectionState = NetworkConnectionState.STOPPED,
            mode = currentMonitoringMode(),
            isSpeedStale = true
        )
    }

    private fun publishLiveStateLocked(nowMs: Long, conn: ConnectivityEvaluation) {
        val mode = currentMonitoringMode()
        val connState = resolveCurrentConnectionState(nowMs, conn)
        val isStale = !connState.isActive
        val sessWifi = rollingBuffer.getSessionWifiBytes()
        val sessMob = rollingBuffer.getSessionMobileBytes()
        if (!isMasterEnabled) {
            _liveStateSnapshot.value = MonitoringLiveStateSnapshot(
                sessionId = null,
                status = MonitoringSessionStatus.OFF,
                connectionState = NetworkConnectionState.STOPPED,
                mode = mode,
                activeTransport = conn.preferredTransport,
                hasWifiInternet = conn.hasWifiInternet,
                hasMobileInternet = conn.hasMobileInternet,
                simultaneousNetworksActive = conn.hasWifiInternet && conn.hasMobileInternet,
                isSpeedStale = true,
                sessionMobileBytes = 0L,
                sessionWifiBytes = 0L,
                statusNote = "Enable Wi-Fi or Mobile Data monitoring to track live network activity"
            )
            return
        }

        val remainingSec = if (activeSessionStatus == MonitoringSessionStatus.WAITING_FOR_CONNECTION && activeGraceDeadlineMs != null) {
            (((activeGraceDeadlineMs!! - nowMs).coerceAtLeast(0L) + 999L) / 1000L).toInt()
                .coerceIn(0, NetworkSessionLifecycleEngine.GRACE_PERIOD_SEC)
        } else null

        val status = when {
            activeSessionId == null -> MonitoringSessionStatus.OFF
            else -> activeSessionStatus
        }

        val note = when {
            connState == NetworkConnectionState.NETWORK_SWITCHING ->
                "Switching network interface — baseline reset safely to prevent spikes"
            status == MonitoringSessionStatus.WAITING_FOR_CONNECTION ->
                activeGraceReason ?: "Waiting for qualifying network"
            status == MonitoringSessionStatus.ACTIVE && conn.hasWifiInternet && conn.hasMobileInternet ->
                "Active unified session (Wi-Fi + Mobile decomposed live)"
            status == MonitoringSessionStatus.ACTIVE ->
                "Active unified session (${conn.preferredTransport.label})"
            mode == MonitoringMode.MOBILE_ONLY && conn.hasWifiInternet ->
                "Standby on Wi-Fi (paused to save battery — Wi-Fi toggle is OFF)"
            mode == MonitoringMode.WIFI_ONLY && conn.hasMobileInternet ->
                "Standby on Mobile Data (paused to save battery — Mobile Data toggle is OFF)"
            else -> "Standby — waiting for enabled network"
        }

        _liveStateSnapshot.value = MonitoringLiveStateSnapshot(
            sessionId = activeSessionId,
            status = status,
            connectionState = connState,
            mode = mode,
            activeTransport = if (status == MonitoringSessionStatus.ACTIVE) {
                conn.preferredTransport
            } else {
                activeLastTransport ?: conn.preferredTransport
            },
            hasWifiInternet = conn.hasWifiInternet,
            hasMobileInternet = conn.hasMobileInternet,
            simultaneousNetworksActive = conn.hasWifiInternet && conn.hasMobileInternet,
            isSpeedStale = isStale,
            sessionMobileBytes = sessMob,
            sessionWifiBytes = sessWifi,
            sessionStartTimeMs = activeSessionStartMs,
            elapsedDurationMs = if (activeSessionStartMs > 0L) (nowMs - activeSessionStartMs).coerceAtLeast(0L) else 0L,
            graceStartedAtMs = activeGraceStartedAtMs,
            graceDeadlineMs = activeGraceDeadlineMs,
            graceRemainingSec = remainingSec,
            graceReason = activeGraceReason,
            lastVerifiedSampleAtMs = activeLastVerifiedSampleAtMs,
            discontinuityCount = activeDiscontinuityCount,
            statusNote = note
        )
    }

    private data class ConnectivityEvaluation(
        val defaultConnTypeLabel: String,
        val isConnected: Boolean,
        val isMetered: Boolean,
        val hasWifiInternet: Boolean,
        val hasMobileInternet: Boolean,
        val hasOtherInternet: Boolean,
        val hasVpnActive: Boolean,
        val interfaceName: String?,
        val wifiSsid: String?,
        val connectionKey: String,
        val preferredTransport: TransportAttribution
    )

    @Suppress("DEPRECATION")
    private fun inspectConnectivityState(): ConnectivityEvaluation {
        return try {
            val cm = connectivityManager ?: return ConnectivityEvaluation(
                defaultConnTypeLabel = "Offline",
                isConnected = false,
                isMetered = false,
                hasWifiInternet = false,
                hasMobileInternet = false,
                hasOtherInternet = false,
                hasVpnActive = false,
                interfaceName = null,
                wifiSsid = null,
                connectionKey = "OFFLINE",
                preferredTransport = TransportAttribution.UNAVAILABLE
            )

            var hasWifi = false
            var hasMobile = false
            var hasOther = false
            var hasVpn = false
            var wifiNet: Network? = null
            var mobileNet: Network? = null
            var otherNet: Network? = null
            var wifiCaps: NetworkCapabilities? = null
            var mobileCaps: NetworkCapabilities? = null

            // Use event-driven NetworkCallback cache first (NO per-tick cm.allNetworks IPC polling!)
            val activeNet = activeDefaultNetwork ?: cm.activeNetwork
            val activeCaps = activeNet?.let { trackedNetworks[it]?.capabilities ?: runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
            val activeHasVpn = activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

            val evaluated = mutableListOf<Pair<Network, NetworkCapabilities>>()
            val snapshotEntries = trackedNetworks.entries.toList()
            for ((net, entry) in snapshotEntries) {
                val caps = entry.capabilities ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    hasVpn = true
                }
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    evaluated.add(net to caps)
                }
            }
            if (activeNet != null && activeCaps != null && evaluated.none { it.first == activeNet }) {
                if (activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    hasVpn = true
                }
                if (activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    evaluated.add(activeNet to activeCaps)
                }
            }

            fun isNotSuspended(caps: NetworkCapabilities): Boolean =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED)
                } else true

            fun isCaptivePortal(caps: NetworkCapabilities): Boolean =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)

            fun isValidated(caps: NetworkCapabilities): Boolean =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

            val hasValidatedWifi = evaluated.any { (_, c) ->
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    isNotSuspended(c) && !isCaptivePortal(c) && isValidated(c)
            }
            val anyValidatedNetwork = evaluated.any { (_, c) ->
                isNotSuspended(c) && !isCaptivePortal(c) && isValidated(c)
            }

            for ((net, caps) in evaluated) {
                val notSuspended = isNotSuspended(caps)
                if (!notSuspended) continue
                val captive = isCaptivePortal(caps)
                val validated = isValidated(caps)

                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    // Never let an unvalidated/captive Wi-Fi network shadow an active validated Mobile Data link
                    val wifiUsable = !captive && (validated || (!anyValidatedNetwork && net == activeNet))
                    if (wifiUsable) {
                        hasWifi = true
                        if (wifiNet == null || net == activeNet) {
                            wifiNet = net
                            wifiCaps = caps
                        }
                    }
                }
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                    // Activate on Mobile Data promptly even while validation is settling or when wrapped by VPN,
                    // as long as a validated Wi-Fi link is not the sole validated active transport unless net == activeNet.
                    val mobileUsable = !captive && (validated || !hasValidatedWifi || net == activeNet || activeHasVpn)
                    if (mobileUsable) {
                        hasMobile = true
                        if (mobileNet == null || net == activeNet) {
                            mobileNet = net
                            mobileCaps = caps
                        }
                    }
                }
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                    (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH))
                ) {
                    val otherUsable = !captive && (validated || (!anyValidatedNetwork && net == activeNet))
                    if (otherUsable) {
                        hasOther = true
                        if (otherNet == null) otherNet = net
                    }
                }
            }

            val activeWifiQualified = hasWifi && activeNet != null &&
                (activeNet == wifiNet || (activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                    !isCaptivePortal(activeCaps) && (isValidated(activeCaps) || !anyValidatedNetwork)))
            val activeMobileQualified = hasMobile && activeNet != null &&
                (activeNet == mobileNet || activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true)

            val defaultTransportHint: TransportAttribution? = when {
                activeWifiQualified && activeMobileQualified -> TransportAttribution.BOTH
                activeWifiQualified -> TransportAttribution.WIFI
                activeMobileQualified -> TransportAttribution.MOBILE
                activeHasVpn && hasMobile && !hasWifi -> TransportAttribution.MOBILE
                activeHasVpn && hasWifi && !hasMobile -> TransportAttribution.WIFI
                else -> null
            }

            val primaryNet: Network? = when {
                !hasWifi && hasMobile -> mobileNet ?: activeNet
                hasWifi && !hasMobile -> wifiNet ?: activeNet
                defaultTransportHint == TransportAttribution.MOBILE -> mobileNet ?: activeNet
                defaultTransportHint == TransportAttribution.WIFI -> wifiNet ?: activeNet
                else -> activeNet ?: mobileNet ?: wifiNet ?: otherNet
            }
            val primaryCaps: NetworkCapabilities? = when (primaryNet) {
                mobileNet -> mobileCaps ?: activeCaps
                wifiNet -> wifiCaps ?: activeCaps
                else -> activeCaps
            }

            val metered = primaryCaps?.let { !it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) } ?: hasMobile
            val linkProps: LinkProperties? = primaryNet?.let {
                trackedNetworks[it]?.linkProperties ?: runCatching { cm.getLinkProperties(it) }.getOrNull()
            }
            val ifaceName = linkProps?.interfaceName

            val defaultType = when {
                !hasWifi && !hasMobile && !hasOther -> "Offline"
                defaultTransportHint == TransportAttribution.MOBILE -> "Mobile Data"
                defaultTransportHint == TransportAttribution.WIFI -> "Wi-Fi"
                hasWifi && hasMobile -> "Wi-Fi + Mobile"
                hasWifi -> "Wi-Fi"
                hasMobile -> "Mobile Data"
                activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
                activeCaps?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true -> "Bluetooth"
                else -> "Other"
            }

            val preferredTransport = when {
                hasOther -> TransportAttribution.AMBIGUOUS
                hasWifi && hasMobile -> defaultTransportHint ?: TransportAttribution.BOTH
                hasWifi -> TransportAttribution.WIFI
                hasMobile -> TransportAttribution.MOBILE
                else -> TransportAttribution.UNAVAILABLE
            }

            val wifiSsid = if (hasWifi) {
                val info = lastWifiInfoFromCallback ?: runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        (wifiCaps ?: activeCaps)?.transportInfo as? WifiInfo
                    } else null ?: wifiManager?.connectionInfo
                }.getOrNull()
                AdvancedNetworkEngine.cleanWifiSsid(info?.ssid)
            } else null

            val connKey = "${preferredTransport.key}:${ifaceName ?: defaultType}"
            ConnectivityEvaluation(
                defaultConnTypeLabel = defaultType,
                isConnected = hasWifi || hasMobile || hasOther,
                isMetered = metered,
                hasWifiInternet = hasWifi,
                hasMobileInternet = hasMobile,
                hasOtherInternet = hasOther,
                hasVpnActive = hasVpn,
                interfaceName = ifaceName,
                wifiSsid = wifiSsid,
                connectionKey = connKey,
                preferredTransport = preferredTransport
            )
        } catch (_: Exception) {
            ConnectivityEvaluation(
                defaultConnTypeLabel = "Offline",
                isConnected = false,
                isMetered = false,
                hasWifiInternet = false,
                hasMobileInternet = false,
                hasOtherInternet = false,
                hasVpnActive = false,
                interfaceName = null,
                wifiSsid = null,
                connectionKey = "OFFLINE",
                preferredTransport = TransportAttribution.UNAVAILABLE
            )
        }
    }

    private fun wakeSamplingAndSignal() {
        if (backupPaused || screenOffPaused) return
        wakeSamplingChannel.trySend(Unit)
        scope.launch { publishSignalSnapshot() }
    }

    private fun updateTrackedNetwork(
        network: Network,
        capabilities: NetworkCapabilities? = null,
        linkProperties: LinkProperties? = null
    ) {
        val prev = trackedNetworks[network]
        val nextCaps = capabilities ?: prev?.capabilities ?: runCatching { connectivityManager?.getNetworkCapabilities(network) }.getOrNull()
        val nextLink = linkProperties ?: prev?.linkProperties ?: runCatching { connectivityManager?.getLinkProperties(network) }.getOrNull()
        trackedNetworks[network] = TrackedNetworkEntry(nextCaps, nextLink)
    }

    private fun removeTrackedNetwork(network: Network) {
        trackedNetworks.remove(network)
        synchronized(activeWifiNetworks) { activeWifiNetworks.remove(network) }
        synchronized(activeMobileNetworks) { activeMobileNetworks.remove(network) }
        synchronized(activeOtherNetworks) { activeOtherNetworks.remove(network) }
        synchronized(activeVpnNetworks) { activeVpnNetworks.remove(network) }
        if (activeDefaultNetwork == network) {
            activeDefaultNetwork = null
        }
    }

    @Suppress("DEPRECATION")
    private fun seedInitialTrackedNetworks(cm: ConnectivityManager) {
        activeDefaultNetwork = runCatching { cm.activeNetwork }.getOrNull()
        runCatching {
            cm.allNetworks.forEach { net ->
                val caps = runCatching { cm.getNetworkCapabilities(net) }.getOrNull()
                val lp = runCatching { cm.getLinkProperties(net) }.getOrNull()
                if (caps != null) {
                    trackedNetworks[net] = TrackedNetworkEntry(caps, lp)
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        synchronized(activeVpnNetworks) { activeVpnNetworks.add(net) }
                    }
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        synchronized(activeWifiNetworks) { activeWifiNetworks.add(net) }
                    }
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                        synchronized(activeMobileNetworks) { activeMobileNetworks.add(net) }
                    }
                }
            }
        }
    }

    /**
     * Dynamically reconciles independent ConnectivityManager & Telephony callbacks so only
     * enabled transports hold OS registrations — zero duplicate callbacks, zero wasted wakeups.
     */
    private fun reconcileCallbacksLocked() {
        if (backupPaused || screenOffPaused) return
        val cm = connectivityManager ?: return
        val needDefault = isWifiMonitorEnabled || isMobileMonitorEnabled || isOverlayPreviewEnabled
        val needWifi = isWifiMonitorEnabled || isOverlayPreviewEnabled
        val needMobile = isMobileMonitorEnabled || isOverlayPreviewEnabled

        if (needDefault && !defaultCallbackRegistered) {
            seedInitialTrackedNetworks(cm)
            val defCb = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                    override fun onAvailable(network: Network) {
                        val prevDefault = activeDefaultNetwork
                        activeDefaultNetwork = network
                        if (prevDefault != null && prevDefault != network) {
                            switchingUntilEpochMs = System.currentTimeMillis() + 1_500L
                        }
                        lastWifiInfoFromCallback = null
                        updateTrackedNetwork(network)
                        wakeSamplingAndSignal()
                    }

                    override fun onLost(network: Network) {
                        if (activeDefaultNetwork == network) activeDefaultNetwork = null
                        lastWifiInfoFromCallback = null
                        removeTrackedNetwork(network)
                        wakeSamplingAndSignal()
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        activeDefaultNetwork = network
                        updateTrackedNetwork(network, capabilities = networkCapabilities)
                        val info = networkCapabilities.transportInfo as? WifiInfo
                        if (info != null) {
                            lastWifiInfoFromCallback = info
                        } else if (!networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                            lastWifiInfoFromCallback = null
                        }
                        synchronized(activeVpnNetworks) {
                            if (networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                                activeVpnNetworks.add(network)
                            } else {
                                activeVpnNetworks.remove(network)
                            }
                        }
                        wakeSamplingAndSignal()
                    }

                    override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                        updateTrackedNetwork(network, linkProperties = linkProperties)
                        wakeSamplingAndSignal()
                    }
                }
            } else {
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        val prevDefault = activeDefaultNetwork
                        activeDefaultNetwork = network
                        if (prevDefault != null && prevDefault != network) {
                            switchingUntilEpochMs = System.currentTimeMillis() + 1_500L
                        }
                        updateTrackedNetwork(network)
                        wakeSamplingAndSignal()
                    }

                    override fun onLost(network: Network) {
                        if (activeDefaultNetwork == network) activeDefaultNetwork = null
                        lastWifiInfoFromCallback = null
                        removeTrackedNetwork(network)
                        wakeSamplingAndSignal()
                    }

                    override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                        activeDefaultNetwork = network
                        updateTrackedNetwork(network, capabilities = networkCapabilities)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val info = networkCapabilities.transportInfo as? WifiInfo
                            if (info != null) lastWifiInfoFromCallback = info
                        }
                        synchronized(activeVpnNetworks) {
                            if (networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                                activeVpnNetworks.add(network)
                            } else {
                                activeVpnNetworks.remove(network)
                            }
                        }
                        wakeSamplingAndSignal()
                    }

                    override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                        updateTrackedNetwork(network, linkProperties = linkProperties)
                        wakeSamplingAndSignal()
                    }
                }
            }
            try {
                cm.registerDefaultNetworkCallback(defCb)
                defaultNetworkCallback = defCb
                defaultCallbackRegistered = true
            } catch (_: Exception) {
                defaultNetworkCallback = null
                defaultCallbackRegistered = false
            }
        } else if (!needDefault && defaultCallbackRegistered) {
            runCatching { defaultNetworkCallback?.let { cm.unregisterNetworkCallback(it) } }
            defaultNetworkCallback = null
            defaultCallbackRegistered = false
        }

        if (needWifi && !wifiCallbackRegistered) {
            val wifiCb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    synchronized(activeWifiNetworks) { activeWifiNetworks.add(network) }
                    updateTrackedNetwork(network)
                    wakeSamplingAndSignal()
                }

                override fun onLost(network: Network) {
                    removeTrackedNetwork(network)
                    wakeSamplingAndSignal()
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    val usable = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        (Build.VERSION.SDK_INT < Build.VERSION_CODES.P ||
                            networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED))
                    synchronized(activeWifiNetworks) {
                        if (usable) activeWifiNetworks.add(network) else activeWifiNetworks.remove(network)
                    }
                    updateTrackedNetwork(network, capabilities = networkCapabilities)
                    wakeSamplingAndSignal()
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    updateTrackedNetwork(network, linkProperties = linkProperties)
                    wakeSamplingAndSignal()
                }
            }
            try {
                val wifiReq = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(wifiReq, wifiCb)
                wifiNetworkCallback = wifiCb
                wifiCallbackRegistered = true
            } catch (_: Exception) {
                wifiNetworkCallback = null
                wifiCallbackRegistered = false
            }
        } else if (!needWifi && wifiCallbackRegistered) {
            runCatching { wifiNetworkCallback?.let { cm.unregisterNetworkCallback(it) } }
            wifiNetworkCallback = null
            wifiCallbackRegistered = false
            synchronized(activeWifiNetworks) { activeWifiNetworks.clear() }
        }

        if (needMobile && !cellularCallbackRegistered) {
            val cellCb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    synchronized(activeMobileNetworks) { activeMobileNetworks.add(network) }
                    updateTrackedNetwork(network)
                    wakeSamplingAndSignal()
                }

                override fun onLost(network: Network) {
                    removeTrackedNetwork(network)
                    wakeSamplingAndSignal()
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    val usable = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        (Build.VERSION.SDK_INT < Build.VERSION_CODES.P ||
                            networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED))
                    synchronized(activeMobileNetworks) {
                        if (usable) activeMobileNetworks.add(network) else activeMobileNetworks.remove(network)
                    }
                    updateTrackedNetwork(network, capabilities = networkCapabilities)
                    wakeSamplingAndSignal()
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    updateTrackedNetwork(network, linkProperties = linkProperties)
                    wakeSamplingAndSignal()
                }
            }
            try {
                val cellReq = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(cellReq, cellCb)
                cellularNetworkCallback = cellCb
                cellularCallbackRegistered = true
            } catch (_: Exception) {
                cellularNetworkCallback = null
                cellularCallbackRegistered = false
            }
        } else if (!needMobile && cellularCallbackRegistered) {
            runCatching { cellularNetworkCallback?.let { cm.unregisterNetworkCallback(it) } }
            cellularNetworkCallback = null
            cellularCallbackRegistered = false
            synchronized(activeMobileNetworks) { activeMobileNetworks.clear() }
        }

        networkCallbackRegistered = defaultCallbackRegistered || wifiCallbackRegistered || cellularCallbackRegistered

        if (needMobile && !telephonyCallbackRegistered) {
            registerTelephonySignalCallbacks()
        } else if (!needMobile && telephonyCallbackRegistered) {
            unregisterTelephonySignalCallbacks()
            lastSignalStrength = null
        }
    }

    private fun unregisterNetworkCallbacks() {
        val cm = connectivityManager
        if (defaultCallbackRegistered) {
            runCatching { defaultNetworkCallback?.let { cm?.unregisterNetworkCallback(it) } }
        }
        if (wifiCallbackRegistered) {
            runCatching { wifiNetworkCallback?.let { cm?.unregisterNetworkCallback(it) } }
        }
        if (cellularCallbackRegistered) {
            runCatching { cellularNetworkCallback?.let { cm?.unregisterNetworkCallback(it) } }
        }
        defaultNetworkCallback = null
        wifiNetworkCallback = null
        cellularNetworkCallback = null
        defaultCallbackRegistered = false
        wifiCallbackRegistered = false
        cellularCallbackRegistered = false
        networkCallbackRegistered = false
        activeDefaultNetwork = null
        trackedNetworks.clear()
        synchronized(activeWifiNetworks) { activeWifiNetworks.clear() }
        synchronized(activeMobileNetworks) { activeMobileNetworks.clear() }
        synchronized(activeOtherNetworks) { activeOtherNetworks.clear() }
        synchronized(activeVpnNetworks) { activeVpnNetworks.clear() }
    }

    @Suppress("DEPRECATION")
    private fun registerTelephonySignalCallbacks() {
        if (telephonyCallbackRegistered) return
        val tm = telephonyManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength) {
                        lastSignalStrength = signalStrength
                        if (isMobileMonitorEnabled || isOverlayPreviewEnabled) scope.launch { publishSignalSnapshot() }
                    }
                }
                tm.registerTelephonyCallback(context.mainExecutor, cb)
                telephonyCallback = cb
                telephonyCallbackRegistered = true
            } else {
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onSignalStrengthsChanged(signalStrength: SignalStrength?) {
                        lastSignalStrength = signalStrength
                        if (isMobileMonitorEnabled || isOverlayPreviewEnabled) scope.launch { publishSignalSnapshot() }
                    }
                }
                tm.listen(listener, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
                phoneStateListener = listener
                telephonyCallbackRegistered = true
            }
        } catch (_: SecurityException) {
            telephonyCallbackRegistered = false
        } catch (_: Exception) {
            telephonyCallbackRegistered = false
        }
    }

    @Suppress("DEPRECATION")
    private fun unregisterTelephonySignalCallbacks() {
        if (!telephonyCallbackRegistered) return
        val tm = telephonyManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (telephonyCallback as? TelephonyCallback)?.let { tm.unregisterTelephonyCallback(it) }
                telephonyCallback = null
            } else {
                phoneStateListener?.let { tm.listen(it, PhoneStateListener.LISTEN_NONE) }
                phoneStateListener = null
            }
        } catch (_: Exception) {
        } finally {
            telephonyCallbackRegistered = false
        }
    }

    private fun publishSignalSnapshot(
        nowMs: Long = System.currentTimeMillis(),
        conn: ConnectivityEvaluation = inspectConnectivityState()
    ) {
        if (!isMasterEnabled && !isOverlayPreviewEnabled) return
        val wifiSnap = readWifiSnapshot(isWifiActive = conn.hasWifiInternet)
        val cellularSnap = readCellularSnapshot(isCellularActive = conn.hasMobileInternet)

        _signalSnapshot.value = LiveSignalSnapshot(
            enabled = true,
            activeConnectionType = conn.defaultConnTypeLabel,
            isConnected = conn.isConnected,
            isMetered = conn.isMetered,
            wifi = wifiSnap,
            cellular = cellularSnap,
            lastUpdatedEpochMs = nowMs
        )
    }

    @Suppress("DEPRECATION")
    private fun readWifiSnapshot(isWifiActive: Boolean): WifiSignalSnapshot {
        if (!isWifiActive) {
            return WifiSignalSnapshot(connected = false)
        }
        val hasWifiPerm = PermissionChecker.hasWifiStatePermission(context)
        if (!hasWifiPerm) {
            return WifiSignalSnapshot(
                connected = true,
                ssidMissingReason = "ACCESS_WIFI_STATE permission unavailable"
            )
        }

        val info: WifiInfo? = lastWifiInfoFromCallback ?: try {
            val cm = connectivityManager
            val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            val capWifi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                caps?.transportInfo as? WifiInfo
            } else null
            capWifi ?: wifiManager?.connectionInfo
        } catch (_: Exception) {
            null
        }

        if (info == null) {
            return WifiSignalSnapshot(
                connected = true,
                ssidMissingReason = "Wi-Fi hardware info unavailable"
            )
        }

        val hasFineLoc = PermissionChecker.hasFineLocationPermission(context)
        val locationOn = PermissionChecker.isLocationServicesEnabled(context)
        val rawSsid = info.ssid
        val cleanSsid = AdvancedNetworkEngine.cleanWifiSsid(rawSsid)
        val ssidMissingReason = when {
            cleanSsid != null -> null
            !hasFineLoc -> "SSID hidden (requires Fine Location permission)"
            !locationOn -> "SSID hidden (enable device Location services)"
            else -> "SSID unavailable on this device"
        }

        val rssi = info.rssi.takeIf { it > -127 && it < 0 }
        val (quality, bars) = AdvancedNetworkEngine.classifyWifiRssi(rssi)
        val freqMhz = info.frequency.takeIf { it > 0 }
        val band = AdvancedNetworkEngine.wifiBandFromFrequencyMhz(freqMhz)

        val rxSpeed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.rxLinkSpeedMbps.takeIf { it > 0 }
        } else null
        val txSpeed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.txLinkSpeedMbps.takeIf { it > 0 }
        } else null
        val legacyLink = info.linkSpeed.takeIf { it > 0 }

        return WifiSignalSnapshot(
            connected = true,
            ssid = cleanSsid,
            rssiDbm = rssi,
            signalBars = bars,
            quality = quality,
            frequencyMhz = freqMhz,
            bandLabel = band,
            rxLinkSpeedMbps = rxSpeed ?: legacyLink,
            txLinkSpeedMbps = txSpeed ?: legacyLink,
            linkSpeedMbps = legacyLink,
            ssidMissingReason = ssidMissingReason
        )
    }

    @Suppress("DEPRECATION")
    private fun readCellularSnapshot(isCellularActive: Boolean): CellularSignalSnapshot {
        val tm = telephonyManager ?: return CellularSignalSnapshot(
            connected = false,
            isActiveDefaultNetwork = isCellularActive,
            detailNote = "Telephony service unavailable"
        )
        val hasPhonePerm = PermissionChecker.hasReadPhoneStatePermission(context)
        val carrier = runCatching { tm.networkOperatorName?.takeIf { it.isNotBlank() } }.getOrNull()

        val networkTypeInt: Int = if (hasPhonePerm) {
            try {
                tm.dataNetworkType
            } catch (_: SecurityException) {
                TelephonyManager.NETWORK_TYPE_UNKNOWN
            } catch (_: Exception) {
                TelephonyManager.NETWORK_TYPE_UNKNOWN
            }
        } else {
            TelephonyManager.NETWORK_TYPE_UNKNOWN
        }

        val techLabel = mapCellularTechnology(networkTypeInt)
        val ss: SignalStrength? = lastSignalStrength ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { tm.signalStrength }.getOrNull()
        } else null

        var primaryDbm: Int? = null
        var rsrp: Int? = null
        var rsrq: Int? = null
        var sinr: Int? = null
        var nrSsRsrp: Int? = null
        var nrSsRsrq: Int? = null
        var nrSsSinr: Int? = null
        var nrCsiRsrp: Int? = null
        var nrCsiRsrq: Int? = null
        var nrCsiSinr: Int? = null

        if (ss != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val strengths: List<CellSignalStrength> = ss.cellSignalStrengths
            val nr = strengths.filterIsInstance<CellSignalStrengthNr>().firstOrNull()
            val lte = strengths.filterIsInstance<CellSignalStrengthLte>().firstOrNull()
            val wcdma = strengths.filterIsInstance<CellSignalStrengthWcdma>().firstOrNull()
            val gsm = strengths.filterIsInstance<CellSignalStrengthGsm>().firstOrNull()
            val cdma = strengths.filterIsInstance<CellSignalStrengthCdma>().firstOrNull()

            if (nr != null) {
                nrSsRsrp = nr.ssRsrp.validCellValue()
                nrSsRsrq = nr.ssRsrq.validCellValue()
                nrSsSinr = nr.ssSinr.validCellValue()
                nrCsiRsrp = nr.csiRsrp.validCellValue()
                nrCsiRsrq = nr.csiRsrq.validCellValue()
                nrCsiSinr = nr.csiSinr.validCellValue()
                primaryDbm = nr.dbm.validDbm() ?: nrSsRsrp ?: nrCsiRsrp
            }
            if (lte != null) {
                rsrp = lte.rsrp.validDbm()
                rsrq = lte.rsrq.validCellValue()
                sinr = lte.rssnr.validCellValue()
                if (primaryDbm == null) {
                    primaryDbm = lte.dbm.validDbm() ?: rsrp
                }
            }
            if (primaryDbm == null) {
                primaryDbm = wcdma?.dbm?.validDbm()
                    ?: gsm?.dbm?.validDbm()
                    ?: cdma?.dbm?.validDbm()
            }
        }

        val effectiveTech = when {
            techLabel != "Unavailable" -> techLabel
            nrSsRsrp != null || nrCsiRsrp != null -> "5G NR"
            rsrp != null -> "4G LTE"
            else -> if (!hasPhonePerm) "Requires Phone Permission" else "Unavailable"
        }
        val (quality, bars) = AdvancedNetworkEngine.classifyCellularDbm(primaryDbm, effectiveTech)
        val cellularConnected = isCellularActive || primaryDbm != null || carrier != null

        val note = when {
            !hasPhonePerm && primaryDbm == null ->
                "Grant Phone State permission for cellular network type & deep LTE/5G metrics."
            !hasPhonePerm ->
                "Grant Phone State permission to read exact 2G/3G/4G/5G radio generation."
            !isCellularActive && primaryDbm != null ->
                "Cellular modem standby while active internet uses default transport."
            primaryDbm == null ->
                "Detailed cellular dBm metrics unavailable on this SIM/modem state."
            else -> null
        }

        return CellularSignalSnapshot(
            connected = cellularConnected,
            isActiveDefaultNetwork = isCellularActive,
            networkTechnology = effectiveTech,
            signalDbm = primaryDbm,
            signalBars = bars,
            quality = quality,
            rsrpDbm = rsrp,
            rsrqDb = rsrq,
            sinrDb = sinr,
            nrSsRsrpDbm = nrSsRsrp,
            nrSsRsrqDb = nrSsRsrq,
            nrSsSinrDb = nrSsSinr,
            nrCsiRsrpDbm = nrCsiRsrp,
            nrCsiRsrqDb = nrCsiRsrq,
            nrCsiSinrDb = nrCsiSinr,
            carrierName = carrier,
            detailNote = note
        )
    }

    private fun Int.validCellValue(): Int? =
        if (this == CellInfo.UNAVAILABLE || this == Int.MAX_VALUE || this == Int.MIN_VALUE) null else this

    private fun Int.validDbm(): Int? =
        if (this == CellInfo.UNAVAILABLE || this > -20 || this < -155) null else this

    @Suppress("DEPRECATION")
    private fun mapCellularTechnology(networkType: Int): String = when (networkType) {
        TelephonyManager.NETWORK_TYPE_NR -> "5G NR"
        TelephonyManager.NETWORK_TYPE_LTE -> "4G LTE"
        TelephonyManager.NETWORK_TYPE_HSPAP,
        TelephonyManager.NETWORK_TYPE_HSPA,
        TelephonyManager.NETWORK_TYPE_HSDPA,
        TelephonyManager.NETWORK_TYPE_HSUPA,
        TelephonyManager.NETWORK_TYPE_UMTS,
        TelephonyManager.NETWORK_TYPE_EVDO_0,
        TelephonyManager.NETWORK_TYPE_EVDO_A,
        TelephonyManager.NETWORK_TYPE_EVDO_B,
        TelephonyManager.NETWORK_TYPE_EHRPD,
        TelephonyManager.NETWORK_TYPE_TD_SCDMA -> "3G"
        TelephonyManager.NETWORK_TYPE_GPRS,
        TelephonyManager.NETWORK_TYPE_EDGE,
        TelephonyManager.NETWORK_TYPE_CDMA,
        TelephonyManager.NETWORK_TYPE_1xRTT,
        TelephonyManager.NETWORK_TYPE_IDEN,
        TelephonyManager.NETWORK_TYPE_GSM -> "2G"
        else -> "Unavailable"
    }
}
