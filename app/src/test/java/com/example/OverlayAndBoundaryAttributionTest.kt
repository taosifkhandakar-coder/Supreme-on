package com.example

import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.sqlite.db.SupportSQLiteOpenHelper
import com.example.data.db.BatterySessionEntity
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.domain.BatteryMathEngine
import com.example.domain.IncrementalBatteryReducer
import com.example.overlay.OverlayOpacityCoordinator
import com.example.overlay.OverlayOpacityCoordinator.RawWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OverlayAndBoundaryAttributionTest {

    @Test
    fun opacityCoordinator_singleTwoThreeOverlapping_staysBelowOsThreshold() {
        val maxLimit = 0.80f
        val budget = OverlayOpacityCoordinator.effectiveBudget(maxLimit)

        val single = OverlayOpacityCoordinator.computeScaledAlphas(
            listOf(RawWindow("w1", 0, 0, 200, 100, requestedAlpha = 1.0f, touchThrough = true)),
            maxLimit
        )
        assertTrue(single["w1"]!! <= budget + 0.001f)
        assertEquals(0.75f, single["w1"]!!, 0.005f)

        val twoOverlap = OverlayOpacityCoordinator.computeScaledAlphas(
            listOf(
                RawWindow("w1", 0, 0, 200, 100, requestedAlpha = 1.0f, touchThrough = true),
                RawWindow("w2", 100, 50, 300, 150, requestedAlpha = 1.0f, touchThrough = true)
            ),
            maxLimit
        )
        val combined2 = OverlayOpacityCoordinator.computeCombinedOpacity(listOf(twoOverlap["w1"]!!, twoOverlap["w2"]!!))
        assertTrue("2 overlapping windows combined=$combined2 must stay <= $budget", combined2 <= budget + 0.001f)
        assertTrue("2 overlapping windows should stay balanced", kotlin.math.abs(twoOverlap["w1"]!! - twoOverlap["w2"]!!) < 0.005f)

        val threeOverlap = OverlayOpacityCoordinator.computeScaledAlphas(
            listOf(
                RawWindow("w1", 0, 0, 200, 100, requestedAlpha = 1.0f, touchThrough = true),
                RawWindow("w2", 50, 20, 250, 120, requestedAlpha = 1.0f, touchThrough = true),
                RawWindow("w3", 100, 40, 300, 140, requestedAlpha = 1.0f, touchThrough = true)
            ),
            maxLimit
        )
        val combined3 = OverlayOpacityCoordinator.computeCombinedOpacity(
            listOf(threeOverlap["w1"]!!, threeOverlap["w2"]!!, threeOverlap["w3"]!!)
        )
        assertTrue("3 overlapping windows combined=$combined3 must stay <= $budget", combined3 <= budget + 0.001f)
        assertTrue("3 overlapping windows should stay < 0.80", combined3 < maxLimit)
    }

    @Test
    fun opacityCoordinator_nonOverlappingAndTouchable_doNotOverDim() {
        val maxLimit = 0.80f
        val result = OverlayOpacityCoordinator.computeScaledAlphas(
            listOf(
                RawWindow("timer", 0, 0, 120, 80, requestedAlpha = 1.0f, touchThrough = true),
                RawWindow("info", 500, 600, 700, 760, requestedAlpha = 1.0f, touchThrough = true),
                RawWindow("net_touchable", 10, 10, 150, 120, requestedAlpha = 1.0f, touchThrough = false)
            ),
            maxLimit
        )
        assertEquals(0.75f, result["timer"]!!, 0.005f)
        assertEquals(0.75f, result["info"]!!, 0.005f)
        assertEquals(1.0f, result["net_touchable"]!!, 0.001f)
    }

    @Test
    fun boundaryAttribution_trailingOffIntervalAttributedToOff_inBothEngines() {
        val t0 = 1_700_000_000_000L
        val samples = listOf(
            // [t0, t0+10s]: ON -> ON (10s @ 4W = 40J)
            RawBatterySampleEntity(
                id = 1, sessionId = 1, timestamp = t0, levelPct = 80, chargeCounterUah = 4_000_000,
                currentMicroAmps = -1_000_000, voltageMv = 4000, powerWatts = 4.0, tempTenthsC = 300,
                isCharging = false, powerSource = "BATTERY", isScreenOn = true, foregroundPackage = "app.a", gapBeforeMs = 0L
            ),
            // ON->OFF anchor at t0+10s (isScreenOn = false)
            RawBatterySampleEntity(
                id = 2, sessionId = 1, timestamp = t0 + 10_000L, levelPct = 80, chargeCounterUah = 3_997_000,
                currentMicroAmps = -1_000_000, voltageMv = 4000, powerWatts = 4.0, tempTenthsC = 300,
                isCharging = false, powerSource = "BATTERY", isScreenOn = false, foregroundPackage = null, gapBeforeMs = 0L
            ),
            // [t0+10s, t0+70s]: OFF -> OFF->ON wake anchor (60s @ 0.5W = 30J)
            RawBatterySampleEntity(
                id = 3, sessionId = 1, timestamp = t0 + 70_000L, levelPct = 80, chargeCounterUah = 3_995_000,
                currentMicroAmps = -125_000, voltageMv = 4000, powerWatts = 0.5, tempTenthsC = 290,
                isCharging = false, powerSource = "BATTERY", isScreenOn = false, foregroundPackage = null, gapBeforeMs = 0L
            ),
            // Wake anchor at t0+80s (isScreenOn = true): [t0+70s, t0+80s] MUST be OFF (10s @ 0.5W = 5J)!
            RawBatterySampleEntity(
                id = 4, sessionId = 1, timestamp = t0 + 80_000L, levelPct = 80, chargeCounterUah = 3_994_600,
                currentMicroAmps = -125_000, voltageMv = 4000, powerWatts = 0.5, tempTenthsC = 290,
                isCharging = false, powerSource = "BATTERY", isScreenOn = true, foregroundPackage = null, gapBeforeMs = 0L
            )
        )

        val fullScan = BatteryMathEngine.computeSessionPowerBreakdown(samples, isCharging = false)
        val ckpt = IncrementalBatteryReducer.rebuildFromSamples(1L, samples, isCharging = false)
        val incr = IncrementalBatteryReducer.toBreakdown(ckpt)

        // [t0, t0+10s] uses prev=ON: 40J; [t0+10s, t0+70s] uses prev=OFF: 0.5*(4+0.5)*60 = 135J; [t0+70s, t0+80s] uses prev=OFF: 5J -> OFF=140J
        assertEquals(40.0, fullScan.screenOnEnergyJ!!, 0.01)
        assertEquals(140.0, fullScan.screenOffEnergyJ!!, 0.01)
        assertEquals(fullScan.screenOnEnergyJ, incr.screenOnEnergyJ!!, 1e-6)
        assertEquals(fullScan.screenOffEnergyJ, incr.screenOffEnergyJ!!, 1e-6)
        assertEquals(fullScan.screenOnMah!!, incr.screenOnMah!!, 1e-6)
        assertEquals(fullScan.screenOffMah!!, incr.screenOffMah!!, 1e-6)
    }

    @Test
    fun boundaryMahSplit_preservesExactBoundaryDelta_noDoubleCounting() {
        val (onMah, offMah) = BatteryMathEngine.resolveSessionBoundaryMahSplit(
            totalSessionMah = 100.0,
            sampleScreenOnMah = 92.0,
            sampleScreenOffMah = 12.0,
            boundaryScreenOffMah = 22.5,
            screenOffMahUnavailable = false
        )
        assertEquals(22.5, offMah!!, 1e-6)
        assertEquals(77.5, onMah!!, 1e-6)
        assertTrue(onMah + offMah <= 100.0 + 1e-6)
    }

    @Test
    fun boundaryMahSplit_unavailableOffNeverShiftsToOn() {
        val (onMah, offMah) = BatteryMathEngine.resolveSessionBoundaryMahSplit(
            totalSessionMah = 100.0,
            sampleScreenOnMah = 60.0,
            sampleScreenOffMah = 10.0,
            boundaryScreenOffMah = null,
            screenOffMahUnavailable = true
        )
        assertNull(offMah)
        assertEquals(60.0, onMah!!, 1e-6)

        val session = BatterySessionEntity(
            id = 10L,
            sessionType = SessionTypes.DISCHARGING,
            startTime = 1_000L,
            endTime = 10_000L,
            localDate = "2026-12-22",
            initialPct = 90,
            finalPct = 88,
            initialChargeMah = 4000.0,
            finalChargeMah = 3900.0,
            deltaMah = 100.0,
            durationMs = 9_000L,
            activeDurationMs = 9_000L,
            screenOnMs = 5_000L,
            screenOffMs = 4_000L,
            screenOnMah = 60.0,
            screenOffMah = null,
            screenOnEnergyJ = 200.0,
            screenOffEnergyJ = null,
            powerSource = "BATTERY",
            avgCurrentMa = null,
            avgPowerW = null,
            minPowerW = null,
            maxPowerW = null,
            screenOnMinPowerW = null,
            screenOnAvgPowerW = null,
            screenOnMaxPowerW = null,
            screenOffMinPowerW = null,
            screenOffAvgPowerW = null,
            screenOffMaxPowerW = null,
            totalEnergyJ = 200.0,
            avgTempC = 30.0,
            sampleCount = 4,
            isFinalized = true,
            boundaryScreenOffMah = null,
            boundaryScreenOffEnergyJ = null,
            screenOffMahUnavailable = true,
            screenOffIntervalCount = 1
        )
        val split = BatteryMathEngine.computeSessionScreenSplit(session, designCapacityMah = 5000.0)
        assertNull(split.screenOffMah)
        assertEquals(60.0, split.screenOnMah!!, 1e-6)
    }

    @Test
    fun compressedProfileFallback_usesIntervalStartScreenState() {
        val profileJson = BatteryMathEngine.compressSessionProfile(
            listOf(
                RawBatterySampleEntity(
                    id = 1, sessionId = 2, timestamp = 1_000_000L, levelPct = 80, chargeCounterUah = 4_000_000,
                    currentMicroAmps = -1_000_000, voltageMv = 4000, powerWatts = 4.0, tempTenthsC = 300,
                    isCharging = false, powerSource = "BATTERY", isScreenOn = false, foregroundPackage = null, gapBeforeMs = 0L
                ),
                RawBatterySampleEntity(
                    id = 2, sessionId = 2, timestamp = 1_060_000L, levelPct = 79, chargeCounterUah = 3_980_000,
                    currentMicroAmps = -1_000_000, voltageMv = 4000, powerWatts = 4.0, tempTenthsC = 300,
                    isCharging = false, powerSource = "BATTERY", isScreenOn = true, foregroundPackage = null, gapBeforeMs = 0L
                )
            )
        )
        val session = BatterySessionEntity(
            id = 11L,
            sessionType = SessionTypes.DISCHARGING,
            startTime = 1_000_000L,
            endTime = 1_060_000L,
            localDate = "2026-12-22",
            initialPct = 80,
            finalPct = 79,
            initialChargeMah = 4000.0,
            finalChargeMah = 3980.0,
            deltaMah = 20.0,
            durationMs = 60_000L,
            activeDurationMs = 60_000L,
            screenOnMs = 1_000L,
            screenOffMs = 59_000L,
            screenOnMah = null,
            screenOffMah = null,
            screenOnEnergyJ = null,
            screenOffEnergyJ = null,
            powerSource = "BATTERY",
            avgCurrentMa = null,
            avgPowerW = null,
            minPowerW = null,
            maxPowerW = null,
            screenOnMinPowerW = null,
            screenOnAvgPowerW = null,
            screenOnMaxPowerW = null,
            screenOffMinPowerW = null,
            screenOffAvgPowerW = null,
            screenOffMaxPowerW = null,
            totalEnergyJ = null,
            avgTempC = 30.0,
            sampleCount = 2,
            compressedProfileJson = profileJson,
            isFinalized = true
        )
        val split = BatteryMathEngine.computeSessionScreenSplit(session, designCapacityMah = 5000.0)
        // Single interval starts OFF (p0.screenOn = false) and ends ON (p1.screenOn = true): must attribute 100% to OFF.
        assertEquals(20.0, split.screenOffMah!!, 1e-4)
        assertEquals(0.0, split.screenOnMah!!, 1e-4)
    }

    @Test
    fun migration9To10_preservesExistingRowsAndAddsBoundaryColumns() {
        val ctx = RuntimeEnvironment.getApplication()
        val dbName = "test_mig_9_10.db"
        ctx.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(ctx)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(9) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE `battery_sessions` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `sessionType` TEXT NOT NULL,
                                `startTime` INTEGER NOT NULL,
                                `deltaMah` REAL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE `battery_session_checkpoints` (
                                `sessionId` INTEGER PRIMARY KEY NOT NULL,
                                `checkpointVersion` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL("INSERT INTO `battery_sessions` (`sessionType`, `startTime`, `deltaMah`) VALUES ('DISCHARGING', 12345, 88.5)")
                        db.execSQL("INSERT INTO `battery_session_checkpoints` (`sessionId`, `checkpointVersion`) VALUES (1, 1)")
                    }

                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )

        val db = helper.writableDatabase
        SupremeOnDatabase.MIGRATION_9_10.migrate(db)

        db.query("SELECT sessionType, startTime, deltaMah, boundaryScreenOffMah, boundaryScreenOffEnergyJ, screenOffMahUnavailable, screenOffIntervalCount FROM battery_sessions").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("DISCHARGING", c.getString(0))
            assertEquals(12345L, c.getLong(1))
            assertEquals(88.5, c.getDouble(2), 1e-6)
            assertTrue(c.isNull(3))
            assertTrue(c.isNull(4))
            assertEquals(0, c.getInt(5))
            assertEquals(0, c.getInt(6))
        }
        db.query("SELECT sessionId, boundaryScreenOffMah, screenOffMahUnavailable, screenOffIntervalCount FROM battery_session_checkpoints").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(1L, c.getLong(0))
            assertTrue(c.isNull(1))
            assertEquals(0, c.getInt(2))
            assertEquals(0, c.getInt(3))
        }
        assertNotNull(db)
        helper.close()
        ctx.deleteDatabase(dbName)
    }
}
