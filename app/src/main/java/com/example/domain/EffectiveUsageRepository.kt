package com.example.domain

import com.example.data.db.AppDailyRecordRow
import com.example.data.db.AppUsageSummaryRow
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimationDao
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.RecoveredScreenDao
import com.example.data.db.TrueBatteryDao
import com.example.data.db.TrueBatteryHourlyAppEntity
import com.example.data.db.TrueBatteryHourlyDeviceEntity
import com.example.data.db.UsageDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn

/**
 * Unified Full/Complete mode data repository.
 *
 * - Complete mode: returns the exact measured DAO streams with zero mutation.
 * - Full mode: reconciles derived estimated rows with raw recovered screen-time rows per
 *   `(packageName, hourStartEpoch)` / `(hourStartEpoch)` / `(localDate)` so Full mode totals
 *   always include recovered screen time even when estimation tables are empty, stale, or partial,
 *   then merges with measured rows on Dispatchers.Default. Never invents battery/energy/network.
 */
class EffectiveUsageRepository(
    private val usageDao: UsageDao,
    private val estimationDao: EstimationDao,
    private val trueBatteryDao: TrueBatteryDao,
    private val screenTimeRepository: ScreenTimeRepository,
    private val recoveredScreenDao: RecoveredScreenDao? = null
) {
    private val modeFlow = screenTimeRepository.displayModeFlow

    private val confidenceByPkgFlow: Flow<Map<String, Double>> =
        estimationDao.observeAllAppProfiles()
            .combine(modeFlow) { profiles, mode ->
                if (mode == ScreenTimeDisplayMode.COMPLETE) emptyMap()
                else profiles.associate { it.packageName to it.confidence }
            }
            .distinctUntilChanged()

    private fun buildMetadataMap(
        measured: List<AppUsageSummaryRow>,
        estimated: List<AppUsageSummaryRow>
    ): Map<String, Pair<String?, Boolean?>> {
        val map = mutableMapOf<String, Pair<String?, Boolean?>>()
        for (r in estimated) map[r.packageName] = r.appName to r.isSystemApp
        for (r in measured) {
            val prev = map[r.packageName]
            map[r.packageName] = (r.appName ?: prev?.first) to (r.isSystemApp ?: prev?.second)
        }
        return map
    }

    private fun combineEstimatedAndRecoveredApps(
        measured: List<AppUsageSummaryRow>,
        estSummary: List<AppUsageSummaryRow>,
        estHourly: List<com.example.data.db.EstimatedHourlyAppEntity>,
        recHourly: List<com.example.data.db.RecoveredHourlyAppScreenEntity>,
        mode: ScreenTimeDisplayMode
    ): List<AppUsageSummaryRow> {
        if (mode == ScreenTimeDisplayMode.COMPLETE) return emptyList()
        if (recHourly.isEmpty()) return estSummary
        val reconciled = UsageSummaryMerger.reconcileEstimatedHourlyAppsWithRecovered(estHourly, recHourly)
        return UsageSummaryMerger.aggregateEstimatedHourlyAppsToSummaryRows(
            rows = reconciled,
            metadataByPkg = buildMetadataMap(measured, estSummary)
        )
    }

    fun observeEffectiveAppUsageSummaryInRange(
        startDate: String,
        endDate: String
    ): Flow<List<EffectiveAppUsageSummary>> {
        val recFlow = recoveredScreenDao?.observeRecoveredHourlyAppsInRange(startDate, endDate) ?: flowOf(emptyList())
        val estHourlyFlow = if (recoveredScreenDao != null) {
            estimationDao.observeEstimatedHourlyAppsInRange(startDate, endDate)
        } else flowOf(emptyList())
        return combine(
            usageDao.observeAppUsageSummaryInRange(startDate, endDate),
            usageDao.observeHourlyAppAggregatesInRange(startDate, endDate),
            estimationDao.observeAppUsageSummaryInRange(startDate, endDate),
            estHourlyFlow,
            recFlow,
            modeFlow,
            confidenceByPkgFlow
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val m = values[0] as List<AppUsageSummaryRow>
            @Suppress("UNCHECKED_CAST")
            val mHourly = values[1] as List<HourlyAppAggregateEntity>
            @Suppress("UNCHECKED_CAST")
            val eSummary = values[2] as List<AppUsageSummaryRow>
            @Suppress("UNCHECKED_CAST")
            val eHourly = values[3] as List<com.example.data.db.EstimatedHourlyAppEntity>
            @Suppress("UNCHECKED_CAST")
            val rHourly = values[4] as List<com.example.data.db.RecoveredHourlyAppScreenEntity>
            val mode = values[5] as ScreenTimeDisplayMode
            @Suppress("UNCHECKED_CAST")
            val conf = values[6] as Map<String, Double>
            val reconciledEstHourly = if (mode == ScreenTimeDisplayMode.COMPLETE) emptyList()
            else UsageSummaryMerger.reconcileEstimatedHourlyAppsWithRecovered(eHourly, rHourly)
            val effEst = combineEstimatedAndRecoveredApps(m, eSummary, eHourly, rHourly, mode)
            val merged = UsageSummaryMerger.mergeAppSummaries(m, effEst, mode, conf)
            UsageSummaryMerger.applyHourlyNetworkToAppSummaries(merged, mHourly, reconciledEstHourly, mode)
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeAppUsageSummaryInRange(
        startDate: String,
        endDate: String
    ): Flow<List<AppUsageSummaryRow>> {
        val recFlow = recoveredScreenDao?.observeRecoveredHourlyAppsInRange(startDate, endDate) ?: flowOf(emptyList())
        val estHourlyFlow = if (recoveredScreenDao != null) {
            estimationDao.observeEstimatedHourlyAppsInRange(startDate, endDate)
        } else flowOf(emptyList())
        return combine(
            usageDao.observeAppUsageSummaryInRange(startDate, endDate),
            usageDao.observeHourlyAppAggregatesInRange(startDate, endDate),
            estimationDao.observeAppUsageSummaryInRange(startDate, endDate),
            estHourlyFlow,
            recFlow,
            modeFlow
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val m = values[0] as List<AppUsageSummaryRow>
            @Suppress("UNCHECKED_CAST")
            val mHourly = values[1] as List<HourlyAppAggregateEntity>
            @Suppress("UNCHECKED_CAST")
            val eSummary = values[2] as List<AppUsageSummaryRow>
            @Suppress("UNCHECKED_CAST")
            val eHourly = values[3] as List<com.example.data.db.EstimatedHourlyAppEntity>
            @Suppress("UNCHECKED_CAST")
            val rHourly = values[4] as List<com.example.data.db.RecoveredHourlyAppScreenEntity>
            val mode = values[5] as ScreenTimeDisplayMode
            val reconciledEstHourly = if (mode == ScreenTimeDisplayMode.COMPLETE) emptyList()
            else UsageSummaryMerger.reconcileEstimatedHourlyAppsWithRecovered(eHourly, rHourly)
            val effEst = combineEstimatedAndRecoveredApps(m, eSummary, eHourly, rHourly, mode)
            val merged = UsageSummaryMerger.mergeAppSummaries(m, effEst, mode)
            UsageSummaryMerger.applyHourlyNetworkToAppSummaries(merged, mHourly, reconciledEstHourly, mode)
                .map { it.row }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeAppUsageSummaryByEpochRange(
        startHourEpoch: Long,
        endHourEpoch: Long
    ): Flow<List<AppUsageSummaryRow>> {
        val recFlow = recoveredScreenDao?.observeRecoveredHourlyAppsInEpochRange(startHourEpoch, endHourEpoch) ?: flowOf(emptyList())
        val estHourlyFlow = if (recoveredScreenDao != null) {
            estimationDao.observeEstimatedHourlyAppsInEpochRange(startHourEpoch, endHourEpoch)
        } else flowOf(emptyList())
        return combine(
            usageDao.observeAppUsageSummaryByEpochRange(startHourEpoch, endHourEpoch),
            usageDao.observeHourlyAppAggregatesInEpochRange(startHourEpoch, endHourEpoch),
            estimationDao.observeAppUsageSummaryByEpochRange(startHourEpoch, endHourEpoch),
            estHourlyFlow,
            recFlow,
            modeFlow
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val m = values[0] as List<AppUsageSummaryRow>
            @Suppress("UNCHECKED_CAST")
            val mHourly = values[1] as List<HourlyAppAggregateEntity>
            @Suppress("UNCHECKED_CAST")
            val eSummary = values[2] as List<AppUsageSummaryRow>
            @Suppress("UNCHECKED_CAST")
            val eHourly = values[3] as List<com.example.data.db.EstimatedHourlyAppEntity>
            @Suppress("UNCHECKED_CAST")
            val rHourly = values[4] as List<com.example.data.db.RecoveredHourlyAppScreenEntity>
            val mode = values[5] as ScreenTimeDisplayMode
            val reconciledEstHourly = if (mode == ScreenTimeDisplayMode.COMPLETE) emptyList()
            else UsageSummaryMerger.reconcileEstimatedHourlyAppsWithRecovered(eHourly, rHourly)
            val effEst = combineEstimatedAndRecoveredApps(m, eSummary, eHourly, rHourly, mode)
            val merged = UsageSummaryMerger.mergeAppSummaries(m, effEst, mode)
            UsageSummaryMerger.applyHourlyNetworkToAppSummaries(merged, mHourly, reconciledEstHourly, mode)
                .map { it.row }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeAllTimeAppUsageSummary(): Flow<List<AppUsageSummaryRow>> {
        val recFlow = recoveredScreenDao?.observeAllRecoveredHourlyApps() ?: flowOf(emptyList())
        val estHourlyFlow = if (recoveredScreenDao != null) {
            estimationDao.observeAllEstimatedHourlyApps()
        } else flowOf(emptyList())
        return combine(
            usageDao.observeAllTimeAppUsageSummary(),
            usageDao.observeAllHourlyAppAggregates(),
            estimationDao.observeAllTimeAppUsageSummary(),
            estHourlyFlow,
            recFlow,
            modeFlow
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val m = values[0] as List<AppUsageSummaryRow>
            @Suppress("UNCHECKED_CAST")
            val mHourly = values[1] as List<HourlyAppAggregateEntity>
            @Suppress("UNCHECKED_CAST")
            val eSummary = values[2] as List<AppUsageSummaryRow>
            @Suppress("UNCHECKED_CAST")
            val eHourly = values[3] as List<com.example.data.db.EstimatedHourlyAppEntity>
            @Suppress("UNCHECKED_CAST")
            val rHourly = values[4] as List<com.example.data.db.RecoveredHourlyAppScreenEntity>
            val mode = values[5] as ScreenTimeDisplayMode
            val reconciledEstHourly = if (mode == ScreenTimeDisplayMode.COMPLETE) emptyList()
            else UsageSummaryMerger.reconcileEstimatedHourlyAppsWithRecovered(eHourly, rHourly)
            val effEst = combineEstimatedAndRecoveredApps(m, eSummary, eHourly, rHourly, mode)
            val merged = UsageSummaryMerger.mergeAppSummaries(m, effEst, mode)
            UsageSummaryMerger.applyHourlyNetworkToAppSummaries(merged, mHourly, reconciledEstHourly, mode)
                .map { it.row }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeAllAppDailyRecords(): Flow<List<AppDailyRecordRow>> {
        val recFlow = recoveredScreenDao?.observeAllRecoveredHourlyApps() ?: flowOf(emptyList())
        val estHourlyFlow = if (recoveredScreenDao != null) {
            estimationDao.observeAllEstimatedHourlyApps()
        } else flowOf(emptyList())
        return combine(
            usageDao.observeAllAppDailyRecords(),
            usageDao.observeAllHourlyAppAggregates(),
            estimationDao.observeAllAppDailyRecords(),
            estHourlyFlow,
            recFlow,
            modeFlow
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val m = values[0] as List<AppDailyRecordRow>
            @Suppress("UNCHECKED_CAST")
            val mHourly = values[1] as List<HourlyAppAggregateEntity>
            @Suppress("UNCHECKED_CAST")
            val eDaily = values[2] as List<AppDailyRecordRow>
            @Suppress("UNCHECKED_CAST")
            val eHourly = values[3] as List<com.example.data.db.EstimatedHourlyAppEntity>
            @Suppress("UNCHECKED_CAST")
            val rHourly = values[4] as List<com.example.data.db.RecoveredHourlyAppScreenEntity>
            val mode = values[5] as ScreenTimeDisplayMode
            if (mode == ScreenTimeDisplayMode.COMPLETE) {
                m
            } else {
                val reconciled = if (rHourly.isEmpty()) eHourly
                else UsageSummaryMerger.reconcileEstimatedHourlyAppsWithRecovered(eHourly, rHourly)
                val merged = if (rHourly.isEmpty()) {
                    UsageSummaryMerger.mergeAppDailyRecords(m, eDaily, mode)
                } else {
                    val meta = mutableMapOf<String, Pair<String?, Boolean?>>()
                    for (r in eDaily) meta[r.packageName] = r.appName to r.isSystemApp
                    for (r in m) {
                        val prev = meta[r.packageName]
                        meta[r.packageName] = (r.appName ?: prev?.first) to (r.isSystemApp ?: prev?.second)
                    }
                    val effEst = UsageSummaryMerger.aggregateEstimatedHourlyAppsToDailyRecords(reconciled, meta)
                    UsageSummaryMerger.mergeAppDailyRecords(m, effEst, mode)
                }
                UsageSummaryMerger.applyHourlyNetworkToAppDailyRecords(merged, mHourly, reconciled, mode)
            }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeAppHourlyHistory(
        packageName: String,
        startDate: String,
        endDate: String
    ): Flow<List<HourlyAppAggregateEntity>> {
        val recFlow = recoveredScreenDao?.observeRecoveredHourlyAppsInRange(startDate, endDate) ?: flowOf(emptyList())
        return combine(
            usageDao.observeAppHourlyHistory(packageName, startDate, endDate),
            estimationDao.observeAppHourlyHistory(packageName, startDate, endDate),
            recFlow,
            modeFlow
        ) { m, e, rAll, mode ->
            val rPkg = if (mode == ScreenTimeDisplayMode.COMPLETE) emptyList() else rAll.filter { it.packageName == packageName }
            val reconciled = if (mode == ScreenTimeDisplayMode.COMPLETE) e else UsageSummaryMerger.reconcileEstimatedHourlyAppsWithRecovered(e, rPkg)
            UsageSummaryMerger.mergeHourlyAppEntities(m, reconciled, mode)
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeAppLifetimeHourlyHistory(packageName: String): Flow<List<HourlyAppAggregateEntity>> {
        val recFlow = recoveredScreenDao?.observeRecoveredHourlyAppsForPackage(packageName) ?: flowOf(emptyList())
        return combine(
            usageDao.observeAppLifetimeHourlyHistory(packageName),
            estimationDao.observeAppLifetimeHourlyHistory(packageName),
            recFlow,
            modeFlow
        ) { m, e, rPkg, mode ->
            val reconciled = if (mode == ScreenTimeDisplayMode.COMPLETE) e else UsageSummaryMerger.reconcileEstimatedHourlyAppsWithRecovered(e, rPkg)
            UsageSummaryMerger.mergeHourlyAppEntities(m, reconciled, mode)
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeHourlyDeviceAggregatesForDate(localDate: String): Flow<List<HourlyDeviceAggregateEntity>> {
        val recFlow = recoveredScreenDao?.observeRecoveredHourlyDeviceForDate(localDate) ?: flowOf(emptyList())
        return combine(
            usageDao.observeHourlyDeviceAggregatesForDate(localDate),
            estimationDao.observeEstimatedHourlyDevicesForDate(localDate),
            recFlow,
            modeFlow
        ) { m, e, r, mode ->
            val reconciled = if (mode == ScreenTimeDisplayMode.COMPLETE) e else UsageSummaryMerger.reconcileEstimatedHourlyDevicesWithRecovered(e, r)
            UsageSummaryMerger.mergeHourlyDeviceEntities(m, reconciled, mode)
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeAllHourlyDeviceAggregates(): Flow<List<HourlyDeviceAggregateEntity>> {
        val recFlow = recoveredScreenDao?.observeAllRecoveredHourlyDevice() ?: flowOf(emptyList())
        return combine(
            usageDao.observeAllHourlyDeviceAggregates(),
            estimationDao.observeAllEstimatedHourlyDevices(),
            recFlow,
            modeFlow
        ) { m, e, r, mode ->
            val reconciled = if (mode == ScreenTimeDisplayMode.COMPLETE) e else UsageSummaryMerger.reconcileEstimatedHourlyDevicesWithRecovered(e, r)
            UsageSummaryMerger.mergeHourlyDeviceEntities(m, reconciled, mode)
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeDailyAggregatesInRange(startDate: String, endDate: String): Flow<List<DailyAggregateEntity>> {
        val recFlow = recoveredScreenDao?.observeRecoveredDailyInRange(startDate, endDate) ?: flowOf(emptyList())
        val recHourlyFlow = recoveredScreenDao?.observeRecoveredHourlyDeviceInRange(startDate, endDate) ?: flowOf(emptyList())
        return combine(
            usageDao.observeDailyAggregatesInRange(startDate, endDate),
            estimationDao.observeEstimatedDailyInRange(startDate, endDate),
            recFlow,
            usageDao.observeHourlyDeviceAggregatesInRange(startDate, endDate),
            estimationDao.observeEstimatedHourlyDevicesInRange(startDate, endDate),
            recHourlyFlow,
            modeFlow
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val m = values[0] as List<DailyAggregateEntity>
            @Suppress("UNCHECKED_CAST")
            val e = values[1] as List<com.example.data.db.EstimatedDailyEntity>
            @Suppress("UNCHECKED_CAST")
            val r = values[2] as List<com.example.data.db.RecoveredDailyScreenEntity>
            @Suppress("UNCHECKED_CAST")
            val mHourly = values[3] as List<HourlyDeviceAggregateEntity>
            @Suppress("UNCHECKED_CAST")
            val eHourly = values[4] as List<com.example.data.db.EstimatedHourlyDeviceEntity>
            @Suppress("UNCHECKED_CAST")
            val rHourly = values[5] as List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>
            val mode = values[6] as ScreenTimeDisplayMode
            val reconciled = if (mode == ScreenTimeDisplayMode.COMPLETE) e else UsageSummaryMerger.reconcileEstimatedDailyWithRecovered(e, r)
            UsageSummaryMerger.mergeDailyEntitiesWithHourly(m, reconciled, mHourly, eHourly, rHourly, mode)
                .sortedByDescending { it.localDate }
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeAllDailyAggregatesFull(): Flow<List<DailyAggregateEntity>> {
        val recFlow = recoveredScreenDao?.observeAllRecoveredDaily() ?: flowOf(emptyList())
        val recHourlyFlow = recoveredScreenDao?.observeAllRecoveredHourlyDevice() ?: flowOf(emptyList())
        return combine(
            usageDao.observeAllDailyAggregatesFull(),
            estimationDao.observeAllEstimatedDaily(),
            recFlow,
            usageDao.observeAllHourlyDeviceAggregates(),
            estimationDao.observeAllEstimatedHourlyDevices(),
            recHourlyFlow,
            modeFlow
        ) { values ->
            @Suppress("UNCHECKED_CAST")
            val m = values[0] as List<DailyAggregateEntity>
            @Suppress("UNCHECKED_CAST")
            val e = values[1] as List<com.example.data.db.EstimatedDailyEntity>
            @Suppress("UNCHECKED_CAST")
            val r = values[2] as List<com.example.data.db.RecoveredDailyScreenEntity>
            @Suppress("UNCHECKED_CAST")
            val mHourly = values[3] as List<HourlyDeviceAggregateEntity>
            @Suppress("UNCHECKED_CAST")
            val eHourly = values[4] as List<com.example.data.db.EstimatedHourlyDeviceEntity>
            @Suppress("UNCHECKED_CAST")
            val rHourly = values[5] as List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>
            val mode = values[6] as ScreenTimeDisplayMode
            val reconciled = if (mode == ScreenTimeDisplayMode.COMPLETE) e else UsageSummaryMerger.reconcileEstimatedDailyWithRecovered(e, r)
            UsageSummaryMerger.mergeDailyEntitiesWithHourly(m, reconciled, mHourly, eHourly, rHourly, mode)
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

    fun observeTrueBatteryAppsInDateRange(
        startDate: String,
        endDate: String
    ): Flow<List<TrueBatteryHourlyAppEntity>> = combine(
        trueBatteryDao.observeHourlyAppsInDateRange(startDate, endDate),
        estimationDao.observeEstimatedTrueBatteryAppsInDateRange(startDate, endDate),
        modeFlow
    ) { m, e, mode ->
        UsageSummaryMerger.mergeTrueBatteryApps(m, e, mode)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeTrueBatteryAppsInEpochRange(
        startEpoch: Long,
        endEpoch: Long
    ): Flow<List<TrueBatteryHourlyAppEntity>> = combine(
        trueBatteryDao.observeHourlyAppsInEpochRange(startEpoch, endEpoch),
        estimationDao.observeEstimatedTrueBatteryAppsInEpochRange(startEpoch, endEpoch),
        modeFlow
    ) { m, e, mode ->
        UsageSummaryMerger.mergeTrueBatteryApps(m, e, mode)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeAllTrueBatteryApps(): Flow<List<TrueBatteryHourlyAppEntity>> = combine(
        trueBatteryDao.observeAllHourlyApps(),
        estimationDao.observeAllEstimatedTrueBatteryApps(),
        modeFlow
    ) { m, e, mode ->
        UsageSummaryMerger.mergeTrueBatteryApps(m, e, mode)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeTrueBatteryDevicesInDateRange(
        startDate: String,
        endDate: String
    ): Flow<List<TrueBatteryHourlyDeviceEntity>> = combine(
        trueBatteryDao.observeHourlyDevicesInDateRange(startDate, endDate),
        estimationDao.observeEstimatedTrueBatteryDevicesInDateRange(startDate, endDate),
        modeFlow
    ) { m, e, mode ->
        UsageSummaryMerger.mergeTrueBatteryDevices(m, e, mode)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeTrueBatteryDevicesInEpochRange(
        startEpoch: Long,
        endEpoch: Long
    ): Flow<List<TrueBatteryHourlyDeviceEntity>> = combine(
        trueBatteryDao.observeHourlyDevicesInEpochRange(startEpoch, endEpoch),
        estimationDao.observeEstimatedTrueBatteryDevicesInEpochRange(startEpoch, endEpoch),
        modeFlow
    ) { m, e, mode ->
        UsageSummaryMerger.mergeTrueBatteryDevices(m, e, mode)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeAllTrueBatteryDevices(): Flow<List<TrueBatteryHourlyDeviceEntity>> = combine(
        trueBatteryDao.observeAllHourlyDevices(),
        estimationDao.observeAllEstimatedTrueBatteryDevices(),
        modeFlow
    ) { m, e, mode ->
        UsageSummaryMerger.mergeTrueBatteryDevices(m, e, mode)
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeEstimatedMahByPackageInRange(
        startDate: String,
        endDate: String
    ): Flow<Map<String, Double>> = combine(
        estimationDao.observeAppUsageSummaryInRange(startDate, endDate),
        modeFlow
    ) { rows, mode ->
        if (mode == ScreenTimeDisplayMode.COMPLETE) emptyMap()
        else rows.mapNotNull { r -> r.attributedMah?.takeIf { it > 0.0 }?.let { r.packageName to it } }.toMap()
    }.distinctUntilChanged().flowOn(Dispatchers.Default)
}
