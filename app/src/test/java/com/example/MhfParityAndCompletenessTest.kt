package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.EstimationStatuses
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.EstimationCoordinator
import com.example.domain.EstimationEngine
import com.example.domain.EstimationRepository
import com.example.domain.OsNetworkHourBytes
import com.example.domain.OsNetworkHourSnapshot
import com.example.domain.RecoveryComputationInput
import com.example.domain.ScreenTimeRecoveryCalculator
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan
import com.example.monitoring.LiveTelemetryBus
import com.example.monitoring.RawUsageEventRecord
import com.example.monitoring.TodayWholeDeviceCounters
import com.example.monitoring.UsageEventTimelineParser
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
class MhfParityAndCompletenessTest {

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

    private fun tableColumns(db: SupremeOnDatabase, tableName: String): List<String> {
        val cols = mutableListOf<String>()
        db.openHelper.readableDatabase.query("PRAGMA table_info(`$tableName`)").use { c ->
            val nameIdx = c.getColumnIndexOrThrow("name")
            while (c.moveToNext()) {
                cols.add(c.getString(nameIdx))
            }
        }
        return cols
    }

    @Test
    fun mhSchemaParity_exactColumnCountsAndMigration8To9PreservesRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        try {
            val allTables = mutableSetOf<String>()
            db.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE type='table'").use { c ->
                while (c.moveToNext()) allTables.add(c.getString(0))
            }
            assertFalse("Separate recovered_hourly_app_screen table must not exist in v11", allTables.contains("recovered_hourly_app_screen"))
            assertFalse("Separate recovered_hourly_device_screen table must not exist in v11", allTables.contains("recovered_hourly_device_screen"))

            val mAppCols = tableColumns(db, "hourly_app_aggregates")
            assertTrue(mAppCols.contains("totalForegroundMs"))
            assertTrue(mAppCols.contains("recoveredForegroundMs"))
            assertTrue(mAppCols.contains("recoveredAttributedMah"))
            assertTrue(mAppCols.contains("recoveredWifiRxBytes"))
            assertTrue(mAppCols.contains("recoveredMobileRxBytes"))
            assertTrue(mAppCols.contains("recoveredQuality"))

            val mDevCols = tableColumns(db, "hourly_device_aggregates")
            assertTrue(mDevCols.contains("screenOnMs"))
            assertTrue(mDevCols.contains("recoveredScreenOnMs"))
            assertTrue(mDevCols.contains("recoveredScreenOffMs"))
            assertTrue(mDevCols.contains("recoveredWholeDeviceDischargeMah"))
            assertTrue(mDevCols.contains("recoveredWifiRxBytes"))
            assertTrue(mDevCols.contains("recoveredMobileRxBytes"))
            assertTrue(mDevCols.contains("recoveredQuality"))
        } finally {
            db.close()
        }

        // Verify MIGRATION_8_9 on an actual SQLite v8 layout
        val tmpFile = File.createTempFile("supreme_mig89_", ".db", context.cacheDir)
        try {
            val openHelper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(tmpFile.absolutePath)
                    .callback(object : SupportSQLiteOpenHelper.Callback(8) {
                        override fun onCreate(db: SupportSQLiteDatabase) {}
                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                    })
                    .build()
            )
            val supportDb = openHelper.writableDatabase
            supportDb.execSQL(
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
                    measurementQuality TEXT NOT NULL
                )
                """.trimIndent()
            )
            supportDb.execSQL(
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
                    quality TEXT NOT NULL
                )
                """.trimIndent()
            )
            supportDb.execSQL(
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
                    sessionCount INTEGER NOT NULL,
                    source TEXT NOT NULL,
                    updatedAtMs INTEGER NOT NULL
                )
                """.trimIndent()
            )
            supportDb.execSQL(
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
                    source TEXT NOT NULL,
                    updatedAtMs INTEGER NOT NULL,
                    osScreenOnMs INTEGER NOT NULL
                )
                """.trimIndent()
            )
            val h = localHourEpoch(2026, 12, 18, 10)
            supportDb.execSQL(
                "INSERT INTO recovered_hourly_app_screen (packageName, hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, totalForegroundMs, sessionCount, source, updatedAtMs) VALUES ('com.legacy.app', $h, '2026-12-18', 2026, 12, 18, 10, 900000, 1, 'RECOVERED', $h)"
            )
            supportDb.execSQL(
                "INSERT INTO recovered_hourly_device_screen (hourStartEpoch, localDate, year, month, dayOfMonth, hourOfDay, screenOnMs, screenOffMs, source, updatedAtMs, osScreenOnMs) VALUES ($h, '2026-12-18', 2026, 12, 18, 10, 900000, 0, 'RECOVERED', $h, 900000)"
            )

            SupremeOnDatabase.MIGRATION_8_9.migrate(supportDb)

            supportDb.query("PRAGMA table_info(`recovered_hourly_app_screen`)").use { c ->
                assertEquals(24, c.count)
            }
            supportDb.query("PRAGMA table_info(`recovered_hourly_device_screen`)").use { c ->
                assertEquals(25, c.count)
            }
            supportDb.query("SELECT packageName, totalForegroundMs, measurementQuality, isSealed FROM recovered_hourly_app_screen").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("com.legacy.app", c.getString(0))
                assertEquals(900_000L, c.getLong(1))
                assertEquals(MeasurementQuality.RECOVERED, c.getString(2))
                assertEquals(0, c.getInt(3))
            }
            supportDb.close()
        } finally {
            tmpFile.delete()
        }
    }

    @Test
    fun intervalUnionMerge_addsNonOverlappingSpansIdempotentlyAndShrinksWhenMeasuredArrives() {
        val h = localHourEpoch(2026, 12, 18, 14)
        val date = TimeAndFormatUtils.formatLocalDate(h)
        val min = 60_000L

        // First scan: 25 min [0..25m]
        val timeline1 = UsageEventTimelineParser.parse(
            events = listOf(
                RawUsageEventRecord(h, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                RawUsageEventRecord(h, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.union.app", "U"),
                RawUsageEventRecord(h + 25 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.union.app", "U"),
                RawUsageEventRecord(h + 25 * min, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android")
            ),
            windowStartMs = h,
            windowEndMs = h + 60 * min,
            sdkInt = 36
        )
        val comp1 = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline1,
                measuredAppHours = emptyMap(),
                measuredDeviceScreenOnHours = emptyMap(),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = emptyMap(),
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = h,
                windowEndMs = h + 60 * min,
                nowMs = h + 60 * min
            )
        )
        val merge1 = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = comp1,
            existingApps = emptyList(),
            existingDevices = emptyList(),
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h + 60 * min
        )
        assertEquals(25 * min, merge1.appRowsToUpsert.single().totalForegroundMs)
        assertEquals(1, merge1.appRowsToUpsert.single().sessionCount)

        // Second scan: non-overlapping 5 min [40..45m] -> union MUST yield 30 min & 2 sessions
        val timeline2 = UsageEventTimelineParser.parse(
            events = listOf(
                RawUsageEventRecord(h + 40 * min, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                RawUsageEventRecord(h + 40 * min, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.union.app", "U"),
                RawUsageEventRecord(h + 45 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.union.app", "U"),
                RawUsageEventRecord(h + 45 * min, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android")
            ),
            windowStartMs = h,
            windowEndMs = h + 60 * min,
            sdkInt = 36
        )
        val comp2 = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline2,
                measuredAppHours = emptyMap(),
                measuredDeviceScreenOnHours = emptyMap(),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = emptyMap(),
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = h,
                windowEndMs = h + 60 * min,
                nowMs = h + 60 * min
            )
        )
        val existingAppSpans = merge1.appCoverageToUpsert.associate {
            (it.packageName to it.hourStartEpoch) to TimeIntervalUtils.decodeRelativeOffsets(it.hourStartEpoch, it.recoveredIntervalsCompact)
        }
        val existingOnSpans = merge1.deviceCoverageToUpsert.associate {
            it.hourStartEpoch to TimeIntervalUtils.decodeRelativeOffsets(it.hourStartEpoch, it.recoveredScreenIntervalsCompact)
        }
        val merge2 = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = comp2,
            existingApps = merge1.appRowsToUpsert,
            existingDevices = merge1.deviceRowsToUpsert,
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h + 60 * min,
            existingAppSpans = existingAppSpans,
            existingScreenOnSpans = existingOnSpans
        )
        assertEquals(30 * min, merge2.appRowsToUpsert.single().totalForegroundMs)
        assertEquals(2, merge2.appRowsToUpsert.single().sessionCount)
        assertEquals(30 * min, merge2.deviceRowsToUpsert.single().screenOnMs)

        // Third scan: re-scanning exact same [40..45m] MUST be idempotent (still 30 min, 2 sessions)
        val exAppSpans2 = merge2.appCoverageToUpsert.associate {
            (it.packageName to it.hourStartEpoch) to TimeIntervalUtils.decodeRelativeOffsets(it.hourStartEpoch, it.recoveredIntervalsCompact)
        }
        val exOnSpans2 = merge2.deviceCoverageToUpsert.associate {
            it.hourStartEpoch to TimeIntervalUtils.decodeRelativeOffsets(it.hourStartEpoch, it.recoveredScreenIntervalsCompact)
        }
        val merge3 = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = comp2,
            existingApps = merge2.appRowsToUpsert,
            existingDevices = merge2.deviceRowsToUpsert,
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h + 60 * min,
            existingAppSpans = exAppSpans2,
            existingScreenOnSpans = exOnSpans2
        )
        assertTrue("Re-scanning exact same interval must emit no redundant upsert", merge3.appRowsToUpsert.isEmpty())
        assertTrue("Re-scanning exact same interval must emit no redundant device upsert", merge3.deviceRowsToUpsert.isEmpty())
        assertEquals(30 * min, merge3.totalStoredAppMs)

        // Now measured arrives covering [10..25m] (15 min) -> recovered MUST immediately shrink to 15 min
        val measuredSpan = listOf(TimeSpan(h + 10 * min, h + 25 * min))
        val merge4 = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = ScreenTimeRecoveryCalculator.compute(
                RecoveryComputationInput(
                    timeline = UsageEventTimelineParser.parse(emptyList(), h, h + 60 * min, sdkInt = 36),
                    measuredAppHours = mapOf(h to 15 * min),
                    measuredDeviceScreenOnHours = mapOf(h to 15 * min),
                    measuredDeviceScreenOffHours = emptyMap(),
                    coverageLedger = emptyMap(),
                    retainedRawAppSpansByHour = emptyMap(),
                    retainedRawScreenOnSpansByHour = emptyMap(),
                    windowStartMs = h,
                    windowEndMs = h + 60 * min,
                    nowMs = h + 60 * min
                )
            ),
            existingApps = merge2.appRowsToUpsert,
            existingDevices = merge2.deviceRowsToUpsert,
            measuredAppHours = mapOf(h to 15 * min),
            measuredDeviceScreenOnHours = mapOf(h to 15 * min),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h + 60 * min,
            existingAppSpans = exAppSpans2,
            existingScreenOnSpans = exOnSpans2,
            measuredAppSpansByHour = mapOf(h to measuredSpan),
            measuredScreenOnSpansByHour = mapOf(h to measuredSpan)
        )
        assertEquals(15 * min, merge4.appRowsToUpsert.single().totalForegroundMs)
        assertEquals(15 * min, merge4.deviceRowsToUpsert.single().screenOnMs)
        assertEquals(date, merge4.appRowsToUpsert.single().localDate)
    }

    @Test
    fun deleteReset_zeroesLiveTelemetryBusCounters() {
        val bus = LiveTelemetryBus()
        val today = "2026-12-21"
        bus.updateTodayCounters(
            TodayWholeDeviceCounters(
                localDate = today,
                screenOnMs = 10 * 3_600_000L
            )
        )
        bus.resetLiveCountersForDelete(
            todayDate = today,
            resetScreenTime = true,
            resetAppUsage = true,
            resetBattery = true
        )
        assertEquals(0L, bus.todayScreenOnMs.value)
        assertEquals(0L, bus.todayCounters.value.screenOnMs)
        assertEquals(0L, bus.foreground.value.currentAppTodayFgMs)
        assertEquals(0L, bus.foreground.value.activeSessionElapsedMs)
    }

    @Test
    fun sanitizeCorruptedHourlyAggregates_preservesValidMeasuredAppsWhenScreenOnIsPartial() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        val settings = SettingsStore(context)
        val engine = AggregationAndCleanupEngine(db, settings)
        try {
            val h = localHourEpoch(2026, 12, 18, 12)
            val date = TimeAndFormatUtils.formatLocalDate(h)
            // Device missed screen-on event (only recorded 5m), while app validly measured 30m
            db.usageDao().upsertHourlyDeviceAggregate(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 12,
                    screenOnMs = 5 * 60_000L, screenOffMs = 0L,
                    wholeDeviceDischargeMah = 200.0, screenOnDischargeMah = 200.0, screenOffDischargeMah = null,
                    appAttributedMah = 200.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                    totalEnergyJ = 2772.0, screenOffEnergyJ = null,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED
                )
            )
            db.usageDao().upsertHourlyAppAggregate(
                HourlyAppAggregateEntity(
                    packageName = "com.valid.app", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 12,
                    totalForegroundMs = 30 * 60_000L, onBatteryForegroundMs = 30 * 60_000L, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 200.0, attributedEnergyJ = 2772.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            )

            engine.sanitizeCorruptedHourlyAggregates()

            val appAfter = db.usageDao().getHourlyAppAggregate("com.valid.app", h)
            assertNotNull(appAfter)
            assertEquals("Valid 30m measured app must NOT be clipped down to partial 5m screenOnMs", 30 * 60_000L, appAfter!!.totalForegroundMs)
        } finally {
            db.close()
        }
    }

    @Test
    fun networkRecovery_worksWithoutBatteryBaselinePerFieldAndRecoversBackgroundOnlyAppsIntoH() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        val settings = SettingsStore(context)
        try {
            val nowMs = localHourEpoch(2026, 12, 20, 15)
            val h = localHourEpoch(2026, 12, 20, 12)
            val date = TimeAndFormatUtils.formatLocalDate(h)

            // Measured device row has ONLY wifiRxBytes (wifiTx/mobileRx/mobileTx are missing!)
            db.usageDao().upsertHourlyDeviceAggregate(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 20, hourOfDay = 12,
                    screenOnMs = 10 * 60_000L, screenOffMs = 0L,
                    wholeDeviceDischargeMah = null, screenOnDischargeMah = null, screenOffDischargeMah = null,
                    appAttributedMah = null, unallocatedMah = null, reconciliationAdjustmentMah = null,
                    totalEnergyJ = null, screenOffEnergyJ = null,
                    wifiRxBytes = 1_000L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED
                )
            )

            val coordinator = EstimationCoordinator(
                db = db,
                settingsStore = settings,
                estimationRepository = EstimationRepository(db),
                debounceMs = 0L,
                osNetworkHistoryProvider = { _, _, hours ->
                    if (h in hours) {
                        mapOf(
                            h to OsNetworkHourSnapshot(
                                deviceWifiRxBytes = 9_999L,
                                deviceWifiTxBytes = 2_500L,
                                deviceMobileRxBytes = 5_000L,
                                deviceMobileTxBytes = 1_200L,
                                byPackage = mapOf(
                                    "com.bg.sync" to OsNetworkHourBytes(
                                        wifiRxBytes = 4_000L,
                                        wifiTxBytes = 500L,
                                        mobileRxBytes = 3_000L,
                                        mobileTxBytes = 300L
                                    )
                                ),
                                hasAuthoritativeDeviceWifiTotals = true,
                                hasAuthoritativeDeviceMobileTotals = true,
                                hasCompleteWifiUidAttribution = true,
                                hasCompleteMobileUidAttribution = true
                            )
                        )
                    } else emptyMap()
                }
            )

            val outcome = coordinator.runRecalculation(reason = "test_net_no_baseline", forceFull = true, nowMs = nowMs)
            assertEquals(EstimationStatuses.INSUFFICIENT_BASELINE, outcome.status)
            assertTrue("Should write recovered network rows even with insufficient battery baseline", outcome.rowsWritten > 0)

            val hDev = db.recoveredScreenDao().getRecoveredHourlyDeviceForDateSync(date).firstOrNull { it.hourStartEpoch == h }
            assertNotNull(hDev)
            assertNull("Measured wifiRx must not be duplicated in H", hDev!!.wifiRxBytes)
            assertEquals(2_500L, hDev.wifiTxBytes)
            assertEquals(5_000L, hDev.mobileRxBytes)
            assertEquals(1_200L, hDev.mobileTxBytes)
            assertNull("Battery mAh must remain null without baseline", hDev.wholeDeviceDischargeMah)

            val bgApp = db.recoveredScreenDao().getRecoveredHourlyAppsForDateSync(date).firstOrNull { it.packageName == "com.bg.sync" }
            assertNotNull("Background-only app network usage must be recovered into H", bgApp)
            assertEquals(0L, bgApp!!.totalForegroundMs)
            assertNull(bgApp.wifiRxBytes) // already measured at device level
            assertEquals(500L, bgApp.wifiTxBytes)
            assertEquals(3_000L, bgApp.mobileRxBytes)
            assertEquals(300L, bgApp.mobileTxBytes)
        } finally {
            db.close()
        }
    }

    @Test
    fun synchronizedSealing_locksBothMAndHTogether() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        val settings = SettingsStore(context)
        val engine = AggregationAndCleanupEngine(db, settings)
        try {
            val initialSealed = settings.getCurrent().sealedUntilEpochMs
            val nowMs = maxOf(localHourEpoch(2026, 12, 20, 12), initialSealed + 20L * 86_400_000L)
            val oldHour = TimeAndFormatUtils.startOfLocalHour(nowMs - 15L * 86_400_000L)
            val oldDate = TimeAndFormatUtils.formatLocalDate(oldHour)
            val recentHour = TimeAndFormatUtils.startOfLocalHour(nowMs - 1L * 86_400_000L)
            val recentDate = TimeAndFormatUtils.formatLocalDate(recentHour)

            val oldCal = Calendar.getInstance().apply { timeInMillis = oldHour }
            val oldY = oldCal.get(Calendar.YEAR)
            val oldM = oldCal.get(Calendar.MONTH) + 1
            val oldD = oldCal.get(Calendar.DAY_OF_MONTH)
            val oldH = oldCal.get(Calendar.HOUR_OF_DAY)
            val recCal = Calendar.getInstance().apply { timeInMillis = recentHour }
            val recY = recCal.get(Calendar.YEAR)
            val recM = recCal.get(Calendar.MONTH) + 1
            val recD = recCal.get(Calendar.DAY_OF_MONTH)
            val recH = recCal.get(Calendar.HOUR_OF_DAY)

            db.usageDao().upsertHourlyAppAggregate(
                HourlyAppAggregateEntity(
                    packageName = "com.m.old", hourStartEpoch = oldHour, localDate = oldDate,
                    year = oldY, month = oldM, dayOfMonth = oldD, hourOfDay = oldH,
                    totalForegroundMs = 600_000L, onBatteryForegroundMs = 600_000L, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 50.0, attributedEnergyJ = 693.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            )
            db.usageDao().upsertHourlyDeviceAggregate(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = oldHour, localDate = oldDate, year = oldY, month = oldM, dayOfMonth = oldD, hourOfDay = oldH,
                    screenOnMs = 600_000L, screenOffMs = 0L, wholeDeviceDischargeMah = 50.0,
                    screenOnDischargeMah = 50.0, screenOffDischargeMah = null, appAttributedMah = 50.0,
                    unallocatedMah = 0.0, reconciliationAdjustmentMah = null, totalEnergyJ = 693.0, screenOffEnergyJ = null,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.h.old", hourStartEpoch = oldHour, localDate = oldDate,
                    year = oldY, month = oldM, dayOfMonth = oldD, hourOfDay = oldH,
                    totalForegroundMs = 300_000L, sessionCount = 1,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = oldHour
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = oldHour, localDate = oldDate, year = oldY, month = oldM, dayOfMonth = oldD, hourOfDay = oldH,
                    screenOnMs = 300_000L, screenOffMs = 0L,
                    quality = MeasurementQuality.RECOVERED, updatedAtMs = oldHour
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.h.recent", hourStartEpoch = recentHour, localDate = recentDate,
                    year = recY, month = recM, dayOfMonth = recD, hourOfDay = recH,
                    totalForegroundMs = 300_000L, sessionCount = 1,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = recentHour
                )
            )

            val advanced = engine.tryAdvanceSealWatermark(nowMs = nowMs)
            assertTrue(advanced)

            assertTrue(db.usageDao().getHourlyAppAggregate("com.m.old", oldHour)!!.isSealed)
            assertTrue(db.usageDao().getHourlyDeviceAggregate(oldHour)!!.isSealed)
            assertTrue(db.recoveredScreenDao().getRecoveredHourlyAppsForDateSync(oldDate).single().isSealed)
            assertTrue(db.recoveredScreenDao().getRecoveredHourlyDeviceForDateSync(oldDate).single().isSealed)
            assertFalse(db.recoveredScreenDao().getRecoveredHourlyAppsForDateSync(recentDate).single().isSealed)
        } finally {
            settings.resetForTesting()
            db.close()
        }
    }
}
