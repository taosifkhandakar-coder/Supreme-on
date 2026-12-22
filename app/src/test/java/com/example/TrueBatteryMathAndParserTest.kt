package com.example

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDailyRecordRow
import com.example.data.db.AppIdentityEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.SupremeOnDatabase
import com.example.data.db.TrueBatteryCheckpointEntity
import com.example.data.db.TrueBatteryHourlyAppEntity
import com.example.data.db.TrueBatteryHourlyDeviceEntity
import com.example.data.db.TrueBatterySourceTiers
import com.example.domain.AppDetailHistoryGranularity
import com.example.domain.BackupDataset
import com.example.domain.BatteryStatsCheckinParser
import com.example.domain.InsightsEngine
import com.example.domain.IntelligentBackupMergeEngine
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TrueBatteryMathEngine
import com.example.domain.TrueBatteryRepository
import com.example.domain.TrueBatteryTrendGranularity
import com.example.domain.UidObservedActivity
import kotlinx.coroutines.runBlocking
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
import java.util.TimeZone

class TrueBatteryMathAndParserTest {

    @Test
    fun checkinParser_stripsDisplayAndIsolatesSystemUidsAndReadsHyperOsHumanSection() {
        val rawDump = """
            9,0,l,bt,4,1200000,900000,1500000,1100000,1765800000000
            9,0,l,pws,5500,620.0,600.0,640.0
            9,0,l,pwi,scrn,210.5
            9,0,l,pwi,idle,45.0
            9,1000,l,pwi,uid,85.0
            9,1000,l,pwi,cpu,60.0
            9,1000,l,pwi,wl,25.0
            9,10234,l,pwi,uid,240.0
            9,10234,l,pwi,cpu,100.0
            9,10234,l,pwi,gpu,50.0
            9,10234,l,pwi,wifi,30.0
            9,10234,l,pwi,wl,10.0
            9,10234,l,pwi,scrn,50.0
            9,10234,l,cpu,120000,30000
            9,10234,l,st,900000,0,0,120000,0,0,0
            9,10234,l,nt,0,0,10485760,2097152
            ---HUMAN_POWER_SECTION---
            Computed drain: 620.0, actual drain: 600.0-640.0
            Screen: 210.5
            Uid u0a235: 195.0 ( cpu=55.0 radio=30.0 wakelock=10.0 smeared=100.0 )
        """.trimIndent()

        val parsed = BatteryStatsCheckinParser.parse(rawDump)

        // Reset token & device-wide counters
        assertEquals("4_1765800000000", parsed.resetToken)
        assertEquals(620.0, parsed.wholeDeviceComputedMah!!, 0.01)
        assertEquals(620.0, parsed.wholeDeviceActualMah!!, 0.01)
        assertEquals(210.5, parsed.displayExcludedMah!!, 0.01)

        // OS/system UID 1000 (85.0) + global idle (45.0) must be segregated from user apps
        assertNull(parsed.uidStats[1000])
        assertNull(parsed.uidStats[0])
        assertEquals(130.0, parsed.systemServicesMah!!, 0.01)

        // App UID 10234: uid=240 minus scrn=50 -> 190.0 mAh attributable app power
        val yt = parsed.uidStats[10234]
        assertNotNull(yt)
        assertEquals(190.0, yt!!.totalAppMah, 0.01)
        assertEquals(100.0, yt.cpuMah, 0.01)
        assertEquals(50.0, yt.gpuMah, 0.01)
        assertEquals(30.0, yt.wifiMah, 0.01)
        assertEquals(10.0, yt.wakelockMah, 0.01)
        assertEquals(150_000L, yt.cpuTimeMs)
        assertEquals(900_000L, yt.fgTimeMs)
        assertEquals(12_582_912L, yt.wifiBytes)

        // HyperOS human-readable UID u0a235 (=10235): 195.0 minus smeared=100.0 -> 95.0 mAh
        val ml = parsed.uidStats[10235]
        assertNotNull(ml)
        assertEquals(95.0, ml!!.totalAppMah, 0.01)
        assertEquals(55.0, ml.cpuMah, 0.01)
        assertEquals(30.0, ml.radioMah, 0.01)
        assertEquals(10.0, ml.wakelockMah, 0.01)
    }

    @Test
    fun mathEngine_concurrentFgAndBgAttributionAndResetSafetyAndHourMerging() {
        val baseParsed = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,1,100000,80000,120000,90000,1765800000000
            9,0,l,pwi,scrn,100.0
            9,0,l,pwi,idle,10.0
            9,10234,l,pwi,uid,50.0
            9,10234,l,pwi,cpu,30.0
            9,10234,l,pwi,gpu,20.0
            9,10235,l,pwi,uid,20.0
            9,10235,l,pwi,cpu,10.0
            9,10235,l,pwi,wl,10.0
            """.trimIndent()
        )

        val uidMap = mapOf(
            10234 to "com.google.android.youtube",
            10235 to "com.mobile.legends"
        )
        val t0 = 1_765_800_000_000L

        // 1. First sample must strictly establish baseline (zero slices imported from pre-install counters)
        val baselineBatch = TrueBatteryMathEngine.computeTier1Delta(
            parsed = baseParsed,
            uidToPackage = uidMap,
            activityByUid = emptyMap(),
            previousCheckpoints = emptyMap(),
            windowStartMs = t0,
            windowEndMs = t0 + 60_000L,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 25.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        assertTrue(baselineBatch.isFirstBaseline)
        assertTrue(baselineBatch.appSlices.isEmpty())
        assertTrue(baselineBatch.nextCheckpoints.size == 3) // uid -1 + 10234 + 10235
        val checkpoints0 = baselineBatch.nextCheckpoints.associateBy { it.uid }

        // 2. Concurrent delta: YouTube foreground (+40 mAh) + Mobile Legends background service (+25 mAh)
        //    plus extra display (+60 mAh) & system daemon (+15 mAh) & unattributed whole device (+180 mAh)
        val nextParsed = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,1,1900000,1500000,2100000,1700000,1765800000000
            9,0,l,pwi,scrn,160.0
            9,0,l,pwi,idle,25.0
            9,10234,l,pwi,uid,90.0
            9,10234,l,pwi,cpu,50.0
            9,10234,l,pwi,gpu,40.0
            9,10235,l,pwi,uid,45.0
            9,10235,l,pwi,cpu,25.0
            9,10235,l,pwi,wl,20.0
            """.trimIndent()
        )
        val t1 = t0 + 60_000L
        val t2 = t1 + 1_800_000L // 30m later
        val activities = mapOf(
            10234 to UidObservedActivity(10234, "com.google.android.youtube", fgMs = 1_500_000L, bgServiceMs = 0L, 0L, 0L),
            10235 to UidObservedActivity(10235, "com.mobile.legends", fgMs = 0L, bgServiceMs = 1_500_000L, 0L, 0L)
        )
        val deltaBatch = TrueBatteryMathEngine.computeTier1Delta(
            parsed = nextParsed,
            uidToPackage = uidMap,
            activityByUid = activities,
            previousCheckpoints = checkpoints0,
            windowStartMs = t1,
            windowEndMs = t2,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 180.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        assertFalse(deltaBatch.isFirstBaseline)
        assertEquals(2, deltaBatch.appSlices.size)

        val ytSlice = deltaBatch.appSlices.first { it.packageName == "com.google.android.youtube" }
        val mlSlice = deltaBatch.appSlices.first { it.packageName == "com.mobile.legends" }

        // Independent attribution: sums match exactly 40.0 and 25.0 (display & system never leak into apps)
        assertEquals(40.0, ytSlice.totalMah, 0.01)
        assertEquals(40.0, ytSlice.foregroundMah, 0.01)
        assertEquals(0.0, ytSlice.backgroundMah, 0.01)
        // Energy: 40 mAh * 4.0V * 3.6 = 576 J
        assertEquals(576.0, ytSlice.totalEnergyJ, 0.1)

        assertEquals(25.0, mlSlice.totalMah, 0.01)
        assertEquals(0.0, mlSlice.foregroundMah, 0.01)
        assertEquals(25.0, mlSlice.backgroundMah, 0.01)

        // Device baseline accounting reconciles 180 = 65 apps + 60 display + 15 sys + 40 unattributable
        val devSlice = deltaBatch.deviceSlices.single()
        assertEquals(180.0, devSlice.wholeDeviceDischargeMah!!, 0.01)
        assertEquals(60.0, devSlice.displayExcludedMah!!, 0.01)
        assertEquals(15.0, devSlice.systemServicesMah!!, 0.01)
        assertEquals(65.0, devSlice.appAttributableMah, 0.01)
        assertEquals(40.0, devSlice.unattributableMah!!, 0.01)

        // 3. Reboot / counter reset detection: resetToken changes and values reset smaller than prior checkpoint
        val postResetParsed = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,2,300000,250000,320000,270000,1765900000000
            9,0,l,pwi,scrn,12.0
            9,10234,l,pwi,uid,18.0
            9,10234,l,pwi,cpu,18.0
            """.trimIndent()
        )
        val resetBatch = TrueBatteryMathEngine.computeTier1Delta(
            parsed = postResetParsed,
            uidToPackage = uidMap,
            activityByUid = mapOf(
                10234 to UidObservedActivity(10234, "com.google.android.youtube", fgMs = 300_000L, bgServiceMs = 0L, 0L, 0L)
            ),
            previousCheckpoints = deltaBatch.nextCheckpoints.associateBy { it.uid },
            windowStartMs = t2,
            windowEndMs = t2 + 600_000L,
            bootCount = 2L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 35.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        val ytPostReset = resetBatch.appSlices.single { it.packageName == "com.google.android.youtube" }
        assertEquals(18.0, ytPostReset.totalMah, 0.01)
        assertEquals(MeasurementQuality.MEASURED, ytPostReset.classification)

        // 4. Merging slices into the same local-hour bucket sums identically without overwriting prior data
        val merged1 = TrueBatteryMathEngine.mergeIntoHourlyAppEntity(null, ytSlice)
        val merged2 = TrueBatteryMathEngine.mergeIntoHourlyAppEntity(merged1, ytPostReset)
        assertEquals(58.0, merged2.totalMah, 0.01)
        assertEquals(58.0, merged2.foregroundMah, 0.01)
    }

    @Test
    fun checkinParser_deduplicatesMultipleSectionsAndHumanLinesWithoutDoubleCounting() {
        val rawDump = """
            9,0,l,bt,4,1200000,900000,1500000,1100000,1765800000000
            9,0,l,pwi,scrn,150.0
            9,10234,l,pwi,uid,120.0
            9,10234,l,pwi,cpu,80.0
            9,10234,l,pwi,gpu,40.0
            9,10234,u,pwi,uid,120.0
            9,10234,u,pwi,cpu,80.0
            9,10234,c,pwi,uid,120.0
            9,10234,c,pwi,cpu,80.0
            ---HUMAN_POWER_SECTION---
            Uid u0a235: 60.0 ( cpu=40.0 gpu=20.0 )
            Uid u0a235: 60.0 ( cpu=40.0 gpu=20.0 )
        """.trimIndent()

        val parsed = BatteryStatsCheckinParser.parse(rawDump)
        val yt = parsed.uidStats[10234]!!
        // Must count ONLY "l" section (120 mAh), never l + u + c (360 mAh)
        assertEquals(120.0, yt.totalAppMah, 0.01)
        assertEquals(80.0, yt.cpuMah, 0.01)
        assertEquals(40.0, yt.gpuMah, 0.01)

        // Duplicate human UID lines must not sum twice
        val other = parsed.uidStats[10235]!!
        assertEquals(60.0, other.totalAppMah, 0.01)
    }

    @Test
    fun mathEngine_smearJitterAndLatePreExistingUidDoNotTriggerFalseResetOrInflation() {
        val t0 = 1_765_800_000_000L
        val baseParsed = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1200000,900000,1500000,1100000,1765800000000
            9,10234,l,pwi,uid,500.0
            9,10234,l,pwi,cpu,500.0
            """.trimIndent()
        )
        val uidMap = mapOf(
            10234 to "com.google.android.youtube",
            10235 to "com.example.lateapp"
        )
        val baseline = TrueBatteryMathEngine.computeTier1Delta(
            parsed = baseParsed,
            uidToPackage = uidMap,
            activityByUid = emptyMap(),
            previousCheckpoints = emptyMap(),
            windowStartMs = t0,
            windowEndMs = t0,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = null,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        val cp0 = baseline.nextCheckpoints.associateBy { it.uid }

        // Tick 1 (60s later):
        // - UID 10234 suffers minor smear drop from 500 -> 498.5 (same resetToken, monotonic batteryRealtimeMs)
        // - UID 10235 appears for the first time with 650 mAh pre-existing system drain
        val tick1Parsed = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1260000,960000,1560000,1160000,1765800000000
            9,10234,l,pwi,uid,498.5
            9,10234,l,pwi,cpu,498.5
            9,10235,l,pwi,uid,650.0
            9,10235,l,pwi,cpu,650.0
            """.trimIndent()
        )
        val t1 = t0 + 60_000L
        val tick1 = TrueBatteryMathEngine.computeTier1Delta(
            parsed = tick1Parsed,
            uidToPackage = uidMap,
            activityByUid = mapOf(
                10234 to UidObservedActivity(10234, "com.google.android.youtube", 10_000L, 0L, 0L, 0L)
            ),
            previousCheckpoints = cp0,
            windowStartMs = t0,
            windowEndMs = t1,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 5.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        val ytTick1 = tick1.appSlices.firstOrNull { it.packageName == "com.google.android.youtube" }
        assertEquals(0.0, ytTick1?.totalMah ?: 0.0, 0.001)
        // Late pre-existing UID must seed checkpoint at 0 delta instead of billing 650 mAh
        assertTrue(tick1.appSlices.none { it.packageName == "com.example.lateapp" })
        val cp1 = tick1.nextCheckpoints.associateBy { it.uid }
        assertEquals(500.0, cp1[10234]!!.cumTotalMah, 0.01) // HWM preserved
        assertEquals(650.0, cp1[10235]!!.cumTotalMah, 0.01)

        // Tick 2 (60s later): 10234 rebounds to 502.0 -> only +2.0 mAh billed above HWM 500.0, never 502.0!
        val tick2Parsed = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1320000,1020000,1620000,1220000,1765800000000
            9,10234,l,pwi,uid,502.0
            9,10234,l,pwi,cpu,502.0
            9,10235,l,pwi,uid,654.0
            9,10235,l,pwi,cpu,654.0
            """.trimIndent()
        )
        val t2 = t1 + 60_000L
        val tick2 = TrueBatteryMathEngine.computeTier1Delta(
            parsed = tick2Parsed,
            uidToPackage = uidMap,
            activityByUid = mapOf(
                10234 to UidObservedActivity(10234, "com.google.android.youtube", 20_000L, 0L, 0L, 0L),
                10235 to UidObservedActivity(10235, "com.example.lateapp", 15_000L, 0L, 0L, 0L)
            ),
            previousCheckpoints = cp1,
            windowStartMs = t1,
            windowEndMs = t2,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 12.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        assertEquals(2.0, tick2.appSlices.single { it.packageName == "com.google.android.youtube" }.totalMah, 0.01)
        assertEquals(4.0, tick2.appSlices.single { it.packageName == "com.example.lateapp" }.totalMah, 0.01)
    }

    @Test
    fun mathEngine_dailyAggregationAndLegacyCheckpointMigration() {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            set(2026, Calendar.DECEMBER, 15, 23, 50, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val beforeMidnight = cal.timeInMillis
        val afterMidnight = beforeMidnight + 20 * 60_000L // 00:10 next day

        val p0 = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,100000,80000,120000,90000,1765800000000
            9,10234,l,pwi,uid,100.0
            9,10234,l,pwi,cpu,100.0
            """.trimIndent()
        )
        val cp0 = TrueBatteryMathEngine.computeTier1Delta(
            parsed = p0,
            uidToPackage = mapOf(10234 to "com.google.android.youtube"),
            activityByUid = emptyMap(),
            previousCheckpoints = emptyMap(),
            windowStartMs = beforeMidnight,
            windowEndMs = beforeMidnight,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = null,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        ).nextCheckpoints.associateBy { it.uid }

        val p1 = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1300000,1280000,1320000,1290000,1765800000000
            9,10234,l,pwi,uid,120.0
            9,10234,l,pwi,cpu,120.0
            """.trimIndent()
        )
        val batch = TrueBatteryMathEngine.computeTier1Delta(
            parsed = p1,
            uidToPackage = mapOf(10234 to "com.google.android.youtube"),
            activityByUid = mapOf(
                10234 to UidObservedActivity(10234, "com.google.android.youtube", 1_200_000L, 0L, 0L, 0L)
            ),
            previousCheckpoints = cp0,
            windowStartMs = beforeMidnight,
            windowEndMs = afterMidnight,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 30.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        // Crosses midnight -> 2 daily slices, both with hourOfDay == 0
        assertEquals(2, batch.appSlices.size)
        assertTrue(batch.appSlices.all { it.hourOfDay == 0 })
        assertEquals(20.0, batch.appSlices.sumOf { it.totalMah }, 0.05)
        assertEquals("2026-12-15", batch.appSlices[0].localDate)
        assertEquals("2026-12-16", batch.appSlices[1].localDate)

        // Switching from a legacy non-Tier1 checkpoint must reset to a fresh baseline (no stale delta)
        val legacyCheckpoints = mapOf(
            -1 to TrueBatteryCheckpointEntity(
                uid = -1,
                packageName = "__device_global__",
                bootCount = 1L,
                resetToken = "2026-12-16",
                capturedAtEpochMs = beforeMidnight,
                cumTotalMah = 0.0,
                cumCpuMah = 0.0,
                cumGpuMah = 0.0,
                cumWifiMah = 0.0,
                cumRadioMah = 0.0,
                cumWakelockMah = 0.0,
                cumOtherMah = 0.0,
                cumCpuTimeMs = 0L,
                cumWakelockMs = 0L,
                cumWifiBytes = 0L,
                cumMobileBytes = 0L,
                cumFgMs = 0L,
                cumBgMs = 0L,
                sourceTier = TrueBatterySourceTiers.RESOURCE_MODEL
            )
        )
        val resetBatch = TrueBatteryMathEngine.computeTier1Delta(
            parsed = p1,
            uidToPackage = mapOf(10234 to "com.google.android.youtube"),
            activityByUid = emptyMap(),
            previousCheckpoints = legacyCheckpoints,
            windowStartMs = beforeMidnight,
            windowEndMs = afterMidnight,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 5.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        assertTrue(resetBatch.isFirstBaseline)
        assertTrue(resetBatch.appSlices.isEmpty())
    }

    @Test
    fun checkinParser_handlesAndroid14And15HumanEstimatedPowerVariants() {
        val raw = """
            ---HUMAN_POWER_SECTION---
            Computed drain: 512.4 , actual drain: 490.0 - 520.0
            screen: 180.2
            idle: 22.5
            Uid u0a235 (com.example.game): 140.0 mAh ( cpu=50.0 gpu=30.0 radio=20.0 smeared=40.0 )
            Uid u0s1000 (android): 35.0 mAh ( cpu=35.0 )
        """.trimIndent()

        val parsed = BatteryStatsCheckinParser.parse(raw)
        assertEquals(512.4, parsed.wholeDeviceComputedMah!!, 0.01)
        assertEquals(505.0, parsed.wholeDeviceActualMah!!, 0.01)
        assertEquals(180.2, parsed.displayExcludedMah!!, 0.01)
        assertEquals(57.5, parsed.systemServicesMah!!, 0.01)
        val game = parsed.uidStats[10235]
        assertNotNull(game)
        assertEquals(100.0, game!!.totalAppMah, 0.01)
        assertEquals(50.0, game.cpuMah, 0.01)
        assertEquals(30.0, game.gpuMah, 0.01)
        assertEquals(20.0, game.radioMah, 0.01)
    }

    @Test
    fun repositoryAndBackupMerge_preserveExactTotalsAndMergeNonDestructively() {
        val h1 = TrueBatteryHourlyAppEntity(
            id = 1L,
            packageName = "com.google.android.youtube",
            uid = 10234,
            hourStartEpoch = 1_765_800_000_000L,
            hourEndEpoch = 1_765_803_600_000L,
            localDate = "2026-12-15",
            year = 2026, month = 12, dayOfMonth = 15, hourOfDay = 10,
            totalMah = 80.0, foregroundMah = 70.0, backgroundMah = 10.0,
            totalEnergyJ = 1152.0, foregroundEnergyJ = 1008.0, backgroundEnergyJ = 144.0,
            foregroundMs = 1_800_000L, backgroundActiveMs = 600_000L,
            cpuMah = 40.0, gpuMah = 25.0, networkMah = 10.0, wakelockMah = 5.0, otherResourceMah = 0.0,
            cpuTimeMs = 100_000L, wakelockMs = 20_000L, wifiBytes = 5_000_000L, mobileBytes = 0L,
            measurementClassification = MeasurementQuality.MEASURED,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN,
            coverageRatio = 1.0
        )
        val h2 = h1.copy(
            id = 2L,
            packageName = "com.whatsapp",
            uid = 10235,
            totalMah = 20.0, foregroundMah = 5.0, backgroundMah = 15.0,
            totalEnergyJ = 288.0, foregroundEnergyJ = 72.0, backgroundEnergyJ = 216.0,
            measurementClassification = MeasurementQuality.ESTIMATED,
            sourceTier = TrueBatterySourceTiers.RESOURCE_MODEL
        )
        val dev1 = TrueBatteryHourlyDeviceEntity(
            hourStartEpoch = 1_765_800_000_000L,
            hourEndEpoch = 1_765_803_600_000L,
            localDate = "2026-12-15",
            year = 2026, month = 12, dayOfMonth = 15, hourOfDay = 10,
            wholeDeviceDischargeMah = 200.0,
            displayExcludedMah = 60.0,
            systemServicesMah = 20.0,
            appAttributableMah = 100.0,
            unattributableMah = 20.0,
            avgVoltageMv = 4000,
            measurementClassification = MeasurementQuality.MEASURED,
            coverageRatio = 1.0
        )

        val identities = mapOf(
            "com.google.android.youtube" to AppIdentityEntity("com.google.android.youtube", "YouTube", 10234, false, 1L, 2L),
            "com.whatsapp" to AppIdentityEntity("com.whatsapp", "WhatsApp", 10235, false, 1L, 2L)
        )
        val bundle = TrueBatteryRepository.buildRangeBundle(listOf(h1, h2), listOf(dev1), identities)
        assertEquals(100.0, bundle.overview.totalAttributableMah, 0.01)
        assertEquals(75.0, bundle.overview.totalForegroundMah, 0.01)
        assertEquals(25.0, bundle.overview.totalBackgroundMah, 0.01)
        assertEquals(80.0, bundle.overview.measuredSharePct, 0.1) // 80 of 100 measured
        assertEquals(MeasurementQuality.PARTIAL, bundle.overview.dominantClassification)

        val ytHourly = TrueBatteryRepository.buildAppHistoryBuckets(listOf(h1), AppDetailHistoryGranularity.HOURLY)
        assertTrue(ytHourly.isEmpty()) // Daily True Battery never injects hourly rows

        val ytHistory = TrueBatteryRepository.buildAppHistoryBuckets(listOf(h1), AppDetailHistoryGranularity.DAILY)
        assertEquals(1, ytHistory.size)
        assertEquals(80.0, ytHistory.single().totalMah, 0.01)

        val trends = TrueBatteryRepository.buildTrends(listOf(h1, h2), listOf(dev1), TrueBatteryTrendGranularity.DAILY)
        assertEquals(1, trends.size)
        assertEquals(100.0, trends.single().totalMah, 0.01)

        // Merge plan test: keeps existing h1 (even if conflicting totalMah), skips exact h2, imports missing hour h3
        val existing = BackupDataset(
            trueBatteryHourlyApps = listOf(h1, h2),
            trueBatteryHourlyDevices = listOf(dev1)
        )
        val h1Conflict = h1.copy(totalMah = 999.0)
        val h3New = h1.copy(
            id = 3L,
            hourStartEpoch = 1_765_803_600_000L,
            hourEndEpoch = 1_765_807_200_000L,
            hourOfDay = 11,
            totalMah = 33.0
        )
        val incoming = BackupDataset(
            trueBatteryHourlyApps = listOf(h1Conflict, h2, h3New),
            trueBatteryHourlyDevices = listOf(dev1)
        )
        val plan = IntelligentBackupMergeEngine.planMerge(existing, incoming)
        assertEquals(1, plan.trueBatteryAppToInsert.size)
        assertEquals(h3New.hourStartEpoch, plan.trueBatteryAppToInsert.single().hourStartEpoch)
        val appCat = plan.preview.categories.first { it.category == "True Battery Hourly Apps" }
        assertEquals(1, appCat.conflictsDetected)
        assertEquals(1, appCat.duplicatesSkipped)
        assertEquals(1, appCat.toImport)
    }

    @Test
    fun mathEngine_tier1FreshActivationZeroWindowEstablishesBaselineAndPopulatesNextTick() {
        val baseParsed = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1200000,900000,1500000,1100000,1765800000000
            9,0,l,pwi,scrn,100.0
            9,10234,l,pwi,uid,250.0
            9,10234,l,pwi,cpu,250.0
            """.trimIndent()
        )
        val uidMap = mapOf(10234 to "com.google.android.youtube")
        val t0 = 1_765_800_000_000L

        // Exact fresh-install / post-sanitization condition: windowStartMs == windowEndMs and previousCheckpoints is empty
        val baseline = TrueBatteryMathEngine.computeTier1Delta(
            parsed = baseParsed,
            uidToPackage = uidMap,
            activityByUid = emptyMap(),
            previousCheckpoints = emptyMap(),
            windowStartMs = t0,
            windowEndMs = t0,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = null,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        assertTrue(baseline.isFirstBaseline)
        assertTrue(baseline.appSlices.isEmpty())
        assertEquals(2, baseline.nextCheckpoints.size)

        // Subsequent 60s tick must now emit MEASURED slices instead of repeating empty baselines
        val nextParsed = BatteryStatsCheckinParser.parse(
            """
            9,0,l,bt,4,1260000,960000,1560000,1160000,1765800000000
            9,0,l,pwi,scrn,115.0
            9,10234,l,pwi,uid,272.5
            9,10234,l,pwi,cpu,272.5
            """.trimIndent()
        )
        val t1 = t0 + 60_000L
        val tick1 = TrueBatteryMathEngine.computeTier1Delta(
            parsed = nextParsed,
            uidToPackage = uidMap,
            activityByUid = mapOf(
                10234 to UidObservedActivity(10234, "com.google.android.youtube", fgMs = 60_000L, bgServiceMs = 0L, 0L, 0L)
            ),
            previousCheckpoints = baseline.nextCheckpoints.associateBy { it.uid },
            windowStartMs = t0,
            windowEndMs = t1,
            bootCount = 1L,
            voltageMv = 4000,
            wholeDeviceDeltaMah = 40.0,
            sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN
        )
        assertFalse(tick1.isFirstBaseline)
        assertEquals(1, tick1.appSlices.size)
        assertEquals(22.5, tick1.appSlices.single().totalMah, 0.01)
        assertEquals(MeasurementQuality.MEASURED, tick1.appSlices.single().classification)
    }

    @Test
    fun insightsEngine_distribution14DayAndWeekdaySupportFullDeviceAndSelectedApp() {
        val deviceSot = mapOf(
            "2026-12-07" to 7_200_000L, // Mon: 2h
            "2026-12-14" to 3_600_000L, // Mon: 1h -> Mon dev avg = 1h30m
            "2026-12-16" to 5_400_000L  // Wed: 1h30m
        )
        val appRows = listOf(
            AppDailyRecordRow("com.example.alpha", "Alpha", false, "2026-12-07", 3_600_000L, 3_600_000L, 0L, 4, 4, 120.0, 1728.0, 1024L, 512L, 0L, 0L),
            AppDailyRecordRow("com.example.alpha", "Alpha", false, "2026-12-14", 1_800_000L, 1_800_000L, 0L, 2, 2, 60.0, 864.0, 2048L, 0L, 0L, 0L),
            AppDailyRecordRow("com.example.alpha", "Alpha", false, "2026-12-16", 900_000L, 900_000L, 0L, 1, 1, 30.0, 432.0, 0L, 0L, 0L, 0L)
        )

        val (allPts, allAvg7, _) = InsightsEngine.computeDistribution14DayTrend(
            selectedAppPkg = null,
            todayDate = "2026-12-16",
            deviceDaySotByDate = deviceSot,
            deviceDayMahByDate = emptyMap(),
            deviceDayNetByDate = emptyMap(),
            allAppDailyRecords = appRows
        )
        assertEquals(14, allPts.size)
        assertEquals(5_400_000L, allPts.last().foregroundMs)
        assertEquals(4_500_000L, allAvg7) // (3_600_000 + 5_400_000) / 2

        val (appPts, _, _) = InsightsEngine.computeDistribution14DayTrend(
            selectedAppPkg = "com.example.alpha",
            todayDate = "2026-12-16",
            deviceDaySotByDate = deviceSot,
            deviceDayMahByDate = emptyMap(),
            deviceDayNetByDate = emptyMap(),
            allAppDailyRecords = appRows
        )
        assertEquals(900_000L, appPts.last().foregroundMs)
        assertEquals(5_400_000L, appPts.last().deviceScreenOnMs)

        val wdApp = InsightsEngine.computeDistributionWeekdayAverages(
            selectedAppPkg = "com.example.alpha",
            startDate = "2026-12-07",
            endDate = "2026-12-16",
            eligibleDates = deviceSot.keys.toList(),
            deviceDaySotByDate = deviceSot,
            allAppDailyRecords = appRows
        )
        val monday = wdApp.entries.first { it.weekdayName == "Monday" }
        assertEquals(2, monday.occurrenceCount)
        assertEquals(2_700_000L, monday.averageMs)       // (1h + 30m) / 2 = 45m
        assertEquals(5_400_000L, monday.deviceAverageMs) // (2h + 1h) / 2 = 1h30m
        assertTrue(monday.isHighestAverage)
    }

    @Test
    fun checkinParser_boundProcessStFgMsCountsAsBackgroundNotTopForeground() {
        val raw = """
            9,0,l,bt,4,1200000,900000,1500000,1100000,1765800000000
            9,10234,l,st,180000,60000,3739000,500000,0,0,0
            9,10235,l,st,0,120000,3739000,200000,0,0,0
        """.trimIndent()
        val parsed = BatteryStatsCheckinParser.parse(raw)
        val topApp = parsed.uidStats[10234]!!
        val boundSystemUid = parsed.uidStats[10235]!!
        // topMs = 180_000L only; bound process non-top fgMs = (3_739_000 - 180_000) goes to background!
        assertEquals(180_000L, topApp.fgTimeMs)
        assertEquals(500_000L + 60_000L + (3_739_000L - 180_000L), topApp.bgTimeMs)
        assertEquals(0L, boundSystemUid.fgTimeMs)
        assertEquals(200_000L + 120_000L + 3_739_000L, boundSystemUid.bgTimeMs)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TrueBatteryMigrationRobolectricTest {

    @Test
    fun migration1To2_createsTrueBatteryTablesSafelyWithoutDestroyingV1Data() {
        val context = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val dbFile = File(context.cacheDir, "migration_test_${System.currentTimeMillis()}.db")
        if (dbFile.exists()) dbFile.delete()

        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbFile.absolutePath)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `app_identities` (
                                `packageName` TEXT NOT NULL,
                                `appName` TEXT NOT NULL,
                                `uid` INTEGER NOT NULL,
                                `isSystemApp` INTEGER NOT NULL,
                                `firstSeenAt` INTEGER NOT NULL,
                                `lastSeenAt` INTEGER NOT NULL,
                                PRIMARY KEY(`packageName`)
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO `app_identities` VALUES ('com.example.existing', 'Existing', 10200, 0, 1000, 2000)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val rawDb = v1Helper.writableDatabase
        SupremeOnDatabase.MIGRATION_1_2.migrate(rawDb)

        // Verify v1 table row was preserved
        rawDb.query("SELECT appName FROM app_identities WHERE packageName='com.example.existing'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Existing", c.getString(0))
        }

        // Verify all 3 new True Battery tables exist and accept inserts
        rawDb.execSQL(
            """
            INSERT INTO `true_battery_hourly_app` (
                packageName, uid, hourStartEpoch, hourEndEpoch, localDate, year, month, dayOfMonth, hourOfDay,
                totalMah, foregroundMah, backgroundMah, totalEnergyJ, foregroundEnergyJ, backgroundEnergyJ,
                foregroundMs, backgroundActiveMs, measurementClassification, sourceTier, coverageRatio
            ) VALUES (
                'com.example.existing', 10200, 1765800000000, 1765803600000, '2026-12-15', 2026, 12, 15, 10,
                42.5, 30.0, 12.5, 612.0, 432.0, 180.0, 600000, 300000, 'MEASURED', 'SHIZUKU_CHECKIN', 1.0
            )
            """.trimIndent()
        )
        rawDb.query("SELECT totalMah FROM true_battery_hourly_app WHERE packageName='com.example.existing'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(42.5, c.getDouble(0), 0.01)
        }
        rawDb.close()
        v1Helper.close()
        dbFile.delete()
    }

    @Test
    fun trueBatteryDao_deleteNonMeasuredHourlyAppsByHours_keepsMeasuredRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.trueBatteryDao()
            val hourEpoch = 1_765_800_000_000L
            val estimatedSpike = TrueBatteryHourlyAppEntity(
                packageName = "com.example.spiked",
                uid = 10234,
                hourStartEpoch = hourEpoch,
                hourEndEpoch = hourEpoch + 3_600_000L,
                localDate = "2026-12-16",
                year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 17,
                totalMah = 7492.3, foregroundMah = 945.6, backgroundMah = 6546.7,
                totalEnergyJ = 100_000.0, foregroundEnergyJ = 13_000.0, backgroundEnergyJ = 87_000.0,
                foregroundMs = 600_000L, backgroundActiveMs = 1_200_000L,
                cpuMah = 10.0, gpuMah = 5.0, networkMah = 7477.3, wakelockMah = null, otherResourceMah = null,
                cpuTimeMs = null, wakelockMs = null, wifiBytes = 999_999_999L, mobileBytes = 0L,
                measurementClassification = MeasurementQuality.ESTIMATED,
                sourceTier = TrueBatterySourceTiers.RESOURCE_MODEL,
                coverageRatio = 0.72
            )
            val measuredValid = estimatedSpike.copy(
                packageName = "com.example.measured",
                uid = 10235,
                totalMah = 42.0, foregroundMah = 30.0, backgroundMah = 12.0,
                measurementClassification = MeasurementQuality.MEASURED,
                sourceTier = TrueBatterySourceTiers.SHIZUKU_CHECKIN,
                coverageRatio = 1.0
            )
            dao.upsertHourlyApps(listOf(estimatedSpike, measuredValid))

            val deleted = dao.deleteAllNonMeasuredApps()
            assertEquals(1, deleted)
            val remaining = dao.getAllHourlyAppsSync()
            assertEquals(1, remaining.size)
            assertEquals("com.example.measured", remaining.single().packageName)
        } finally {
            db.close()
        }
    }
}
