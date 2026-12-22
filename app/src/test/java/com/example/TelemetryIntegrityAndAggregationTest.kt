package com.example

import com.example.data.db.BatterySessionEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.SessionTypes
import com.example.data.db.TrueBatterySourceTiers
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.BatteryMathEngine
import com.example.domain.BatteryStatsCheckinParser
import com.example.domain.TrueBatteryMathEngine
import com.example.domain.UidObservedActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryIntegrityAndAggregationTest {

    @Test
    fun deduplicateScreenSessions_trimsOverlappingIntervalsAndScalesScreenOffDrain() {
        val base = 1_765_800_000_000L
        val raw = listOf(
            RawScreenSessionEntity(
                id = 1L,
                type = "SCREEN_ON",
                startTime = base,
                endTime = base + 600_000L, // 10 min
                localDate = "2026-12-17",
                startChargeUah = null,
                endChargeUah = null,
                startLevelPct = 90,
                endLevelPct = 89,
                deviceDischargeMah = 40.0,
                deviceEnergyJ = 576.0
            ),
            RawScreenSessionEntity(
                id = 2L,
                type = "SCREEN_ON",
                startTime = base + 300_000L, // Overlaps first 5 min after crash recovery
                endTime = base + 900_000L, // Ends 5 min after first
                localDate = "2026-12-17",
                startChargeUah = null,
                endChargeUah = null,
                startLevelPct = 89,
                endLevelPct = 88,
                deviceDischargeMah = 40.0,
                deviceEnergyJ = 576.0
            ),
            RawScreenSessionEntity(
                id = 3L,
                type = "SCREEN_OFF",
                startTime = base + 1_000_000L,
                endTime = base + 1_600_000L, // 10 min, 20 mAh
                localDate = "2026-12-17",
                startChargeUah = 3_000_000L,
                endChargeUah = 2_980_000L,
                startLevelPct = 88,
                endLevelPct = 87,
                deviceDischargeMah = 20.0,
                deviceEnergyJ = 288.0
            ),
            RawScreenSessionEntity(
                id = 4L,
                type = "SCREEN_OFF",
                startTime = base + 1_300_000L, // Overlaps half of first SCREEN_OFF
                endTime = base + 1_900_000L, // 10 min, 20 mAh -> kept 5 min -> scaled to 10 mAh
                localDate = "2026-12-17",
                startChargeUah = 2_980_000L,
                endChargeUah = 2_960_000L,
                startLevelPct = 87,
                endLevelPct = 86,
                deviceDischargeMah = 20.0,
                deviceEnergyJ = 288.0
            )
        )

        val deduped = AggregationAndCleanupEngine.deduplicateScreenSessions(raw)
        val totalScreenOnMs = deduped.filter { it.type == "SCREEN_ON" }.sumOf { it.endTime - it.startTime }
        val totalScreenOffMs = deduped.filter { it.type == "SCREEN_OFF" }.sumOf { it.endTime - it.startTime }
        val totalScreenOffMah = deduped.filter { it.type == "SCREEN_OFF" }.sumOf { it.deviceDischargeMah ?: 0.0 }

        assertEquals(900_000L, totalScreenOnMs) // 15 min unique, never 20 min
        assertEquals(900_000L, totalScreenOffMs) // 15 min unique
        assertEquals(30.0, totalScreenOffMah, 0.01) // 20 + 10 = 30 mAh
    }

    @Test
    fun computeTier1Delta_suppressesZeroMahMeasuredSliceWhileUpdatingCheckpoint() {
        val parsed0 = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1000000,800000,1000000,800000,1765800000000
            9,10234,l,pwi,uid,100.0
            9,10234,l,pwi,cpu,100.0
            """.trimIndent()
        )
        val t0 = 1_765_800_000_000L
        val res0 = TrueBatteryMathEngine.computeTier1Delta(
            parsed = parsed0,
            uidToPackage = mapOf(10234 to "com.openai.chatgpt"),
            activityByUid = emptyMap(),
            previousCheckpoints = emptyMap(),
            windowStartMs = t0 - 60_000L,
            windowEndMs = t0,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 10.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        val cp0 = res0.nextCheckpoints.associateBy { it.uid }

        // Next tick: app has active foreground ms observed, yet BatteryStats reports 0 delta mAh
        val parsed1 = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1060000,860000,1060000,860000,1765800000000
            9,10234,l,pwi,uid,100.0
            9,10234,l,pwi,cpu,100.0
            """.trimIndent()
        )
        val t1 = t0 + 60_000L
        val res1 = TrueBatteryMathEngine.computeTier1Delta(
            parsed = parsed1,
            uidToPackage = mapOf(10234 to "com.openai.chatgpt"),
            activityByUid = mapOf(
                10234 to UidObservedActivity(10234, "com.openai.chatgpt", 45_000L, 0L, 0L, 0L)
            ),
            previousCheckpoints = cp0,
            windowStartMs = t0,
            windowEndMs = t1,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 10.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )

        assertTrue(res1.appSlices.none { it.packageName == "com.openai.chatgpt" })
        val nextCp = res1.nextCheckpoints.firstOrNull { it.uid == 10234 }
        assertNotNull(nextCp)
        assertEquals(100.0, nextCp!!.cumTotalMah, 0.001)
    }

    @Test
    fun computeSessionScreenSplit_respectsZeroAndTotalMahLedgerBounds() {
        val zeroSession = BatterySessionEntity(
            id = 1L,
            sessionType = SessionTypes.DISCHARGING,
            startTime = 1_000_000L,
            endTime = 1_600_000L,
            localDate = "2026-12-17",
            initialPct = 80,
            finalPct = 80,
            initialChargeMah = 3000.0,
            finalChargeMah = 3000.0,
            deltaMah = 0.0,
            durationMs = 600_000L,
            activeDurationMs = 600_000L,
            screenOnMs = 400_000L,
            screenOffMs = 200_000L,
            screenOnMah = 15.0, // stale/unclamped legacy value
            screenOffMah = 10.0,
            screenOnEnergyJ = 200.0,
            screenOffEnergyJ = 100.0,
            powerSource = "Battery",
            avgCurrentMa = 0.0,
            avgPowerW = 0.0,
            minPowerW = 0.0,
            maxPowerW = 0.0,
            screenOnMinPowerW = 0.0,
            screenOnAvgPowerW = 0.0,
            screenOnMaxPowerW = 0.0,
            screenOffMinPowerW = 0.0,
            screenOffAvgPowerW = 0.0,
            screenOffMaxPowerW = 0.0,
            totalEnergyJ = 0.0,
            avgTempC = 30.0,
            sampleCount = 10,
            isFinalized = true
        )
        val zeroSplit = BatteryMathEngine.computeSessionScreenSplit(zeroSession, designCapacityMah = 5000.0)
        assertEquals(0.0, zeroSplit.screenOnMah ?: 0.0, 0.0001)
        assertEquals(0.0, zeroSplit.screenOffMah ?: 0.0, 0.0001)

        val cappedSession = zeroSession.copy(
            deltaMah = 50.0,
            screenOnMah = 75.0,
            screenOffMah = null,
            screenOffMs = 0L,
            screenOnMs = 600_000L
        )
        val cappedSplit = BatteryMathEngine.computeSessionScreenSplit(cappedSession, designCapacityMah = 5000.0)
        val sumSplit = (cappedSplit.screenOnMah ?: 0.0) + (cappedSplit.screenOffMah ?: 0.0)
        assertTrue(sumSplit <= 50.0 + 1e-6)
        assertEquals(50.0, cappedSplit.screenOnMah!!, 0.001)
    }

    @Test
    fun computeTier1Delta_excludesKeyboardAndTransfersPowerToFocusedApps() {
        val t0 = 1_765_800_000_000L
        val t1 = t0 + 60_000L
        val uidToPkg = mapOf(
            10201 to "com.google.android.youtube",
            10202 to "com.openai.chatgpt",
            10203 to "com.google.android.inputmethod.latin"
        )
        val parsedBaseline = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1000000,800000,1000000,800000,$t0
            9,10201,l,pwi,uid,10.0
            9,10201,l,pwi,cpu,10.0
            9,10202,l,pwi,uid,5.0
            9,10202,l,pwi,cpu,5.0
            9,10203,l,pwi,uid,3.0
            9,10203,l,pwi,cpu,3.0
            """.trimIndent()
        )
        val baseBatch = TrueBatteryMathEngine.computeTier1Delta(
            parsed = parsedBaseline,
            uidToPackage = uidToPkg,
            activityByUid = emptyMap(),
            previousCheckpoints = emptyMap(),
            windowStartMs = t0 - 60_000L,
            windowEndMs = t0,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = null,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN,
            isKeyboardPackage = { it == "com.google.android.inputmethod.latin" }
        )
        val cp0 = baseBatch.nextCheckpoints.associateBy { it.uid }

        // Next tick: YouTube +5.0 mAh (40s focus), ChatGPT +2.0 mAh (20s focus), Gboard +1.5 mAh
        val parsedNext = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1060000,860000,1060000,860000,$t0
            9,10201,l,pwi,uid,15.0
            9,10201,l,pwi,cpu,15.0
            9,10202,l,pwi,uid,7.0
            9,10202,l,pwi,cpu,7.0
            9,10203,l,pwi,uid,4.5
            9,10203,l,pwi,cpu,4.5
            """.trimIndent()
        )
        val activity = mapOf(
            10201 to UidObservedActivity(10201, "com.google.android.youtube", 40_000L, 0L, 0L, 0L),
            10202 to UidObservedActivity(10202, "com.openai.chatgpt", 20_000L, 0L, 0L, 0L),
            10203 to UidObservedActivity(10203, "com.google.android.inputmethod.latin", 0L, 0L, 0L, 0L)
        )

        // Case A: Explicit IME typing weights assign 100% of keyboard drain to ChatGPT
        val imeBatch = TrueBatteryMathEngine.computeTier1Delta(
            parsed = parsedNext,
            uidToPackage = uidToPkg,
            activityByUid = activity,
            previousCheckpoints = cp0,
            windowStartMs = t0,
            windowEndMs = t1,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 12.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN,
            isKeyboardPackage = { it == "com.google.android.inputmethod.latin" },
            keyboardFocusWeightsByPkg = mapOf("com.openai.chatgpt" to 15_000L)
        )

        assertTrue(imeBatch.appSlices.none { it.packageName == "com.google.android.inputmethod.latin" })
        val ytSliceA = imeBatch.appSlices.first { it.packageName == "com.google.android.youtube" }
        val gptSliceA = imeBatch.appSlices.first { it.packageName == "com.openai.chatgpt" }
        assertEquals(5.0, ytSliceA.totalMah, 0.001)
        assertEquals(3.5, gptSliceA.totalMah, 0.001)
        assertEquals(3.5, gptSliceA.foregroundMah, 0.001)
        assertEquals(8.5, imeBatch.deviceSlices.first().appAttributableMah, 0.001)

        // Case B: Without explicit IME weights, keyboard drain splits pro-rata by focus time (40s vs 20s)
        val focusWeightedBatch = TrueBatteryMathEngine.computeTier1Delta(
            parsed = parsedNext,
            uidToPackage = uidToPkg,
            activityByUid = activity,
            previousCheckpoints = cp0,
            windowStartMs = t0,
            windowEndMs = t1,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 12.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN,
            isKeyboardPackage = { it == "com.google.android.inputmethod.latin" }
        )

        assertTrue(focusWeightedBatch.appSlices.none { it.packageName == "com.google.android.inputmethod.latin" })
        val ytSliceB = focusWeightedBatch.appSlices.first { it.packageName == "com.google.android.youtube" }
        val gptSliceB = focusWeightedBatch.appSlices.first { it.packageName == "com.openai.chatgpt" }
        assertEquals(6.0, ytSliceB.totalMah, 0.001)
        assertEquals(2.5, gptSliceB.totalMah, 0.001)
        assertEquals(8.5, focusWeightedBatch.deviceSlices.first().appAttributableMah, 0.001)
    }

    @Test
    fun computeTier1Delta_transfersKeyboardDrainWhenTargetAppHadZeroOwnDelta() {
        val t0 = 1_765_800_000_000L
        val t1 = t0 + 60_000L
        val uidToPkg = mapOf(
            10202 to "com.openai.chatgpt",
            10203 to "com.google.android.inputmethod.latin"
        )
        val parsedBaseline = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1000000,800000,1000000,800000,$t0
            9,10202,l,pwi,uid,5.0
            9,10203,l,pwi,uid,3.0
            """.trimIndent()
        )
        val cp0 = TrueBatteryMathEngine.computeTier1Delta(
            parsed = parsedBaseline,
            uidToPackage = uidToPkg,
            activityByUid = emptyMap(),
            previousCheckpoints = emptyMap(),
            windowStartMs = t0 - 60_000L,
            windowEndMs = t0,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = null,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN,
            isKeyboardPackage = { it == "com.google.android.inputmethod.latin" }
        ).nextCheckpoints.associateBy { it.uid }

        // ChatGPT UID stays flat at 5.0 mAh while Gboard spends 1.2 mAh during ChatGPT focus
        val parsedNext = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1060000,860000,1060000,860000,$t0
            9,10202,l,pwi,uid,5.0
            9,10203,l,pwi,uid,4.2
            """.trimIndent()
        )
        val batch = TrueBatteryMathEngine.computeTier1Delta(
            parsed = parsedNext,
            uidToPackage = uidToPkg,
            activityByUid = mapOf(
                10202 to UidObservedActivity(10202, "com.openai.chatgpt", 25_000L, 0L, 0L, 0L)
            ),
            previousCheckpoints = cp0,
            windowStartMs = t0,
            windowEndMs = t1,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 5.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN,
            isKeyboardPackage = { it == "com.google.android.inputmethod.latin" },
            keyboardFocusWeightsByPkg = mapOf("com.openai.chatgpt" to 12_000L)
        )

        assertTrue(batch.appSlices.none { it.packageName == "com.google.android.inputmethod.latin" })
        val gptSlice = batch.appSlices.firstOrNull { it.packageName == "com.openai.chatgpt" }
        assertNotNull(gptSlice)
        assertEquals(1.2, gptSlice!!.totalMah, 0.001)
        assertEquals(1.2, gptSlice.foregroundMah, 0.001)
        assertEquals(25_000L, gptSlice.foregroundMs)
    }
}
