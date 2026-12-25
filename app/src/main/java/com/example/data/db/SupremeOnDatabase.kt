package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AppIdentityEntity::class,
        RawForegroundSessionEntity::class,
        RawScreenSessionEntity::class,
        RawBatterySampleEntity::class,
        HourlyAppAggregateEntity::class,
        HourlyDeviceAggregateEntity::class,
        DailyAggregateEntity::class,
        BatterySessionEntity::class,
        BatteryHealthRecordEntity::class,
        UsbDeviceEntity::class,
        UsbConnectionEventEntity::class,
        ExternalPowerEventEntity::class,
        MonitoringEventEntity::class,
        TrueBatteryHourlyAppEntity::class,
        TrueBatteryHourlyDeviceEntity::class,
        TrueBatteryCheckpointEntity::class,
        MonitoringSessionEntity::class,
        MonitoringSampleEntity::class,
        MonitoringSessionAppUsageEntity::class,
        MonitoringIntervalAppUsageEntity::class,
        MeasuredCoverageHourEntity::class,
        RecoveredDailyScreenEntity::class,
        EstimatedHourlyAppEntity::class,
        EstimatedHourlyDeviceEntity::class,
        EstimatedDailyEntity::class,
        EstimatedTrueBatteryAppEntity::class,
        EstimatedTrueBatteryDeviceEntity::class,
        AppEstimationProfileEntity::class,
        DeviceEstimationProfileEntity::class,
        EstimationStateEntity::class,
        OperationReportEntity::class,
        BatterySessionCheckpointEntity::class,
        RecoveredCoverageHourEntity::class,
        RecoveredAppCoverageHourEntity::class
    ],
    version = 11,
    exportSchema = false
)
abstract class SupremeOnDatabase : RoomDatabase() {
    abstract fun usageDao(): UsageDao
    abstract fun batteryDao(): BatteryDao
    abstract fun usbAndPowerDao(): UsbAndPowerDao
    abstract fun monitoringEventDao(): MonitoringEventDao
    abstract fun trueBatteryDao(): TrueBatteryDao
    abstract fun networkMonitoringDao(): NetworkMonitoringDao
    abstract fun recoveredScreenDao(): RecoveredScreenDao
    abstract fun estimationDao(): EstimationDao

    companion object {
        const val DB_NAME = "supreme_on.db"
        const val SCHEMA_VERSION = 11

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `true_battery_hourly_app` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `uid` INTEGER NOT NULL,
                        `hourStartEpoch` INTEGER NOT NULL,
                        `hourEndEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `totalMah` REAL NOT NULL,
                        `foregroundMah` REAL NOT NULL,
                        `backgroundMah` REAL NOT NULL,
                        `totalEnergyJ` REAL NOT NULL,
                        `foregroundEnergyJ` REAL NOT NULL,
                        `backgroundEnergyJ` REAL NOT NULL,
                        `foregroundMs` INTEGER NOT NULL,
                        `backgroundActiveMs` INTEGER NOT NULL,
                        `cpuMah` REAL,
                        `gpuMah` REAL,
                        `networkMah` REAL,
                        `wakelockMah` REAL,
                        `otherResourceMah` REAL,
                        `cpuTimeMs` INTEGER,
                        `wakelockMs` INTEGER,
                        `wifiBytes` INTEGER,
                        `mobileBytes` INTEGER,
                        `measurementClassification` TEXT NOT NULL,
                        `sourceTier` TEXT NOT NULL,
                        `coverageRatio` REAL NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_true_battery_hourly_app_packageName_hourStartEpoch` ON `true_battery_hourly_app` (`packageName`, `hourStartEpoch`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_true_battery_hourly_app_localDate` ON `true_battery_hourly_app` (`localDate`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_true_battery_hourly_app_year_month_dayOfMonth` ON `true_battery_hourly_app` (`year`, `month`, `dayOfMonth`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_true_battery_hourly_app_hourStartEpoch` ON `true_battery_hourly_app` (`hourStartEpoch`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `true_battery_hourly_device` (
                        `hourStartEpoch` INTEGER NOT NULL,
                        `hourEndEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `wholeDeviceDischargeMah` REAL,
                        `displayExcludedMah` REAL,
                        `systemServicesMah` REAL,
                        `appAttributableMah` REAL NOT NULL,
                        `unattributableMah` REAL,
                        `avgVoltageMv` INTEGER,
                        `measurementClassification` TEXT NOT NULL,
                        `coverageRatio` REAL NOT NULL,
                        PRIMARY KEY(`hourStartEpoch`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_true_battery_hourly_device_localDate` ON `true_battery_hourly_device` (`localDate`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_true_battery_hourly_device_year_month_dayOfMonth` ON `true_battery_hourly_device` (`year`, `month`, `dayOfMonth`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_true_battery_hourly_device_hourOfDay` ON `true_battery_hourly_device` (`hourOfDay`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `true_battery_uid_checkpoints` (
                        `uid` INTEGER NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `bootCount` INTEGER NOT NULL,
                        `resetToken` TEXT NOT NULL,
                        `capturedAtEpochMs` INTEGER NOT NULL,
                        `cumTotalMah` REAL NOT NULL,
                        `cumCpuMah` REAL NOT NULL,
                        `cumGpuMah` REAL NOT NULL,
                        `cumWifiMah` REAL NOT NULL,
                        `cumRadioMah` REAL NOT NULL,
                        `cumWakelockMah` REAL NOT NULL,
                        `cumOtherMah` REAL NOT NULL,
                        `cumCpuTimeMs` INTEGER NOT NULL,
                        `cumWakelockMs` INTEGER NOT NULL,
                        `cumWifiBytes` INTEGER NOT NULL,
                        `cumMobileBytes` INTEGER NOT NULL,
                        `cumFgMs` INTEGER NOT NULL,
                        `cumBgMs` INTEGER NOT NULL,
                        `sourceTier` TEXT NOT NULL,
                        PRIMARY KEY(`uid`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `monitoring_sessions` (
                        `sessionId` TEXT NOT NULL,
                        `startTimeMs` INTEGER NOT NULL,
                        `endTimeMs` INTEGER,
                        `status` TEXT NOT NULL,
                        `monitoringMode` TEXT NOT NULL,
                        `graceStartedAtMs` INTEGER,
                        `graceDeadlineMs` INTEGER,
                        `graceReason` TEXT,
                        `lastVerifiedSampleAtMs` INTEGER NOT NULL,
                        `lastActiveTransport` TEXT NOT NULL,
                        `transportTransitionsJson` TEXT NOT NULL,
                        `discontinuityCount` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`sessionId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_sessions_status` ON `monitoring_sessions` (`status`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_sessions_startTimeMs` ON `monitoring_sessions` (`startTimeMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_sessions_endTimeMs` ON `monitoring_sessions` (`endTimeMs`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `monitoring_samples` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        `intervalStartMs` INTEGER NOT NULL,
                        `intervalEndMs` INTEGER NOT NULL,
                        `actualDurationMs` INTEGER NOT NULL,
                        `configuredIntervalSec` INTEGER NOT NULL,
                        `downloadedBytes` INTEGER NOT NULL,
                        `uploadedBytes` INTEGER NOT NULL,
                        `wifiRxBytes` INTEGER,
                        `wifiTxBytes` INTEGER,
                        `mobileRxBytes` INTEGER,
                        `mobileTxBytes` INTEGER,
                        `transportType` TEXT NOT NULL,
                        `integrityStatus` TEXT NOT NULL,
                        `networkKey` TEXT NOT NULL,
                        `wifiSsid` TEXT,
                        `isPostRecovery` INTEGER NOT NULL,
                        FOREIGN KEY(`sessionId`) REFERENCES `monitoring_sessions`(`sessionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_samples_sessionId_intervalStartMs` ON `monitoring_samples` (`sessionId`, `intervalStartMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_samples_intervalEndMs` ON `monitoring_samples` (`intervalEndMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_samples_timestampMs` ON `monitoring_samples` (`timestampMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_samples_transportType` ON `monitoring_samples` (`transportType`)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `monitoring_samples` ADD COLUMN `isInitialBucket` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `monitoring_samples` ADD COLUMN `bucketLabel` TEXT"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `monitoring_session_app_usage` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `uid` INTEGER NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `isSystemApp` INTEGER NOT NULL,
                        `wifiRxBytes` INTEGER NOT NULL,
                        `wifiTxBytes` INTEGER NOT NULL,
                        `mobileRxBytes` INTEGER NOT NULL,
                        `mobileTxBytes` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        FOREIGN KEY(`sessionId`) REFERENCES `monitoring_sessions`(`sessionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_monitoring_session_app_usage_sessionId_uid` ON `monitoring_session_app_usage` (`sessionId`, `uid`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_session_app_usage_sessionId` ON `monitoring_session_app_usage` (`sessionId`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `monitoring_interval_app_usage` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `intervalStartMs` INTEGER NOT NULL,
                        `intervalEndMs` INTEGER NOT NULL,
                        `uid` INTEGER NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `isSystemApp` INTEGER NOT NULL,
                        `wifiRxBytes` INTEGER NOT NULL,
                        `wifiTxBytes` INTEGER NOT NULL,
                        `mobileRxBytes` INTEGER NOT NULL,
                        `mobileTxBytes` INTEGER NOT NULL,
                        FOREIGN KEY(`sessionId`) REFERENCES `monitoring_sessions`(`sessionId`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_monitoring_interval_app_usage_sessionId_intervalStartMs_intervalEndMs_uid` ON `monitoring_interval_app_usage` (`sessionId`, `intervalStartMs`, `intervalEndMs`, `uid`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_interval_app_usage_sessionId_intervalStartMs_intervalEndMs` ON `monitoring_interval_app_usage` (`sessionId`, `intervalStartMs`, `intervalEndMs`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_monitoring_interval_app_usage_intervalEndMs` ON `monitoring_interval_app_usage` (`intervalEndMs`)"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `measured_coverage_hours` (
                        `hourStartEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `measuredAppMs` INTEGER NOT NULL,
                        `measuredScreenOnMs` INTEGER NOT NULL,
                        `measuredAppIntervalsCompact` TEXT NOT NULL,
                        `measuredScreenIntervalsCompact` TEXT NOT NULL,
                        `hasMeasuredDeviceCoverage` INTEGER NOT NULL,
                        `hasMeasuredAppCoverage` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`hourStartEpoch`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_measured_coverage_hours_localDate` ON `measured_coverage_hours` (`localDate`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recovered_hourly_app_screen` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `hourStartEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `totalForegroundMs` INTEGER NOT NULL,
                        `sessionCount` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_recovered_hourly_app_screen_packageName_hourStartEpoch` ON `recovered_hourly_app_screen` (`packageName`, `hourStartEpoch`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recovered_hourly_app_screen_localDate` ON `recovered_hourly_app_screen` (`localDate`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recovered_hourly_app_screen_year_month_dayOfMonth` ON `recovered_hourly_app_screen` (`year`, `month`, `dayOfMonth`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recovered_hourly_app_screen_hourStartEpoch` ON `recovered_hourly_app_screen` (`hourStartEpoch`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recovered_hourly_device_screen` (
                        `hourStartEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `screenOnMs` INTEGER NOT NULL,
                        `screenOffMs` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`hourStartEpoch`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recovered_hourly_device_screen_localDate` ON `recovered_hourly_device_screen` (`localDate`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recovered_hourly_device_screen_year_month_dayOfMonth` ON `recovered_hourly_device_screen` (`year`, `month`, `dayOfMonth`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recovered_hourly_device_screen_hourOfDay` ON `recovered_hourly_device_screen` (`hourOfDay`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recovered_daily_screen` (
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `screenOnMs` INTEGER NOT NULL,
                        `screenOffMs` INTEGER NOT NULL,
                        `combinedAppForegroundMs` INTEGER NOT NULL,
                        `appsUsedCount` INTEGER NOT NULL,
                        `totalSessions` INTEGER NOT NULL,
                        `hasConflictWithConfirmedZero` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`localDate`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recovered_daily_screen_year_month_dayOfMonth` ON `recovered_daily_screen` (`year`, `month`, `dayOfMonth`)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `measured_coverage_hours` ADD COLUMN `durationOnly` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `recovered_hourly_device_screen` ADD COLUMN `osScreenOnMs` INTEGER NOT NULL DEFAULT 0"
                )
                // Backfill legacy measured_coverage_hours rows for every hour that has an
                // hourly_device_aggregates row but no ledger row so legacy measured minutes are
                // never treated as uncovered gaps and double-counted.
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `measured_coverage_hours` (
                        `hourStartEpoch`,
                        `localDate`,
                        `measuredAppMs`,
                        `measuredScreenOnMs`,
                        `measuredAppIntervalsCompact`,
                        `measuredScreenIntervalsCompact`,
                        `hasMeasuredDeviceCoverage`,
                        `hasMeasuredAppCoverage`,
                        `updatedAtMs`,
                        `durationOnly`
                    )
                    SELECT
                        d.`hourStartEpoch`,
                        d.`localDate`,
                        COALESCE((SELECT SUM(a.`totalForegroundMs`) FROM `hourly_app_aggregates` a WHERE a.`hourStartEpoch` = d.`hourStartEpoch`), 0),
                        d.`screenOnMs`,
                        '',
                        '',
                        1,
                        CASE WHEN EXISTS (
                            SELECT 1 FROM `hourly_app_aggregates` a
                            WHERE a.`hourStartEpoch` = d.`hourStartEpoch` AND a.`totalForegroundMs` > 0
                        ) THEN 1 ELSE 0 END,
                        0,
                        1
                    FROM `hourly_device_aggregates` d
                    WHERE NOT EXISTS (
                        SELECT 1 FROM `measured_coverage_hours` m WHERE m.`hourStartEpoch` = d.`hourStartEpoch`
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `estimated_hourly_app` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `hourStartEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `totalForegroundMs` INTEGER NOT NULL,
                        `onBatteryForegroundMs` INTEGER NOT NULL,
                        `chargingForegroundMs` INTEGER NOT NULL,
                        `sessionCount` INTEGER NOT NULL,
                        `launchCount` INTEGER NOT NULL,
                        `attributedMah` REAL,
                        `attributedEnergyJ` REAL,
                        `wifiRxBytes` INTEGER,
                        `wifiTxBytes` INTEGER,
                        `mobileRxBytes` INTEGER,
                        `mobileTxBytes` INTEGER,
                        `measurementQuality` TEXT NOT NULL,
                        `confidence` REAL NOT NULL,
                        `sourceTier` TEXT NOT NULL,
                        `modelVersion` INTEGER NOT NULL,
                        `computedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_estimated_hourly_app_packageName_hourStartEpoch` ON `estimated_hourly_app` (`packageName`, `hourStartEpoch`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_hourly_app_localDate` ON `estimated_hourly_app` (`localDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_hourly_app_year_month_dayOfMonth` ON `estimated_hourly_app` (`year`, `month`, `dayOfMonth`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_hourly_app_hourStartEpoch` ON `estimated_hourly_app` (`hourStartEpoch`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `estimated_hourly_device` (
                        `hourStartEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `screenOnMs` INTEGER NOT NULL,
                        `screenOffMs` INTEGER NOT NULL,
                        `wholeDeviceDischargeMah` REAL,
                        `screenOnDischargeMah` REAL,
                        `screenOffDischargeMah` REAL,
                        `appAttributedMah` REAL,
                        `unallocatedMah` REAL,
                        `reconciliationAdjustmentMah` REAL,
                        `totalEnergyJ` REAL,
                        `screenOffEnergyJ` REAL,
                        `wifiRxBytes` INTEGER,
                        `wifiTxBytes` INTEGER,
                        `mobileRxBytes` INTEGER,
                        `mobileTxBytes` INTEGER,
                        `quality` TEXT NOT NULL,
                        `confidence` REAL NOT NULL,
                        `modelVersion` INTEGER NOT NULL,
                        `computedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`hourStartEpoch`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_hourly_device_localDate` ON `estimated_hourly_device` (`localDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_hourly_device_year_month_dayOfMonth` ON `estimated_hourly_device` (`year`, `month`, `dayOfMonth`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_hourly_device_hourOfDay` ON `estimated_hourly_device` (`hourOfDay`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `estimated_daily` (
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `screenOnMs` INTEGER NOT NULL,
                        `screenOffMs` INTEGER NOT NULL,
                        `combinedAppForegroundMs` INTEGER NOT NULL,
                        `appsUsedCount` INTEGER NOT NULL,
                        `totalSessions` INTEGER NOT NULL,
                        `wholeDeviceDischargeMah` REAL,
                        `appAttributedMah` REAL,
                        `screenOffDischargeMah` REAL,
                        `unallocatedMah` REAL,
                        `totalEnergyJ` REAL,
                        `chargingSessionsCount` INTEGER NOT NULL,
                        `wifiRxBytes` INTEGER,
                        `wifiTxBytes` INTEGER,
                        `mobileRxBytes` INTEGER,
                        `mobileTxBytes` INTEGER,
                        `usbConnectionsCount` INTEGER NOT NULL,
                        PRIMARY KEY(`localDate`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_daily_year_month_dayOfMonth` ON `estimated_daily` (`year`, `month`, `dayOfMonth`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `estimated_true_battery_hourly_app` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `uid` INTEGER NOT NULL,
                        `hourStartEpoch` INTEGER NOT NULL,
                        `hourEndEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `totalMah` REAL NOT NULL,
                        `foregroundMah` REAL NOT NULL,
                        `backgroundMah` REAL NOT NULL,
                        `totalEnergyJ` REAL NOT NULL,
                        `foregroundEnergyJ` REAL NOT NULL,
                        `backgroundEnergyJ` REAL NOT NULL,
                        `foregroundMs` INTEGER NOT NULL,
                        `backgroundActiveMs` INTEGER NOT NULL,
                        `cpuMah` REAL,
                        `gpuMah` REAL,
                        `networkMah` REAL,
                        `wakelockMah` REAL,
                        `otherResourceMah` REAL,
                        `cpuTimeMs` INTEGER,
                        `wakelockMs` INTEGER,
                        `wifiBytes` INTEGER,
                        `mobileBytes` INTEGER,
                        `measurementClassification` TEXT NOT NULL,
                        `sourceTier` TEXT NOT NULL,
                        `coverageRatio` REAL NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_estimated_true_battery_hourly_app_packageName_hourStartEpoch` ON `estimated_true_battery_hourly_app` (`packageName`, `hourStartEpoch`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_true_battery_hourly_app_localDate` ON `estimated_true_battery_hourly_app` (`localDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_true_battery_hourly_app_year_month_dayOfMonth` ON `estimated_true_battery_hourly_app` (`year`, `month`, `dayOfMonth`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_true_battery_hourly_app_hourStartEpoch` ON `estimated_true_battery_hourly_app` (`hourStartEpoch`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `estimated_true_battery_hourly_device` (
                        `hourStartEpoch` INTEGER NOT NULL,
                        `hourEndEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `wholeDeviceDischargeMah` REAL,
                        `displayExcludedMah` REAL,
                        `systemServicesMah` REAL,
                        `appAttributableMah` REAL NOT NULL,
                        `unattributableMah` REAL,
                        `avgVoltageMv` INTEGER,
                        `measurementClassification` TEXT NOT NULL,
                        `coverageRatio` REAL NOT NULL,
                        PRIMARY KEY(`hourStartEpoch`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_true_battery_hourly_device_localDate` ON `estimated_true_battery_hourly_device` (`localDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_true_battery_hourly_device_year_month_dayOfMonth` ON `estimated_true_battery_hourly_device` (`year`, `month`, `dayOfMonth`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_estimated_true_battery_hourly_device_hourOfDay` ON `estimated_true_battery_hourly_device` (`hourOfDay`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_estimation_profile` (
                        `packageName` TEXT NOT NULL,
                        `baselineFgMs` INTEGER NOT NULL,
                        `baselineOnBatteryFgMs` INTEGER NOT NULL,
                        `baselineDistinctHours` INTEGER NOT NULL,
                        `baselineDistinctDays` INTEGER NOT NULL,
                        `mahPerFgHour` REAL NOT NULL,
                        `joulesPerMah` REAL NOT NULL,
                        `bgMahPerFgMah` REAL NOT NULL,
                        `cpuFrac` REAL NOT NULL,
                        `gpuFrac` REAL NOT NULL,
                        `networkFrac` REAL NOT NULL,
                        `wakelockFrac` REAL NOT NULL,
                        `otherFrac` REAL NOT NULL,
                        `cpuMsPerFgHour` REAL NOT NULL,
                        `wakelockMsPerFgHour` REAL NOT NULL,
                        `wifiRxPerFgHour` REAL NOT NULL,
                        `wifiTxPerFgHour` REAL NOT NULL,
                        `mobileRxPerFgHour` REAL NOT NULL,
                        `mobileTxPerFgHour` REAL NOT NULL,
                        `launchesPerSession` REAL NOT NULL,
                        `shareOfDeviceDischargePct` REAL NOT NULL,
                        `confidence` REAL NOT NULL,
                        `fingerprint` TEXT NOT NULL,
                        `modelVersion` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`packageName`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `device_estimation_profile` (
                        `id` INTEGER NOT NULL,
                        `screenOnMahPerHour` REAL NOT NULL,
                        `screenOffMahPerHour` REAL NOT NULL,
                        `avgVoltageMv` REAL NOT NULL,
                        `maxObservedHourlyMah` REAL NOT NULL,
                        `capacityMahUsed` REAL NOT NULL,
                        `baselineDays` INTEGER NOT NULL,
                        `fingerprint` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `estimation_state` (
                        `id` INTEGER NOT NULL,
                        `modelVersion` INTEGER NOT NULL,
                        `lastRunAtMs` INTEGER NOT NULL,
                        `lastTrigger` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `rowsWritten` INTEGER NOT NULL,
                        `appsProfiled` INTEGER NOT NULL,
                        `dirtyReason` TEXT,
                        `lastError` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `operation_reports` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `type` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `summaryJson` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_operation_reports_type_createdAtMs` ON `operation_reports` (`type`, `createdAtMs`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_operation_reports_createdAtMs` ON `operation_reports` (`createdAtMs`)")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `battery_session_checkpoints` (
                        `sessionId` INTEGER NOT NULL,
                        `checkpointVersion` INTEGER NOT NULL,
                        `dirty` INTEGER NOT NULL,
                        `isCharging` INTEGER NOT NULL,
                        `lastSampleId` INTEGER NOT NULL,
                        `lastSampleTimestamp` INTEGER NOT NULL,
                        `sampleCount` INTEGER NOT NULL,
                        `minSampleTimestamp` INTEGER NOT NULL,
                        `firstChargeUah` INTEGER,
                        `hasPrevSample` INTEGER NOT NULL,
                        `prevTimestamp` INTEGER NOT NULL,
                        `prevLevelPct` INTEGER NOT NULL,
                        `prevChargeUah` INTEGER,
                        `prevCurrentUa` INTEGER,
                        `prevVoltageMv` INTEGER,
                        `prevPowerW` REAL,
                        `prevIsScreenOn` INTEGER NOT NULL,
                        `prevIsPlateau` INTEGER NOT NULL,
                        `activeEnergyJ` REAL NOT NULL,
                        `activeCoveredMs` INTEGER NOT NULL,
                        `screenOnEnergyJ` REAL NOT NULL,
                        `screenOnCoveredMs` INTEGER NOT NULL,
                        `screenOffEnergyJ` REAL NOT NULL,
                        `screenOffCoveredMs` INTEGER NOT NULL,
                        `currentMahIntegrated` REAL NOT NULL,
                        `currentCoveredMs` INTEGER NOT NULL,
                        `screenOnCurrentMah` REAL NOT NULL,
                        `screenOnCurrentMs` INTEGER NOT NULL,
                        `screenOffCurrentMah` REAL NOT NULL,
                        `screenOffCurrentMs` INTEGER NOT NULL,
                        `overallMinW` REAL,
                        `overallMaxW` REAL,
                        `overallPowerSum` REAL NOT NULL,
                        `overallPowerCount` INTEGER NOT NULL,
                        `onMinW` REAL,
                        `onMaxW` REAL,
                        `onPowerSum` REAL NOT NULL,
                        `onPowerCount` INTEGER NOT NULL,
                        `offMinW` REAL,
                        `offMaxW` REAL,
                        `offPowerSum` REAL NOT NULL,
                        `offPowerCount` INTEGER NOT NULL,
                        `peakCurrentMa` REAL,
                        `tempSumC` REAL NOT NULL,
                        `tempCount` INTEGER NOT NULL,
                        `minTempC` REAL,
                        `maxTempC` REAL,
                        `minVoltageV` REAL,
                        `maxVoltageV` REAL,
                        `peakPowerW` REAL NOT NULL,
                        `evaluatedThresholdW` REAL NOT NULL,
                        `hasHighPctCandidateSample` INTEGER NOT NULL,
                        `plateauExcludedMs` INTEGER NOT NULL,
                        `plateauUncertain` INTEGER NOT NULL,
                        `pendingRunActive` INTEGER NOT NULL,
                        `pendingRunStartTs` INTEGER NOT NULL,
                        `pendingRunLastTs` INTEGER NOT NULL,
                        `pendingRunBasePct` INTEGER NOT NULL,
                        `pendingRunStartUah` INTEGER,
                        `pendingRunLastUah` INTEGER,
                        `pendingRunStartPowerW` REAL NOT NULL,
                        `pendingRunLastPowerW` REAL NOT NULL,
                        `pendingRunCount` INTEGER NOT NULL,
                        `pendingRunPrevWasPlateau` INTEGER NOT NULL,
                        `pendingRunEntryBridgeDtMs` INTEGER NOT NULL,
                        `pendingRunEntryBridgeEnergyJ` REAL NOT NULL,
                        `pendingRunEntryBridgeEnergyOn` INTEGER NOT NULL,
                        `pendingRunEntryBridgeHasEnergy` INTEGER NOT NULL,
                        `pendingRunEntryBridgeMah` REAL NOT NULL,
                        `pendingRunEntryBridgeHasMah` INTEGER NOT NULL,
                        `pendingRunEntryBridgeMahOn` INTEGER NOT NULL,
                        `pendingRunInternalPlateauMs` INTEGER NOT NULL,
                        `pendingRunActiveEnergyJ` REAL NOT NULL,
                        `pendingRunActiveCoveredMs` INTEGER NOT NULL,
                        `pendingRunScreenOnEnergyJ` REAL NOT NULL,
                        `pendingRunScreenOnCoveredMs` INTEGER NOT NULL,
                        `pendingRunScreenOffEnergyJ` REAL NOT NULL,
                        `pendingRunScreenOffCoveredMs` INTEGER NOT NULL,
                        `pendingRunCurrentMahIntegrated` REAL NOT NULL,
                        `pendingRunCurrentCoveredMs` INTEGER NOT NULL,
                        `pendingRunScreenOnCurrentMah` REAL NOT NULL,
                        `pendingRunScreenOnCurrentMs` INTEGER NOT NULL,
                        `pendingRunScreenOffCurrentMah` REAL NOT NULL,
                        `pendingRunScreenOffCurrentMs` INTEGER NOT NULL,
                        `pendingRunOverallMinW` REAL,
                        `pendingRunOverallMaxW` REAL,
                        `pendingRunOverallPowerSum` REAL NOT NULL,
                        `pendingRunOverallPowerCount` INTEGER NOT NULL,
                        `pendingRunOnMinW` REAL,
                        `pendingRunOnMaxW` REAL,
                        `pendingRunOnPowerSum` REAL NOT NULL,
                        `pendingRunOnPowerCount` INTEGER NOT NULL,
                        `pendingRunOffMinW` REAL,
                        `pendingRunOffMaxW` REAL,
                        `pendingRunOffPowerSum` REAL NOT NULL,
                        `pendingRunOffPowerCount` INTEGER NOT NULL,
                        `pendingRunPeakCurrentMa` REAL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`sessionId`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Align measured hourly_app_aggregates (24 columns)
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `isSealed` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `confidence` REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `sourceTier` TEXT NOT NULL DEFAULT 'MEASURED'")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `updatedAtMs` INTEGER NOT NULL DEFAULT 0")

                // 2. Align measured hourly_device_aggregates (25 columns)
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `isSealed` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `osScreenOnMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `confidence` REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `updatedAtMs` INTEGER NOT NULL DEFAULT 0")

                // 3. Rebuild recovered_hourly_app_screen with exact 24-column parity preserving all rows
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recovered_hourly_app_screen_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `hourStartEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `totalForegroundMs` INTEGER NOT NULL,
                        `onBatteryForegroundMs` INTEGER NOT NULL,
                        `chargingForegroundMs` INTEGER NOT NULL,
                        `sessionCount` INTEGER NOT NULL,
                        `launchCount` INTEGER NOT NULL,
                        `attributedMah` REAL,
                        `attributedEnergyJ` REAL,
                        `wifiRxBytes` INTEGER,
                        `wifiTxBytes` INTEGER,
                        `mobileRxBytes` INTEGER,
                        `mobileTxBytes` INTEGER,
                        `measurementQuality` TEXT NOT NULL,
                        `isSealed` INTEGER NOT NULL,
                        `confidence` REAL NOT NULL,
                        `sourceTier` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `recovered_hourly_app_screen_new` (
                        `id`, `packageName`, `hourStartEpoch`, `localDate`, `year`, `month`, `dayOfMonth`, `hourOfDay`,
                        `totalForegroundMs`, `onBatteryForegroundMs`, `chargingForegroundMs`, `sessionCount`, `launchCount`,
                        `attributedMah`, `attributedEnergyJ`, `wifiRxBytes`, `wifiTxBytes`, `mobileRxBytes`, `mobileTxBytes`,
                        `measurementQuality`, `isSealed`, `confidence`, `sourceTier`, `updatedAtMs`
                    )
                    SELECT
                        `id`, `packageName`, `hourStartEpoch`, `localDate`, `year`, `month`, `dayOfMonth`, `hourOfDay`,
                        `totalForegroundMs`, 0, 0, `sessionCount`, 0,
                        NULL, NULL, NULL, NULL, NULL, NULL,
                        `source`, 0, 0.0, 'RECOVERY_MODEL', `updatedAtMs`
                    FROM `recovered_hourly_app_screen`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `recovered_hourly_app_screen`")
                db.execSQL("ALTER TABLE `recovered_hourly_app_screen_new` RENAME TO `recovered_hourly_app_screen`")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_recovered_hourly_app_screen_packageName_hourStartEpoch` ON `recovered_hourly_app_screen` (`packageName`, `hourStartEpoch`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovered_hourly_app_screen_localDate` ON `recovered_hourly_app_screen` (`localDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovered_hourly_app_screen_year_month_dayOfMonth` ON `recovered_hourly_app_screen` (`year`, `month`, `dayOfMonth`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovered_hourly_app_screen_hourStartEpoch` ON `recovered_hourly_app_screen` (`hourStartEpoch`)")

                // 4. Rebuild recovered_hourly_device_screen with exact 25-column parity preserving all rows
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recovered_hourly_device_screen_new` (
                        `hourStartEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `year` INTEGER NOT NULL,
                        `month` INTEGER NOT NULL,
                        `dayOfMonth` INTEGER NOT NULL,
                        `hourOfDay` INTEGER NOT NULL,
                        `screenOnMs` INTEGER NOT NULL,
                        `screenOffMs` INTEGER NOT NULL,
                        `wholeDeviceDischargeMah` REAL,
                        `screenOnDischargeMah` REAL,
                        `screenOffDischargeMah` REAL,
                        `appAttributedMah` REAL,
                        `unallocatedMah` REAL,
                        `reconciliationAdjustmentMah` REAL,
                        `totalEnergyJ` REAL,
                        `screenOffEnergyJ` REAL,
                        `wifiRxBytes` INTEGER,
                        `wifiTxBytes` INTEGER,
                        `mobileRxBytes` INTEGER,
                        `mobileTxBytes` INTEGER,
                        `quality` TEXT NOT NULL,
                        `isSealed` INTEGER NOT NULL,
                        `osScreenOnMs` INTEGER NOT NULL,
                        `confidence` REAL NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`hourStartEpoch`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `recovered_hourly_device_screen_new` (
                        `hourStartEpoch`, `localDate`, `year`, `month`, `dayOfMonth`, `hourOfDay`,
                        `screenOnMs`, `screenOffMs`, `wholeDeviceDischargeMah`, `screenOnDischargeMah`,
                        `screenOffDischargeMah`, `appAttributedMah`, `unallocatedMah`, `reconciliationAdjustmentMah`,
                        `totalEnergyJ`, `screenOffEnergyJ`, `wifiRxBytes`, `wifiTxBytes`, `mobileRxBytes`, `mobileTxBytes`,
                        `quality`, `isSealed`, `osScreenOnMs`, `confidence`, `updatedAtMs`
                    )
                    SELECT
                        `hourStartEpoch`, `localDate`, `year`, `month`, `dayOfMonth`, `hourOfDay`,
                        `screenOnMs`, `screenOffMs`, NULL, NULL,
                        NULL, NULL, NULL, NULL,
                        NULL, NULL, NULL, NULL, NULL, NULL,
                        `source`, 0, `osScreenOnMs`, 0.0, `updatedAtMs`
                    FROM `recovered_hourly_device_screen`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `recovered_hourly_device_screen`")
                db.execSQL("ALTER TABLE `recovered_hourly_device_screen_new` RENAME TO `recovered_hourly_device_screen`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovered_hourly_device_screen_localDate` ON `recovered_hourly_device_screen` (`localDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovered_hourly_device_screen_year_month_dayOfMonth` ON `recovered_hourly_device_screen` (`year`, `month`, `dayOfMonth`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovered_hourly_device_screen_hourOfDay` ON `recovered_hourly_device_screen` (`hourOfDay`)")

                // 5. Companion recovered interval coverage ledger tables
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recovered_coverage_hours` (
                        `hourStartEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `recoveredScreenIntervalsCompact` TEXT NOT NULL,
                        `recoveredScreenOffIntervalsCompact` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`hourStartEpoch`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovered_coverage_hours_localDate` ON `recovered_coverage_hours` (`localDate`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recovered_app_coverage_hours` (
                        `packageName` TEXT NOT NULL,
                        `hourStartEpoch` INTEGER NOT NULL,
                        `localDate` TEXT NOT NULL,
                        `recoveredIntervalsCompact` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`packageName`, `hourStartEpoch`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovered_app_coverage_hours_localDate` ON `recovered_app_coverage_hours` (`localDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recovered_app_coverage_hours_hourStartEpoch` ON `recovered_app_coverage_hours` (`hourStartEpoch`)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `battery_sessions` ADD COLUMN `boundaryScreenOffMah` REAL")
                db.execSQL("ALTER TABLE `battery_sessions` ADD COLUMN `boundaryScreenOffEnergyJ` REAL")
                db.execSQL("ALTER TABLE `battery_sessions` ADD COLUMN `screenOffMahUnavailable` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `battery_sessions` ADD COLUMN `screenOffIntervalCount` INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE `battery_session_checkpoints` ADD COLUMN `boundaryScreenOffMah` REAL")
                db.execSQL("ALTER TABLE `battery_session_checkpoints` ADD COLUMN `boundaryScreenOffEnergyJ` REAL")
                db.execSQL("ALTER TABLE `battery_session_checkpoints` ADD COLUMN `screenOffMahUnavailable` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `battery_session_checkpoints` ADD COLUMN `screenOffIntervalCount` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Add unified Recovered (H) columns to hourly_app_aggregates
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredForegroundMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredOnBatteryForegroundMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredChargingForegroundMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredSessionCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredLaunchCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredAttributedMah` REAL")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredAttributedEnergyJ` REAL")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredWifiRxBytes` INTEGER")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredWifiTxBytes` INTEGER")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredMobileRxBytes` INTEGER")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredMobileTxBytes` INTEGER")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredQuality` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredConfidence` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredSourceTier` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `recoveredUpdatedAtMs` INTEGER NOT NULL DEFAULT 0")

                // 2. Add unified Recovered (H) columns to hourly_device_aggregates
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredScreenOnMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredScreenOffMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredWholeDeviceDischargeMah` REAL")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredScreenOnDischargeMah` REAL")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredScreenOffDischargeMah` REAL")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredAppAttributedMah` REAL")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredUnallocatedMah` REAL")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredReconciliationAdjustmentMah` REAL")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredTotalEnergyJ` REAL")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredScreenOffEnergyJ` REAL")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredWifiRxBytes` INTEGER")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredWifiTxBytes` INTEGER")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredMobileRxBytes` INTEGER")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredMobileTxBytes` INTEGER")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredQuality` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredConfidence` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `recoveredUpdatedAtMs` INTEGER NOT NULL DEFAULT 0")

                fun tableExists(name: String): Boolean {
                    return db.query("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(name)).use { c ->
                        c.moveToFirst()
                    }
                }

                // 3. Migrate recovered_hourly_app_screen -> hourly_app_aggregates (preserving all M columns)
                //    Scrub foreground/session attribution for transient System UI overlays while keeping OS network bytes.
                if (tableExists("recovered_hourly_app_screen")) {
                    val ignoredSqlList = com.example.monitoring.InputMethodFilter
                        .ignoredSystemOverlayPackagesSet()
                        .joinToString(",") { "'$it'" }
                    db.execSQL(
                        """
                        UPDATE `hourly_app_aggregates`
                        SET
                            `recoveredForegroundMs` = CASE
                                WHEN `hourly_app_aggregates`.`packageName` IN ($ignoredSqlList) THEN 0
                                ELSE MIN(
                                    COALESCE((SELECT r.`totalForegroundMs` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 0),
                                    MAX(0, 3600000 - `totalForegroundMs`)
                                )
                            END,
                            `recoveredOnBatteryForegroundMs` = CASE
                                WHEN `hourly_app_aggregates`.`packageName` IN ($ignoredSqlList) THEN 0
                                ELSE COALESCE((SELECT r.`onBatteryForegroundMs` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 0)
                            END,
                            `recoveredChargingForegroundMs` = CASE
                                WHEN `hourly_app_aggregates`.`packageName` IN ($ignoredSqlList) THEN 0
                                ELSE COALESCE((SELECT r.`chargingForegroundMs` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 0)
                            END,
                            `recoveredSessionCount` = CASE
                                WHEN `hourly_app_aggregates`.`packageName` IN ($ignoredSqlList) THEN 0
                                ELSE COALESCE((SELECT r.`sessionCount` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 0)
                            END,
                            `recoveredLaunchCount` = CASE
                                WHEN `hourly_app_aggregates`.`packageName` IN ($ignoredSqlList) THEN 0
                                ELSE COALESCE((SELECT r.`launchCount` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 0)
                            END,
                            `recoveredAttributedMah` = CASE
                                WHEN `hourly_app_aggregates`.`packageName` IN ($ignoredSqlList) THEN NULL
                                ELSE (SELECT r.`attributedMah` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`)
                            END,
                            `recoveredAttributedEnergyJ` = CASE
                                WHEN `hourly_app_aggregates`.`packageName` IN ($ignoredSqlList) THEN NULL
                                ELSE (SELECT r.`attributedEnergyJ` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`)
                            END,
                            `recoveredWifiRxBytes` = (SELECT r.`wifiRxBytes` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`),
                            `recoveredWifiTxBytes` = (SELECT r.`wifiTxBytes` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`),
                            `recoveredMobileRxBytes` = (SELECT r.`mobileRxBytes` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`),
                            `recoveredMobileTxBytes` = (SELECT r.`mobileTxBytes` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`),
                            `recoveredQuality` = COALESCE((SELECT r.`measurementQuality` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 'RECOVERED'),
                            `recoveredConfidence` = COALESCE((SELECT r.`confidence` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 0.0),
                            `recoveredSourceTier` = COALESCE((SELECT r.`sourceTier` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 'RECOVERY_MODEL'),
                            `recoveredUpdatedAtMs` = COALESCE((SELECT r.`updatedAtMs` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 0),
                            `isSealed` = MAX(`isSealed`, COALESCE((SELECT r.`isSealed` FROM `recovered_hourly_app_screen` r WHERE r.`packageName` = `hourly_app_aggregates`.`packageName` AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`), 0))
                        WHERE EXISTS (
                            SELECT 1 FROM `recovered_hourly_app_screen` r
                            WHERE r.`packageName` = `hourly_app_aggregates`.`packageName`
                              AND r.`hourStartEpoch` = `hourly_app_aggregates`.`hourStartEpoch`
                        )
                        """.trimIndent()
                    )

                    db.execSQL(
                        """
                        INSERT INTO `hourly_app_aggregates` (
                            `packageName`, `hourStartEpoch`, `localDate`, `year`, `month`, `dayOfMonth`, `hourOfDay`,
                            `totalForegroundMs`, `onBatteryForegroundMs`, `chargingForegroundMs`, `sessionCount`, `launchCount`,
                            `attributedMah`, `attributedEnergyJ`, `wifiRxBytes`, `wifiTxBytes`, `mobileRxBytes`, `mobileTxBytes`,
                            `measurementQuality`, `isSealed`, `confidence`, `sourceTier`, `updatedAtMs`,
                            `recoveredForegroundMs`, `recoveredOnBatteryForegroundMs`, `recoveredChargingForegroundMs`,
                            `recoveredSessionCount`, `recoveredLaunchCount`, `recoveredAttributedMah`, `recoveredAttributedEnergyJ`,
                            `recoveredWifiRxBytes`, `recoveredWifiTxBytes`, `recoveredMobileRxBytes`, `recoveredMobileTxBytes`,
                            `recoveredQuality`, `recoveredConfidence`, `recoveredSourceTier`, `recoveredUpdatedAtMs`
                        )
                        SELECT
                            r.`packageName`, r.`hourStartEpoch`, r.`localDate`, r.`year`, r.`month`, r.`dayOfMonth`, r.`hourOfDay`,
                            0, 0, 0, 0, 0,
                            NULL, NULL, NULL, NULL, NULL, NULL,
                            'RECOVERY_ONLY', r.`isSealed`, 0.0, 'RECOVERY_ONLY', r.`updatedAtMs`,
                            CASE WHEN r.`packageName` IN ($ignoredSqlList) THEN 0 ELSE MIN(MAX(0, r.`totalForegroundMs`), 3600000) END,
                            CASE WHEN r.`packageName` IN ($ignoredSqlList) THEN 0 ELSE r.`onBatteryForegroundMs` END,
                            CASE WHEN r.`packageName` IN ($ignoredSqlList) THEN 0 ELSE r.`chargingForegroundMs` END,
                            CASE WHEN r.`packageName` IN ($ignoredSqlList) THEN 0 ELSE r.`sessionCount` END,
                            CASE WHEN r.`packageName` IN ($ignoredSqlList) THEN 0 ELSE r.`launchCount` END,
                            CASE WHEN r.`packageName` IN ($ignoredSqlList) THEN NULL ELSE r.`attributedMah` END,
                            CASE WHEN r.`packageName` IN ($ignoredSqlList) THEN NULL ELSE r.`attributedEnergyJ` END,
                            r.`wifiRxBytes`, r.`wifiTxBytes`, r.`mobileRxBytes`, r.`mobileTxBytes`,
                            r.`measurementQuality`, r.`confidence`, r.`sourceTier`, r.`updatedAtMs`
                        FROM `recovered_hourly_app_screen` r
                        WHERE NOT EXISTS (
                            SELECT 1 FROM `hourly_app_aggregates` m
                            WHERE m.`packageName` = r.`packageName`
                              AND m.`hourStartEpoch` = r.`hourStartEpoch`
                        )
                        AND (
                            r.`packageName` NOT IN ($ignoredSqlList)
                            OR r.`wifiRxBytes` IS NOT NULL
                            OR r.`wifiTxBytes` IS NOT NULL
                            OR r.`mobileRxBytes` IS NOT NULL
                            OR r.`mobileTxBytes` IS NOT NULL
                        )
                        """.trimIndent()
                    )

                    db.execSQL("DROP TABLE IF EXISTS `recovered_hourly_app_screen`")
                }

                // 4. Migrate recovered_hourly_device_screen -> hourly_device_aggregates (preserving all M columns)
                if (tableExists("recovered_hourly_device_screen")) {
                    db.execSQL(
                        """
                        UPDATE `hourly_device_aggregates`
                        SET
                            `recoveredScreenOnMs` = MIN(
                                COALESCE((SELECT r.`screenOnMs` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`), 0),
                                MAX(0, 3600000 - `screenOnMs`)
                            ),
                            `recoveredScreenOffMs` = COALESCE((SELECT r.`screenOffMs` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`), 0),
                            `recoveredWholeDeviceDischargeMah` = (SELECT r.`wholeDeviceDischargeMah` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredScreenOnDischargeMah` = (SELECT r.`screenOnDischargeMah` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredScreenOffDischargeMah` = (SELECT r.`screenOffDischargeMah` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredAppAttributedMah` = (SELECT r.`appAttributedMah` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredUnallocatedMah` = (SELECT r.`unallocatedMah` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredReconciliationAdjustmentMah` = (SELECT r.`reconciliationAdjustmentMah` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredTotalEnergyJ` = (SELECT r.`totalEnergyJ` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredScreenOffEnergyJ` = (SELECT r.`screenOffEnergyJ` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredWifiRxBytes` = (SELECT r.`wifiRxBytes` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredWifiTxBytes` = (SELECT r.`wifiTxBytes` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredMobileRxBytes` = (SELECT r.`mobileRxBytes` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredMobileTxBytes` = (SELECT r.`mobileTxBytes` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`),
                            `recoveredQuality` = COALESCE((SELECT r.`quality` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`), 'RECOVERED'),
                            `recoveredConfidence` = COALESCE((SELECT r.`confidence` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`), 0.0),
                            `recoveredUpdatedAtMs` = COALESCE((SELECT r.`updatedAtMs` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`), 0),
                            `osScreenOnMs` = MAX(`osScreenOnMs`, COALESCE((SELECT r.`osScreenOnMs` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`), 0)),
                            `isSealed` = MAX(`isSealed`, COALESCE((SELECT r.`isSealed` FROM `recovered_hourly_device_screen` r WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`), 0))
                        WHERE EXISTS (
                            SELECT 1 FROM `recovered_hourly_device_screen` r
                            WHERE r.`hourStartEpoch` = `hourly_device_aggregates`.`hourStartEpoch`
                        )
                        """.trimIndent()
                    )

                    db.execSQL(
                        """
                        INSERT INTO `hourly_device_aggregates` (
                            `hourStartEpoch`, `localDate`, `year`, `month`, `dayOfMonth`, `hourOfDay`,
                            `screenOnMs`, `screenOffMs`, `wholeDeviceDischargeMah`, `screenOnDischargeMah`,
                            `screenOffDischargeMah`, `appAttributedMah`, `unallocatedMah`, `reconciliationAdjustmentMah`,
                            `totalEnergyJ`, `screenOffEnergyJ`, `wifiRxBytes`, `wifiTxBytes`, `mobileRxBytes`, `mobileTxBytes`,
                            `quality`, `isSealed`, `osScreenOnMs`, `confidence`, `updatedAtMs`,
                            `recoveredScreenOnMs`, `recoveredScreenOffMs`, `recoveredWholeDeviceDischargeMah`,
                            `recoveredScreenOnDischargeMah`, `recoveredScreenOffDischargeMah`, `recoveredAppAttributedMah`,
                            `recoveredUnallocatedMah`, `recoveredReconciliationAdjustmentMah`, `recoveredTotalEnergyJ`,
                            `recoveredScreenOffEnergyJ`, `recoveredWifiRxBytes`, `recoveredWifiTxBytes`,
                            `recoveredMobileRxBytes`, `recoveredMobileTxBytes`,
                            `recoveredQuality`, `recoveredConfidence`, `recoveredUpdatedAtMs`
                        )
                        SELECT
                            r.`hourStartEpoch`, r.`localDate`, r.`year`, r.`month`, r.`dayOfMonth`, r.`hourOfDay`,
                            0, 0, NULL, NULL,
                            NULL, NULL, NULL, NULL,
                            NULL, NULL, NULL, NULL, NULL, NULL,
                            'RECOVERY_ONLY', r.`isSealed`, r.`osScreenOnMs`, 0.0, r.`updatedAtMs`,
                            MIN(MAX(0, r.`screenOnMs`), 3600000), r.`screenOffMs`, r.`wholeDeviceDischargeMah`,
                            r.`screenOnDischargeMah`, r.`screenOffDischargeMah`, r.`appAttributedMah`,
                            r.`unallocatedMah`, r.`reconciliationAdjustmentMah`, r.`totalEnergyJ`,
                            r.`screenOffEnergyJ`, r.`wifiRxBytes`, r.`wifiTxBytes`,
                            r.`mobileRxBytes`, r.`mobileTxBytes`,
                            r.`quality`, r.`confidence`, r.`updatedAtMs`
                        FROM `recovered_hourly_device_screen` r
                        WHERE NOT EXISTS (
                            SELECT 1 FROM `hourly_device_aggregates` m
                            WHERE m.`hourStartEpoch` = r.`hourStartEpoch`
                        )
                        """.trimIndent()
                    )

                    db.execSQL("DROP TABLE IF EXISTS `recovered_hourly_device_screen`")
                }
            }
        }

        @Volatile
        private var INSTANCE: SupremeOnDatabase? = null

        fun getInstance(context: Context): SupremeOnDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun buildDatabase(context: Context): SupremeOnDatabase {
            return Room.databaseBuilder(
                context,
                SupremeOnDatabase::class.java,
                DB_NAME
            )
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7,
                    MIGRATION_7_8,
                    MIGRATION_8_9,
                    MIGRATION_9_10,
                    MIGRATION_10_11
                )
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .build()
        }

        fun closeAndReset() {
            synchronized(this) {
                INSTANCE?.close()
                INSTANCE = null
            }
        }
    }
}
