package com.example.domain

import androidx.room.withTransaction
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimationStateEntity
import com.example.data.db.EstimationStatuses
import com.example.data.db.MeasurementQuality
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
        const val DAILY_AUTO_ESTIMATION_MS = 24L * 60L * 60L * 1000L

        private fun isAutomaticTrigger(reason: String): Boolean {
            val r = reason.lowercase()
            return r == "aggregation" ||
                r == "recovery_startup" ||
                r == "recovery_periodic" ||
                r == "integrity_repair" ||
                r.endsWith("_retry") ||
                r.endsWith("_continue")
        }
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
                if (!full && isAutomaticTrigger(r)) {
                    val state = db.estimationDao().getEstimationStateSync()
                    val now = System.currentTimeMillis()
                    val alreadyRanToday = state != null &&
                        state.status != EstimationStatuses.INSUFFICIENT_BASELINE &&
                        state.lastRunAtMs > 0L &&
                        (now - state.lastRunAtMs) < DAILY_AUTO_ESTIMATION_MS &&
                        TimeAndFormatUtils.formatLocalDate(state.lastRunAtMs) == TimeAndFormatUtils.formatLocalDate(now)
                    if (alreadyRanToday) {
                        return@launch
                    }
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

                val tenDayCutoffMs = TimeAndFormatUtils.startOfLocalDay(
                    nowMs - AggregationAndCleanupEngine.RAW_SESSION_RETENTION_MS
                )
                // Always treat >10-day history as strictly protected so recalculation can never
                // modify, delete, or recompute sealed or overdue recovered data. Only stamp the
                // persistent seal marker directly on manual runs or after the initial sanitize
                // lifecycle has completed; background startup runs must not prematurely advance
                // sealedUntilEpochMs ahead of tryAdvanceSealWatermark().
                if (reason == "manual" || settings.sealInitialSanitizeDone) {
                    db.withTransaction {
                        val uDao = db.usageDao()
                        uDao.sealMeasuredHourlyAppsBefore(tenDayCutoffMs, nowMs)
                        uDao.sealMeasuredHourlyDevicesBefore(tenDayCutoffMs, nowMs)
                    }
                }
                val sealedUntilMs = maxOf(settings.sealedUntilEpochMs, tenDayCutoffMs)
                val sealedDateBoundary = TimeAndFormatUtils.formatLocalDate(sealedUntilMs)

                val recoveredApps = recDao.getAllRecoveredHourlyAppsSync()
                val recoveredDevs = recDao.getAllRecoveredHourlyDeviceSync()
                val sealedRecHourEpochs = (
                    recoveredApps.filter { it.isSealed || it.hourStartEpoch < sealedUntilMs }.map { it.hourStartEpoch } +
                        recoveredDevs.filter { it.isSealed || it.hourStartEpoch < sealedUntilMs }.map { it.hourStartEpoch }
                    ).toSet()
                val protectedHourEpochs = (
                    sealedRecHourEpochs +
                        measuredApps.filter { it.isSealed || it.hourStartEpoch < sealedUntilMs }.map { it.hourStartEpoch } +
                        measuredDevs.filter { it.isSealed || it.hourStartEpoch < sealedUntilMs }.map { it.hourStartEpoch }
                    ).toSet()
                val protectedDatesWithSealedRows = (
                    recoveredApps.filter { it.isSealed || it.hourStartEpoch < sealedUntilMs }.map { it.localDate } +
                        recoveredDevs.filter { it.isSealed || it.hourStartEpoch < sealedUntilMs }.map { it.localDate } +
                        measuredApps.filter { it.isSealed || it.hourStartEpoch < sealedUntilMs }.map { it.localDate } +
                        measuredDevs.filter { it.isSealed || it.hourStartEpoch < sealedUntilMs }.map { it.localDate }
                    ).toSet()
                val sealedNote = if (protectedHourEpochs.isNotEmpty()) {
                    " (${protectedHourEpochs.size} sealed hour(s) protected)"
                } else ""

                // Track measured network availability INDEPENDENTLY per RX/TX field
                val measuredWifiRxHours = measuredDevs.filter { it.wifiRxBytes != null }.mapTo(mutableSetOf()) { it.hourStartEpoch }
                val measuredWifiTxHours = measuredDevs.filter { it.wifiTxBytes != null }.mapTo(mutableSetOf()) { it.hourStartEpoch }
                val measuredMobileRxHours = measuredDevs.filter { it.mobileRxBytes != null }.mapTo(mutableSetOf()) { it.hourStartEpoch }
                val measuredMobileTxHours = measuredDevs.filter { it.mobileTxBytes != null }.mapTo(mutableSetOf()) { it.hourStartEpoch }
                val measuredAppNetByKey = measuredApps.associate { row ->
                    (row.packageName to row.hourStartEpoch) to MeasuredNetFields(
                        hasWifiRx = row.wifiRxBytes != null,
                        hasWifiTx = row.wifiTxBytes != null,
                        hasMobileRx = row.mobileRxBytes != null,
                        hasMobileTx = row.mobileTxBytes != null
                    )
                }

                fun isMissingAnyNetField(h: Long): Boolean =
                    h !in measuredWifiRxHours || h !in measuredWifiTxHours ||
                        h !in measuredMobileRxHours || h !in measuredMobileTxHours

                val nineDayWindow = ScreenTimeReconciler.computeNineDayWindow(
                    nowMs = nowMs,
                    sealedUntilEpochMs = sealedUntilMs
                )
                val netWindowStartHour = TimeAndFormatUtils.startOfLocalHour(nineDayWindow.effectiveStartEpochMs)
                val currentHour = TimeAndFormatUtils.startOfLocalHour(nowMs)
                val targetHours = buildSet {
                    recoveredApps.forEach {
                        val h = it.hourStartEpoch
                        if (!it.isSealed && h >= sealedUntilMs && h !in protectedHourEpochs && isMissingAnyNetField(h)) add(h)
                    }
                    recoveredDevs.forEach {
                        val h = it.hourStartEpoch
                        if (!it.isSealed && h >= sealedUntilMs && h !in protectedHourEpochs && isMissingAnyNetField(h)) add(h)
                    }
                    measuredDevs.forEach {
                        val h = it.hourStartEpoch
                        if (!it.isSealed && h in netWindowStartHour..currentHour && h >= sealedUntilMs && h !in protectedHourEpochs && isMissingAnyNetField(h)) {
                            add(h)
                        }
                    }
                    if (osNetworkHistoryProvider != null && netWindowStartHour <= currentHour) {
                        var cursor = netWindowStartHour
                        while (cursor <= currentHour) {
                            if (cursor >= sealedUntilMs && cursor !in protectedHourEpochs && isMissingAnyNetField(cursor)) add(cursor)
                            cursor += ScreenTimeReconciler.hourLengthMs(cursor)
                        }
                    }
                }

                if (profileSet.status == EstimationStatuses.INSUFFICIENT_BASELINE || profileSet.deviceProfile == null) {
                    // Decouple OS network recovery from battery estimation baseline:
                    // still recover real Wi-Fi/mobile bytes into H even when mAh/J baseline is insufficient.
                    val osNetByHourOnly = fetchOsNetworkByHour(targetHours)
                    val osNetByAppHourOnly = if (osNetByHourOnly.isEmpty() && osNetworkProvider != null) {
                        fetchOsNetworkByAppHourFallback(
                            recoveredApps = recoveredApps,
                            sealedUntilMs = sealedUntilMs,
                            isMissingAnyNetField = ::isMissingAnyNetField,
                            startWall = startWall
                        )
                    } else emptyMap()
                    val netOnlyResult = if (osNetByHourOnly.isNotEmpty() || osNetByAppHourOnly.isNotEmpty()) {
                        EstimationEngine.buildOsNetworkOnlyResult(
                            recoveredApps = recoveredApps.filter { !it.isSealed && it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs },
                            recoveredDevices = recoveredDevs.filter { !it.isSealed && it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs },
                            osNetworkByAppHour = osNetByAppHourOnly,
                            osNetworkByHour = osNetByHourOnly,
                            packageUids = pkgUids,
                            measuredWifiRxHours = measuredWifiRxHours,
                            measuredWifiTxHours = measuredWifiTxHours,
                            measuredMobileRxHours = measuredMobileRxHours,
                            measuredMobileTxHours = measuredMobileTxHours,
                            measuredAppNetByKey = measuredAppNetByKey,
                            nowMs = nowMs
                        )
                    } else null

                    val dur = (System.currentTimeMillis() - startWall).coerceAtLeast(0L)
                    estDao.deleteUnsealedEstimatedDataFrom(sealedUntilMs, sealedDateBoundary)
                    var netRowsWritten = 0
                    if (netOnlyResult != null && (netOnlyResult.appRows.isNotEmpty() || netOnlyResult.deviceRows.isNotEmpty())) {
                        val safeAppsOnly = netOnlyResult.appRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
                        val safeDevsOnly = netOnlyResult.deviceRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
                        netRowsWritten = syncEstimatesAndNetworkIntoRecoveredTables(
                            recDao = recDao,
                            sealedUntilMs = sealedUntilMs,
                            protectedHourEpochs = protectedHourEpochs,
                            estApps = safeAppsOnly,
                            estDevs = safeDevsOnly,
                            nowMs = nowMs
                        )
                        val appsByDate = safeAppsOnly.groupBy { it.localDate }
                        val devsByDate = safeDevsOnly.groupBy { it.localDate }
                        val dailiesByDate = netOnlyResult.dailyRows.associateBy { it.localDate }
                        for (date in (appsByDate.keys + devsByDate.keys).sorted()) {
                            if (date < sealedDateBoundary) continue
                            db.withTransaction {
                                estDao.replaceUnsealedDayEstimates(
                                    localDate = date,
                                    sealedUntilMs = sealedUntilMs,
                                    protectedHourEpochs = protectedHourEpochs,
                                    preserveExistingDailyRow = date in protectedDatesWithSealedRows,
                                    appRows = appsByDate[date].orEmpty(),
                                    deviceRows = devsByDate[date].orEmpty(),
                                    dailyRow = dailiesByDate[date],
                                    tbAppRows = emptyList(),
                                    tbDeviceRows = emptyList()
                                )
                            }
                        }
                    }
                    estDao.upsertEstimationState(
                        EstimationStateEntity(
                            id = 1,
                            modelVersion = EstimationEngine.MODEL_VERSION,
                            lastRunAtMs = nowMs,
                            lastTrigger = reason,
                            status = EstimationStatuses.INSUFFICIENT_BASELINE,
                            rowsWritten = netRowsWritten,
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
                        rowsWritten = netRowsWritten,
                        changedApps = 0,
                        note = "Insufficient measured baseline (${profileSet.baselineDistinctDays} day(s), ${"%.2f".format(profileSet.weightedFgHours)}h weighted fg); recovered $netRowsWritten OS network row(s)$sealedNote."
                    )
                    return@runExclusiveMaintenance EstimationRunOutcome(
                        status = EstimationStatuses.INSUFFICIENT_BASELINE,
                        rowsWritten = netRowsWritten,
                        appsProfiled = 0,
                        changedAppsCount = 0,
                        deviceProfileChanged = false,
                        durationMs = dur,
                        trigger = reason,
                        message = if (netRowsWritten > 0) {
                            "Insufficient battery baseline; recovered $netRowsWritten OS network row(s) into H$sealedNote."
                        } else {
                            "Insufficient measured baseline; Full mode shows recovered screen time only$sealedNote."
                        }
                    )
                }

                val oldAppProfiles = estDao.getAllAppProfilesSync().associateBy { it.packageName }
                val oldDevProfile = estDao.getDeviceProfileSync()
                val deviceChanged = effectiveForceFull ||
                    EstimationEngine.hasDeviceProfileChangedMeaningfully(oldDevProfile, profileSet.deviceProfile, config)

                val changedPackages = profileSet.appProfiles.values.filter { newP ->
                    effectiveForceFull || EstimationEngine.hasAppProfileChangedMeaningfully(oldAppProfiles[newP.packageName], newP, config)
                }.map { it.packageName }.toSet()

                val existingEstCount = estDao.countEstimatedHourlyApps() + estDao.countEstimatedHourlyDevices()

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

                val measuredWifiHours = measuredWifiRxHours intersect measuredWifiTxHours
                val measuredMobileHours = measuredMobileRxHours intersect measuredMobileTxHours

                val currentFingerprint = computeInputFingerprint(
                    deviceProfileFingerprint = profileSet.deviceProfile.fingerprint,
                    appProfiles = profileSet.appProfiles,
                    recoveredApps = recoveredApps,
                    recoveredDevs = recoveredDevs,
                    measuredWifiHours = measuredWifiHours,
                    measuredMobileHours = measuredMobileHours,
                    measuredDevOnByHour = measuredDevOnByHour,
                    measuredAppSumByHour = measuredAppSumByHour,
                    measuredWifiRxHours = measuredWifiRxHours,
                    measuredWifiTxHours = measuredWifiTxHours,
                    measuredMobileRxHours = measuredMobileRxHours,
                    measuredMobileTxHours = measuredMobileTxHours
                )

                val hasMissingNetInMeasuredWindow = osNetworkHistoryProvider != null && measuredDevs.any { dev ->
                    val h = dev.hourStartEpoch
                    !dev.isSealed && h >= sealedUntilMs && isMissingAnyNetField(h)
                }
                val noRecovered = recoveredApps.isEmpty() && recoveredDevs.isEmpty() && !hasMissingNetInMeasuredWindow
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

                // Recover genuine OS historical network totals for ANY unsealed hour missing at least one RX/TX field
                val osNetworkByHour = fetchOsNetworkByHour(targetHours)
                val osNetworkMap = if (osNetworkByHour.isEmpty() && osNetworkProvider != null) {
                    fetchOsNetworkByAppHourFallback(
                        recoveredApps = recoveredApps,
                        sealedUntilMs = sealedUntilMs,
                        isMissingAnyNetField = ::isMissingAnyNetField,
                        startWall = startWall
                    )
                } else emptyMap()

                // Estimate battery metrics deterministically; network totals come strictly from OS recovery above.
                val unsealedRecApps = recoveredApps.filter { !it.isSealed && it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
                val unsealedRecDevs = recoveredDevs.filter { !it.isSealed && it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
                val result = EstimationEngine.estimateRecoveredHours(
                    profileSet = profileSet,
                    recoveredApps = unsealedRecApps,
                    recoveredDevices = unsealedRecDevs,
                    osNetworkByAppHour = osNetworkMap,
                    osNetworkByHour = osNetworkByHour,
                    packageCategories = pkgCategories,
                    packageUids = pkgUids,
                    measuredHourEpochs = measuredHourEpochs,
                    nowMs = nowMs,
                    config = config,
                    measuredWifiHours = measuredWifiHours,
                    measuredMobileHours = measuredMobileHours,
                    measuredDeviceOnByHour = measuredDevOnByHour,
                    measuredAppSumByHour = measuredAppSumByHour,
                    measuredWifiRxHours = measuredWifiRxHours,
                    measuredWifiTxHours = measuredWifiTxHours,
                    measuredMobileRxHours = measuredMobileRxHours,
                    measuredMobileTxHours = measuredMobileTxHours,
                    measuredAppNetByKey = measuredAppNetByKey
                )

                // Upsert profiles first
                estDao.upsertAppProfiles(profileSet.appProfiles.values.toList())
                estDao.upsertDeviceProfile(profileSet.deviceProfile)

                val unsealedResultApps = result.appRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
                val unsealedResultDevs = result.deviceRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
                val unsealedResultTbApps = result.tbAppRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
                val unsealedResultTbDevs = result.tbDeviceRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }

                val appsByDate = unsealedResultApps.groupBy { it.localDate }
                val devsByDate = unsealedResultDevs.groupBy { it.localDate }
                val tbAppsByDate = unsealedResultTbApps.groupBy { it.localDate }
                val tbDevsByDate = unsealedResultTbDevs.groupBy { it.localDate }
                val dailiesByDate: Map<String, EstimatedDailyEntity> = result.dailyRows.associateBy { it.localDate }

                val allRecoveredDates = (appsByDate.keys + devsByDate.keys).sorted()
                val existingDates = estDao.getAllEstimatedDailySync().map { it.localDate }.toSet()
                val orphanedDates = (existingDates - allRecoveredDates.toSet())
                    .filter { it >= sealedDateBoundary }
                val writableDates = allRecoveredDates
                    .filter { it >= sealedDateBoundary }

                var rowsWritten = 0
                var timedOut = false

                // Remove unsealed orphaned estimated dates that no longer have recovered data
                for (orphan in orphanedDates) {
                    db.withTransaction {
                        estDao.replaceUnsealedDayEstimates(
                            localDate = orphan,
                            sealedUntilMs = sealedUntilMs,
                            protectedHourEpochs = protectedHourEpochs,
                            preserveExistingDailyRow = orphan in protectedDatesWithSealedRows,
                            appRows = emptyList(),
                            deviceRows = emptyList(),
                            dailyRow = null,
                            tbAppRows = emptyList(),
                            tbDeviceRows = emptyList()
                        )
                    }
                }

                // Atomic per-day REPLACE transactions for unsealed dates/hours only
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
                    val preserveDaily = date in protectedDatesWithSealedRows
                    db.withTransaction {
                        estDao.replaceUnsealedDayEstimates(
                            localDate = date,
                            sealedUntilMs = sealedUntilMs,
                            protectedHourEpochs = protectedHourEpochs,
                            preserveExistingDailyRow = preserveDaily,
                            appRows = dApps,
                            deviceRows = dDevs,
                            dailyRow = dDaily,
                            tbAppRows = dTbApps,
                            tbDeviceRows = dTbDevs
                        )
                    }
                    rowsWritten += dApps.size + dDevs.size + dTbApps.size + dTbDevs.size + (if (dDaily != null && !preserveDaily) 1 else 0)
                }

                // Sync recovered OS network bytes and estimated battery metrics directly into unsealed H rows.
                syncEstimatesAndNetworkIntoRecoveredTables(
                    recDao = recDao,
                    sealedUntilMs = sealedUntilMs,
                    protectedHourEpochs = protectedHourEpochs,
                    estApps = unsealedResultApps,
                    estDevs = unsealedResultDevs,
                    nowMs = nowMs
                )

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
                    "Updated $rowsWritten row(s) (${profileSet.appProfiles.size} apps)$sealedNote; continuing remaining days next run."
                } else {
                    "Estimated $rowsWritten row(s) across ${writableDates.size} unsealed day(s) (${profileSet.appProfiles.size} apps profiled)$sealedNote."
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

    private suspend fun fetchOsNetworkByHour(targetHours: Set<Long>): Map<Long, OsNetworkHourSnapshot> {
        val provider = osNetworkHistoryProvider ?: return emptyMap()
        if (targetHours.isEmpty()) return emptyMap()
        val minH = targetHours.minOrNull() ?: return emptyMap()
        val maxH = targetHours.maxOrNull() ?: return emptyMap()
        val maxEnd = maxH + ScreenTimeReconciler.hourLengthMs(maxH)
        return try {
            provider.invoke(minH, maxEnd, targetHours)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private suspend fun fetchOsNetworkByAppHourFallback(
        recoveredApps: List<RecoveredHourlyAppScreenEntity>,
        sealedUntilMs: Long,
        isMissingAnyNetField: (Long) -> Boolean,
        startWall: Long
    ): Map<Pair<String, Long>, OsNetworkHourBytes> {
        val provider = osNetworkProvider ?: return emptyMap()
        val out = mutableMapOf<Pair<String, Long>, OsNetworkHourBytes>()
        for (r in recoveredApps) {
            if (r.isSealed || r.hourStartEpoch < sealedUntilMs) continue
            if (!isMissingAnyNetField(r.hourStartEpoch)) continue
            if (System.currentTimeMillis() - startWall > timeBudgetMs / 2) break
            val osBytes = try {
                provider.invoke(
                    r.packageName,
                    r.hourStartEpoch,
                    r.hourStartEpoch + ScreenTimeReconciler.hourLengthMs(r.hourStartEpoch)
                )
            } catch (_: Exception) {
                null
            }
            if (osBytes != null && osBytes.hasAnyValue) {
                out[r.packageName to r.hourStartEpoch] = osBytes
            }
        }
        return out
    }

    /**
     * Synchronizes recovered OS network bytes and estimated battery metrics directly into
     * unsealed H tables (`recovered_hourly_app_screen` / `recovered_hourly_device_screen`),
     * preserving screen durations, sessions, and sealed rows immutably.
     */
    private suspend fun syncEstimatesAndNetworkIntoRecoveredTables(
        recDao: com.example.data.db.RecoveredScreenDao,
        sealedUntilMs: Long,
        protectedHourEpochs: Set<Long> = emptySet(),
        estApps: List<com.example.data.db.EstimatedHourlyAppEntity>,
        estDevs: List<com.example.data.db.EstimatedHourlyDeviceEntity>,
        nowMs: Long
    ): Int {
        val touchedHours = (estApps.map { it.hourStartEpoch } + estDevs.map { it.hourStartEpoch })
            .filter { it >= sealedUntilMs && it !in protectedHourEpochs }
        if (touchedHours.isEmpty()) return 0
        val minH = touchedHours.minOrNull() ?: return 0
        val maxH = touchedHours.maxOrNull() ?: return 0

        var synced = 0
        db.withTransaction {
            val existingApps = recDao.getRecoveredHourlyAppsInEpochRangeSync(minH, maxH)
                .associateBy { it.packageName to it.hourStartEpoch }
            val existingDevs = recDao.getRecoveredHourlyDeviceInEpochRangeSync(minH, maxH)
                .associateBy { it.hourStartEpoch }

            val appsToUpsert = mutableListOf<RecoveredHourlyAppScreenEntity>()
            for (est in estApps) {
                if (est.hourStartEpoch < sealedUntilMs || est.hourStartEpoch in protectedHourEpochs) continue
                val ex = existingApps[est.packageName to est.hourStartEpoch]
                if (ex?.isSealed == true) continue
                val hasEstBattery = est.attributedMah != null || est.attributedEnergyJ != null
                if (ex != null) {
                    appsToUpsert.add(
                        ex.copy(
                            onBatteryForegroundMs = if (hasEstBattery) est.onBatteryForegroundMs else ex.onBatteryForegroundMs,
                            chargingForegroundMs = if (hasEstBattery) est.chargingForegroundMs else ex.chargingForegroundMs,
                            launchCount = if (hasEstBattery) est.launchCount else ex.launchCount,
                            attributedMah = est.attributedMah ?: ex.attributedMah,
                            attributedEnergyJ = est.attributedEnergyJ ?: ex.attributedEnergyJ,
                            wifiRxBytes = est.wifiRxBytes ?: ex.wifiRxBytes,
                            wifiTxBytes = est.wifiTxBytes ?: ex.wifiTxBytes,
                            mobileRxBytes = est.mobileRxBytes ?: ex.mobileRxBytes,
                            mobileTxBytes = est.mobileTxBytes ?: ex.mobileTxBytes,
                            measurementQuality = if (hasEstBattery) MeasurementQuality.RECOVERY_ESTIMATED else ex.measurementQuality,
                            confidence = if (hasEstBattery) est.confidence else ex.confidence,
                            sourceTier = if (hasEstBattery) est.sourceTier else ex.sourceTier,
                            updatedAtMs = nowMs
                        )
                    )
                } else {
                    val hasNet = est.wifiRxBytes != null || est.wifiTxBytes != null ||
                        est.mobileRxBytes != null || est.mobileTxBytes != null
                    if (hasNet || hasEstBattery) {
                        appsToUpsert.add(
                            RecoveredHourlyAppScreenEntity(
                                packageName = est.packageName,
                                hourStartEpoch = est.hourStartEpoch,
                                localDate = est.localDate,
                                year = est.year,
                                month = est.month,
                                dayOfMonth = est.dayOfMonth,
                                hourOfDay = est.hourOfDay,
                                totalForegroundMs = est.totalForegroundMs,
                                onBatteryForegroundMs = est.onBatteryForegroundMs,
                                chargingForegroundMs = est.chargingForegroundMs,
                                sessionCount = est.sessionCount,
                                launchCount = est.launchCount,
                                attributedMah = est.attributedMah,
                                attributedEnergyJ = est.attributedEnergyJ,
                                wifiRxBytes = est.wifiRxBytes,
                                wifiTxBytes = est.wifiTxBytes,
                                mobileRxBytes = est.mobileRxBytes,
                                mobileTxBytes = est.mobileTxBytes,
                                measurementQuality = if (hasEstBattery) MeasurementQuality.RECOVERY_ESTIMATED else MeasurementQuality.RECOVERED,
                                isSealed = false,
                                confidence = est.confidence,
                                sourceTier = est.sourceTier,
                                updatedAtMs = nowMs
                            )
                        )
                    }
                }
            }

            val devsToUpsert = mutableListOf<RecoveredHourlyDeviceScreenEntity>()
            for (est in estDevs) {
                if (est.hourStartEpoch < sealedUntilMs || est.hourStartEpoch in protectedHourEpochs) continue
                val ex = existingDevs[est.hourStartEpoch]
                if (ex?.isSealed == true) continue
                val hasEstBattery = est.wholeDeviceDischargeMah != null || est.screenOffDischargeMah != null || est.totalEnergyJ != null
                if (ex != null) {
                    devsToUpsert.add(
                        ex.copy(
                            wholeDeviceDischargeMah = est.wholeDeviceDischargeMah ?: ex.wholeDeviceDischargeMah,
                            screenOnDischargeMah = est.screenOnDischargeMah ?: ex.screenOnDischargeMah,
                            screenOffDischargeMah = est.screenOffDischargeMah ?: ex.screenOffDischargeMah,
                            appAttributedMah = est.appAttributedMah ?: ex.appAttributedMah,
                            unallocatedMah = est.unallocatedMah ?: ex.unallocatedMah,
                            reconciliationAdjustmentMah = est.reconciliationAdjustmentMah ?: ex.reconciliationAdjustmentMah,
                            totalEnergyJ = est.totalEnergyJ ?: ex.totalEnergyJ,
                            screenOffEnergyJ = est.screenOffEnergyJ ?: ex.screenOffEnergyJ,
                            wifiRxBytes = est.wifiRxBytes ?: ex.wifiRxBytes,
                            wifiTxBytes = est.wifiTxBytes ?: ex.wifiTxBytes,
                            mobileRxBytes = est.mobileRxBytes ?: ex.mobileRxBytes,
                            mobileTxBytes = est.mobileTxBytes ?: ex.mobileTxBytes,
                            quality = if (hasEstBattery) MeasurementQuality.RECOVERY_ESTIMATED else ex.quality,
                            confidence = if (hasEstBattery) est.confidence else ex.confidence,
                            updatedAtMs = nowMs
                        )
                    )
                } else {
                    val hasNet = est.wifiRxBytes != null || est.wifiTxBytes != null ||
                        est.mobileRxBytes != null || est.mobileTxBytes != null
                    if (hasNet || hasEstBattery) {
                        devsToUpsert.add(
                            RecoveredHourlyDeviceScreenEntity(
                                hourStartEpoch = est.hourStartEpoch,
                                localDate = est.localDate,
                                year = est.year,
                                month = est.month,
                                dayOfMonth = est.dayOfMonth,
                                hourOfDay = est.hourOfDay,
                                screenOnMs = est.screenOnMs,
                                screenOffMs = est.screenOffMs,
                                wholeDeviceDischargeMah = est.wholeDeviceDischargeMah,
                                screenOnDischargeMah = est.screenOnDischargeMah,
                                screenOffDischargeMah = est.screenOffDischargeMah,
                                appAttributedMah = est.appAttributedMah,
                                unallocatedMah = est.unallocatedMah,
                                reconciliationAdjustmentMah = est.reconciliationAdjustmentMah,
                                totalEnergyJ = est.totalEnergyJ,
                                screenOffEnergyJ = est.screenOffEnergyJ,
                                wifiRxBytes = est.wifiRxBytes,
                                wifiTxBytes = est.wifiTxBytes,
                                mobileRxBytes = est.mobileRxBytes,
                                mobileTxBytes = est.mobileTxBytes,
                                quality = if (hasEstBattery) MeasurementQuality.RECOVERY_ESTIMATED else MeasurementQuality.RECOVERED,
                                isSealed = false,
                                osScreenOnMs = 0L,
                                confidence = est.confidence,
                                updatedAtMs = nowMs
                            )
                        )
                    }
                }
            }

            if (appsToUpsert.isNotEmpty()) {
                recDao.upsertRecoveredHourlyApps(appsToUpsert)
                synced += appsToUpsert.size
            }
            if (devsToUpsert.isNotEmpty()) {
                recDao.upsertRecoveredHourlyDevices(devsToUpsert)
                synced += devsToUpsert.size
            }
        }
        return synced
    }

    private fun computeInputFingerprint(
        deviceProfileFingerprint: String,
        appProfiles: Map<String, com.example.data.db.AppEstimationProfileEntity>,
        recoveredApps: List<com.example.data.db.RecoveredHourlyAppScreenEntity>,
        recoveredDevs: List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>,
        measuredWifiHours: Set<Long>,
        measuredMobileHours: Set<Long>,
        measuredDevOnByHour: Map<Long, Long>,
        measuredAppSumByHour: Map<Long, Long>,
        measuredWifiRxHours: Set<Long> = measuredWifiHours,
        measuredWifiTxHours: Set<Long> = measuredWifiHours,
        measuredMobileRxHours: Set<Long> = measuredMobileHours,
        measuredMobileTxHours: Set<Long> = measuredMobileHours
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
                .append(':').append(r.totalForegroundMs).append(':').append(r.sessionCount).append(';')
        }
        sb.append('|')
        recoveredDevs.sortedBy { it.hourStartEpoch }.forEach { d ->
            sb.append("rd=").append(d.hourStartEpoch).append(':').append(d.screenOnMs)
                .append(':').append(d.screenOffMs).append(':').append(d.osScreenOnMs).append(';')
        }
        sb.append('|')
        val netHours = (measuredWifiRxHours + measuredWifiTxHours + measuredMobileRxHours + measuredMobileTxHours).sorted()
        for (h in netHours) {
            sb.append("mn=").append(h).append(':')
                .append(if (h in measuredWifiRxHours) '1' else '0')
                .append(if (h in measuredWifiTxHours) '1' else '0')
                .append(if (h in measuredMobileRxHours) '1' else '0')
                .append(if (h in measuredMobileTxHours) '1' else '0').append(';')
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
