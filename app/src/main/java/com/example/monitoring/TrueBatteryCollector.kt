package com.example.monitoring

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.Settings
import androidx.room.withTransaction
import com.example.data.db.MeasurementQuality
import com.example.data.db.MonitoringEventEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.db.TrueBatteryCheckpointEntity
import com.example.data.db.TrueBatterySourceTiers
import com.example.data.prefs.SettingsStore
import com.example.domain.BatteryStatsCheckinParser
import com.example.domain.TrueBatteryDeltaBatch
import com.example.domain.TrueBatteryMathEngine
import com.example.domain.UidObservedActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.math.abs

data class TrueBatteryCollectionState(
    val activeSourceTier: String = TrueBatterySourceTiers.UNAVAILABLE,
    val activeClassification: String = MeasurementQuality.UNAVAILABLE,
    val shizukuStatus: ShizukuStatusSnapshot = ShizukuStatusSnapshot(),
    val adbBatteryStatsGranted: Boolean = false,
    val adbDumpGranted: Boolean = false,
    val adbLocalDumpBlocked: Boolean = false,
    val lastCollectionEpochMs: Long = 0L,
    val lastErrorMessage: String? = null,
    val isBaselineWaitingNextTick: Boolean = false,
    val isEnabled: Boolean = true,
    val calibrationEpochMs: Long = 0L
)

/**
 * Independent, low-overhead True Battery Use telemetry collector.
 *
 * Collects measured per-UID hardware energy strictly via privileged `dumpsys batterystats`
 * (Shizuku UserService or unblocked ADB grants), aggregates into 1 record per app per local day,
 * and archives permanently in Room without estimation fallbacks or altering 1-second foreground tracking.
 */
class TrueBatteryCollector(
    private val context: Context,
    private val db: SupremeOnDatabase,
    private val settingsStore: SettingsStore,
    private val statsReader: NetworkAndUsageStatsReader,
    val shizukuClient: ShizukuTrueBatteryClient,
    private val telemetryBus: LiveTelemetryBus? = null
) {
    private val collectionMutex = Mutex()
    private val _collectionState = MutableStateFlow(TrueBatteryCollectionState())
    val collectionState: StateFlow<TrueBatteryCollectionState> = _collectionState.asStateFlow()

    @Volatile
    private var lastWindowEndMs: Long = 0L
    @Volatile
    private var lastChargeUah: Long? = null
    @Volatile
    private var startupSanitized: Boolean = false
    @Volatile
    private var adbLocalDumpBlocked: Boolean = false

    companion object {
        private const val DAY_CAP_MS = 86_400_000L
    }

    suspend fun resetInMemoryTrackingAfterDelete() = withContext(Dispatchers.IO) {
        collectionMutex.withLock {
            lastWindowEndMs = 0L
            lastChargeUah = null
            db.trueBatteryDao().clearAllCheckpoints()
        }
    }

    /**
     * Gives True Battery a clean fresh-start baseline from [nowMs] forward WITHOUT deleting
     * any permanently stored historical SQLite rows.
     * Clears only the delta checkpoints and records [trueBatteryCalibrationEpochMs] so toggling
     * True Battery OFF -> ON or pressing Calibrate never dumps historical drain into today.
     */
    suspend fun calibrateFreshStart(nowMs: Long = System.currentTimeMillis()) = withContext(Dispatchers.IO) {
        collectionMutex.withLock {
            val hw = runCatching { readBatteryHardwareSnapshot() }.getOrNull()
            lastWindowEndMs = nowMs
            lastChargeUah = hw?.chargeUah
            db.trueBatteryDao().clearAllCheckpoints()
            settingsStore.update { cur ->
                cur.copy(trueBatteryCalibrationEpochMs = nowMs)
            }
            val auth = refreshAuthorizationState()
            _collectionState.value = auth.copy(
                isEnabled = settingsStore.getCurrent().trueBatteryEnabled,
                calibrationEpochMs = nowMs,
                lastErrorMessage = null,
                isBaselineWaitingNextTick = true
            )
        }
    }

    suspend fun onDisabledStateChanged() = withContext(Dispatchers.IO) {
        collectionMutex.withLock {
            lastWindowEndMs = 0L
            lastChargeUah = null
            val auth = refreshAuthorizationState()
            val s = settingsStore.getCurrent()
            _collectionState.value = auth.copy(
                isEnabled = s.trueBatteryEnabled,
                calibrationEpochMs = s.trueBatteryCalibrationEpochMs,
                lastErrorMessage = null,
                isBaselineWaitingNextTick = false
            )
        }
    }

    suspend fun sanitizeCorruptedRecords(): Int = withContext(Dispatchers.IO) {
        collectionMutex.withLock {
            sanitizeCorruptedRecordsLocked()
        }
    }

    private suspend fun sanitizeCorruptedRecordsLocked(): Int {
        val trueDao = db.trueBatteryDao()
        var changedCount = 0

        db.withTransaction {
            // 1. Remove all legacy estimated / non-measured rows, zero-mAh placeholders, and keyboard rows
            changedCount += trueDao.deleteAllNonMeasuredApps()
            changedCount += trueDao.deleteAllNonMeasuredDevices()
            changedCount += trueDao.deleteZeroMahMeasuredApps()
            val keyboardPkgs = trueDao.getAllHourlyAppsSync()
                .map { it.packageName }
                .distinct()
                .filter { InputMethodFilter.isKeyboardPackage(context, it) }
            if (keyboardPkgs.isNotEmpty()) {
                changedCount += trueDao.deleteHourlyAppsByPackages(keyboardPkgs)
            }

            // 2. Clear any legacy non-Tier1 checkpoints while keeping valid Shizuku/ADB checkpoints
            val checkpoints = trueDao.getAllCheckpointsSync()
            val hasNonTier1Checkpoint = checkpoints.any {
                it.sourceTier != TrueBatterySourceTiers.SHIZUKU_CHECKIN &&
                    it.sourceTier != TrueBatterySourceTiers.ADB_BATTERY_STATS
            }
            if (hasNonTier1Checkpoint) {
                trueDao.clearAllCheckpoints()
                lastWindowEndMs = 0L
                lastChargeUah = null
            }

            // 3. Consolidate any multi-hour MEASURED rows into strict 1-row-per-app-per-day records
            val remainingApps = trueDao.getAllHourlyAppsSync()
            val groupedApps = remainingApps.groupBy { it.packageName to it.localDate }
            for ((pair, rows) in groupedApps) {
                val (pkg, dateStr) = pair
                val dayStart = com.example.domain.TimeAndFormatUtils.parseLocalDateStartMs(dateStr)
                val alreadyConsolidated = rows.size == 1 &&
                    rows.first().hourOfDay == 0 &&
                    rows.first().hourStartEpoch == dayStart
                if (!alreadyConsolidated) {
                    val cal = java.util.Calendar.getInstance().apply { timeInMillis = dayStart }
                    val merged = com.example.data.db.TrueBatteryHourlyAppEntity(
                        packageName = pkg,
                        uid = rows.last().uid,
                        hourStartEpoch = dayStart,
                        hourEndEpoch = rows.maxOf { it.hourEndEpoch },
                        localDate = dateStr,
                        year = cal.get(java.util.Calendar.YEAR),
                        month = cal.get(java.util.Calendar.MONTH) + 1,
                        dayOfMonth = cal.get(java.util.Calendar.DAY_OF_MONTH),
                        hourOfDay = 0,
                        totalMah = rows.sumOf { it.totalMah },
                        foregroundMah = rows.sumOf { it.foregroundMah },
                        backgroundMah = rows.sumOf { it.backgroundMah },
                        totalEnergyJ = rows.sumOf { it.totalEnergyJ },
                        foregroundEnergyJ = rows.sumOf { it.foregroundEnergyJ },
                        backgroundEnergyJ = rows.sumOf { it.backgroundEnergyJ },
                        foregroundMs = rows.sumOf { it.foregroundMs }.coerceAtMost(DAY_CAP_MS),
                        backgroundActiveMs = rows.sumOf { it.backgroundActiveMs }.coerceAtMost(DAY_CAP_MS),
                        cpuMah = rows.mapNotNull { it.cpuMah }.takeIf { it.isNotEmpty() }?.sum(),
                        gpuMah = rows.mapNotNull { it.gpuMah }.takeIf { it.isNotEmpty() }?.sum(),
                        networkMah = rows.mapNotNull { it.networkMah }.takeIf { it.isNotEmpty() }?.sum(),
                        wakelockMah = rows.mapNotNull { it.wakelockMah }.takeIf { it.isNotEmpty() }?.sum(),
                        otherResourceMah = rows.mapNotNull { it.otherResourceMah }.takeIf { it.isNotEmpty() }?.sum(),
                        cpuTimeMs = rows.mapNotNull { it.cpuTimeMs }.takeIf { it.isNotEmpty() }?.sum(),
                        wakelockMs = rows.mapNotNull { it.wakelockMs }.takeIf { it.isNotEmpty() }?.sum(),
                        wifiBytes = rows.mapNotNull { it.wifiBytes }.takeIf { it.isNotEmpty() }?.sum(),
                        mobileBytes = rows.mapNotNull { it.mobileBytes }.takeIf { it.isNotEmpty() }?.sum(),
                        measurementClassification = MeasurementQuality.MEASURED,
                        sourceTier = rows.firstOrNull { it.sourceTier == TrueBatterySourceTiers.SHIZUKU_CHECKIN }?.sourceTier
                            ?: rows.first().sourceTier,
                        coverageRatio = rows.map { it.coverageRatio }.average().takeIf { !it.isNaN() } ?: 1.0
                    )
                    val ids = rows.map { it.id }.filter { it > 0L }
                    if (ids.isNotEmpty()) {
                        trueDao.deleteHourlyAppsByIds(ids)
                    }
                    trueDao.upsertHourlyApp(merged)
                    changedCount += rows.size
                }
            }

            // 4. Consolidate MEASURED device rows into 1 row per localDate
            val remainingDevs = trueDao.getAllHourlyDevicesSync()
            val appTotalsByDate = trueDao.getAllHourlyAppsSync()
                .groupBy { it.localDate }
                .mapValues { (_, list) -> list.sumOf { it.totalMah } }
            val groupedDevs = remainingDevs.groupBy { it.localDate }
            for ((dateStr, rows) in groupedDevs) {
                val dayStart = com.example.domain.TimeAndFormatUtils.parseLocalDateStartMs(dateStr)
                val alreadyConsolidated = rows.size == 1 &&
                    rows.first().hourOfDay == 0 &&
                    rows.first().hourStartEpoch == dayStart
                if (!alreadyConsolidated) {
                    val cal = java.util.Calendar.getInstance().apply { timeInMillis = dayStart }
                    val wholeSum = rows.mapNotNull { it.wholeDeviceDischargeMah }.takeIf { it.isNotEmpty() }?.sum()
                    val dispSum = rows.mapNotNull { it.displayExcludedMah }.takeIf { it.isNotEmpty() }?.sum()
                    val sysSum = rows.mapNotNull { it.systemServicesMah }.takeIf { it.isNotEmpty() }?.sum()
                    val appSum = appTotalsByDate[dateStr] ?: rows.sumOf { it.appAttributableMah }
                    val unattrSum = wholeSum?.let {
                        (it - appSum - (dispSum ?: 0.0) - (sysSum ?: 0.0)).coerceAtLeast(0.0)
                    }
                    val mergedDev = com.example.data.db.TrueBatteryHourlyDeviceEntity(
                        hourStartEpoch = dayStart,
                        hourEndEpoch = rows.maxOf { it.hourEndEpoch },
                        localDate = dateStr,
                        year = cal.get(java.util.Calendar.YEAR),
                        month = cal.get(java.util.Calendar.MONTH) + 1,
                        dayOfMonth = cal.get(java.util.Calendar.DAY_OF_MONTH),
                        hourOfDay = 0,
                        wholeDeviceDischargeMah = wholeSum,
                        displayExcludedMah = dispSum,
                        systemServicesMah = sysSum,
                        appAttributableMah = appSum,
                        unattributableMah = unattrSum,
                        avgVoltageMv = rows.mapNotNull { it.avgVoltageMv }.average().takeIf { !it.isNaN() }?.toInt(),
                        measurementClassification = MeasurementQuality.MEASURED,
                        coverageRatio = rows.map { it.coverageRatio }.average().takeIf { !it.isNaN() } ?: 1.0
                    )
                    val hours = rows.map { it.hourStartEpoch }
                    if (hours.isNotEmpty()) {
                        trueDao.deleteHourlyDeviceByHours(hours)
                    }
                    trueDao.upsertHourlyDevice(mergedDev)
                    changedCount += rows.size
                }
            }
        }

        startupSanitized = true
        if (changedCount > 0) {
            runCatching {
                db.monitoringEventDao().insert(
                    MonitoringEventEntity(
                        timestamp = System.currentTimeMillis(),
                        category = "TRUE_BATTERY",
                        status = "MIGRATED",
                        message = "Consolidated $changedCount True Battery records to measured-only daily storage."
                    )
                )
            }
        }
        return changedCount
    }

    fun refreshAuthorizationState(): TrueBatteryCollectionState {
        val shizukuSnap = shizukuClient.refreshStatus()
        val adbBat = PermissionChecker.hasBatteryStatsPermission(context)
        val adbDump = PermissionChecker.hasDumpPermission(context)
        val tier = when {
            shizukuSnap.connectionState == ShizukuConnectionState.CONNECTED ||
                shizukuSnap.connectionState == ShizukuConnectionState.READY ->
                TrueBatterySourceTiers.SHIZUKU_CHECKIN
            adbBat && adbDump && !adbLocalDumpBlocked -> TrueBatterySourceTiers.ADB_BATTERY_STATS
            else -> TrueBatterySourceTiers.UNAVAILABLE
        }
        val cls = when (tier) {
            TrueBatterySourceTiers.SHIZUKU_CHECKIN, TrueBatterySourceTiers.ADB_BATTERY_STATS -> MeasurementQuality.MEASURED
            else -> MeasurementQuality.UNAVAILABLE
        }
        val next = _collectionState.value.copy(
            activeSourceTier = tier,
            activeClassification = cls,
            shizukuStatus = shizukuSnap,
            adbBatteryStatsGranted = adbBat,
            adbDumpGranted = adbDump,
            adbLocalDumpBlocked = adbLocalDumpBlocked
        )
        _collectionState.value = next
        return next
    }

    suspend fun collectDeltaTick(nowMs: Long = System.currentTimeMillis()): Boolean = withContext(Dispatchers.IO) {
        collectionMutex.withLock {
            runCatching {
                val currentSettings = settingsStore.getCurrent()
                if (!currentSettings.trueBatteryEnabled) {
                    val auth = refreshAuthorizationState()
                    _collectionState.value = auth.copy(
                        isEnabled = false,
                        calibrationEpochMs = currentSettings.trueBatteryCalibrationEpochMs,
                        lastErrorMessage = null,
                        isBaselineWaitingNextTick = false
                    )
                    return@runCatching false
                }
                if (!startupSanitized) {
                    sanitizeCorruptedRecordsLocked()
                }
                val installEpochMs = settingsStore.ensureInstallTimestamp()
                val calibrationEpochMs = currentSettings.trueBatteryCalibrationEpochMs
                val calibrationDateStr = if (calibrationEpochMs > 0L) {
                    com.example.domain.TimeAndFormatUtils.formatLocalDate(calibrationEpochMs)
                } else ""
                val effectiveFloorMs = maxOf(installEpochMs, calibrationEpochMs)
                val trueDao = db.trueBatteryDao()
                val usageDao = db.usageDao()

                val auth = refreshAuthorizationState()

                val existingCheckpoints = trueDao.getAllCheckpointsSync().associateBy { it.uid }
                val isFreshBaseline = existingCheckpoints.isEmpty() ||
                    existingCheckpoints[-1]?.let { cp ->
                        cp.sourceTier != TrueBatterySourceTiers.SHIZUKU_CHECKIN &&
                            cp.sourceTier != TrueBatterySourceTiers.ADB_BATTERY_STATS
                    } != false
                val latestCheckpointMs = existingCheckpoints.values.maxOfOrNull { it.capturedAtEpochMs } ?: 0L

                val windowStart: Long
                if (isFreshBaseline) {
                    windowStart = nowMs
                    lastWindowEndMs = nowMs
                } else {
                    if (lastWindowEndMs <= 0L) {
                        lastWindowEndMs = maxOf(latestCheckpointMs, effectiveFloorMs).takeIf { it > 0L } ?: nowMs
                    }
                    val rawStart = maxOf(lastWindowEndMs, effectiveFloorMs)
                    windowStart = rawStart.coerceAtLeast(nowMs - 2 * 3_600_000L)
                    if (nowMs <= windowStart + 2_000L) {
                        refreshAuthorizationState()
                        return@runCatching false
                    }
                }

                val bootCount = readBootCount()
                val hw = readBatteryHardwareSnapshot()
                val wholeDischargeDeltaMah: Double? = if (!isFreshBaseline && !hw.isCharging && nowMs > windowStart) {
                    if (hw.chargeUah != null && lastChargeUah != null) {
                        // Only accept positive discharge deltas; do not invent drain on voltage/temp rebound
                        if (lastChargeUah!! > hw.chargeUah) {
                            (lastChargeUah!! - hw.chargeUah).toDouble() / 1000.0
                        } else null
                    } else {
                        hw.avgCurrentMa?.let { ma ->
                            val dtHours = (nowMs - windowStart).toDouble() / 3_600_000.0
                            (abs(ma) * dtHours).takeIf { it > 0.01 }
                        }
                    }
                } else null
                lastChargeUah = hw.chargeUah

                // Collect observed FG + BG activity durations inside [windowStart, nowMs] + today's cumulative NetworkStats
                val observedMap = readObservedActivityMap(windowStart, nowMs, effectiveFloorMs)

                // Try Tier 1 ONLY (Shizuku or unblocked ADB-granted dumpsys batterystats)
                var tier1Dump: String? = null
                var tier1Source: String? = null
                var tier1FailureReason: String? = null

                if (auth.shizukuStatus.connectionState == ShizukuConnectionState.READY ||
                    auth.shizukuStatus.connectionState == ShizukuConnectionState.CONNECTED
                ) {
                    shizukuClient.fetchBatteryStatsDump()
                        .onSuccess {
                            tier1Dump = it
                            tier1Source = TrueBatterySourceTiers.SHIZUKU_CHECKIN
                        }
                        .onFailure { err ->
                            tier1FailureReason = err.message
                        }
                }

                if (tier1Dump == null && auth.adbBatteryStatsGranted && auth.adbDumpGranted) {
                    val localDump = readLocalBatteryStatsDump()
                    if (localDump != null) {
                        tier1Dump = localDump
                        tier1Source = TrueBatterySourceTiers.ADB_BATTERY_STATS
                        adbLocalDumpBlocked = false
                    } else {
                        adbLocalDumpBlocked = true
                        tier1FailureReason = tier1FailureReason ?: "Local ADB dumpsys blocked by SELinux/OEM — use Shizuku"
                    }
                }

                var resolvedBatch: TrueBatteryDeltaBatch? = null
                if (tier1Dump != null && tier1Source != null) {
                    val parsed = BatteryStatsCheckinParser.parse(tier1Dump!!)
                    val hasAnyPowerData = parsed.uidStats.values.any { it.totalAppMah > 0.0 } ||
                        parsed.displayExcludedMah != null ||
                        parsed.wholeDeviceComputedMah != null
                    if (hasAnyPowerData) {
                        if (tier1Source == TrueBatterySourceTiers.ADB_BATTERY_STATS) {
                            adbLocalDumpBlocked = false
                        }
                        val uidToPkg = mutableMapOf<Int, String>()
                        for (uid in parsed.uidStats.keys) {
                            val pkg = observedMap[uid]?.packageName
                                ?: statsReader.getPackageNamesForUid(uid).firstOrNull()
                            if (!pkg.isNullOrBlank()) {
                                uidToPkg[uid] = pkg
                            }
                        }
                        val imeFocusWeights = telemetryBus?.consumeImeFocusWeights() ?: emptyMap()
                        resolvedBatch = TrueBatteryMathEngine.computeTier1Delta(
                            parsed = parsed,
                            uidToPackage = uidToPkg,
                            activityByUid = observedMap,
                            previousCheckpoints = existingCheckpoints,
                            windowStartMs = windowStart,
                            windowEndMs = nowMs,
                            bootCount = bootCount,
                            voltageMv = hw.voltageMv,
                            wholeDeviceDeltaMah = wholeDischargeDeltaMah,
                            sourceTier = tier1Source!!,
                            isKeyboardPackage = { pkg -> InputMethodFilter.isKeyboardPackage(context, pkg) },
                            keyboardFocusWeightsByPkg = imeFocusWeights
                        )
                    } else {
                        if (tier1Source == TrueBatterySourceTiers.ADB_BATTERY_STATS) {
                            adbLocalDumpBlocked = true
                            tier1FailureReason = "Local ADB dumpsys blocked by SELinux/OEM — use Shizuku"
                        } else {
                            tier1FailureReason = "dumpsys batterystats returned no UID power stats yet."
                        }
                    }
                }

                val batch: TrueBatteryDeltaBatch = resolvedBatch ?: run {
                    val updatedAuth = refreshAuthorizationState()
                    val msg = tier1FailureReason ?: when (updatedAuth.shizukuStatus.connectionState) {
                        ShizukuConnectionState.PERMISSION_REQUIRED ->
                            "Grant Shizuku permission to read measured hardware battery stats."
                        ShizukuConnectionState.NOT_RUNNING ->
                            "Start Shizuku (or grant unblocked ADB permissions) to enable True Battery."
                        ShizukuConnectionState.NOT_INSTALLED ->
                            "Install & run Shizuku to unlock measured True Battery stats."
                        else -> "Privileged Shizuku or ADB batterystats permission required."
                    }
                    _collectionState.value = updatedAuth.copy(
                        lastErrorMessage = msg,
                        isBaselineWaitingNextTick = false
                    )
                    return@runCatching false
                }

                db.withTransaction {
                    val touchedPkgs = mutableSetOf<String>()
                    val coreDayFgCache = mutableMapOf<String, Map<String, Long>>()
                    for (slice in batch.appSlices) {
                        if (touchedPkgs.add(slice.packageName)) {
                            usageDao.upsertAppIdentity(statsReader.resolveAppIdentity(slice.packageName, nowMs))
                        }
                        val skipWholeDaySync = calibrationDateStr.isNotEmpty() && slice.localDate == calibrationDateStr
                        val coreDayFg = if (skipWholeDaySync) {
                            null
                        } else {
                            val dayFgMap = coreDayFgCache.getOrPut(slice.localDate) {
                                usageDao.getHourlyAppAggregatesForDate(slice.localDate)
                                    .groupBy { it.packageName }
                                    .mapValues { (_, list) -> list.sumOf { it.totalForegroundMs } }
                            }
                            dayFgMap[slice.packageName]
                        }
                        val existing = trueDao.getHourlyApp(slice.packageName, slice.hourStartEpoch)
                        var merged = TrueBatteryMathEngine.mergeIntoHourlyAppEntity(existing, slice)
                        val syncedFg = if (coreDayFg != null) {
                            maxOf(merged.foregroundMs, coreDayFg).coerceAtMost(DAY_CAP_MS)
                        } else {
                            merged.foregroundMs.coerceAtMost(DAY_CAP_MS)
                        }
                        if (syncedFg != merged.foregroundMs || merged.backgroundActiveMs > DAY_CAP_MS) {
                            merged = merged.copy(
                                foregroundMs = syncedFg,
                                backgroundActiveMs = merged.backgroundActiveMs.coerceAtMost(DAY_CAP_MS)
                            )
                        }
                        trueDao.upsertHourlyApp(merged)
                    }
                    for (devSlice in batch.deviceSlices) {
                        val existing = trueDao.getHourlyDevice(devSlice.hourStartEpoch)
                        var mergedDev = TrueBatteryMathEngine.mergeIntoHourlyDeviceEntity(existing, devSlice)
                        val skipWholeDaySync = calibrationDateStr.isNotEmpty() && devSlice.localDate == calibrationDateStr
                        if (!skipWholeDaySync) {
                            val coreDayDev = usageDao.getDailyAggregatesInRangeSync(devSlice.localDate, devSlice.localDate).firstOrNull()
                            val coreWhole = coreDayDev?.wholeDeviceDischargeMah
                            if (coreWhole != null && coreWhole > (mergedDev.wholeDeviceDischargeMah ?: 0.0)) {
                                val newUnattr = (coreWhole - mergedDev.appAttributableMah -
                                    (mergedDev.displayExcludedMah ?: 0.0) -
                                    (mergedDev.systemServicesMah ?: 0.0)).coerceAtLeast(0.0)
                                mergedDev = mergedDev.copy(
                                    wholeDeviceDischargeMah = coreWhole,
                                    unattributableMah = newUnattr
                                )
                            }
                        }
                        trueDao.upsertHourlyDevice(mergedDev)
                    }
                    if (batch.nextCheckpoints.isNotEmpty()) {
                        trueDao.upsertCheckpoints(batch.nextCheckpoints)
                    }
                }

                lastWindowEndMs = nowMs
                val updatedAuth = refreshAuthorizationState()
                _collectionState.value = updatedAuth.copy(
                    activeSourceTier = batch.sourceTier,
                    activeClassification = batch.classification,
                    lastCollectionEpochMs = nowMs,
                    lastErrorMessage = null,
                    isBaselineWaitingNextTick = batch.isFirstBaseline,
                    isEnabled = true,
                    calibrationEpochMs = calibrationEpochMs
                )
                true
            }.onFailure { err ->
                db.monitoringEventDao().insert(
                    MonitoringEventEntity(
                        timestamp = nowMs,
                        category = "TRUE_BATTERY",
                        status = "WARNING",
                        message = "True Battery collection issue: ${err.message ?: "unknown error"}"
                    )
                )
            }.getOrDefault(false)
        }
    }

    private suspend fun readUsageEventsActivityForSlice(
        startMs: Long,
        endMs: Long,
        installEpochMs: Long
    ): Map<Int, UidObservedActivity> {
        val result = linkedMapOf<Int, MutableList<Long>>() // [fgMs, bgMs]
        val pkgByUid = mutableMapOf<Int, String>()
        if (PermissionChecker.hasUsageAccess(context) && endMs > startMs) {
            try {
                val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
                val events = usm.queryEvents(maxOf(startMs, installEpochMs), endMs)
                val ev = UsageEvents.Event()
                val resumedStack = mutableListOf<String>()
                var activeFgStart = 0L
                val activeFgsStartByPkg = mutableMapOf<String, Long>()
                val fgMsByPkg = mutableMapOf<String, Long>()
                val bgMsByPkg = mutableMapOf<String, Long>()

                fun creditCurrentTop(untilTs: Long) {
                    val topPkg = resumedStack.lastOrNull() ?: return
                    if (untilTs > activeFgStart) {
                        fgMsByPkg[topPkg] = (fgMsByPkg[topPkg] ?: 0L) + (untilTs - activeFgStart)
                    }
                    activeFgStart = untilTs
                }

                while (events.hasNextEvent()) {
                    events.getNextEvent(ev)
                    val ts = ev.timeStamp.coerceIn(startMs, endMs)
                    val pkg = ev.packageName ?: continue
                    if (InputMethodFilter.isKeyboardPackage(context, pkg) ||
                        InputMethodFilter.isIgnoredSystemUiPackage(pkg) ||
                        InputMethodFilter.isTransientOverlayClassName(ev.className)
                    ) continue

                    @Suppress("DEPRECATION")
                    when (ev.eventType) {
                        UsageEvents.Event.ACTIVITY_RESUMED,
                        UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                            creditCurrentTop(ts)
                            resumedStack.removeAll { it == pkg }
                            resumedStack.add(pkg)
                            activeFgStart = ts
                        }
                        UsageEvents.Event.ACTIVITY_PAUSED,
                        UsageEvents.Event.ACTIVITY_STOPPED,
                        UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                            if (pkg in resumedStack) {
                                creditCurrentTop(ts)
                                resumedStack.removeAll { it == pkg }
                                activeFgStart = ts
                            }
                        }
                        UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                            creditCurrentTop(ts)
                            resumedStack.clear()
                            activeFgStart = 0L
                        }
                        UsageEvents.Event.FOREGROUND_SERVICE_START -> activeFgsStartByPkg.putIfAbsent(pkg, ts)
                        UsageEvents.Event.FOREGROUND_SERVICE_STOP -> {
                            val s = activeFgsStartByPkg.remove(pkg)
                            if (s != null && ts > s) {
                                bgMsByPkg[pkg] = (bgMsByPkg[pkg] ?: 0L) + (ts - s)
                            }
                        }
                    }
                }
                creditCurrentTop(endMs)
                for ((pkg, s) in activeFgsStartByPkg) {
                    if (endMs > s) {
                        bgMsByPkg[pkg] = (bgMsByPkg[pkg] ?: 0L) + (endMs - s)
                    }
                }
                for (pkg in (fgMsByPkg.keys + bgMsByPkg.keys)) {
                    val identity = statsReader.resolveAppIdentity(pkg, endMs)
                    val uid = identity.uid
                    if (uid < 10_000) continue
                    pkgByUid.putIfAbsent(uid, pkg)
                    val arr = result.getOrPut(uid) { mutableListOf(0L, 0L) }
                    arr[0] += fgMsByPkg[pkg] ?: 0L
                    arr[1] += bgMsByPkg[pkg] ?: 0L
                }
            } catch (_: Exception) {
            }
        }
        return result.mapValues { (uid, arr) ->
            UidObservedActivity(
                uid = uid,
                packageName = pkgByUid[uid] ?: "uid.$uid",
                fgMs = arr[0],
                bgServiceMs = arr[1],
                wifiBytesTotal = 0L,
                mobileBytesTotal = 0L
            )
        }
    }

    private suspend fun readObservedActivityMap(
        startMs: Long,
        endMs: Long,
        installEpochMs: Long
    ): Map<Int, UidObservedActivity> {
        val result = linkedMapOf<Int, MutableList<Long>>() // [fgMs, bgMs, wifiBytes, mobBytes]
        val pkgByUid = mutableMapOf<Int, String>()

        // 1. Authoritative focus timeline from raw_foreground_sessions + open live focus session
        val focusFgMsByPkg = mutableMapOf<String, Long>()
        val effStart = maxOf(startMs, installEpochMs)
        if (endMs > effStart) {
            val committedSessions = runCatching {
                db.usageDao().getForegroundSessionsOverlappingWindow(effStart, endMs)
            }.getOrDefault(emptyList())
            for (sess in committedSessions) {
                if (InputMethodFilter.isKeyboardPackage(context, sess.packageName) ||
                    InputMethodFilter.isIgnoredSystemUiPackage(sess.packageName)
                ) continue
                val s = maxOf(sess.startTime, effStart)
                val e = minOf(sess.endTime, endMs)
                if (e > s) {
                    focusFgMsByPkg[sess.packageName] = (focusFgMsByPkg[sess.packageName] ?: 0L) + (e - s)
                }
            }
            val liveFg = telemetryBus?.foreground?.value
            val livePkg = liveFg?.packageName
            if (liveFg != null &&
                liveFg.isScreenOn &&
                !livePkg.isNullOrBlank() &&
                liveFg.sessionStartEpochMs > 0L &&
                !InputMethodFilter.isKeyboardPackage(context, livePkg) &&
                !InputMethodFilter.isIgnoredSystemUiPackage(livePkg)
            ) {
                val s = maxOf(liveFg.sessionStartEpochMs, effStart)
                if (endMs > s) {
                    focusFgMsByPkg[livePkg] = (focusFgMsByPkg[livePkg] ?: 0L) + (endMs - s)
                }
            }
        }
        val hasFocusTimeline = focusFgMsByPkg.isNotEmpty()
        for ((pkg, fgMs) in focusFgMsByPkg) {
            val uid = statsReader.resolveAppIdentity(pkg, endMs).uid
            if (uid < 10_000) continue
            pkgByUid.putIfAbsent(uid, pkg)
            val arr = result.getOrPut(uid) { mutableListOf(0L, 0L, 0L, 0L) }
            arr[0] += fgMs
        }

        // 2. Supplement background foreground-service activity (and FG fallback only if focus timeline had no data)
        val sliceAct = readUsageEventsActivityForSlice(startMs, endMs, installEpochMs)
        for ((uid, act) in sliceAct) {
            pkgByUid.putIfAbsent(uid, act.packageName)
            val arr = result.getOrPut(uid) { mutableListOf(0L, 0L, 0L, 0L) }
            if (!hasFocusTimeline) {
                arr[0] = act.fgMs
            }
            arr[1] = act.bgServiceMs
        }

        // Read today's cumulative NetworkStats per UID so delta checkpoints accurately detect transfer bursts
        val dayStart = maxOf(com.example.domain.TimeAndFormatUtils.startOfLocalDay(endMs), installEpochMs)
        val netTotals = statsReader.readNetworkTotalsInWindow(dayStart, endMs, installEpochMs)
        if (netTotals.statsAvailable) {
            for ((uid, net) in netTotals.perUid) {
                if (uid < 10_000) continue
                val pkg = pkgByUid[uid] ?: statsReader.getPackageNamesForUid(uid).firstOrNull() ?: continue
                pkgByUid.putIfAbsent(uid, pkg)
                val arr = result.getOrPut(uid) { mutableListOf(0L, 0L, 0L, 0L) }
                arr[2] = net.totalWifiBytes
                arr[3] = net.totalMobileBytes
            }
        }

        return result.mapValues { (uid, arr) ->
            UidObservedActivity(
                uid = uid,
                packageName = pkgByUid[uid] ?: "uid.$uid",
                fgMs = arr[0],
                bgServiceMs = arr[1],
                wifiBytesTotal = arr[2],
                mobileBytesTotal = arr[3]
            )
        }
    }

    private fun readLocalBatteryStatsDump(): String? {
        val sb = StringBuilder(32_768)
        appendLocalDumpCmd(
            cmd = arrayOf("dumpsys", "batterystats", "--checkin"),
            skipHistoryEvents = true,
            onlyEstimatedPowerSection = false,
            target = sb,
            maxChars = 480_000
        )
        sb.appendLine("---HUMAN_POWER_SECTION---")
        val beforeHuman = sb.length
        appendLocalDumpCmd(
            cmd = arrayOf("dumpsys", "batterystats", "--charged"),
            skipHistoryEvents = false,
            onlyEstimatedPowerSection = true,
            target = sb,
            maxChars = 720_000
        )
        if (sb.length - beforeHuman < 32) {
            appendLocalDumpCmd(
                cmd = arrayOf("dumpsys", "batterystats"),
                skipHistoryEvents = false,
                onlyEstimatedPowerSection = true,
                target = sb,
                maxChars = 720_000
            )
        }
        val text = sb.toString()
        return if (text.contains("9,") || sb.length - beforeHuman >= 32) text else null
    }

    private fun appendLocalDumpCmd(
        cmd: Array<String>,
        skipHistoryEvents: Boolean,
        onlyEstimatedPowerSection: Boolean,
        target: StringBuilder,
        maxChars: Int
    ) {
        var process: Process? = null
        try {
            process = ProcessBuilder(*cmd)
                .redirectErrorStream(true)
                .start()
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var inPowerSection = !onlyEstimatedPowerSection
                var sawPowerData = false
                var consecutiveBlanks = 0
                var line = reader.readLine()
                while (line != null && target.length < maxChars) {
                    if (skipHistoryEvents && line.startsWith("9,h,")) {
                        line = reader.readLine()
                        continue
                    }
                    if (onlyEstimatedPowerSection) {
                        val trimmed = line.trim()
                        if (!inPowerSection) {
                            if (trimmed.contains("Estimated power use", ignoreCase = true) ||
                                trimmed.contains("Power use (", ignoreCase = true)
                            ) {
                                inPowerSection = true
                            } else {
                                line = reader.readLine()
                                continue
                            }
                        } else {
                            if (trimmed.isEmpty()) {
                                consecutiveBlanks++
                                if (sawPowerData && consecutiveBlanks >= 2) break
                                line = reader.readLine()
                                continue
                            }
                            consecutiveBlanks = 0
                            val lower = trimmed.lowercase()
                            val isNextMajorSection = !lower.startsWith("all applications") &&
                                !lower.startsWith("all power") &&
                                (lower.startsWith("all ") ||
                                    lower.startsWith("per-pid") ||
                                    lower.startsWith("discharge step") ||
                                    lower.startsWith("daily stats") ||
                                    lower.startsWith("statistics since"))
                            if (isNextMajorSection && sawPowerData) break
                            if (lower.startsWith("uid ") || lower.startsWith("computed drain") || lower.startsWith("screen:") || lower.startsWith("global")) {
                                sawPowerData = true
                            }
                        }
                    }
                    target.append(line).append('\n')
                    line = reader.readLine()
                }
            }
            process.waitFor()
        } catch (_: Exception) {
        } finally {
            runCatching { process?.destroy() }
        }
    }

    private fun readBootCount(): Long {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 1).toLong()
        }.getOrDefault(1L)
    }

    private data class HardwareBatterySnapshot(
        val voltageMv: Int?,
        val chargeUah: Long?,
        val isCharging: Boolean,
        val avgCurrentMa: Double?
    )

    private fun readBatteryHardwareSnapshot(): HardwareBatterySnapshot {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val voltageRaw = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
        val voltageMv = when {
            voltageRaw == null -> null
            voltageRaw < 100 -> voltageRaw * 1000
            else -> voltageRaw
        }
        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = plugged != 0 || status == BatteryManager.BATTERY_STATUS_CHARGING
        val chargeUah = bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
            ?.takeIf { it != Long.MIN_VALUE && abs(it) > 1_000L }
            ?.let { if (it < 0) -it else it }
        val rawCurrentAvg = bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
            ?.takeIf { it != Long.MIN_VALUE && it != 0L }
            ?: bm?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
                ?.takeIf { it != Long.MIN_VALUE && it != 0L }
        val avgCurrentMa = rawCurrentAvg?.let { raw ->
            val uA = if (abs(raw) < 12_000L) raw * 1000.0 else raw.toDouble()
            uA / 1000.0
        }
        return HardwareBatterySnapshot(voltageMv, chargeUah, isCharging, avgCurrentMa)
    }
}
