package com.example

import com.example.data.db.AppDailyRecordRow
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.SessionTypes
import com.example.domain.AuthoritativeDayStatus
import com.example.domain.DistributionHistoryFilter
import com.example.domain.MultiweekSpan
import com.example.domain.TotalUsageSortOrder
import com.example.domain.TrendDirection
import com.example.domain.UnusualUsageFlag
import com.example.domain.WeeklyAnalyticsEngine
import com.example.domain.WeeklyAppMetric
import com.example.domain.WeeklyCalendarUtils
import com.example.domain.WeeklyStatisticsEngine
import com.example.domain.WeeklySubTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class WeeklyAnalyticsTest {

    private val utc = TimeZone.getTimeZone("UTC")
    private val hr = 3_600_000L

    private fun dailyRow(
        date: String,
        screenOnMs: Long,
        screenOffMs: Long = 3_600_000L,
        wholeMah: Double? = 400.0,
        appMah: Double? = 320.0,
        energyJ: Double? = 5_500.0,
        wifiRx: Long? = 50_000_000L,
        wifiTx: Long? = 10_000_000L,
        mobileRx: Long? = 20_000_000L,
        mobileTx: Long? = 5_000_000L
    ): DailyAggregateEntity {
        val p = date.split("-")
        return DailyAggregateEntity(
            localDate = date,
            year = p[0].toInt(),
            month = p[1].toInt(),
            dayOfMonth = p[2].toInt(),
            screenOnMs = screenOnMs,
            screenOffMs = screenOffMs,
            combinedAppForegroundMs = screenOnMs,
            appsUsedCount = if (screenOnMs > 0L) 5 else 0,
            totalSessions = if (screenOnMs > 0L) 10 else 0,
            wholeDeviceDischargeMah = wholeMah,
            appAttributedMah = appMah,
            screenOffDischargeMah = 40.0,
            unallocatedMah = 40.0,
            totalEnergyJ = energyJ,
            chargingSessionsCount = 1,
            wifiRxBytes = wifiRx,
            wifiTxBytes = wifiTx,
            mobileRxBytes = mobileRx,
            mobileTxBytes = mobileTx,
            usbConnectionsCount = 0
        )
    }

    @Test
    fun satToFriWeekCalendar_enforcesConsistentBoundariesAndExcludesFutureDates() {
        // 2026-12-15 is Tuesday -> Sat-Fri week is 2026-12-12 (Sat) to 2026-12-18 (Fri)
        assertEquals(3, WeeklyCalendarUtils.weekdayIndexSatToFri("2026-12-15", utc))
        assertEquals("2026-12-12", WeeklyCalendarUtils.startOfSatFriWeek("2026-12-15", utc))
        assertEquals("2026-12-18", WeeklyCalendarUtils.endOfSatFriWeek("2026-12-15", utc))
        assertEquals(0, WeeklyCalendarUtils.weekdayIndexSatToFri("2026-12-12", utc)) // Saturday
        assertEquals(6, WeeklyCalendarUtils.weekdayIndexSatToFri("2026-12-18", utc)) // Friday

        val rows = listOf(
            dailyRow("2026-12-12", 4 * hr),
            dailyRow("2026-12-13", 6 * hr),
            // 2026-12-14 deliberately MISSING (no row, no tracking evidence)
            dailyRow("2026-12-15", 2 * hr) // today (in-progress)
        )
        val summary = WeeklyAnalyticsEngine.buildWeekWindowSummary(
            anyDateInWeek = "2026-12-15",
            todayDate = "2026-12-15",
            dailyMap = rows.associateBy { it.localDate },
            trackingEvidenceDates = emptySet(),
            liveToday = null,
            tz = utc
        )
        assertTrue(summary.isCurrentWeek)
        assertFalse(summary.isCompleteWeek)
        assertEquals(4, summary.occurredDaysCount) // Sat, Sun, Mon, Tue
        assertEquals(3, summary.futureDaysCount)   // Wed, Thu, Fri
        assertEquals(3, summary.eligibleDaysCount) // Sat, Sun, Tue (Mon is MISSING!)
        assertEquals(1, summary.missingDaysCount)
        assertEquals(12 * hr, summary.totalScreenOnMs)
        // Average MUST divide by 3 eligible days (4h), NEVER by 7 or 4!
        assertEquals((4 * hr).toDouble(), summary.avgPerEligibleDayMs!!, 1.0)
        assertEquals(AuthoritativeDayStatus.MISSING, summary.days[2].status)
        assertNull(summary.days[2].screenOnMs)
        assertEquals(AuthoritativeDayStatus.FUTURE, summary.days[4].status)
        assertNull(summary.days[4].screenOnMs)
    }

    @Test
    fun confirmedZeroUsage_distinguishedStrictlyFromMissingRecords() {
        val rows = listOf(
            dailyRow("2026-12-05", 5 * hr),
            // Confirmed zero day: tracking present (screenOffMs > 0), screenOnMs = 0
            dailyRow("2026-12-06", 0L, screenOffMs = 24 * hr, wholeMah = 120.0)
            // 2026-12-07 has no record anywhere -> MISSING
        )
        val total = WeeklyAnalyticsEngine.buildTotalUsageAnalytics(
            startDate = "2026-12-05",
            endDate = "2026-12-07",
            sortOrder = TotalUsageSortOrder.DATE_DESC,
            todayDate = "2026-12-15",
            dailyMap = rows.associateBy { it.localDate },
            trackingEvidenceDates = emptySet(),
            liveToday = null,
            tz = utc
        )
        assertEquals(2, total.eligibleDaysCount)
        assertEquals(1, total.activeDaysCount)
        assertEquals(1, total.confirmedZeroDaysCount)
        assertEquals(1, total.missingDaysCount)
        // Calendar-day avg = 5h / 2 eligible = 2.5h; Active-day avg = 5h / 1 active = 5h
        assertEquals(2.5 * hr, total.calendarDayAverageMs!!, 1.0)
        assertEquals(5.0 * hr, total.activeDayAverageMs!!, 1.0)
    }

    @Test
    fun twelveDurationBands_exactMutuallyExclusiveBoundariesAndValidationFlag() {
        // Exact boundary checks
        assertEquals(0, WeeklyStatisticsEngine.classifyDurationBandIndex(0L))
        assertEquals(0, WeeklyStatisticsEngine.classifyDurationBandIndex(2 * hr))      // Exactly 2h -> Band 0
        assertEquals(1, WeeklyStatisticsEngine.classifyDurationBandIndex(2 * hr + 1L)) // > 2h -> Band 1
        assertEquals(1, WeeklyStatisticsEngine.classifyDurationBandIndex(4 * hr))      // Exactly 4h -> Band 1
        assertEquals(2, WeeklyStatisticsEngine.classifyDurationBandIndex(4 * hr + 1L)) // > 4h -> Band 2
        assertEquals(2, WeeklyStatisticsEngine.classifyDurationBandIndex(6 * hr))      // Exactly 6h -> Band 2
        assertEquals(11, WeeklyStatisticsEngine.classifyDurationBandIndex(24 * hr))    // Exactly 24h -> Band 11
        assertEquals(-1, WeeklyStatisticsEngine.classifyDurationBandIndex(24 * hr + 1L)) // >24h -> flagged!

        val dist = WeeklyStatisticsEngine.computeDurationDistribution(
            eligibleDailyRecords = listOf(
                "2026-12-01" to 2 * hr,
                "2026-12-02" to 4 * hr,
                "2026-12-03" to 6 * hr,
                "2026-12-04" to 24 * hr,
                "2026-12-05" to (25 * hr) // invalid >24h -> flagged, NOT forced into Band 11
            ),
            confirmedZeroCount = 0,
            missingDaysCount = 2
        )
        assertEquals(4, dist.eligibleDaysCount)
        assertEquals(listOf("2026-12-05"), dist.invalidOver24hDates)
        assertEquals(4, dist.bands.sumOf { it.dayCount })
        assertEquals(100.0, dist.bands.sumOf { it.percentageOfEligible }, 0.01)
        assertEquals(1, dist.bands[0].dayCount)
        assertEquals(1, dist.bands[1].dayCount)
        assertEquals(1, dist.bands[2].dayCount)
        assertEquals(1, dist.bands[11].dayCount)
        // Cumulative thresholds extend from 2h through 24h in 2-hour steps
        assertEquals(listOf(2, 4, 6, 8, 10, 12, 14, 16, 18, 20, 22, 24), dist.cumulativeThresholds.map { it.thresholdHours })
        assertEquals(4, dist.cumulativeThresholds.first { it.thresholdHours == 2 }.dayCount)
        assertEquals(3, dist.cumulativeThresholds.first { it.thresholdHours == 4 }.dayCount)
        assertEquals(2, dist.cumulativeThresholds.first { it.thresholdHours == 6 }.dayCount)
        assertEquals(1, dist.cumulativeThresholds.first { it.thresholdHours == 12 }.dayCount)
        assertEquals(1, dist.cumulativeThresholds.first { it.thresholdHours == 24 }.dayCount)

        // Sub-2h day (<2h) must NOT count in "At least 2 hours"; 15h32m day counts up to 14h and 0 for 16h..24h
        val twoDayDist = WeeklyStatisticsEngine.computeDurationDistribution(
            eligibleDailyRecords = listOf(
                "2026-12-15" to (15 * hr + 32 * 60_000L),
                "2026-12-16" to (50 * 60_000L)
            ),
            confirmedZeroCount = 0,
            missingDaysCount = 0
        )
        assertEquals(1, twoDayDist.cumulativeThresholds.first { it.thresholdHours == 2 }.dayCount)
        assertEquals(50.0, twoDayDist.cumulativeThresholds.first { it.thresholdHours == 2 }.percentageOfEligible, 0.01)
        assertEquals(1, twoDayDist.cumulativeThresholds.first { it.thresholdHours == 14 }.dayCount)
        assertEquals(0, twoDayDist.cumulativeThresholds.first { it.thresholdHours == 16 }.dayCount)
        assertEquals(0, twoDayDist.cumulativeThresholds.first { it.thresholdHours == 24 }.dayCount)
    }

    @Test
    fun descriptiveStats_exactMeanMedianQuartilesSampleSdCvAndCi() {
        // Known dataset: [2, 4, 4, 4, 5, 5, 7, 9] -> n=8, mean=5.0, sample variance=32/7, s=2.13809, CV=42.76%
        val stats = WeeklyStatisticsEngine.computeDescriptiveStats(
            listOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0)
        )
        assertEquals(8, stats.sampleCount)
        assertEquals(5.0, stats.mean!!, 1e-6)
        assertEquals(4.5, stats.median!!, 1e-6)
        assertEquals(2.0, stats.min!!, 1e-6)
        assertEquals(9.0, stats.max!!, 1e-6)
        assertEquals(4.0, stats.q1!!, 1e-6) // R-7: idx = 0.25*7 = 1.75 -> 4.0
        assertEquals(5.5, stats.q3!!, 1e-6) // R-7: idx = 0.75*7 = 5.25 -> 5 + 0.25*(7-5) = 5.5
        assertEquals(1.5, stats.iqr!!, 1e-6)
        assertEquals(2.1380899, stats.sampleStdDev!!, 1e-4)
        assertEquals(42.7618, stats.coefficientOfVariationPct!!, 0.01)
        assertNotNull(stats.confidenceInterval95)
        // 95% t-interval: 5.0 +/- 2.3646 * (2.13809 / sqrt(8)) = [3.2125, 6.7875]
        assertEquals(3.2125, stats.confidenceInterval95!!.lower, 0.02)
        assertEquals(6.7875, stats.confidenceInterval95!!.upper, 0.02)

        // Zero mean -> CV MUST be null (never divides by zero)
        val zeroStats = WeeklyStatisticsEngine.computeDescriptiveStats(listOf(0.0, 0.0, 0.0))
        assertNull(zeroStats.coefficientOfVariationPct)
        assertNull(zeroStats.confidenceInterval95) // n < 5 suppressed

        // n = 1 -> SD and CV must be null
        val single = WeeklyStatisticsEngine.computeDescriptiveStats(listOf(10.0))
        assertNull(single.sampleStdDev)
        assertNull(single.coefficientOfVariationPct)
    }

    @Test
    fun matchedWeekComparison_leaveOneOutZScoreAndLinearTrend() {
        // Build 7 complete weeks (Sat–Fri) with steady +30m/day/week increase, plus current incomplete week (Sat..Tue)
        val firstSat = "2026-10-24"
        val rows = mutableListOf<DailyAggregateEntity>()
        for (w in 0 until 7) {
            val baseHours = 3.0 + w * 0.5 // 3.0h, 3.5h, ..., 6.0h
            for (d in 0 until 7) {
                val date = WeeklyCalendarUtils.shiftLocalDate(firstSat, w * 7 + d, utc)
                rows.add(dailyRow(date, (baseHours * hr).toLong()))
            }
        }
        // Current incomplete week starts 2026-12-12 (Sat): Sat=7h, Sun=7h, Mon=7h, Tue=11h (extreme Tuesday)
        val currSat = "2026-12-12"
        rows.add(dailyRow("2026-12-12", 7 * hr))
        rows.add(dailyRow("2026-12-13", 7 * hr))
        rows.add(dailyRow("2026-12-14", 7 * hr))
        rows.add(dailyRow("2026-12-15", 11 * hr))

        val cmp = WeeklyAnalyticsEngine.buildWeeklyComparison(
            targetWeekStart = currSat,
            baselineWeekStart = null, // auto previous week (2026-12-05, all days 6h)
            multiweekSpan = MultiweekSpan.LAST_8_WEEKS,
            customMultiweekStart = firstSat,
            customMultiweekEnd = "2026-12-15",
            todayDate = "2026-12-15",
            dailyMap = rows.associateBy { it.localDate },
            trackingEvidenceDates = emptySet(),
            liveToday = null,
            tz = utc
        )
        assertTrue(cmp.isIncompleteComparison)
        // Matched week compares Sat, Sun, Mon, Tue (4 common weekdays):
        // Target matched avg = (7+7+7+11)/4 = 8h; Baseline matched avg = 6h -> +2h/day (+33.33%)
        assertEquals(4, cmp.matchedComparison.comparableDaysCount)
        assertEquals(8.0 * hr, cmp.matchedComparison.targetMatchedAvgMs!!, 1.0)
        assertEquals(6.0 * hr, cmp.matchedComparison.baselineMatchedAvgMs!!, 1.0)
        assertEquals(2.0 * hr, cmp.matchedComparison.absoluteAvgDiffMs!!, 1.0)
        assertEquals(33.333, cmp.matchedComparison.percentageChange!!, 0.05)

        // Tuesday (idx 3) leave-one-out baseline has the 7 prior Tuesdays [3.0h..6.0h], mean=4.5h, SD=1.08h -> Z > 5, UNUSUALLY_HIGH
        val tueDev = cmp.weekdayPairs[3].historicalDeviation!!
        assertEquals(7, tueDev.historicalSampleCount)
        assertEquals(4.5 * hr, tueDev.historicalMeanMs!!, 1.0)
        assertTrue(tueDev.zScore!! > 5.0)
        assertEquals(UnusualUsageFlag.UNUSUALLY_HIGH, tueDev.unusualFlag)

        // Linear regression across 7 complete weeks: exact +30 min/day/week slope, R^2 = 1.0
        assertEquals(7, cmp.linearTrend.completeWeeksUsed)
        assertEquals(TrendDirection.INCREASING, cmp.linearTrend.direction)
        assertEquals(30.0, cmp.linearTrend.slopePerWeek!! / 60_000.0, 0.01)
        assertEquals(1.0, cmp.linearTrend.rSquared!!, 0.001)
    }

    @Test
    fun appRankingAndResourceSessionIntersection_useExactMetricDenominators() {
        val appRows = listOf(
            AppDailyRecordRow("com.app.chat", "Chat", false, "2026-12-12", 2 * hr, 2 * hr, 0L, 5, 5, 100.0, 1400.0, 10_000L, 2_000L, 900_000L, 100_000L),
            AppDailyRecordRow("com.app.video", "Video", false, "2026-12-12", 1 * hr, 1 * hr, 0L, 2, 2, 300.0, 4200.0, 900_000L, 100_000L, 0L, 0L)
        )
        // Ranking by Screen Time: Chat 66.7%, Video 33.3%
        val byTime = WeeklyAnalyticsEngine.buildWeeklyAppAnalytics("2026-12-12", "2026-12-18", WeeklyAppMetric.SCREEN_TIME, false, false, appRows) { it }
        assertEquals("com.app.chat", byTime.items[0].packageName)
        assertEquals(66.67, byTime.items[0].shareOfMetricPct!!, 0.1)

        // Ranking by Battery: Video 75.0%, Chat 25.0% (must NOT show screen-time %!)
        val byBat = WeeklyAnalyticsEngine.buildWeeklyAppAnalytics("2026-12-12", "2026-12-18", WeeklyAppMetric.BATTERY, false, false, appRows) { it }
        assertEquals("com.app.video", byBat.items[0].packageName)
        assertEquals(75.0, byBat.items[0].shareOfMetricPct!!, 0.1)

        // Ranking by Mobile Data: Chat 100% (1,000,000 B); Video excluded (0 B)
        val byMob = WeeklyAnalyticsEngine.buildWeeklyAppAnalytics("2026-12-12", "2026-12-18", WeeklyAppMetric.MOBILE_DATA, false, false, appRows) { it }
        assertEquals(1, byMob.items.size)
        assertEquals("com.app.chat", byMob.items[0].packageName)
        assertEquals(100.0, byMob.items[0].shareOfMetricPct!!, 0.01)

        // Boundary-crossing charging session: starts 30m before periodStart, ends 30m inside -> only 30m counted!
        val periodStart = 1_765_500_000_000L
        val periodEnd = periodStart + 7 * 24 * hr
        val crossingSession = BatterySessionEntity(
            id = 99L,
            sessionType = SessionTypes.CHARGING,
            startTime = periodStart - 30 * 60_000L,
            endTime = periodStart + 30 * 60_000L,
            localDate = "2026-12-12",
            initialPct = 20,
            finalPct = 80,
            initialChargeMah = 1000.0,
            finalChargeMah = 4000.0,
            deltaMah = 3000.0,
            durationMs = 60 * 60_000L,
            activeDurationMs = 60 * 60_000L,
            screenOnMs = 0L,
            screenOffMs = 60 * 60_000L,
            screenOnMah = null,
            screenOffMah = null,
            screenOnEnergyJ = null,
            screenOffEnergyJ = null,
            powerSource = "AC",
            avgCurrentMa = 3000.0,
            avgPowerW = 12.0,
            minPowerW = 10.0,
            maxPowerW = 15.0,
            screenOnMinPowerW = null,
            screenOnAvgPowerW = null,
            screenOnMaxPowerW = null,
            screenOffMinPowerW = 10.0,
            screenOffAvgPowerW = 12.0,
            screenOffMaxPowerW = 15.0,
            totalEnergyJ = 43200.0,
            avgTempC = 33.0,
            sampleCount = 60,
            isFinalized = true
        )
        val sliced = WeeklyAnalyticsEngine.sliceBatterySessionsForPeriod(
            sessions = listOf(crossingSession),
            sessionType = SessionTypes.CHARGING,
            periodStartEpochMs = periodStart,
            periodEndEpochMs = periodEnd,
            nowMs = periodEnd
        )
        assertEquals(1, sliced.sessionCount)
        assertEquals(30 * 60_000L, sliced.totalDurationMs)
        assertEquals(1500.0, sliced.totalDeltaMah!!, 1.0)
        assertTrue(sliced.sessions[0].wasClippedAtBoundary)
    }

    @Test
    fun independentSection54Filter_resolvesAllTimeAndRelativeRangesIndependently() {
        val rows = listOf(
            dailyRow("2025-11-01", 3 * hr),
            dailyRow("2026-12-10", 5 * hr),
            dailyRow("2026-12-15", 7 * hr)
        )
        val dailyMap = rows.associateBy { it.localDate }

        val (allStart, allEnd, allDist) = WeeklyAnalyticsEngine.buildIndependentDurationDistribution(
            filter = DistributionHistoryFilter.ALL_TIME,
            customStart = "",
            customEnd = "",
            dailyMap = dailyMap,
            trackingEvidenceDates = emptySet(),
            todayDate = "2026-12-15",
            liveToday = null,
            tz = utc
        )
        assertEquals("2025-11-01", allStart)
        assertEquals("2026-12-15", allEnd)
        assertEquals(3, allDist.eligibleDaysCount)

        val (d7Start, d7End, d7Dist) = WeeklyAnalyticsEngine.buildIndependentDurationDistribution(
            filter = DistributionHistoryFilter.LAST_7_DAYS,
            customStart = "",
            customEnd = "",
            dailyMap = dailyMap,
            trackingEvidenceDates = emptySet(),
            todayDate = "2026-12-15",
            liveToday = null,
            tz = utc
        )
        assertEquals("2026-12-09", d7Start)
        assertEquals("2026-12-15", d7End)
        assertEquals(2, d7Dist.eligibleDaysCount)
        assertEquals(12, allDist.cumulativeThresholds.size)
        assertEquals(
            listOf(WeeklySubTab.OVERVIEW, WeeklySubTab.WEEKDAYS, WeeklySubTab.DISTRIBUTION, WeeklySubTab.COMPARE),
            WeeklySubTab.entries
        )
    }

    @Test
    fun deletedDay_excludedFromAllWeeklyAnalyticsUntilRestored() {
        // Scenario: user deleted 2026-12-14 (Monday) completely to start fresh from 2026-12-15 (Tuesday)
        val afterDeleteRows = listOf(
            dailyRow("2026-12-15", 15 * hr + 32 * 60_000L), // Tue
            dailyRow("2026-12-16", 30 * 60_000L)            // Wed (today)
        )
        val afterDeleteMap = afterDeleteRows.associateBy { it.localDate }

        // Deleted Monday must be MISSING (never CONFIRMED_ZERO)
        val monRecord = WeeklyAnalyticsEngine.buildAuthoritativeDayRecord(
            localDate = "2026-12-14",
            todayDate = "2026-12-16",
            dailyMap = afterDeleteMap,
            trackingEvidenceDates = emptySet(),
            liveToday = null,
            tz = utc
        )
        assertEquals(AuthoritativeDayStatus.MISSING, monRecord.status)
        assertNull(monRecord.screenOnMs)
        assertFalse(monRecord.isEligibleObservation)

        // Day-Based Averages: only Tue and Wed are counted (2 eligible days total; Mon n=0, 0 confirmed zero)
        val allEligible = WeeklyAnalyticsEngine.buildAllEligibleHistoricalDays(
            dailyRows = afterDeleteRows,
            trackingEvidenceDates = emptySet(),
            todayDate = "2026-12-16",
            liveToday = null,
            tz = utc
        )
        assertEquals(2, allEligible.size)
        val dayAvg = WeeklyAnalyticsEngine.buildDayBasedAverages(allEligible)
        val monEntry = dayAvg.entries[2] // Sat=0, Sun=1, Mon=2
        assertEquals(0, monEntry.stats.sampleCount)
        assertEquals(0, monEntry.confirmedZeroCount)
        assertEquals(0, monEntry.activeCount)
        assertNull(monEntry.stats.mean)
        // Lowest average must be Wed (30m), NOT Mon (0m)
        assertEquals(4, dayAvg.lowestAvgWeekday?.weekdayIndexSatToFri)

        // Weekly Overview & Section 5.4 Distribution must also count only 2 eligible days
        val weekSummary = WeeklyAnalyticsEngine.buildWeekWindowSummary(
            anyDateInWeek = "2026-12-16",
            todayDate = "2026-12-16",
            dailyMap = afterDeleteMap,
            trackingEvidenceDates = emptySet(),
            liveToday = null,
            tz = utc
        )
        assertEquals(2, weekSummary.eligibleDaysCount)
        assertEquals(0, weekSummary.confirmedZeroDaysCount)

        val (distStart, distEnd, dist) = WeeklyAnalyticsEngine.buildIndependentDurationDistribution(
            filter = DistributionHistoryFilter.ALL_TIME,
            customStart = "",
            customEnd = "",
            dailyMap = afterDeleteMap,
            trackingEvidenceDates = emptySet(),
            todayDate = "2026-12-16",
            liveToday = null,
            tz = utc
        )
        assertEquals("2026-12-15", distStart)
        assertEquals("2026-12-16", distEnd)
        assertEquals(2, dist.eligibleDaysCount)
        assertEquals(0, dist.confirmedZeroDaysCount)

        // Once 2026-12-14 is re-imported via Restore, Monday reappears immediately
        val restoredRows = listOf(dailyRow("2026-12-14", 4 * hr)) + afterDeleteRows
        val restoredEligible = WeeklyAnalyticsEngine.buildAllEligibleHistoricalDays(
            dailyRows = restoredRows,
            trackingEvidenceDates = emptySet(),
            todayDate = "2026-12-16",
            liveToday = null,
            tz = utc
        )
        assertEquals(3, restoredEligible.size)
        val restoredDayAvg = WeeklyAnalyticsEngine.buildDayBasedAverages(restoredEligible)
        assertEquals(1, restoredDayAvg.entries[2].stats.sampleCount)
        assertEquals((4 * hr).toDouble(), restoredDayAvg.entries[2].stats.mean!!, 1.0)
    }
}
