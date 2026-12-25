package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredAppCoverageHourEntity
import com.example.data.db.RecoveredCoverageHourEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.BackupDataset
import com.example.domain.IntelligentBackupMergeEngine
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.TimeAndFormatUtils
import com.example.domain.UsageSummaryMerger
import com.example.domain.WeeklyAnalyticsEngine
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RestoreWipeAndReconstructTest {

    private fun localHourEpoch(year: Int, month: Int, day: Int, hour: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.set(year, month - 1, day, hour, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun createInMemoryDb(context: Context): SupremeOnDatabase =
        Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    @Test
    fun deleteAllUnsealedRecoveredAndEstimatedData_preservesSealedAndMeasured() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        try {
            val hSealed = localHourEpoch(2026, 12, 10, 10)
            val dSealed = TimeAndFormatUtils.formatLocalDate(hSealed)
            val cutoff = localHourEpoch(2026, 12, 12, 0)
            val cutoffDate = TimeAndFormatUtils.formatLocalDate(cutoff)
            val hOpen = localHourEpoch(2026, 12, 16, 10)
            val dOpen = TimeAndFormatUtils.formatLocalDate(hOpen)
            val min = 60_000L

            // Seed sealed dual row (M + H)
            db.usageDao().upsertMeasuredHourlyDevicePreservingRecovered(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = hSealed, localDate = dSealed, year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 10,
                    screenOnMs = 30 * min, screenOffMs = 10 * min,
                    wholeDeviceDischargeMah = 60.0, screenOnDischargeMah = 50.0, screenOffDischargeMah = 10.0,
                    appAttributedMah = 50.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                    totalEnergyJ = 800.0, screenOffEnergyJ = 100.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED, osScreenOnMs = 45 * min
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = hSealed, localDate = dSealed, year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 10,
                    screenOnMs = 15 * min, screenOffMs = 0L, osScreenOnMs = 45 * min,
                    quality = MeasurementQuality.RECOVERED, updatedAtMs = hSealed
                )
            )
            db.usageDao().sealMeasuredHourlyDevicesBefore(cutoff, cutoff)

            // Seed unsealed dual row (M + stale H)
            db.usageDao().upsertMeasuredHourlyDevicePreservingRecovered(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = hOpen, localDate = dOpen, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
                    screenOnMs = 40 * min, screenOffMs = 0L,
                    wholeDeviceDischargeMah = 80.0, screenOnDischargeMah = 80.0, screenOffDischargeMah = null,
                    appAttributedMah = 80.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                    totalEnergyJ = 1000.0, screenOffEnergyJ = null,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED, osScreenOnMs = 50 * min
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = hOpen, localDate = dOpen, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
                    screenOnMs = 20 * min, screenOffMs = 0L, osScreenOnMs = 50 * min,
                    quality = MeasurementQuality.RECOVERED, updatedAtMs = hOpen
                )
            )
            // Seed unsealed RECOVERY_ONLY app row, coverage ledgers, daily row, and estimated rows
            db.recoveredScreenDao().upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.stale.app", hourStartEpoch = hOpen, localDate = dOpen,
                    year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
                    totalForegroundMs = 20 * min, sessionCount = 2,
                    measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = hOpen
                )
            )
            db.recoveredScreenDao().upsertRecoveredCoverageHour(
                RecoveredCoverageHourEntity(hourStartEpoch = hOpen, localDate = dOpen, recoveredScreenIntervalsCompact = "0-1200000")
            )
            db.recoveredScreenDao().upsertRecoveredAppCoverage(
                listOf(RecoveredAppCoverageHourEntity(packageName = "com.stale.app", hourStartEpoch = hOpen, localDate = dOpen, recoveredIntervalsCompact = "0-1200000"))
            )
            db.recoveredScreenDao().upsertRecoveredDailyList(
                listOf(
                    RecoveredDailyScreenEntity(localDate = dSealed, year = 2026, month = 12, dayOfMonth = 10, screenOnMs = 15 * min, screenOffMs = 0L, combinedAppForegroundMs = 15 * min, appsUsedCount = 1, totalSessions = 1, hasConflictWithConfirmedZero = false, updatedAtMs = hSealed),
                    RecoveredDailyScreenEntity(localDate = dOpen, year = 2026, month = 12, dayOfMonth = 16, screenOnMs = 20 * min, screenOffMs = 0L, combinedAppForegroundMs = 20 * min, appsUsedCount = 1, totalSessions = 2, hasConflictWithConfirmedZero = false, updatedAtMs = hOpen)
                )
            )
            db.estimationDao().upsertEstimatedHourlyDevices(
                listOf(
                    EstimatedHourlyDeviceEntity(hourStartEpoch = hSealed, localDate = dSealed, year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 10, screenOnMs = 15 * min, screenOffMs = 0L, wholeDeviceDischargeMah = null, screenOnDischargeMah = null, screenOffDischargeMah = null, appAttributedMah = null, unallocatedMah = null, reconciliationAdjustmentMah = null, totalEnergyJ = null, screenOffEnergyJ = null, wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null),
                    EstimatedHourlyDeviceEntity(hourStartEpoch = hOpen, localDate = dOpen, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10, screenOnMs = 20 * min, screenOffMs = 0L, wholeDeviceDischargeMah = null, screenOnDischargeMah = null, screenOffDischargeMah = null, appAttributedMah = null, unallocatedMah = null, reconciliationAdjustmentMah = null, totalEnergyJ = null, screenOffEnergyJ = null, wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null)
                )
            )

            // Execute wipe for restore reconstruction
            db.recoveredScreenDao().deleteAllUnsealedRecoveredData(cutoff, cutoffDate)
            db.estimationDao().deleteUnsealedEstimatedData(cutoff, cutoffDate)

            // Sealed M + H MUST stay completely intact
            val sealedDev = db.recoveredScreenDao().getRecoveredHourlyDeviceForDateSync(dSealed).single()
            assertEquals(15 * min, sealedDev.screenOnMs)
            assertNotNull(db.recoveredScreenDao().getRecoveredDailyForDateSync(dSealed))
            assertEquals(1, db.estimationDao().getEstimatedHourlyDevicesForDateSync(dSealed).size)

            // Unsealed M MUST stay intact while ALL unsealed H and unsealed estimates are wiped
            val openMeasured = db.usageDao().getHourlyDeviceAggregate(hOpen)
            assertNotNull(openMeasured)
            assertEquals(40 * min, openMeasured!!.screenOnMs)
            assertEquals(0L, openMeasured.recoveredScreenOnMs)
            assertTrue(db.recoveredScreenDao().getRecoveredHourlyAppsForDateSync(dOpen).isEmpty())
            assertTrue(db.recoveredScreenDao().getRecoveredHourlyDeviceForDateSync(dOpen).isEmpty())
            assertNull(db.recoveredScreenDao().getRecoveredDailyForDateSync(dOpen))
            assertTrue(db.recoveredScreenDao().getRecoveredCoverageHoursInEpochRange(hOpen, hOpen).isEmpty())
            assertTrue(db.recoveredScreenDao().getRecoveredAppCoverageInEpochRange(hOpen, hOpen).isEmpty())
            assertTrue(db.estimationDao().getEstimatedHourlyDevicesForDateSync(dOpen).isEmpty())
        } finally {
            db.close()
        }
    }

    @Test
    fun planMerge_excludeUnsealedRecovered_preservesMeasuredAndSealedHOnly() {
        val hSealed = localHourEpoch(2026, 12, 10, 10)
        val dSealed = TimeAndFormatUtils.formatLocalDate(hSealed)
        val cutoff = localHourEpoch(2026, 12, 12, 0)
        val hOpen = localHourEpoch(2026, 12, 16, 10)
        val dOpen = TimeAndFormatUtils.formatLocalDate(hOpen)
        val min = 60_000L

        val incoming = BackupDataset(
            hourlyAppAggregates = listOf(
                HourlyAppAggregateEntity(
                    packageName = "com.meas.app", hourStartEpoch = hOpen, localDate = dOpen,
                    year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
                    totalForegroundMs = 40 * min, onBatteryForegroundMs = 40 * min, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 80.0, attributedEnergyJ = 1000.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            ),
            recoveredHourlyAppScreen = listOf(
                RecoveredHourlyAppScreenEntity(packageName = "com.sealed.rec", hourStartEpoch = hSealed, localDate = dSealed, year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 10, totalForegroundMs = 20 * min, sessionCount = 1, isSealed = true),
                RecoveredHourlyAppScreenEntity(packageName = "com.open.stale", hourStartEpoch = hOpen, localDate = dOpen, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10, totalForegroundMs = 30 * min, sessionCount = 2, isSealed = false)
            ),
            recoveredHourlyDeviceScreen = listOf(
                RecoveredHourlyDeviceScreenEntity(hourStartEpoch = hSealed, localDate = dSealed, year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 10, screenOnMs = 20 * min, screenOffMs = 0L, osScreenOnMs = 20 * min, isSealed = true),
                RecoveredHourlyDeviceScreenEntity(hourStartEpoch = hOpen, localDate = dOpen, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10, screenOnMs = 30 * min, screenOffMs = 0L, osScreenOnMs = 30 * min, isSealed = false)
            ),
            estimatedHourlyApps = listOf(
                EstimatedHourlyAppEntity(packageName = "com.open.est", hourStartEpoch = hOpen, localDate = dOpen, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10, totalForegroundMs = 25 * min, onBatteryForegroundMs = 25 * min, chargingForegroundMs = 0L, sessionCount = 1, launchCount = 1, attributedMah = 30.0, attributedEnergyJ = 400.0, wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null)
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(
            existing = BackupDataset(),
            incoming = incoming,
            sealedUntilEpochMs = cutoff,
            includeUnsealedRecovered = false
        )
        assertEquals(1, plan.hourlyAppToInsert.size)
        assertEquals(40 * min, plan.hourlyAppToInsert.single().totalForegroundMs)
        assertEquals(listOf("com.sealed.rec"), plan.recoveredHourlyAppToInsert.map { it.packageName })
        assertEquals(listOf(hSealed), plan.recoveredHourlyDeviceToInsert.map { it.hourStartEpoch })
        assertTrue(plan.estimatedHourlyAppToUpsert.isEmpty())
    }

    @Test
    fun weeklyAndDailyAggregation_enforceFEqREqMPlusH_evenWithStaleRecoveredOrEstimates() {
        val date = "2026-12-16"
        val min = 60_000L
        val mHourly = mutableListOf<HourlyDeviceAggregateEntity>()
        val rHourly = mutableListOf<RecoveredHourlyDeviceScreenEntity>()
        val eHourly = mutableListOf<EstimatedHourlyDeviceEntity>()

        // Simulate Wed Dec 16:
        // Hours 0..15 (16 full hours) + Hour 16 (44m 48s) -> R = 16h 44m 48s (60,288,000 ms)
        // Restored backup has M = 14h (hours 0..13 full), H = 2h 44m 48s
        // Stale recovered/estimated rows erroneously carry 6h 10m 33s across overlapping hours with rec.osScreenOnMs = 0!
        var totalM = 0L
        var totalR = 0L
        for (hour in 0..16) {
            val h = localHourEpoch(2026, 12, 16, hour)
            val rMs = if (hour < 16) 60 * min else 44 * min + 48_000L
            val mMs = if (hour < 14) 60 * min else 0L
            totalM += mMs
            totalR += rMs
            mHourly.add(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = hour,
                    screenOnMs = mMs, screenOffMs = (60 * min - rMs).coerceAtLeast(0L),
                    wholeDeviceDischargeMah = if (mMs > 0L) 50.0 else null,
                    screenOnDischargeMah = if (mMs > 0L) 50.0 else null, screenOffDischargeMah = null,
                    appAttributedMah = if (mMs > 0L) 50.0 else null, unallocatedMah = 0.0,
                    reconciliationAdjustmentMah = null, totalEnergyJ = null, screenOffEnergyJ = null,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED,
                    osScreenOnMs = rMs
                )
            )
            // Stale recovered row with osScreenOnMs = 0 (legacy/pre-v11 shape)
            rHourly.add(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = hour,
                    screenOnMs = if (hour < 14) 20 * min else rMs, screenOffMs = 0L, osScreenOnMs = 0L
                )
            )
            eHourly.add(
                EstimatedHourlyDeviceEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = hour,
                    screenOnMs = if (hour < 14) 25 * min else rMs, screenOffMs = 0L,
                    wholeDeviceDischargeMah = null, screenOnDischargeMah = null, screenOffDischargeMah = null,
                    appAttributedMah = null, unallocatedMah = null, reconciliationAdjustmentMah = null,
                    totalEnergyJ = null, screenOffEnergyJ = null,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
                )
            )
        }
        val expectedR = 16L * 3_600_000L + 44L * 60_000L + 48_000L
        assertEquals(expectedR, totalR)
        assertEquals(14L * 3_600_000L, totalM)

        val measuredDaily = DailyAggregateEntity(
            localDate = date, year = 2026, month = 12, dayOfMonth = 16,
            screenOnMs = totalM, screenOffMs = 0L, combinedAppForegroundMs = totalM,
            appsUsedCount = 10, totalSessions = 50,
            wholeDeviceDischargeMah = 700.0, appAttributedMah = 700.0, screenOffDischargeMah = 0.0,
            unallocatedMah = 0.0, totalEnergyJ = 9000.0, chargingSessionsCount = 1,
            wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
            usbConnectionsCount = 0
        )
        val staleEstDaily = EstimatedDailyEntity(
            localDate = date, year = 2026, month = 12, dayOfMonth = 16,
            screenOnMs = 6L * 3_600_000L + 10L * 60_000L + 33_000L, // stale +6h 10m 33s!
            screenOffMs = 0L, combinedAppForegroundMs = 0L, appsUsedCount = 10, totalSessions = 50,
            wholeDeviceDischargeMah = null, appAttributedMah = null, screenOffDischargeMah = null,
            unallocatedMah = null, totalEnergyJ = null, chargingSessionsCount = 0,
            wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
            usbConnectionsCount = 0
        )

        val mergedDaily = UsageSummaryMerger.mergeDailyEntitiesWithHourly(
            measuredDaily = listOf(measuredDaily),
            estimatedDaily = listOf(staleEstDaily),
            measuredHourlyDevices = mHourly,
            estimatedHourlyDevices = eHourly,
            recoveredHourlyDevices = rHourly,
            mode = ScreenTimeDisplayMode.FULL
        ).single()
        assertEquals("Daily FULL total must equal R (16h 44m 48s), never 20h 10m 33s", expectedR, mergedDaily.screenOnMs)

        val weeklyRecord = WeeklyAnalyticsEngine.buildAuthoritativeDayRecord(
            localDate = date,
            todayDate = "2026-12-23",
            dailyMap = mapOf(date to measuredDaily),
            trackingEvidenceDates = setOf(date),
            liveToday = null,
            tz = TimeZone.getDefault(),
            recoveredDailyMap = emptyMap(),
            displayMode = ScreenTimeDisplayMode.FULL,
            measuredHourlyByDate = mapOf(date to mHourly),
            recoveredHourlyByDate = mapOf(date to rHourly)
        )
        assertEquals("Weekly FULL total must equal R (16h 44m 48s), never 20h 10m 33s", expectedR, weeklyRecord.screenOnMs)
        assertEquals("Recovered H must equal R - M (2h 44m 48s)", expectedR - totalM, weeklyRecord.recoveredScreenOnMs)

        // Hourly device merge must also respect m.osScreenOnMs
        val h16Merged = UsageSummaryMerger.mergeHourlyDeviceEntities(
            measured = mHourly,
            estimated = eHourly,
            mode = ScreenTimeDisplayMode.FULL
        ).single { it.hourOfDay == 16 }
        assertEquals(44 * min + 48_000L, h16Merged.screenOnMs)
    }

    @Test
    fun reconcileUnsealedRecoveredForDates_alsoClearsStaleUnsealedEstimates() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        val settingsStore = SettingsStore(context)
        try {
            runBlocking { settingsStore.resetForTesting() }
            val engine = AggregationAndCleanupEngine(db, settingsStore)
            val h = localHourEpoch(2026, 12, 16, 11)
            val date = TimeAndFormatUtils.formatLocalDate(h)
            val min = 60_000L

            db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 11,
                    screenOnMs = 30 * min, screenOffMs = 0L, osScreenOnMs = 45 * min
                )
            )
            db.estimationDao().upsertEstimatedDaily(
                EstimatedDailyEntity(
                    localDate = date, year = 2026, month = 12, dayOfMonth = 16,
                    screenOnMs = 3 * 3_600_000L, screenOffMs = 0L, combinedAppForegroundMs = 0L,
                    appsUsedCount = 1, totalSessions = 1,
                    wholeDeviceDischargeMah = null, appAttributedMah = null, screenOffDischargeMah = null,
                    unallocatedMah = null, totalEnergyJ = null, chargingSessionsCount = 0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    usbConnectionsCount = 0
                )
            )
            engine.reconcileUnsealedRecoveredForDates(setOf(date))
            assertTrue(db.estimationDao().getAllEstimatedDailySync().isEmpty())
        } finally {
            runBlocking { settingsStore.resetForTesting() }
            db.close()
        }
    }
}
