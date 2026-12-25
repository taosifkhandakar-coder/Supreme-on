package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface EstimationDao {
    // --- Estimated Hourly App ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEstimatedHourlyApps(rows: List<EstimatedHourlyAppEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEstimatedHourlyApp(row: EstimatedHourlyAppEntity)

    @Query("SELECT * FROM estimated_hourly_app WHERE localDate = :localDate")
    suspend fun getEstimatedHourlyAppsForDateSync(localDate: String): List<EstimatedHourlyAppEntity>

    @Query("SELECT * FROM estimated_hourly_app WHERE localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch ASC")
    suspend fun getEstimatedHourlyAppsInRangeSync(startDate: String, endDate: String): List<EstimatedHourlyAppEntity>

    @Query("SELECT * FROM estimated_hourly_app ORDER BY hourStartEpoch ASC")
    suspend fun getAllEstimatedHourlyAppsSync(): List<EstimatedHourlyAppEntity>

    @Query("SELECT * FROM estimated_hourly_app WHERE packageName = :packageName AND localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch DESC")
    fun observeAppHourlyHistory(
        packageName: String,
        startDate: String,
        endDate: String
    ): Flow<List<EstimatedHourlyAppEntity>>

    @Query("SELECT * FROM estimated_hourly_app WHERE packageName = :packageName ORDER BY hourStartEpoch DESC LIMIT 10000")
    fun observeAppLifetimeHourlyHistory(packageName: String): Flow<List<EstimatedHourlyAppEntity>>

    @Query("DELETE FROM estimated_hourly_app WHERE localDate = :localDate")
    suspend fun deleteEstimatedHourlyAppsForDate(localDate: String): Int

    @Query("DELETE FROM estimated_hourly_app WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteEstimatedHourlyAppsInRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM estimated_hourly_app WHERE localDate = :localDate AND packageName IN (:packages)")
    suspend fun deleteEstimatedHourlyAppsForDateAndPackages(localDate: String, packages: List<String>): Int

    @Query("DELETE FROM estimated_hourly_app")
    suspend fun deleteAllEstimatedHourlyApps(): Int

    @Query("SELECT COUNT(*) FROM estimated_hourly_app")
    suspend fun countEstimatedHourlyApps(): Int

    @Query("SELECT COUNT(*) FROM estimated_hourly_app WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun countEstimatedHourlyAppsInRange(startDate: String, endDate: String): Int

    @Query("SELECT MIN(localDate) FROM estimated_hourly_app")
    suspend fun minEstimatedHourlyAppDate(): String?

    @Query("SELECT MAX(localDate) FROM estimated_hourly_app")
    suspend fun maxEstimatedHourlyAppDate(): String?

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
        FROM estimated_hourly_app h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        WHERE h.localDate BETWEEN :startDate AND :endDate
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
        FROM estimated_hourly_app h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        WHERE h.hourStartEpoch >= :startHourEpoch AND h.hourStartEpoch <= :endHourEpoch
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
        FROM estimated_hourly_app h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        GROUP BY h.packageName
        ORDER BY totalForegroundMs DESC
        """
    )
    fun observeAllTimeAppUsageSummary(): Flow<List<AppUsageSummaryRow>>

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
        FROM estimated_hourly_app h
        LEFT JOIN app_identities a ON h.packageName = a.packageName
        GROUP BY h.packageName, h.localDate
        """
    )
    fun observeAllAppDailyRecords(): Flow<List<AppDailyRecordRow>>

    @Query("SELECT * FROM estimated_hourly_app WHERE localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch ASC")
    fun observeEstimatedHourlyAppsInRange(startDate: String, endDate: String): Flow<List<EstimatedHourlyAppEntity>>

    @Query("SELECT * FROM estimated_hourly_app WHERE hourStartEpoch >= :startHourEpoch AND hourStartEpoch <= :endHourEpoch ORDER BY hourStartEpoch ASC")
    fun observeEstimatedHourlyAppsInEpochRange(startHourEpoch: Long, endHourEpoch: Long): Flow<List<EstimatedHourlyAppEntity>>

    @Query("SELECT * FROM estimated_hourly_app ORDER BY hourStartEpoch ASC")
    fun observeAllEstimatedHourlyApps(): Flow<List<EstimatedHourlyAppEntity>>

    // --- Estimated Hourly Device ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEstimatedHourlyDevices(rows: List<EstimatedHourlyDeviceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEstimatedHourlyDevice(row: EstimatedHourlyDeviceEntity)

    @Query("SELECT * FROM estimated_hourly_device WHERE localDate = :localDate ORDER BY hourOfDay ASC")
    suspend fun getEstimatedHourlyDevicesForDateSync(localDate: String): List<EstimatedHourlyDeviceEntity>

    @Query("SELECT * FROM estimated_hourly_device WHERE localDate = :localDate ORDER BY hourOfDay ASC")
    fun observeEstimatedHourlyDevicesForDate(localDate: String): Flow<List<EstimatedHourlyDeviceEntity>>

    @Query("SELECT * FROM estimated_hourly_device WHERE localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch ASC")
    fun observeEstimatedHourlyDevicesInRange(startDate: String, endDate: String): Flow<List<EstimatedHourlyDeviceEntity>>

    @Query("SELECT * FROM estimated_hourly_device ORDER BY hourStartEpoch ASC")
    fun observeAllEstimatedHourlyDevices(): Flow<List<EstimatedHourlyDeviceEntity>>

    @Query("SELECT * FROM estimated_hourly_device ORDER BY hourStartEpoch ASC")
    suspend fun getAllEstimatedHourlyDevicesSync(): List<EstimatedHourlyDeviceEntity>

    @Query("DELETE FROM estimated_hourly_device WHERE localDate = :localDate")
    suspend fun deleteEstimatedHourlyDevicesForDate(localDate: String): Int

    @Query("DELETE FROM estimated_hourly_device WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteEstimatedHourlyDevicesInRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM estimated_hourly_device")
    suspend fun deleteAllEstimatedHourlyDevices(): Int

    @Query("SELECT COUNT(*) FROM estimated_hourly_device")
    suspend fun countEstimatedHourlyDevices(): Int

    @Query("SELECT COUNT(*) FROM estimated_hourly_device WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun countEstimatedHourlyDevicesInRange(startDate: String, endDate: String): Int

    // --- Estimated Daily ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEstimatedDaily(row: EstimatedDailyEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEstimatedDailyList(rows: List<EstimatedDailyEntity>)

    @Query("SELECT * FROM estimated_daily WHERE localDate = :localDate LIMIT 1")
    fun observeEstimatedDaily(localDate: String): Flow<EstimatedDailyEntity?>

    @Query("SELECT * FROM estimated_daily WHERE localDate BETWEEN :startDate AND :endDate ORDER BY localDate ASC")
    fun observeEstimatedDailyInRange(startDate: String, endDate: String): Flow<List<EstimatedDailyEntity>>

    @Query("SELECT * FROM estimated_daily ORDER BY localDate ASC")
    fun observeAllEstimatedDaily(): Flow<List<EstimatedDailyEntity>>

    @Query("SELECT * FROM estimated_daily ORDER BY localDate ASC")
    suspend fun getAllEstimatedDailySync(): List<EstimatedDailyEntity>

    @Query("DELETE FROM estimated_daily WHERE localDate = :localDate")
    suspend fun deleteEstimatedDailyForDate(localDate: String): Int

    @Query("DELETE FROM estimated_daily WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteEstimatedDailyInRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM estimated_daily")
    suspend fun deleteAllEstimatedDaily(): Int

    @Query("SELECT COUNT(*) FROM estimated_daily")
    suspend fun countEstimatedDaily(): Int

    // --- Estimated True Battery ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEstimatedTrueBatteryApps(rows: List<EstimatedTrueBatteryAppEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEstimatedTrueBatteryDevices(rows: List<EstimatedTrueBatteryDeviceEntity>)

    @Query("SELECT * FROM estimated_true_battery_hourly_app WHERE localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch ASC")
    fun observeEstimatedTrueBatteryAppsInDateRange(startDate: String, endDate: String): Flow<List<EstimatedTrueBatteryAppEntity>>

    @Query("SELECT * FROM estimated_true_battery_hourly_app WHERE hourStartEpoch >= :startEpoch AND hourStartEpoch <= :endEpoch ORDER BY hourStartEpoch ASC")
    fun observeEstimatedTrueBatteryAppsInEpochRange(startEpoch: Long, endEpoch: Long): Flow<List<EstimatedTrueBatteryAppEntity>>

    @Query("SELECT * FROM estimated_true_battery_hourly_app ORDER BY hourStartEpoch ASC")
    fun observeAllEstimatedTrueBatteryApps(): Flow<List<EstimatedTrueBatteryAppEntity>>

    @Query("SELECT * FROM estimated_true_battery_hourly_app WHERE packageName = :packageName AND localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch DESC")
    fun observeAppTrueBatteryHistoryInRange(packageName: String, startDate: String, endDate: String): Flow<List<EstimatedTrueBatteryAppEntity>>

    @Query("SELECT * FROM estimated_true_battery_hourly_app WHERE packageName = :packageName ORDER BY hourStartEpoch DESC")
    fun observeAppTrueBatteryLifetimeHistory(packageName: String): Flow<List<EstimatedTrueBatteryAppEntity>>

    @Query("SELECT * FROM estimated_true_battery_hourly_app ORDER BY hourStartEpoch ASC")
    suspend fun getAllEstimatedTrueBatteryAppsSync(): List<EstimatedTrueBatteryAppEntity>

    @Query("SELECT * FROM estimated_true_battery_hourly_device WHERE localDate BETWEEN :startDate AND :endDate ORDER BY hourStartEpoch ASC")
    fun observeEstimatedTrueBatteryDevicesInDateRange(startDate: String, endDate: String): Flow<List<EstimatedTrueBatteryDeviceEntity>>

    @Query("SELECT * FROM estimated_true_battery_hourly_device WHERE hourStartEpoch >= :startEpoch AND hourStartEpoch <= :endEpoch ORDER BY hourStartEpoch ASC")
    fun observeEstimatedTrueBatteryDevicesInEpochRange(startEpoch: Long, endEpoch: Long): Flow<List<EstimatedTrueBatteryDeviceEntity>>

    @Query("SELECT * FROM estimated_true_battery_hourly_device ORDER BY hourStartEpoch ASC")
    fun observeAllEstimatedTrueBatteryDevices(): Flow<List<EstimatedTrueBatteryDeviceEntity>>

    @Query("SELECT * FROM estimated_true_battery_hourly_device ORDER BY hourStartEpoch ASC")
    suspend fun getAllEstimatedTrueBatteryDevicesSync(): List<EstimatedTrueBatteryDeviceEntity>

    @Query("DELETE FROM estimated_true_battery_hourly_app WHERE localDate = :localDate")
    suspend fun deleteEstimatedTrueBatteryAppsForDate(localDate: String): Int

    @Query("DELETE FROM estimated_true_battery_hourly_app WHERE localDate = :localDate AND packageName IN (:packages)")
    suspend fun deleteEstimatedTrueBatteryAppsForDateAndPackages(localDate: String, packages: List<String>): Int

    @Query("DELETE FROM estimated_true_battery_hourly_app WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteEstimatedTrueBatteryAppsInRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM estimated_true_battery_hourly_app")
    suspend fun deleteAllEstimatedTrueBatteryApps(): Int

    @Query("DELETE FROM estimated_true_battery_hourly_device WHERE localDate = :localDate")
    suspend fun deleteEstimatedTrueBatteryDevicesForDate(localDate: String): Int

    @Query("DELETE FROM estimated_true_battery_hourly_device WHERE localDate BETWEEN :startDate AND :endDate")
    suspend fun deleteEstimatedTrueBatteryDevicesInRange(startDate: String, endDate: String): Int

    @Query("DELETE FROM estimated_true_battery_hourly_device")
    suspend fun deleteAllEstimatedTrueBatteryDevices(): Int

    @Query("SELECT COUNT(*) FROM estimated_true_battery_hourly_app")
    suspend fun countEstimatedTrueBatteryApps(): Int

    @Query("SELECT COUNT(*) FROM estimated_true_battery_hourly_device")
    suspend fun countEstimatedTrueBatteryDevices(): Int

    // --- Profiles ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAppProfiles(profiles: List<AppEstimationProfileEntity>)

    @Query("SELECT * FROM app_estimation_profile")
    suspend fun getAllAppProfilesSync(): List<AppEstimationProfileEntity>

    @Query("SELECT * FROM app_estimation_profile")
    fun observeAllAppProfiles(): Flow<List<AppEstimationProfileEntity>>

    @Query("SELECT COUNT(*) FROM app_estimation_profile")
    suspend fun countAppProfiles(): Int

    @Query("SELECT COALESCE(AVG(confidence), 0.0) FROM app_estimation_profile")
    fun observeAverageProfileConfidence(): Flow<Double>

    @Query("DELETE FROM app_estimation_profile")
    suspend fun deleteAllAppProfiles(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDeviceProfile(profile: DeviceEstimationProfileEntity)

    @Query("SELECT * FROM device_estimation_profile WHERE id = 1 LIMIT 1")
    suspend fun getDeviceProfileSync(): DeviceEstimationProfileEntity?

    @Query("SELECT * FROM device_estimation_profile WHERE id = 1 LIMIT 1")
    fun observeDeviceProfile(): Flow<DeviceEstimationProfileEntity?>

    @Query("DELETE FROM device_estimation_profile")
    suspend fun deleteDeviceProfile(): Int

    // --- Estimation State ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEstimationState(state: EstimationStateEntity)

    @Query("SELECT * FROM estimation_state WHERE id = 1 LIMIT 1")
    suspend fun getEstimationStateSync(): EstimationStateEntity?

    @Query("SELECT * FROM estimation_state WHERE id = 1 LIMIT 1")
    fun observeEstimationState(): Flow<EstimationStateEntity?>

    // --- Operation Reports (keep newest 50) ---
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOperationReport(report: OperationReportEntity): Long

    @Query("DELETE FROM operation_reports WHERE id NOT IN (SELECT id FROM operation_reports ORDER BY createdAtMs DESC, id DESC LIMIT :keep)")
    suspend fun pruneOperationReports(keep: Int = 50): Int

    @Transaction
    suspend fun saveOperationReportAndPrune(report: OperationReportEntity, keep: Int = 50): Long {
        val id = insertOperationReport(report)
        pruneOperationReports(keep)
        return id
    }

    @Query("SELECT * FROM operation_reports ORDER BY createdAtMs DESC, id DESC LIMIT :limit")
    fun observeRecentOperationReports(limit: Int = 50): Flow<List<OperationReportEntity>>

    @Query("SELECT * FROM operation_reports WHERE type = :type ORDER BY createdAtMs DESC, id DESC LIMIT :limit")
    fun observeOperationReportsByType(type: String, limit: Int = 50): Flow<List<OperationReportEntity>>

    @Query("SELECT * FROM operation_reports WHERE type = :type ORDER BY createdAtMs DESC, id DESC LIMIT 1")
    suspend fun getLatestReportByTypeSync(type: String): OperationReportEntity?

    @Query("SELECT COUNT(*) FROM operation_reports")
    suspend fun countOperationReports(): Int

    @Transaction
    suspend fun deleteAllEstimatedData(): Int {
        val a = deleteAllEstimatedHourlyApps()
        val d = deleteAllEstimatedHourlyDevices()
        val day = deleteAllEstimatedDaily()
        val tba = deleteAllEstimatedTrueBatteryApps()
        val tbd = deleteAllEstimatedTrueBatteryDevices()
        val ap = deleteAllAppProfiles()
        val dp = deleteDeviceProfile()
        return a + d + day + tba + tbd + ap + dp
    }

    @Transaction
    suspend fun deleteEstimatedDataInRange(startDate: String, endDate: String): Int {
        val a = deleteEstimatedHourlyAppsInRange(startDate, endDate)
        val d = deleteEstimatedHourlyDevicesInRange(startDate, endDate)
        val day = deleteEstimatedDailyInRange(startDate, endDate)
        val tba = deleteEstimatedTrueBatteryAppsInRange(startDate, endDate)
        val tbd = deleteEstimatedTrueBatteryDevicesInRange(startDate, endDate)
        return a + d + day + tba + tbd
    }

    @Query("DELETE FROM estimated_hourly_app WHERE localDate = :localDate AND hourStartEpoch >= :sealedUntilMs")
    suspend fun deleteUnsealedEstimatedHourlyAppsForDate(localDate: String, sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_hourly_device WHERE localDate = :localDate AND hourStartEpoch >= :sealedUntilMs")
    suspend fun deleteUnsealedEstimatedHourlyDevicesForDate(localDate: String, sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_true_battery_hourly_app WHERE localDate = :localDate AND hourStartEpoch >= :sealedUntilMs")
    suspend fun deleteUnsealedEstimatedTrueBatteryAppsForDate(localDate: String, sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_true_battery_hourly_device WHERE localDate = :localDate AND hourStartEpoch >= :sealedUntilMs")
    suspend fun deleteUnsealedEstimatedTrueBatteryDevicesForDate(localDate: String, sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_hourly_app WHERE hourStartEpoch >= :sealedUntilMs")
    suspend fun deleteEstimatedHourlyAppsFrom(sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_hourly_device WHERE hourStartEpoch >= :sealedUntilMs")
    suspend fun deleteEstimatedHourlyDevicesFrom(sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_true_battery_hourly_app WHERE hourStartEpoch >= :sealedUntilMs")
    suspend fun deleteEstimatedTrueBatteryAppsFrom(sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_true_battery_hourly_device WHERE hourStartEpoch >= :sealedUntilMs")
    suspend fun deleteEstimatedTrueBatteryDevicesFrom(sealedUntilMs: Long): Int

    @Transaction
    suspend fun deleteUnsealedEstimatedDataFrom(sealedUntilMs: Long, sealedDateBoundary: String): Int {
        val a = deleteEstimatedHourlyAppsFrom(sealedUntilMs)
        val d = deleteEstimatedHourlyDevicesFrom(sealedUntilMs)
        val day = deleteEstimatedDailyInRange(sealedDateBoundary, "9999-12-31")
        val tba = deleteEstimatedTrueBatteryAppsFrom(sealedUntilMs)
        val tbd = deleteEstimatedTrueBatteryDevicesFrom(sealedUntilMs)
        return a + d + day + tba + tbd
    }

    @Transaction
    suspend fun replaceDayEstimates(
        localDate: String,
        appRows: List<EstimatedHourlyAppEntity>,
        deviceRows: List<EstimatedHourlyDeviceEntity>,
        dailyRow: EstimatedDailyEntity?,
        tbAppRows: List<EstimatedTrueBatteryAppEntity>,
        tbDeviceRows: List<EstimatedTrueBatteryDeviceEntity>
    ) {
        deleteEstimatedHourlyAppsForDate(localDate)
        if (appRows.isNotEmpty()) upsertEstimatedHourlyApps(appRows)
        deleteEstimatedHourlyDevicesForDate(localDate)
        if (deviceRows.isNotEmpty()) upsertEstimatedHourlyDevices(deviceRows)
        deleteEstimatedDailyForDate(localDate)
        if (dailyRow != null) upsertEstimatedDaily(dailyRow)
        deleteEstimatedTrueBatteryAppsForDate(localDate)
        if (tbAppRows.isNotEmpty()) upsertEstimatedTrueBatteryApps(tbAppRows)
        deleteEstimatedTrueBatteryDevicesForDate(localDate)
        if (tbDeviceRows.isNotEmpty()) upsertEstimatedTrueBatteryDevices(tbDeviceRows)
    }

    /**
     * Atomically replaces ONLY unsealed estimated rows for [localDate] (`hourStartEpoch >= sealedUntilMs`
     * and not in [protectedHourEpochs]). When [preserveExistingDailyRow] is true (e.g. partially sealed
     * boundary day), the existing `estimated_daily` summary is left untouched so sealed history is never altered.
     */
    @Transaction
    suspend fun replaceUnsealedDayEstimates(
        localDate: String,
        sealedUntilMs: Long,
        protectedHourEpochs: Set<Long>,
        preserveExistingDailyRow: Boolean,
        appRows: List<EstimatedHourlyAppEntity>,
        deviceRows: List<EstimatedHourlyDeviceEntity>,
        dailyRow: EstimatedDailyEntity?,
        tbAppRows: List<EstimatedTrueBatteryAppEntity>,
        tbDeviceRows: List<EstimatedTrueBatteryDeviceEntity>
    ) {
        if (protectedHourEpochs.isEmpty() && !preserveExistingDailyRow && sealedUntilMs <= 0L) {
            replaceDayEstimates(localDate, appRows, deviceRows, dailyRow, tbAppRows, tbDeviceRows)
            return
        }
        val safeApps = appRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
        val safeDevs = deviceRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
        val safeTbApps = tbAppRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
        val safeTbDevs = tbDeviceRows.filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }

        if (protectedHourEpochs.isEmpty()) {
            deleteUnsealedEstimatedHourlyAppsForDate(localDate, sealedUntilMs)
            deleteUnsealedEstimatedHourlyDevicesForDate(localDate, sealedUntilMs)
            deleteUnsealedEstimatedTrueBatteryAppsForDate(localDate, sealedUntilMs)
            deleteUnsealedEstimatedTrueBatteryDevicesForDate(localDate, sealedUntilMs)
        } else {
            val existingApps = getEstimatedHourlyAppsForDateSync(localDate)
                .filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
            val existingDevs = getEstimatedHourlyDevicesForDateSync(localDate)
                .filter { it.hourStartEpoch >= sealedUntilMs && it.hourStartEpoch !in protectedHourEpochs }
            val keepApps = getEstimatedHourlyAppsForDateSync(localDate)
                .filter { it.hourStartEpoch < sealedUntilMs || it.hourStartEpoch in protectedHourEpochs }
            val keepDevs = getEstimatedHourlyDevicesForDateSync(localDate)
                .filter { it.hourStartEpoch < sealedUntilMs || it.hourStartEpoch in protectedHourEpochs }
            if (existingApps.isNotEmpty() || keepApps.isNotEmpty()) {
                deleteEstimatedHourlyAppsForDate(localDate)
                if (keepApps.isNotEmpty()) upsertEstimatedHourlyApps(keepApps)
            }
            if (existingDevs.isNotEmpty() || keepDevs.isNotEmpty()) {
                deleteEstimatedHourlyDevicesForDate(localDate)
                if (keepDevs.isNotEmpty()) upsertEstimatedHourlyDevices(keepDevs)
            }
            deleteUnsealedEstimatedTrueBatteryAppsForDate(localDate, sealedUntilMs)
            deleteUnsealedEstimatedTrueBatteryDevicesForDate(localDate, sealedUntilMs)
        }

        if (safeApps.isNotEmpty()) upsertEstimatedHourlyApps(safeApps)
        if (safeDevs.isNotEmpty()) upsertEstimatedHourlyDevices(safeDevs)
        if (safeTbApps.isNotEmpty()) upsertEstimatedTrueBatteryApps(safeTbApps)
        if (safeTbDevs.isNotEmpty()) upsertEstimatedTrueBatteryDevices(safeTbDevs)

        if (!preserveExistingDailyRow) {
            deleteEstimatedDailyForDate(localDate)
            if (dailyRow != null) upsertEstimatedDaily(dailyRow)
        }
    }

    @Transaction
    suspend fun replaceDayEstimatesForPackages(
        localDate: String,
        packages: List<String>,
        appRows: List<EstimatedHourlyAppEntity>,
        deviceRows: List<EstimatedHourlyDeviceEntity>,
        dailyRow: EstimatedDailyEntity?,
        tbAppRows: List<EstimatedTrueBatteryAppEntity>,
        tbDeviceRows: List<EstimatedTrueBatteryDeviceEntity>
    ) {
        if (packages.isNotEmpty()) {
            deleteEstimatedHourlyAppsForDateAndPackages(localDate, packages)
            deleteEstimatedTrueBatteryAppsForDateAndPackages(localDate, packages)
        }
        if (appRows.isNotEmpty()) upsertEstimatedHourlyApps(appRows)
        deleteEstimatedHourlyDevicesForDate(localDate)
        if (deviceRows.isNotEmpty()) upsertEstimatedHourlyDevices(deviceRows)
        deleteEstimatedDailyForDate(localDate)
        if (dailyRow != null) upsertEstimatedDaily(dailyRow)
        if (tbAppRows.isNotEmpty()) upsertEstimatedTrueBatteryApps(tbAppRows)
        deleteEstimatedTrueBatteryDevicesForDate(localDate)
        if (tbDeviceRows.isNotEmpty()) upsertEstimatedTrueBatteryDevices(tbDeviceRows)
    }

    @Query("SELECT MIN(localDate) FROM hourly_device_aggregates WHERE recoveredQuality != '' OR recoveredScreenOnMs > 0 OR recoveredScreenOffMs > 0 OR recoveredWholeDeviceDischargeMah IS NOT NULL OR recoveredWifiRxBytes IS NOT NULL OR recoveredWifiTxBytes IS NOT NULL OR recoveredMobileRxBytes IS NOT NULL OR recoveredMobileTxBytes IS NOT NULL")
    suspend fun minRecoveredDate(): String?

    @Query("SELECT COUNT(*) FROM estimated_hourly_app WHERE localDate = :localDate")
    suspend fun countEstimatedAppsForDate(localDate: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM estimated_hourly_app
        WHERE localDate BETWEEN :startDate AND :endDate
        """
    )
    suspend fun countEstimatedRowsForRange(startDate: String, endDate: String): Int

    @Query("SELECT AVG(confidence) FROM estimated_hourly_app")
    suspend fun avgEstimatedConfidenceSync(): Double?

    @Query("SELECT COUNT(DISTINCT packageName) FROM estimated_hourly_app")
    suspend fun countDistinctEstimatedPackagesSync(): Int

    // --- Unsealed Estimated Wipe (for Restore Reconstruction: H = R \ M) ---
    @Query("DELETE FROM estimated_hourly_app WHERE (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)")
    suspend fun deleteUnsealedEstimatedHourlyApps(sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_hourly_device WHERE (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)")
    suspend fun deleteUnsealedEstimatedHourlyDevices(sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_daily WHERE (:sealedDateBoundary IS NULL OR localDate >= :sealedDateBoundary)")
    suspend fun deleteUnsealedEstimatedDaily(sealedDateBoundary: String?): Int

    @Query("DELETE FROM estimated_true_battery_hourly_app WHERE (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)")
    suspend fun deleteUnsealedEstimatedTrueBatteryApps(sealedUntilMs: Long): Int

    @Query("DELETE FROM estimated_true_battery_hourly_device WHERE (:sealedUntilMs <= 0 OR hourStartEpoch >= :sealedUntilMs)")
    suspend fun deleteUnsealedEstimatedTrueBatteryDevices(sealedUntilMs: Long): Int

    @Transaction
    suspend fun deleteUnsealedEstimatedData(
        sealedUntilMs: Long,
        sealedDateBoundary: String?
    ): Int {
        val a = deleteUnsealedEstimatedHourlyApps(sealedUntilMs)
        val d = deleteUnsealedEstimatedHourlyDevices(sealedUntilMs)
        val day = deleteUnsealedEstimatedDaily(sealedDateBoundary)
        val tba = deleteUnsealedEstimatedTrueBatteryApps(sealedUntilMs)
        val tbd = deleteUnsealedEstimatedTrueBatteryDevices(sealedUntilMs)
        return a + d + day + tba + tbd
    }
}
