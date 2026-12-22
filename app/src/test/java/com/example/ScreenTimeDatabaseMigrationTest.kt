package com.example

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppIdentityEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenTimeDatabaseMigrationTest {

    private val createdDbs = mutableListOf<String>()

    @After
    fun tearDown() {
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        createdDbs.forEach { ctx.deleteDatabase(it) }
        SupremeOnDatabase.closeAndReset()
    }

    @Test
    fun gapOnlyInserts_preserveAggregatedFlag_andAvoidDuplicates() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = Room.inMemoryDatabaseBuilder(ctx, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val base = 1_700_000_000_000L
            db.usageDao().insertRawForegroundSession(
                RawForegroundSessionEntity(
                    packageName = "com.app.a",
                    startTime = base + 10_000,
                    endTime = base + 30_000,
                    localDate = "2026-12-18",
                    hourStartEpoch = base,
                    onBatteryDurationMs = 20_000,
                    chargingDurationMs = 0L,
                    attributedMah = null,
                    attributedEnergyJ = null,
                    sampleCount = 1,
                    isAggregated = true
                )
            )
            // Incoming unaggregated session overlapping [10_000, 30_000] must insert [0, 10_000] and [30_000, 40_000] with isAggregated = false
            val insertedFg = db.usageDao().insertForegroundSessionGapOnly(
                RawForegroundSessionEntity(
                    packageName = "com.app.a",
                    startTime = base,
                    endTime = base + 40_000,
                    localDate = "2026-12-18",
                    hourStartEpoch = base,
                    onBatteryDurationMs = 0L,
                    chargingDurationMs = 0L,
                    attributedMah = null,
                    attributedEnergyJ = null,
                    sampleCount = 0,
                    isAggregated = false
                )
            )
            assertEquals(2, insertedFg.size)
            val allFg = db.usageDao().getForegroundSessionsOverlappingWindow(base, base + 50_000)
            assertEquals(3, allFg.size)
            assertEquals(1, allFg.count { it.isAggregated })
            assertEquals(2, allFg.count { !it.isAggregated })

            // Same check for screen sessions
            db.usageDao().insertRawScreenSession(
                RawScreenSessionEntity(
                    type = "SCREEN_ON",
                    startTime = base + 10_000,
                    endTime = base + 20_000,
                    localDate = "2026-12-18",
                    startChargeUah = null,
                    endChargeUah = null,
                    startLevelPct = null,
                    endLevelPct = null,
                    deviceDischargeMah = null,
                    deviceEnergyJ = null,
                    isAggregated = true
                )
            )
            val insertedSc = db.usageDao().insertScreenSessionGapOnly(
                RawScreenSessionEntity(
                    type = "SCREEN_ON",
                    startTime = base + 5_000,
                    endTime = base + 25_000,
                    localDate = "2026-12-18",
                    startChargeUah = null,
                    endChargeUah = null,
                    startLevelPct = null,
                    endLevelPct = null,
                    deviceDischargeMah = null,
                    deviceEnergyJ = null,
                    isAggregated = false
                )
            )
            assertEquals(2, insertedSc.size)
            val allSc = db.usageDao().getScreenSessionsOverlappingWindowByType("SCREEN_ON", base, base + 50_000)
            assertEquals(3, allSc.size)
            assertEquals(1, allSc.count { it.isAggregated })
            assertEquals(2, allSc.count { !it.isAggregated })
        } finally {
            db.close()
        }
    }

    @Test
    fun upsertAppIdentity_preservesFirstSeenAt_andKeepsLabelWhenUninstalled() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = Room.inMemoryDatabaseBuilder(ctx, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            db.usageDao().upsertAppIdentity(
                AppIdentityEntity(
                    packageName = "com.example.gone",
                    uid = 10123,
                    appName = "My Original App",
                    isSystemApp = false,
                    firstSeenAt = 1_000L,
                    lastSeenAt = 2_000L
                )
            )
            // Uninstalled update (uid = -1) must keep original appName, uid, and firstSeenAt
            db.usageDao().upsertAppIdentity(
                AppIdentityEntity(
                    packageName = "com.example.gone",
                    uid = -1,
                    appName = "com.example.gone",
                    isSystemApp = false,
                    firstSeenAt = 9_999L,
                    lastSeenAt = 5_000L
                )
            )
            val row = db.usageDao().getAppIdentity("com.example.gone")!!
            assertEquals("My Original App", row.appName)
            assertEquals(10123, row.uid)
            assertEquals(1_000L, row.firstSeenAt)
            assertEquals(5_000L, row.lastSeenAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun deleteAllRecoveredDataOnly_leavesMeasuredTablesUntouched() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = Room.inMemoryDatabaseBuilder(ctx, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val base = 1_700_000_000_000L
            db.usageDao().insertRawForegroundSession(
                RawForegroundSessionEntity(
                    packageName = "com.measured.app",
                    startTime = base,
                    endTime = base + 5_000,
                    localDate = "2026-12-18",
                    hourStartEpoch = base,
                    onBatteryDurationMs = 5_000,
                    chargingDurationMs = 0L,
                    attributedMah = null,
                    attributedEnergyJ = null,
                    sampleCount = 1,
                    isAggregated = true
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyApps(
                listOf(
                    RecoveredHourlyAppScreenEntity(
                        packageName = "com.rec.app",
                        hourStartEpoch = base,
                        localDate = "2026-12-18",
                        year = 2026,
                        month = 12,
                        dayOfMonth = 18,
                        hourOfDay = 10,
                        totalForegroundMs = 10_000L,
                        sessionCount = 1,
                        measurementQuality = MeasurementQuality.RECOVERED,
                        updatedAtMs = base
                    )
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = base,
                    localDate = "2026-12-18",
                    year = 2026,
                    month = 12,
                    dayOfMonth = 18,
                    hourOfDay = 10,
                    screenOnMs = 10_000L,
                    screenOffMs = 0L,
                    quality = MeasurementQuality.RECOVERED,
                    updatedAtMs = base
                )
            )
            db.recoveredScreenDao().upsertRecoveredDaily(
                RecoveredDailyScreenEntity(
                    localDate = "2026-12-18",
                    year = 2026,
                    month = 12,
                    dayOfMonth = 18,
                    screenOnMs = 10_000L,
                    screenOffMs = 0L,
                    combinedAppForegroundMs = 10_000L,
                    appsUsedCount = 1,
                    totalSessions = 1,
                    hasConflictWithConfirmedZero = false,
                    updatedAtMs = base
                )
            )

            val deleted = db.recoveredScreenDao().deleteAllRecoveredDataOnly()
            assertEquals(3, deleted)
            assertTrue(db.recoveredScreenDao().getAllRecoveredHourlyAppsSync().isEmpty())
            assertTrue(db.recoveredScreenDao().getAllRecoveredHourlyDeviceSync().isEmpty())
            assertTrue(db.recoveredScreenDao().getAllRecoveredDailySync().isEmpty())
            assertFalse(db.usageDao().getForegroundSessionsOverlappingWindow(base, base + 10_000).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun migration4To5_createsRecoveredAndCoverageTablesCleanly() {
        val dbName = "supreme_mig_4_5_test_${System.nanoTime()}.db"
        createdDbs.add(dbName)
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS dummy_v4 (id INTEGER PRIMARY KEY)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sdb = helper.writableDatabase
        SupremeOnDatabase.MIGRATION_4_5.migrate(sdb)
        val tables = mutableSetOf<String>()
        sdb.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
            while (c.moveToNext()) tables.add(c.getString(0))
        }
        assertTrue(tables.contains("measured_coverage_hours"))
        assertTrue(tables.contains("recovered_hourly_app_screen"))
        assertTrue(tables.contains("recovered_hourly_device_screen"))
        assertTrue(tables.contains("recovered_daily_screen"))
        sdb.close()
        helper.close()
    }

    @Test
    fun migration5To6_addsOsScreenOnMsAndDurationOnly_andBackfillsLegacyCoverage() {
        val dbName = "supreme_mig_5_6_test_${System.nanoTime()}.db"
        createdDbs.add(dbName)
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS dummy_v5 (id INTEGER PRIMARY KEY)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sdb = helper.writableDatabase
        SupremeOnDatabase.MIGRATION_4_5.migrate(sdb)
        // Create minimal v5 hourly_device_aggregates table for the backfill SELECT in MIGRATION_5_6
        sdb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `hourly_device_aggregates` (
                `hourStartEpoch` INTEGER NOT NULL PRIMARY KEY,
                `localDate` TEXT NOT NULL,
                `screenOnMs` INTEGER NOT NULL,
                `appForegroundMs` INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        sdb.execSQL(
            """
            INSERT INTO `hourly_device_aggregates` (`hourStartEpoch`, `localDate`, `screenOnMs`, `appForegroundMs`)
            VALUES (1700000000000, '2026-12-18', 1800000, 1200000)
            """.trimIndent()
        )
        sdb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `hourly_app_aggregates` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `hourStartEpoch` INTEGER NOT NULL,
                `totalForegroundMs` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        sdb.execSQL(
            """
            INSERT INTO `hourly_app_aggregates` (`hourStartEpoch`, `totalForegroundMs`)
            VALUES (1700000000000, 1200000)
            """.trimIndent()
        )
        SupremeOnDatabase.MIGRATION_5_6.migrate(sdb)

        sdb.query("SELECT durationOnly, measuredScreenOnMs FROM measured_coverage_hours WHERE hourStartEpoch = 1700000000000").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1, c.getInt(0))
            assertEquals(1_800_000L, c.getLong(1))
        }
        val recCols = mutableSetOf<String>()
        sdb.query("PRAGMA table_info(recovered_hourly_device_screen)").use { c ->
            while (c.moveToNext()) recCols.add(c.getString(1))
        }
        assertTrue(recCols.contains("osScreenOnMs"))
        sdb.close()
        helper.close()
    }
}

