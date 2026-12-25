package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class AppUsageSummaryRow(
    val packageName: String,
    val appName: String?,
    val isSystemApp: Boolean?,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long,
    val chargingForegroundMs: Long,
    val sessionCount: Int,
    val launchCount: Int,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?
)

data class AppDailyRecordRow(
    val packageName: String,
    val appName: String?,
    val isSystemApp: Boolean?,
    val localDate: String,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long,
    val chargingForegroundMs: Long,
    val sessionCount: Int,
    val launchCount: Int,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?
)

data class YearSummaryRow(
    val year: Int,
    val screenOnMs: Long,
    val combinedAppForegroundMs: Long,
    val activeDays: Int,
    val wholeDeviceDischargeMah: Double?,
    val totalEnergyJ: Double?,
    val wifiTotalBytes: Long?,
    val mobileTotalBytes: Long?
)

data class MonthSummaryRow(
    val year: Int,
    val month: Int,
    val screenOnMs: Long,
    val combinedAppForegroundMs: Long,
    val activeDays: Int,
    val wholeDeviceDischargeMah: Double?,
    val totalEnergyJ: Double?,
    val wifiTotalBytes: Long?,
    val mobileTotalBytes: Long?
)

data class HourAverageRow(
    val hourOfDay: Int,
    val avgScreenOnMs: Double,
    val sampleDays: Int
)

data class HourAppTotalRow(
    val hourOfDay: Int,
    val totalForegroundMs: Long
)

data class DateHourScreenRow(
    val localDate: String,
    val hourOfDay: Int,
    val screenOnMs: Long
)

data class DateHourAppTotalRow(
    val localDate: String,
    val hourOfDay: Int,
    val totalForegroundMs: Long
)

data class DailyDateScreenRow(
    val localDate: String,
    val screenOnMs: Long
)

data class HourlyAppInRangeRow(
    val hourOfDay: Int,
    val packageName: String,
    val appName: String?,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long,
    val attributedMah: Double?
)

data class DateHourDeviceMetricRow(
    val localDate: String,
    val hourOfDay: Int,
    val screenOnMs: Long,
    val wholeDeviceDischargeMah: Double?,
    val appAttributedMah: Double?,
    val totalEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?
)

data class DateHourAppMetricRow(
    val localDate: String,
    val hourOfDay: Int,
    val totalForegroundMs: Long,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?
)

data class DailyDateMetricRow(
    val localDate: String,
    val screenOnMs: Long,
    val wholeDeviceDischargeMah: Double?,
    val appAttributedMah: Double?,
    val totalEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?
)

data class HourlyAppMetricInRangeRow(
    val hourOfDay: Int,
    val packageName: String,
    val appName: String?,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?
)

data class DateHourAppMetricWithNameRow(
    val localDate: String,
    val hourOfDay: Int,
    val packageName: String,
    val appName: String?,
    val totalForegroundMs: Long,
    val onBatteryForegroundMs: Long,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?
)

@Dao
interface UsageDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAppIdentityIfAbsent(identity: AppIdentityEntity): Long

    @Query(
        "UPDATE app_identities SET lastSeenAt = CASE WHEN :lastSeenAt > lastSeenAt THEN :lastSeenAt ELSE lastSeenAt END WHERE packageName = :pkg"
    )
    suspend fun touchAppIdentityLastSeen(pkg: String, lastSeenAt: Long)

    @Query(
        "UPDATE app_identities SET appName = :appName, uid = :uid, isSystemApp = :isSystemApp, lastSeenAt = CASE WHEN :lastSeenAt > lastSeenAt THEN :lastSeenAt ELSE lastSeenAt END WHERE packageName = :pkg"
    )
    suspend fun updateAppIdentityMetadata(
        pkg: String,
        appName: String,
        uid: Int,
        isSystemApp: Boolean,
        lastSeenAt: Long
    )

    @Transaction
    suspend fun upsertAppIdentity(identity: AppIdentityEntity) {
        val inserted = insertAppIdentityIfAbsent(identity)
        if (inserted == -1L) {
            // Preserve firstSeenAt and avoid overwriting a good cached label when an app is uninstalled (uid == -1)
            if (identity.uid != -1) {
                updateAppIdentityMetadata(
                    pkg = identity.packageName,
                    appName = identity.appName,
                    uid = identity.uid,
                    isSystemApp = identity.isSystemApp,
                    lastSeenAt = identity.lastSeenAt
                )
            } else {
                touchAppIdentityLastSeen(identity.packageName, identity.lastSeenAt)
            }
        }
    }

    @Query("SELECT * FROM app_identities")
    fun observeAllAppIdentities(): Flow<List<AppIdentityEntity>>

    @Query("SELECT * FROM app_identities WHERE packageName = :pkg LIMIT 1")
    suspend fun getAppIdentity(pkg: String): AppIdentityEntity?

    @Query("SELECT * FROM app_identities")
    suspend fun getAllAppIdentitiesSync(): List<AppIdentityEntity>

    @Insert
    suspend fun insertRawForegroundSession(session: RawForegroundSessionEntity): Long

    @Query("SELECT * FROM raw_foreground_sessions ORDER BY startTime ASC")
    suspend fun getAllRawForegroundSessionsSync(): List<RawForegroundSessionEntity>

    @Query("SELECT * FROM raw_foreground_sessions WHERE isAggregated = 0 ORDER BY startTime ASC")
    suspend fun getUnaggregatedForegroundSessions(): List<RawForegroundSessionEntity>

    @Query("SELECT * FROM raw_foreground_sessions WHERE endTime > :startMs AND startTime < :endMs ORDER BY startTime ASC")
    suspend fun getForegroundSessionsOverlappingWindow(startMs: Long, endMs: Long): List<RawForegroundSessionEntity>

    @Transaction
    suspend fun insertForegroundSessionGapOnly(
        incoming: RawForegroundSessionEntity,
        minGapMs: Long = 500L
    ): List<Long> {
        if (incoming.endTime <= incoming.startTime) return emptyList()
        val existing = getForegroundSessionsOverlappingWindow(incoming.startTime, incoming.endTime)
            .map { com.example.domain.TimeSpan(it.startTime, it.endTime) }
        val gaps = com.example.domain.TimeIntervalUtils.subtractSpans(
            com.example.domain.TimeSpan(incoming.startTime, incoming.endTime),
            existing
        ).filter { it.durationMs >= minGapMs }
        if (gaps.isEmpty()) return emptyList()
        val origDur = (incoming.endTime - incoming.startTime).coerceAtLeast(1L).toDouble()
        val insertedIds = mutableListOf<Long>()
        for (gap in gaps) {
            val ratio = (gap.durationMs.toDouble() / origDur).coerceIn(0.0, 1.0)
            val isFull = gap.startMs == incoming.startTime && gap.endMs == incoming.endTime
            val onBat = if (isFull) incoming.onBatteryDurationMs else kotlin.math.round(incoming.onBatteryDurationMs * ratio).toLong().coerceIn(0L, gap.durationMs)
            val chg = if (isFull) incoming.chargingDurationMs else kotlin.math.round(incoming.chargingDurationMs * ratio).toLong().coerceIn(0L, (gap.durationMs - onBat).coerceAtLeast(0L))
            val mah = if (isFull) incoming.attributedMah else incoming.attributedMah?.times(ratio)
            val energyJ = if (isFull) incoming.attributedEnergyJ else incoming.attributedEnergyJ?.times(ratio)
            val id = insertRawForegroundSession(
                incoming.copy(
                    id = 0,
                    startTime = gap.startMs,
                    endTime = gap.endMs,
                    localDate = com.example.domain.TimeAndFormatUtils.formatLocalDate(gap.startMs),
                    hourStartEpoch = com.example.domain.TimeAndFormatUtils.startOfLocalHour(gap.startMs),
                    onBatteryDurationMs = onBat,
                    chargingDurationMs = chg,
                    attributedMah = mah,
                    attributedEnergyJ = energyJ,
                    // A7: strictly preserve incoming isAggregated flag
                    isAggregated = incoming.isAggregated
                )
            )
            insertedIds.add(id)
        }
        return insertedIds
    }

    @Query("UPDATE raw_foreground_sessions SET isAggregated = 1 WHERE id IN (:ids)")
    suspend fun markForegroundSessionsAggregated(ids: List<Long>)

    @Query("SELECT * FROM raw_foreground_sessions WHERE isAggregated = 1 AND endTime < :cutoffEpochMs AND measurementQuality != 'RECOVERED'")
    suspend fun getExpiringRawForegroundSessions(cutoffEpochMs: Long): List<RawForegroundSessionEntity>

    @Query("DELETE FROM raw_foreground_sessions WHERE isAggregated = 1 AND endTime < :cutoffEpochMs")
    suspend fun deleteExpiredRawForegroundSessions(cutoffEpochMs: Long): Int

    @Query("SELECT COUNT(*) FROM raw_foreground_sessions")
    suspend fun countRawForegroundSessions(): Int

    @Insert
    suspend fun insertRawScreenSession(session: RawScreenSessionEntity): Long

    @Query("SELECT * FROM raw_screen_sessions ORDER BY startTime ASC")
    suspend fun getAllRawScreenSessionsSync(): List<RawScreenSessionEntity>

    @Query("SELECT * FROM raw_screen_sessions WHERE isAggregated = 0 ORDER BY startTime ASC")
    suspend fun getUnaggregatedScreenSessions(): List<RawScreenSessionEntity>

    @Query("SELECT * FROM raw_screen_sessions WHERE endTime > :startMs AND startTime < :endMs ORDER BY startTime ASC")
    suspend fun getScreenSessionsOverlappingWindow(startMs: Long, endMs: Long): List<RawScreenSessionEntity>

    @Query("SELECT * FROM raw_screen_sessions WHERE type = :type AND endTime > :startMs AND startTime < :endMs ORDER BY startTime ASC")
    suspend fun getScreenSessionsOverlappingWindowByType(type: String, startMs: Long, endMs: Long): List<RawScreenSessionEntity>

    @Transaction
    suspend fun insertScreenSessionGapOnly(
        incoming: RawScreenSessionEntity,
        minGapMs: Long = 500L
    ): List<Long> {
        if (incoming.endTime <= incoming.startTime) return emptyList()
        val existing = getScreenSessionsOverlappingWindowByType(incoming.type, incoming.startTime, incoming.endTime)
            .map { com.example.domain.TimeSpan(it.startTime, it.endTime) }
        val gaps = com.example.domain.TimeIntervalUtils.subtractSpans(
            com.example.domain.TimeSpan(incoming.startTime, incoming.endTime),
            existing
        ).filter { it.durationMs >= minGapMs }
        if (gaps.isEmpty()) return emptyList()
        val origDur = (incoming.endTime - incoming.startTime).coerceAtLeast(1L).toDouble()
        val insertedIds = mutableListOf<Long>()
        for (gap in gaps) {
            val isFull = gap.startMs == incoming.startTime && gap.endMs == incoming.endTime
            val ratio = (gap.durationMs.toDouble() / origDur).coerceIn(0.0, 1.0)
            val id = insertRawScreenSession(
                incoming.copy(
                    id = 0,
                    startTime = gap.startMs,
                    endTime = gap.endMs,
                    localDate = com.example.domain.TimeAndFormatUtils.formatLocalDate(gap.startMs),
                    deviceDischargeMah = if (isFull) incoming.deviceDischargeMah else incoming.deviceDischargeMah?.times(ratio),
                    deviceEnergyJ = if (isFull) incoming.deviceEnergyJ else incoming.deviceEnergyJ?.times(ratio),
                    // A7: strictly preserve incoming isAggregated flag
                    isAggregated = incoming.isAggregated
                )
            )
            insertedIds.add(id)
        }
        return insertedIds
    }

    @Query("UPDATE raw_screen_sessions SET isAggregated = 1 WHERE id IN (:ids)")
    suspend fun markScreenSessionsAggregated(ids: List<Long>)

    @Query("SELECT * FROM raw_screen_sessions WHERE isAggregated = 1 AND endTime < :cutoffEpochMs AND type = 'SCREEN_ON' AND quality != 'RECOVERED'")
    suspend fun getExpiringRawScreenSessions(cutoffEpochMs: Long): List<RawScreenSessionEntity>

    @Query("DELETE FROM raw_screen_sessions WHERE isAggregated = 1 AND endTime < :cutoffEpochMs")
    suspend fun deleteExpiredRawScreenSessions(cutoffEpochMs: Long): Int

    @Query("SELECT COUNT(*) FROM raw_screen_sessions")
    suspend fun countRawScreenSessions(): Int

    @Query(
        "SELECT * FROM hourly_app_aggregates WHERE packageName = :pkg AND hourStartEpoch = :hourStart LIMIT 1"
    )
    suspend fun getHourlyAppAggregate(pkg: String, hourStart: Long): HourlyAppAggregateEntity?

    @Query(
        "SELECT * FROM hourly_app_aggregates WHERE packageName = :pkg AND hourStartEpoch = :hourStart AND measurementQuality != 'RECOVERY_ONLY' LIMIT 1"
    )
    suspend fun getMeasuredHourlyAppAggregate(pkg: String, hourStart: Long): HourlyAppAggregateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHourlyAppAggregate(aggregate: HourlyAppAggregateEntity)

    @Transaction
    suspend fun upsertMeasuredHourlyAppPreservingRecovered(aggregate: HourlyAppAggregateEntity) {
        val existing = getHourlyAppAggregate(aggregate.packageName, aggregate.hourStartEpoch)
        if (existing != null && existing.isSealed) return
        val merged = if (existing != null && existing.hasRecoveredData) {
            aggregate.copy(
                id = existing.id,
                isSealed = aggregate.isSealed || existing.isSealed,
                recoveredForegroundMs = existing.recoveredForegroundMs,
                recoveredOnBatteryForegroundMs = existing.recoveredOnBatteryForegroundMs,
                recoveredChargingForegroundMs = existing.recoveredChargingForegroundMs,
                recoveredSessionCount = existing.recoveredSessionCount,
                recoveredLaunchCount = existing.recoveredLaunchCount,
                recoveredAttributedMah = existing.recoveredAttributedMah,
                recoveredAttributedEnergyJ = existing.recoveredAttributedEnergyJ,
                recoveredWifiRxBytes = existing.recoveredWifiRxBytes,
                recoveredWifiTxBytes = existing.recoveredWifiTxBytes,
                recoveredMobileRxBytes = existing.recoveredMobileRxBytes,
                recoveredMobileTxBytes = existing.recoveredMobileTxBytes,
                recoveredQuality = existing.recoveredQuality,
                recoveredConfidence = existing.recoveredConfidence,
                recoveredSourceTier = existing.recoveredSourceTier,
                recoveredUpdatedAtMs = existing.recoveredUpdatedAtMs
            )
        } else if (existing != null) {
            aggregate.copy(
                id = existing.id,
                isSealed = aggregate.isSealed || existing.isSealed
            )
        } else {
            aggregate
        }
        upsertHourlyAppAggregate(merged)
    }

    @Query(
        """
        UPDATE hourly_app_aggregates
        SET totalForegroundMs = 0,
            onBatteryForegroundMs = 0,
            chargingForegroundMs = 0,
            sessionCount = 0,
            launchCount = 0,
            attributedMah = NULL,
            attributedEnergyJ = NULL,
            wifiRxBytes = NULL,
            wifiTxBytes = NULL,
            mobileRxBytes = NULL,
            mobileTxBytes = NULL,
            measurementQuality = 'RECOVERY_ONLY',
            confidence = 0.0,
            sourceTier = 'RECOVERY_ONLY'
        WHERE hourStartEpoch = :hourStart
          AND (recoveredQuality != '' OR recoveredForegroundMs > 0 OR recoveredSessionCount > 0
               OR recoveredAttributedMah IS NOT NULL OR recoveredAttributedEnergyJ IS NOT NULL
               OR recoveredWifiRxBytes IS NOT NULL OR recoveredWifiTxBytes IS NOT NULL
               OR recoveredMobileRxBytes IS NOT NULL OR recoveredMobileTxBytes IS NOT NULL)
        """
    )
    suspend fun clearMeasuredAppColumnsForHourWhereRecovered(hourStart: Long)

    @Query(
        """
        DELETE FROM hourly_app_aggregates
        WHERE hourStartEpoch = :hourStart
          AND recoveredQuality = ''
          AND recoveredForegroundMs = 0
          AND recoveredSessionCount = 0
          AND recoveredAttributedMah IS NULL
          AND recoveredAttributedEnergyJ IS NULL
          AND recoveredWifiRxBytes IS NULL
          AND recoveredWifiTxBytes IS NULL
          AND recoveredMobileRxBytes IS NULL
          AND recoveredMobileTxBytes IS NULL
        """
    )
    suspend fun deleteEmptyHourlyAppAggregatesForHour(hourStart: Long)

    @Transaction
    suspend fun deleteHourlyAppAggregatesForHour(hourStart: Long) {
        clearMeasuredAppColumnsForHourWhereRecovered(hourStart)
        deleteEmptyHourlyAppAggregatesForHour(hourStart)
    }

    @Query("SELECT * FROM hourly_device_aggregates WHERE hourStartEpoch = :hourStart LIMIT 1")
    suspend fun getHourlyDeviceAggregate(hourStart: Long): HourlyDeviceAggregateEntity?

    @Query("SELECT * FROM hourly_device_aggregates WHERE hourStartEpoch = :hourStart AND quality != 'RECOVERY_ONLY' LIMIT 1")
    suspend fun getMeasuredHourlyDeviceAggregate(hourStart: Long): HourlyDeviceAggregateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHourlyDeviceAggregate(aggregate: HourlyDeviceAggregateEntity)

    @Transaction
    suspend fun upsertMeasuredHourlyDevicePreservingRecovered(aggregate: HourlyDeviceAggregateEntity) {
        val existing = getHourlyDeviceAggregate(aggregate.hourStartEpoch)
        if (existing != null && existing.isSealed) return
        val merged = if (existing != null && existing.hasRecoveredData) {
            aggregate.copy(
                isSealed = aggregate.isSealed || existing.isSealed,
                osScreenOnMs = maxOf(aggregate.osScreenOnMs, existing.osScreenOnMs),
                recoveredScreenOnMs = existing.recoveredScreenOnMs,
                recoveredScreenOffMs = existing.recoveredScreenOffMs,
                recoveredWholeDeviceDischargeMah = existing.recoveredWholeDeviceDischargeMah,
                recoveredScreenOnDischargeMah = existing.recoveredScreenOnDischargeMah,
                recoveredScreenOffDischargeMah = existing.recoveredScreenOffDischargeMah,
                recoveredAppAttributedMah = existing.recoveredAppAttributedMah,
                recoveredUnallocatedMah = existing.recoveredUnallocatedMah,
                recoveredReconciliationAdjustmentMah = existing.recoveredReconciliationAdjustmentMah,
                recoveredTotalEnergyJ = existing.recoveredTotalEnergyJ,
                recoveredScreenOffEnergyJ = existing.recoveredScreenOffEnergyJ,
                recoveredWifiRxBytes = existing.recoveredWifiRxBytes,
                recoveredWifiTxBytes = existing.recoveredWifiTxBytes,
                recoveredMobileRxBytes = existing.recoveredMobileRxBytes,
                recoveredMobileTxBytes = existing.recoveredMobileTxBytes,
                recoveredQuality = existing.recoveredQuality,
                recoveredConfidence = existing.recoveredConfidence,
                recoveredUpdatedAtMs = existing.recoveredUpdatedAtMs
            )
        } else if (existing != null) {
            aggregate.copy(
                isSealed = aggregate.isSealed || existing.isSealed,
                osScreenOnMs = maxOf(aggregate.osScreenOnMs, existing.osScreenOnMs)
            )
        } else {
            aggregate
        }
        upsertHourlyDeviceAggregate(merged)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyAggregate(aggregate: DailyAggregateEntity)

    @Query("UPDATE hourly_app_aggregates SET isSealed = 1, updatedAtMs = :updatedAtMs WHERE hourStartEpoch < :cutoffMs AND isSealed = 0")
    suspend fun sealMeasuredHourlyAppsBefore(cutoffMs: Long, updatedAtMs: Long): Int

    @Query("UPDATE hourly_device_aggregates SET isSealed = 1, updatedAtMs = :updatedAtMs WHERE hourStartEpoch < :cutoffMs AND isSealed = 0")
    suspend fun sealMeasuredHourlyDevicesBefore(cutoffMs: Long, updatedAtMs: Long): Int

    @Query("SELECT COUNT(*) FROM hourly_app_aggregates WHERE isSealed = 1")
    suspend fun countSealedHourlyApps(): Int

    @Query("SELECT COUNT(*) FROM hourly_device_aggregates WHERE isSealed = 1")
    suspend fun countSealedHourlyDevices(): Int

    @Query("SELECT COUNT(*) FROM hourly_app_aggregates WHERE hourStartEpoch < :cutoffMs AND isSealed = 0")
    suspend fun countUnsealedHourlyAppsBefore(cutoffMs: Long): Int

    @Query("SELECT COUNT(*) FROM hourly_device_aggregates WHERE hourStartEpoch < :cutoffMs AND isSealed = 0")
    suspend fun countUnsealedHourlyDevicesBefore(cutoffMs: Long): Int

    @Query("SELECT MIN(localDate) FROM hourly_device_aggregates WHERE isSealed = 1")
    suspend fun minSealedDeviceDate(): String?

    @Query("SELECT MAX(localDate) FROM hourly_device_aggregates WHERE isSealed = 1")
    suspend fun maxSealedDeviceDate(): String?

    @Query("SELECT COUNT(*) FROM hourly_app_aggregates WHERE localDate = :localDate AND isSealed = 1")
    suspend fun countSealedHourlyAppsForDate(localDate: String): Int

    @Query("SELECT COUNT(*) FROM hourly_device_aggregates WHERE localDate = :localDate AND isSealed = 1")
    suspend fun countSealedHourlyDevicesForDate(localDate: String): Int

    @Query("SELECT * FROM hourly_app_aggregates WHERE localDate = :localDate AND measurementQuality != 'RECOVERY_ONLY'")
    suspend fun getHourlyAppAggregatesForDate(localDate: String): List<HourlyAppAggregateEntity>

    @Query("SELECT * FROM hourly_device_aggregates WHERE localDate = :localDate AND quality != 'RECOVERY_ONLY' ORDER BY hourOfDay ASC")
    suspend fun getHourlyDeviceAggregatesForDateSync(localDate: String): List<HourlyDeviceAggregateEntity>

    @Query("SELECT * FROM hourly_device_aggregates WHERE localDate = :localDate AND quality != 'RECOVERY_ONLY' ORDER BY hourOfDay ASC")
    fun observeHourlyDeviceAggregatesForDate(localDate: String): Flow<List<HourlyDeviceAggregateEntity>>

    @Query(
        """
        SELECT hourOfDay, SUM(totalForegroundMs) AS totalForegroundMs
        FROM hourly_app_aggregates
        WHERE localDate = :localDate AND measurementQuality != 'RECOVERY_ONLY'
        GROUP BY hourOfDay
        ORDER BY hourOfDay ASC
        """
    )
    fun observeHourlyAppTotalsForDate(localDate: String): Flow<List<HourAppTotalRow>>

    @Query(
        """
        SELECT * FROM raw_foreground_sessions
        WHERE packageName = :packageName
        ORDER BY startTime ASC
        """
    )
    suspend fun getRawForegroundSessionsForApp(packageName: String): List<RawForegroundSessionEntity>

    @Query(
        """
        SELECT * FROM hourly_app_aggregates
        WHERE packageName = :packageName AND measurementQuality != 'RECOVERY_ONLY'
        ORDER BY hourStartEpoch ASC
        """
    )
    suspend fun getAllHourlyAggregatesForAppSync(packageName: String): List<HourlyAppAggregateEntity>

    @Query("SELECT * FROM hourly_app_aggregates WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch AND measurementQuality != 'RECOVERY_ONLY' ORDER BY hourStartEpoch ASC")
    suspend fun getHourlyAppAggregatesInEpochRange(startEpoch: Long, endEpoch: Long): List<HourlyAppAggregateEntity>

    @Query("SELECT * FROM hourly_app_aggregates WHERE measurementQuality != 'RECOVERY_ONLY' ORDER BY hourStartEpoch ASC")
    suspend fun getAllHourlyAppAggregatesSync(): List<HourlyAppAggregateEntity>

    @Query("SELECT * FROM hourly_app_aggregates ORDER BY hourStartEpoch ASC")
    suspend fun getAllUnifiedHourlyAppAggregatesSync(): List<HourlyAppAggregateEntity>

    @Query("SELECT * FROM hourly_device_aggregates WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch AND quality != 'RECOVERY_ONLY' ORDER BY hourStartEpoch ASC")
    suspend fun getHourlyDeviceAggregatesInEpochRange(startEpoch: Long, endEpoch: Long): List<HourlyDeviceAggregateEntity>

    @Query("SELECT * FROM hourly_device_aggregates WHERE quality != 'RECOVERY_ONLY' ORDER BY hourStartEpoch ASC")
    suspend fun getAllHourlyDeviceAggregatesSync(): List<HourlyDeviceAggregateEntity>

    @Query("SELECT * FROM hourly_device_aggregates ORDER BY hourStartEpoch ASC")
    suspend fun getAllUnifiedHourlyDeviceAggregatesSync(): List<HourlyDeviceAggregateEntity>

    @Query("SELECT * FROM hourly_app_aggregates WHERE localDate BETWEEN :startDate AND :endDate AND measurementQuality != 'RECOVERY_ONLY' ORDER BY hourStartEpoch ASC")
    fun observeHourlyAppAggregatesInRange(startDate: String, endDate: String): Flow<List<HourlyAppAggregateEntity>>

    @Query("SELECT * FROM hourly_app_aggregates WHERE hourStartEpoch BETWEEN :startEpoch AND :endEpoch AND measurementQuality != 'RECOVERY_ONLY' ORDER BY hourStartEpoch ASC")
    fun observeHourlyAppAggregatesInEpochRange(startEpoch: Long, endEpoch: Long): Flow<List<HourlyAppAggregateEntity>>

    @Query("SELECT * FROM hourly_app_aggregates WHERE measurementQuality != 'RECOVERY_ONLY' ORDER BY hourStartEpoch ASC")
    fun observeAllHourlyAppAggregates(): Flow<List<HourlyAppAggregateEntity>>

    @Query("SELECT * FROM hourly_device_aggregates WHERE localDate BETWEEN :startDate AND :endDate AND quality != 'RECOVERY_ONLY' ORDER BY hourStartEpoch ASC")
    fun observeHourlyDeviceAggregatesInRange(startDate: String, endDate: String): Flow<List<HourlyDeviceAggregateEntity>>

    @Query("SELECT * FROM hourly_device_aggregates WHERE quality != 'RECOVERY_ONLY' ORDER BY hourStartEpoch ASC")
    fun observeAllHourlyDeviceAggregates(): Flow<List<HourlyDeviceAggregateEntity>>

    @Query(
        """
        SELECT hourOfDay, AVG(screenOnMs) AS avgScreenOnMs, COUNT(DISTINCT localDate) AS sampleDays
        FROM hourly_device_aggregates
        WHERE localDate != :excludeDate AND quality != 'RECOVERY_ONLY'
        GROUP BY hourOfDay
        ORDER BY hourOfDay ASC
        """
    )
    fun observeHistoricalHourlyAverages(excludeDate: String): Flow<List<HourAverageRow>>

    @Query("SELECT * FROM daily_aggregates WHERE localDate = :localDate LIMIT 1")
    fun observeDailyAggregate(localDate: String): Flow<DailyAggregateEntity?>

    // 24H Profile & Total Hourly Timeline queries (zero schema changes)
    @Query("SELECT localDate, hourOfDay, screenOnMs FROM hourly_device_aggregates WHERE quality != 'RECOVERY_ONLY'")
    fun observeAllHourlyDeviceScreenTime(): Flow<List<DateHourScreenRow>>

    @Query(
        """
        SELECT localDate, hourOfDay, SUM(totalForegroundMs) AS totalForegroundMs
        FROM hourly_app_aggregates
        WHERE measurementQuality != 'RECOVERY_ONLY'
        GROUP BY localDate, hourOfDay
        """
    )
    fun observeAllHourlyAppTotals(): Flow<List<DateHourAppTotalRow>>

    @Query("SELECT localDate, screenOnMs FROM daily_aggregates ORDER BY localDate ASC")
    fun observeAllDailyDatesAndScreenTime(): Flow<List<DailyDateScreenRow>>

    @Query(
        """
        SELECT localDate, hourOfDay, screenOnMs
        FROM hourly_device_aggregates
        WHERE localDate BETWEEN :startDate AND :endDate AND quality != 'RECOVERY_ONLY'
        """
    )
    fun observeHourlyDeviceScreenInRange(startDate: String, endDate: String): Flow<List<DateHourScreenRow>>

    @Query(
        """
        SELECT
            h.hourOfDay AS hourOfDay,
            h.packageName AS packageName,
            a.appName AS appName,
            SUM(h.totalForegroundMs) AS totalForegroundMs,
            SUM(h.onBatteryForegroundMs) AS onBatteryForegroundMs,
            CASE WHEN COUNT(h.attributedMah) > 0 THEN SUM(h.attributedMah) ELSE NULL END AS attributedMah
        FROM hourly_app_aggregates h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        WHERE h.localDate BETWEEN :startDate AND :endDate AND h.measurementQuality != 'RECOVERY_ONLY'
        GROUP BY h.hourOfDay, h.packageName
        ORDER BY h.hourOfDay ASC, totalForegroundMs DESC
        """
    )
    fun observeHourlyAppsInRange(startDate: String, endDate: String): Flow<List<HourlyAppInRangeRow>>

    @Query(
        """
        SELECT localDate, screenOnMs
        FROM daily_aggregates
        WHERE localDate BETWEEN :startDate AND :endDate
        ORDER BY localDate ASC
        """
    )
    fun observeDailyDatesAndScreenInRange(startDate: String, endDate: String): Flow<List<DailyDateScreenRow>>

    @Query(
        """
        SELECT localDate, hourOfDay, screenOnMs, wholeDeviceDischargeMah, appAttributedMah,
               totalEnergyJ, wifiRxBytes, wifiTxBytes, mobileRxBytes, mobileTxBytes
        FROM hourly_device_aggregates
        WHERE quality != 'RECOVERY_ONLY'
        """
    )
    fun observeAllHourlyDeviceMetrics(): Flow<List<DateHourDeviceMetricRow>>

    @Query(
        """
        SELECT localDate, hourOfDay,
               SUM(totalForegroundMs) AS totalForegroundMs,
               CASE WHEN COUNT(attributedMah) > 0 THEN SUM(attributedMah) ELSE NULL END AS attributedMah,
               CASE WHEN COUNT(attributedEnergyJ) > 0 THEN SUM(attributedEnergyJ) ELSE NULL END AS attributedEnergyJ,
               CASE WHEN COUNT(wifiRxBytes) > 0 THEN SUM(wifiRxBytes) ELSE NULL END AS wifiRxBytes,
               CASE WHEN COUNT(wifiTxBytes) > 0 THEN SUM(wifiTxBytes) ELSE NULL END AS wifiTxBytes,
               CASE WHEN COUNT(mobileRxBytes) > 0 THEN SUM(mobileRxBytes) ELSE NULL END AS mobileRxBytes,
               CASE WHEN COUNT(mobileTxBytes) > 0 THEN SUM(mobileTxBytes) ELSE NULL END AS mobileTxBytes
        FROM hourly_app_aggregates
        WHERE measurementQuality != 'RECOVERY_ONLY'
        GROUP BY localDate, hourOfDay
        """
    )
    fun observeAllHourlyAppMetrics(): Flow<List<DateHourAppMetricRow>>

    @Query(
        """
        SELECT localDate, screenOnMs, wholeDeviceDischargeMah, appAttributedMah, totalEnergyJ,
               wifiRxBytes, wifiTxBytes, mobileRxBytes, mobileTxBytes
        FROM daily_aggregates
        ORDER BY localDate ASC
        """
    )
    fun observeAllDailyMetricRecords(): Flow<List<DailyDateMetricRow>>

    @Query(
        """
        SELECT localDate, hourOfDay, screenOnMs, wholeDeviceDischargeMah, appAttributedMah,
               totalEnergyJ, wifiRxBytes, wifiTxBytes, mobileRxBytes, mobileTxBytes
        FROM hourly_device_aggregates
        WHERE localDate BETWEEN :startDate AND :endDate AND quality != 'RECOVERY_ONLY'
        """
    )
    fun observeHourlyDeviceMetricsInRange(startDate: String, endDate: String): Flow<List<DateHourDeviceMetricRow>>

    @Query(
        """
        SELECT
            h.hourOfDay AS hourOfDay,
            h.packageName AS packageName,
            a.appName AS appName,
            SUM(h.totalForegroundMs) AS totalForegroundMs,
            SUM(h.onBatteryForegroundMs) AS onBatteryForegroundMs,
            CASE WHEN COUNT(h.attributedMah) > 0 THEN SUM(h.attributedMah) ELSE NULL END AS attributedMah,
            CASE WHEN COUNT(h.attributedEnergyJ) > 0 THEN SUM(h.attributedEnergyJ) ELSE NULL END AS attributedEnergyJ,
            CASE WHEN COUNT(h.wifiRxBytes) > 0 THEN SUM(h.wifiRxBytes) ELSE NULL END AS wifiRxBytes,
            CASE WHEN COUNT(h.wifiTxBytes) > 0 THEN SUM(h.wifiTxBytes) ELSE NULL END AS wifiTxBytes,
            CASE WHEN COUNT(h.mobileRxBytes) > 0 THEN SUM(h.mobileRxBytes) ELSE NULL END AS mobileRxBytes,
            CASE WHEN COUNT(h.mobileTxBytes) > 0 THEN SUM(h.mobileTxBytes) ELSE NULL END AS mobileTxBytes
        FROM hourly_app_aggregates h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        WHERE h.localDate BETWEEN :startDate AND :endDate AND h.measurementQuality != 'RECOVERY_ONLY'
        GROUP BY h.hourOfDay, h.packageName
        ORDER BY h.hourOfDay ASC, totalForegroundMs DESC
        """
    )
    fun observeHourlyAppMetricsInRange(startDate: String, endDate: String): Flow<List<HourlyAppMetricInRangeRow>>

    @Query(
        """
        SELECT localDate, screenOnMs, wholeDeviceDischargeMah, appAttributedMah, totalEnergyJ,
               wifiRxBytes, wifiTxBytes, mobileRxBytes, mobileTxBytes
        FROM daily_aggregates
        WHERE localDate BETWEEN :startDate AND :endDate
        ORDER BY localDate ASC
        """
    )
    fun observeDailyMetricRecordsInRange(startDate: String, endDate: String): Flow<List<DailyDateMetricRow>>

    @Query(
        """
        SELECT
            h.localDate AS localDate,
            h.hourOfDay AS hourOfDay,
            h.packageName AS packageName,
            a.appName AS appName,
            SUM(h.totalForegroundMs) AS totalForegroundMs,
            SUM(h.onBatteryForegroundMs) AS onBatteryForegroundMs,
            CASE WHEN COUNT(h.attributedMah) > 0 THEN SUM(h.attributedMah) ELSE NULL END AS attributedMah,
            CASE WHEN COUNT(h.attributedEnergyJ) > 0 THEN SUM(h.attributedEnergyJ) ELSE NULL END AS attributedEnergyJ,
            CASE WHEN COUNT(h.wifiRxBytes) > 0 THEN SUM(h.wifiRxBytes) ELSE NULL END AS wifiRxBytes,
            CASE WHEN COUNT(h.wifiTxBytes) > 0 THEN SUM(h.wifiTxBytes) ELSE NULL END AS wifiTxBytes,
            CASE WHEN COUNT(h.mobileRxBytes) > 0 THEN SUM(h.mobileRxBytes) ELSE NULL END AS mobileRxBytes,
            CASE WHEN COUNT(h.mobileTxBytes) > 0 THEN SUM(h.mobileTxBytes) ELSE NULL END AS mobileTxBytes
        FROM hourly_app_aggregates h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        WHERE h.measurementQuality != 'RECOVERY_ONLY'
        GROUP BY h.localDate, h.hourOfDay, h.packageName
        ORDER BY h.localDate DESC, h.hourOfDay ASC, totalForegroundMs DESC
        """
    )
    fun observeAllHourlyAppMetricsWithName(): Flow<List<DateHourAppMetricWithNameRow>>

    @Query("SELECT * FROM daily_aggregates WHERE localDate BETWEEN :startDate AND :endDate ORDER BY localDate DESC")
    fun observeDailyAggregatesInRange(startDate: String, endDate: String): Flow<List<DailyAggregateEntity>>

    @Query("SELECT * FROM daily_aggregates ORDER BY localDate ASC")
    fun observeAllDailyAggregatesFull(): Flow<List<DailyAggregateEntity>>

    @Query("SELECT DISTINCT localDate FROM hourly_device_aggregates WHERE quality != 'RECOVERY_ONLY' ORDER BY localDate ASC")
    fun observeHourlyDeviceTrackedDates(): Flow<List<String>>

    @Query("SELECT * FROM daily_aggregates ORDER BY localDate DESC")
    suspend fun getAllDailyAggregatesSync(): List<DailyAggregateEntity>

    @Query("SELECT * FROM daily_aggregates WHERE localDate BETWEEN :startDate AND :endDate ORDER BY localDate ASC")
    suspend fun getDailyAggregatesInRangeSync(startDate: String, endDate: String): List<DailyAggregateEntity>

    @Query(
        """
        SELECT
            h.packageName AS packageName,
            a.appName AS appName,
            a.isSystemApp AS isSystemApp,
            SUM(h.totalForegroundMs) AS totalForegroundMs,
            SUM(h.onBatteryForegroundMs) AS onBatteryForegroundMs,
            SUM(h.chargingForegroundMs) AS chargingForegroundMs,
            SUM(h.sessionCount) AS sessionCount,
            SUM(h.launchCount) AS launchCount,
            CASE WHEN COUNT(h.attributedMah) > 0 THEN SUM(h.attributedMah) ELSE NULL END AS attributedMah,
            CASE WHEN COUNT(h.attributedEnergyJ) > 0 THEN SUM(h.attributedEnergyJ) ELSE NULL END AS attributedEnergyJ,
            CASE WHEN COUNT(h.wifiRxBytes) > 0 THEN SUM(h.wifiRxBytes) ELSE NULL END AS wifiRxBytes,
            CASE WHEN COUNT(h.wifiTxBytes) > 0 THEN SUM(h.wifiTxBytes) ELSE NULL END AS wifiTxBytes,
            CASE WHEN COUNT(h.mobileRxBytes) > 0 THEN SUM(h.mobileRxBytes) ELSE NULL END AS mobileRxBytes,
            CASE WHEN COUNT(h.mobileTxBytes) > 0 THEN SUM(h.mobileTxBytes) ELSE NULL END AS mobileTxBytes
        FROM hourly_app_aggregates h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        WHERE h.localDate BETWEEN :startDate AND :endDate AND h.measurementQuality != 'RECOVERY_ONLY'
        GROUP BY h.packageName
        ORDER BY totalForegroundMs DESC
        """
    )
    fun observeAppUsageSummaryInRange(startDate: String, endDate: String): Flow<List<AppUsageSummaryRow>>

    @Query(
        """
        SELECT
            h.packageName AS packageName,
            a.appName AS appName,
            a.isSystemApp AS isSystemApp,
            SUM(h.totalForegroundMs) AS totalForegroundMs,
            SUM(h.onBatteryForegroundMs) AS onBatteryForegroundMs,
            SUM(h.chargingForegroundMs) AS chargingForegroundMs,
            SUM(h.sessionCount) AS sessionCount,
            SUM(h.launchCount) AS launchCount,
            CASE WHEN COUNT(h.attributedMah) > 0 THEN SUM(h.attributedMah) ELSE NULL END AS attributedMah,
            CASE WHEN COUNT(h.attributedEnergyJ) > 0 THEN SUM(h.attributedEnergyJ) ELSE NULL END AS attributedEnergyJ,
            CASE WHEN COUNT(h.wifiRxBytes) > 0 THEN SUM(h.wifiRxBytes) ELSE NULL END AS wifiRxBytes,
            CASE WHEN COUNT(h.wifiTxBytes) > 0 THEN SUM(h.wifiTxBytes) ELSE NULL END AS wifiTxBytes,
            CASE WHEN COUNT(h.mobileRxBytes) > 0 THEN SUM(h.mobileRxBytes) ELSE NULL END AS mobileRxBytes,
            CASE WHEN COUNT(h.mobileTxBytes) > 0 THEN SUM(h.mobileTxBytes) ELSE NULL END AS mobileTxBytes
        FROM hourly_app_aggregates h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        WHERE h.hourStartEpoch >= :startHourEpoch AND h.hourStartEpoch <= :endHourEpoch AND h.measurementQuality != 'RECOVERY_ONLY'
        GROUP BY h.packageName
        ORDER BY totalForegroundMs DESC
        """
    )
    fun observeAppUsageSummaryByEpochRange(startHourEpoch: Long, endHourEpoch: Long): Flow<List<AppUsageSummaryRow>>

    @Query(
        """
        SELECT
            h.packageName AS packageName,
            a.appName AS appName,
            a.isSystemApp AS isSystemApp,
            SUM(h.totalForegroundMs) AS totalForegroundMs,
            SUM(h.onBatteryForegroundMs) AS onBatteryForegroundMs,
            SUM(h.chargingForegroundMs) AS chargingForegroundMs,
            SUM(h.sessionCount) AS sessionCount,
            SUM(h.launchCount) AS launchCount,
            CASE WHEN COUNT(h.attributedMah) > 0 THEN SUM(h.attributedMah) ELSE NULL END AS attributedMah,
            CASE WHEN COUNT(h.attributedEnergyJ) > 0 THEN SUM(h.attributedEnergyJ) ELSE NULL END AS attributedEnergyJ,
            CASE WHEN COUNT(h.wifiRxBytes) > 0 THEN SUM(h.wifiRxBytes) ELSE NULL END AS wifiRxBytes,
            CASE WHEN COUNT(h.wifiTxBytes) > 0 THEN SUM(h.wifiTxBytes) ELSE NULL END AS wifiTxBytes,
            CASE WHEN COUNT(h.mobileRxBytes) > 0 THEN SUM(h.mobileRxBytes) ELSE NULL END AS mobileRxBytes,
            CASE WHEN COUNT(h.mobileTxBytes) > 0 THEN SUM(h.mobileTxBytes) ELSE NULL END AS mobileTxBytes
        FROM hourly_app_aggregates h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        WHERE h.measurementQuality != 'RECOVERY_ONLY'
        GROUP BY h.packageName
        ORDER BY totalForegroundMs DESC
        """
    )
    fun observeAllTimeAppUsageSummary(): Flow<List<AppUsageSummaryRow>>

    @Query(
        """
        SELECT * FROM hourly_app_aggregates
        WHERE packageName = :packageName AND localDate BETWEEN :startDate AND :endDate AND measurementQuality != 'RECOVERY_ONLY'
        ORDER BY hourStartEpoch DESC
        """
    )
    fun observeAppHourlyHistory(
        packageName: String,
        startDate: String,
        endDate: String
    ): Flow<List<HourlyAppAggregateEntity>>

    @Query(
        """
        SELECT
            h.packageName AS packageName,
            a.appName AS appName,
            a.isSystemApp AS isSystemApp,
            h.localDate AS localDate,
            SUM(h.totalForegroundMs) AS totalForegroundMs,
            SUM(h.onBatteryForegroundMs) AS onBatteryForegroundMs,
            SUM(h.chargingForegroundMs) AS chargingForegroundMs,
            SUM(h.sessionCount) AS sessionCount,
            SUM(h.launchCount) AS launchCount,
            CASE WHEN COUNT(h.attributedMah) > 0 THEN SUM(h.attributedMah) ELSE NULL END AS attributedMah,
            CASE WHEN COUNT(h.attributedEnergyJ) > 0 THEN SUM(h.attributedEnergyJ) ELSE NULL END AS attributedEnergyJ,
            CASE WHEN COUNT(h.wifiRxBytes) > 0 THEN SUM(h.wifiRxBytes) ELSE NULL END AS wifiRxBytes,
            CASE WHEN COUNT(h.wifiTxBytes) > 0 THEN SUM(h.wifiTxBytes) ELSE NULL END AS wifiTxBytes,
            CASE WHEN COUNT(h.mobileRxBytes) > 0 THEN SUM(h.mobileRxBytes) ELSE NULL END AS mobileRxBytes,
            CASE WHEN COUNT(h.mobileTxBytes) > 0 THEN SUM(h.mobileTxBytes) ELSE NULL END AS mobileTxBytes
        FROM hourly_app_aggregates h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        WHERE h.measurementQuality != 'RECOVERY_ONLY'
        GROUP BY h.packageName, h.localDate
        """
    )
    fun observeAllAppDailyRecords(): Flow<List<AppDailyRecordRow>>

    @Query(
        """
        SELECT * FROM hourly_app_aggregates
        WHERE packageName = :packageName AND measurementQuality != 'RECOVERY_ONLY'
        ORDER BY hourStartEpoch DESC
        LIMIT 10000
        """
    )
    fun observeAppLifetimeHourlyHistory(packageName: String): Flow<List<HourlyAppAggregateEntity>>

    @Query(
        """
        SELECT * FROM hourly_app_aggregates
        WHERE hourStartEpoch = :hourStartEpoch AND measurementQuality != 'RECOVERY_ONLY'
        ORDER BY totalForegroundMs DESC
        """
    )
    suspend fun getAppsForSpecificHour(hourStartEpoch: Long): List<HourlyAppAggregateEntity>

    @Query(
        """
        SELECT
            year,
            SUM(screenOnMs) AS screenOnMs,
            SUM(combinedAppForegroundMs) AS combinedAppForegroundMs,
            COUNT(*) AS activeDays,
            CASE WHEN COUNT(wholeDeviceDischargeMah) > 0 THEN SUM(wholeDeviceDischargeMah) ELSE NULL END AS wholeDeviceDischargeMah,
            CASE WHEN COUNT(totalEnergyJ) > 0 THEN SUM(totalEnergyJ) ELSE NULL END AS totalEnergyJ,
            CASE WHEN COUNT(wifiRxBytes) > 0 OR COUNT(wifiTxBytes) > 0 THEN SUM(COALESCE(wifiRxBytes, 0) + COALESCE(wifiTxBytes, 0)) ELSE NULL END AS wifiTotalBytes,
            CASE WHEN COUNT(mobileRxBytes) > 0 OR COUNT(mobileTxBytes) > 0 THEN SUM(COALESCE(mobileRxBytes, 0) + COALESCE(mobileTxBytes, 0)) ELSE NULL END AS mobileTotalBytes
        FROM daily_aggregates
        GROUP BY year
        ORDER BY year DESC
        """
    )
    fun observeYearlySummaries(): Flow<List<YearSummaryRow>>

    @Query(
        """
        SELECT
            year,
            month,
            SUM(screenOnMs) AS screenOnMs,
            SUM(combinedAppForegroundMs) AS combinedAppForegroundMs,
            COUNT(*) AS activeDays,
            CASE WHEN COUNT(wholeDeviceDischargeMah) > 0 THEN SUM(wholeDeviceDischargeMah) ELSE NULL END AS wholeDeviceDischargeMah,
            CASE WHEN COUNT(totalEnergyJ) > 0 THEN SUM(totalEnergyJ) ELSE NULL END AS totalEnergyJ,
            CASE WHEN COUNT(wifiRxBytes) > 0 OR COUNT(wifiTxBytes) > 0 THEN SUM(COALESCE(wifiRxBytes, 0) + COALESCE(wifiTxBytes, 0)) ELSE NULL END AS wifiTotalBytes,
            CASE WHEN COUNT(mobileRxBytes) > 0 OR COUNT(mobileTxBytes) > 0 THEN SUM(COALESCE(mobileRxBytes, 0) + COALESCE(mobileTxBytes, 0)) ELSE NULL END AS mobileTotalBytes
        FROM daily_aggregates
        WHERE year = :year
        GROUP BY year, month
        ORDER BY month DESC
        """
    )
    fun observeMonthlySummaries(year: Int): Flow<List<MonthSummaryRow>>

    @Query("SELECT * FROM daily_aggregates WHERE year = :year AND month = :month ORDER BY dayOfMonth DESC")
    fun observeDailySummariesForMonth(year: Int, month: Int): Flow<List<DailyAggregateEntity>>

    @Query("SELECT COUNT(*) FROM hourly_app_aggregates WHERE measurementQuality != 'RECOVERY_ONLY'")
    suspend fun countHourlyAppAggregates(): Int

    @Query("SELECT COUNT(*) FROM hourly_device_aggregates WHERE quality != 'RECOVERY_ONLY'")
    suspend fun countHourlyDeviceAggregates(): Int

    @Query("SELECT COUNT(*) FROM daily_aggregates")
    suspend fun countDailyAggregates(): Int

    // Selective deletion (independent of USB, Charging, and Recovered H columns)
    @Query(
        """
        UPDATE hourly_app_aggregates
        SET totalForegroundMs = 0, onBatteryForegroundMs = 0, chargingForegroundMs = 0,
            sessionCount = 0, launchCount = 0, attributedMah = NULL, attributedEnergyJ = NULL,
            wifiRxBytes = NULL, wifiTxBytes = NULL, mobileRxBytes = NULL, mobileTxBytes = NULL,
            measurementQuality = 'RECOVERY_ONLY', confidence = 0.0, sourceTier = 'RECOVERY_ONLY'
        WHERE localDate BETWEEN :startDate AND :endDate
          AND (recoveredQuality != '' OR recoveredForegroundMs > 0 OR recoveredSessionCount > 0
               OR recoveredAttributedMah IS NOT NULL OR recoveredAttributedEnergyJ IS NOT NULL
               OR recoveredWifiRxBytes IS NOT NULL OR recoveredWifiTxBytes IS NOT NULL
               OR recoveredMobileRxBytes IS NOT NULL OR recoveredMobileTxBytes IS NOT NULL)
        """
    )
    suspend fun clearMeasuredAppColumnsInRangeWhereRecovered(startDate: String, endDate: String)

    @Query(
        """
        DELETE FROM hourly_app_aggregates
        WHERE localDate BETWEEN :startDate AND :endDate
          AND recoveredQuality = '' AND recoveredForegroundMs = 0 AND recoveredSessionCount = 0
          AND recoveredAttributedMah IS NULL AND recoveredAttributedEnergyJ IS NULL
          AND recoveredWifiRxBytes IS NULL AND recoveredWifiTxBytes IS NULL
          AND recoveredMobileRxBytes IS NULL AND recoveredMobileTxBytes IS NULL
        """
    )
    suspend fun deleteEmptyAppUsageInRange(startDate: String, endDate: String)

    @Transaction
    suspend fun deleteAppUsageInRange(startDate: String, endDate: String) {
        clearMeasuredAppColumnsInRangeWhereRecovered(startDate, endDate)
        deleteEmptyAppUsageInRange(startDate, endDate)
    }

    @Query("DELETE FROM raw_foreground_sessions WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteRawForegroundInRange(startDate: String, endDate: String)

    @Query(
        """
        UPDATE hourly_device_aggregates
        SET screenOnMs = 0, screenOffMs = 0, wholeDeviceDischargeMah = NULL,
            screenOnDischargeMah = NULL, screenOffDischargeMah = NULL, appAttributedMah = NULL,
            unallocatedMah = NULL, reconciliationAdjustmentMah = NULL, totalEnergyJ = NULL,
            screenOffEnergyJ = NULL, wifiRxBytes = NULL, wifiTxBytes = NULL,
            mobileRxBytes = NULL, mobileTxBytes = NULL, quality = 'RECOVERY_ONLY', confidence = 0.0
        WHERE localDate BETWEEN :startDate AND :endDate
          AND (recoveredQuality != '' OR recoveredScreenOnMs > 0 OR recoveredScreenOffMs > 0
               OR recoveredWholeDeviceDischargeMah IS NOT NULL OR recoveredScreenOnDischargeMah IS NOT NULL
               OR recoveredScreenOffDischargeMah IS NOT NULL OR recoveredTotalEnergyJ IS NOT NULL
               OR recoveredWifiRxBytes IS NOT NULL OR recoveredWifiTxBytes IS NOT NULL
               OR recoveredMobileRxBytes IS NOT NULL OR recoveredMobileTxBytes IS NOT NULL)
        """
    )
    suspend fun clearMeasuredDeviceColumnsInRangeWhereRecovered(startDate: String, endDate: String)

    @Query(
        """
        DELETE FROM hourly_device_aggregates
        WHERE localDate BETWEEN :startDate AND :endDate
          AND recoveredQuality = '' AND recoveredScreenOnMs = 0 AND recoveredScreenOffMs = 0
          AND recoveredWholeDeviceDischargeMah IS NULL AND recoveredScreenOnDischargeMah IS NULL
          AND recoveredScreenOffDischargeMah IS NULL AND recoveredTotalEnergyJ IS NULL
          AND recoveredWifiRxBytes IS NULL AND recoveredWifiTxBytes IS NULL
          AND recoveredMobileRxBytes IS NULL AND recoveredMobileTxBytes IS NULL
        """
    )
    suspend fun deleteEmptyScreenTimeDeviceHourlyInRange(startDate: String, endDate: String)

    @Transaction
    suspend fun deleteScreenTimeDeviceHourlyInRange(startDate: String, endDate: String) {
        clearMeasuredDeviceColumnsInRangeWhereRecovered(startDate, endDate)
        deleteEmptyScreenTimeDeviceHourlyInRange(startDate, endDate)
    }

    @Query("DELETE FROM daily_aggregates WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteDailyAggregatesInRange(startDate: String, endDate: String)

    @Query("DELETE FROM raw_screen_sessions WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteRawScreenInRange(startDate: String, endDate: String)

    @Query(
        """
        UPDATE hourly_app_aggregates
        SET wifiRxBytes = NULL, wifiTxBytes = NULL, mobileRxBytes = NULL, mobileTxBytes = NULL
        WHERE localDate BETWEEN :startDate AND :endDate
        """
    )
    suspend fun clearAppNetworkInRange(startDate: String, endDate: String)

    @Query(
        """
        UPDATE hourly_device_aggregates
        SET wifiRxBytes = NULL, wifiTxBytes = NULL, mobileRxBytes = NULL, mobileTxBytes = NULL
        WHERE localDate BETWEEN :startDate AND :endDate
        """
    )
    suspend fun clearDeviceNetworkHourlyInRange(startDate: String, endDate: String)

    @Query(
        """
        UPDATE daily_aggregates
        SET wifiRxBytes = NULL, wifiTxBytes = NULL, mobileRxBytes = NULL, mobileTxBytes = NULL
        WHERE localDate BETWEEN :startDate AND :endDate
        """
    )
    suspend fun clearDeviceNetworkDailyInRange(startDate: String, endDate: String)

    // Complete-day purge queries (removes every trace by both localDate and epoch window)
    @Query(
        """
        DELETE FROM hourly_app_aggregates
        WHERE localDate BETWEEN :startDate AND :endDate
           OR (hourStartEpoch >= :startMs AND hourStartEpoch <= :endMs)
        """
    )
    suspend fun deleteAppUsageCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)

    @Query(
        """
        DELETE FROM raw_foreground_sessions
        WHERE localDate BETWEEN :startDate AND :endDate
           OR (startTime >= :startMs AND startTime <= :endMs)
        """
    )
    suspend fun deleteRawForegroundCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)

    @Query(
        """
        DELETE FROM hourly_device_aggregates
        WHERE localDate BETWEEN :startDate AND :endDate
           OR (hourStartEpoch >= :startMs AND hourStartEpoch <= :endMs)
        """
    )
    suspend fun deleteScreenTimeDeviceHourlyCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)

    @Query(
        """
        DELETE FROM raw_screen_sessions
        WHERE localDate BETWEEN :startDate AND :endDate
           OR (startTime >= :startMs AND startTime <= :endMs)
        """
    )
    suspend fun deleteRawScreenCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)

    @Query(
        """
        DELETE FROM app_identities
        WHERE packageName NOT IN (SELECT DISTINCT packageName FROM hourly_app_aggregates)
          AND packageName NOT IN (SELECT DISTINCT packageName FROM raw_foreground_sessions)
          AND packageName NOT IN (SELECT DISTINCT packageName FROM true_battery_hourly_app)
        """
    )
    suspend fun pruneOrphanedAppIdentities()
}

@Dao
interface BatteryDao {
    @Insert
    suspend fun insertSession(session: BatterySessionEntity): Long

    @Update
    suspend fun updateSession(session: BatterySessionEntity)

    @Query("SELECT * FROM battery_sessions WHERE id = :id LIMIT 1")
    suspend fun getSessionById(id: Long): BatterySessionEntity?

    @Query("SELECT * FROM battery_sessions WHERE id = :id LIMIT 1")
    fun observeSessionById(id: Long): Flow<BatterySessionEntity?>

    @Query("SELECT * FROM battery_sessions WHERE isFinalized = 0 ORDER BY startTime DESC, id DESC LIMIT 1")
    suspend fun getActiveSession(): BatterySessionEntity?

    @Query("SELECT * FROM battery_sessions WHERE isFinalized = 0 ORDER BY startTime DESC, id DESC")
    suspend fun getAllActiveSessions(): List<BatterySessionEntity>

    @Query("SELECT * FROM battery_sessions WHERE sessionType = :type ORDER BY isFinalized ASC, COALESCE(endTime, startTime + durationMs + totalGapMs) DESC, id DESC LIMIT 1")
    suspend fun getLatestSessionOfType(type: String): BatterySessionEntity?

    @Query("SELECT MAX(timestamp) FROM raw_battery_samples WHERE sessionId = :sessionId")
    suspend fun getLatestSampleTimestampForSession(sessionId: Long): Long?

    @Query("SELECT * FROM battery_sessions ORDER BY startTime DESC LIMIT 200")
    fun observeRecentSessions(): Flow<List<BatterySessionEntity>>

    @Query("SELECT * FROM battery_sessions WHERE sessionType = 'DISCHARGING' AND isFinalized = 1 ORDER BY startTime DESC LIMIT :limit")
    suspend fun getRecentCompletedDischargingSessions(limit: Int = 60): List<BatterySessionEntity>

    @Query("DELETE FROM battery_health_records WHERE sessionId = :sessionId")
    suspend fun deleteHealthRecordForSession(sessionId: Long)

    @Query("SELECT * FROM battery_sessions WHERE localDate BETWEEN :startDate AND :endDate ORDER BY startTime DESC")
    fun observeSessionsInRange(startDate: String, endDate: String): Flow<List<BatterySessionEntity>>

    @Query("SELECT * FROM battery_sessions ORDER BY startTime ASC")
    fun observeAllBatterySessionsForAnalytics(): Flow<List<BatterySessionEntity>>

    @Query("SELECT COUNT(*) FROM battery_sessions WHERE sessionType = 'CHARGING' AND localDate = :localDate")
    suspend fun countChargingSessionsForDate(localDate: String): Int

    @Query("SELECT COUNT(*) FROM battery_sessions")
    suspend fun countBatterySessions(): Int

    @Insert
    suspend fun insertSample(sample: RawBatterySampleEntity): Long

    @Query("SELECT * FROM raw_battery_samples WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getSamplesForSession(sessionId: Long): List<RawBatterySampleEntity>

    @Query("SELECT * FROM raw_battery_samples WHERE sessionId = :sessionId ORDER BY timestamp ASC LIMIT :limit OFFSET :offset")
    suspend fun getSamplesForSessionPaged(sessionId: Long, limit: Int, offset: Int): List<RawBatterySampleEntity>

    @Query("SELECT COUNT(*) FROM raw_battery_samples WHERE sessionId = :sessionId")
    suspend fun countSamplesForSession(sessionId: Long): Int

    @Query("SELECT COUNT(*) FROM raw_battery_samples")
    suspend fun countAllRawSamples(): Int

    @Query(
        """
        DELETE FROM raw_battery_samples
        WHERE sessionId IN (
            SELECT id FROM battery_sessions
            WHERE isFinalized = 1 AND endTime IS NOT NULL AND endTime < :cutoffEpochMs AND compressedProfileJson != ''
        )
        """
    )
    suspend fun deleteExpiredRawBatterySamples(cutoffEpochMs: Long): Int

    @Query("SELECT * FROM battery_sessions ORDER BY startTime ASC")
    suspend fun getAllBatterySessionsSync(): List<BatterySessionEntity>

    @Query("SELECT * FROM raw_battery_samples ORDER BY timestamp ASC")
    suspend fun getAllRawBatterySamplesSync(): List<RawBatterySampleEntity>

    @Query("SELECT * FROM battery_health_records ORDER BY timestamp ASC")
    suspend fun getAllBatteryHealthRecordsSync(): List<BatteryHealthRecordEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHealthRecord(record: BatteryHealthRecordEntity)

    @Query(
        """
        SELECT * FROM battery_health_records
        WHERE sessionType = :type AND isOutlier = 0
        ORDER BY timestamp DESC
        LIMIT :limit
        """
    )
    fun observeLatestHealthRecords(type: String, limit: Int = 100): Flow<List<BatteryHealthRecordEntity>>

    @Query(
        """
        SELECT * FROM battery_health_records
        WHERE sessionType = :type AND isOutlier = 0 AND timestamp >= :sinceEpochMs
        ORDER BY timestamp DESC
        """
    )
    fun observeHealthRecordsSince(type: String, sinceEpochMs: Long): Flow<List<BatteryHealthRecordEntity>>

    @Query("SELECT * FROM battery_health_records ORDER BY timestamp DESC")
    fun observeAllHealthRecords(): Flow<List<BatteryHealthRecordEntity>>

    @Query("DELETE FROM battery_sessions WHERE sessionType = 'DISCHARGING' AND localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteDischargeSessionsInRange(startDate: String, endDate: String)

    @Query("DELETE FROM battery_sessions WHERE sessionType = 'CHARGING' AND localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteChargingSessionsInRange(startDate: String, endDate: String)

    @Query("DELETE FROM battery_sessions WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteAllBatterySessionsInRange(startDate: String, endDate: String)

    @Query("DELETE FROM raw_battery_samples WHERE timestamp BETWEEN :startMs AND :endMs")
    suspend fun deleteRawSamplesInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM battery_health_records WHERE timestamp BETWEEN :startMs AND :endMs")
    suspend fun deleteHealthRecordsInRange(startMs: Long, endMs: Long)

    @Query(
        """
        DELETE FROM raw_battery_samples
        WHERE (timestamp BETWEEN :startMs AND :endMs)
           OR sessionId IN (
               SELECT id FROM battery_sessions
               WHERE localDate BETWEEN :startDate AND :endDate
                  OR (startTime >= :startMs AND startTime <= :endMs)
           )
        """
    )
    suspend fun deleteRawSamplesCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)

    @Query(
        """
        DELETE FROM battery_health_records
        WHERE (timestamp BETWEEN :startMs AND :endMs)
           OR sessionId IN (
               SELECT id FROM battery_sessions
               WHERE localDate BETWEEN :startDate AND :endDate
                  OR (startTime >= :startMs AND startTime <= :endMs)
           )
        """
    )
    suspend fun deleteHealthRecordsCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)

    @Query(
        """
        DELETE FROM battery_sessions
        WHERE localDate BETWEEN :startDate AND :endDate
           OR (startTime >= :startMs AND startTime <= :endMs)
        """
    )
    suspend fun deleteAllBatterySessionsCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)

    @Query("SELECT COUNT(*) AS sampleCount, MAX(timestamp) AS maxTimestamp, MAX(id) AS maxId FROM raw_battery_samples WHERE sessionId = :sessionId")
    suspend fun getSampleWatermarkForSession(sessionId: Long): BatterySampleWatermark

    @Query("SELECT * FROM battery_session_checkpoints WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getCheckpointForSession(sessionId: Long): BatterySessionCheckpointEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpoint(checkpoint: BatterySessionCheckpointEntity)

    @Query("DELETE FROM battery_session_checkpoints WHERE sessionId = :sessionId")
    suspend fun deleteCheckpointForSession(sessionId: Long)

    @Query("DELETE FROM battery_session_checkpoints")
    suspend fun deleteAllCheckpoints()

    @Query(
        """
        DELETE FROM battery_session_checkpoints
        WHERE sessionId IN (
            SELECT id FROM battery_sessions
            WHERE localDate BETWEEN :startDate AND :endDate
               OR (startTime >= :startMs AND startTime <= :endMs)
        )
           OR (lastSampleTimestamp BETWEEN :startMs AND :endMs)
        """
    )
    suspend fun deleteCheckpointsCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)
}

@Dao
interface UsbAndPowerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsbDevice(device: UsbDeviceEntity)

    @Query("SELECT * FROM usb_devices WHERE deviceKey = :key LIMIT 1")
    suspend fun getUsbDevice(key: String): UsbDeviceEntity?

    @Query("SELECT * FROM usb_devices ORDER BY lastSeenAt DESC")
    fun observeAllUsbDevices(): Flow<List<UsbDeviceEntity>>

    @Insert
    suspend fun insertUsbConnectionEvent(event: UsbConnectionEventEntity): Long

    @Update
    suspend fun updateUsbConnectionEvent(event: UsbConnectionEventEntity)

    @Query("SELECT * FROM usb_connection_events WHERE detachedAt IS NULL")
    suspend fun getOpenUsbConnectionEvents(): List<UsbConnectionEventEntity>

    @Query("SELECT * FROM usb_connection_events WHERE deviceKey = :deviceKey AND detachedAt IS NULL ORDER BY attachedAt DESC LIMIT 1")
    suspend fun getOpenConnectionForDevice(deviceKey: String): UsbConnectionEventEntity?

    @Query("SELECT * FROM usb_connection_events ORDER BY attachedAt DESC LIMIT 500")
    fun observeAllUsbConnectionEvents(): Flow<List<UsbConnectionEventEntity>>

    @Query("SELECT * FROM usb_connection_events ORDER BY attachedAt DESC")
    suspend fun getAllUsbConnectionEventsSync(): List<UsbConnectionEventEntity>

    @Query("SELECT * FROM usb_devices")
    suspend fun getAllUsbDevicesSync(): List<UsbDeviceEntity>

    @Query("SELECT COUNT(*) FROM usb_connection_events WHERE localDate = :localDate")
    suspend fun countUsbConnectionsForDate(localDate: String): Int

    @Query("SELECT COUNT(*) FROM usb_connection_events WHERE deviceKey = :deviceKey")
    suspend fun countUsbConnectionsForDevice(deviceKey: String): Int

    @Query("UPDATE usb_devices SET totalInsertions = :totalInsertions WHERE deviceKey = :deviceKey")
    suspend fun updateUsbDeviceTotalInsertions(deviceKey: String, totalInsertions: Int)

    @Insert
    suspend fun insertExternalPowerEvent(event: ExternalPowerEventEntity): Long

    @Update
    suspend fun updateExternalPowerEvent(event: ExternalPowerEventEntity)

    @Query("SELECT * FROM external_power_events WHERE endTime IS NULL ORDER BY startTime DESC LIMIT 1")
    suspend fun getActiveExternalPowerEvent(): ExternalPowerEventEntity?

    @Query("SELECT * FROM external_power_events ORDER BY startTime DESC LIMIT 500")
    fun observeExternalPowerEvents(): Flow<List<ExternalPowerEventEntity>>

    @Query("SELECT * FROM external_power_events ORDER BY startTime DESC")
    suspend fun getAllExternalPowerEventsSync(): List<ExternalPowerEventEntity>

    @Query("DELETE FROM usb_connection_events WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteUsbEventsInRange(startDate: String, endDate: String)

    @Query("DELETE FROM usb_devices WHERE deviceKey NOT IN (SELECT DISTINCT deviceKey FROM usb_connection_events)")
    suspend fun pruneOrphanedUsbDevices()

    @Query("DELETE FROM external_power_events WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteExternalPowerEventsInRange(startDate: String, endDate: String)

    @Query(
        """
        DELETE FROM usb_connection_events
        WHERE localDate BETWEEN :startDate AND :endDate
           OR (attachedAt >= :startMs AND attachedAt <= :endMs)
        """
    )
    suspend fun deleteUsbEventsCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)

    @Query(
        """
        DELETE FROM external_power_events
        WHERE localDate BETWEEN :startDate AND :endDate
           OR (startTime >= :startMs AND startTime <= :endMs)
        """
    )
    suspend fun deleteExternalPowerEventsCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)
}

@Dao
interface MonitoringEventDao {
    @Insert
    suspend fun insert(event: MonitoringEventEntity): Long

    @Query("SELECT * FROM monitoring_events ORDER BY timestamp DESC LIMIT 100")
    fun observeRecentEvents(): Flow<List<MonitoringEventEntity>>

    @Query("SELECT * FROM monitoring_events WHERE category = :category ORDER BY timestamp DESC LIMIT 1")
    suspend fun getLatestByCategory(category: String): MonitoringEventEntity?

    @Query("SELECT * FROM monitoring_events ORDER BY timestamp ASC")
    suspend fun getAllEventsSync(): List<MonitoringEventEntity>

    @Query("SELECT timestamp FROM monitoring_events ORDER BY timestamp ASC")
    fun observeAllMonitoringEventTimestamps(): Flow<List<Long>>

    @Query("DELETE FROM monitoring_events WHERE timestamp BETWEEN :startMs AND :endMs")
    suspend fun deleteEventsInRange(startMs: Long, endMs: Long)

    @Query("DELETE FROM monitoring_events WHERE timestamp < :cutoffEpochMs")
    suspend fun pruneOldEvents(cutoffEpochMs: Long)
}

@Dao
interface TrueBatteryDao {
    @Query("SELECT * FROM true_battery_hourly_app WHERE packageName = :pkg AND hourStartEpoch = :hourStartEpoch LIMIT 1")
    suspend fun getHourlyApp(pkg: String, hourStartEpoch: Long): TrueBatteryHourlyAppEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHourlyApp(entity: TrueBatteryHourlyAppEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHourlyApps(entities: List<TrueBatteryHourlyAppEntity>)

    @Query("SELECT * FROM true_battery_hourly_device WHERE hourStartEpoch = :hourStartEpoch LIMIT 1")
    suspend fun getHourlyDevice(hourStartEpoch: Long): TrueBatteryHourlyDeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHourlyDevice(entity: TrueBatteryHourlyDeviceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHourlyDevices(entities: List<TrueBatteryHourlyDeviceEntity>)

    @Query("SELECT * FROM true_battery_hourly_app WHERE hourStartEpoch >= :startEpoch AND hourStartEpoch <= :endEpoch ORDER BY hourStartEpoch ASC")
    fun observeHourlyAppsInEpochRange(startEpoch: Long, endEpoch: Long): Flow<List<TrueBatteryHourlyAppEntity>>

    @Query("SELECT * FROM true_battery_hourly_app WHERE localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch ASC")
    fun observeHourlyAppsInDateRange(startDate: String, endDate: String): Flow<List<TrueBatteryHourlyAppEntity>>

    @Query("SELECT * FROM true_battery_hourly_app ORDER BY hourStartEpoch ASC")
    fun observeAllHourlyApps(): Flow<List<TrueBatteryHourlyAppEntity>>

    @Query("SELECT * FROM true_battery_hourly_app ORDER BY hourStartEpoch ASC")
    suspend fun getAllHourlyAppsSync(): List<TrueBatteryHourlyAppEntity>

    @Query("SELECT * FROM true_battery_hourly_app WHERE packageName = :packageName ORDER BY hourStartEpoch DESC")
    fun observeAppLifetimeHourlyHistory(packageName: String): Flow<List<TrueBatteryHourlyAppEntity>>

    @Query("SELECT * FROM true_battery_hourly_app WHERE packageName = :packageName AND localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch DESC")
    fun observeAppHourlyHistoryInRange(packageName: String, startDate: String, endDate: String): Flow<List<TrueBatteryHourlyAppEntity>>

    @Query("SELECT * FROM true_battery_hourly_device WHERE hourStartEpoch >= :startEpoch AND hourStartEpoch <= :endEpoch ORDER BY hourStartEpoch ASC")
    fun observeHourlyDevicesInEpochRange(startEpoch: Long, endEpoch: Long): Flow<List<TrueBatteryHourlyDeviceEntity>>

    @Query("SELECT * FROM true_battery_hourly_device WHERE localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch ASC")
    fun observeHourlyDevicesInDateRange(startDate: String, endDate: String): Flow<List<TrueBatteryHourlyDeviceEntity>>

    @Query("SELECT * FROM true_battery_hourly_device ORDER BY hourStartEpoch ASC")
    fun observeAllHourlyDevices(): Flow<List<TrueBatteryHourlyDeviceEntity>>

    @Query("SELECT * FROM true_battery_hourly_device ORDER BY hourStartEpoch ASC")
    suspend fun getAllHourlyDevicesSync(): List<TrueBatteryHourlyDeviceEntity>

    @Query("SELECT COUNT(*) FROM true_battery_hourly_app")
    suspend fun countHourlyAppRows(): Int

    @Query("SELECT COUNT(*) FROM true_battery_hourly_device")
    suspend fun countHourlyDeviceRows(): Int

    @Query("SELECT * FROM true_battery_uid_checkpoints")
    suspend fun getAllCheckpointsSync(): List<TrueBatteryCheckpointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckpoints(checkpoints: List<TrueBatteryCheckpointEntity>)

    @Query("DELETE FROM true_battery_uid_checkpoints")
    suspend fun clearAllCheckpoints()

    @Query("DELETE FROM true_battery_hourly_app WHERE hourStartEpoch IN (:hours) AND measurementClassification != 'MEASURED'")
    suspend fun deleteNonMeasuredHourlyAppsByHours(hours: List<Long>): Int

    @Query("DELETE FROM true_battery_hourly_app WHERE measurementClassification != 'MEASURED'")
    suspend fun deleteAllNonMeasuredApps(): Int

    @Query("DELETE FROM true_battery_hourly_device WHERE measurementClassification != 'MEASURED'")
    suspend fun deleteAllNonMeasuredDevices(): Int

    @Query("DELETE FROM true_battery_hourly_app WHERE totalMah <= 0.0001")
    suspend fun deleteZeroMahMeasuredApps(): Int

    @Query("DELETE FROM true_battery_hourly_app WHERE id IN (:ids)")
    suspend fun deleteHourlyAppsByIds(ids: List<Long>): Int

    @Query("DELETE FROM true_battery_hourly_app WHERE packageName IN (:packages)")
    suspend fun deleteHourlyAppsByPackages(packages: List<String>): Int

    @Query("DELETE FROM true_battery_hourly_device WHERE hourStartEpoch IN (:hours)")
    suspend fun deleteHourlyDeviceByHours(hours: List<Long>): Int

    @Query("DELETE FROM true_battery_hourly_app WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteHourlyAppInDateRange(startDate: String, endDate: String)

    @Query("DELETE FROM true_battery_hourly_device WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteHourlyDeviceInDateRange(startDate: String, endDate: String)

    @Query(
        """
        DELETE FROM true_battery_hourly_app
        WHERE localDate BETWEEN :startDate AND :endDate
           OR (hourStartEpoch >= :startMs AND hourStartEpoch <= :endMs)
        """
    )
    suspend fun deleteHourlyAppCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)

    @Query(
        """
        DELETE FROM true_battery_hourly_device
        WHERE localDate BETWEEN :startDate AND :endDate
           OR (hourStartEpoch >= :startMs AND hourStartEpoch <= :endMs)
        """
    )
    suspend fun deleteHourlyDeviceCompleteInRange(startDate: String, endDate: String, startMs: Long, endMs: Long)
}

@Dao
interface NetworkMonitoringDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSessionIfAbsent(session: MonitoringSessionEntity): Long

    @Update
    suspend fun updateSession(session: MonitoringSessionEntity)

    @Transaction
    suspend fun upsertSession(session: MonitoringSessionEntity) {
        if (insertSessionIfAbsent(session) == -1L) {
            updateSession(session)
        }
    }

    @Query("SELECT * FROM monitoring_sessions WHERE sessionId = :sessionId LIMIT 1")
    suspend fun getSessionById(sessionId: String): MonitoringSessionEntity?

    @Query("SELECT * FROM monitoring_sessions WHERE sessionId = :sessionId LIMIT 1")
    fun observeSessionById(sessionId: String): Flow<MonitoringSessionEntity?>

    @Query(
        """
        SELECT * FROM monitoring_sessions
        WHERE status IN ('ACTIVE', 'WAITING_FOR_CONNECTION')
        ORDER BY updatedAtMs DESC, startTimeMs DESC
        """
    )
    suspend fun getOpenSessionsSync(): List<MonitoringSessionEntity>

    @Query("SELECT * FROM monitoring_sessions ORDER BY startTimeMs DESC")
    fun observeAllSessions(): Flow<List<MonitoringSessionEntity>>

    @Query("SELECT * FROM monitoring_sessions ORDER BY startTimeMs DESC")
    suspend fun getAllSessionsSync(): List<MonitoringSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSample(sample: MonitoringSampleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSamples(samples: List<MonitoringSampleEntity>)

    @Query("SELECT * FROM monitoring_samples ORDER BY intervalStartMs ASC, id ASC")
    suspend fun getAllSamplesSync(): List<MonitoringSampleEntity>

    @Query(
        """
        SELECT * FROM monitoring_samples
        WHERE sessionId = :sessionId
        ORDER BY intervalStartMs ASC, id ASC
        """
    )
    suspend fun getSamplesForSessionSync(sessionId: String): List<MonitoringSampleEntity>

    @Query(
        """
        SELECT * FROM monitoring_samples
        WHERE sessionId = :sessionId
        ORDER BY intervalStartMs ASC, id ASC
        """
    )
    fun observeSamplesForSession(sessionId: String): Flow<List<MonitoringSampleEntity>>

    @Query(
        """
        SELECT * FROM monitoring_samples
        WHERE intervalEndMs >= :minTimestampMs
        ORDER BY intervalStartMs ASC, id ASC
        """
    )
    fun observeSamplesSince(minTimestampMs: Long): Flow<List<MonitoringSampleEntity>>

    @Query(
        """
        SELECT * FROM monitoring_samples
        WHERE intervalEndMs >= :windowStartMs AND intervalStartMs <= :windowEndMs
        ORDER BY intervalStartMs ASC, id ASC
        """
    )
    fun observeSamplesInWindow(windowStartMs: Long, windowEndMs: Long): Flow<List<MonitoringSampleEntity>>

    @Query(
        """
        SELECT * FROM monitoring_samples
        WHERE sessionId = :sessionId
        ORDER BY intervalStartMs DESC, id DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentSamplesForSessionSync(sessionId: String, limit: Int): List<MonitoringSampleEntity>

    @Query("SELECT COUNT(*) FROM monitoring_sessions")
    suspend fun countSessions(): Int

    @Query("SELECT COUNT(*) FROM monitoring_samples")
    suspend fun countSamples(): Int

    @Query("SELECT COUNT(*) FROM monitoring_samples WHERE sessionId NOT IN (SELECT sessionId FROM monitoring_sessions)")
    suspend fun countOrphanSamples(): Int

    @Query(
        """
        DELETE FROM monitoring_samples
        WHERE intervalEndMs < :cutoffMs
          AND sessionId IN (
              SELECT sessionId FROM monitoring_sessions
              WHERE status NOT IN ('ACTIVE', 'WAITING_FOR_CONNECTION')
          )
        """
    )
    suspend fun deleteExpiredSamplesForClosedSessions(cutoffMs: Long): Int

    @Query(
        """
        DELETE FROM monitoring_sessions
        WHERE status NOT IN ('ACTIVE', 'WAITING_FOR_CONNECTION')
          AND COALESCE(endTimeMs, lastVerifiedSampleAtMs, startTimeMs) < :cutoffMs
          AND sessionId NOT IN (SELECT DISTINCT sessionId FROM monitoring_samples)
        """
    )
    suspend fun deleteExpiredClosedSessions(cutoffMs: Long): Int

    @Query("DELETE FROM monitoring_samples WHERE id IN (:ids)")
    suspend fun deleteSamplesByIds(ids: List<Long>): Int

    @Query("DELETE FROM monitoring_samples WHERE sessionId = :sessionId AND configuredIntervalSec < 60 AND intervalEndMs <= :beforeEndMs")
    suspend fun deleteSubMinuteSamplesForSession(sessionId: String, beforeEndMs: Long): Int

    @Query("DELETE FROM monitoring_samples WHERE sessionId = :sessionId AND configuredIntervalSec <= 1")
    suspend fun deleteOneSecondSamplesForSession(sessionId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSessionAppUsage(items: List<MonitoringSessionAppUsageEntity>)

    @Query(
        """
        SELECT * FROM monitoring_session_app_usage
        WHERE sessionId = :sessionId
        ORDER BY (wifiRxBytes + wifiTxBytes + mobileRxBytes + mobileTxBytes) DESC
        """
    )
    fun observeSessionAppUsage(sessionId: String): Flow<List<MonitoringSessionAppUsageEntity>>

    @Query(
        """
        SELECT * FROM monitoring_session_app_usage
        WHERE sessionId = :sessionId
        ORDER BY (wifiRxBytes + wifiTxBytes + mobileRxBytes + mobileTxBytes) DESC
        """
    )
    suspend fun getSessionAppUsageSync(sessionId: String): List<MonitoringSessionAppUsageEntity>

    @Query("SELECT * FROM monitoring_session_app_usage")
    suspend fun getAllSessionAppUsageSync(): List<MonitoringSessionAppUsageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertIntervalAppUsage(items: List<MonitoringIntervalAppUsageEntity>)

    @Query(
        """
        SELECT * FROM monitoring_interval_app_usage
        WHERE sessionId = :sessionId
          AND intervalEndMs > :windowStartMs
          AND intervalStartMs < :windowEndMs
        ORDER BY (wifiRxBytes + wifiTxBytes + mobileRxBytes + mobileTxBytes) DESC
        """
    )
    suspend fun getIntervalAppUsageInWindowSync(
        sessionId: String,
        windowStartMs: Long,
        windowEndMs: Long
    ): List<MonitoringIntervalAppUsageEntity>

    @Query(
        """
        SELECT * FROM monitoring_interval_app_usage
        WHERE sessionId = :sessionId
        ORDER BY intervalStartMs ASC
        """
    )
    fun observeIntervalAppUsageForSession(sessionId: String): Flow<List<MonitoringIntervalAppUsageEntity>>

    @Query("SELECT * FROM monitoring_interval_app_usage")
    suspend fun getAllIntervalAppUsageSync(): List<MonitoringIntervalAppUsageEntity>

    @Query("DELETE FROM monitoring_samples WHERE sessionId NOT IN (SELECT sessionId FROM monitoring_sessions)")
    suspend fun deleteOrphanSamples(): Int

    @Query("DELETE FROM monitoring_samples WHERE intervalStartMs <= :endMs AND intervalEndMs >= :startMs")
    suspend fun deleteSamplesInWindow(startMs: Long, endMs: Long): Int

    @Query(
        """
        DELETE FROM monitoring_sessions
        WHERE status NOT IN ('ACTIVE', 'WAITING_FOR_CONNECTION')
          AND startTimeMs <= :endMs
          AND COALESCE(endTimeMs, lastVerifiedSampleAtMs, startTimeMs) >= :startMs
          AND sessionId NOT IN (SELECT DISTINCT sessionId FROM monitoring_samples)
        """
    )
    suspend fun deleteClosedSessionsInWindowWithoutSamples(startMs: Long, endMs: Long): Int
}


