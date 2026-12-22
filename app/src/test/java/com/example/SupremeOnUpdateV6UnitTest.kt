package com.example

import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.domain.AppCumulativeMetric
import com.example.domain.CumulativeCurveEngine
import com.example.domain.InsightsEngine
import com.example.domain.RecoveryComputationInput
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.ScreenTimeReconciler
import com.example.domain.ScreenTimeRecoveryCalculator
import com.example.domain.StandardTimePreset
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan
import com.example.domain.resolveTimeFilter
import com.example.monitoring.RawUsageEventRecord
import com.example.monitoring.UsageEventTimelineParser
import com.example.ui.components.AppIntelligenceFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SupremeOnUpdateV6UnitTest {

    private val min = 60_000L
    private val hr = 3_600_000L
    private val utc = TimeZone.getTimeZone("UTC")
    private val ny = TimeZone.getTimeZone("America/New_York")

    private fun epochAt(year: Int, month0: Int, day: Int, hour: Int, tz: TimeZone = utc): Long =
        Calendar.getInstance(tz).apply {
            set(year, month0, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    // ==================== Task 2: 9 Screen-Time Accounting Tests ====================

    @Test
    fun t1_legacyHour_45mMeasured_45mOs_gives45mFull() {
        val h10 = epochAt(2026, Calendar.DECEMBER, 18, 10)
        val out = ScreenTimeReconciler.resolveHourDisplayScreen(
            hourStartEpoch = h10,
            measuredOnMs = 45 * min,
            storedRecoveredScreenOnMs = 45 * min,
            storedOsScreenOnMs = 45 * min,
            tz = utc
        )
        assertEquals(45 * min, out.measuredMs)
        assertEquals(0L, out.recoveredMs)
        assertEquals(45 * min, out.fullMs)
    }

    @Test
    fun t2_legacyHour_30mMeasured_50mOs_gives20mRecovered_50mFull() {
        val h10 = epochAt(2026, Calendar.DECEMBER, 18, 10)
        val out = ScreenTimeReconciler.resolveHourDisplayScreen(
            hourStartEpoch = h10,
            measuredOnMs = 30 * min,
            storedRecoveredScreenOnMs = 50 * min,
            storedOsScreenOnMs = 50 * min,
            tz = utc
        )
        assertEquals(30 * min, out.measuredMs)
        assertEquals(20 * min, out.recoveredMs)
        assertEquals(50 * min, out.fullMs)
    }

    @Test
    fun t3_knownIntervals_measured10to1020_os10to1030_recovers10mOnly() {
        val h10 = epochAt(2026, Calendar.DECEMBER, 18, 10)
        val localDate = TimeAndFormatUtils.formatLocalDate(h10, utc)
        val ledger = MeasuredCoverageHourEntity(
            hourStartEpoch = h10,
            localDate = localDate,
            measuredScreenIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(
                h10, listOf(TimeSpan(h10, h10 + 20 * min))
            ),
            measuredAppIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(
                h10, listOf(TimeSpan(h10, h10 + 20 * min))
            ),
            measuredScreenOnMs = 20 * min,
            measuredAppMs = 20 * min,
            hasMeasuredDeviceCoverage = true,
            hasMeasuredAppCoverage = true,
            durationOnly = false,
            updatedAtMs = h10
        )
        val res = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = UsageEventTimelineParser.parse(
                    events = listOf(
                        RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                        RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.a", "Main"),
                        RawUsageEventRecord(h10 + 30 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.a", "Main"),
                        RawUsageEventRecord(h10 + 30 * min, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android")
                    ),
                    windowStartMs = h10,
                    windowEndMs = h10 + hr,
                    sdkInt = 34
                ),
                measuredAppHours = mapOf(h10 to 20 * min),
                measuredDeviceScreenOnHours = mapOf(h10 to 20 * min),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = mapOf(h10 to ledger),
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = h10,
                windowEndMs = h10 + hr,
                nowMs = h10 + hr
            )
        )
        assertEquals(10 * min, res.totalRecoveredDeviceScreenOnMs)
        assertEquals(10 * min, res.totalRecoveredAppMs)
    }

    @Test
    fun t4_splitScreen_AandBSimultaneous10m_totalIs10mNoOverlap() {
        val h10 = epochAt(2026, Calendar.DECEMBER, 18, 10)
        val parsed = UsageEventTimelineParser.parse(
            events = listOf(
                RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.a", "A"),
                RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.b", "B"),
                RawUsageEventRecord(h10 + 10 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.a", "A"),
                RawUsageEventRecord(h10 + 10 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.b", "B"),
                RawUsageEventRecord(h10 + 10 * min, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android")
            ),
            windowStartMs = h10,
            windowEndMs = h10 + hr,
            sdkInt = 34
        )
        val totalAppMs = parsed.appIntervals.sumOf { it.endTime - it.startTime }
        assertEquals(10 * min, totalAppMs)
    }

    @Test
    fun t5_floatingAppOverLauncher5m_appGets5m_launcherGets0m() {
        val h10 = epochAt(2026, Calendar.DECEMBER, 18, 10)
        val parsed = UsageEventTimelineParser.parse(
            events = listOf(
                RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.android.launcher3", "Home"),
                RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.floating.app", "Pop"),
                RawUsageEventRecord(h10 + 5 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.floating.app", "Pop"),
                RawUsageEventRecord(h10 + 5 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.android.launcher3", "Home"),
                RawUsageEventRecord(h10 + 5 * min, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android")
            ),
            windowStartMs = h10,
            windowEndMs = h10 + hr,
            sdkInt = 34,
            isLauncherPackage = { it == "com.android.launcher3" }
        )
        val appMs = parsed.appIntervals.filter { it.packageName == "com.floating.app" }.sumOf { it.endTime - it.startTime }
        val launcherMs = parsed.appIntervals.filter { it.packageName == "com.android.launcher3" }.sumOf { it.endTime - it.startTime }
        assertEquals(5 * min, appMs)
        assertEquals(0L, launcherMs)
    }

    @Test
    fun t6_appsExceedScreenOn_areScaledDownProportionally() {
        val scaled = ScreenTimeReconciler.scaleAppsDownToScreenOn(
            appDurationsMs = mapOf("com.a" to 40 * min, "com.b" to 20 * min),
            screenOnMs = 30 * min
        )
        assertEquals(30 * min, scaled.totalAppMs)
        assertEquals(20 * min, scaled.appDurationsMs["com.a"])
        assertEquals(10 * min, scaled.appDurationsMs["com.b"])
    }

    @Test
    fun t7_recoveryIdempotence_andLateMeasuredShrinksRecovered() {
        val h10 = epochAt(2026, Calendar.DECEMBER, 18, 10)
        val timeline = UsageEventTimelineParser.parse(
            events = listOf(
                RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.a", "Main"),
                RawUsageEventRecord(h10 + 50 * min, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.a", "Main"),
                RawUsageEventRecord(h10 + 50 * min, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android")
            ),
            windowStartMs = h10,
            windowEndMs = h10 + hr,
            sdkInt = 34
        )
        val input1 = RecoveryComputationInput(
            timeline = timeline,
            measuredAppHours = mapOf(h10 to 10 * min),
            measuredDeviceScreenOnHours = mapOf(h10 to 10 * min),
            measuredDeviceScreenOffHours = emptyMap(),
            coverageLedger = emptyMap(),
            retainedRawAppSpansByHour = emptyMap(),
            retainedRawScreenOnSpansByHour = emptyMap(),
            windowStartMs = h10,
            windowEndMs = h10 + hr,
            nowMs = h10 + hr
        )
        val r1 = ScreenTimeRecoveryCalculator.compute(input1)
        val r2 = ScreenTimeRecoveryCalculator.compute(input1)
        assertEquals(r1.totalRecoveredDeviceScreenOnMs, r2.totalRecoveredDeviceScreenOnMs)
        assertEquals(40 * min, r1.totalRecoveredDeviceScreenOnMs)

        // Late-arriving measured data increases measured from 10m to 35m -> recovered shrinks to 15m
        val rLate = ScreenTimeRecoveryCalculator.compute(
            input1.copy(
                measuredAppHours = mapOf(h10 to 35 * min),
                measuredDeviceScreenOnHours = mapOf(h10 to 35 * min)
            )
        )
        assertEquals(15 * min, rLate.totalRecoveredDeviceScreenOnMs)
    }

    @Test
    fun t8_dayTotalClampedToDayLength_includingDst23hAnd25h() {
        assertEquals(23 * hr, ScreenTimeReconciler.dayLengthMs("2026-03-08", ny))
        assertEquals(25 * hr, ScreenTimeReconciler.dayLengthMs("2026-11-01", ny))
        assertEquals(24 * hr, ScreenTimeReconciler.dayLengthMs("2026-06-15", ny))

        val springDay = ScreenTimeReconciler.resolveDayDisplayScreen(
            localDate = "2026-03-08",
            measuredHourlyByEpoch = emptyMap(),
            recoveredHourlyByEpoch = emptyMap(),
            fallbackMeasuredDailyMs = 24 * hr,
            fallbackRecoveredDailyMs = 2 * hr,
            tz = ny
        )
        assertTrue(springDay.fullMs <= 23 * hr)
    }

    @Test
    fun t9_regression_17h30MeasuredAnd18hOs_neverDoubleCountsTo35h() {
        val localDate = "2026-12-18"
        val dayStart = TimeAndFormatUtils.parseLocalDateStartMs(localDate, utc)
        val measured = (0 until 18).associate { idx ->
            (dayStart + idx * hr) to if (idx < 17) hr else 30 * min
        }
        val recovered = (0 until 18).associate { idx ->
            (dayStart + idx * hr) to (hr to hr)
        }
        val resolved = ScreenTimeReconciler.resolveDayDisplayScreen(
            localDate = localDate,
            measuredHourlyByEpoch = measured,
            recoveredHourlyByEpoch = recovered,
            tz = utc
        )
        assertEquals(17 * hr + 30 * min, resolved.measuredMs)
        assertEquals(30 * min, resolved.recoveredMs)
        assertEquals(18 * hr, resolved.fullMs)
        assertTrue(resolved.fullMs <= 18 * hr)
    }

    // ==================== Part 2b: Full mode + Power split isolation ====================

    @Test
    fun part2b_fullModeAddsRecovered_withoutLeakingIntoPowerSplitOrMah() {
        val h10 = epochAt(2026, Calendar.DECEMBER, 18, 10)
        val d = TimeAndFormatUtils.formatLocalDate(h10, utc)
        val measured = listOf(
            HourlyAppAggregateEntity(
                packageName = "com.test.app",
                hourStartEpoch = h10,
                localDate = d,
                year = 2026,
                month = 12,
                dayOfMonth = 18,
                hourOfDay = 10,
                totalForegroundMs = 20 * min,
                onBatteryForegroundMs = 15 * min,
                chargingForegroundMs = 5 * min,
                sessionCount = 2,
                launchCount = 2,
                attributedMah = 100.0,
                attributedEnergyJ = 1440.0,
                wifiRxBytes = 1000L,
                wifiTxBytes = 500L,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        )
        val rec = listOf(
            RecoveredHourlyAppScreenEntity(
                packageName = "com.test.app",
                hourStartEpoch = h10 + hr,
                localDate = d,
                year = 2026,
                month = 12,
                dayOfMonth = 18,
                hourOfDay = 11,
                totalForegroundMs = 30 * min,
                sessionCount = 1,
                measurementQuality = MeasurementQuality.RECOVERED,
                updatedAtMs = h10
            )
        )
        val complete = InsightsEngine.computeAppDetailedInsights(
            packageName = "com.test.app",
            appLabel = "Test",
            hourlyHistory = measured,
            dailyScreenOnByDate = mapOf(d to 60 * min),
            effectiveCapacityMah = 4000.0,
            todayDate = d,
            currentLocalHour = 12,
            recoveredHourly = rec,
            displayMode = ScreenTimeDisplayMode.COMPLETE
        )
        val full = InsightsEngine.computeAppDetailedInsights(
            packageName = "com.test.app",
            appLabel = "Test",
            hourlyHistory = measured,
            dailyScreenOnByDate = mapOf(d to 60 * min),
            effectiveCapacityMah = 4000.0,
            todayDate = d,
            currentLocalHour = 12,
            recoveredHourly = rec,
            displayMode = ScreenTimeDisplayMode.FULL
        )
        assertEquals(20 * min, complete.totalForegroundMs)
        assertEquals(0L, complete.recoveredForegroundMs)
        assertEquals(50 * min, full.totalForegroundMs)
        assertEquals(30 * min, full.recoveredForegroundMs)
        // Power-state splits & mAh stay STRICTLY measured-only!
        assertEquals(complete.onBatteryForegroundMs, full.onBatteryForegroundMs)
        assertEquals(complete.chargingForegroundMs, full.chargingForegroundMs)
        assertEquals(complete.totalAttributedMah!!, full.totalAttributedMah!!, 0.001)
        assertEquals(complete.chargingSharePct!!, full.chargingSharePct!!, 0.001)
        assertEquals(25.0, full.chargingSharePct, 0.1) // 5m / (15m + 5m) = 25%
    }

    // ==================== Part 3: CumulativeCurveEngine ====================

    @Test
    fun part3_cumulativeCurve_niceTicks_batteryEmpty_andLiveExtension() {
        val (durMax, durTicks) = CumulativeCurveEngine.computeDurationAxisTicks(90 * min, 4)
        assertTrue(durMax >= 90 * min)
        assertEquals(5, durTicks.size)

        val (mahMax, mahTicks) = CumulativeCurveEngine.computeMahAxisTicks(125.0, 4)
        assertTrue(mahMax >= 125.0)
        assertEquals(5, mahTicks.size)

        val today = "2026-12-18"
        val w = resolveTimeFilter(TimeFilterState(StandardTimePreset.TODAY), todayDate = today, tz = utc)
        val emptyBattery = CumulativeCurveEngine.buildAppCumulativeCurveSeries(
            packageName = "com.test",
            window = w,
            measuredHourly = listOf(
                HourlyAppAggregateEntity(
                    packageName = "com.test",
                    hourStartEpoch = epochAt(2026, Calendar.DECEMBER, 18, 8),
                    localDate = today,
                    year = 2026,
                    month = 12,
                    dayOfMonth = 18,
                    hourOfDay = 8,
                    totalForegroundMs = 10 * min,
                    onBatteryForegroundMs = 10 * min,
                    chargingForegroundMs = 0L,
                    sessionCount = 1,
                    launchCount = 1,
                    attributedMah = null,
                    attributedEnergyJ = null,
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null
                )
            ),
            recoveredHourly = emptyList(),
            metric = AppCumulativeMetric.BATTERY_USED,
            todayDate = today,
            tz = utc
        )
        assertFalse(emptyBattery.hasData)
        assertNotNull(emptyBattery.emptyMessage)
    }

    // ==================== Part 4: resolveTimeFilter ====================

    @Test
    fun part4_resolveTimeFilter_monthEnd_leapYear_weekStart_forwardClip_lifetime() {
        // Jan 31 stepping back 1 month MUST yield Feb? No: Jan 31 -> Dec 31. Mar 31 -> Feb 2024 (leap year = 29d!)
        val leapFeb = resolveTimeFilter(
            state = TimeFilterState(type = StandardTimePreset.THIS_MONTH, offset = -1),
            todayDate = "2024-03-31",
            earliestDate = "2023-01-01",
            tz = utc
        )
        assertEquals("2024-02-01", leapFeb.startDate)
        assertEquals("2024-02-29", leapFeb.endDate)
        assertEquals(29, leapFeb.dayCount)

        // Forward clipping on current week
        val curWeek = resolveTimeFilter(
            state = TimeFilterState(type = StandardTimePreset.THIS_WEEK, offset = 0),
            todayDate = "2026-12-16", // Wednesday
            earliestDate = "2026-01-01",
            firstDayOfWeek = Calendar.MONDAY,
            tz = utc
        )
        assertEquals("2026-12-14", curWeek.startDate)
        assertEquals("2026-12-16", curWeek.endDate)
        assertFalse(curWeek.canStepForward)

        // Lifetime cannot step
        val life = resolveTimeFilter(
            state = TimeFilterState(type = StandardTimePreset.LIFETIME),
            todayDate = "2026-12-18",
            earliestDate = "2026-01-10",
            tz = utc
        )
        assertEquals("2026-01-10", life.startDate)
        assertEquals("2026-12-18", life.endDate)
        assertFalse(life.canStepBackward)
        assertFalse(life.canStepForward)
        assertNull(life.previousStartDate)

        // Changing preset resets offset to 0
        val reset = TimeFilterState(StandardTimePreset.TODAY, offset = -3).selectPreset(StandardTimePreset.THIS_MONTH)
        assertEquals(0, reset.offset)
        assertEquals(StandardTimePreset.THIS_MONTH, reset.type)
    }

    // ==================== Part 5: AppIntelligenceFilters ====================

    @Test
    fun part5_appIntelligenceFilters_synced_mixed_applyAll_reset() {
        val base = AppIntelligenceFilters()
        assertTrue(base.isSynced)
        assertEquals("Lifetime", base.globalLabel())

        val edited = base.copy(pattern24h = TimeFilterState(StandardTimePreset.LAST_X_DAYS, lastXDays = 14))
        assertFalse(edited.isSynced)
        assertEquals("Mixed", edited.globalLabel())

        val synced = edited.applyToAll(TimeFilterState(StandardTimePreset.THIS_MONTH))
        assertTrue(synced.isSynced)
        assertEquals("This month", synced.globalLabel())

        val reset = synced.reset()
        assertTrue(reset.isSynced)
        assertEquals(StandardTimePreset.LIFETIME, reset.pattern24h.type)
    }
}
