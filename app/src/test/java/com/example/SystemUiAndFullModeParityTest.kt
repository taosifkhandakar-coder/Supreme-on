package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppUsageSummaryRow
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.BackupDataset
import com.example.domain.EffectiveUsageRepository
import com.example.domain.IntelligentBackupMergeEngine
import com.example.domain.RecoveryComputationOutput
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.ScreenTimeRecoveryCalculator
import com.example.domain.ScreenTimeRepository
import com.example.domain.TimeAndFormatUtils
import com.example.domain.UsageSummaryMerger
import com.example.monitoring.InputMethodFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class SystemUiAndFullModeParityTest {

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
    fun inputMethodFilter_excludesSystemUi_preservesLauncherAndSystemUnknown() {
        assertTrue(InputMethodFilter.isInvalidRecoveredForegroundPackage("com.android.systemui"))
        assertFalse(InputMethodFilter.isInvalidRecoveredForegroundPackage("com.miui.home"))
        assertFalse(InputMethodFilter.isInvalidRecoveredForegroundPackage("system.unknown"))
        assertEquals("system.unknown", InputMethodFilter.UNATTRIBUTED_SCREEN_ON_PACKAGE)
        assertEquals("System / Unknown", InputMethodFilter.UNATTRIBUTED_SCREEN_ON_LABEL)
        assertEquals(
            InputMethodFilter.UNATTRIBUTED_SCREEN_ON_PACKAGE,
            ScreenTimeRecoveryCalculator.UNATTRIBUTED_SCREEN_ON_PKG
        )
    }

    @Test
    fun mergeWithExistingRecovered_excludesSystemUi_preservesNetworkAndLauncher_andNoOverlapInflation() {
        val h = localHourEpoch(2026, 12, 16, 14)
        val date = TimeAndFormatUtils.formatLocalDate(h)
        val min = 60_000L

        val existingApps = listOf(
            // Legacy System UI row WITH OS network bytes -> keep row, zero fg/sessions/energy
            RecoveredHourlyAppScreenEntity(
                id = 1L,
                packageName = "com.android.systemui",
                hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 14,
                totalForegroundMs = 15 * min, sessionCount = 4,
                attributedMah = 25.0, attributedEnergyJ = 340.0,
                wifiRxBytes = 12_345L,
                measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
            ),
            // Legitimate launcher row -> must be preserved
            RecoveredHourlyAppScreenEntity(
                id = 2L,
                packageName = "com.miui.home",
                hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 14,
                totalForegroundMs = 10 * min, sessionCount = 2,
                measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
            ),
            // Large overlapping recovered app (35m) when measured device is 30m & measured app is 25m
            RecoveredHourlyAppScreenEntity(
                id = 3L,
                packageName = "com.google.android.youtube",
                hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 14,
                totalForegroundMs = 35 * min, sessionCount = 3,
                measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
            )
        )
        val existingDevices = listOf(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 14,
                screenOnMs = 10 * min, screenOffMs = 0L, osScreenOnMs = 40 * min,
                quality = MeasurementQuality.RECOVERED, updatedAtMs = h
            )
        )
        val fresh = RecoveryComputationOutput(
            hourlyAppRows = listOf(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.android.systemui",
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 14,
                    totalForegroundMs = 20 * min, sessionCount = 5,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h + 1_000L
                )
            ),
            hourlyDeviceRows = emptyList(),
            touchedHourStarts = setOf(h),
            touchedDates = setOf(date),
            totalRecoveredAppMs = 20 * min,
            totalRecoveredDeviceScreenOnMs = 0L
        )

        // Non-authoritative hour: osScreenOnMs = 40m, measuredOn = 30m, measuredAppSum = 25m
        // Old nonAuthFloor bug would sum measuredAppSum (25m) + existingAppSum (60m) -> 60m budget!
        // Correct logic strictly uses osScreenOnMs (40m) -> maxAllowedAppRec = 40m - 25m = 15m!
        val merged = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = fresh,
            existingApps = existingApps,
            existingDevices = existingDevices,
            measuredAppHours = mapOf(h to 25 * min),
            measuredDeviceScreenOnHours = mapOf(h to 30 * min),
            measuredDeviceScreenOffHours = mapOf(h to 20 * min),
            sawDeviceScreenEvents = true,
            nowMs = h + 2_000L,
            authoritativeFreshHours = emptySet()
        )

        val sysUi = merged.appRowsToUpsert.single { it.packageName == "com.android.systemui" }
        assertEquals(0L, sysUi.totalForegroundMs)
        assertEquals(0, sysUi.sessionCount)
        assertEquals(12_345L, sysUi.wifiRxBytes)

        val launcher = merged.appRowsToUpsert.singleOrNull { it.packageName == "com.miui.home" }
        assertTrue("Launcher com.miui.home must remain preserved", launcher != null && launcher.totalForegroundMs > 0L)

        val totalRecFg = merged.appRowsToUpsert.sumOf { it.totalForegroundMs }
        assertTrue(
            "Recovered fg ($totalRecFg) + measured app fg (${25 * min}) must NOT exceed osScreenOnMs (${40 * min})",
            25 * min + totalRecFg <= 40 * min
        )
        assertEquals(15 * min, totalRecFg)

        // Idempotency: running mergeWithExistingRecovered again with the merged rows produces the same totals
        val mergedAgain = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = fresh,
            existingApps = merged.appRowsToUpsert,
            existingDevices = if (merged.deviceRowsToUpsert.isNotEmpty()) merged.deviceRowsToUpsert else existingDevices,
            measuredAppHours = mapOf(h to 25 * min),
            measuredDeviceScreenOnHours = mapOf(h to 30 * min),
            measuredDeviceScreenOffHours = mapOf(h to 20 * min),
            sawDeviceScreenEvents = true,
            nowMs = h + 3_000L,
            authoritativeFreshHours = emptySet()
        )
        assertTrue("Re-running merge must not rewrite unchanged rows", mergedAgain.appRowsToUpsert.isEmpty())
        assertTrue("Re-running merge must not delete preserved rows", mergedAgain.appIdsToDelete.isEmpty())
        assertEquals(0L, mergedAgain.newlyAddedAppMs)
        assertEquals(totalRecFg, mergedAgain.totalStoredAppMs)
    }

    @Test
    fun migration10To11_scrubsSystemUiForeground_keepsSystemUiNetworkBytes_andSkipsFgOnlySystemUi() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tmpFile = File.createTempFile("supreme_mig_sysui_", ".db", context.cacheDir)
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
                    year INTEGER NOT NULL, month INTEGER NOT NULL, dayOfMonth INTEGER NOT NULL, hourOfDay INTEGER NOT NULL,
                    totalForegroundMs INTEGER NOT NULL, onBatteryForegroundMs INTEGER NOT NULL, chargingForegroundMs INTEGER NOT NULL,
                    sessionCount INTEGER NOT NULL, launchCount INTEGER NOT NULL,
                    attributedMah REAL, attributedEnergyJ REAL,
                    wifiRxBytes INTEGER, wifiTxBytes INTEGER, mobileRxBytes INTEGER, mobileTxBytes INTEGER,
                    measurementQuality TEXT NOT NULL, isSealed INTEGER NOT NULL DEFAULT 0,
                    confidence REAL NOT NULL DEFAULT 1.0, sourceTier TEXT NOT NULL DEFAULT 'MEASURED', updatedAtMs INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            sdb.execSQL(
                """
                CREATE TABLE hourly_device_aggregates (
                    hourStartEpoch INTEGER PRIMARY KEY NOT NULL,
                    localDate TEXT NOT NULL,
                    year INTEGER NOT NULL, month INTEGER NOT NULL, dayOfMonth INTEGER NOT NULL, hourOfDay INTEGER NOT NULL,
                    screenOnMs INTEGER NOT NULL, screenOffMs INTEGER NOT NULL,
                    wholeDeviceDischargeMah REAL, screenOnDischargeMah REAL, screenOffDischargeMah REAL,
                    appAttributedMah REAL, unallocatedMah REAL, reconciliationAdjustmentMah REAL,
                    totalEnergyJ REAL, screenOffEnergyJ REAL,
                    wifiRxBytes INTEGER, wifiTxBytes INTEGER, mobileRxBytes INTEGER, mobileTxBytes INTEGER,
                    quality TEXT NOT NULL, isSealed INTEGER NOT NULL DEFAULT 0,
                    osScreenOnMs INTEGER NOT NULL DEFAULT 0, confidence REAL NOT NULL DEFAULT 1.0, updatedAtMs INTEGER NOT NULL DEFAULT 0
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
                    year INTEGER NOT NULL, month INTEGER NOT NULL, dayOfMonth INTEGER NOT NULL, hourOfDay INTEGER NOT NULL,
                    totalForegroundMs INTEGER NOT NULL, onBatteryForegroundMs INTEGER NOT NULL, chargingForegroundMs INTEGER NOT NULL,
                    sessionCount INTEGER NOT NULL, launchCount INTEGER NOT NULL,
                    attributedMah REAL, attributedEnergyJ REAL,
                    wifiRxBytes INTEGER, wifiTxBytes INTEGER, mobileRxBytes INTEGER, mobileTxBytes INTEGER,
                    measurementQuality TEXT NOT NULL, isSealed INTEGER NOT NULL DEFAULT 0,
                    confidence REAL NOT NULL DEFAULT 0.0, sourceTier TEXT NOT NULL DEFAULT 'RECOVERY_MODEL', updatedAtMs INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            sdb.execSQL(
                """
                CREATE TABLE recovered_hourly_device_screen (
                    hourStartEpoch INTEGER PRIMARY KEY NOT NULL,
                    localDate TEXT NOT NULL,
                    year INTEGER NOT NULL, month INTEGER NOT NULL, dayOfMonth INTEGER NOT NULL, hourOfDay INTEGER NOT NULL,
                    screenOnMs INTEGER NOT NULL, screenOffMs INTEGER NOT NULL,
                    wholeDeviceDischargeMah REAL, screenOnDischargeMah REAL, screenOffDischargeMah REAL,
                    appAttributedMah REAL, unallocatedMah REAL, reconciliationAdjustmentMah REAL,
                    totalEnergyJ REAL, screenOffEnergyJ REAL,
                    wifiRxBytes INTEGER, wifiTxBytes INTEGER, mobileRxBytes INTEGER, mobileTxBytes INTEGER,
                    quality TEXT NOT NULL, isSealed INTEGER NOT NULL DEFAULT 0,
                    osScreenOnMs INTEGER NOT NULL DEFAULT 0, confidence REAL NOT NULL DEFAULT 0.0, updatedAtMs INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )

            val h1 = localHourEpoch(2026, 12, 16, 10)
            val h2 = localHourEpoch(2026, 12, 16, 11)
            val min = 60_000L

            // h1: System UI with BOTH fg AND network bytes -> keep row with 0 fg + preserved wifiRxBytes
            sdb.execSQL(
                "INSERT INTO recovered_hourly_app_screen (packageName, hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, totalForegroundMs, onBatteryForegroundMs, chargingForegroundMs, sessionCount, launchCount, attributedMah, wifiRxBytes, measurementQuality, isSealed, confidence, sourceTier, updatedAtMs) " +
                    "VALUES ('com.android.systemui', $h1, '2026-12-16', 2026, 12, 16, 10, ${20 * min}, ${20 * min}, 0, 5, 1, 30.0, 8888, 'RECOVERED', 0, 0.8, 'RECOVERY_MODEL', $h1)"
            )
            // h2: System UI foreground-only -> MUST be skipped entirely during RECOVERY_ONLY insert
            sdb.execSQL(
                "INSERT INTO recovered_hourly_app_screen (packageName, hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, totalForegroundMs, onBatteryForegroundMs, chargingForegroundMs, sessionCount, launchCount, measurementQuality, isSealed, confidence, sourceTier, updatedAtMs) " +
                    "VALUES ('com.android.systemui', $h2, '2026-12-16', 2026, 12, 16, 11, ${15 * min}, ${15 * min}, 0, 3, 1, 'RECOVERED', 0, 0.8, 'RECOVERY_MODEL', $h2)"
            )
            // h2: Launcher com.miui.home -> preserved!
            sdb.execSQL(
                "INSERT INTO recovered_hourly_app_screen (packageName, hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, totalForegroundMs, onBatteryForegroundMs, chargingForegroundMs, sessionCount, launchCount, measurementQuality, isSealed, confidence, sourceTier, updatedAtMs) " +
                    "VALUES ('com.miui.home', $h2, '2026-12-16', 2026, 12, 16, 11, ${10 * min}, ${10 * min}, 0, 2, 1, 'RECOVERED', 0, 0.8, 'RECOVERY_MODEL', $h2)"
            )

            SupremeOnDatabase.MIGRATION_10_11.migrate(sdb)

            sdb.query("SELECT hourStartEpoch, recoveredForegroundMs, recoveredSessionCount, recoveredAttributedMah, recoveredWifiRxBytes FROM hourly_app_aggregates WHERE packageName = 'com.android.systemui'").use { c ->
                assertEquals("Only the h1 row with network bytes should survive", 1, c.count)
                assertTrue(c.moveToFirst())
                assertEquals(h1, c.getLong(0))
                assertEquals(0L, c.getLong(1))
                assertEquals(0, c.getInt(2))
                assertTrue(c.isNull(3))
                assertEquals(8888L, c.getLong(4))
            }
            sdb.query("SELECT recoveredForegroundMs FROM hourly_app_aggregates WHERE packageName = 'com.miui.home'").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(10 * min, c.getLong(0))
            }
            sdb.close()
            openHelper.close()
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun backupMerge_scrubsSystemUiRecoveredAndEstimated_preservesNetworkAndLauncher() {
        val h = localHourEpoch(2026, 12, 16, 15)
        val date = TimeAndFormatUtils.formatLocalDate(h)
        val min = 60_000L

        val incoming = BackupDataset(
            recoveredHourlyAppScreen = listOf(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.android.systemui",
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 15,
                    totalForegroundMs = 18 * min, sessionCount = 3,
                    attributedMah = 20.0, mobileRxBytes = 4_000L,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
                ),
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.miui.home",
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 15,
                    totalForegroundMs = 7 * min, sessionCount = 2,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
                )
            ),
            estimatedHourlyApps = listOf(
                EstimatedHourlyAppEntity(
                    packageName = "com.android.systemui",
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 15,
                    totalForegroundMs = 18 * min, onBatteryForegroundMs = 18 * min, chargingForegroundMs = 0L,
                    sessionCount = 3, launchCount = 1,
                    attributedMah = 20.0, attributedEnergyJ = 270.0,
                    wifiRxBytes = 5_000L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    confidence = 0.7, modelVersion = 1, computedAtMs = h
                )
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(
            existing = BackupDataset(),
            incoming = incoming,
            sealedUntilEpochMs = 0L
        )
        val sysRec = plan.recoveredHourlyAppToInsert.single { it.packageName == "com.android.systemui" }
        assertEquals(0L, sysRec.totalForegroundMs)
        assertEquals(0, sysRec.sessionCount)
        assertNull(sysRec.attributedMah)
        assertEquals(4_000L, sysRec.mobileRxBytes)

        val homeRec = plan.recoveredHourlyAppToInsert.single { it.packageName == "com.miui.home" }
        assertEquals(7 * min, homeRec.totalForegroundMs)

        val sysEst = plan.estimatedHourlyAppToUpsert.single { it.packageName == "com.android.systemui" }
        assertEquals(0L, sysEst.totalForegroundMs)
        assertEquals(0, sysEst.sessionCount)
        assertNull(sysEst.attributedMah)
        assertEquals(5_000L, sysEst.wifiRxBytes)
    }

    @Test
    fun sanitizeCorruptedHourlyAggregates_scrubsUnsealedSystemUi_preservesSealedAndNetworkBytes() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        val settingsStore = SettingsStore(context)
        try {
            runBlocking { settingsStore.resetForTesting() }
            val engine = AggregationAndCleanupEngine(db, settingsStore)
            val hOpen = localHourEpoch(2026, 12, 22, 10)
            val dOpen = TimeAndFormatUtils.formatLocalDate(hOpen)
            val hSealed = localHourEpoch(2026, 12, 5, 10)
            val dSealed = TimeAndFormatUtils.formatLocalDate(hSealed)
            val min = 60_000L

            // Unsealed System UI with network bytes -> keep row, zero fg/sessions/mAh
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.android.systemui", hourStartEpoch = hOpen, localDate = dOpen,
                    year = 2026, month = 12, dayOfMonth = 22, hourOfDay = 10,
                    totalForegroundMs = 12 * min, sessionCount = 2,
                    attributedMah = 15.0, wifiRxBytes = 7_777L,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = hOpen
                )
            )
            // Unsealed System UI foreground-only -> delete completely
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.android.systemui", hourStartEpoch = hOpen + 3_600_000L, localDate = dOpen,
                    year = 2026, month = 12, dayOfMonth = 22, hourOfDay = 11,
                    totalForegroundMs = 8 * min, sessionCount = 1,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = hOpen
                )
            )
            // Sealed legacy System UI row -> MUST stay untouched on disk
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.android.systemui", hourStartEpoch = hSealed, localDate = dSealed,
                    year = 2026, month = 12, dayOfMonth = 5, hourOfDay = 10,
                    totalForegroundMs = 9 * min, sessionCount = 1,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = hSealed
                )
            )
            val cutoff = localHourEpoch(2026, 12, 10, 0)
            db.usageDao().sealMeasuredHourlyAppsBefore(cutoff, cutoff)

            engine.sanitizeCorruptedHourlyAggregates()

            val openRows = db.recoveredScreenDao().getRecoveredHourlyAppsForDateSync(dOpen)
            assertEquals("Fg-only unsealed System UI row must be deleted", 1, openRows.size)
            val kept = openRows.single()
            assertEquals(hOpen, kept.hourStartEpoch)
            assertEquals(0L, kept.totalForegroundMs)
            assertEquals(0, kept.sessionCount)
            assertNull(kept.attributedMah)
            assertEquals(7_777L, kept.wifiRxBytes)

            val sealedRows = db.recoveredScreenDao().getRecoveredHourlyAppsForDateSync(dSealed)
            assertEquals(1, sealedRows.size)
            assertEquals(9 * min, sealedRows.single().totalForegroundMs)
        } finally {
            runBlocking { settingsStore.resetForTesting() }
            db.close()
        }
    }

    @Test
    fun usageSummaryMerger_scrubsSystemUiRecoveredForeground_preservesNetworkBytes() {
        val sysEst = AppUsageSummaryRow(
            packageName = "com.android.systemui", appName = "System UI", isSystemApp = true,
            totalForegroundMs = 20 * 60_000L, onBatteryForegroundMs = 20 * 60_000L, chargingForegroundMs = 0L,
            sessionCount = 4, launchCount = 1, attributedMah = 30.0, attributedEnergyJ = 400.0,
            wifiRxBytes = 3_333L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
        )
        val merged = UsageSummaryMerger.mergeAppSummaries(
            measured = emptyList(),
            estimated = listOf(sysEst),
            mode = ScreenTimeDisplayMode.FULL
        )
        val row = merged.single { it.row.packageName == "com.android.systemui" }
        assertEquals(0L, row.row.totalForegroundMs)
        assertEquals(0, row.row.sessionCount)
        assertEquals(3_333L, row.row.wifiRxBytes)

        val fgOnlyMerged = UsageSummaryMerger.mergeAppSummaries(
            measured = emptyList(),
            estimated = listOf(sysEst.copy(wifiRxBytes = null)),
            mode = ScreenTimeDisplayMode.FULL
        )
        assertTrue(fgOnlyMerged.isEmpty())
    }

    @Test
    fun effectiveUsageRepository_24hAndWeeklyParity_respectCompleteVsFullMode() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        val settingsStore = SettingsStore(context)
        try {
            runBlocking { settingsStore.resetForTesting() }
            val screenTimeRepo = ScreenTimeRepository(db.recoveredScreenDao(), settingsStore)
            val effRepo = EffectiveUsageRepository(
                usageDao = db.usageDao(),
                estimationDao = db.estimationDao(),
                trueBatteryDao = db.trueBatteryDao(),
                screenTimeRepository = screenTimeRepo,
                recoveredScreenDao = db.recoveredScreenDao()
            )

            val h = localHourEpoch(2026, 12, 16, 11)
            val date = TimeAndFormatUtils.formatLocalDate(h)
            val min = 60_000L

            // Measured: 40m YouTube, device screen-on 40m
            db.usageDao().upsertMeasuredHourlyDevicePreservingRecovered(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 11,
                    screenOnMs = 40 * min, screenOffMs = 20 * min,
                    wholeDeviceDischargeMah = 120.0, screenOnDischargeMah = 100.0, screenOffDischargeMah = 20.0,
                    appAttributedMah = 100.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                    totalEnergyJ = 1500.0, screenOffEnergyJ = 200.0,
                    wifiRxBytes = 1_000L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED, osScreenOnMs = 60 * min
                )
            )
            db.usageDao().upsertMeasuredHourlyAppPreservingRecovered(
                HourlyAppAggregateEntity(
                    packageName = "com.google.android.youtube", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 11,
                    totalForegroundMs = 40 * min, onBatteryForegroundMs = 40 * min, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 100.0, attributedEnergyJ = 1300.0,
                    wifiRxBytes = 1_000L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            )
            // Recovered: +20m YouTube, +20m device screen-on (total F = 60m)
            db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 11,
                    screenOnMs = 20 * min, screenOffMs = 0L, osScreenOnMs = 60 * min,
                    quality = MeasurementQuality.RECOVERED, updatedAtMs = h
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.google.android.youtube", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 11,
                    totalForegroundMs = 20 * min, sessionCount = 1,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h
                )
            )

            db.usageDao().upsertDailyAggregate(
                com.example.data.db.DailyAggregateEntity(
                    localDate = date, year = 2026, month = 12, dayOfMonth = 16,
                    screenOnMs = 40 * min, screenOffMs = 20 * min,
                    combinedAppForegroundMs = 40 * min, appsUsedCount = 1, totalSessions = 1,
                    wholeDeviceDischargeMah = 120.0, appAttributedMah = 100.0,
                    screenOffDischargeMah = 20.0, unallocatedMah = 0.0,
                    totalEnergyJ = 1500.0, chargingSessionsCount = 0,
                    wifiRxBytes = 1_000L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    usbConnectionsCount = 0
                )
            )

            // COMPLETE mode: strictly M (40m)
            settingsStore.update { it.copy(screenTimeDisplayMode = "COMPLETE") }
            assertEquals(40 * min, effRepo.observeAllHourlyDeviceScreenTime().first().single().screenOnMs)
            assertEquals(40 * min, effRepo.observeAllHourlyAppTotals().first().single().totalForegroundMs)
            assertEquals(40 * min, effRepo.observeHourlyAppTotalsForDate(date).first().single().totalForegroundMs)
            assertEquals(40 * min, effRepo.observeAllDailyDatesAndScreenTime().first().single().screenOnMs)

            // FULL mode: M + H (60m) across ALL 24H profile, daily, and Usage/Weekly parity flows
            settingsStore.update { it.copy(screenTimeDisplayMode = "FULL") }
            val dev24h = effRepo.observeAllHourlyDeviceScreenTime().first().single().screenOnMs
            val app24h = effRepo.observeAllHourlyAppTotals().first().single().totalForegroundMs
            val appDate = effRepo.observeHourlyAppTotalsForDate(date).first().single().totalForegroundMs
            val dailyScreen = effRepo.observeAllDailyDatesAndScreenTime().first().single().screenOnMs
            val usageSummaryScreen = effRepo.observeEffectiveAppUsageSummaryInRange(date, date).first().sumOf { it.row.totalForegroundMs }
            val weeklyAppDaily = effRepo.observeAllAppDailyRecords().first().filter { it.localDate == date }.sumOf { it.totalForegroundMs }

            assertEquals(60 * min, dev24h)
            assertEquals(60 * min, app24h)
            assertEquals(60 * min, appDate)
            assertEquals(60 * min, dailyScreen)
            assertEquals("Usage and Weekly totals must match in FULL mode", usageSummaryScreen, weeklyAppDaily)
            assertEquals(60 * min, usageSummaryScreen)
        } finally {
            runBlocking { settingsStore.resetForTesting() }
            db.close()
        }
    }
}
