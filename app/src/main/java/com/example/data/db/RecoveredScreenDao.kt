package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan
import kotlinx.coroutines.flow.Flow

private const val REC_APP_SELECT = """
    id,
    packageName,
    hourStartEpoch,
    localDate,
    year,
    month,
    dayOfMonth,
    hourOfDay,
    recoveredForegroundMs AS totalForegroundMs,
    recoveredOnBatteryForegroundMs AS onBatteryForegroundMs,
    recoveredChargingForegroundMs AS chargingForegroundMs,
    recoveredSessionCount AS sessionCount,
    recoveredLaunchCount AS launchCount,
    recoveredAttributedMah AS attributedMah,
    recoveredAttributedEnergyJ AS attributedEnergyJ,
    recoveredWifiRxBytes AS wifiRxBytes,
    recoveredWifiTxBytes AS wifiTxBytes,
    recoveredMobileRxBytes AS mobileRxBytes,
    recoveredMobileTxBytes AS mobileTxBytes,
    CASE WHEN recoveredQuality != '' THEN recoveredQuality ELSE 'RECOVERED' END AS measurementQuality,
    isSealed,
    recoveredConfidence AS confidence,
    CASE WHEN recoveredSourceTier != '' THEN recoveredSourceTier ELSE 'RECOVERY_MODEL' END AS sourceTier,
    recoveredUpdatedAtMs AS updatedAtMs
"""

private const val REC_APP_PREDICATE = """
    (recoveredQuality != '' OR recoveredForegroundMs > 0 OR recoveredSessionCount > 0
     OR recoveredAttributedMah IS NOT NULL OR recoveredAttributedEnergyJ IS NOT NULL
     OR recoveredWifiRxBytes IS NOT NULL OR recoveredWifiTxBytes IS NOT NULL
     OR recoveredMobileRxBytes IS NOT NULL OR recoveredMobileTxBytes IS NOT NULL)
"""

private const val REC_DEV_SELECT = """
    hourStartEpoch,
    localDate,
    year,
    month,
    dayOfMonth,
    hourOfDay,
    recoveredScreenOnMs AS screenOnMs,
    recoveredScreenOffMs AS screenOffMs,
    recoveredWholeDeviceDischargeMah AS wholeDeviceDischargeMah,
    recoveredScreenOnDischargeMah AS screenOnDischargeMah,
    recoveredScreenOffDischargeMah AS screenOffDischargeMah,
    recoveredAppAttributedMah AS appAttributedMah,
    recoveredUnallocatedMah AS unallocatedMah,
    recoveredReconciliationAdjustmentMah AS reconciliationAdjustmentMah,
    recoveredTotalEnergyJ AS totalEnergyJ,
    recoveredScreenOffEnergyJ AS screenOffEnergyJ,
    recoveredWifiRxBytes AS wifiRxBytes,
    recoveredWifiTxBytes AS wifiTxBytes,
    recoveredMobileRxBytes AS mobileRxBytes,
    recoveredMobileTxBytes AS mobileTxBytes,
    CASE WHEN recoveredQuality != '' THEN recoveredQuality ELSE 'RECOVERED' END AS quality,
    isSealed,
    osScreenOnMs,
    recoveredConfidence AS confidence,
    recoveredUpdatedAtMs AS updatedAtMs
"""

private const val REC_DEV_PREDICATE = """
    (recoveredQuality != '' OR recoveredScreenOnMs > 0 OR recoveredScreenOffMs > 0
     OR recoveredWholeDeviceDischargeMah IS NOT NULL OR recoveredScreenOnDischargeMah IS NOT NULL
     OR recoveredScreenOffDischargeMah IS NOT NULL OR recoveredTotalEnergyJ IS NOT NULL
     OR recoveredWifiRxBytes IS NOT NULL OR recoveredWifiTxBytes IS NOT NULL
     OR recoveredMobileRxBytes IS NOT NULL OR recoveredMobileTxBytes IS NOT NULL)
"""

@Dao
interface RecoveredScreenDao {
    // --- Persistent Measured Coverage Ledger (survives 10d raw cleanup) ---
    @Query("SELECT * FROM measured_coverage_hours WHERE hourStartEpoch = :hourStart LIMIT 1")
    suspend fun getCoverageHour(hourStart: Long): MeasuredCoverageHourEntity?

    @Query("SELECT * FROM measured_coverage_hours WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch")
    suspend fun getCoverageHoursInEpochRange(startEpoch: Long, endEpoch: Long): List<MeasuredCoverageHourEntity>

    @Query("SELECT * FROM measured_coverage_hours ORDER BY hourStartEpoch ASC")
    suspend fun getAllCoverageHoursSync(): List<MeasuredCoverageHourEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCoverageHour(row: MeasuredCoverageHourEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCoverageHours(rows: List<MeasuredCoverageHourEntity>)

    @Transaction
    suspend fun mergeMeasuredCoverage(
        hourStartEpoch: Long,
        localDate: String,
        newAppSpans: List<TimeSpan>,
        newScreenOnSpans: List<TimeSpan>,
        updatedAtMs: Long
    ) {
        val existing = getCoverageHour(hourStartEpoch)
        val mergedAppCompact = if (newAppSpans.isNotEmpty()) {
            TimeIntervalUtils.mergeEncodedHourOffsets(
                hourStartEpoch,
                existing?.measuredAppIntervalsCompact.orEmpty(),
                newAppSpans
            )
        } else existing?.measuredAppIntervalsCompact.orEmpty()
        val mergedScreenCompact = if (newScreenOnSpans.isNotEmpty()) {
            TimeIntervalUtils.mergeEncodedHourOffsets(
                hourStartEpoch,
                existing?.measuredScreenIntervalsCompact.orEmpty(),
                newScreenOnSpans
            )
        } else existing?.measuredScreenIntervalsCompact.orEmpty()
        val appMs = TimeIntervalUtils.totalDurationMs(
            TimeIntervalUtils.decodeRelativeOffsets(hourStartEpoch, mergedAppCompact)
        )
        val screenMs = TimeIntervalUtils.totalDurationMs(
            TimeIntervalUtils.decodeRelativeOffsets(hourStartEpoch, mergedScreenCompact)
        )
        upsertCoverageHour(
            MeasuredCoverageHourEntity(
                hourStartEpoch = hourStartEpoch,
                localDate = localDate,
                measuredAppMs = maxOf(appMs, if (mergedAppCompact.isEmpty()) existing?.measuredAppMs ?: 0L else 0L),
                measuredScreenOnMs = maxOf(screenMs, if (mergedScreenCompact.isEmpty()) existing?.measuredScreenOnMs ?: 0L else 0L),
                measuredAppIntervalsCompact = mergedAppCompact,
                measuredScreenIntervalsCompact = mergedScreenCompact,
                hasMeasuredDeviceCoverage = (existing?.hasMeasuredDeviceCoverage == true) || screenMs > 0L,
                hasMeasuredAppCoverage = (existing?.hasMeasuredAppCoverage == true) || appMs > 0L,
                updatedAtMs = updatedAtMs,
                durationOnly = mergedScreenCompact.isEmpty() && (existing?.durationOnly == true)
            )
        )
    }

    @Query("SELECT COUNT(*) FROM measured_coverage_hours WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun countCoverageHoursInDateRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM measured_coverage_hours WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteCoverageHoursInDateRange(startDate: String, endDate: String): Int

    @Query(
        """
        UPDATE measured_coverage_hours
        SET measuredAppMs = 0,
            measuredAppIntervalsCompact = '',
            hasMeasuredAppCoverage = 0
        WHERE localDate BETWEEN :startDate AND :endDate
        """
    )
    suspend fun clearAppCoverageFieldsInDateRange(startDate: String, endDate: String): Int

    @Query(
        """
        UPDATE measured_coverage_hours
        SET measuredScreenOnMs = 0,
            measuredScreenIntervalsCompact = '',
            hasMeasuredDeviceCoverage = 0,
            durationOnly = 0
        WHERE localDate BETWEEN :startDate AND :endDate
        """
    )
    suspend fun clearDeviceCoverageFieldsInDateRange(startDate: String, endDate: String): Int

    @Query(
        """
        DELETE FROM measured_coverage_hours
        WHERE localDate BETWEEN :startDate AND :endDate
          AND hasMeasuredAppCoverage = 0
          AND hasMeasuredDeviceCoverage = 0
        """
    )
    suspend fun deleteEmptyCoverageHoursInDateRange(startDate: String, endDate: String): Int

    @Transaction
    suspend fun clearAppCoverageInDateRange(startDate: String, endDate: String): Int {
        val updated = clearAppCoverageFieldsInDateRange(startDate, endDate)
        deleteEmptyCoverageHoursInDateRange(startDate, endDate)
        return updated
    }

    @Transaction
    suspend fun clearDeviceCoverageInDateRange(startDate: String, endDate: String): Int {
        val updated = clearDeviceCoverageFieldsInDateRange(startDate, endDate)
        deleteEmptyCoverageHoursInDateRange(startDate, endDate)
        return updated
    }

    // --- Recovered Interval Coverage Ledger (enables true interval union H = (H_old ∪ R_new) \ M) ---
    @Query("SELECT * FROM recovered_coverage_hours WHERE hourStartEpoch = :hourStart LIMIT 1")
    suspend fun getRecoveredCoverageHour(hourStart: Long): RecoveredCoverageHourEntity?

    @Query("SELECT * FROM recovered_coverage_hours WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch")
    suspend fun getRecoveredCoverageHoursInEpochRange(startEpoch: Long, endEpoch: Long): List<RecoveredCoverageHourEntity>

    @Query("SELECT * FROM recovered_coverage_hours ORDER BY hourStartEpoch ASC")
    suspend fun getAllRecoveredCoverageHoursSync(): List<RecoveredCoverageHourEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveredCoverageHour(row: RecoveredCoverageHourEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveredCoverageHours(rows: List<RecoveredCoverageHourEntity>)

    @Query("DELETE FROM recovered_coverage_hours WHERE hourStartEpoch = :hourStart")
    suspend fun deleteRecoveredCoverageHour(hourStart: Long)

    @Query("DELETE FROM recovered_coverage_hours WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteRecoveredCoverageHoursInDateRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM recovered_coverage_hours")
    suspend fun deleteAllRecoveredCoverageHours(): Int

    @Query("SELECT * FROM recovered_app_coverage_hours WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch")
    suspend fun getRecoveredAppCoverageInEpochRange(startEpoch: Long, endEpoch: Long): List<RecoveredAppCoverageHourEntity>

    @Query("SELECT * FROM recovered_app_coverage_hours ORDER BY hourStartEpoch ASC")
    suspend fun getAllRecoveredAppCoverageSync(): List<RecoveredAppCoverageHourEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveredAppCoverage(rows: List<RecoveredAppCoverageHourEntity>)

    @Query("DELETE FROM recovered_app_coverage_hours WHERE packageName = :pkg AND hourStartEpoch = :hourStart")
    suspend fun deleteRecoveredAppCoverage(pkg: String, hourStart: Long)

    @Query("DELETE FROM recovered_app_coverage_hours WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteRecoveredAppCoverageInDateRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM recovered_app_coverage_hours")
    suspend fun deleteAllRecoveredAppCoverage(): Int

    // --- Unified Table Seal Queries (seals both M and H together atomically) ---
    @Query("UPDATE hourly_app_aggregates SET isSealed = 1, updatedAtMs = :updatedAtMs WHERE hourStartEpoch < :cutoffMs AND isSealed = 0")
    suspend fun sealRecoveredHourlyAppsBefore(cutoffMs: Long, updatedAtMs: Long): Int

    @Query("UPDATE hourly_device_aggregates SET isSealed = 1, updatedAtMs = :updatedAtMs WHERE hourStartEpoch < :cutoffMs AND isSealed = 0")
    suspend fun sealRecoveredHourlyDevicesBefore(cutoffMs: Long, updatedAtMs: Long): Int

    // --- Unified Recovered (H) Hourly App Queries on `hourly_app_aggregates` ---
    @Query("SELECT $REC_APP_SELECT FROM hourly_app_aggregates WHERE localDate = :localDate AND $REC_APP_PREDICATE")
    suspend fun getRecoveredHourlyAppsForDateSync(localDate: String): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT $REC_APP_SELECT FROM hourly_app_aggregates WHERE localDate BETWEEN :startDate AND :endDate AND $REC_APP_PREDICATE")
    fun observeRecoveredHourlyAppsInRange(startDate: String, endDate: String): Flow<List<RecoveredHourlyAppScreenEntity>>

    @Query("SELECT $REC_APP_SELECT FROM hourly_app_aggregates WHERE localDate BETWEEN :startDate AND :endDate AND $REC_APP_PREDICATE")
    suspend fun getRecoveredHourlyAppsInRangeSync(startDate: String, endDate: String): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT $REC_APP_SELECT FROM hourly_app_aggregates WHERE packageName = :pkg AND $REC_APP_PREDICATE ORDER BY hourStartEpoch ASC")
    fun observeRecoveredHourlyAppsForPackage(pkg: String): Flow<List<RecoveredHourlyAppScreenEntity>>

    @Query("SELECT $REC_APP_SELECT FROM hourly_app_aggregates WHERE packageName = :pkg AND $REC_APP_PREDICATE ORDER BY hourStartEpoch ASC")
    suspend fun getRecoveredHourlyAppsForPackageSync(pkg: String): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT $REC_APP_SELECT FROM hourly_app_aggregates WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch AND $REC_APP_PREDICATE ORDER BY hourStartEpoch ASC")
    suspend fun getRecoveredHourlyAppsInEpochRangeSync(startEpoch: Long, endEpoch: Long): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT $REC_APP_SELECT FROM hourly_app_aggregates WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch AND $REC_APP_PREDICATE ORDER BY hourStartEpoch ASC")
    fun observeRecoveredHourlyAppsInEpochRange(startEpoch: Long, endEpoch: Long): Flow<List<RecoveredHourlyAppScreenEntity>>

    @Query("SELECT $REC_APP_SELECT FROM hourly_app_aggregates WHERE $REC_APP_PREDICATE ORDER BY hourStartEpoch ASC")
    suspend fun getAllRecoveredHourlyAppsSync(): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT $REC_APP_SELECT FROM hourly_app_aggregates WHERE $REC_APP_PREDICATE")
    fun observeAllRecoveredHourlyApps(): Flow<List<RecoveredHourlyAppScreenEntity>>

    @Query("SELECT * FROM hourly_app_aggregates WHERE packageName = :pkg AND hourStartEpoch = :hourStart LIMIT 1")
    suspend fun findUnifiedAppRow(pkg: String, hourStart: Long): HourlyAppAggregateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUnifiedAppRow(row: HourlyAppAggregateEntity)

    @Transaction
    suspend fun upsertRecoveredHourlyApp(row: RecoveredHourlyAppScreenEntity) {
        val existing = findUnifiedAppRow(row.packageName, row.hourStartEpoch)
        if (existing != null && existing.isSealed) return
        val merged = if (existing != null) {
            // Strictly preserve all Measured (M) columns; update ONLY Recovered (H) columns
            existing.copy(
                isSealed = existing.isSealed || row.isSealed,
                recoveredForegroundMs = row.totalForegroundMs,
                recoveredOnBatteryForegroundMs = row.onBatteryForegroundMs,
                recoveredChargingForegroundMs = row.chargingForegroundMs,
                recoveredSessionCount = row.sessionCount,
                recoveredLaunchCount = row.launchCount,
                recoveredAttributedMah = row.attributedMah,
                recoveredAttributedEnergyJ = row.attributedEnergyJ,
                recoveredWifiRxBytes = row.wifiRxBytes,
                recoveredWifiTxBytes = row.wifiTxBytes,
                recoveredMobileRxBytes = row.mobileRxBytes,
                recoveredMobileTxBytes = row.mobileTxBytes,
                recoveredQuality = row.measurementQuality.ifEmpty { MeasurementQuality.RECOVERED },
                recoveredConfidence = row.confidence,
                recoveredSourceTier = row.sourceTier.ifEmpty { EstimationSourceTiers.RECOVERY_MODEL },
                recoveredUpdatedAtMs = row.updatedAtMs
            )
        } else {
            HourlyAppAggregateEntity(
                id = 0L,
                packageName = row.packageName,
                hourStartEpoch = row.hourStartEpoch,
                localDate = row.localDate,
                year = row.year,
                month = row.month,
                dayOfMonth = row.dayOfMonth,
                hourOfDay = row.hourOfDay,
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
                measurementQuality = MeasurementQuality.RECOVERY_ONLY,
                isSealed = row.isSealed,
                confidence = 0.0,
                sourceTier = MeasurementQuality.RECOVERY_ONLY,
                updatedAtMs = row.updatedAtMs,
                recoveredForegroundMs = row.totalForegroundMs,
                recoveredOnBatteryForegroundMs = row.onBatteryForegroundMs,
                recoveredChargingForegroundMs = row.chargingForegroundMs,
                recoveredSessionCount = row.sessionCount,
                recoveredLaunchCount = row.launchCount,
                recoveredAttributedMah = row.attributedMah,
                recoveredAttributedEnergyJ = row.attributedEnergyJ,
                recoveredWifiRxBytes = row.wifiRxBytes,
                recoveredWifiTxBytes = row.wifiTxBytes,
                recoveredMobileRxBytes = row.mobileRxBytes,
                recoveredMobileTxBytes = row.mobileTxBytes,
                recoveredQuality = row.measurementQuality.ifEmpty { MeasurementQuality.RECOVERED },
                recoveredConfidence = row.confidence,
                recoveredSourceTier = row.sourceTier.ifEmpty { EstimationSourceTiers.RECOVERY_MODEL },
                recoveredUpdatedAtMs = row.updatedAtMs
            )
        }
        insertUnifiedAppRow(merged)
    }

    @Transaction
    suspend fun upsertRecoveredHourlyApps(rows: List<RecoveredHourlyAppScreenEntity>) {
        for (row in rows) {
            upsertRecoveredHourlyApp(row)
        }
    }

    @Query(
        """
        UPDATE hourly_app_aggregates
        SET recoveredForegroundMs = 0,
            recoveredOnBatteryForegroundMs = 0,
            recoveredChargingForegroundMs = 0,
            recoveredSessionCount = 0,
            recoveredLaunchCount = 0,
            recoveredAttributedMah = NULL,
            recoveredAttributedEnergyJ = NULL,
            recoveredWifiRxBytes = NULL,
            recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL,
            recoveredMobileTxBytes = NULL,
            recoveredQuality = '',
            recoveredConfidence = 0.0,
            recoveredSourceTier = '',
            recoveredUpdatedAtMs = 0
        WHERE packageName = :pkg AND hourStartEpoch = :hourStart AND isSealed = 0
        """
    )
    suspend fun clearUnsealedRecoveredAppColumns(pkg: String, hourStart: Long)

    @Query("DELETE FROM hourly_app_aggregates WHERE packageName = :pkg AND hourStartEpoch = :hourStart AND isSealed = 0 AND measurementQuality = 'RECOVERY_ONLY'")
    suspend fun deleteRecoveryOnlyAppRow(pkg: String, hourStart: Long)

    @Transaction
    suspend fun deleteUnsealedRecoveredHourlyApp(pkg: String, hourStart: Long) {
        clearUnsealedRecoveredAppColumns(pkg, hourStart)
        deleteRecoveryOnlyAppRow(pkg, hourStart)
    }

    @Query(
        """
        UPDATE hourly_app_aggregates
        SET recoveredForegroundMs = 0, recoveredOnBatteryForegroundMs = 0, recoveredChargingForegroundMs = 0,
            recoveredSessionCount = 0, recoveredLaunchCount = 0, recoveredAttributedMah = NULL,
            recoveredAttributedEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredSourceTier = '', recoveredUpdatedAtMs = 0
        WHERE id IN (:ids)
        """
    )
    suspend fun clearRecoveredAppColumnsByIds(ids: List<Long>)

    @Query("DELETE FROM hourly_app_aggregates WHERE id IN (:ids) AND measurementQuality = 'RECOVERY_ONLY'")
    suspend fun deleteRecoveryOnlyAppsByIds(ids: List<Long>)

    @Transaction
    suspend fun deleteRecoveredHourlyAppsByIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        clearRecoveredAppColumnsByIds(ids)
        deleteRecoveryOnlyAppsByIds(ids)
    }

    @Query(
        """
        UPDATE hourly_app_aggregates
        SET recoveredForegroundMs = 0, recoveredOnBatteryForegroundMs = 0, recoveredChargingForegroundMs = 0,
            recoveredSessionCount = 0, recoveredLaunchCount = 0, recoveredAttributedMah = NULL,
            recoveredAttributedEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredSourceTier = '', recoveredUpdatedAtMs = 0
        WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch
        """
    )
    suspend fun clearRecoveredAppColumnsInEpochRange(startEpoch: Long, endEpoch: Long)

    @Query("DELETE FROM hourly_app_aggregates WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch AND measurementQuality = 'RECOVERY_ONLY'")
    suspend fun deleteRecoveryOnlyAppsInEpochRange(startEpoch: Long, endEpoch: Long)

    @Transaction
    suspend fun deleteRecoveredHourlyAppsInEpochRange(startEpoch: Long, endEpoch: Long) {
        clearRecoveredAppColumnsInEpochRange(startEpoch, endEpoch)
        deleteRecoveryOnlyAppsInEpochRange(startEpoch, endEpoch)
    }

    @Query(
        """
        UPDATE hourly_app_aggregates
        SET recoveredForegroundMs = 0, recoveredOnBatteryForegroundMs = 0, recoveredChargingForegroundMs = 0,
            recoveredSessionCount = 0, recoveredLaunchCount = 0, recoveredAttributedMah = NULL,
            recoveredAttributedEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredSourceTier = '', recoveredUpdatedAtMs = 0
        WHERE localDate BETWEEN :startDate AND :endDate AND $REC_APP_PREDICATE
        """
    )
    suspend fun clearRecoveredAppColumnsInDateRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM hourly_app_aggregates WHERE localDate BETWEEN :startDate AND :endDate AND measurementQuality = 'RECOVERY_ONLY'")
    suspend fun deleteRecoveryOnlyAppsInDateRange(startDate: String, endDate: String): Int

    @Transaction
    suspend fun deleteRecoveredHourlyAppsInDateRange(startDate: String, endDate: String): Int {
        val cleared = clearRecoveredAppColumnsInDateRange(startDate, endDate)
        deleteRecoveryOnlyAppsInDateRange(startDate, endDate)
        return cleared
    }

    @Query(
        """
        UPDATE hourly_app_aggregates
        SET recoveredForegroundMs = 0, recoveredOnBatteryForegroundMs = 0, recoveredChargingForegroundMs = 0,
            recoveredSessionCount = 0, recoveredLaunchCount = 0, recoveredAttributedMah = NULL,
            recoveredAttributedEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredSourceTier = '', recoveredUpdatedAtMs = 0
        WHERE $REC_APP_PREDICATE
        """
    )
    suspend fun clearAllRecoveredAppColumns(): Int

    @Query("DELETE FROM hourly_app_aggregates WHERE measurementQuality = 'RECOVERY_ONLY'")
    suspend fun deleteAllRecoveryOnlyApps(): Int

    @Transaction
    suspend fun deleteAllRecoveredHourlyApps(): Int {
        val cleared = clearAllRecoveredAppColumns()
        deleteAllRecoveryOnlyApps()
        return cleared
    }

    // --- Unified Recovered (H) Hourly Device Queries on `hourly_device_aggregates` ---
    @Query("SELECT $REC_DEV_SELECT FROM hourly_device_aggregates WHERE localDate = :localDate AND $REC_DEV_PREDICATE ORDER BY hourOfDay ASC")
    suspend fun getRecoveredHourlyDeviceForDateSync(localDate: String): List<RecoveredHourlyDeviceScreenEntity>

    @Query("SELECT $REC_DEV_SELECT FROM hourly_device_aggregates WHERE localDate = :localDate AND $REC_DEV_PREDICATE ORDER BY hourOfDay ASC")
    fun observeRecoveredHourlyDeviceForDate(localDate: String): Flow<List<RecoveredHourlyDeviceScreenEntity>>

    @Query("SELECT $REC_DEV_SELECT FROM hourly_device_aggregates WHERE localDate BETWEEN :startDate AND :endDate AND $REC_DEV_PREDICATE ORDER BY hourStartEpoch ASC")
    fun observeRecoveredHourlyDeviceInRange(startDate: String, endDate: String): Flow<List<RecoveredHourlyDeviceScreenEntity>>

    @Query("SELECT $REC_DEV_SELECT FROM hourly_device_aggregates WHERE localDate BETWEEN :startDate AND :endDate AND $REC_DEV_PREDICATE ORDER BY hourStartEpoch ASC")
    suspend fun getRecoveredHourlyDeviceInRangeSync(startDate: String, endDate: String): List<RecoveredHourlyDeviceScreenEntity>

    @Query("SELECT $REC_DEV_SELECT FROM hourly_device_aggregates WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch AND $REC_DEV_PREDICATE ORDER BY hourStartEpoch ASC")
    suspend fun getRecoveredHourlyDeviceInEpochRangeSync(startEpoch: Long, endEpoch: Long): List<RecoveredHourlyDeviceScreenEntity>

    @Query("SELECT $REC_DEV_SELECT FROM hourly_device_aggregates WHERE $REC_DEV_PREDICATE ORDER BY hourStartEpoch ASC")
    suspend fun getAllRecoveredHourlyDeviceSync(): List<RecoveredHourlyDeviceScreenEntity>

    @Query("SELECT $REC_DEV_SELECT FROM hourly_device_aggregates WHERE $REC_DEV_PREDICATE")
    fun observeAllRecoveredHourlyDevice(): Flow<List<RecoveredHourlyDeviceScreenEntity>>

    @Query("SELECT * FROM hourly_device_aggregates WHERE hourStartEpoch = :hourStart LIMIT 1")
    suspend fun findUnifiedDeviceRow(hourStart: Long): HourlyDeviceAggregateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUnifiedDeviceRow(row: HourlyDeviceAggregateEntity)

    @Transaction
    suspend fun upsertRecoveredHourlyDevice(row: RecoveredHourlyDeviceScreenEntity) {
        val existing = findUnifiedDeviceRow(row.hourStartEpoch)
        if (existing != null && existing.isSealed) return
        val merged = if (existing != null) {
            // Strictly preserve all Measured (M) columns; update ONLY Recovered (H) columns
            existing.copy(
                isSealed = existing.isSealed || row.isSealed,
                osScreenOnMs = maxOf(existing.osScreenOnMs, row.osScreenOnMs),
                recoveredScreenOnMs = row.screenOnMs,
                recoveredScreenOffMs = row.screenOffMs,
                recoveredWholeDeviceDischargeMah = row.wholeDeviceDischargeMah,
                recoveredScreenOnDischargeMah = row.screenOnDischargeMah,
                recoveredScreenOffDischargeMah = row.screenOffDischargeMah,
                recoveredAppAttributedMah = row.appAttributedMah,
                recoveredUnallocatedMah = row.unallocatedMah,
                recoveredReconciliationAdjustmentMah = row.reconciliationAdjustmentMah,
                recoveredTotalEnergyJ = row.totalEnergyJ,
                recoveredScreenOffEnergyJ = row.screenOffEnergyJ,
                recoveredWifiRxBytes = row.wifiRxBytes,
                recoveredWifiTxBytes = row.wifiTxBytes,
                recoveredMobileRxBytes = row.mobileRxBytes,
                recoveredMobileTxBytes = row.mobileTxBytes,
                recoveredQuality = row.quality.ifEmpty { MeasurementQuality.RECOVERED },
                recoveredConfidence = row.confidence,
                recoveredUpdatedAtMs = row.updatedAtMs
            )
        } else {
            HourlyDeviceAggregateEntity(
                hourStartEpoch = row.hourStartEpoch,
                localDate = row.localDate,
                year = row.year,
                month = row.month,
                dayOfMonth = row.dayOfMonth,
                hourOfDay = row.hourOfDay,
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
                quality = MeasurementQuality.RECOVERY_ONLY,
                isSealed = row.isSealed,
                osScreenOnMs = row.osScreenOnMs,
                confidence = 0.0,
                updatedAtMs = row.updatedAtMs,
                recoveredScreenOnMs = row.screenOnMs,
                recoveredScreenOffMs = row.screenOffMs,
                recoveredWholeDeviceDischargeMah = row.wholeDeviceDischargeMah,
                recoveredScreenOnDischargeMah = row.screenOnDischargeMah,
                recoveredScreenOffDischargeMah = row.screenOffDischargeMah,
                recoveredAppAttributedMah = row.appAttributedMah,
                recoveredUnallocatedMah = row.unallocatedMah,
                recoveredReconciliationAdjustmentMah = row.reconciliationAdjustmentMah,
                recoveredTotalEnergyJ = row.totalEnergyJ,
                recoveredScreenOffEnergyJ = row.screenOffEnergyJ,
                recoveredWifiRxBytes = row.wifiRxBytes,
                recoveredWifiTxBytes = row.wifiTxBytes,
                recoveredMobileRxBytes = row.mobileRxBytes,
                recoveredMobileTxBytes = row.mobileTxBytes,
                recoveredQuality = row.quality.ifEmpty { MeasurementQuality.RECOVERED },
                recoveredConfidence = row.confidence,
                recoveredUpdatedAtMs = row.updatedAtMs
            )
        }
        insertUnifiedDeviceRow(merged)
    }

    @Transaction
    suspend fun upsertRecoveredHourlyDevices(rows: List<RecoveredHourlyDeviceScreenEntity>) {
        for (row in rows) {
            upsertRecoveredHourlyDevice(row)
        }
    }

    @Query(
        """
        UPDATE hourly_device_aggregates
        SET recoveredScreenOnMs = 0, recoveredScreenOffMs = 0, recoveredWholeDeviceDischargeMah = NULL,
            recoveredScreenOnDischargeMah = NULL, recoveredScreenOffDischargeMah = NULL,
            recoveredAppAttributedMah = NULL, recoveredUnallocatedMah = NULL,
            recoveredReconciliationAdjustmentMah = NULL, recoveredTotalEnergyJ = NULL,
            recoveredScreenOffEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredUpdatedAtMs = 0
        WHERE hourStartEpoch = :hourStart
        """
    )
    suspend fun clearRecoveredDeviceColumnsForHour(hourStart: Long)

    @Query("DELETE FROM hourly_device_aggregates WHERE hourStartEpoch = :hourStart AND quality = 'RECOVERY_ONLY'")
    suspend fun deleteRecoveryOnlyDeviceForHour(hourStart: Long)

    @Transaction
    suspend fun deleteRecoveredHourlyDeviceForHour(hourStart: Long) {
        clearRecoveredDeviceColumnsForHour(hourStart)
        deleteRecoveryOnlyDeviceForHour(hourStart)
    }

    @Query(
        """
        UPDATE hourly_device_aggregates
        SET recoveredScreenOnMs = 0, recoveredScreenOffMs = 0, recoveredWholeDeviceDischargeMah = NULL,
            recoveredScreenOnDischargeMah = NULL, recoveredScreenOffDischargeMah = NULL,
            recoveredAppAttributedMah = NULL, recoveredUnallocatedMah = NULL,
            recoveredReconciliationAdjustmentMah = NULL, recoveredTotalEnergyJ = NULL,
            recoveredScreenOffEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredUpdatedAtMs = 0
        WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch
        """
    )
    suspend fun clearRecoveredDeviceColumnsInEpochRange(startEpoch: Long, endEpoch: Long)

    @Query("DELETE FROM hourly_device_aggregates WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch AND quality = 'RECOVERY_ONLY'")
    suspend fun deleteRecoveryOnlyDeviceInEpochRange(startEpoch: Long, endEpoch: Long)

    @Transaction
    suspend fun deleteRecoveredHourlyDeviceInEpochRange(startEpoch: Long, endEpoch: Long) {
        clearRecoveredDeviceColumnsInEpochRange(startEpoch, endEpoch)
        deleteRecoveryOnlyDeviceInEpochRange(startEpoch, endEpoch)
    }

    @Query(
        """
        UPDATE hourly_device_aggregates
        SET recoveredScreenOnMs = 0, recoveredScreenOffMs = 0, recoveredWholeDeviceDischargeMah = NULL,
            recoveredScreenOnDischargeMah = NULL, recoveredScreenOffDischargeMah = NULL,
            recoveredAppAttributedMah = NULL, recoveredUnallocatedMah = NULL,
            recoveredReconciliationAdjustmentMah = NULL, recoveredTotalEnergyJ = NULL,
            recoveredScreenOffEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredUpdatedAtMs = 0
        WHERE localDate BETWEEN :startDate AND :endDate AND $REC_DEV_PREDICATE
        """
    )
    suspend fun clearRecoveredDeviceColumnsInDateRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM hourly_device_aggregates WHERE localDate BETWEEN :startDate AND :endDate AND quality = 'RECOVERY_ONLY'")
    suspend fun deleteRecoveryOnlyDeviceInDateRange(startDate: String, endDate: String): Int

    @Transaction
    suspend fun deleteRecoveredHourlyDeviceInDateRange(startDate: String, endDate: String): Int {
        val cleared = clearRecoveredDeviceColumnsInDateRange(startDate, endDate)
        deleteRecoveryOnlyDeviceInDateRange(startDate, endDate)
        return cleared
    }

    @Query(
        """
        UPDATE hourly_device_aggregates
        SET recoveredScreenOnMs = 0, recoveredScreenOffMs = 0, recoveredWholeDeviceDischargeMah = NULL,
            recoveredScreenOnDischargeMah = NULL, recoveredScreenOffDischargeMah = NULL,
            recoveredAppAttributedMah = NULL, recoveredUnallocatedMah = NULL,
            recoveredReconciliationAdjustmentMah = NULL, recoveredTotalEnergyJ = NULL,
            recoveredScreenOffEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredUpdatedAtMs = 0
        WHERE $REC_DEV_PREDICATE
        """
    )
    suspend fun clearAllRecoveredDeviceColumns(): Int

    @Query("DELETE FROM hourly_device_aggregates WHERE quality = 'RECOVERY_ONLY'")
    suspend fun deleteAllRecoveryOnlyDevice(): Int

    @Transaction
    suspend fun deleteAllRecoveredHourlyDevice(): Int {
        val cleared = clearAllRecoveredDeviceColumns()
        deleteAllRecoveryOnlyDevice()
        return cleared
    }

    // --- Recovered Daily Screen Time ---
    @Query("SELECT * FROM recovered_daily_screen WHERE localDate = :localDate LIMIT 1")
    suspend fun getRecoveredDailyForDateSync(localDate: String): RecoveredDailyScreenEntity?

    @Query("SELECT * FROM recovered_daily_screen WHERE localDate = :localDate LIMIT 1")
    fun observeRecoveredDailyForDate(localDate: String): Flow<RecoveredDailyScreenEntity?>

    @Query("SELECT * FROM recovered_daily_screen WHERE localDate BETWEEN :startDate AND :endDate ORDER BY localDate ASC")
    fun observeRecoveredDailyInRange(startDate: String, endDate: String): Flow<List<RecoveredDailyScreenEntity>>

    @Query("SELECT * FROM recovered_daily_screen ORDER BY localDate ASC")
    fun observeAllRecoveredDaily(): Flow<List<RecoveredDailyScreenEntity>>

    @Query("SELECT * FROM recovered_daily_screen ORDER BY localDate ASC")
    suspend fun getAllRecoveredDailySync(): List<RecoveredDailyScreenEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveredDaily(row: RecoveredDailyScreenEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveredDailyList(rows: List<RecoveredDailyScreenEntity>)

    @Query("DELETE FROM recovered_daily_screen WHERE localDate = :localDate")
    suspend fun deleteRecoveredDailyForDate(localDate: String)

    @Query("DELETE FROM recovered_daily_screen WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteRecoveredDailyInDateRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM recovered_daily_screen")
    suspend fun deleteAllRecoveredDaily(): Int

    @Query("SELECT COUNT(*) FROM hourly_app_aggregates WHERE $REC_APP_PREDICATE")
    suspend fun countRecoveredAppRows(): Int

    @Query("SELECT COUNT(*) FROM hourly_device_aggregates WHERE $REC_DEV_PREDICATE")
    suspend fun countRecoveredDeviceRows(): Int

    @Query("SELECT COALESCE(SUM(recoveredForegroundMs), 0) FROM hourly_app_aggregates WHERE $REC_APP_PREDICATE")
    fun observeTotalRecoveredAppMs(): Flow<Long>

    @Query("SELECT COALESCE(SUM(recoveredScreenOnMs), 0) FROM hourly_device_aggregates WHERE $REC_DEV_PREDICATE")
    fun observeTotalRecoveredDeviceScreenOnMs(): Flow<Long>

    @Query("SELECT COUNT(*) FROM recovered_daily_screen WHERE hasConflictWithConfirmedZero = 1")
    fun observeConflictDaysCount(): Flow<Int>

    @Transaction
    suspend fun deleteAllRecoveredDataOnly(): Int {
        val a = deleteAllRecoveredHourlyApps()
        val d = deleteAllRecoveredHourlyDevice()
        val day = deleteAllRecoveredDaily()
        deleteAllRecoveredCoverageHours()
        deleteAllRecoveredAppCoverage()
        return a + d + day
    }

    @Transaction
    suspend fun deleteRecoveredDataInRange(startDate: String, endDate: String): Int {
        val a = deleteRecoveredHourlyAppsInDateRange(startDate, endDate)
        val d = deleteRecoveredHourlyDeviceInDateRange(startDate, endDate)
        val day = deleteRecoveredDailyInDateRange(startDate, endDate)
        deleteRecoveredCoverageHoursInDateRange(startDate, endDate)
        deleteRecoveredAppCoverageInDateRange(startDate, endDate)
        return a + d + day
    }

    // --- Unsealed H Wipe (for Restore Reconstruction: H = R \ M) ---
    @Query(
        """
        UPDATE hourly_app_aggregates
        SET recoveredForegroundMs = 0, recoveredOnBatteryForegroundMs = 0, recoveredChargingForegroundMs = 0,
            recoveredSessionCount = 0, recoveredLaunchCount = 0, recoveredAttributedMah = NULL,
            recoveredAttributedEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredSourceTier = '', recoveredUpdatedAtMs = 0
        WHERE ($REC_APP_PREDICATE) AND isSealed = 0 AND (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)
        """
    )
    suspend fun clearUnsealedRecoveredAppColumns(sealedUntilMs: Long): Int

    @Query("DELETE FROM hourly_app_aggregates WHERE measurementQuality = 'RECOVERY_ONLY' AND isSealed = 0 AND (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)")
    suspend fun deleteUnsealedRecoveryOnlyApps(sealedUntilMs: Long): Int

    @Query(
        """
        UPDATE hourly_device_aggregates
        SET recoveredScreenOnMs = 0, recoveredScreenOffMs = 0, recoveredWholeDeviceDischargeMah = NULL,
            recoveredScreenOnDischargeMah = NULL, recoveredScreenOffDischargeMah = NULL,
            recoveredAppAttributedMah = NULL, recoveredUnallocatedMah = NULL,
            recoveredReconciliationAdjustmentMah = NULL, recoveredTotalEnergyJ = NULL,
            recoveredScreenOffEnergyJ = NULL, recoveredWifiRxBytes = NULL, recoveredWifiTxBytes = NULL,
            recoveredMobileRxBytes = NULL, recoveredMobileTxBytes = NULL, recoveredQuality = '',
            recoveredConfidence = 0.0, recoveredUpdatedAtMs = 0, osScreenOnMs = 0
        WHERE (($REC_DEV_PREDICATE) OR osScreenOnMs > 0) AND isSealed = 0 AND (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)
        """
    )
    suspend fun clearUnsealedRecoveredDeviceColumns(sealedUntilMs: Long): Int

    @Query("DELETE FROM hourly_device_aggregates WHERE quality = 'RECOVERY_ONLY' AND isSealed = 0 AND (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)")
    suspend fun deleteUnsealedRecoveryOnlyDevice(sealedUntilMs: Long): Int

    @Query("DELETE FROM recovered_coverage_hours WHERE (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)")
    suspend fun deleteUnsealedRecoveredCoverageHours(sealedUntilMs: Long): Int

    @Query("DELETE FROM recovered_app_coverage_hours WHERE (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)")
    suspend fun deleteUnsealedRecoveredAppCoverage(sealedUntilMs: Long): Int

    @Query("DELETE FROM recovered_daily_screen WHERE (:sealedDateBoundary IS NULL OR localDate >= :sealedDateBoundary)")
    suspend fun deleteUnsealedRecoveredDaily(sealedDateBoundary: String?): Int

    @Transaction
    suspend fun deleteAllUnsealedRecoveredData(
        sealedUntilMs: Long,
        sealedDateBoundary: String?
    ): Int {
        val a = clearUnsealedRecoveredAppColumns(sealedUntilMs)
        val aDel = deleteUnsealedRecoveryOnlyApps(sealedUntilMs)
        val d = clearUnsealedRecoveredDeviceColumns(sealedUntilMs)
        val dDel = deleteUnsealedRecoveryOnlyDevice(sealedUntilMs)
        val day = deleteUnsealedRecoveredDaily(sealedDateBoundary)
        deleteUnsealedRecoveredCoverageHours(sealedUntilMs)
        deleteUnsealedRecoveredAppCoverage(sealedUntilMs)
        return a + aDel + d + dDel + day
    }
}
