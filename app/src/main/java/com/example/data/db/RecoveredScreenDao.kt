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
        return a + d + day
    }

    @Transaction
    suspend fun deleteRecoveredDataInRange(startDate: String, endDate: String): Int {
        val a = deleteRecoveredHourlyAppsInDateRange(startDate, endDate)
        val d = deleteRecoveredHourlyDeviceInDateRange(startDate, endDate)
        val day = deleteRecoveredDailyInDateRange(startDate, endDate)
        return a + d + day
    }
}
