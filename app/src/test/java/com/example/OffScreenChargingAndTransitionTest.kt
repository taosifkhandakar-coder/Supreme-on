package com.example

import com.example.data.db.BatterySessionEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.SessionTypes
import com.example.domain.BatteryMathEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OffScreenChargingAndTransitionTest {

    @Test
    fun chargingSession_withLegacyUnavailableFlag_restoresScreenOffMetricsFromAvgPowerAndTotal() {
        // Matches the broken screenshot scenario: 20m 57s charge, +1632 mAh, 6.99 Wh (25150 J),
        // Screen-On 3s (+1.9 mAh, 25 J), Screen-Off 20m 53s with stored screenOffMah/Energy cleared
        // and legacy screenOffMahUnavailable = true, while avgPowerW = 20.04 W remained intact.
        val session = BatterySessionEntity(
            id = 101L,
            sessionType = SessionTypes.CHARGING,
            startTime = 1_700_000_000_000L,
            endTime = 1_700_001_257_000L,
            localDate = "2026-12-22",
            initialPct = 33,
            finalPct = 85,
            initialChargeMah = 1650.0,
            finalChargeMah = 3282.0,
            deltaMah = 1632.0,
            durationMs = 1_257_000L,
            activeDurationMs = 1_257_000L,
            screenOnMs = 3_000L,
            screenOffMs = 1_253_000L,
            screenOnMah = 1.9,
            screenOffMah = null,
            screenOnEnergyJ = 25.0,
            screenOffEnergyJ = null,
            powerSource = "AC",
            avgCurrentMa = 4673.0,
            avgPowerW = 20.01,
            minPowerW = 0.50,
            maxPowerW = 40.16,
            screenOnMinPowerW = 4.73,
            screenOnAvgPowerW = 8.00,
            screenOnMaxPowerW = 11.95,
            screenOffMinPowerW = 0.50,
            screenOffAvgPowerW = 20.04,
            screenOffMaxPowerW = 40.16,
            totalEnergyJ = 25_150.0,
            avgTempC = 38.3,
            sampleCount = 60,
            isFinalized = true,
            boundaryScreenOffMah = null,
            boundaryScreenOffEnergyJ = null,
            screenOffMahUnavailable = true,
            screenOffIntervalCount = 1
        )

        val split = BatteryMathEngine.computeSessionScreenSplit(session, designCapacityMah = 5000.0)

        assertNotNull(split.screenOffMah)
        assertNotNull(split.screenOffRateMahPerHr)
        assertNotNull(split.screenOffEnergyJ)
        assertEquals(25_125.0, split.screenOffEnergyJ!!, 0.5)
        assertTrue(split.screenOffMah!! > 1600.0 && split.screenOffMah!! <= 1632.0)
        assertTrue(split.screenOffRateMahPerHr!! > 4500.0)
        assertEquals(1632.0, (split.screenOnMah ?: 0.0) + split.screenOffMah!!, 0.01)
    }

    @Test
    fun chargingSession_withCompressedProfileAndClearedFields_restoresOffSplitFromProfile() {
        val t0 = 1_700_000_000_000L
        val profileJson = BatteryMathEngine.compressSessionProfile(
            listOf(
                RawBatterySampleEntity(
                    id = 1, sessionId = 202, timestamp = t0, levelPct = 40, chargeCounterUah = 2_000_000,
                    currentMicroAmps = 2_000_000, voltageMv = 4000, powerWatts = 8.0, tempTenthsC = 320,
                    isCharging = true, powerSource = "AC", isScreenOn = true, foregroundPackage = "app.a", gapBeforeMs = 0L
                ),
                RawBatterySampleEntity(
                    id = 2, sessionId = 202, timestamp = t0 + 60_000L, levelPct = 41, chargeCounterUah = 2_033_333,
                    currentMicroAmps = 2_000_000, voltageMv = 4000, powerWatts = 8.0, tempTenthsC = 325,
                    isCharging = true, powerSource = "AC", isScreenOn = false, foregroundPackage = null, gapBeforeMs = 0L
                ),
                RawBatterySampleEntity(
                    id = 3, sessionId = 202, timestamp = t0 + 180_000L, levelPct = 44, chargeCounterUah = 2_166_666,
                    currentMicroAmps = 4_000_000, voltageMv = 4200, powerWatts = 16.8, tempTenthsC = 340,
                    isCharging = true, powerSource = "AC", isScreenOn = false, foregroundPackage = null, gapBeforeMs = 0L
                )
            )
        )

        val session = BatterySessionEntity(
            id = 202L,
            sessionType = SessionTypes.CHARGING,
            startTime = t0,
            endTime = t0 + 180_000L,
            localDate = "2026-12-22",
            initialPct = 40,
            finalPct = 44,
            initialChargeMah = 2000.0,
            finalChargeMah = 2166.6,
            deltaMah = 166.6,
            durationMs = 180_000L,
            activeDurationMs = 180_000L,
            screenOnMs = 60_000L,
            screenOffMs = 120_000L,
            screenOnMah = null,
            screenOffMah = null,
            screenOnEnergyJ = null,
            screenOffEnergyJ = null,
            powerSource = "AC",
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
            avgTempC = 33.0,
            sampleCount = 3,
            compressedProfileJson = profileJson,
            isFinalized = true,
            screenOffMahUnavailable = true
        )

        val split = BatteryMathEngine.computeSessionScreenSplit(session, designCapacityMah = 5000.0)

        assertNotNull(split.screenOnMah)
        assertNotNull(split.screenOffMah)
        assertNotNull(split.screenOffEnergyJ)
        assertTrue(split.screenOffMah!! > split.screenOnMah!!)
        assertEquals(166.6, split.screenOnMah!! + split.screenOffMah!!, 0.1)
    }

    @Test
    fun chargingSession_withNoTotalEnergy_fallsBackToAvgPowerEnergy() {
        val session = BatterySessionEntity(
            id = 303L,
            sessionType = SessionTypes.CHARGING,
            startTime = 1_700_000_000_000L,
            endTime = 1_700_000_600_000L,
            localDate = "2026-12-22",
            initialPct = 50,
            finalPct = 60,
            initialChargeMah = 2500.0,
            finalChargeMah = 3000.0,
            deltaMah = 500.0,
            durationMs = 600_000L,
            activeDurationMs = 600_000L,
            screenOnMs = 100_000L,
            screenOffMs = 500_000L,
            screenOnMah = 50.0,
            screenOffMah = null,
            screenOnEnergyJ = null,
            screenOffEnergyJ = null,
            powerSource = "AC",
            avgCurrentMa = null,
            avgPowerW = 15.0,
            minPowerW = 10.0,
            maxPowerW = 20.0,
            screenOnMinPowerW = 5.0,
            screenOnAvgPowerW = 8.0,
            screenOnMaxPowerW = 10.0,
            screenOffMinPowerW = 12.0,
            screenOffAvgPowerW = 16.0,
            screenOffMaxPowerW = 20.0,
            totalEnergyJ = null,
            avgTempC = 34.0,
            sampleCount = 10,
            isFinalized = true,
            screenOffMahUnavailable = true
        )

        val split = BatteryMathEngine.computeSessionScreenSplit(session, designCapacityMah = 5000.0)

        assertEquals(800.0, split.screenOnEnergyJ!!, 0.1)
        assertEquals(8000.0, split.screenOffEnergyJ!!, 0.1)
        assertNotNull(split.screenOffMah)
        assertEquals(500.0, split.screenOnMah!! + split.screenOffMah!!, 0.1)
    }

    @Test
    fun pureDischargingScreenOffToPlugIn_usesExactBoundaryDelta() {
        val boundary = BatteryMathEngine.computeScreenOffBoundaryDischarge(
            startChargeUah = 4_000_000L,
            endChargeUah = 3_750_000L,
            startLevelPct = 80,
            endLevelPct = 75,
            hadChargingInterruption = false
        )
        assertEquals(250.0, boundary.dischargeMah!!, 1e-6)
        assertEquals(MeasurementQuality.MEASURED, boundary.quality)

        // With charging interruption flagged (e.g. a charging span), boundary discharge must be null
        val interrupted = BatteryMathEngine.computeScreenOffBoundaryDischarge(
            startChargeUah = 3_750_000L,
            endChargeUah = 4_500_000L,
            startLevelPct = 75,
            endLevelPct = 90,
            hadChargingInterruption = true
        )
        assertNull(interrupted.dischargeMah)
    }

    @Test
    fun dischargingSession_withUnavailableFlag_stillKeepsScreenOffNull() {
        val session = BatterySessionEntity(
            id = 404L,
            sessionType = SessionTypes.DISCHARGING,
            startTime = 1_000L,
            endTime = 101_000L,
            localDate = "2026-12-22",
            initialPct = 90,
            finalPct = 85,
            initialChargeMah = 4500.0,
            finalChargeMah = 4250.0,
            deltaMah = 250.0,
            durationMs = 100_000L,
            activeDurationMs = 100_000L,
            screenOnMs = 40_000L,
            screenOffMs = 60_000L,
            screenOnMah = 120.0,
            screenOffMah = null,
            screenOnEnergyJ = 400.0,
            screenOffEnergyJ = null,
            powerSource = "BATTERY",
            avgCurrentMa = null,
            avgPowerW = 5.0,
            minPowerW = 1.0,
            maxPowerW = 8.0,
            screenOnMinPowerW = 4.0,
            screenOnAvgPowerW = 6.0,
            screenOnMaxPowerW = 8.0,
            screenOffMinPowerW = 0.2,
            screenOffAvgPowerW = 0.5,
            screenOffMaxPowerW = 1.0,
            totalEnergyJ = 450.0,
            avgTempC = 30.0,
            sampleCount = 10,
            isFinalized = true,
            boundaryScreenOffMah = null,
            boundaryScreenOffEnergyJ = null,
            screenOffMahUnavailable = true
        )

        val split = BatteryMathEngine.computeSessionScreenSplit(session, designCapacityMah = 5000.0)
        assertNull(split.screenOffMah)
        assertNull(split.screenOffEnergyJ)
        assertEquals(120.0, split.screenOnMah!!, 1e-6)
    }
}
