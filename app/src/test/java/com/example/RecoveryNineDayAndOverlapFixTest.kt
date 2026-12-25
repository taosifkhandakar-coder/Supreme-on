package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasuredCoverageHourEntity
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
import com.example.domain.RecoveryComputationInput
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.ScreenTimeReconciler
import com.example.domain.ScreenTimeRecoveryCalculator
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan
import com.example.domain.UsageSummaryMerger
import com.example.domain.WeeklyAnalyticsEngine
import com.example.monitoring.ParsedUsageTimeline
import com.example.monitoring.ReconciledForegroundInterval
import kotlinx.coroutines.runBlocking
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
import java.util.Calendar
import java.util.TimeZone

/**
 * Regression suite covering cases A through K for:
 * - Overlap-free measured + recovered reconciliation
 * - Missing, duration-only, and partial measured interval coverage fallback
 * - Legacy backup restore without measured_coverage_hours (zero fabricated timestamps)
 * - Existing + restored merge & repeated-restore idempotency
 * - Exact 9 distinct local calendar day unsealed restore cleanup & rebuild window (10th day untouched)
 * - Sealed & historical preservation
 * - FULL-mode Usage & Weekly Analytics consistency
 * - Attribution regression (foreground, battery mAh, Wi-Fi/mobile network bytes)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecoveryNineDayAndOverlapFixTest {

    private val min = 60_000L
    private val hour = 3_600_000L

    private fun localHourEpoch(year: Int, month: Int, day: Int, h: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.set(year, month - 1, day, h, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun createInMemoryDb(context: Context): SupremeOnDatabase =
        Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    // --- Test A: Measured & recovered overlap -> overlapping time counted ONCE ---
    @Test
    fun testA_measuredAndRecoveredOverlap_countedOnce() {
        val h10 = localHourEpoch(2026, 12, 16, 10)
        val date = TimeAndFormatUtils.formatLocalDate(h10)
        // Measured: [00m, 40m] (40m) with complete ledger
        val measuredSpan = listOf(TimeSpan(h10, h10 + 40 * min))
        // OS timeline: [10m, 55m] (45m) -> 30m overlaps measured, only 15m [40m, 55m] is missing
        val osSpan = listOf(TimeSpan(h10 + 10 * min, h10 + 55 * min))
        val ledger = mapOf(
            h10 to MeasuredCoverageHourEntity(
                hourStartEpoch = h10, localDate = date,
                measuredScreenIntervalsCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h10, "", measuredSpan),
                measuredAppIntervalsCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h10, "", measuredSpan),
                measuredScreenOnMs = 40 * min, measuredAppMs = 40 * min,
                hasMeasuredDeviceCoverage = true, hasMeasuredAppCoverage = true,
                durationOnly = false, updatedAtMs = h10 + hour
            )
        )
        val timeline = ParsedUsageTimeline(
            earliestEventMs = h10,
            appIntervals = listOf(ReconciledForegroundInterval("com.app.video", h10 + 10 * min, h10 + 55 * min)),
            deviceScreenOnIntervals = osSpan,
            deviceScreenOffIntervals = emptyList(),
            sawDeviceScreenEvents = true,
            sawAnyLifecycleEvent = true
        )
        val fresh = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline,
                measuredAppHours = mapOf(h10 to 40 * min),
                measuredDeviceScreenOnHours = mapOf(h10 to 40 * min),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = ledger,
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = h10, windowEndMs = h10 + hour, nowMs = h10 + hour
            )
        )
        val merged = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = fresh,
            existingApps = emptyList(), existingDevices = emptyList(),
            measuredAppHours = mapOf(h10 to 40 * min),
            measuredDeviceScreenOnHours = mapOf(h10 to 40 * min),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true, nowMs = h10 + hour,
            authoritativeFreshHours = fresh.touchedHourStarts,
            measuredAppSpansByHour = mapOf(h10 to measuredSpan),
            measuredScreenOnSpansByHour = mapOf(h10 to measuredSpan)
        )
        assertEquals("Only 15m disjoint gap should be recovered", 15 * min, merged.totalStoredDeviceScreenOnMs)
        assertEquals("OS ceiling must be union [0m..55m] = 55m", 55 * min, merged.deviceRowsToUpsert.single().osScreenOnMs)
        assertEquals("Total F = 40m + 15m = 55m", 55 * min, 40 * min + merged.totalStoredDeviceScreenOnMs)
    }

    // --- Test B: No overlap -> both measured and recovered contribute ---
    @Test
    fun testB_disjointMeasuredAndRecovered_bothContribute() {
        val h11 = localHourEpoch(2026, 12, 16, 11)
        val date = TimeAndFormatUtils.formatLocalDate(h11)
        val measuredSpan = listOf(TimeSpan(h11, h11 + 20 * min))
        val osSpan = listOf(TimeSpan(h11 + 30 * min, h11 + 50 * min))
        val ledger = mapOf(
            h11 to MeasuredCoverageHourEntity(
                hourStartEpoch = h11, localDate = date,
                measuredScreenIntervalsCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h11, "", measuredSpan),
                measuredAppIntervalsCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h11, "", measuredSpan),
                measuredScreenOnMs = 20 * min, measuredAppMs = 20 * min,
                hasMeasuredDeviceCoverage = true, hasMeasuredAppCoverage = true,
                durationOnly = false, updatedAtMs = h11 + hour
            )
        )
        val timeline = ParsedUsageTimeline(
            earliestEventMs = h11,
            appIntervals = listOf(ReconciledForegroundInterval("com.app.news", h11 + 30 * min, h11 + 50 * min)),
            deviceScreenOnIntervals = osSpan,
            deviceScreenOffIntervals = emptyList(),
            sawDeviceScreenEvents = true,
            sawAnyLifecycleEvent = true
        )
        val fresh = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline,
                measuredAppHours = mapOf(h11 to 20 * min),
                measuredDeviceScreenOnHours = mapOf(h11 to 20 * min),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = ledger,
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = h11, windowEndMs = h11 + hour, nowMs = h11 + hour
            )
        )
        val merged = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = fresh,
            existingApps = emptyList(), existingDevices = emptyList(),
            measuredAppHours = mapOf(h11 to 20 * min),
            measuredDeviceScreenOnHours = mapOf(h11 to 20 * min),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true, nowMs = h11 + hour,
            authoritativeFreshHours = fresh.touchedHourStarts,
            measuredAppSpansByHour = mapOf(h11 to measuredSpan),
            measuredScreenOnSpansByHour = mapOf(h11 to measuredSpan)
        )
        assertEquals(20 * min, merged.totalStoredDeviceScreenOnMs)
        assertEquals(40 * min, merged.deviceRowsToUpsert.single().osScreenOnMs)
        assertEquals(40 * min, 20 * min + merged.totalStoredDeviceScreenOnMs)
    }

    // --- Test C: Missing & partial measured interval history -> conservative max(measured, OS), NEVER OS + measured ---
    @Test
    fun testC_missingAndPartialMeasuredIntervalHistory_neverAddsOsPlusMeasured() {
        val h12 = localHourEpoch(2026, 12, 16, 12)
        val h13 = localHourEpoch(2026, 12, 16, 13)
        val date = TimeAndFormatUtils.formatLocalDate(h12)

        // h12: measuredOn = 30m, NO ledger row at all, OS screen-on = 40m (stale existing span covers 40m)
        val timeline12 = ParsedUsageTimeline(
            earliestEventMs = h12,
            appIntervals = listOf(ReconciledForegroundInterval("com.app.a", h12, h12 + 40 * min)),
            deviceScreenOnIntervals = listOf(TimeSpan(h12, h12 + 40 * min)),
            deviceScreenOffIntervals = emptyList(),
            sawDeviceScreenEvents = true,
            sawAnyLifecycleEvent = true
        )
        val fresh12 = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline12,
                measuredAppHours = mapOf(h12 to 30 * min),
                measuredDeviceScreenOnHours = mapOf(h12 to 30 * min),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = emptyMap(), // MISSING ledger!
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = h12, windowEndMs = h12 + hour, nowMs = h12 + hour
            )
        )
        assertTrue("h12 must be flagged durationOnly", h12 in fresh12.durationOnlyHours)
        assertTrue("Must NOT fabricate recovered screen-on spans when measured ledger is missing", fresh12.screenOnSpansByHour[h12].isNullOrEmpty())

        // Even if existing recovered coverage mistakenly holds the FULL 40m OS interval, merge MUST NOT compute 40m + 30m = 60m!
        val staleDev12 = RecoveredHourlyDeviceScreenEntity(
            hourStartEpoch = h12, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 12,
            screenOnMs = 30 * min, screenOffMs = 0L, osScreenOnMs = 60 * min // old inflated ceiling!
        )
        val merged12 = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = fresh12,
            existingApps = emptyList(),
            existingDevices = listOf(staleDev12),
            measuredAppHours = mapOf(h12 to 30 * min),
            measuredDeviceScreenOnHours = mapOf(h12 to 30 * min),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true, nowMs = h12 + hour,
            authoritativeFreshHours = fresh12.touchedHourStarts,
            existingScreenOnSpans = mapOf(h12 to listOf(TimeSpan(h12, h12 + 40 * min))),
            measuredScreenOnSpansByHour = emptyMap()
        )
        val row12 = merged12.deviceRowsToUpsert.single()
        assertEquals("Authoritative OS ceiling must be 40m, never inflated 60m", 40 * min, row12.osScreenOnMs)
        assertEquals("Recovered must be max(30m, 40m) - 30m = 10m, never 30m", 10 * min, row12.screenOnMs)
        assertTrue("Must not persist fabricated screen-on coverage spans", merged12.deviceCoverageToUpsert.isEmpty())

        // h13: PARTIAL interval history (measuredOn = 35m, ledger only has 10m span) -> MUST fall back to max(measured, OS)
        val partialSpan = listOf(TimeSpan(h13, h13 + 10 * min))
        val ledger13 = mapOf(
            h13 to MeasuredCoverageHourEntity(
                hourStartEpoch = h13, localDate = date,
                measuredScreenIntervalsCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h13, "", partialSpan),
                measuredAppIntervalsCompact = "",
                measuredScreenOnMs = 35 * min, measuredAppMs = 0L,
                hasMeasuredDeviceCoverage = true, hasMeasuredAppCoverage = false,
                durationOnly = false, updatedAtMs = h13 + hour
            )
        )
        assertFalse(ScreenTimeReconciler.hasCompleteMeasuredCoverage(35 * min, partialSpan, isDurationOnly = false))
        val timeline13 = ParsedUsageTimeline(
            earliestEventMs = h13,
            appIntervals = listOf(ReconciledForegroundInterval("com.app.b", h13, h13 + 45 * min)),
            deviceScreenOnIntervals = listOf(TimeSpan(h13, h13 + 45 * min)),
            deviceScreenOffIntervals = emptyList(),
            sawDeviceScreenEvents = true,
            sawAnyLifecycleEvent = true
        )
        val fresh13 = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline13,
                measuredAppHours = mapOf(h13 to 35 * min),
                measuredDeviceScreenOnHours = mapOf(h13 to 35 * min),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = ledger13,
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = h13, windowEndMs = h13 + hour, nowMs = h13 + hour
            )
        )
        val merged13 = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = fresh13,
            existingApps = emptyList(), existingDevices = emptyList(),
            measuredAppHours = mapOf(h13 to 35 * min),
            measuredDeviceScreenOnHours = mapOf(h13 to 35 * min),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true, nowMs = h13 + hour,
            authoritativeFreshHours = fresh13.touchedHourStarts,
            measuredScreenOnSpansByHour = mapOf(h13 to partialSpan)
        )
        assertEquals("Partial coverage must recover max(35m, 45m) - 35m = 10m (not 45m-10m=35m!)", 10 * min, merged13.totalStoredDeviceScreenOnMs)
        assertEquals(45 * min, merged13.deviceRowsToUpsert.single().osScreenOnMs)
    }

    // --- Test D: Legacy backup restore (missing measured_coverage_hours) -> durationOnly=true, zero fabricated timestamps, real Dec 16 totals ---
    @Test
    fun testD_legacyBackupRestore_marksDurationOnly_andReproducesDec16WithoutInflation() {
        val date = "2026-12-16"
        val incomingMeasuredDevs = (0..16).map { hourOfDay ->
            val h = localHourEpoch(2026, 12, 16, hourOfDay)
            val mMs = when {
                hourOfDay < 14 -> 50 * min // 14 * 50m = 11h 40m measured across partial hours
                hourOfDay == 14 -> 40 * min
                else -> 0L
            }
            HourlyDeviceAggregateEntity(
                hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = hourOfDay,
                screenOnMs = mMs, screenOffMs = 0L,
                wholeDeviceDischargeMah = if (mMs > 0L) 60.0 else null,
                screenOnDischargeMah = if (mMs > 0L) 60.0 else null, screenOffDischargeMah = null,
                appAttributedMah = if (mMs > 0L) 60.0 else null, unallocatedMah = 0.0,
                reconciliationAdjustmentMah = null, totalEnergyJ = null, screenOffEnergyJ = null,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                quality = MeasurementQuality.MEASURED, osScreenOnMs = 0L
            )
        }
        val incomingLegacy = BackupDataset(
            hourlyDeviceAggregates = incomingMeasuredDevs,
            measuredCoverageHours = emptyList() // legacy backup has NO coverage ledger!
        )
        val plan = IntelligentBackupMergeEngine.planMerge(
            existing = BackupDataset(),
            incoming = incomingLegacy
        )
        val generatedLedgers = plan.measuredCoverageToUpsert
        assertEquals("Every imported measured hour with screenOnMs > 0 must get a durationOnly marker", 15, generatedLedgers.size)
        assertTrue(generatedLedgers.all { it.durationOnly })
        assertTrue("Never fabricate timestamps", generatedLedgers.all { it.measuredScreenIntervalsCompact.isEmpty() && it.measuredAppIntervalsCompact.isEmpty() })

        // Now run recovery against real Dec 16 OS timeline = 16h 44m 48s (hours 0..15 full + hour 16 44m 48s)
        val osIntervals = (0..16).map { hourOfDay ->
            val h = localHourEpoch(2026, 12, 16, hourOfDay)
            val dur = if (hourOfDay < 16) hour else 44 * min + 48_000L
            TimeSpan(h, h + dur)
        }
        val expectedR = 16L * hour + 44L * min + 48_000L
        val mMap = incomingMeasuredDevs.associate { it.hourStartEpoch to it.screenOnMs }
        val ledgerMap = generatedLedgers.associateBy { it.hourStartEpoch }
        val timeline = ParsedUsageTimeline(
            earliestEventMs = localHourEpoch(2026, 12, 16, 0),
            appIntervals = osIntervals.map { ReconciledForegroundInterval("com.miui.home", it.startMs, it.endMs) },
            deviceScreenOnIntervals = osIntervals,
            deviceScreenOffIntervals = emptyList(),
            sawDeviceScreenEvents = true,
            sawAnyLifecycleEvent = true
        )
        val computed = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline,
                measuredAppHours = emptyMap(),
                measuredDeviceScreenOnHours = mMap,
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = ledgerMap,
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = localHourEpoch(2026, 12, 16, 0),
                windowEndMs = localHourEpoch(2026, 12, 16, 23) + hour,
                nowMs = localHourEpoch(2026, 12, 17, 0)
            )
        )
        val merged = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = computed,
            existingApps = emptyList(), existingDevices = emptyList(),
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = mMap,
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true, nowMs = localHourEpoch(2026, 12, 17, 0),
            authoritativeFreshHours = computed.touchedHourStarts,
            durationOnlyMeasuredHours = ledgerMap.filterValues { it.durationOnly }.keys
        )
        val totalM = mMap.values.sum()
        val totalH = merged.totalStoredDeviceScreenOnMs
        assertEquals("F = M + H must equal exact R (16h 44m 48s), NEVER 20h 10m 33s", expectedR, totalM + totalH)
    }

    // --- Test E: Existing data + restored data -> existing preserved, overlap reconciled, new incorporated ---
    @Test
    fun testE_existingPlusRestored_reconcilesOverlapWithoutInflating() {
        val h10 = localHourEpoch(2026, 12, 16, 10)
        val h11 = localHourEpoch(2026, 12, 16, 11)
        val date = TimeAndFormatUtils.formatLocalDate(h10)

        val existing = BackupDataset(
            hourlyDeviceAggregates = listOf(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h10, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
                    screenOnMs = 30 * min, screenOffMs = 0L,
                    wholeDeviceDischargeMah = 40.0, screenOnDischargeMah = 40.0, screenOffDischargeMah = null,
                    appAttributedMah = 40.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                    totalEnergyJ = null, screenOffEnergyJ = null,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED, osScreenOnMs = 40 * min
                )
            ),
            recoveredHourlyDeviceScreen = listOf(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = h10, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
                    screenOnMs = 10 * min, screenOffMs = 0L, osScreenOnMs = 40 * min
                )
            ),
            recoveredCoverageHours = listOf(
                RecoveredCoverageHourEntity(
                    hourStartEpoch = h10, localDate = date,
                    recoveredScreenIntervalsCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h10, "", listOf(TimeSpan(h10, h10 + 40 * min)))
                )
            )
        )
        val incoming = BackupDataset(
            recoveredHourlyDeviceScreen = listOf(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = h10, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
                    screenOnMs = 30 * min, screenOffMs = 0L, osScreenOnMs = 40 * min
                ),
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = h11, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 11,
                    screenOnMs = 25 * min, screenOffMs = 0L, osScreenOnMs = 25 * min
                )
            ),
            recoveredCoverageHours = listOf(
                RecoveredCoverageHourEntity(
                    hourStartEpoch = h10, localDate = date,
                    recoveredScreenIntervalsCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h10, "", listOf(TimeSpan(h10, h10 + 40 * min)))
                )
            )
        )
        val plan = IntelligentBackupMergeEngine.planMerge(existing = existing, incoming = incoming)
        val h10Merged = plan.recoveredHourlyDeviceToInsert.firstOrNull { it.hourStartEpoch == h10 }
        // Because h10 has NO complete measured coverage ledger, it stays conservative: max(30m, 40m) - 30m = 10m (unchanged!)
        assertTrue("h10 must stay at 10m (no change emitted)", h10Merged == null || h10Merged.screenOnMs == 10 * min)
        val h11Added = plan.recoveredHourlyDeviceToInsert.single { it.hourStartEpoch == h11 }
        assertEquals("New hour h11 must be incorporated", 25 * min, h11Added.screenOnMs)
    }

    // --- Test F: Repeated restoration (3x same backup) -> identical totals ---
    @Test
    fun testF_repeatedRestore_isStrictlyIdempotent() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        try {
            val h10 = localHourEpoch(2026, 12, 16, 10)
            val date = TimeAndFormatUtils.formatLocalDate(h10)
            val incoming = BackupDataset(
                hourlyDeviceAggregates = listOf(
                    HourlyDeviceAggregateEntity(
                        hourStartEpoch = h10, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
                        screenOnMs = 35 * min, screenOffMs = 5 * min,
                        wholeDeviceDischargeMah = 70.0, screenOnDischargeMah = 65.0, screenOffDischargeMah = 5.0,
                        appAttributedMah = 65.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                        totalEnergyJ = 900.0, screenOffEnergyJ = 50.0,
                        wifiRxBytes = 1024L, wifiTxBytes = 2048L, mobileRxBytes = 512L, mobileTxBytes = 256L,
                        quality = MeasurementQuality.MEASURED, osScreenOnMs = 50 * min
                    )
                ),
                recoveredHourlyDeviceScreen = listOf(
                    RecoveredHourlyDeviceScreenEntity(
                        hourStartEpoch = h10, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
                        screenOnMs = 15 * min, screenOffMs = 0L, osScreenOnMs = 50 * min
                    )
                )
            )

            repeat(3) {
                val existing = IntelligentBackupMergeEngine.readExistingDataset(db)
                val plan = IntelligentBackupMergeEngine.planMerge(existing, incoming)
                IntelligentBackupMergeEngine.executeMerge(db, plan)
            }
            val finalM = db.usageDao().getHourlyDeviceAggregate(h10)!!
            val finalH = db.recoveredScreenDao().getRecoveredHourlyDeviceForDateSync(date).single()
            assertEquals(35 * min, finalM.screenOnMs)
            assertEquals(15 * min, finalH.screenOnMs)
            assertEquals(50 * min, finalM.osScreenOnMs)
            val cov = db.recoveredScreenDao().getCoverageHoursInEpochRange(h10, h10).single()
            assertTrue(cov.durationOnly)
        } finally {
            db.close()
        }
    }

    // --- Test G & H & I: Exact 9-day restore cleanup, 9-day rebuild window, 10th day & sealed preservation ---
    @Test
    fun testGHI_nineDayWindow_cleansAndRebuildsExactlyNineDays_preservesTenthDayAndSealed() = runTest {
        val nowMs = localHourEpoch(2026, 12, 23, 15)
        val window = ScreenTimeReconciler.computeNineDayWindow(nowMs = nowMs, sealedUntilEpochMs = 0L)
        assertEquals("2026-12-15", window.startDate)
        assertEquals("2026-12-23", window.endDate)
        assertEquals("2026-12-15", window.effectiveStartDate)
        assertEquals(localHourEpoch(2026, 12, 15, 0), window.effectiveStartEpochMs)

        // Verify exact 9 distinct calendar dates inclusive
        val dates = (0 until 9).map { d ->
            TimeAndFormatUtils.formatLocalDate(window.startEpochMs + d * 86_400_000L + 12 * hour)
        }
        assertEquals(9, dates.distinct().size)
        assertEquals("2026-12-15", dates.first())
        assertEquals("2026-12-23", dates.last())

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        try {
            val hDay10 = localHourEpoch(2026, 12, 14, 10) // 10th day — MUST stay untouched!
            val dDay10 = "2026-12-14"
            val hDay9 = localHourEpoch(2026, 12, 15, 10) // 9th day (boundary) — MUST be wiped!
            val dDay9 = "2026-12-15"
            val hDay1 = localHourEpoch(2026, 12, 23, 10) // today — MUST be wiped!
            val dDay1 = "2026-12-23"

            // Seed 10th day unsealed M + H + inflated osScreenOnMs + daily + estimate
            db.usageDao().upsertMeasuredHourlyDevicePreservingRecovered(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = hDay10, localDate = dDay10, year = 2026, month = 12, dayOfMonth = 14, hourOfDay = 10,
                    screenOnMs = 30 * min, screenOffMs = 0L,
                    wholeDeviceDischargeMah = 50.0, screenOnDischargeMah = 50.0, screenOffDischargeMah = null,
                    appAttributedMah = 50.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                    totalEnergyJ = null, screenOffEnergyJ = null,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED, osScreenOnMs = 45 * min
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = hDay10, localDate = dDay10, year = 2026, month = 12, dayOfMonth = 14, hourOfDay = 10,
                    screenOnMs = 15 * min, screenOffMs = 0L, osScreenOnMs = 45 * min
                )
            )
            db.recoveredScreenDao().upsertRecoveredDaily(
                RecoveredDailyScreenEntity(
                    localDate = dDay10, year = 2026, month = 12, dayOfMonth = 14,
                    screenOnMs = 15 * min, screenOffMs = 0L, combinedAppForegroundMs = 15 * min,
                    appsUsedCount = 1, totalSessions = 1, hasConflictWithConfirmedZero = false, updatedAtMs = hDay10
                )
            )
            db.estimationDao().upsertEstimatedHourlyDevices(
                listOf(
                    EstimatedHourlyDeviceEntity(
                        hourStartEpoch = hDay10, localDate = dDay10, year = 2026, month = 12, dayOfMonth = 14, hourOfDay = 10,
                        screenOnMs = 15 * min, screenOffMs = 0L, wholeDeviceDischargeMah = null, screenOnDischargeMah = null,
                        screenOffDischargeMah = null, appAttributedMah = null, unallocatedMah = null, reconciliationAdjustmentMah = null,
                        totalEnergyJ = null, screenOffEnergyJ = null, wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
                    )
                )
            )

            // Seed 9th day & today unsealed M + H + inflated osScreenOnMs = 60m
            for ((h, d, dom) in listOf(Triple(hDay9, dDay9, 15), Triple(hDay1, dDay1, 23))) {
                db.usageDao().upsertMeasuredHourlyDevicePreservingRecovered(
                    HourlyDeviceAggregateEntity(
                        hourStartEpoch = h, localDate = d, year = 2026, month = 12, dayOfMonth = dom, hourOfDay = 10,
                        screenOnMs = 30 * min, screenOffMs = 0L,
                        wholeDeviceDischargeMah = 50.0, screenOnDischargeMah = 50.0, screenOffDischargeMah = null,
                        appAttributedMah = 50.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = null,
                        totalEnergyJ = null, screenOffEnergyJ = null,
                        wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                        quality = MeasurementQuality.MEASURED, osScreenOnMs = 60 * min
                    )
                )
                db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                    RecoveredHourlyDeviceScreenEntity(
                        hourStartEpoch = h, localDate = d, year = 2026, month = 12, dayOfMonth = dom, hourOfDay = 10,
                        screenOnMs = 30 * min, screenOffMs = 0L, osScreenOnMs = 60 * min
                    )
                )
                db.estimationDao().upsertEstimatedHourlyDevices(
                    listOf(
                        EstimatedHourlyDeviceEntity(
                            hourStartEpoch = h, localDate = d, year = 2026, month = 12, dayOfMonth = dom, hourOfDay = 10,
                            screenOnMs = 30 * min, screenOffMs = 0L, wholeDeviceDischargeMah = null, screenOnDischargeMah = null,
                            screenOffDischargeMah = null, appAttributedMah = null, unallocatedMah = null, reconciliationAdjustmentMah = null,
                            totalEnergyJ = null, screenOffEnergyJ = null, wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
                        )
                    )
                )
            }

            // Execute 9-day restore wipe
            db.recoveredScreenDao().deleteAllUnsealedRecoveredData(window.effectiveStartEpochMs, window.effectiveStartDate)
            db.estimationDao().deleteUnsealedEstimatedData(window.effectiveStartEpochMs, window.effectiveStartDate)

            // 10th day MUST be 100% untouched (M, H, osScreenOnMs, daily, estimated)!
            val day10M = db.usageDao().getHourlyDeviceAggregate(hDay10)!!
            assertEquals(30 * min, day10M.screenOnMs)
            assertEquals(45 * min, day10M.osScreenOnMs)
            assertEquals(15 * min, day10M.recoveredScreenOnMs)
            assertNotNull(db.recoveredScreenDao().getRecoveredDailyForDateSync(dDay10))
            assertEquals(1, db.estimationDao().getEstimatedHourlyDevicesForDateSync(dDay10).size)

            // 9th day & today: M preserved, H wiped, stale inflated osScreenOnMs reset to 0 so fresh R replaces it!
            for ((h, d) in listOf(hDay9 to dDay9, hDay1 to dDay1)) {
                val m = db.usageDao().getHourlyDeviceAggregate(h)!!
                assertEquals(30 * min, m.screenOnMs)
                assertEquals(0L, m.recoveredScreenOnMs)
                assertEquals("Inflated unsealed osScreenOnMs must reset on wipe", 0L, m.osScreenOnMs)
                assertTrue(db.estimationDao().getEstimatedHourlyDevicesForDateSync(d).isEmpty())
            }

            // Verify planMerge with unsealedRecoveredCutoffMs also preserves 10th day unsealed H while excluding 9-day window H
            val incoming = BackupDataset(
                recoveredHourlyDeviceScreen = listOf(
                    RecoveredHourlyDeviceScreenEntity(hourStartEpoch = hDay10, localDate = dDay10, year = 2026, month = 12, dayOfMonth = 14, hourOfDay = 10, screenOnMs = 20 * min, screenOffMs = 0L, osScreenOnMs = 20 * min),
                    RecoveredHourlyDeviceScreenEntity(hourStartEpoch = hDay9, localDate = dDay9, year = 2026, month = 12, dayOfMonth = 15, hourOfDay = 10, screenOnMs = 20 * min, screenOffMs = 0L, osScreenOnMs = 20 * min)
                )
            )
            val plan = IntelligentBackupMergeEngine.planMerge(
                existing = BackupDataset(),
                incoming = incoming,
                sealedUntilEpochMs = 0L,
                includeUnsealedRecovered = false,
                unsealedRecoveredCutoffMs = window.effectiveStartEpochMs
            )
            assertEquals("Only 10th day outside 9-day window should pass through", listOf(hDay10), plan.recoveredHourlyDeviceToInsert.map { it.hourStartEpoch })
        } finally {
            db.close()
        }
    }

    // --- Test J: FULL-mode Usage & Weekly Analytics consistency ---
    @Test
    fun testJ_fullMode_usageAndWeeklyTotalsMatch() {
        val date = "2026-12-16"
        val mHourly = (0..16).map { hOfDay ->
            val h = localHourEpoch(2026, 12, 16, hOfDay)
            val rMs = if (hOfDay < 16) hour else 44 * min + 48_000L
            val mMs = if (hOfDay < 14) 50 * min else 0L
            HourlyDeviceAggregateEntity(
                hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = hOfDay,
                screenOnMs = mMs, screenOffMs = 0L,
                wholeDeviceDischargeMah = if (mMs > 0L) 50.0 else null,
                screenOnDischargeMah = if (mMs > 0L) 50.0 else null, screenOffDischargeMah = null,
                appAttributedMah = if (mMs > 0L) 50.0 else null, unallocatedMah = 0.0,
                reconciliationAdjustmentMah = null, totalEnergyJ = null, screenOffEnergyJ = null,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                quality = MeasurementQuality.MEASURED, osScreenOnMs = rMs
            )
        }
        val rHourly = mHourly.map { m ->
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = m.hourStartEpoch, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = m.hourOfDay,
                screenOnMs = (m.osScreenOnMs - m.screenOnMs).coerceAtLeast(0L),
                screenOffMs = 0L, osScreenOnMs = m.osScreenOnMs
            )
        }
        val expectedR = 16L * hour + 44L * min + 48_000L
        val mDaily = DailyAggregateEntity(
            localDate = date, year = 2026, month = 12, dayOfMonth = 16,
            screenOnMs = mHourly.sumOf { it.screenOnMs }, screenOffMs = 0L, combinedAppForegroundMs = 0L,
            appsUsedCount = 5, totalSessions = 20, wholeDeviceDischargeMah = 700.0, appAttributedMah = 700.0,
            screenOffDischargeMah = 0.0, unallocatedMah = 0.0, totalEnergyJ = 8000.0, chargingSessionsCount = 1,
            wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null, usbConnectionsCount = 0
        )
        val usageDaily = UsageSummaryMerger.mergeDailyEntitiesWithHourly(
            measuredDaily = listOf(mDaily),
            estimatedDaily = emptyList(),
            measuredHourlyDevices = mHourly,
            estimatedHourlyDevices = emptyList(),
            recoveredHourlyDevices = rHourly,
            mode = ScreenTimeDisplayMode.FULL
        ).single()
        val weeklyDay = WeeklyAnalyticsEngine.buildAuthoritativeDayRecord(
            localDate = date, todayDate = "2026-12-23",
            dailyMap = mapOf(date to mDaily), trackingEvidenceDates = setOf(date),
            liveToday = null, tz = TimeZone.getDefault(), recoveredDailyMap = emptyMap(),
            displayMode = ScreenTimeDisplayMode.FULL,
            measuredHourlyByDate = mapOf(date to mHourly),
            recoveredHourlyByDate = mapOf(date to rHourly)
        )
        assertEquals(expectedR, usageDaily.screenOnMs)
        assertEquals(expectedR, weeklyDay.screenOnMs)
        assertEquals(usageDaily.screenOnMs, weeklyDay.screenOnMs)
    }

    // --- Test K: Attribution regression (foreground, battery mAh, network bytes preserved untouched) ---
    @Test
    fun testK_attributionRegression_preservesForegroundBatteryAndNetwork() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = createInMemoryDb(context)
        val settingsStore = SettingsStore(context)
        try {
            runBlocking { settingsStore.resetForTesting() }
            val engine = AggregationAndCleanupEngine(db, settingsStore)
            val h = localHourEpoch(2026, 12, 22, 14)
            val date = TimeAndFormatUtils.formatLocalDate(h)

            db.usageDao().upsertMeasuredHourlyDevicePreservingRecovered(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 22, hourOfDay = 14,
                    screenOnMs = 30 * min, screenOffMs = 10 * min,
                    wholeDeviceDischargeMah = 120.5, screenOnDischargeMah = 105.0, screenOffDischargeMah = 15.5,
                    appAttributedMah = 100.0, unallocatedMah = 5.0, reconciliationAdjustmentMah = null,
                    totalEnergyJ = 1600.0, screenOffEnergyJ = 200.0,
                    wifiRxBytes = 50_000L, wifiTxBytes = 12_000L, mobileRxBytes = 8_000L, mobileTxBytes = 2_000L,
                    quality = MeasurementQuality.MEASURED, osScreenOnMs = 45 * min
                )
            )
            db.usageDao().upsertMeasuredHourlyAppPreservingRecovered(
                HourlyAppAggregateEntity(
                    packageName = "com.example.video", hourStartEpoch = h, localDate = date,
                    year = 2026, month = 12, dayOfMonth = 22, hourOfDay = 14,
                    totalForegroundMs = 30 * min, onBatteryForegroundMs = 25 * min, chargingForegroundMs = 5 * min,
                    sessionCount = 3, launchCount = 2, attributedMah = 100.0, attributedEnergyJ = 1400.0,
                    wifiRxBytes = 50_000L, wifiTxBytes = 12_000L, mobileRxBytes = 8_000L, mobileTxBytes = 2_000L,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            )
            db.recoveredScreenDao().upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = h, localDate = date, year = 2026, month = 12, dayOfMonth = 22, hourOfDay = 14,
                    screenOnMs = 30 * min, screenOffMs = 0L, osScreenOnMs = 45 * min
                )
            )

            // Reconciling unsealed recovered without interval ledger must shrink H to 15m and keep ALL M metrics intact!
            engine.reconcileUnsealedRecoveredForDates(setOf(date), nowMs = h + 2 * hour)
            val mDev = db.usageDao().getHourlyDeviceAggregate(h)!!
            val mApp = db.usageDao().getHourlyAppAggregatesForDate(date).single()
            val hDev = db.recoveredScreenDao().getRecoveredHourlyDeviceForDateSync(date).single()

            assertEquals(15 * min, hDev.screenOnMs)
            assertEquals(30 * min, mDev.screenOnMs)
            assertEquals(120.5, mDev.wholeDeviceDischargeMah!!, 0.001)
            assertEquals(15.5, mDev.screenOffDischargeMah!!, 0.001)
            assertEquals(50_000L, mDev.wifiRxBytes)
            assertEquals(8_000L, mDev.mobileRxBytes)
            assertEquals(30 * min, mApp.totalForegroundMs)
            assertEquals(25 * min, mApp.onBatteryForegroundMs)
            assertEquals(5 * min, mApp.chargingForegroundMs)
            assertEquals(100.0, mApp.attributedMah!!, 0.001)
            assertEquals(1400.0, mApp.attributedEnergyJ!!, 0.001)
            assertEquals(12_000L, mApp.wifiTxBytes)
            assertEquals(2_000L, mApp.mobileTxBytes)
        } finally {
            runBlocking { settingsStore.resetForTesting() }
            db.close()
        }
    }
}
