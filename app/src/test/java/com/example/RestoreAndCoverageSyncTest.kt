package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.RecoveredAppCoverageHourEntity
import com.example.data.db.RecoveredCoverageHourEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RestoreAndCoverageSyncTest {

    private lateinit var context: Context
    private lateinit var db: SupremeOnDatabase
    private lateinit var settingsStore: SettingsStore
    private lateinit var engine: AggregationAndCleanupEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsStore(context)
        runBlocking { settingsStore.resetForTesting() }
        engine = AggregationAndCleanupEngine(db, settingsStore)
    }

    @After
    fun tearDown() {
        runBlocking { settingsStore.resetForTesting() }
        db.close()
    }

    private fun localHourEpoch(year: Int, month: Int, day: Int, hour: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.set(year, month - 1, day, hour, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun clearAppAndDeviceCoverage_clearsOnlyMatchingFieldsAndDeletesEmptyRow() = runTest {
        val h10 = localHourEpoch(2026, 12, 22, 10)
        val appCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h10, "", listOf(TimeSpan(h10, h10 + 15 * 60_000L)))
        val scrCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h10, "", listOf(TimeSpan(h10, h10 + 20 * 60_000L)))
        db.recoveredScreenDao().upsertCoverageHour(
            MeasuredCoverageHourEntity(
                hourStartEpoch = h10,
                localDate = "2026-12-22",
                measuredAppMs = 15 * 60_000L,
                measuredScreenOnMs = 20 * 60_000L,
                measuredAppIntervalsCompact = appCompact,
                measuredScreenIntervalsCompact = scrCompact,
                hasMeasuredAppCoverage = true,
                hasMeasuredDeviceCoverage = true,
                updatedAtMs = h10 + 1_000L
            )
        )

        // Clearing APP_USAGE removes only app coverage; device coverage remains intact
        db.recoveredScreenDao().clearAppCoverageInDateRange("2026-12-22", "2026-12-22")
        val afterApp = db.recoveredScreenDao().getCoverageHour(h10)
        assertNotNull(afterApp)
        assertFalse(afterApp!!.hasMeasuredAppCoverage)
        assertEquals(0L, afterApp.measuredAppMs)
        assertEquals("", afterApp.measuredAppIntervalsCompact)
        assertTrue(afterApp.hasMeasuredDeviceCoverage)
        assertEquals(20 * 60_000L, afterApp.measuredScreenOnMs)

        // Clearing SCREEN_TIME now leaves both empty and deletes the ledger row entirely
        db.recoveredScreenDao().clearDeviceCoverageInDateRange("2026-12-22", "2026-12-22")
        assertNull(db.recoveredScreenDao().getCoverageHour(h10))
    }

    @Test
    fun reconcileUnsealedRecoveredForDates_shrinksUnsealedAndPreservesSealedRows() = runTest {
        val sealedDate = "2026-12-10"
        val sealedHour = localHourEpoch(2026, 12, 10, 10)
        val openDate = "2026-12-22"
        val openHour = localHourEpoch(2026, 12, 22, 10)
        val cutoff = localHourEpoch(2026, 12, 12, 0)
        settingsStore.advanceSealedUntil(cutoff)

        // Sealed hour has recovered 40m + restored measured 40m -> seeded unsealed then sealed via DAO
        db.usageDao().upsertHourlyDeviceAggregate(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = sealedHour, localDate = sealedDate,
                year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 10,
                screenOnMs = 40 * 60_000L, screenOffMs = 0L,
                wholeDeviceDischargeMah = 40.0, screenOnDischargeMah = 40.0, screenOffDischargeMah = null,
                appAttributedMah = 40.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                totalEnergyJ = 550.0, screenOffEnergyJ = null,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                quality = MeasurementQuality.MEASURED, isSealed = false
            )
        )
        db.recoveredScreenDao().upsertRecoveredHourlyDevice(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = sealedHour, localDate = sealedDate,
                year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 10,
                screenOnMs = 40 * 60_000L, screenOffMs = 0L, osScreenOnMs = 40 * 60_000L,
                isSealed = false
            )
        )
        db.recoveredScreenDao().upsertRecoveredHourlyApp(
            RecoveredHourlyAppScreenEntity(
                packageName = "com.openai.chatgpt", hourStartEpoch = sealedHour, localDate = sealedDate,
                year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 10,
                totalForegroundMs = 40 * 60_000L, sessionCount = 1,
                isSealed = false
            )
        )
        db.usageDao().sealMeasuredHourlyDevicesBefore(cutoff, cutoff)
        db.usageDao().sealMeasuredHourlyAppsBefore(cutoff, cutoff)

        // Unsealed hour: app initially recovered full 50m [0m..50m]; backup restores measured [0m..40m]
        val recSpan = TimeIntervalUtils.mergeEncodedHourOffsets(openHour, "", listOf(TimeSpan(openHour, openHour + 50 * 60_000L)))
        val measSpan = TimeIntervalUtils.mergeEncodedHourOffsets(openHour, "", listOf(TimeSpan(openHour, openHour + 40 * 60_000L)))
        db.usageDao().upsertHourlyDeviceAggregate(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = openHour, localDate = openDate,
                year = 2026, month = 12, dayOfMonth = 22, hourOfDay = 10,
                screenOnMs = 40 * 60_000L, screenOffMs = 0L,
                wholeDeviceDischargeMah = 40.0, screenOnDischargeMah = 40.0, screenOffDischargeMah = null,
                appAttributedMah = 40.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                totalEnergyJ = 550.0, screenOffEnergyJ = null,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                quality = MeasurementQuality.MEASURED
            )
        )
        db.usageDao().upsertHourlyAppAggregate(
            HourlyAppAggregateEntity(
                packageName = "com.openai.chatgpt", hourStartEpoch = openHour, localDate = openDate,
                year = 2026, month = 12, dayOfMonth = 22, hourOfDay = 10,
                totalForegroundMs = 40 * 60_000L, onBatteryForegroundMs = 40 * 60_000L, chargingForegroundMs = 0L,
                sessionCount = 1, launchCount = 1, attributedMah = 40.0, attributedEnergyJ = 550.0,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                measurementQuality = MeasurementQuality.MEASURED
            )
        )
        db.recoveredScreenDao().upsertCoverageHour(
            MeasuredCoverageHourEntity(
                hourStartEpoch = openHour, localDate = openDate,
                measuredAppMs = 40 * 60_000L, measuredScreenOnMs = 40 * 60_000L,
                measuredAppIntervalsCompact = measSpan,
                measuredScreenIntervalsCompact = measSpan,
                hasMeasuredAppCoverage = true, hasMeasuredDeviceCoverage = true,
                updatedAtMs = openHour + 50 * 60_000L
            )
        )
        db.recoveredScreenDao().upsertRecoveredHourlyDevice(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = openHour, localDate = openDate,
                year = 2026, month = 12, dayOfMonth = 22, hourOfDay = 10,
                screenOnMs = 50 * 60_000L, screenOffMs = 0L, osScreenOnMs = 50 * 60_000L
            )
        )
        db.recoveredScreenDao().upsertRecoveredCoverageHour(
            RecoveredCoverageHourEntity(
                hourStartEpoch = openHour, localDate = openDate,
                recoveredScreenIntervalsCompact = recSpan,
                recoveredScreenOffIntervalsCompact = "",
                updatedAtMs = openHour + 50 * 60_000L
            )
        )
        db.recoveredScreenDao().upsertRecoveredHourlyApp(
            RecoveredHourlyAppScreenEntity(
                packageName = "com.openai.chatgpt", hourStartEpoch = openHour, localDate = openDate,
                year = 2026, month = 12, dayOfMonth = 22, hourOfDay = 10,
                totalForegroundMs = 50 * 60_000L, sessionCount = 1
            )
        )
        db.recoveredScreenDao().upsertRecoveredAppCoverage(
            listOf(
                RecoveredAppCoverageHourEntity(
                    packageName = "com.openai.chatgpt", hourStartEpoch = openHour, localDate = openDate,
                    recoveredIntervalsCompact = recSpan, updatedAtMs = openHour + 50 * 60_000L
                )
            )
        )

        engine.reconcileUnsealedRecoveredForDates(setOf(sealedDate, openDate))

        // Sealed row MUST remain untouched at 40m
        val sealedDev = db.recoveredScreenDao().getRecoveredHourlyDeviceForDateSync(sealedDate).single()
        val sealedApp = db.recoveredScreenDao().getRecoveredHourlyAppsForDateSync(sealedDate).single()
        assertEquals(40 * 60_000L, sealedDev.screenOnMs)
        assertEquals(40 * 60_000L, sealedApp.totalForegroundMs)

        // Unsealed row MUST shrink from 50m down to the true missing 10m gap ([40m..50m])
        val openDev = db.recoveredScreenDao().getRecoveredHourlyDeviceForDateSync(openDate).single()
        val openApp = db.recoveredScreenDao().getRecoveredHourlyAppsForDateSync(openDate).single()
        assertEquals(10 * 60_000L, openDev.screenOnMs)
        assertEquals(10 * 60_000L, openApp.totalForegroundMs)
    }
}
