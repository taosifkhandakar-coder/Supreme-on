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
        RecoveredHourlyAppScreenEntity::class,
        RecoveredHourlyDeviceScreenEntity::class,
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
        BatterySessionCheckpointEntity::class
    ],
    version = 16,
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
        const val SCHEMA_VERSION = 16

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

        /** Adds measured-schema-equivalent metric columns to the permanent recovered H tables. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val appColumns = listOf(
                    "`onBatteryForegroundMs` INTEGER",
                    "`chargingForegroundMs` INTEGER",
                    "`launchCount` INTEGER",
                    "`attributedMah` REAL",
                    "`attributedEnergyJ` REAL",
                    "`wifiRxBytes` INTEGER",
                    "`wifiTxBytes` INTEGER",
                    "`mobileRxBytes` INTEGER",
                    "`mobileTxBytes` INTEGER",
                    "`estimateConfidence` REAL",
                    "`estimateSourceTier` TEXT",
                    "`estimateModelVersion` INTEGER",
                    "`estimatedAtMs` INTEGER"
                )
                appColumns.forEach { db.execSQL("ALTER TABLE `recovered_hourly_app_screen` ADD COLUMN $it") }

                val deviceColumns = listOf(
                    "`wholeDeviceDischargeMah` REAL",
                    "`screenOnDischargeMah` REAL",
                    "`screenOffDischargeMah` REAL",
                    "`appAttributedMah` REAL",
                    "`unallocatedMah` REAL",
                    "`reconciliationAdjustmentMah` REAL",
                    "`totalEnergyJ` REAL",
                    "`screenOffEnergyJ` REAL",
                    "`wifiRxBytes` INTEGER",
                    "`wifiTxBytes` INTEGER",
                    "`mobileRxBytes` INTEGER",
                    "`mobileTxBytes` INTEGER",
                    "`estimateConfidence` REAL",
                    "`estimateModelVersion` INTEGER",
                    "`estimatedAtMs` INTEGER"
                )
                deviceColumns.forEach { db.execSQL("ALTER TABLE `recovered_hourly_device_screen` ADD COLUMN $it") }
            }
        }

        /** Align measured M tables with recovered H metric columns without altering existing values. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "`updatedAtMs` INTEGER",
                    "`estimateConfidence` REAL",
                    "`estimateSourceTier` TEXT",
                    "`estimateModelVersion` INTEGER",
                    "`estimatedAtMs` INTEGER"
                ).forEach { db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN $it") }

                listOf(
                    "`updatedAtMs` INTEGER",
                    "`osScreenOnMs` INTEGER",
                    "`estimateConfidence` REAL",
                    "`estimateModelVersion` INTEGER",
                    "`estimatedAtMs` INTEGER"
                ).forEach { db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN $it") }
            }
        }

        /** Adds interval-level H provenance so later partial OS scans can append only genuinely new time. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `hourly_app_aggregates` ADD COLUMN `foregroundIntervalsCompact` TEXT")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `screenOnIntervalsCompact` TEXT")
                db.execSQL("ALTER TABLE `hourly_device_aggregates` ADD COLUMN `screenOffIntervalsCompact` TEXT")
                db.execSQL("ALTER TABLE `recovered_hourly_app_screen` ADD COLUMN `foregroundIntervalsCompact` TEXT")
                db.execSQL("ALTER TABLE `recovered_hourly_device_screen` ADD COLUMN `screenOnIntervalsCompact` TEXT")
                db.execSQL("ALTER TABLE `recovered_hourly_device_screen` ADD COLUMN `screenOffIntervalsCompact` TEXT")
            }
        }

        /** Separates authoritative daily device network totals from per-hour distribution rollups. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `daily_aggregates` ADD COLUMN `networkTotalsSource` TEXT NOT NULL DEFAULT 'HOURLY_ROLLUP'")
                db.execSQL("ALTER TABLE `daily_aggregates` ADD COLUMN `networkTotalsUpdatedAtMs` INTEGER")
            }
        }

        /** Tracks daily Wi-Fi and mobile snapshot provenance independently. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `daily_aggregates` ADD COLUMN `wifiNetworkTotalsSource` TEXT NOT NULL DEFAULT 'HOURLY_ROLLUP'")
                db.execSQL("ALTER TABLE `daily_aggregates` ADD COLUMN `mobileNetworkTotalsSource` TEXT NOT NULL DEFAULT 'HOURLY_ROLLUP'")
                // Older OS snapshots had one shared provenance label. Preserve that known status
                // for both transports rather than silently downgrading either during migration.
                db.execSQL("UPDATE `daily_aggregates` SET `wifiNetworkTotalsSource` = `networkTotalsSource`, `mobileNetworkTotalsSource` = `networkTotalsSource` WHERE `networkTotalsSource` IN ('OS_DEVICE_SUMMARY','OS_UID_FALLBACK','OS_MIXED_SUMMARY')")
            }
        }

        /** Persists the exact OFF-boundary charge delta separately from sample-derived split weights. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `battery_sessions` ADD COLUMN `screenOffBoundaryMah` REAL NOT NULL DEFAULT 0.0")
            }
        }

        /** Distinguishes a valid zero-mAh boundary reading from a boundary that was unavailable. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `battery_sessions` ADD COLUMN `screenOffBoundaryCaptured` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Marks individual sample intervals owned by an exact screen-off boundary delta. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `raw_battery_samples` ADD COLUMN `excludeMahFromAttribution` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `battery_sessions` ADD COLUMN `screenOffBoundaryDurationMs` INTEGER NOT NULL DEFAULT 0")
                // In schema 15, a captured boundary was used only when no intermediate OFF
                // samples covered that session span, so the existing OFF duration is its best
                // recoverable covered-duration value.
                db.execSQL("UPDATE `battery_sessions` SET `screenOffBoundaryDurationMs` = `screenOffMs` WHERE `screenOffBoundaryCaptured` = 1")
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
                    MIGRATION_10_11,
                    MIGRATION_11_12,
                    MIGRATION_12_13,
                    MIGRATION_13_14,
                    MIGRATION_14_15,
                    MIGRATION_15_16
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
