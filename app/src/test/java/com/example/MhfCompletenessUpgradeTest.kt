package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDailyRecordRow
import com.example.data.db.AppUsageSummaryRow
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.EstimatedTrueBatteryAppEntity
import com.example.data.db.EstimatedTrueBatteryDeviceEntity
import com.example.data.db.EstimationSourceTiers
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.BackupDataset
import com.example.domain.EffectiveAppUsageSummary
import com.example.domain.EstimationBaselineInput
import com.example.domain.EstimationEngine
import com.example.domain.IntelligentBackupMergeEngine
import com.example.domain.OsNetworkHourBytes
import com.example.domain.OsNetworkHourSnapshot
import com.example.domain.RecoveryComputationInput
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.ScreenTimeReconciler
import com.example.domain.ScreenTimeRecoveryCalculator
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan
import com.example.domain.UsageSummaryMerger
import com.example.monitoring.RawUsageEventRecord
import com.example.monitoring.UsageEventTimelineParser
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
class MhfCompletenessUpgradeTest {

    private lateinit var context: Context
    private lateinit var db: SupremeOnDatabase
    private lateinit var settingsStore: SettingsStore
    private lateinit var engine: AggregationAndCleanupEngine
    private val oneHourMs = 3_600_000L
    private val oneDayMs = 24L * oneHourMs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsStore(context)
        engine = AggregationAndCleanupEngine(db, settingsStore)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun localHourEpoch(year: Int, month: Int, day: Int, hour: Int, tz: TimeZone = TimeZone.getDefault()): Long {
        return Calendar.getInstance(tz).apply {
            set(year, month - 1, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun measuredAppRow(
        pkg: String,
        hourStart: Long,
        fgMs: Long,
        mah: Double? = 20.0,
        energyJ: Double? = 277.2,
        wifiRx: Long? = null,
        wifiTx: Long? = null,
        mobileRx: Long? = null,
        mobileTx: Long? = null
    ): HourlyAppAggregateEntity {
        val cal = Calendar.getInstance().apply { timeInMillis = hourStart }
        return HourlyAppAggregateEntity(
            packageName = pkg,
            hourStartEpoch = hourStart,
            localDate = TimeAndFormatUtils.formatLocalDate(hourStart),
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            totalForegroundMs = fgMs,
            onBatteryForegroundMs = fgMs,
            chargingForegroundMs = 0L,
            sessionCount = 1,
            launchCount = 1,
            attributedMah = mah,
            attributedEnergyJ = energyJ,
            wifiRxBytes = wifiRx,
            wifiTxBytes = wifiTx,
            mobileRxBytes = mobileRx,
            mobileTxBytes = mobileTx,
            measurementQuality = MeasurementQuality.MEASURED
        )
    }

    private fun measuredDevRow(
        hourStart: Long,
        screenOnMs: Long,
        screenOffMs: Long = (oneHourMs - screenOnMs).coerceAtLeast(0L),
        wholeMah: Double? = 200.0,
        screenOnMah: Double? = 180.0,
        screenOffMah: Double? = 20.0,
        totalEnergyJ: Double? = 2772.0,
        wifiRx: Long? = null,
        wifiTx: Long? = null,
        mobileRx: Long? = null,
        mobileTx: Long? = null
    ): HourlyDeviceAggregateEntity {
        val cal = Calendar.getInstance().apply { timeInMillis = hourStart }
        return HourlyDeviceAggregateEntity(
            hourStartEpoch = hourStart,
            localDate = TimeAndFormatUtils.formatLocalDate(hourStart),
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            screenOnMs = screenOnMs,
            screenOffMs = screenOffMs,
            wholeDeviceDischargeMah = wholeMah,
            screenOnDischargeMah = screenOnMah,
            screenOffDischargeMah = screenOffMah,
            appAttributedMah = screenOnMah,
            unallocatedMah = 0.0,
            reconciliationAdjustmentMah = 0.0,
            totalEnergyJ = totalEnergyJ,
            screenOffEnergyJ = if (screenOffMah != null) screenOffMah * 13.86 else null,
            wifiRxBytes = wifiRx,
            wifiTxBytes = wifiTx,
            mobileRxBytes = mobileRx,
            mobileTxBytes = mobileTx,
            quality = MeasurementQuality.MEASURED
        )
    }

    private fun baselineProfiles(baseHour: Long) = EstimationEngine.computeProfiles(
        EstimationBaselineInput(
            measuredHourlyApps = listOf(
                measuredAppRow("com.video.app", baseHour, 60 * 60_000L, mah = 300.0, energyJ = 4158.0)
            ),
            measuredHourlyDevices = listOf(
                measuredDevRow(baseHour, screenOnMs = 60 * 60_000L, wholeMah = 350.0, screenOnMah = 350.0, screenOffMah = 0.0)
            ),
            measuredTrueBatteryApps = emptyList(),
            measuredTrueBatteryDevices = emptyList(),
            capacityMahUsed = 5000.0,
            nowMs = baseHour + oneDayMs
        )
    )

    // 1. Measured device screen-on 100% of hour, missing app attribution
    @Test
    fun scenario1_fullMeasuredDeviceScreenOn_recoversAndEstimatesMissingAppWithoutDuplicatingDeviceMah() {
        val hBase = localHourEpoch(2026, 12, 15, 9)
        val hTarget = localHourEpoch(2026, 12, 16, 10)
        val ledger = MeasuredCoverageHourEntity(
            hourStartEpoch = hTarget,
            localDate = TimeAndFormatUtils.formatLocalDate(hTarget),
            measuredScreenIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(hTarget, listOf(TimeSpan(hTarget, hTarget + oneHourMs))),
            measuredAppIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(hTarget, listOf(TimeSpan(hTarget, hTarget + 10 * 60_000L))),
            measuredScreenOnMs = oneHourMs,
            measuredAppMs = 10 * 60_000L,
            hasMeasuredDeviceCoverage = true,
            hasMeasuredAppCoverage = true,
            updatedAtMs = hTarget
        )
        val timeline = UsageEventTimelineParser.parse(
            events = listOf(
                RawUsageEventRecord(hTarget, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                RawUsageEventRecord(hTarget + 10 * 60_000L, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.video.app", "Main"),
                RawUsageEventRecord(hTarget + 30 * 60_000L, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.video.app", "Main"),
                RawUsageEventRecord(hTarget + oneHourMs, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android")
            ),
            windowStartMs = hTarget,
            windowEndMs = hTarget + oneHourMs,
            sdkInt = 34
        )
        val computed = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline,
                measuredAppHours = mapOf(hTarget to 10 * 60_000L),
                measuredDeviceScreenOnHours = mapOf(hTarget to oneHourMs),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = mapOf(hTarget to ledger),
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = hTarget,
                windowEndMs = hTarget + oneHourMs,
                nowMs = hTarget + oneHourMs
            )
        )
        val recApp = computed.hourlyAppRows.firstOrNull { it.packageName == "com.video.app" && it.hourStartEpoch == hTarget }
        assertNotNull(recApp)
        assertEquals(20 * 60_000L, recApp!!.totalForegroundMs)

        // Merge with existing recovered must retain the 20m recovered app row inside 60m measured screen-on
        val merged = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = computed,
            existingApps = emptyList(),
            existingDevices = emptyList(),
            measuredAppHours = mapOf(hTarget to 10 * 60_000L),
            measuredDeviceScreenOnHours = mapOf(hTarget to oneHourMs),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = hTarget + oneHourMs,
            authoritativeFreshHours = setOf(hTarget)
        )
        val mergedApp = merged.appRowsToUpsert.firstOrNull { it.packageName == "com.video.app" }
        assertNotNull(mergedApp)
        assertEquals(20 * 60_000L, mergedApp!!.totalForegroundMs)

        // Estimate must produce non-zero app mAh/J without emitting duplicate device discharge
        val est = EstimationEngine.estimateRecoveredHours(
            profileSet = baselineProfiles(hBase),
            recoveredApps = merged.appRowsToUpsert,
            recoveredDevices = merged.deviceRowsToUpsert,
            measuredHourEpochs = emptySet(),
            measuredDeviceOnByHour = mapOf(hTarget to oneHourMs),
            measuredAppSumByHour = mapOf(hTarget to 10 * 60_000L),
            nowMs = hTarget + oneHourMs
        )
        val estApp = est.appRows.firstOrNull { it.packageName == "com.video.app" && it.hourStartEpoch == hTarget }
        assertNotNull(estApp)
        assertTrue((estApp!!.attributedMah ?: 0.0) > 0.0)
        assertTrue((estApp.attributedEnergyJ ?: 0.0) > 0.0)
        val estDev = est.deviceRows.firstOrNull { it.hourStartEpoch == hTarget }
        assertTrue(estDev == null || (estDev.wholeDeviceDischargeMah ?: 0.0) == 0.0)
    }

    // 2. Recovered app activity when device screen-on events are absent (API 24-27 fallback & partial API 28+)
    @Test
    fun scenario2_missingDeviceScreenEvents_stillRecoversAppActivity() {
        val hTarget = localHourEpoch(2026, 12, 16, 11)
        val timelineApi25 = UsageEventTimelineParser.parse(
            events = listOf(
                RawUsageEventRecord(hTarget + 5 * 60_000L, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.reader.app", "R"),
                RawUsageEventRecord(hTarget + 20 * 60_000L, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.reader.app", "R")
            ),
            windowStartMs = hTarget,
            windowEndMs = hTarget + oneHourMs,
            sdkInt = 25
        )
        assertFalse(timelineApi25.sawDeviceScreenEvents)
        val out = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timelineApi25,
                measuredAppHours = emptyMap(),
                measuredDeviceScreenOnHours = emptyMap(),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = emptyMap(),
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = hTarget,
                windowEndMs = hTarget + oneHourMs,
                nowMs = hTarget + oneHourMs
            )
        )
        val recApp = out.hourlyAppRows.firstOrNull { it.packageName == "com.reader.app" }
        assertNotNull(recApp)
        assertEquals(15 * 60_000L, recApp!!.totalForegroundMs)
    }

    // 3. Partially-evicted boundary hour preserves existing recovered sub-hour data
    @Test
    fun scenario3_partiallyEvictedBoundaryHour_preservesExistingRecoveredData() {
        val hTarget = localHourEpoch(2026, 12, 14, 14)
        val existingApp = RecoveredHourlyAppScreenEntity(
            id = 77L,
            packageName = "com.early.app",
            hourStartEpoch = hTarget,
            localDate = TimeAndFormatUtils.formatLocalDate(hTarget),
            year = 2026, month = 12, dayOfMonth = 14, hourOfDay = 14,
            totalForegroundMs = 25 * 60_000L,
            sessionCount = 1,
            measurementQuality = MeasurementQuality.RECOVERED,
            updatedAtMs = hTarget
        )
        // Fresh buffer only started at +35m (mid-hour), so hTarget is NOT authoritative
        val earliestAvailableMs = hTarget + 35 * 60_000L
        val freshTimeline = UsageEventTimelineParser.parse(
            events = listOf(
                RawUsageEventRecord(earliestAvailableMs, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.late.app", "L"),
                RawUsageEventRecord(earliestAvailableMs + 5 * 60_000L, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.late.app", "L")
            ),
            windowStartMs = hTarget,
            windowEndMs = hTarget + oneHourMs,
            sdkInt = 34
        )
        val fresh = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = freshTimeline,
                measuredAppHours = emptyMap(),
                measuredDeviceScreenOnHours = emptyMap(),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = emptyMap(),
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = hTarget,
                windowEndMs = hTarget + oneHourMs,
                nowMs = hTarget + oneHourMs
            )
        )
        // Mirrors ScreenTimeRecoveryEngine guard: earliestAvailable <= h
        val authoritativeHours = fresh.touchedHourStarts.filter { h -> earliestAvailableMs <= h }.toSet()
        assertFalse(hTarget in authoritativeHours)

        val merged = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = fresh,
            existingApps = listOf(existingApp),
            existingDevices = emptyList(),
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = false,
            nowMs = hTarget + oneHourMs,
            authoritativeFreshHours = authoritativeHours
        )
        assertTrue(merged.appIdsToDelete.isEmpty())
        val earlyKept = merged.appRowsToUpsert.firstOrNull { it.packageName == "com.early.app" }
            ?: existingApp
        assertEquals(25 * 60_000L, earlyKept.totalForegroundMs)
    }

    // 4. 100ms threshold: 150ms recovered, <100ms dropped
    @Test
    fun scenario4_minDuration100ms_recovers150msAndDropsUnder100ms() {
        val hTarget = localHourEpoch(2026, 12, 16, 12)
        val timeline = UsageEventTimelineParser.parse(
            events = listOf(
                RawUsageEventRecord(hTarget + 1_000L, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.flap.app", "F"),
                RawUsageEventRecord(hTarget + 1_080L, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.flap.app", "F"),
                RawUsageEventRecord(hTarget + 5_000L, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.quick.app", "Q"),
                RawUsageEventRecord(hTarget + 5_150L, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.quick.app", "Q")
            ),
            windowStartMs = hTarget,
            windowEndMs = hTarget + oneHourMs,
            sdkInt = 34
        )
        assertEquals(1, timeline.appIntervals.size)
        assertEquals("com.quick.app", timeline.appIntervals[0].packageName)

        val out = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline,
                measuredAppHours = emptyMap(),
                measuredDeviceScreenOnHours = emptyMap(),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = emptyMap(),
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = hTarget,
                windowEndMs = hTarget + oneHourMs,
                nowMs = hTarget + oneHourMs
            )
        )
        assertTrue(out.hourlyAppRows.none { it.packageName == "com.flap.app" })
        val quick = out.hourlyAppRows.firstOrNull { it.packageName == "com.quick.app" }
        assertNotNull(quick)
        assertEquals(150L, quick!!.totalForegroundMs)
    }

    // 5. Interval crossing hour boundary, midnight, and 23h/25h DST days
    @Test
    fun scenario5_splitAcrossHourMidnightAndDstDays() {
        val ny = TimeZone.getTimeZone("America/New_York")
        // Spring forward (23h day): 2026-03-08 01:30 EST -> 03:30 EDT == 1h elapsed
        val springStart = localHourEpoch(2026, 3, 8, 1, ny) + 30 * 60_000L
        val springSlices = TimeAndFormatUtils.splitAcrossLocalHours(springStart, springStart + oneHourMs, ny)
        assertEquals(oneHourMs, springSlices.sumOf { it.endMs - it.startMs })
        assertEquals(2, springSlices.size)
        assertEquals(1, springSlices[0].hourOfDay)
        assertEquals(3, springSlices[1].hourOfDay)

        // Fall back (25h day): 2026-11-01 00:30 EDT -> 2.5h elapsed spans midnight-adjacent & repeated 01:00 hour
        val fallStart = localHourEpoch(2026, 11, 1, 0, ny) + 30 * 60_000L
        val fallEnd = fallStart + 150 * 60_000L
        val fallSlices = TimeAndFormatUtils.splitAcrossLocalHours(fallStart, fallEnd, ny)
        assertEquals(150 * 60_000L, fallSlices.sumOf { it.endMs - it.startMs })
        assertTrue(fallSlices.size >= 3)

        // Midnight crossing
        val preMidnight = localHourEpoch(2026, 12, 16, 23, ny) + 45 * 60_000L
        val midnightSlices = TimeAndFormatUtils.splitAcrossLocalHours(preMidnight, preMidnight + 30 * 60_000L, ny)
        assertEquals(2, midnightSlices.size)
        assertEquals("2026-12-16", midnightSlices[0].localDate)
        assertEquals("2026-12-17", midnightSlices[1].localDate)
    }

    // 6. Mixed measured + recovered network bytes across different hours of same day
    @Test
    fun scenario6_mixedMeasuredAndRecoveredNetworkBytes_hourlyFirstRollupNoDropNoDoubleCount() {
        val h10 = localHourEpoch(2026, 12, 16, 10)
        val h11 = h10 + oneHourMs
        val date = TimeAndFormatUtils.formatLocalDate(h10)

        val mDaily = DailyAggregateEntity(
            localDate = date, year = 2026, month = 12, dayOfMonth = 16,
            screenOnMs = 30 * 60_000L, screenOffMs = 30 * 60_000L, combinedAppForegroundMs = 30 * 60_000L,
            appsUsedCount = 1, totalSessions = 1,
            wholeDeviceDischargeMah = 100.0, appAttributedMah = 80.0, screenOffDischargeMah = 20.0,
            unallocatedMah = 0.0, totalEnergyJ = 1386.0, chargingSessionsCount = 0,
            wifiRxBytes = 1000L, wifiTxBytes = 200L, mobileRxBytes = null, mobileTxBytes = null, usbConnectionsCount = 0
        )
        val mH10 = measuredDevRow(h10, screenOnMs = 30 * 60_000L, wifiRx = 1000L, wifiTx = 200L, mobileRx = 50L, mobileTx = 10L)
        val eH10Dup = EstimatedHourlyDeviceEntity(
            hourStartEpoch = h10, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
            screenOnMs = 0L, screenOffMs = 0L, wholeDeviceDischargeMah = null, screenOnDischargeMah = null,
            screenOffDischargeMah = null, appAttributedMah = null, unallocatedMah = null,
            reconciliationAdjustmentMah = null, totalEnergyJ = null, screenOffEnergyJ = null,
            wifiRxBytes = 9999L, wifiTxBytes = 9999L, mobileRxBytes = 9999L, mobileTxBytes = 9999L
        )
        val eH11Rec = EstimatedHourlyDeviceEntity(
            hourStartEpoch = h11, localDate = date, year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 11,
            screenOnMs = 0L, screenOffMs = 0L, wholeDeviceDischargeMah = null, screenOnDischargeMah = null,
            screenOffDischargeMah = null, appAttributedMah = null, unallocatedMah = null,
            reconciliationAdjustmentMah = null, totalEnergyJ = null, screenOffEnergyJ = null,
            wifiRxBytes = 4000L, wifiTxBytes = 500L, mobileRxBytes = 300L, mobileTxBytes = 40L
        )
        val mergedDaily = UsageSummaryMerger.mergeDailyEntitiesWithHourly(
            measuredDaily = listOf(mDaily),
            estimatedDaily = emptyList(),
            measuredHourlyDevices = listOf(mH10),
            estimatedHourlyDevices = listOf(eH10Dup, eH11Rec),
            recoveredHourlyDevices = emptyList(),
            mode = ScreenTimeDisplayMode.FULL
        ).single()
        // Same hour h10 keeps measured (1000/200/50/10); missing hour h11 adds recovered (4000/500/300/40)
        assertEquals(5000L, mergedDaily.wifiRxBytes)
        assertEquals(700L, mergedDaily.wifiTxBytes)
        assertEquals(350L, mergedDaily.mobileRxBytes)
        assertEquals(50L, mergedDaily.mobileTxBytes)

        // App summary & app daily record hourly-first union
        val mApp10 = measuredAppRow("com.chat.app", h10, 15 * 60_000L, wifiRx = 100L, wifiTx = 20L)
        val eApp10Dup = EstimatedHourlyAppEntity(
            packageName = "com.chat.app", hourStartEpoch = h10, localDate = date,
            year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 10,
            totalForegroundMs = 0L, onBatteryForegroundMs = 0L, chargingForegroundMs = 0L,
            sessionCount = 0, launchCount = 0, attributedMah = null, attributedEnergyJ = null,
            wifiRxBytes = 8888L, wifiTxBytes = 8888L, mobileRxBytes = 77L, mobileTxBytes = 11L
        )
        val eApp11 = EstimatedHourlyAppEntity(
            packageName = "com.chat.app", hourStartEpoch = h11, localDate = date,
            year = 2026, month = 12, dayOfMonth = 16, hourOfDay = 11,
            totalForegroundMs = 0L, onBatteryForegroundMs = 0L, chargingForegroundMs = 0L,
            sessionCount = 0, launchCount = 0, attributedMah = null, attributedEnergyJ = null,
            wifiRxBytes = 600L, wifiTxBytes = 80L, mobileRxBytes = 200L, mobileTxBytes = 25L
        )
        val baseSummary = EffectiveAppUsageSummary(
            row = AppUsageSummaryRow(
                packageName = "com.chat.app", appName = "Chat", isSystemApp = false,
                totalForegroundMs = 15 * 60_000L, onBatteryForegroundMs = 15 * 60_000L, chargingForegroundMs = 0L,
                sessionCount = 1, launchCount = 1, attributedMah = 10.0, attributedEnergyJ = 138.6,
                wifiRxBytes = 100L, wifiTxBytes = 20L, mobileRxBytes = null, mobileTxBytes = null
            ),
            measuredForegroundMs = 15 * 60_000L, estimatedForegroundMs = 0L,
            measuredMah = 10.0, estimatedMah = null, measuredEnergyJ = 138.6, estimatedEnergyJ = null,
            measuredWifiBytes = 120L, estimatedWifiBytes = null, measuredMobileBytes = null, estimatedMobileBytes = null,
            hasEstimatedContribution = false
        )
        val updatedSummary = UsageSummaryMerger.applyHourlyNetworkToAppSummaries(
            listOf(baseSummary), listOf(mApp10), listOf(eApp10Dup, eApp11), ScreenTimeDisplayMode.FULL
        ).single()
        assertEquals(700L, updatedSummary.row.wifiRxBytes)
        assertEquals(100L, updatedSummary.row.wifiTxBytes)
        assertEquals(277L, updatedSummary.row.mobileRxBytes)
        assertEquals(36L, updatedSummary.row.mobileTxBytes)
        assertEquals(120L, updatedSummary.measuredWifiBytes)
        assertEquals(680L, updatedSummary.estimatedWifiBytes)

        val baseDailyRec = AppDailyRecordRow(
            packageName = "com.chat.app", appName = "Chat", isSystemApp = false, localDate = date,
            totalForegroundMs = 15 * 60_000L, onBatteryForegroundMs = 15 * 60_000L, chargingForegroundMs = 0L,
            sessionCount = 1, launchCount = 1, attributedMah = 10.0, attributedEnergyJ = 138.6,
            wifiRxBytes = 100L, wifiTxBytes = 20L, mobileRxBytes = null, mobileTxBytes = null
        )
        val updatedDailyRec = UsageSummaryMerger.applyHourlyNetworkToAppDailyRecords(
            listOf(baseDailyRec), listOf(mApp10), listOf(eApp10Dup, eApp11), ScreenTimeDisplayMode.FULL
        ).single()
        assertEquals(700L, updatedDailyRec.wifiRxBytes)
        assertEquals(100L, updatedDailyRec.wifiTxBytes)
        assertEquals(277L, updatedDailyRec.mobileRxBytes)
        assertEquals(36L, updatedDailyRec.mobileTxBytes)
    }

    // 7. Screen-off hour with missing network bytes emits network-only device row without fabricating screen-on
    @Test
    fun scenario7_screenOffHourWithOsNetwork_emitsNetworkOnlyRowWithNoFabricatedScreenOn() {
        val hBase = localHourEpoch(2026, 12, 15, 9)
        val hOff = localHourEpoch(2026, 12, 16, 3)
        val est = EstimationEngine.estimateRecoveredHours(
            profileSet = baselineProfiles(hBase),
            recoveredApps = emptyList(),
            recoveredDevices = emptyList(),
            osNetworkByHour = mapOf(
                hOff to OsNetworkHourSnapshot(
                    deviceWifiRxBytes = 50_000L,
                    deviceWifiTxBytes = 10_000L,
                    deviceMobileRxBytes = null,
                    deviceMobileTxBytes = null,
                    byPackage = mapOf(
                        "com.updater.app" to OsNetworkHourBytes(50_000L, 10_000L, null, null)
                    ),
                    hasAuthoritativeDeviceWifiTotals = true,
                    hasCompleteWifiUidAttribution = true
                )
            ),
            nowMs = hOff + oneHourMs
        )
        val devRow = est.deviceRows.firstOrNull { it.hourStartEpoch == hOff }
        assertNotNull(devRow)
        assertEquals(0L, devRow!!.screenOnMs)
        assertNull(devRow.wholeDeviceDischargeMah)
        assertNull(devRow.totalEnergyJ)
        assertEquals(50_000L, devRow.wifiRxBytes)
        assertEquals(10_000L, devRow.wifiTxBytes)
        assertTrue(est.tbDeviceRows.none { it.hourStartEpoch == hOff })
    }

    // 8. Failed runRecovery or runEstimation defers seal watermark and protects unsealed raw sessions
    @Test
    fun scenario8_failedRecoveryOrEstimation_defersSealAndPreventsRawDeletion() = runTest {
        val initialSealed = settingsStore.getCurrent().sealedUntilEpochMs
        val nowMs = maxOf(
            localHourEpoch(2026, 12, 20, 12),
            if (initialSealed > 0L) initialSealed + 12 * oneDayMs else 0L
        )
        val oldHour = nowMs - 11 * oneDayMs
        db.usageDao().insertRawForegroundSession(
            RawForegroundSessionEntity(
                packageName = "com.old.app", startTime = oldHour, endTime = oldHour + 300_000L,
                localDate = TimeAndFormatUtils.formatLocalDate(oldHour), hourStartEpoch = oldHour,
                onBatteryDurationMs = 300_000L, chargingDurationMs = 0L,
                attributedMah = 5.0, attributedEnergyJ = 20.0, sampleCount = 1, isAggregated = true
            )
        )
        db.usageDao().insertRawScreenSession(
            RawScreenSessionEntity(
                type = SessionTypes.SCREEN_ON, startTime = oldHour, endTime = oldHour + 300_000L,
                localDate = TimeAndFormatUtils.formatLocalDate(oldHour),
                startChargeUah = null, endChargeUah = null, startLevelPct = 80, endLevelPct = 79,
                deviceDischargeMah = 5.0, deviceEnergyJ = 20.0, isAggregated = true
            )
        )

        val advRecFail = engine.tryAdvanceSealWatermark(
            nowMs = nowMs,
            runRecovery = { false },
            runEstimation = { true }
        )
        assertFalse(advRecFail)
        assertEquals(initialSealed, settingsStore.getCurrent().sealedUntilEpochMs)

        val advEstFail = engine.tryAdvanceSealWatermark(
            nowMs = nowMs,
            runRecovery = { true },
            runEstimation = { false }
        )
        assertFalse(advEstFail)
        assertEquals(initialSealed, settingsStore.getCurrent().sealedUntilEpochMs)
        assertTrue(db.monitoringEventDao().getAllEventsSync().any { it.category == "SEAL" && it.status == "DEFERRED" })

        val deleted = engine.runSafe24HourCleanup(nowMs = nowMs, maxSessionCutoffMs = initialSealed)
        if (initialSealed < oldHour) {
            assertEquals(0, deleted)
            assertEquals(1, db.usageDao().countRawForegroundSessions())
            assertEquals(1, db.usageDao().countRawScreenSessions())
        }
    }

    // 9 & 10. Sealed hours immutable + backup/restore preserves M & H independently + older backups work
    @Test
    fun scenario9and10_backupMerge_preservesMeasuredAndEstimatedIndependently_andHandlesLegacyBackup() {
        val sealedBoundary = localHourEpoch(2026, 12, 15, 0)
        val sealedHour = sealedBoundary - 2 * oneHourMs
        val openHour = sealedBoundary + 2 * oneHourMs
        val sealedDate = TimeAndFormatUtils.formatLocalDate(sealedHour)
        val openDate = TimeAndFormatUtils.formatLocalDate(openHour)

        val existing = BackupDataset(
            estimatedHourlyApps = listOf(
                EstimatedHourlyAppEntity(
                    id = 1L, packageName = "com.app.a", hourStartEpoch = sealedHour, localDate = sealedDate,
                    year = 2026, month = 12, dayOfMonth = 14, hourOfDay = 22,
                    totalForegroundMs = 600_000L, onBatteryForegroundMs = 600_000L, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 15.0, attributedEnergyJ = null,
                    wifiRxBytes = 100L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    sourceTier = EstimationSourceTiers.APP_PROFILE, confidence = 0.8
                )
            ),
            estimatedHourlyDevices = listOf(
                EstimatedHourlyDeviceEntity(
                    hourStartEpoch = sealedHour, localDate = sealedDate,
                    year = 2026, month = 12, dayOfMonth = 14, hourOfDay = 22,
                    screenOnMs = 600_000L, screenOffMs = 0L, wholeDeviceDischargeMah = 25.0,
                    screenOnDischargeMah = 25.0, screenOffDischargeMah = 0.0, appAttributedMah = 15.0,
                    unallocatedMah = 10.0, reconciliationAdjustmentMah = 0.0, totalEnergyJ = null,
                    screenOffEnergyJ = null, wifiRxBytes = 200L, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
                )
            )
        )
        val incoming = BackupDataset(
            estimatedHourlyApps = listOf(
                // Duplicate sealed row: must NOT sum or overwrite non-null (15.0 / 100L), only fill NULLs (energyJ=207.9, wifiTx=50L)
                EstimatedHourlyAppEntity(
                    id = 99L, packageName = "com.app.a", hourStartEpoch = sealedHour, localDate = sealedDate,
                    year = 2026, month = 12, dayOfMonth = 14, hourOfDay = 22,
                    totalForegroundMs = 999_999L, onBatteryForegroundMs = 999_999L, chargingForegroundMs = 0L,
                    sessionCount = 5, launchCount = 5, attributedMah = 999.0, attributedEnergyJ = 207.9,
                    wifiRxBytes = 9999L, wifiTxBytes = 50L, mobileRxBytes = null, mobileTxBytes = null
                ),
                // Missing open hour row: insert
                EstimatedHourlyAppEntity(
                    id = 100L, packageName = "com.app.b", hourStartEpoch = openHour, localDate = openDate,
                    year = 2026, month = 12, dayOfMonth = 15, hourOfDay = 2,
                    totalForegroundMs = 300_000L, onBatteryForegroundMs = 300_000L, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 8.0, attributedEnergyJ = 110.9,
                    wifiRxBytes = 400L, wifiTxBytes = 80L, mobileRxBytes = null, mobileTxBytes = null
                )
            ),
            estimatedDaily = listOf(
                EstimatedDailyEntity(
                    localDate = openDate, year = 2026, month = 12, dayOfMonth = 15,
                    screenOnMs = 300_000L, screenOffMs = 0L, combinedAppForegroundMs = 300_000L,
                    appsUsedCount = 1, totalSessions = 1, wholeDeviceDischargeMah = 12.0,
                    appAttributedMah = 8.0, screenOffDischargeMah = 0.0, unallocatedMah = 4.0,
                    totalEnergyJ = 166.3, chargingSessionsCount = 0,
                    wifiRxBytes = 400L, wifiTxBytes = 80L, mobileRxBytes = null, mobileTxBytes = null, usbConnectionsCount = 0
                )
            ),
            estimatedTrueBatteryApps = listOf(
                EstimatedTrueBatteryAppEntity(
                    id = 5L, packageName = "com.app.b", uid = 10123, hourStartEpoch = openHour,
                    hourEndEpoch = openHour + oneHourMs, localDate = openDate,
                    year = 2026, month = 12, dayOfMonth = 15, hourOfDay = 2,
                    totalMah = 8.0, foregroundMah = 8.0, backgroundMah = 0.0,
                    totalEnergyJ = 110.9, foregroundEnergyJ = 110.9, backgroundEnergyJ = 0.0,
                    foregroundMs = 300_000L, backgroundActiveMs = 0L,
                    cpuMah = null, gpuMah = null, networkMah = null, wakelockMah = null,
                    otherResourceMah = null, cpuTimeMs = null, wakelockMs = null,
                    wifiBytes = null, mobileBytes = null
                )
            ),
            estimatedTrueBatteryDevices = listOf(
                EstimatedTrueBatteryDeviceEntity(
                    hourStartEpoch = openHour, hourEndEpoch = openHour + oneHourMs, localDate = openDate,
                    year = 2026, month = 12, dayOfMonth = 15, hourOfDay = 2,
                    wholeDeviceDischargeMah = 12.0, displayExcludedMah = 2.0, systemServicesMah = 2.0,
                    appAttributableMah = 8.0, unattributableMah = 0.0, avgVoltageMv = 3850
                )
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, incoming, sealedUntilEpochMs = sealedBoundary)
        // Never promotes estimated into measured tables
        assertTrue(plan.hourlyAppToInsert.isEmpty())
        assertTrue(plan.hourlyDeviceToInsert.isEmpty())
        assertTrue(plan.dailyToInsert.isEmpty())

        val sealedMerged = plan.estimatedHourlyAppToUpsert.first { it.packageName == "com.app.a" && it.hourStartEpoch == sealedHour }
        assertEquals(600_000L, sealedMerged.totalForegroundMs)
        assertEquals(15.0, sealedMerged.attributedMah!!, 1e-6)
        assertEquals(207.9, sealedMerged.attributedEnergyJ!!, 1e-6) // NULL-filled
        assertEquals(100L, sealedMerged.wifiRxBytes)
        assertEquals(50L, sealedMerged.wifiTxBytes) // NULL-filled

        assertTrue(plan.estimatedHourlyAppToUpsert.any { it.packageName == "com.app.b" && it.hourStartEpoch == openHour })
        assertEquals(1, plan.estimatedDailyToUpsert.size)
        assertEquals(1, plan.estimatedTrueBatteryAppToUpsert.size)
        assertEquals(1, plan.estimatedTrueBatteryDeviceToUpsert.size)

        // Legacy backup lacking estimated_* restores cleanly with zero side effects
        val legacyPlan = IntelligentBackupMergeEngine.planMerge(existing, BackupDataset(), sealedUntilEpochMs = sealedBoundary)
        assertTrue(legacyPlan.estimatedHourlyAppToUpsert.isEmpty())
        assertTrue(legacyPlan.estimatedHourlyDeviceToUpsert.isEmpty())
        assertTrue(legacyPlan.estimatedDailyToUpsert.isEmpty())
    }

    // 11. Read-time Power (W) derivation
    @Test
    fun scenario11_computeAveragePowerW_derivesCleanlyAndRejectsInvalidInputs() {
        assertEquals(2.5, ScreenTimeReconciler.computeAveragePowerW(energyJ = 250.0, durationMs = 100_000L)!!, 1e-9)
        assertNull(ScreenTimeReconciler.computeAveragePowerW(energyJ = 100.0, durationMs = 0L))
        assertNull(ScreenTimeReconciler.computeAveragePowerW(energyJ = 100.0, durationMs = -500L))
        assertNull(ScreenTimeReconciler.computeAveragePowerW(energyJ = null, durationMs = 10_000L))
        assertNull(ScreenTimeReconciler.computeAveragePowerW(energyJ = Double.NaN, durationMs = 10_000L))
        assertNull(ScreenTimeReconciler.computeAveragePowerW(energyJ = Double.POSITIVE_INFINITY, durationMs = 10_000L))
        assertNull(ScreenTimeReconciler.computeAveragePowerW(energyJ = -1.0, durationMs = 10_000L))
    }
}
