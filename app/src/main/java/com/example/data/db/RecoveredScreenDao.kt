package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan
import kotlinx.coroutines.flow.Flow

@Dao
interface RecoveredScreenDao {
    // --- Persistent Measured Coverage Ledger (survives 24h raw cleanup) ---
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

    @Query("UPDATE recovered_hourly_app_screen SET isSealed = 1, updatedAtMs = :updatedAtMs WHERE hourStartEpoch < :cutoffMs AND isSealed = 0")
    suspend fun sealRecoveredHourlyAppsBefore(cutoffMs: Long, updatedAtMs: Long): Int

    @Query("UPDATE recovered_hourly_device_screen SET isSealed = 1, updatedAtMs = :updatedAtMs WHERE hourStartEpoch < :cutoffMs AND isSealed = 0")
    suspend fun sealRecoveredHourlyDevicesBefore(cutoffMs: Long, updatedAtMs: Long): Int

    @Query("DELETE FROM recovered_hourly_app_screen WHERE packageName = :pkg AND hourStartEpoch = :hourStart AND isSealed = 0")
    suspend fun deleteUnsealedRecoveredHourlyApp(pkg: String, hourStart: Long)

    // --- Recovered Hourly App Screen Time (NO energy/mAh/charge columns) ---
    @Query("SELECT * FROM recovered_hourly_app_screen WHERE localDate = :localDate")
    suspend fun getRecoveredHourlyAppsForDateSync(localDate: String): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT * FROM recovered_hourly_app_screen WHERE localDate BETWEEN :startDate AND :endDate")
    fun observeRecoveredHourlyAppsInRange(startDate: String, endDate: String): Flow<List<RecoveredHourlyAppScreenEntity>>

    @Query("SELECT * FROM recovered_hourly_app_screen WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun getRecoveredHourlyAppsInRangeSync(startDate: String, endDate: String): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT * FROM recovered_hourly_app_screen WHERE packageName = :pkg ORDER BY hourStartEpoch ASC")
    fun observeRecoveredHourlyAppsForPackage(pkg: String): Flow<List<RecoveredHourlyAppScreenEntity>>

    @Query("SELECT * FROM recovered_hourly_app_screen WHERE packageName = :pkg ORDER BY hourStartEpoch ASC")
    suspend fun getRecoveredHourlyAppsForPackageSync(pkg: String): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT * FROM recovered_hourly_app_screen WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch ORDER BY hourStartEpoch ASC")
    suspend fun getRecoveredHourlyAppsInEpochRangeSync(startEpoch: Long, endEpoch: Long): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT * FROM recovered_hourly_app_screen WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch ORDER BY hourStartEpoch ASC")
    fun observeRecoveredHourlyAppsInEpochRange(startEpoch: Long, endEpoch: Long): Flow<List<RecoveredHourlyAppScreenEntity>>

    @Query("SELECT * FROM recovered_hourly_app_screen ORDER BY hourStartEpoch ASC")
    suspend fun getAllRecoveredHourlyAppsSync(): List<RecoveredHourlyAppScreenEntity>

    @Query("SELECT * FROM recovered_hourly_app_screen")
    fun observeAllRecoveredHourlyApps(): Flow<List<RecoveredHourlyAppScreenEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveredHourlyApp(row: RecoveredHourlyAppScreenEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveredHourlyApps(rows: List<RecoveredHourlyAppScreenEntity>)

    @Query("DELETE FROM recovered_hourly_app_screen WHERE id IN (:ids)")
    suspend fun deleteRecoveredHourlyAppsByIds(ids: List<Long>)

    @Query("DELETE FROM recovered_hourly_app_screen WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch")
    suspend fun deleteRecoveredHourlyAppsInEpochRange(startEpoch: Long, endEpoch: Long)

    @Query("DELETE FROM recovered_hourly_app_screen WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteRecoveredHourlyAppsInDateRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM recovered_hourly_app_screen")
    suspend fun deleteAllRecoveredHourlyApps(): Int

    // --- Recovered Hourly Device Screen Time ---
    @Query("SELECT * FROM recovered_hourly_device_screen WHERE localDate = :localDate ORDER BY hourOfDay ASC")
    suspend fun getRecoveredHourlyDeviceForDateSync(localDate: String): List<RecoveredHourlyDeviceScreenEntity>

    @Query("SELECT * FROM recovered_hourly_device_screen WHERE localDate = :localDate ORDER BY hourOfDay ASC")
    fun observeRecoveredHourlyDeviceForDate(localDate: String): Flow<List<RecoveredHourlyDeviceScreenEntity>>

    @Query("SELECT * FROM recovered_hourly_device_screen WHERE localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch ASC")
    fun observeRecoveredHourlyDeviceInRange(startDate: String, endDate: String): Flow<List<RecoveredHourlyDeviceScreenEntity>>

    @Query("SELECT * FROM recovered_hourly_device_screen WHERE localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch ASC")
    suspend fun getRecoveredHourlyDeviceInRangeSync(startDate: String, endDate: String): List<RecoveredHourlyDeviceScreenEntity>

    @Query("SELECT * FROM recovered_hourly_device_screen WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch ORDER BY hourStartEpoch ASC")
    suspend fun getRecoveredHourlyDeviceInEpochRangeSync(startEpoch: Long, endEpoch: Long): List<RecoveredHourlyDeviceScreenEntity>

    @Query("SELECT * FROM recovered_hourly_device_screen ORDER BY hourStartEpoch ASC")
    suspend fun getAllRecoveredHourlyDeviceSync(): List<RecoveredHourlyDeviceScreenEntity>

    @Query("SELECT * FROM recovered_hourly_device_screen")
    fun observeAllRecoveredHourlyDevice(): Flow<List<RecoveredHourlyDeviceScreenEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveredHourlyDevice(row: RecoveredHourlyDeviceScreenEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecoveredHourlyDevices(rows: List<RecoveredHourlyDeviceScreenEntity>)

    @Query("DELETE FROM recovered_hourly_device_screen WHERE hourStartEpoch = :hourStart")
    suspend fun deleteRecoveredHourlyDeviceForHour(hourStart: Long)

    @Query("DELETE FROM recovered_hourly_device_screen WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch")
    suspend fun deleteRecoveredHourlyDeviceInEpochRange(startEpoch: Long, endEpoch: Long)

    @Query("DELETE FROM recovered_hourly_device_screen WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteRecoveredHourlyDeviceInDateRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM recovered_hourly_device_screen")
    suspend fun deleteAllRecoveredHourlyDevice(): Int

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

    @Query("SELECT COUNT(*) FROM recovered_hourly_app_screen")
    suspend fun countRecoveredAppRows(): Int

    @Query("SELECT COUNT(*) FROM recovered_hourly_device_screen")
    suspend fun countRecoveredDeviceRows(): Int

    @Query("SELECT COALESCE(SUM(totalForegroundMs), 0) FROM recovered_hourly_app_screen")
    fun observeTotalRecoveredAppMs(): Flow<Long>

    @Query("SELECT COALESCE(SUM(screenOnMs), 0) FROM recovered_hourly_device_screen")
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
}
