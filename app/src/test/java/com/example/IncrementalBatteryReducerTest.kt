package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.BatterySessionCheckpointEntity
import com.example.data.db.BatterySessionEntity
import com.example.data.db.PowerSources
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.domain.BatteryMathEngine
import com.example.domain.ChargingPowerBreakdown
import com.example.domain.IncrementalBatteryReducer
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
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IncrementalBatteryReducerTest {

    private lateinit var context: Context
    private lateinit var db: SupremeOnDatabase
    private val baseTs = 1_766_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun sample(
        id: Long,
        tsOffsetMs: Long,
        levelPct: Int,
        powerW: Double? = 2.0,
        currentUa: Long? = -500_000L,
        voltageMv: Int? = 3900,
        chargeUah: Long? = 4_000_000L,
        tempTenthsC: Int? = 310,
        isCharging: Boolean = false,
        isScreenOn: Boolean = true,
        sessionId: Long = 1L
    ) = RawBatterySampleEntity(
        id = id,
        sessionId = sessionId,
        timestamp = baseTs + tsOffsetMs,
        levelPct = levelPct,
        chargeCounterUah = chargeUah,
        currentMicroAmps = currentUa,
        voltageMv = voltageMv,
        powerWatts = powerW,
        tempTenthsC = tempTenthsC,
        isCharging = isCharging,
        powerSource = if (isCharging) PowerSources.AC else PowerSources.BATTERY,
        isScreenOn = isScreenOn,
        foregroundPackage = if (isScreenOn) "com.test.app" else null
    )

    private fun assertOptDouble(label: String, expected: Double?, actual: Double?, eps: Double = 1e-6) {
        if (expected == null && actual == null) return
        assertNotNull("$label expected=$expected but actual=null", actual)
        assertNotNull("$label expected=null but actual=$actual", expected)
        assertTrue(
            "$label mismatch: expected=$expected actual=$actual diff=${abs(expected!! - actual!!)}",
            abs(expected - actual) <= eps
        )
    }

    private fun assertBreakdownEquivalent(
        expected: ChargingPowerBreakdown,
        actual: ChargingPowerBreakdown,
        eps: Double = 1e-6
    ) {
        assertOptDouble("screenOnMinW", expected.screenOnMinW, actual.screenOnMinW, eps)
        assertOptDouble("screenOnAvgW", expected.screenOnAvgW, actual.screenOnAvgW, eps)
        assertOptDouble("screenOnMaxW", expected.screenOnMaxW, actual.screenOnMaxW, eps)
        assertOptDouble("screenOffMinW", expected.screenOffMinW, actual.screenOffMinW, eps)
        assertOptDouble("screenOffAvgW", expected.screenOffAvgW, actual.screenOffAvgW, eps)
        assertOptDouble("screenOffMaxW", expected.screenOffMaxW, actual.screenOffMaxW, eps)
        assertOptDouble("overallMinW", expected.overallMinW, actual.overallMinW, eps)
        assertOptDouble("overallAvgW", expected.overallAvgW, actual.overallAvgW, eps)
        assertOptDouble("overallMaxW", expected.overallMaxW, actual.overallMaxW, eps)
        assertEquals("plateauExcludedMs", expected.plateauExcludedMs, actual.plateauExcludedMs)
        assertEquals("plateauUncertain", expected.plateauUncertain, actual.plateauUncertain)
        assertOptDouble("activeEnergyJ", expected.activeEnergyJ, actual.activeEnergyJ, eps)
        assertOptDouble("activeCurrentMa", expected.activeCurrentMa, actual.activeCurrentMa, eps)
        assertEquals("activeCoveredMs", expected.activeCoveredMs, actual.activeCoveredMs)
        assertOptDouble("avgTempC", expected.avgTempC, actual.avgTempC, eps)
        assertOptDouble("screenOnMah", expected.screenOnMah, actual.screenOnMah, eps)
        assertOptDouble("screenOffMah", expected.screenOffMah, actual.screenOffMah, eps)
        assertOptDouble("screenOnEnergyJ", expected.screenOnEnergyJ, actual.screenOnEnergyJ, eps)
        assertOptDouble("screenOffEnergyJ", expected.screenOffEnergyJ, actual.screenOffEnergyJ, eps)
        assertEquals("screenOnCoveredMs", expected.screenOnCoveredMs, actual.screenOnCoveredMs)
        assertEquals("screenOffCoveredMs", expected.screenOffCoveredMs, actual.screenOffCoveredMs)
        assertOptDouble("screenOnRateMahPerHr", expected.screenOnRateMahPerHr, actual.screenOnRateMahPerHr, eps)
        assertOptDouble("screenOffRateMahPerHr", expected.screenOffRateMahPerHr, actual.screenOffRateMahPerHr, eps)
        assertOptDouble("minTempC", expected.minTempC, actual.minTempC, eps)
        assertOptDouble("maxTempC", expected.maxTempC, actual.maxTempC, eps)
        assertOptDouble("minVoltageV", expected.minVoltageV, actual.minVoltageV, eps)
        assertOptDouble("maxVoltageV", expected.maxVoltageV, actual.maxVoltageV, eps)
        assertOptDouble("peakCurrentMa", expected.peakCurrentMa, actual.peakCurrentMa, eps)
    }

    private fun runStreaming(samples: List<RawBatterySampleEntity>, isCharging: Boolean): Pair<BatterySessionCheckpointEntity, Int> {
        var ckpt = IncrementalBatteryReducer.emptyCheckpoint(sessionId = 1L, isCharging = isCharging)
        var rebuildCount = 0
        val seen = mutableListOf<RawBatterySampleEntity>()
        for (s in samples) {
            seen.add(s)
            ckpt = when (val res = IncrementalBatteryReducer.advance(ckpt, s, nowMs = s.timestamp)) {
                is IncrementalBatteryReducer.StepResult.Updated -> res.checkpoint
                is IncrementalBatteryReducer.StepResult.IgnoredDuplicate -> res.checkpoint
                is IncrementalBatteryReducer.StepResult.NeedsRebuild -> {
                    rebuildCount++
                    IncrementalBatteryReducer.rebuildFromSamples(1L, seen, isCharging, s.timestamp)
                }
            }
        }
        return ckpt to rebuildCount
    }

    @Test
    fun discharging_shortAndLongWithScreenTogglesGapsAndVoltageFallback_matchesFullScan() {
        val sizes = listOf(1, 2, 5, 250)
        for (n in sizes) {
            var tsOffset = 0L
            val samples = (0 until n).map { i ->
                if (i > 0) {
                    val gap = if (i % 40 == 0) BatteryMathEngine.MAX_VALID_INTEGRATION_GAP_MS + 30_000L else 5_000L
                    tsOffset += gap
                }
                val screenOn = (i / 7) % 2 == 0
                val nullCurrent = (i % 11 == 0)
                sample(
                    id = (i + 1).toLong(),
                    tsOffsetMs = tsOffset,
                    levelPct = (95 - i / 10).coerceAtLeast(10),
                    powerW = if (screenOn) 2.5 + (i % 5) * 0.4 else 0.35 + (i % 3) * 0.08,
                    currentUa = if (nullCurrent) null else if (screenOn) -(650_000L + (i % 4) * 50_000L) else -90_000L,
                    voltageMv = 4050 - (i % 20) * 5,
                    chargeUah = 4_000_000L - i * 800L,
                    tempTenthsC = 290 + (i % 40),
                    isCharging = false,
                    isScreenOn = screenOn
                )
            }
            val (ckpt, rebuilds) = runStreaming(samples, isCharging = false)
            assertEquals("Discharging must never trigger rebuild", 0, rebuilds)
            val full = BatteryMathEngine.computeSessionPowerBreakdown(samples, isCharging = false)
            val inc = IncrementalBatteryReducer.toBreakdown(ckpt)
            assertBreakdownEquivalent(full, inc)
            assertFalse(IncrementalBatteryReducer.compareWithFullScan(inc, full).hasDrift)
        }
    }

    @Test
    fun charging_100PctTrickleSafetyLimitMidPauseAndLatePeakRamp_matchesFullScan() {
        // Case A: 100% trickle plateau + fast charge ramp early
        val fullTrickle = listOf(
            sample(1, 0L, 95, powerW = 18.0, currentUa = 4_200_000L, voltageMv = 4300, chargeUah = 4_500_000L, isCharging = true, isScreenOn = false),
            sample(2, 10_000L, 98, powerW = 12.0, currentUa = 2_800_000L, voltageMv = 4350, chargeUah = 4_700_000L, isCharging = true, isScreenOn = false),
            sample(3, 20_000L, 100, powerW = 1.2, currentUa = 250_000L, voltageMv = 4400, chargeUah = 4_850_000L, isCharging = true, isScreenOn = false),
            sample(4, 30_000L, 100, powerW = 0.3, currentUa = 50_000L, voltageMv = 4400, chargeUah = 4_852_000L, isCharging = true, isScreenOn = true),
            sample(5, 45_000L, 100, powerW = 0.1, currentUa = 20_000L, voltageMv = 4400, chargeUah = 4_852_500L, isCharging = true, isScreenOn = true)
        )
        val (ckptA, _) = runStreaming(fullTrickle, isCharging = true)
        assertBreakdownEquivalent(
            BatteryMathEngine.computeSessionPowerBreakdown(fullTrickle, isCharging = true),
            IncrementalBatteryReducer.toBreakdown(ckptA)
        )

        // Case B: 85% safety limit mid-session pause (>=180s, gained <15 mAh) followed by resume
        val midPause = listOf(
            sample(1, 0L, 80, powerW = 20.0, currentUa = 4_500_000L, chargeUah = 4_000_000L, isCharging = true),
            sample(2, 20_000L, 85, powerW = 10.0, currentUa = 2_300_000L, chargeUah = 4_100_000L, isCharging = true),
            sample(3, 30_000L, 85, powerW = 0.4, currentUa = 80_000L, chargeUah = 4_100_000L, isCharging = true),
            sample(4, 150_000L, 85, powerW = 0.3, currentUa = 60_000L, chargeUah = 4_102_000L, isCharging = true),
            sample(5, 240_000L, 85, powerW = 0.2, currentUa = 40_000L, chargeUah = 4_104_000L, isCharging = true),
            sample(6, 260_000L, 86, powerW = 14.0, currentUa = 3_100_000L, chargeUah = 4_150_000L, isCharging = true)
        )
        val (ckptB, _) = runStreaming(midPause, isCharging = true)
        assertBreakdownEquivalent(
            BatteryMathEngine.computeSessionPowerBreakdown(midPause, isCharging = true),
            IncrementalBatteryReducer.toBreakdown(ckptB)
        )

        // Case C: Late peak wattage jump AFTER a >=75% low-power sample -> targeted rebuild keeps 100% equivalence
        val latePeak = listOf(
            sample(1, 0L, 78, powerW = 1.0, currentUa = 250_000L, chargeUah = 3_900_000L, isCharging = true),
            sample(2, 10_000L, 78, powerW = 1.2, currentUa = 300_000L, chargeUah = 3_902_000L, isCharging = true),
            sample(3, 20_000L, 79, powerW = 18.0, currentUa = 4_200_000L, chargeUah = 3_940_000L, isCharging = true),
            sample(4, 30_000L, 80, powerW = 1.4, currentUa = 350_000L, chargeUah = 3_942_000L, isCharging = true),
            sample(5, 50_000L, 80, powerW = 0.4, currentUa = 90_000L, chargeUah = 3_943_000L, isCharging = true)
        )
        val (ckptC, rebuildsC) = runStreaming(latePeak, isCharging = true)
        assertTrue("Expected targeted rebuild on late charging peak ramp", rebuildsC >= 1)
        assertBreakdownEquivalent(
            BatteryMathEngine.computeSessionPowerBreakdown(latePeak, isCharging = true),
            IncrementalBatteryReducer.toBreakdown(ckptC)
        )
    }

    @Test
    fun duplicatesOutOfOrderAndAllNullPower_handledSafely() {
        val s1 = sample(1, 0L, 80, powerW = 2.0, isCharging = false)
        val s1Dup = sample(1, 0L, 80, powerW = 2.0, isCharging = false)
        val s2 = sample(2, 10_000L, 79, powerW = 2.5, isCharging = false)
        val sOutOfOrder = sample(3, 5_000L, 80, powerW = 2.2, isCharging = false)

        var ckpt = IncrementalBatteryReducer.emptyCheckpoint(1L, isCharging = false)
        ckpt = (IncrementalBatteryReducer.advance(ckpt, s1) as IncrementalBatteryReducer.StepResult.Updated).checkpoint
        val dupRes = IncrementalBatteryReducer.advance(ckpt, s1Dup)
        assertTrue(dupRes is IncrementalBatteryReducer.StepResult.IgnoredDuplicate)
        assertEquals(1, ckpt.sampleCount)

        ckpt = (IncrementalBatteryReducer.advance(ckpt, s2) as IncrementalBatteryReducer.StepResult.Updated).checkpoint
        val oooRes = IncrementalBatteryReducer.advance(ckpt, sOutOfOrder)
        assertTrue(oooRes is IncrementalBatteryReducer.StepResult.NeedsRebuild)
        assertEquals(
            IncrementalBatteryReducer.RebuildReason.OUT_OF_ORDER,
            (oooRes as IncrementalBatteryReducer.StepResult.NeedsRebuild).reason
        )

        // All-null power samples match full scan fallback cleanly
        val nullSamples = listOf(
            sample(1, 0L, 90, powerW = null, currentUa = null, voltageMv = null, tempTenthsC = 300, isCharging = true),
            sample(2, 10_000L, 91, powerW = null, currentUa = null, voltageMv = null, tempTenthsC = 310, isCharging = true)
        )
        val (nullCkpt, _) = runStreaming(nullSamples, isCharging = true)
        assertBreakdownEquivalent(
            BatteryMathEngine.computeSessionPowerBreakdown(nullSamples, isCharging = true),
            IncrementalBatteryReducer.toBreakdown(nullCkpt)
        )
    }

    @Test
    fun checkpointPersistenceWatermarkMismatchAndRangeInvalidation_workAtomically() = runTest {
        val batteryDao = db.batteryDao()
        val sessionId = batteryDao.insertSession(
            BatterySessionEntity(
                sessionType = SessionTypes.DISCHARGING,
                startTime = baseTs,
                endTime = null,
                localDate = "2025-12-17",
                initialPct = 90,
                finalPct = 90,
                initialChargeMah = 4000.0,
                finalChargeMah = 4000.0,
                deltaMah = 0.0,
                durationMs = 0L,
                activeDurationMs = 0L,
                screenOnMs = 0L,
                screenOffMs = 0L,
                screenOnMah = 0.0,
                screenOffMah = 0.0,
                screenOnEnergyJ = 0.0,
                screenOffEnergyJ = 0.0,
                powerSource = PowerSources.BATTERY,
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
                totalEnergyJ = 0.0,
                avgTempC = 30.0,
                sampleCount = 0,
                isFinalized = false
            )
        )

        val s1Id = batteryDao.insertSample(sample(0L, 0L, 90, powerW = 2.0, sessionId = sessionId))
        val s2Id = batteryDao.insertSample(sample(0L, 10_000L, 89, powerW = 2.4, sessionId = sessionId))
        val stored = batteryDao.getSamplesForSession(sessionId)
        val built = IncrementalBatteryReducer.rebuildFromSamples(sessionId, stored, isCharging = false, nowMs = baseTs + 10_000L)
        batteryDao.upsertCheckpoint(built)

        val loaded = batteryDao.getCheckpointForSession(sessionId)
        val watermark = batteryDao.getSampleWatermarkForSession(sessionId)
        assertTrue(IncrementalBatteryReducer.isCheckpointValidForWatermark(loaded, watermark, isCharging = false))
        assertEquals(2, watermark.sampleCount)
        assertEquals(maxOf(s1Id, s2Id), watermark.maxId)

        // Adding an untracked sample (simulating crash/restore drift) invalidates watermark
        batteryDao.insertSample(sample(0L, 20_000L, 88, powerW = 2.6, sessionId = sessionId))
        val staleWatermark = batteryDao.getSampleWatermarkForSession(sessionId)
        assertFalse(IncrementalBatteryReducer.isCheckpointValidForWatermark(loaded, staleWatermark, isCharging = false))

        // Dirty or wrong-version checkpoints are also rejected
        assertFalse(IncrementalBatteryReducer.isCheckpointValidForWatermark(loaded!!.copy(dirty = true), watermark, false))
        assertFalse(IncrementalBatteryReducer.isCheckpointValidForWatermark(loaded.copy(checkpointVersion = 99), watermark, false))

        // Range delete invalidates matching checkpoints
        batteryDao.deleteCheckpointsCompleteInRange("2025-12-17", "2025-12-17", baseTs - 1_000L, baseTs + 60_000L)
        assertNull(batteryDao.getCheckpointForSession(sessionId))
    }

    @Test
    fun roomMigration7to8_createsCheckpointTableMatchingRoomSchema() {
        val dbName = "migration_7_to_8_test.db"
        context.deleteDatabase(dbName)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(7) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        // Create minimal v7 tables needed to validate migration adds checkpoint table safely
                        db.execSQL("CREATE TABLE IF NOT EXISTS `operation_reports` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, `createdAtMs` INTEGER NOT NULL, `status` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `title` TEXT NOT NULL, `summaryJson` TEXT NOT NULL)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val sqliteDb = helper.writableDatabase
        SupremeOnDatabase.MIGRATION_7_8.migrate(sqliteDb)
        sqliteDb.query("PRAGMA table_info(`battery_session_checkpoints`)").use { cursor ->
            val cols = mutableSetOf<String>()
            while (cursor.moveToNext()) {
                cols.add(cursor.getString(1))
            }
            assertTrue("sessionId" in cols)
            assertTrue("checkpointVersion" in cols)
            assertTrue("activeEnergyJ" in cols)
            assertTrue("pendingRunActive" in cols)
            assertTrue("peakPowerW" in cols)
            assertTrue("updatedAtMs" in cols)
        }
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun performance_incremental2000SampleDischarging_dramaticallyFasterThanFullScan() {
        val n = 2_000
        val samples = (0 until n).map { i ->
            sample(
                id = (i + 1).toLong(),
                tsOffsetMs = i * 2_000L,
                levelPct = (100 - i / 50).coerceAtLeast(20),
                powerW = 1.8 + (i % 7) * 0.25,
                currentUa = -(450_000L + (i % 5) * 40_000L),
                isCharging = false,
                isScreenOn = (i / 15) % 2 == 0
            )
        }

        val fullStartNs = System.nanoTime()
        val window = mutableListOf<RawBatterySampleEntity>()
        var lastFull: ChargingPowerBreakdown? = null
        for (s in samples) {
            window.add(s)
            if (window.size % 10 == 0 || window.size == samples.size) {
                lastFull = BatteryMathEngine.computeSessionPowerBreakdown(window, isCharging = false)
            }
        }
        val fullElapsedMs = (System.nanoTime() - fullStartNs) / 1_000_000.0

        val incStartNs = System.nanoTime()
        var ckpt = IncrementalBatteryReducer.emptyCheckpoint(1L, isCharging = false)
        var lastInc: ChargingPowerBreakdown? = null
        for (s in samples) {
            ckpt = (IncrementalBatteryReducer.advance(ckpt, s, s.timestamp) as IncrementalBatteryReducer.StepResult.Updated).checkpoint
            lastInc = IncrementalBatteryReducer.toBreakdown(ckpt)
        }
        val incElapsedMs = (System.nanoTime() - incStartNs) / 1_000_000.0

        assertBreakdownEquivalent(lastFull!!, lastInc!!)
        assertTrue(
            "Incremental (all $n ticks: ${"%.2f".format(incElapsedMs)}ms) should beat full scan (1/10 ticks: ${"%.2f".format(fullElapsedMs)}ms)",
            incElapsedMs < fullElapsedMs
        )
    }
}
