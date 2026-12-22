package com.example

import com.example.data.db.RawBatterySampleEntity
import com.example.domain.BatteryMathEngine
import com.example.domain.IncrementalBatteryReducer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenOffBoundaryAttributionTest {

    @Test
    fun exactBoundaryDeltaIsReservedAsScreenOffAndTotalCloses() {
        val (screenOn, screenOff) = BatteryMathEngine.resolveScreenOnOffMah(
            totalMah = 100.0,
            sampleScreenOnMah = null,
            sampleScreenOffMah = null,
            storedScreenOnMah = 0.0,
            storedScreenOffMah = 0.0,
            screenOnMs = 30 * 60_000L,
            screenOffMs = 90 * 60_000L,
            screenOffBoundaryMah = 30.0,
            screenOffBoundaryCaptured = true,
            screenOffBoundaryDurationMs = 90 * 60_000L
        )

        assertEquals(70.0, screenOn!!, 1e-9)
        assertEquals(30.0, screenOff!!, 1e-9)
        assertEquals(100.0, screenOn + screenOff, 1e-9)
    }

    @Test
    fun validZeroBoundaryDoesNotGetReallocatedToScreenOffByDurationFallback() {
        val (screenOn, screenOff) = BatteryMathEngine.resolveScreenOnOffMah(
            totalMah = 40.0,
            sampleScreenOnMah = null,
            sampleScreenOffMah = null,
            storedScreenOnMah = 0.0,
            storedScreenOffMah = 0.0,
            screenOnMs = 30 * 60_000L,
            screenOffMs = 90 * 60_000L,
            screenOffBoundaryMah = 0.0,
            screenOffBoundaryCaptured = true,
            screenOffBoundaryDurationMs = 90 * 60_000L
        )

        assertEquals(40.0, screenOn!!, 1e-9)
        assertEquals(0.0, screenOff!!, 1e-9)
        assertEquals(40.0, screenOn + screenOff, 1e-9)
    }

    @Test
    fun boundaryReservationNeverMakesOffMahExceedMeasuredSessionTotal() {
        val (screenOn, screenOff) = BatteryMathEngine.resolveScreenOnOffMah(
            totalMah = 20.0,
            sampleScreenOnMah = null,
            sampleScreenOffMah = null,
            storedScreenOnMah = null,
            storedScreenOffMah = null,
            screenOnMs = 30 * 60_000L,
            screenOffMs = 90 * 60_000L,
            screenOffBoundaryMah = 30.0,
            screenOffBoundaryCaptured = true,
            screenOffBoundaryDurationMs = 90 * 60_000L
        )

        assertEquals(0.0, screenOn!!, 1e-9)
        assertEquals(20.0, screenOff!!, 1e-9)
        assertEquals(20.0, screenOn + screenOff, 1e-9)
    }

    @Test
    fun capturedZeroBoundaryRemainsVisibleWhenSessionTotalIsUnavailable() {
        val (_, screenOff) = BatteryMathEngine.resolveScreenOnOffMah(
            totalMah = null,
            sampleScreenOnMah = null,
            sampleScreenOffMah = null,
            storedScreenOnMah = null,
            storedScreenOffMah = null,
            screenOnMs = 30 * 60_000L,
            screenOffMs = 90 * 60_000L,
            screenOffBoundaryMah = 0.0,
            screenOffBoundaryCaptured = true,
            screenOffBoundaryDurationMs = 90 * 60_000L
        )

        assertEquals(0.0, screenOff!!, 1e-9)
    }

    @Test
    fun previousSampleBasedOffMeasurementsRemainPartOfOffBucket() {
        val (screenOn, screenOff) = BatteryMathEngine.resolveScreenOnOffMah(
            totalMah = 120.0,
            sampleScreenOnMah = 60.0,
            sampleScreenOffMah = 20.0,
            storedScreenOnMah = 60.0,
            storedScreenOffMah = 50.0,
            screenOnMs = 60 * 60_000L,
            screenOffMs = 60 * 60_000L,
            screenOffBoundaryMah = 30.0,
            screenOffBoundaryCaptured = true
        )

        assertEquals(67.5, screenOn!!, 1e-9)
        assertEquals(52.5, screenOff!!, 1e-9)
        assertEquals(120.0, screenOn + screenOff, 1e-9)
    }


    @Test
    fun uncoveredOffDurationRemainsEligibleForTwoBucketFallback() {
        val (screenOn, screenOff) = BatteryMathEngine.resolveScreenOnOffMah(
            totalMah = 100.0,
            sampleScreenOnMah = 25.0,
            sampleScreenOffMah = null,
            storedScreenOnMah = 25.0,
            storedScreenOffMah = 20.0,
            screenOnMs = 60 * 60_000L,
            screenOffMs = 60 * 60_000L,
            screenOffBoundaryMah = 20.0,
            screenOffBoundaryCaptured = true,
            screenOffBoundaryDurationMs = 30 * 60_000L
        )

        assertEquals(53.3333333333, screenOn!!, 1e-8)
        assertEquals(46.6666666667, screenOff!!, 1e-8)
        assertEquals(100.0, screenOn + screenOff, 1e-9)
    }

    @Test
    fun withoutBoundaryMeasurementExistingTwoBucketFallbackRemainsAvailable() {
        val (screenOn, screenOff) = BatteryMathEngine.resolveScreenOnOffMah(
            totalMah = 40.0,
            sampleScreenOnMah = null,
            sampleScreenOffMah = null,
            storedScreenOnMah = 0.0,
            storedScreenOffMah = 0.0,
            screenOnMs = 3 * 60_000L,
            screenOffMs = 1 * 60_000L,
            screenOffBoundaryMah = 0.0,
            screenOffBoundaryCaptured = false
        )

        assertEquals(30.0, screenOn!!, 1e-9)
        assertEquals(10.0, screenOff!!, 1e-9)
        assertEquals(40.0, screenOn + screenOff, 1e-9)
    }

    @Test
    fun boundaryReservedOffSpanExcludesEveryOffSampleMahButKeepsEnergy() {
        val samples = listOf(
            RawBatterySampleEntity(
                id = 1,
                sessionId = 7,
                timestamp = 1_000L,
                levelPct = 80,
                chargeCounterUah = 3_500_000L,
                currentMicroAmps = 100_000L,
                voltageMv = 4_000,
                powerWatts = 0.4,
                tempTenthsC = 250,
                isCharging = false,
                powerSource = "BATTERY",
                isScreenOn = true,
                foregroundPackage = "com.example.app"
            ),
            // An intermediate OFF sample. Its incoming interval is covered by the exact
            // pre-OFF/post-ON boundary delta, so it remains available for energy but not mAh.
            RawBatterySampleEntity(
                id = 2,
                sessionId = 7,
                timestamp = 30_000L,
                levelPct = 80,
                chargeCounterUah = 3_499_000L,
                currentMicroAmps = 100_000L,
                voltageMv = 4_000,
                powerWatts = 0.4,
                tempTenthsC = 250,
                isCharging = false,
                powerSource = "BATTERY",
                isScreenOn = false,
                foregroundPackage = null,
                excludeMahFromAttribution = true
            ),
            // First sample after screen-on is deliberately labelled OFF; its incoming interval
            // also belongs to the boundary delta and must not be integrated a second time.
            RawBatterySampleEntity(
                id = 3,
                sessionId = 7,
                timestamp = 61_000L,
                levelPct = 79,
                chargeCounterUah = 3_498_000L,
                currentMicroAmps = 100_000L,
                voltageMv = 4_000,
                powerWatts = 0.4,
                tempTenthsC = 250,
                isCharging = false,
                powerSource = "BATTERY",
                isScreenOn = false,
                foregroundPackage = null,
                gapBeforeMs = 60_000L,
                excludeMahFromAttribution = true
            ),
            // The next normal sample resumes ON attribution from the wake boundary.
            RawBatterySampleEntity(
                id = 4,
                sessionId = 7,
                timestamp = 122_000L,
                levelPct = 79,
                chargeCounterUah = 3_497_000L,
                currentMicroAmps = 100_000L,
                voltageMv = 4_000,
                powerWatts = 0.4,
                tempTenthsC = 250,
                isCharging = false,
                powerSource = "BATTERY",
                isScreenOn = true,
                foregroundPackage = "com.example.app"
            )
        )

        val incremental = IncrementalBatteryReducer.rebuildFromSamples(
            sessionId = 7,
            samples = samples,
            isCharging = false,
            nowMs = 122_000L
        )
        val fullScan = BatteryMathEngine.computeSessionPowerBreakdown(samples, isCharging = false)

        assertEquals(0.0, incremental.screenOffCurrentMah, 1e-9)
        assertEquals(0.0, incremental.screenOffCurrentMs.toDouble(), 1e-9)
        assertEquals(100.0 * (61_000.0 / 3_600_000.0), incremental.screenOnCurrentMah, 1e-9)
        assertEquals(incremental.screenOnCurrentMah, fullScan.screenOnMah!!, 1e-9)
        assertNull(fullScan.screenOffMah)
        assertEquals(incremental.screenOffEnergyJ, fullScan.screenOffEnergyJ!!, 1e-9)
        org.junit.Assert.assertTrue(incremental.screenOffEnergyJ > 0.0)
        val compressed = BatteryMathEngine.decompressSessionProfile(
            BatteryMathEngine.compressSessionProfile(samples)
        )
        org.junit.Assert.assertTrue(compressed.any { it.excludeMahFromAttribution })
    }

}
