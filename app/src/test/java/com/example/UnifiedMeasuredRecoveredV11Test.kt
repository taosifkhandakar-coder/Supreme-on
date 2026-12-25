package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredAppCoverageHourEntity
import com.example.data.db.RecoveredCoverageHourEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.BackupDataset
import com.example.domain.IntelligentBackupMergeEngine
import com.example.domain.MergedRecoveryResult
import com.example.domain.ScreenTimeRecoveryCalculator
import com.example.domain.TimeAndFormatUtils
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UnifiedMeasuredRecoveredV11Test {

    private fun localHourEpoch(year: Int, month: Int, day: Int, hour: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(year, month - 1, day, hour, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun createInMemoryDb(context: Context): SupremeOnDatabase =
        Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    @Test
    fun migration10To11_mergesMatchingRows_preservesMeasured_clampsOverflow_andDropsOldTables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tmpFile = File.createTempFile("supreme_mig1011_", ".db", context.cacheDir)
        try {
            val openHelper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(tmpFile.absolutePath)
                    .callback(object : SupportSQLiteOpenHelper.Callback(10) {
                        override fun onCreate(db: SupportSQLiteDatabase) {}
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                    })
                    .build()
            )
            val sdb = openHelper.writableDatabase
            sdb.execSQL(
                """
                CREATE TABLE hourly_app_aggregates (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    packageName TEXT NOT NULL,
                    hourStartEpoch INTEGER NOT NULL,
                    localDate TEXT NOT NULL,
                    year INTEGER NOT NULL,
                    month INTEGER NOT NULL,
                    dayOfMonth INTEGER NOT NULL,
                    hourOfDay INTEGER NOT NULL,
                    totalForegroundMs INTEGER NOT NULL,
                    onBatteryForegroundMs INTEGER NOT NULL,
                    chargingForegroundMs INTEGER NOT NULL,
                    sessionCount INTEGER NOT NULL,
                    launchCount INTEGER NOT NULL,
                    attributedMah REAL,
                    attributedEnergyJ REAL,
                    wifiRxBytes INTEGER,
                    wifiTxBytes INTEGER,
                    mobileRxBytes INTEGER,
                    mobileTxBytes INTEGER,
                    measurementQuality TEXT NOT NULL,
                    isSealed INTEGER NOT NULL DEFAULT 0,
                    confidence REAL NOT NULL DEFAULT 1.0,
                    sourceTier TEXT NOT NULL DEFAULT 'MEASURED',
                    updatedAtMs INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            sdb.execSQL(
                """
                CREATE TABLE hourly_device_aggregates (
                    hourStartEpoch INTEGER PRIMARY KEY NOT NULL,
                    localDate TEXT NOT NULL,
                    year INTEGER NOT NULL,
                    month INTEGER NOT NULL,
                    dayOfMonth INTEGER NOT NULL,
                    hourOfDay INTEGER NOT NULL,
                    screenOnMs INTEGER NOT NULL,
                    screenOffMs INTEGER NOT NULL,
                    wholeDeviceDischargeMah REAL,
                    screenOnDischargeMah REAL,
                    screenOffDischargeMah REAL,
                    appAttributedMah REAL,
                    unallocatedMah REAL,
                    reconciliationAdjustmentMah REAL,
                    totalEnergyJ REAL,
                    screenOffEnergyJ REAL,
                    wifiRxBytes INTEGER,
                    wifiTxBytes INTEGER,
                    mobileRxBytes INTEGER,
                    mobileTxBytes INTEGER,
                    quality TEXT NOT NULL,
                    isSealed INTEGER NOT NULL DEFAULT 0,
                    osScreenOnMs INTEGER NOT NULL DEFAULT 0,
                    confidence REAL NOT NULL DEFAULT 1.0,
                    updatedAtMs INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            sdb.execSQL(
                """
                CREATE TABLE recovered_hourly_app_screen (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    packageName TEXT NOT NULL,
                    hourStartEpoch INTEGER NOT NULL,
                    localDate TEXT NOT NULL,
                    year INTEGER NOT NULL,
                    month INTEGER NOT NULL,
                    dayOfMonth INTEGER NOT NULL,
                    hourOfDay INTEGER NOT NULL,
                    totalForegroundMs INTEGER NOT NULL,
                    onBatteryForegroundMs INTEGER NOT NULL,
                    chargingForegroundMs INTEGER NOT NULL,
                    sessionCount INTEGER NOT NULL,
                    launchCount INTEGER NOT NULL,
                    attributedMah REAL,
                    attributedEnergyJ REAL,
                    wifiRxBytes INTEGER,
                    wifiTxBytes INTEGER,
                    mobileRxBytes INTEGER,
                    mobileTxBytes INTEGER,
                    measurementQuality TEXT NOT NULL,
                    isSealed INTEGER NOT NULL DEFAULT 0,
                    confidence REAL NOT NULL DEFAULT 0.0,
                    sourceTier TEXT NOT NULL DEFAULT 'RECOVERY_MODEL',
                    updatedAtMs INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            sdb.execSQL(
                """
                CREATE TABLE recovered_hourly_device_screen (
                    hourStartEpoch INTEGER PRIMARY KEY NOT NULL,
                    localDate TEXT NOT NULL,
                    year INTEGER NOT NULL,
                    month INTEGER NOT NULL,
                    dayOfMonth INTEGER NOT NULL,
                    hourOfDay INTEGER NOT NULL,
                    screenOnMs INTEGER NOT NULL,
                    screenOffMs INTEGER NOT NULL,
                    wholeDeviceDischargeMah REAL,
                    screenOnDischargeMah REAL,
                    screenOffDischargeMah REAL,
                    appAttributedMah REAL,
                    unallocatedMah REAL,
                    reconciliationAdjustmentMah REAL,
                    totalEnergyJ REAL,
                    screenOffEnergyJ REAL,
                    wifiRxBytes INTEGER,
                    wifiTxBytes INTEGER,
                    mobileRxBytes INTEGER,
                    mobileTxBytes INTEGER,
                    quality TEXT NOT NULL,
                    isSealed INTEGER NOT NULL DEFAULT 0,
                    osScreenOnMs INTEGER NOT NULL DEFAULT 0,
                    confidence REAL NOT NULL DEFAULT 0.0,
                    updatedAtMs INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )

            val h = localHourEpoch(2026, 12, 18, 11)
            val min = 60_000L
            // Measured YouTube: 40m
            sdb.execSQL(
                "INSERT INTO hourly_app_aggregates (packageName, hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, totalForegroundMs, onBatteryForegroundMs, chargingForegroundMs, sessionCount, launchCount, attributedMah, measurementQuality, isSealed, confidence, sourceTier, updatedAtMs) " +
                    "VALUES ('com.google.android.youtube', $h, '2026-12-18', 2026, 12, 18, 11, ${40 * min}, ${40 * min}, 0, 2, 1, 120.5, 'MEASURED', 0, 1.0, 'MEASURED', $h)"
            )
            // Recovered YouTube: 25m -> must clamp to 20m so M(40m) + H(20m) == 60m!
            sdb.execSQL(
                "INSERT INTO recovered_hourly_app_screen (packageName, hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, totalForegroundMs, onBatteryForegroundMs, chargingForegroundMs, sessionCount, launchCount, attributedMah, wifiRxBytes, measurementQuality, isSealed, confidence, sourceTier, updatedAtMs) " +
                    "VALUES ('com.google.android.youtube', $h, '2026-12-18', 2026, 12, 18, 11, ${25 * min}, ${25 * min}, 0, 1, 1, 60.0, 50000, 'RECOVERED', 0, 0.8, 'RECOVERY_MODEL', $h)"
            )
            // Recovered-only app (no M row) -> must insert with RECOVERY_ONLY
            sdb.execSQL(
                "INSERT INTO recovered_hourly_app_screen (packageName, hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, totalForegroundMs, onBatteryForegroundMs, chargingForegroundMs, sessionCount, launchCount, mobileRxBytes, measurementQuality, isSealed, confidence, sourceTier, updatedAtMs) " +
                    "VALUES ('com.bg.only', $h, '2026-12-18', 2026, 12, 18, 11, 0, 0, 0, 0, 0, 12345, 'RECOVERED', 0, 0.7, 'RECOVERY_MODEL', $h)"
            )
            // Device M(40m) + H(25m) -> clamp H to 20m, keep osScreenOnMs = MAX(40m, 60m) = 60m, isSealed = MAX(0, 1) = 1
            sdb.execSQL(
                "INSERT INTO hourly_device_aggregates (hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, screenOnMs, screenOffMs, wholeDeviceDischargeMah, quality, isSealed, osScreenOnMs, confidence, updatedAtMs) " +
                    "VALUES ($h, '2026-12-18', 2026, 12, 18, 11, ${40 * min}, ${20 * min}, 150.0, 'MEASURED', 0, ${40 * min}, 1.0, $h)"
            )
            sdb.execSQL(
                "INSERT INTO recovered_hourly_device_screen (hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, screenOnMs, screenOffMs, quality, isSealed, osScreenOnMs, confidence, updatedAtMs) " +
                    "VALUES ($h, '2026-12-18', 2026, 12, 18, 11, ${25 * min}, 0, 'RECOVERED', 1, ${60 * min}, 0.9, $h)"
            )

            SupremeOnDatabase.MIGRATION_10_11.migrate(sdb)

            val tables = mutableSetOf<String>()
            sdb.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
                while (c.moveToNext()) tables.add(c.getString(0))
            }
            assertFalse(tables.contains("recovered_hourly_app_screen"))
            assertFalse(tables.contains("recovered_hourly_device_screen"))

            sdb.query("SELECT packageName, totalForegroundMs, attributedMah, measurementQuality, recoveredForegroundMs, recoveredAttributedMah, recoveredWifiRxBytes FROM hourly_app_aggregates WHERE packageName = 'com.google.android.youtube'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(40 * min, c.getLong(1))
                assertEquals(120.5, c.getDouble(2), 0.001)
                assertEquals("MEASURED", c.getString(3))
                assertEquals(20 * min, c.getLong(4)) // clamped!
                assertEquals(60.0, c.getDouble(5), 0.001)
                assertEquals(50_000L, c.getLong(6))
            }
            sdb.query("SELECT measurementQuality, recoveredForegroundMs, recoveredMobileRxBytes FROM hourly_app_aggregates WHERE packageName = 'com.bg.only'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(MeasurementQuality.RECOVERY_ONLY, c.getString(0))
                assertEquals(0L, c.getLong(1))
                assertEquals(12_345L, c.getLong(2))
            }
            sdb.query("SELECT screenOnMs, recoveredScreenOnMs, osScreenOnMs, isSealed FROM hourly_device_aggregates WHERE hourStartEpoch = $h").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(40 * min, c.getLong(0))
                assertEquals(20 * min, c.getLong(1)) // clamped!
                assertEquals(60 * min, c.getLong(2))
                assertEquals(1, c.getInt(3))
            }

            sdb.close()
            openHelper.close()
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun singleTableIsolation_preservingMeasuredAndRecoveredAcrossUpsertsAndDeletes() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        try {
            val h = localHourEpoch(2026, 12, 18, 11)
            val date = TimeAndFormatUtils.formatLocalDate(h)
            val min = 60_000L

            // Write M = 40m YouTube
            db.usageDao().upsertMeasuredHourlyAppPreservingRecovered(
                HourlyAppAggregateEntity(
                    packageName = "com.google.android.youtube",
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 11,
                    totalForegroundMs = 40 * min, onBatteryForegroundMs = 40 * min, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 100.0, attributedEnergyJ = 1386.0,
                    wifiRxBytes = 1000L, wifiTxBytes = 200L, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            )
            // Write H = 20m YouTube + mobile bytes into the SAME row
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.google.android.youtube",
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 11,
                    totalForegroundMs = 20 * min, onBatteryForegroundMs = 20 * min, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 50.0, attributedEnergyJ = 693.0,
                    mobileRxBytes = 5_000L, mobileTxBytes = 500L,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
                )
            )
            // Write H-only network background app (0ms fg)
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.net.bg",
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 11,
                    totalForegroundMs = 0L, sessionCount = 0,
                    mobileRxBytes = 9_999L,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
                )
            )

            // Verify single row for YouTube holds both M and H (F = M + H = 60m)
            val allUnified = db.usageDao().getAllUnifiedHourlyAppAggregatesSync()
            assertEquals(2, allUnified.size)
            val yt = allUnified.single { it.packageName == "com.google.android.youtube" }
            assertEquals(40 * min, yt.totalForegroundMs)
            assertEquals(20 * min, yt.recoveredForegroundMs)
            assertEquals(60 * min, yt.fullForegroundMs)
            assertEquals(1000L, yt.wifiRxBytes)
            assertEquals(5_000L, yt.recoveredMobileRxBytes)

            // Complete-mode query must hide RECOVERY_ONLY rows
            val measuredOnly = db.usageDao().getHourlyAppAggregatesForDate(date)
            assertEquals(1, measuredOnly.size)
            assertEquals("com.google.android.youtube", measuredOnly.single().packageName)

            // Re-upserting M must NOT wipe H
            db.usageDao().upsertMeasuredHourlyAppPreservingRecovered(
                yt.copy(totalForegroundMs = 42 * min, recoveredForegroundMs = 0L, recoveredMobileRxBytes = null)
            )
            val ytAfterM = db.usageDao().getAllUnifiedHourlyAppAggregatesSync().single { it.packageName == "com.google.android.youtube" }
            assertEquals(42 * min, ytAfterM.totalForegroundMs)
            assertEquals(20 * min, ytAfterM.recoveredForegroundMs)
            assertEquals(5_000L, ytAfterM.recoveredMobileRxBytes)

            // Deleting M in range converts YouTube row to RECOVERY_ONLY and keeps H intact
            db.usageDao().deleteAppUsageInRange(date, date)
            assertTrue(db.usageDao().getHourlyAppAggregatesForDate(date).isEmpty())
            val ytAfterDelM = db.usageDao().getAllUnifiedHourlyAppAggregatesSync().single { it.packageName == "com.google.android.youtube" }
            assertEquals(0L, ytAfterDelM.totalForegroundMs)
            assertEquals(MeasurementQuality.RECOVERY_ONLY, ytAfterDelM.measurementQuality)
            assertEquals(20 * min, ytAfterDelM.recoveredForegroundMs)

            // Deleting H removes H-only rows completely
            val deletedH = db.recoveredScreenDao().deleteAllRecoveredDataOnly()
            assertEquals(2, deletedH)
            assertTrue(db.usageDao().getAllUnifiedHourlyAppAggregatesSync().isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun attributeResidualScreenOnGaps_removesUnsealedSystemUnknownAndNeverSynthesizesIt() {
        val h = localHourEpoch(2026, 12, 18, 10)
        val date = TimeAndFormatUtils.formatLocalDate(h)
        val hSealed = localHourEpoch(2026, 12, 5, 10)
        val dateSealed = TimeAndFormatUtils.formatLocalDate(hSealed)
        val min = 60_000L

        val recApp = RecoveredHourlyAppScreenEntity(
            id = 1L, packageName = "com.user.app", hourStartEpoch = h, localDate = date,
            year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
            totalForegroundMs = 15 * min, sessionCount = 1,
            measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
        )
        val unsealedLegacyUnknown = RecoveredHourlyAppScreenEntity(
            id = 99L, packageName = ScreenTimeRecoveryCalculator.UNATTRIBUTED_SCREEN_ON_PKG,
            hourStartEpoch = h, localDate = date,
            year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
            totalForegroundMs = 15 * min, sessionCount = 1,
            measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h,
            isSealed = false
        )
        val sealedLegacyUnknown = RecoveredHourlyAppScreenEntity(
            id = 100L, packageName = ScreenTimeRecoveryCalculator.UNATTRIBUTED_SCREEN_ON_PKG,
            hourStartEpoch = hSealed, localDate = dateSealed,
            year = 2026, month = 12, dayOfMonth = 5, hourOfDay = 10,
            totalForegroundMs = 10 * min, sessionCount = 1,
            measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = hSealed,
            isSealed = true
        )
        val recDev = RecoveredHourlyDeviceScreenEntity(
            hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
            screenOnMs = 20 * min, screenOffMs = 0L, osScreenOnMs = 60 * min,
            quality = MeasurementQuality.RECOVERED, updatedAtMs = h
        )
        val baseMerge = MergedRecoveryResult(
            appRowsToUpsert = listOf(recApp, unsealedLegacyUnknown),
            appIdsToDelete = emptyList(),
            deviceRowsToUpsert = listOf(recDev),
            deviceHoursToDelete = emptyList(),
            touchedDates = setOf(date),
            newlyAddedDeviceScreenOnMs = 20 * min,
            newlyAddedAppMs = 30 * min,
            totalStoredDeviceScreenOnMs = 20 * min,
            totalStoredAppMs = 30 * min,
            hoursUpdatedCount = 1
        )
        val result = ScreenTimeRecoveryCalculator.attributeResidualScreenOnGaps(
            merged = baseMerge,
            existingApps = listOf(unsealedLegacyUnknown, sealedLegacyUnknown),
            existingDevices = emptyList(),
            measuredAppHours = mapOf(h to 30 * min),
            measuredDeviceScreenOnHours = mapOf(h to 40 * min),
            sealedUntilMs = localHourEpoch(2026, 12, 8, 0),
            nowMs = h + 60 * min
        )
        assertTrue(result.appRowsToUpsert.none { it.packageName == ScreenTimeRecoveryCalculator.UNATTRIBUTED_SCREEN_ON_PKG })
        assertTrue(result.appIdsToDelete.contains(unsealedLegacyUnknown.id))
        assertFalse(result.appIdsToDelete.contains(sealedLegacyUnknown.id))
        assertEquals(15 * min, result.totalStoredAppMs)
    }

    @Test
    fun rawBatteryRetentionIsTenDays_andBackupCoverageLedgerIncludedInRecordCount() {
        assertEquals(10L * 24L * 60L * 60L * 1000L, AggregationAndCleanupEngine.RAW_BATTERY_SAMPLE_RETENTION_MS)
        val ds = BackupDataset(
            recoveredCoverageHours = listOf(
                RecoveredCoverageHourEntity(hourStartEpoch = 1000L, localDate = "2026-12-18")
            ),
            recoveredAppCoverageHours = listOf(
                RecoveredAppCoverageHourEntity(packageName = "com.a", hourStartEpoch = 1000L, localDate = "2026-12-18")
            )
        )
        assertEquals(2, ds.totalRecordCount())
    }

    @Test
    fun backupRestoreReconciliation_preventsDoubleCountingRecoveredOverlapInTenDayWindow() {
        val h = localHourEpoch(2026, 12, 18, 15)
        val date = TimeAndFormatUtils.formatLocalDate(h)
        val min = 60_000L
        val nowMs = h + 2 * 3_600_000L

        // Scenario 1: existing M = 25m + existing H = 20m, incoming backup also has overlapping H = 20m + battery/net
        val existingDataset = BackupDataset(
            hourlyAppAggregates = listOf(
                HourlyAppAggregateEntity(
                    packageName = "com.dup.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 15,
                    totalForegroundMs = 25 * min, onBatteryForegroundMs = 25 * min, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 50.0, attributedEnergyJ = 693.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            ),
            hourlyDeviceAggregates = listOf(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 15,
                    screenOnMs = 25 * min, screenOffMs = 0L, wholeDeviceDischargeMah = 50.0,
                    screenOnDischargeMah = 50.0, screenOffDischargeMah = null, appAttributedMah = 50.0,
                    unallocatedMah = 0.0, reconciliationAdjustmentMah = null, totalEnergyJ = 693.0, screenOffEnergyJ = null,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED
                )
            ),
            recoveredHourlyAppScreen = listOf(
                RecoveredHourlyAppScreenEntity(
                    id = 10L, packageName = "com.dup.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 15,
                    totalForegroundMs = 20 * min, sessionCount = 1,
                    attributedMah = null, wifiRxBytes = 4_000L,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = nowMs - 10_000L
                )
            )
        )
        val incomingBackup = BackupDataset(
            recoveredHourlyAppScreen = listOf(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.dup.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 15,
                    totalForegroundMs = 20 * min, sessionCount = 1,
                    attributedMah = 40.0, wifiRxBytes = 4_000L, mobileRxBytes = 2_000L,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = nowMs
                )
            )
        )
        val plan = IntelligentBackupMergeEngine.planMerge(
            existing = existingDataset,
            incoming = incomingBackup,
            sealedUntilEpochMs = 0L
        )
        val mergedApps = plan.recoveredHourlyAppToInsert.filter { it.packageName == "com.dup.app" && it.hourStartEpoch == h }
        assertTrue("Reconciled H must not double-count overlapping 20m recovered time", mergedApps.isEmpty() || mergedApps.single().totalForegroundMs <= 35 * min)
        if (mergedApps.isNotEmpty()) {
            val row = mergedApps.single()
            assertEquals("Existing 20m + overlapping 20m without distinct spans stays 20m (capped)", 20 * min, row.totalForegroundMs)
            assertEquals(40.0, row.attributedMah!!, 0.001)
            assertEquals(4_000L, row.wifiRxBytes)
            assertEquals(2_000L, row.mobileRxBytes)
        }
    }

    @Test
    fun backupRestoreReconciliation_scenario2_recoveryFirstThenRestoreMeasuredClampsRecovered() {
        val h = localHourEpoch(2026, 12, 18, 16)
        val date = TimeAndFormatUtils.formatLocalDate(h)
        val min = 60_000L

        // Scenario 2: Device already ran recovery (H = 50m), then user restores backup containing M = 40m
        val existingDataset = BackupDataset(
            recoveredHourlyAppScreen = listOf(
                RecoveredHourlyAppScreenEntity(
                    id = 20L, packageName = "com.sc2.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 16,
                    totalForegroundMs = 50 * min, sessionCount = 2,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
                )
            )
        )
        val incomingBackup = BackupDataset(
            hourlyAppAggregates = listOf(
                HourlyAppAggregateEntity(
                    packageName = "com.sc2.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 16,
                    totalForegroundMs = 40 * min, onBatteryForegroundMs = 40 * min, chargingForegroundMs = 0L,
                    sessionCount = 2, launchCount = 1, attributedMah = 90.0, attributedEnergyJ = 1247.0,
                    wifiRxBytes = 3_000L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            ),
            recoveredHourlyAppScreen = listOf(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.sc2.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 16,
                    totalForegroundMs = 50 * min, sessionCount = 2,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h + 5_000L
                )
            )
        )
        val plan = IntelligentBackupMergeEngine.planMerge(
            existing = existingDataset,
            incoming = incomingBackup,
            sealedUntilEpochMs = 0L
        )
        // Incoming M (40m) must be inserted untouched, and reconciled H must be clamped to <= 20m!
        val insertedM = plan.hourlyAppToInsert.single { it.packageName == "com.sc2.app" && it.hourStartEpoch == h }
        assertEquals(40 * min, insertedM.totalForegroundMs)
        val mergedH = plan.recoveredHourlyAppToInsert.filter { it.packageName == "com.sc2.app" && it.hourStartEpoch == h }
        assertTrue(mergedH.isNotEmpty())
        assertEquals("After restoring 40m M, reconciled H must clamp to 20m so M+H <= 60m", 20 * min, mergedH.single().totalForegroundMs)
    }

    @Test
    fun daoUpserts_permanentlyProtectSealedRowsFromModification() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        try {
            val h = localHourEpoch(2026, 12, 5, 9)
            val date = TimeAndFormatUtils.formatLocalDate(h)
            val min = 60_000L

            db.usageDao().upsertMeasuredHourlyAppPreservingRecovered(
                HourlyAppAggregateEntity(
                    packageName = "com.sealed.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 5, hourOfDay = 9,
                    totalForegroundMs = 30 * min, onBatteryForegroundMs = 30 * min, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 60.0, attributedEnergyJ = 800.0,
                    wifiRxBytes = 500L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED, isSealed = true
                )
            )
            db.usageDao().upsertMeasuredHourlyDevicePreservingRecovered(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 5, hourOfDay = 9,
                    screenOnMs = 30 * min, screenOffMs = 30 * min,
                    wholeDeviceDischargeMah = 80.0, screenOnDischargeMah = 60.0, screenOffDischargeMah = 20.0,
                    appAttributedMah = 60.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                    totalEnergyJ = 1000.0, screenOffEnergyJ = 200.0,
                    wifiRxBytes = 500L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED, isSealed = true
                )
            )

            // Attempt to overwrite sealed row via BOTH measured and recovered DAO helpers
            db.usageDao().upsertMeasuredHourlyAppPreservingRecovered(
                HourlyAppAggregateEntity(
                    packageName = "com.sealed.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 5, hourOfDay = 9,
                    totalForegroundMs = 5 * min, onBatteryForegroundMs = 5 * min, chargingForegroundMs = 0L,
                    sessionCount = 9, launchCount = 9, attributedMah = 999.0, attributedEnergyJ = 9999.0,
                    wifiRxBytes = 9999L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED, isSealed = false
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.sealed.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 5, hourOfDay = 9,
                    totalForegroundMs = 15 * min, sessionCount = 2,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h + 1000L
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 5, hourOfDay = 9,
                    screenOnMs = 15 * min, screenOffMs = 0L,
                    quality = MeasurementQuality.RECOVERED, updatedAtMs = h + 1000L
                )
            )

            val appAfter = db.usageDao().getAllUnifiedHourlyAppAggregatesSync().single()
            assertEquals(30 * min, appAfter.totalForegroundMs)
            assertEquals(0L, appAfter.recoveredForegroundMs)
            assertEquals(60.0, appAfter.attributedMah!!, 0.001)
            assertTrue(appAfter.isSealed)

            val devAfter = db.usageDao().getAllUnifiedHourlyDeviceAggregatesSync().single()
            assertEquals(30 * min, devAfter.screenOnMs)
            assertEquals(0L, devAfter.recoveredScreenOnMs)
            assertTrue(devAfter.isSealed)
        } finally {
            db.close()
        }
    }

    @Test
    fun backupMerge_multiAppCombinedCap_andScenario2WithoutIncomingRecovered_andIdempotency() {
        val h = localHourEpoch(2026, 12, 18, 13)
        val date = TimeAndFormatUtils.formatLocalDate(h)
        val min = 60_000L

        // Existing: App A has H = 30m, App B has H = 30m (total H = 60m)
        val existing = BackupDataset(
            recoveredHourlyAppScreen = listOf(
                RecoveredHourlyAppScreenEntity(
                    id = 1L, packageName = "com.app.a", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 13,
                    totalForegroundMs = 30 * min, sessionCount = 1,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
                ),
                RecoveredHourlyAppScreenEntity(
                    id = 2L, packageName = "com.app.b", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 13,
                    totalForegroundMs = 30 * min, sessionCount = 1,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
                )
            )
        )
        // Incoming backup has M = 20m for App C and M_dev = 40m + H_dev = 50m (NO incoming H app rows!)
        val incoming = BackupDataset(
            hourlyAppAggregates = listOf(
                HourlyAppAggregateEntity(
                    packageName = "com.app.c", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 13,
                    totalForegroundMs = 20 * min, onBatteryForegroundMs = 20 * min, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 40.0, attributedEnergyJ = 550.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            ),
            hourlyDeviceAggregates = listOf(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 13,
                    screenOnMs = 40 * min, screenOffMs = 20 * min,
                    wholeDeviceDischargeMah = 80.0, screenOnDischargeMah = 60.0, screenOffDischargeMah = 20.0,
                    appAttributedMah = 40.0, unallocatedMah = 20.0, reconciliationAdjustmentMah = null,
                    totalEnergyJ = 1000.0, screenOffEnergyJ = 200.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED
                )
            ),
            recoveredHourlyDeviceScreen = listOf(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 13,
                    screenOnMs = 50 * min, screenOffMs = 0L, osScreenOnMs = 60 * min,
                    quality = MeasurementQuality.RECOVERED, updatedAtMs = h
                )
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, incoming, sealedUntilEpochMs = 0L)
        val combinedRecAfter = plan.recoveredHourlyAppToInsert
            .filter { it.hourStartEpoch == h }
            .sumOf { it.totalForegroundMs }
        assertTrue(
            "Combined M(20m) + H(A+B) must never exceed 60m (got ${20 * min + combinedRecAfter}ms)",
            20 * min + combinedRecAfter <= 60 * min
        )
        assertEquals(40 * min, combinedRecAfter)

        val devH = plan.recoveredHourlyDeviceToInsert.single { it.hourStartEpoch == h }
        assertEquals("Incoming H_dev must clamp to 60m - incoming M_dev(40m) = 20m", 20 * min, devH.screenOnMs)

        // Idempotency: re-planning the exact same backup after applying merge emits no inflating H rows
        val postState = BackupDataset(
            hourlyAppAggregates = incoming.hourlyAppAggregates,
            hourlyDeviceAggregates = incoming.hourlyDeviceAggregates,
            recoveredHourlyAppScreen = plan.recoveredHourlyAppToInsert,
            recoveredHourlyDeviceScreen = plan.recoveredHourlyDeviceToInsert
        )
        val plan2 = IntelligentBackupMergeEngine.planMerge(postState, incoming, sealedUntilEpochMs = 0L)
        assertTrue("Re-restoring same backup must not inflate or duplicate H app rows", plan2.recoveredHourlyAppToInsert.isEmpty())
        assertTrue("Re-restoring same backup must not inflate or duplicate H device rows", plan2.recoveredHourlyDeviceToInsert.isEmpty())
    }
}
