package com.example.domain

import androidx.room.withTransaction
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.EstimationStateEntity
import com.example.data.db.EstimationStatuses
import com.example.data.db.OperationReportEntity
import com.example.data.db.OperationReportStatuses
import com.example.data.db.OperationReportTypes
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class EstimationRunOutcome(
    val status: String,
    val rowsWritten: Int,
    val appsProfiled: Int,
    val changedAppsCount: Int,
    val deviceProfileChanged: Boolean,
    val durationMs: Long,
    val trigger: String,
    val message: String
)

/**
 * Coordinates automatic debounced recalculation of derived estimation tables.
 *
 * Guarantees:
 * - Debounced (~3 min, conflated) on background requests; immediate on manual trigger.
 * - Never runs concurrently with aggregation, cleanup, backup, or restore (uses DatabaseMaintenanceCoordinator).
 * - Never reads estimated or recovered tables when building baselines.
 * - Writes each day atomically inside a single transaction (REPLACE).
 * - Respects a soft time budget per run and retries later if exceeded or lock is busy.
 */
class EstimationCoordinator(
    private val db: SupremeOnDatabase,
    private val settingsStore: SettingsStore,
    private val estimationRepository: EstimationRepository,
    private val config: EstimationConfig = EstimationConfig(),
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val timeBudgetMs: Long = DEFAULT_TIME_BUDGET_MS,
    private val osNetworkProvider: (suspend (packageName: String, hourStartMs: Long, hourEndMs: Long) -> OsNetworkHourBytes?)? = null,
    private val osNetworkHistoryProvider: (suspend (startMs: Long, endMs: Long, targetHours: Set<Long>) -> Map<Long, OsNetworkHourSnapshot>)? = null,
    private val packageCategoryProvider: ((String) -> String?)? = null
) {
    companion object {
        const val DEFAULT_DEBOUNCE_MS = 3L * 60L * 1000L // 3 minutes
        const val DEFAULT_TIME_BUDGET_MS = 12_000L
        const val WEEKLY_FULL_RECOMPUTE_MS = 7L * 24L * 60L * 60L * 1000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val maintenance = DatabaseMaintenanceCoordinator.forDatabase(db)
    private val runMutex = Mutex()
    private val pendingLock = Any()

    private var debounceJob: Job? = null
    private var pendingReason: String? = null
    private var pendingForceFull: Boolean = false
    @Volatile
    private var lastInputFingerprint: String? = null

    val estimationStatusFlow: Flow<EstimationStatus?> = estimationRepository.estimationStatusFlow

    fun requestRecalculation(reason: String, forceFull: Boolean = false) {
        synchronized(pendingLock) {
            pendingReason = reason
            if (forceFull) pendingForceFull = true
            debounceJob?.cancel()
            debounceJob = scope.launch {
                if (debounceMs > 0L) delay(debounceMs)
                val (r, full) = synchronized(pendingLock) {
                    val rr = pendingReason ?: reason
                    val ff = pendingForceFull
                    pendingReason = null
                    pendingForceFull = false
                    rr to ff
                }
                runRecalculation(reason = r, forceFull = full)
            }
        }
    }

    suspend fun recalculateNow(reason: String, forceFull: Boolean = true): EstimationRunOutcome =
        withContext(Dispatchers.IO) {
            synchronized(pendingLock) {
                debounceJob?.cancel()
                debounceJob = null
                pendingReason = null
                pendingForceFull = false
            }
            runRecalculation(reason = reason, forceFull = forceFull)
        }

    suspend fun checkStartupVersionAndWeeklySafety(): EstimationRunOutcome? = withContext(Dispatchers.IO) {
        val state = db.estimationDao().getEstimationStateSync()
        val now = System.currentTimeMillis()
        val versionMismatch = state == null || state.modelVersion != EstimationEngine.MODEL_VERSION
        val weeklyDue = state != null && state.lastRunAtMs > 0L && (now - state.lastRunAtMs) >= WEEKLY_FULL_RECOMPUTE_MS
        if (versionMismatch) {
            runRecalculation(reason = "startup_model_version", forceFull = true)
        } else if (weeklyDue) {
            requestRecalculation(reason = "weekly_safety_recompute", forceFull = true)
            null
        } else {
            null
        }
    }

    /**
     * Core execution method (also directly callable from unit tests without debounce delays).
     */
    suspend fun runRecalculation(
        reason: String,
        forceFull: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): EstimationRunOutcome = withContext(Dispatchers.IO) {
        if (!runMutex.tryLock()) {
            return@withContext EstimationRunOutcome(
                status = EstimationStatuses.RUNNING,
                rowsWritten = 0,
                appsProfiled = 0,
                changedAppsCount = 0,
                deviceProfileChanged = false,
                durationMs = 0L,
                trigger = reason,
                message = "Estimation already running; skipped duplicate request."
            )
        }

        val startWall = System.currentTimeMillis()
        try {
            if (maintenance.isMaintenancePaused.value) {
                // Retry softly after current maintenance finishes
                requestRecalculation(reason = "${reason}_retry", forceFull = forceFull)
                return@withContext EstimationRunOutcome(
                    status = EstimationStatuses.IDLE,
                    rowsWritten = 0,
                    appsProfiled = 0,
                    changedAppsCount = 0,
                    deviceProfileChanged = false,
                    durationMs = 0L,
                    trigger = reason,
                    message = "Deferred because database maintenance is active."
                )
            }

            maintenance.runExclusiveMaintenance("estimation_$reason") {
                val estDao = db.estimationDao()
                val usageDao = db.usageDao()
                val tbDao = db.trueBatteryDao()
                val recDao = db.recoveredScreenDao()

                val prevState = estDao.getEstimationStateSync()
                val effectiveForceFull = forceFull ||
                    prevState == null ||
                    prevState.modelVersion != EstimationEngine.MODEL_VERSION

                estDao.upsertEstimationState(
                    EstimationStateEntity(
                        id = 1,
                        modelVersion = EstimationEngine.MODEL_VERSION,
                        lastRunAtMs = prevState?.lastRunAtMs ?: 0L,
                        lastTrigger = reason,
                        status = EstimationStatuses.RUNNING,
                        rowsWritten = prevState?.rowsWritten ?: 0,
                        appsProfiled = prevState?.appsProfiled ?: 0,
                        dirtyReason = reason,
                        lastError = null
                    )
                )

                // Read strictly MEASURED baseline tables only (Prompt 3A / Rule 3)
                val measuredApps = usageDao.getAllHourlyAppAggregatesSync()
                val measuredDevs = usageDao.getAllHourlyDeviceAggregatesSync()
                val measuredTbApps = tbDao.getAllHourlyAppsSync()
                val measuredTbDevs = tbDao.getAllHourlyDevicesSync()
                val identities = usageDao.getAllAppIdentitiesSync()
                val settings = settingsStore.getCurrent()

                val healthRecords = db.batteryDao().getAllBatteryHealthRecordsSync()
                    .filter { !it.isOutlier && it.estimatedCapacityMah > 500.0 }
                val capacityUsed = if (healthRecords.isNotEmpty()) {
                    healthRecords.sortedByDescending { it.timestamp }.take(10).map { it.estimatedCapacityMah }.average()
                } else {
                    settings.designCapacityMah
                }

                val pkgCategories = mutableMapOf<String, String>()
                val pkgUids = mutableMapOf<String, Int>()
                for (id in identities) {
                    pkgUids[id.packageName] = id.uid
                    packageCategoryProvider?.invoke(id.packageName)?.let { cat ->
                        pkgCategories[id.packageName] = cat
                    }
                }

                val profileSet = EstimationEngine.computeProfiles(
                    input = EstimationBaselineInput(
                        measuredHourlyApps = measuredApps,
                        measuredHourlyDevices = measuredDevs,
                        measuredTrueBatteryApps = measuredTbApps,
                        measuredTrueBatteryDevices = measuredTbDevs,
                        capacityMahUsed = capacityUsed,
                        nowMs = nowMs,
                        packageCategories = pkgCategories,
                        packageUids = pkgUids
                    ),
                    config = config
                )

                val sealedUntilMs = settings.sealedUntilEpochMs
                val sealedDateBoundary = if (sealedUntilMs > 0L) {
                    TimeAndFormatUtils.formatLocalDate(sealedUntilMs)
                } else null

                if (profileSet.status == EstimationStatuses.INSUFFICIENT_BASELINE || profileSet.deviceProfile == null) {
                    val dur = (System.currentTimeMillis() - startWall).coerceAtLeast(0L)
                    if (sealedDateBoundary == null) {
                        estDao.deleteAllEstimatedData()
                    } else {
                        estDao.deleteEstimatedDataInRange(sealedDateBoundary, "9999-12-31")
                    }
                    // Keep recovered screen/network facts, but remove stale battery estimates that
                    // were calculated from a measured baseline which is no longer available.
                    val recoveredAppRows = recDao.getAllRecoveredHourlyAppsSync()
                        .filter { it.hourStartEpoch >= sealedUntilMs }
                        .map { row ->
                            row.copy(
                                onBatteryForegroundMs = null,
                                chargingForegroundMs = null,
                                launchCount = null,
                                attributedMah = null,
                                attributedEnergyJ = null,
                                estimateConfidence = null,
                                estimateSourceTier = null,
                                estimateModelVersion = null,
                                estimatedAtMs = null
                            )
                        }
                    val recoveredDeviceRows = recDao.getAllRecoveredHourlyDeviceSync()
                        .filter { it.hourStartEpoch >= sealedUntilMs }
                        .map { row ->
                            row.copy(
                                wholeDeviceDischargeMah = null,
                                screenOnDischargeMah = null,
                                screenOffDischargeMah = null,
                                appAttributedMah = null,
                                unallocatedMah = null,
                                reconciliationAdjustmentMah = null,
                                totalEnergyJ = null,
                                screenOffEnergyJ = null,
                                estimateConfidence = null,
                                estimateModelVersion = null,
                                estimatedAtMs = null
                            )
                        }
                    if (recoveredAppRows.isNotEmpty()) recDao.upsertRecoveredHourlyApps(recoveredAppRows)
                    if (recoveredDeviceRows.isNotEmpty()) recDao.upsertRecoveredHourlyDevices(recoveredDeviceRows)
                    estDao.upsertEstimationState(
                        EstimationStateEntity(
                            id = 1,
                            modelVersion = EstimationEngine.MODEL_VERSION,
                            lastRunAtMs = nowMs,
                            lastTrigger = reason,
                            status = EstimationStatuses.INSUFFICIENT_BASELINE,
                            rowsWritten = 0,
                            appsProfiled = 0,
                            dirtyReason = null,
                            lastError = null
                        )
                    )
                    writeEstimationReport(
                        status = OperationReportStatuses.WARNING,
                        durationMs = dur,
                        trigger = reason,
                        appsProfiled = 0,
                        rowsWritten = 0,
                        changedApps = 0,
                        note = "Insufficient measured baseline (${profileSet.baselineDistinctDays} day(s), ${"%.2f".format(profileSet.weightedFgHours)}h weighted fg)."
                    )
                    return@runExclusiveMaintenance EstimationRunOutcome(
                        status = EstimationStatuses.INSUFFICIENT_BASELINE,
                        rowsWritten = 0,
                        appsProfiled = 0,
                        changedAppsCount = 0,
                        deviceProfileChanged = false,
                        durationMs = dur,
                        trigger = reason,
                        message = "Insufficient measured baseline; Full mode shows recovered screen time only."
                    )
                }

                val oldAppProfiles = estDao.getAllAppProfilesSync().associateBy { it.packageName }
                val oldDevProfile = estDao.getDeviceProfileSync()
                val deviceChanged = effectiveForceFull ||
                    EstimationEngine.hasDeviceProfileChangedMeaningfully(oldDevProfile, profileSet.deviceProfile, config)

                val changedPackages = profileSet.appProfiles.values.filter { newP ->
                    effectiveForceFull || EstimationEngine.hasAppProfileChangedMeaningfully(oldAppProfiles[newP.packageName], newP, config)
                }.map { it.packageName }.toSet()

                var recoveredApps = recDao.getAllRecoveredHourlyAppsSync()
                var recoveredDevs = recDao.getAllRecoveredHourlyDeviceSync()
                val existingEstCount = estDao.countEstimatedHourlyApps() + estDao.countEstimatedHourlyDevices()

                // M owns any transport direction it already measured. Remove overlaps from unsealed H;
                // leave sealed H immutable even if later OS counters become available.
                val measuredDeviceNetworkByHour = measuredDevs.associateBy { it.hourStartEpoch }
                val deviceNetworkTouchedHours = mutableSetOf<Long>()
                recoveredDevs = recoveredDevs.map { recovered ->
                    if (recovered.hourStartEpoch < sealedUntilMs) return@map recovered
                    val measured = measuredDeviceNetworkByHour[recovered.hourStartEpoch]
                    val cleaned = recovered.copy(
                        wifiRxBytes = if (measured?.wifiRxBytes != null) null else recovered.wifiRxBytes,
                        wifiTxBytes = if (measured?.wifiTxBytes != null) null else recovered.wifiTxBytes,
                        mobileRxBytes = if (measured?.mobileRxBytes != null) null else recovered.mobileRxBytes,
                        mobileTxBytes = if (measured?.mobileTxBytes != null) null else recovered.mobileTxBytes
                    )
                    if (cleaned != recovered) deviceNetworkTouchedHours.add(recovered.hourStartEpoch)
                    cleaned
                }

                val measuredDevOnByHour = measuredDevs.associate { it.hourStartEpoch to it.screenOnMs }
                val measuredAppSumByHour = measuredApps
                    .groupBy { it.hourStartEpoch }
                    .mapValues { (_, list) -> list.sumOf { it.totalForegroundMs } }
                val measuredHourEpochs = measuredDevs
                    .filter { dev ->
                        val hLen = ScreenTimeReconciler.hourLengthMs(dev.hourStartEpoch)
                        val mApp = measuredAppSumByHour[dev.hourStartEpoch] ?: 0L
                        dev.screenOnMs >= hLen - 1_000L && mApp >= dev.screenOnMs - 1_000L
                    }
                    .map { it.hourStartEpoch }
                    .toSet()

                // Track measured network availability independently for each direction. A known RX
                // counter must not block recovery of missing TX (and vice versa).
                val measuredWifiRxHours = measuredDevs
                    .filter { it.wifiRxBytes != null }
                    .map { it.hourStartEpoch }
                    .toSet()
                val measuredWifiTxHours = measuredDevs
                    .filter { it.wifiTxBytes != null }
                    .map { it.hourStartEpoch }
                    .toSet()
                val measuredMobileRxHours = measuredDevs
                    .filter { it.mobileRxBytes != null }
                    .map { it.hourStartEpoch }
                    .toSet()
                val measuredMobileTxHours = measuredDevs
                    .filter { it.mobileTxBytes != null }
                    .map { it.hourStartEpoch }
                    .toSet()
                val measuredWifiHours = measuredDevs
                    .filter { it.wifiRxBytes != null && it.wifiTxBytes != null }
                    .map { it.hourStartEpoch }
                    .toSet()
                val measuredMobileHours = measuredDevs
                    .filter { it.mobileRxBytes != null && it.mobileTxBytes != null }
                    .map { it.hourStartEpoch }
                    .toSet()
                val measuredAppNetworkByHour = measuredApps.associate { row ->
                    (row.packageName to row.hourStartEpoch) to OsNetworkHourBytes(
                        wifiRxBytes = row.wifiRxBytes,
                        wifiTxBytes = row.wifiTxBytes,
                        mobileRxBytes = row.mobileRxBytes,
                        mobileTxBytes = row.mobileTxBytes
                    )
                }

                val currentFingerprint = computeInputFingerprint(
                    deviceProfileFingerprint = profileSet.deviceProfile.fingerprint,
                    appProfiles = profileSet.appProfiles,
                    recoveredApps = recoveredApps,
                    recoveredDevs = recoveredDevs,
                    measuredWifiHours = measuredWifiHours,
                    measuredMobileHours = measuredMobileHours,
                    measuredWifiRxHours = measuredWifiRxHours,
                    measuredWifiTxHours = measuredWifiTxHours,
                    measuredMobileRxHours = measuredMobileRxHours,
                    measuredMobileTxHours = measuredMobileTxHours,
                    measuredAppNetworkByHour = measuredAppNetworkByHour,
                    measuredDevOnByHour = measuredDevOnByHour,
                    measuredAppSumByHour = measuredAppSumByHour
                )

                val hasMissingNetInMeasuredWindow = osNetworkHistoryProvider != null && measuredDevs.any { dev ->
                    val h = dev.hourStartEpoch
                    h >= sealedUntilMs && (
                        dev.wifiRxBytes == null || dev.wifiTxBytes == null ||
                            dev.mobileRxBytes == null || dev.mobileTxBytes == null
                        )
                }
                val hasMissingAppNetInMeasuredWindow = osNetworkHistoryProvider != null && measuredApps.any { app ->
                    app.hourStartEpoch >= sealedUntilMs && (
                        app.wifiRxBytes == null || app.wifiTxBytes == null ||
                            app.mobileRxBytes == null || app.mobileTxBytes == null
                        )
                }
                val noRecovered = recoveredApps.isEmpty() && recoveredDevs.isEmpty() &&
                    !hasMissingNetInMeasuredWindow && !hasMissingAppNetInMeasuredWindow
                if (noRecovered && existingEstCount == 0 && !deviceChanged && changedPackages.isEmpty()) {
                    val dur = (System.currentTimeMillis() - startWall).coerceAtLeast(0L)
                    estDao.upsertAppProfiles(profileSet.appProfiles.values.toList())
                    estDao.upsertDeviceProfile(profileSet.deviceProfile)
                    lastInputFingerprint = currentFingerprint
                    estDao.upsertEstimationState(
                        EstimationStateEntity(
                            id = 1,
                            modelVersion = EstimationEngine.MODEL_VERSION,
                            lastRunAtMs = nowMs,
                            lastTrigger = reason,
                            status = EstimationStatuses.IDLE,
                            rowsWritten = 0,
                            appsProfiled = profileSet.appProfiles.size,
                            dirtyReason = null,
                            lastError = null
                        )
                    )
                    return@runExclusiveMaintenance EstimationRunOutcome(
                        status = EstimationStatuses.IDLE,
                        rowsWritten = 0,
                        appsProfiled = profileSet.appProfiles.size,
                        changedAppsCount = 0,
                        deviceProfileChanged = false,
                        durationMs = dur,
                        trigger = reason,
                        message = "No changes detected; estimates are up to date."
                    )
                }

                if (!deviceChanged && changedPackages.isEmpty() && !effectiveForceFull && existingEstCount > 0 &&
                    lastInputFingerprint != null && lastInputFingerprint == currentFingerprint
                ) {
                    val dur = (System.currentTimeMillis() - startWall).coerceAtLeast(0L)
                    estDao.upsertEstimationState(
                        EstimationStateEntity(
                            id = 1,
                            modelVersion = EstimationEngine.MODEL_VERSION,
                            lastRunAtMs = nowMs,
                            lastTrigger = reason,
                            status = EstimationStatuses.IDLE,
                            rowsWritten = 0,
                            appsProfiled = profileSet.appProfiles.size,
                            dirtyReason = null,
                            lastError = null
                        )
                    )
                    return@runExclusiveMaintenance EstimationRunOutcome(
                        status = EstimationStatuses.IDLE,
                        rowsWritten = 0,
                        appsProfiled = profileSet.appProfiles.size,
                        changedAppsCount = 0,
                        deviceProfileChanged = false,
                        durationMs = dur,
                        trigger = reason,
                        message = "Inputs unchanged (fingerprint match); skipped recomputation."
                    )
                }

                // Recover genuine OS historical network totals for ANY unsealed hour missing at least one direction
                // (including screen-off hours and measured screen-on hours lacking Wi-Fi or mobile stats).
                val tenDaysAgoHour = TimeAndFormatUtils.startOfLocalHour(
                    (nowMs - AggregationAndCleanupEngine.RAW_SESSION_RETENTION_MS).coerceAtLeast(0L)
                )
                val netWindowStartHour = maxOf(tenDaysAgoHour, if (sealedUntilMs > 0L) sealedUntilMs else 0L)
                val currentHour = TimeAndFormatUtils.startOfLocalHour(nowMs)
                val targetHours = buildSet {
                    recoveredApps.forEach {
                        val h = it.hourStartEpoch
                        val appNet = measuredAppNetworkByHour[it.packageName to h]
                        if (h >= sealedUntilMs && (appNet?.wifiRxBytes == null || appNet.wifiTxBytes == null ||
                                appNet.mobileRxBytes == null || appNet.mobileTxBytes == null)) add(h)
                    }
                    recoveredDevs.forEach {
                        val h = it.hourStartEpoch
                        val measuredDev = measuredDevs.firstOrNull { row -> row.hourStartEpoch == h }
                        if (h >= sealedUntilMs && (measuredDev == null || measuredDev.wifiRxBytes == null ||
                                measuredDev.wifiTxBytes == null || measuredDev.mobileRxBytes == null ||
                                measuredDev.mobileTxBytes == null)) add(h)
                    }
                    measuredDevs.forEach {
                        val h = it.hourStartEpoch
                        if (h in netWindowStartHour..currentHour &&
                            (it.wifiRxBytes == null || it.wifiTxBytes == null || it.mobileRxBytes == null || it.mobileTxBytes == null)) {
                            add(h)
                        }
                    }
                    measuredApps.forEach {
                        val h = it.hourStartEpoch
                        if (h in netWindowStartHour..currentHour &&
                            (it.wifiRxBytes == null || it.wifiTxBytes == null || it.mobileRxBytes == null || it.mobileTxBytes == null)) {
                            add(h)
                        }
                    }
                }
                val osNetworkByHour: Map<Long, OsNetworkHourSnapshot> = if (osNetworkHistoryProvider != null && targetHours.isNotEmpty()) {
                    val minH = targetHours.minOrNull()!!
                    val maxH = targetHours.maxOrNull()!!
                    val maxEnd = maxH + ScreenTimeReconciler.hourLengthMs(maxH)
                    try {
                        osNetworkHistoryProvider.invoke(minH, maxEnd, targetHours)
                    } catch (_: Exception) {
                        emptyMap()
                    }
                } else {
                    emptyMap()
                }
                val osNetworkMap = mutableMapOf<Pair<String, Long>, OsNetworkHourBytes>()
                if (osNetworkByHour.isEmpty() && osNetworkProvider != null) {
                    val fallbackTargets = (
                        recoveredApps.map { it.packageName to it.hourStartEpoch } +
                            measuredApps.filter { app ->
                                app.hourStartEpoch in targetHours && (
                                    app.wifiRxBytes == null || app.wifiTxBytes == null ||
                                        app.mobileRxBytes == null || app.mobileTxBytes == null
                                    )
                            }.map { it.packageName to it.hourStartEpoch }
                        ).distinct()
                    for ((packageName, hourStart) in fallbackTargets) {
                        val measuredAppNet = measuredAppNetworkByHour[packageName to hourStart]
                        if (measuredAppNet?.wifiRxBytes != null && measuredAppNet.wifiTxBytes != null &&
                            measuredAppNet.mobileRxBytes != null && measuredAppNet.mobileTxBytes != null
                        ) continue
                        if (System.currentTimeMillis() - startWall > timeBudgetMs / 2) break
                        val osBytes = try {
                            osNetworkProvider.invoke(
                                packageName,
                                hourStart,
                                hourStart + ScreenTimeReconciler.hourLengthMs(hourStart)
                            )
                        } catch (_: Exception) {
                            null
                        }
                        if (osBytes != null && osBytes.hasAnyValue) {
                            osNetworkMap[packageName to hourStart] = osBytes
                        }
                    }
                }

                // Materialize OS per-package network history as H, including network-only app-hours.
                // Foreground/session fields are never copied from M into H; those remain zero when
                // Android reports network use without a recovered foreground interval.
                val measuredAppByKey = measuredApps.associateBy { it.packageName to it.hourStartEpoch }
                val recoveredAppByKey = recoveredApps.associateBy { it.packageName to it.hourStartEpoch }.toMutableMap()
                val networkTouchedKeys = mutableSetOf<Pair<String, Long>>()

                fun recoveredNetworkValue(measured: Long?, existing: Long?, osValue: Long?): Long? {
                    if (measured != null) return null // M already owns this direction; H must not duplicate it.
                    return if (osValue == null) existing else maxOf(existing ?: 0L, osValue.coerceAtLeast(0L))
                }

                // If measured app-network counters have since become available, remove that direction
                // from H even when the current OS snapshot no longer contains the old hour.
                for ((key, recovered) in recoveredAppByKey.toMap()) {
                    if (key.second < sealedUntilMs) continue // sealed H rows are immutable
                    val measured = measuredAppNetworkByHour[key]
                    val cleaned = recovered.copy(
                        wifiRxBytes = if (measured?.wifiRxBytes != null) null else recovered.wifiRxBytes,
                        wifiTxBytes = if (measured?.wifiTxBytes != null) null else recovered.wifiTxBytes,
                        mobileRxBytes = if (measured?.mobileRxBytes != null) null else recovered.mobileRxBytes,
                        mobileTxBytes = if (measured?.mobileTxBytes != null) null else recovered.mobileTxBytes
                    )
                    if (cleaned != recovered) {
                        recoveredAppByKey[key] = cleaned
                        networkTouchedKeys.add(key)
                    }
                }

                val osAppNetworkByHour = osNetworkMap.toMutableMap()
                for ((hourStart, snapshot) in osNetworkByHour) {
                    for ((packageName, bytes) in snapshot.byPackage) {
                        val key = packageName to hourStart
                        if (!osAppNetworkByHour.containsKey(key)) osAppNetworkByHour[key] = bytes
                    }
                }
                for ((key, osBytes) in osAppNetworkByHour) {
                        val (packageName, hourStart) = key
                        if (hourStart < sealedUntilMs) continue // never rewrite finalized H
                        val key = packageName to hourStart
                        val existing = recoveredAppByKey[key]
                        val measuredRow = measuredAppByKey[key]
                        val measuredNet = measuredAppNetworkByHour[key]
                        val metadata = existing ?: measuredRow?.let { row ->
                            RecoveredHourlyAppScreenEntity(
                                packageName = packageName,
                                hourStartEpoch = hourStart,
                                localDate = row.localDate,
                                year = row.year,
                                month = row.month,
                                dayOfMonth = row.dayOfMonth,
                                hourOfDay = row.hourOfDay,
                                totalForegroundMs = 0L,
                                sessionCount = 0,
                                source = com.example.data.db.MeasurementQuality.RECOVERED,
                                updatedAtMs = nowMs
                            )
                        } ?: TimeAndFormatUtils.splitAcrossLocalHours(hourStart, hourStart + 1L).firstOrNull()?.let { slice ->
                            RecoveredHourlyAppScreenEntity(
                                packageName = packageName,
                                hourStartEpoch = hourStart,
                                localDate = slice.localDate,
                                year = slice.year,
                                month = slice.month,
                                dayOfMonth = slice.dayOfMonth,
                                hourOfDay = slice.hourOfDay,
                                totalForegroundMs = 0L,
                                sessionCount = 0,
                                source = com.example.data.db.MeasurementQuality.RECOVERED,
                                updatedAtMs = nowMs
                            )
                        } ?: continue

                        val updated = metadata.copy(
                            wifiRxBytes = recoveredNetworkValue(measuredNet?.wifiRxBytes, metadata.wifiRxBytes, osBytes.wifiRxBytes),
                            wifiTxBytes = recoveredNetworkValue(measuredNet?.wifiTxBytes, metadata.wifiTxBytes, osBytes.wifiTxBytes),
                            mobileRxBytes = recoveredNetworkValue(measuredNet?.mobileRxBytes, metadata.mobileRxBytes, osBytes.mobileRxBytes),
                            mobileTxBytes = recoveredNetworkValue(measuredNet?.mobileTxBytes, metadata.mobileTxBytes, osBytes.mobileTxBytes),
                            updatedAtMs = nowMs
                        )
                        if (updated.wifiRxBytes != null || updated.wifiTxBytes != null ||
                            updated.mobileRxBytes != null || updated.mobileTxBytes != null || existing != null
                        ) {
                            recoveredAppByKey[key] = updated
                            networkTouchedKeys.add(key)
                        }
                }
                recoveredApps = recoveredAppByKey.values.toList()
                val networkRecoveredAppRows = recoveredApps.filter {
                    (it.packageName to it.hourStartEpoch) in networkTouchedKeys
                }

                // Estimate battery metrics deterministically; network totals come strictly from OS recovery above.
                val freshlyComputedResult = EstimationEngine.estimateRecoveredHours(
                    profileSet = profileSet,
                    recoveredApps = recoveredApps,
                    recoveredDevices = recoveredDevs,
                    osNetworkByAppHour = osNetworkMap,
                    osNetworkByHour = osNetworkByHour,
                    packageCategories = pkgCategories,
                    packageUids = pkgUids,
                    measuredHourEpochs = measuredHourEpochs,
                    nowMs = nowMs,
                    config = config,
                    measuredWifiHours = measuredWifiHours,
                    measuredMobileHours = measuredMobileHours,
                    measuredWifiRxHours = measuredWifiRxHours,
                    measuredWifiTxHours = measuredWifiTxHours,
                    measuredMobileRxHours = measuredMobileRxHours,
                    measuredMobileTxHours = measuredMobileTxHours,
                    measuredAppNetworkByHour = measuredAppNetworkByHour,
                    measuredDeviceOnByHour = measuredDevOnByHour,
                    measuredAppSumByHour = measuredAppSumByHour
                )

                // H resource estimates refresh at most once per local calendar day.
                // Screen-time/session/network facts may still be added immediately; only battery/energy
                // estimates are held until the next daily refresh. estimatedAtMs is the per-hour marker.
                val estimateDayStartMs = TimeAndFormatUtils.startOfLocalDay(nowMs)
                val appHoursEstimatedToday = recoveredApps
                    .filter {
                        (it.estimatedAtMs ?: 0L) >= estimateDayStartMs &&
                            it.estimateModelVersion == EstimationEngine.MODEL_VERSION
                    }
                    .map { it.packageName to it.hourStartEpoch }
                    .toSet()
                val deviceHoursEstimatedToday = recoveredDevs
                    .filter {
                        (it.estimatedAtMs ?: 0L) >= estimateDayStartMs &&
                            it.estimateModelVersion == EstimationEngine.MODEL_VERSION
                    }
                    .map { it.hourStartEpoch }
                    .toSet()
                val previousEstimatedAppsByKey = estDao.getAllEstimatedHourlyAppsSync()
                    .associateBy { it.packageName to it.hourStartEpoch }
                val previousEstimatedDevicesByHour = estDao.getAllEstimatedHourlyDevicesSync()
                    .associateBy { it.hourStartEpoch }

                fun preserveSameDayAppEstimate(fresh: EstimatedHourlyAppEntity): EstimatedHourlyAppEntity {
                    val key = fresh.packageName to fresh.hourStartEpoch
                    val previous = previousEstimatedAppsByKey[key]
                    if (key !in appHoursEstimatedToday || previous == null) return fresh
                    return fresh.copy(
                        attributedMah = previous.attributedMah,
                        attributedEnergyJ = previous.attributedEnergyJ,
                        measurementQuality = previous.measurementQuality,
                        confidence = previous.confidence,
                        sourceTier = previous.sourceTier,
                        modelVersion = previous.modelVersion,
                        computedAtMs = previous.computedAtMs
                    )
                }

                fun preserveSameDayDeviceEstimate(fresh: EstimatedHourlyDeviceEntity): EstimatedHourlyDeviceEntity {
                    val previous = previousEstimatedDevicesByHour[fresh.hourStartEpoch]
                    if (fresh.hourStartEpoch !in deviceHoursEstimatedToday || previous == null) return fresh
                    return fresh.copy(
                        wholeDeviceDischargeMah = previous.wholeDeviceDischargeMah,
                        screenOnDischargeMah = previous.screenOnDischargeMah,
                        screenOffDischargeMah = previous.screenOffDischargeMah,
                        appAttributedMah = previous.appAttributedMah,
                        unallocatedMah = previous.unallocatedMah,
                        reconciliationAdjustmentMah = previous.reconciliationAdjustmentMah,
                        totalEnergyJ = previous.totalEnergyJ,
                        screenOffEnergyJ = previous.screenOffEnergyJ,
                        quality = previous.quality,
                        confidence = previous.confidence,
                        modelVersion = previous.modelVersion,
                        computedAtMs = previous.computedAtMs
                    )
                }

                val stableAppEstimateRows = freshlyComputedResult.appRows.map(::preserveSameDayAppEstimate)
                val stableDeviceEstimateRows = freshlyComputedResult.deviceRows.map(::preserveSameDayDeviceEstimate)
                val result = freshlyComputedResult.copy(
                    appRows = stableAppEstimateRows,
                    deviceRows = stableDeviceEstimateRows,
                    dailyRows = EstimationEngine.rebuildEstimatedDaily(
                        appRows = stableAppEstimateRows,
                        deviceRows = stableDeviceEstimateRows
                    )
                )

                // Upsert profiles first
                estDao.upsertAppProfiles(profileSet.appProfiles.values.toList())
                estDao.upsertDeviceProfile(profileSet.deviceProfile)

                val unsealedResultApps = if (sealedUntilMs > 0L) {
                    result.appRows.filter { it.hourStartEpoch >= sealedUntilMs }
                } else result.appRows
                val unsealedResultDevs = if (sealedUntilMs > 0L) {
                    result.deviceRows.filter { it.hourStartEpoch >= sealedUntilMs }
                } else result.deviceRows
                val unsealedResultTbApps = if (sealedUntilMs > 0L) {
                    result.tbAppRows.filter { it.hourStartEpoch >= sealedUntilMs }
                } else result.tbAppRows
                val unsealedResultTbDevs = if (sealedUntilMs > 0L) {
                    result.tbDeviceRows.filter { it.hourStartEpoch >= sealedUntilMs }
                } else result.tbDeviceRows

                val appsByDate = unsealedResultApps.groupBy { it.localDate }
                val devsByDate = unsealedResultDevs.groupBy { it.localDate }
                val tbAppsByDate = unsealedResultTbApps.groupBy { it.localDate }
                val tbDevsByDate = unsealedResultTbDevs.groupBy { it.localDate }
                val dailiesByDate: Map<String, EstimatedDailyEntity> = result.dailyRows.associateBy { it.localDate }

                val recoveredAppDates = recoveredApps
                    .filter { it.hourStartEpoch >= sealedUntilMs }
                    .map { it.localDate }
                    .toSet()
                val recoveredDeviceDates = recoveredDevs
                    .filter { it.hourStartEpoch >= sealedUntilMs }
                    .map { it.localDate }
                    .toSet()
                val allRecoveredDates = (appsByDate.keys + devsByDate.keys + recoveredAppDates + recoveredDeviceDates).sorted()
                val existingDates = estDao.getAllEstimatedDailySync().map { it.localDate }.toSet()
                val orphanedDates = (existingDates - allRecoveredDates.toSet())
                    .filter { sealedDateBoundary == null || it >= sealedDateBoundary }
                val writableDates = allRecoveredDates
                    .filter { sealedDateBoundary == null || it >= sealedDateBoundary }

                var rowsWritten = 0
                var timedOut = false

                // Remove unsealed orphaned estimated dates that no longer have recovered data
                for (orphan in orphanedDates) {
                    db.withTransaction {
                        estDao.replaceDayEstimates(orphan, emptyList(), emptyList(), null, emptyList(), emptyList())
                    }
                }

                // Atomic per-day REPLACE transactions for unsealed dates only
                for (date in writableDates) {
                    if (System.currentTimeMillis() - startWall > timeBudgetMs && rowsWritten > 0) {
                        timedOut = true
                        break
                    }
                    val dApps = appsByDate[date].orEmpty()
                    val dDevs = devsByDate[date].orEmpty()
                    val dTbApps = tbAppsByDate[date].orEmpty()
                    val dTbDevs = tbDevsByDate[date].orEmpty()
                    val dDaily = dailiesByDate[date]
                    val appEstimateByKey = dApps.associateBy { it.packageName to it.hourStartEpoch }
                    val recoveredAppMetricRows = recoveredApps
                        .filter { it.localDate == date && it.hourStartEpoch >= sealedUntilMs }
                        .mapNotNull { recovered ->
                            val estimate = appEstimateByKey[recovered.packageName to recovered.hourStartEpoch]
                                ?: return@mapNotNull null
                            recovered.copy(
                                // Historical OS UsageEvents cannot establish whether the phone was charging.
                                onBatteryForegroundMs = null,
                                chargingForegroundMs = null,
                                launchCount = estimate.launchCount,
                                attributedMah = estimate.attributedMah,
                                attributedEnergyJ = estimate.attributedEnergyJ,
                                wifiRxBytes = estimate.wifiRxBytes ?: recovered.wifiRxBytes,
                                wifiTxBytes = estimate.wifiTxBytes ?: recovered.wifiTxBytes,
                                mobileRxBytes = estimate.mobileRxBytes ?: recovered.mobileRxBytes,
                                mobileTxBytes = estimate.mobileTxBytes ?: recovered.mobileTxBytes,
                                estimateConfidence = estimate.confidence,
                                estimateSourceTier = estimate.sourceTier,
                                estimateModelVersion = estimate.modelVersion,
                                estimatedAtMs = estimate.computedAtMs
                            )
                        }
                    val recoveredDeviceByHour = recoveredDevs
                        .filter { it.localDate == date && it.hourStartEpoch >= sealedUntilMs }
                        .associateBy { it.hourStartEpoch }
                    val recoveredDeviceMetricRows = dDevs.map { estimate ->
                        val recovered = recoveredDeviceByHour[estimate.hourStartEpoch]
                        RecoveredHourlyDeviceScreenEntity(
                            hourStartEpoch = estimate.hourStartEpoch,
                            localDate = estimate.localDate,
                            year = estimate.year,
                            month = estimate.month,
                            dayOfMonth = estimate.dayOfMonth,
                            hourOfDay = estimate.hourOfDay,
                            screenOnMs = recovered?.screenOnMs ?: estimate.screenOnMs,
                            screenOffMs = recovered?.screenOffMs ?: estimate.screenOffMs,
                            source = recovered?.source ?: com.example.data.db.MeasurementQuality.RECOVERED,
                            updatedAtMs = recovered?.updatedAtMs ?: nowMs,
                            osScreenOnMs = recovered?.osScreenOnMs ?: 0L,
                            wholeDeviceDischargeMah = estimate.wholeDeviceDischargeMah,
                            screenOnDischargeMah = estimate.screenOnDischargeMah,
                            screenOffDischargeMah = estimate.screenOffDischargeMah,
                            appAttributedMah = estimate.appAttributedMah,
                            unallocatedMah = estimate.unallocatedMah,
                            reconciliationAdjustmentMah = estimate.reconciliationAdjustmentMah,
                            totalEnergyJ = estimate.totalEnergyJ,
                            screenOffEnergyJ = estimate.screenOffEnergyJ,
                            wifiRxBytes = estimate.wifiRxBytes ?: recovered?.wifiRxBytes,
                            wifiTxBytes = estimate.wifiTxBytes ?: recovered?.wifiTxBytes,
                            mobileRxBytes = estimate.mobileRxBytes ?: recovered?.mobileRxBytes,
                            mobileTxBytes = estimate.mobileTxBytes ?: recovered?.mobileTxBytes,
                            estimateConfidence = estimate.confidence,
                            estimateModelVersion = estimate.modelVersion,
                            estimatedAtMs = estimate.computedAtMs,
                            screenOnIntervalsCompact = recovered?.screenOnIntervalsCompact,
                            screenOffIntervalsCompact = recovered?.screenOffIntervalsCompact
                        )
                    }
                    db.withTransaction {
                        estDao.replaceDayEstimates(
                            localDate = date,
                            appRows = dApps,
                            deviceRows = dDevs,
                            dailyRow = dDaily,
                            tbAppRows = dTbApps,
                            tbDeviceRows = dTbDevs
                        )
                        if (recoveredAppMetricRows.isNotEmpty()) {
                            recDao.upsertRecoveredHourlyApps(recoveredAppMetricRows)
                        }
                        if (recoveredDeviceMetricRows.isNotEmpty()) {
                            recDao.upsertRecoveredHourlyDevices(recoveredDeviceMetricRows)
                        }
                    }
                    rowsWritten += dApps.size + dDevs.size + dTbApps.size + dTbDevs.size + (if (dDaily != null) 1 else 0)
                }

                // Persist network-only H rows and network corrections after battery estimation writes.
                // Merge into the latest row so this operation cannot erase an estimate committed above.
                if (networkRecoveredAppRows.isNotEmpty()) {
                    val latestByKey = recDao.getAllRecoveredHourlyAppsSync()
                        .associateBy { it.packageName to it.hourStartEpoch }
                    val networkRowsToWrite = networkRecoveredAppRows.map { networkRow ->
                        val latest = latestByKey[networkRow.packageName to networkRow.hourStartEpoch] ?: networkRow
                        latest.copy(
                            wifiRxBytes = networkRow.wifiRxBytes,
                            wifiTxBytes = networkRow.wifiTxBytes,
                            mobileRxBytes = networkRow.mobileRxBytes,
                            mobileTxBytes = networkRow.mobileTxBytes,
                            updatedAtMs = maxOf(latest.updatedAtMs, networkRow.updatedAtMs)
                        )
                    }
                    recDao.upsertRecoveredHourlyApps(networkRowsToWrite)
                }
                if (deviceNetworkTouchedHours.isNotEmpty()) {
                    val latestByHour = recDao.getAllRecoveredHourlyDeviceSync().associateBy { it.hourStartEpoch }
                    val cleanedDeviceRows = recoveredDevs.filter { it.hourStartEpoch in deviceNetworkTouchedHours }
                        .mapNotNull { cleaned ->
                            val latest = latestByHour[cleaned.hourStartEpoch] ?: return@mapNotNull null
                            latest.copy(
                                wifiRxBytes = cleaned.wifiRxBytes,
                                wifiTxBytes = cleaned.wifiTxBytes,
                                mobileRxBytes = cleaned.mobileRxBytes,
                                mobileTxBytes = cleaned.mobileTxBytes
                            )
                        }
                    if (cleanedDeviceRows.isNotEmpty()) recDao.upsertRecoveredHourlyDevices(cleanedDeviceRows)
                }

                if (!timedOut) {
                    lastInputFingerprint = currentFingerprint
                }
                val dur = (System.currentTimeMillis() - startWall).coerceAtLeast(0L)
                estDao.upsertEstimationState(
                    EstimationStateEntity(
                        id = 1,
                        modelVersion = EstimationEngine.MODEL_VERSION,
                        lastRunAtMs = nowMs,
                        lastTrigger = reason,
                        status = EstimationStatuses.IDLE,
                        rowsWritten = rowsWritten,
                        appsProfiled = profileSet.appProfiles.size,
                        dirtyReason = if (timedOut) "time_budget_continuation" else null,
                        lastError = null
                    )
                )

                val statusStr = if (timedOut) OperationReportStatuses.WARNING else OperationReportStatuses.SUCCESS
                val msg = if (timedOut) {
                    "Updated $rowsWritten row(s) (${profileSet.appProfiles.size} apps); continuing remaining days next run."
                } else {
                    "Estimated $rowsWritten row(s) across ${allRecoveredDates.size} day(s) (${profileSet.appProfiles.size} apps profiled)."
                }
                writeEstimationReport(
                    status = statusStr,
                    durationMs = dur,
                    trigger = reason,
                    appsProfiled = profileSet.appProfiles.size,
                    rowsWritten = rowsWritten,
                    changedApps = changedPackages.size,
                    note = msg
                )
                if (timedOut) {
                    requestRecalculation(reason = "${reason}_continue", forceFull = false)
                }

                EstimationRunOutcome(
                    status = EstimationStatuses.IDLE,
                    rowsWritten = rowsWritten,
                    appsProfiled = profileSet.appProfiles.size,
                    changedAppsCount = changedPackages.size,
                    deviceProfileChanged = deviceChanged,
                    durationMs = dur,
                    trigger = reason,
                    message = msg
                )
            }
        } catch (e: Exception) {
            val dur = (System.currentTimeMillis() - startWall).coerceAtLeast(0L)
            try {
                db.estimationDao().upsertEstimationState(
                    EstimationStateEntity(
                        id = 1,
                        modelVersion = EstimationEngine.MODEL_VERSION,
                        lastRunAtMs = nowMs,
                        lastTrigger = reason,
                        status = EstimationStatuses.ERROR,
                        rowsWritten = 0,
                        appsProfiled = 0,
                        dirtyReason = reason,
                        lastError = e.message ?: "Estimation failed."
                    )
                )
                writeEstimationReport(
                    status = OperationReportStatuses.FAILED,
                    durationMs = dur,
                    trigger = reason,
                    appsProfiled = 0,
                    rowsWritten = 0,
                    changedApps = 0,
                    note = e.message ?: "Estimation failed."
                )
            } catch (_: Exception) {
            }
            EstimationRunOutcome(
                status = EstimationStatuses.ERROR,
                rowsWritten = 0,
                appsProfiled = 0,
                changedAppsCount = 0,
                deviceProfileChanged = false,
                durationMs = dur,
                trigger = reason,
                message = e.message ?: "Estimation failed."
            )
        } finally {
            runMutex.unlock()
        }
    }

    private suspend fun writeEstimationReport(
        status: String,
        durationMs: Long,
        trigger: String,
        appsProfiled: Int,
        rowsWritten: Int,
        changedApps: Int,
        note: String
    ) {
        val json = JSONObject().apply {
            put("trigger", trigger)
            put("appsProfiled", appsProfiled)
            put("rowsWritten", rowsWritten)
            put("changedApps", changedApps)
            put("modelVersion", EstimationEngine.MODEL_VERSION)
            put("note", note)
        }.toString()
        db.estimationDao().saveOperationReportAndPrune(
            OperationReportEntity(
                type = OperationReportTypes.ESTIMATION,
                createdAtMs = System.currentTimeMillis(),
                status = status,
                durationMs = durationMs,
                title = "Estimation ($trigger)",
                summaryJson = json
            ),
            keep = 50
        )
    }

    private fun computeInputFingerprint(
        deviceProfileFingerprint: String,
        appProfiles: Map<String, com.example.data.db.AppEstimationProfileEntity>,
        recoveredApps: List<com.example.data.db.RecoveredHourlyAppScreenEntity>,
        recoveredDevs: List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>,
        measuredWifiHours: Set<Long>,
        measuredMobileHours: Set<Long>,
        measuredWifiRxHours: Set<Long>,
        measuredWifiTxHours: Set<Long>,
        measuredMobileRxHours: Set<Long>,
        measuredMobileTxHours: Set<Long>,
        measuredAppNetworkByHour: Map<Pair<String, Long>, OsNetworkHourBytes>,
        measuredDevOnByHour: Map<Long, Long>,
        measuredAppSumByHour: Map<Long, Long>
    ): String {
        val sb = StringBuilder(2048)
        sb.append("v=").append(EstimationEngine.MODEL_VERSION).append('|')
        sb.append("dp=").append(deviceProfileFingerprint).append('|')
        appProfiles.entries.sortedBy { it.key }.forEach { (pkg, p) ->
            sb.append("ap=").append(pkg).append(':').append(p.fingerprint).append(';')
        }
        sb.append('|')
        recoveredApps.sortedWith(compareBy({ it.hourStartEpoch }, { it.packageName })).forEach { r ->
            sb.append("ra=").append(r.hourStartEpoch).append(':').append(r.packageName)
                .append(':').append(r.totalForegroundMs).append(':').append(r.sessionCount)
                .append(':').append(r.wifiRxBytes ?: -1L).append(',').append(r.wifiTxBytes ?: -1L)
                .append(',').append(r.mobileRxBytes ?: -1L).append(',').append(r.mobileTxBytes ?: -1L).append(';')
        }
        sb.append('|')
        recoveredDevs.sortedBy { it.hourStartEpoch }.forEach { d ->
            sb.append("rd=").append(d.hourStartEpoch).append(':').append(d.screenOnMs)
                .append(':').append(d.screenOffMs).append(':').append(d.osScreenOnMs)
                .append(':').append(d.wifiRxBytes ?: -1L).append(',').append(d.wifiTxBytes ?: -1L)
                .append(',').append(d.mobileRxBytes ?: -1L).append(',').append(d.mobileTxBytes ?: -1L).append(';')
        }
        sb.append('|')
        val netHours = (measuredWifiHours + measuredMobileHours + measuredWifiRxHours +
            measuredWifiTxHours + measuredMobileRxHours + measuredMobileTxHours).sorted()
        for (h in netHours) {
            sb.append("mn=").append(h).append(':')
                .append(if (h in measuredWifiHours) '1' else '0')
                .append(if (h in measuredMobileHours) '1' else '0')
                .append(if (h in measuredWifiRxHours) '1' else '0')
                .append(if (h in measuredWifiTxHours) '1' else '0')
                .append(if (h in measuredMobileRxHours) '1' else '0')
                .append(if (h in measuredMobileTxHours) '1' else '0').append(';')
        }
        sb.append('|')
        measuredAppNetworkByHour.entries.sortedWith(compareBy({ it.key.second }, { it.key.first }))
            .forEach { (key, net) ->
                sb.append("man=").append(key.second).append(':').append(key.first).append(':')
                    .append(net.wifiRxBytes ?: -1L).append(',')
                    .append(net.wifiTxBytes ?: -1L).append(',')
                    .append(net.mobileRxBytes ?: -1L).append(',')
                    .append(net.mobileTxBytes ?: -1L).append(';')
            }
        sb.append('|')
        measuredDevOnByHour.entries.sortedBy { it.key }.forEach { (h, ms) ->
            sb.append("md=").append(h).append(':').append(ms).append(';')
        }
        sb.append('|')
        measuredAppSumByHour.entries.sortedBy { it.key }.forEach { (h, ms) ->
            sb.append("ma=").append(h).append(':').append(ms).append(';')
        }
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(sb.toString().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
