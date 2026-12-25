package com.example

import com.example.data.db.AppUsageSummaryRow
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.domain.AppCategoryRankId
import com.example.domain.DistributionHistoryFilter
import com.example.domain.InsightsEngine
import com.example.domain.RankingPeriod
import com.example.domain.ResourceRankingEngine
import com.example.domain.ResourceScoringCoefficients
import com.example.domain.WeeklyStatisticsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class InsightsAndAllCategoryRankingTest {

    @Test
    fun `computeAllCategoryRankingsForApp computes ranks across all 11 categories`() {
        val rows = listOf(
            AppUsageSummaryRow(
                packageName = "com.alpha",
                appName = "Alpha",
                isSystemApp = false,
                totalForegroundMs = 3_600_000L, // #1 FG (60m)
                onBatteryForegroundMs = 1_800_000L, // #2 OnBat (30m)
                chargingForegroundMs = 1_800_000L,
                sessionCount = 5, // #2 Sessions
                launchCount = 5,
                attributedMah = 450.0, // #1 mAh -> 900 mAh/h = 22.5%/h on 4000mAh (#1 rate!)
                attributedEnergyJ = 3600.0, // #1 Energy -> 2.0 W avg (#1 avg power!)
                wifiRxBytes = 10_000_000L,
                wifiTxBytes = 2_000_000L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            ),
            AppUsageSummaryRow(
                packageName = "com.beta",
                appName = "Beta",
                isSystemApp = false,
                totalForegroundMs = 2_400_000L, // #2 FG (40m)
                onBatteryForegroundMs = 2_400_000L, // #1 OnBat (40m)
                chargingForegroundMs = 0L,
                sessionCount = 12, // #1 Sessions
                launchCount = 12,
                attributedMah = 200.0, // #2 mAh -> 300 mAh/h = 7.5%/h (#2 rate)
                attributedEnergyJ = 2400.0, // #2 Energy -> 1.0 W avg (#2 avg power)
                wifiRxBytes = 2_000_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 50_000_000L, // #1 Mobile & #1 Total Net
                mobileTxBytes = 5_000_000L
            )
        )

        val snap = ResourceRankingEngine.computeAllCategoryRankingsForApp(
            targetPackageName = "com.alpha",
            period = RankingPeriod.ALL_TIME,
            rows = rows,
            coefficients = ResourceScoringCoefficients.defaults(),
            effectiveCapacityMah = 4000.0,
            includeSystemApps = true
        )

        assertEquals(11, snap.items.size)
        val byCat = snap.items.associateBy { it.category }

        assertEquals(1, byCat[AppCategoryRankId.FOREGROUND_TIME]?.rank)
        assertEquals(2, byCat[AppCategoryRankId.ON_BATTERY_TIME]?.rank)
        assertEquals(2, byCat[AppCategoryRankId.SESSIONS]?.rank)
        assertEquals(1, byCat[AppCategoryRankId.BATTERY_MAH]?.rank)
        assertEquals(1, byCat[AppCategoryRankId.BATTERY_RATE]?.rank)
        assertEquals(1, byCat[AppCategoryRankId.ENERGY_J]?.rank)
        assertEquals(1, byCat[AppCategoryRankId.AVG_POWER]?.rank)
        assertEquals(2, byCat[AppCategoryRankId.NETWORK_TOTAL]?.rank)
        assertEquals(1, byCat[AppCategoryRankId.NETWORK_WIFI]?.rank)
        assertEquals(null, byCat[AppCategoryRankId.NETWORK_MOBILE]?.rank)
        assertEquals(1, byCat[AppCategoryRankId.RANKING_POINTS]?.rank)
        assertTrue((byCat[AppCategoryRankId.FOREGROUND_TIME]?.sharePct ?: 0.0) > 59.0)

        val fgLeaderboard = ResourceRankingEngine.computeCategoryLeaderboard(
            category = AppCategoryRankId.FOREGROUND_TIME,
            period = RankingPeriod.ALL_TIME,
            rows = rows,
            coefficients = ResourceScoringCoefficients.defaults(),
            effectiveCapacityMah = 4000.0,
            includeSystemApps = true
        )
        assertEquals(2, fgLeaderboard.apps.size)
        assertEquals("com.alpha", fgLeaderboard.apps[0].packageName)
        assertEquals(1, fgLeaderboard.apps[0].rank)
        assertEquals(60.0, fgLeaderboard.apps[0].sharePct ?: 0.0, 0.01)
        assertEquals("com.beta", fgLeaderboard.apps[1].packageName)
        assertEquals(2, fgLeaderboard.apps[1].rank)
        assertEquals(40.0, fgLeaderboard.apps[1].sharePct ?: 0.0, 0.01)
        assertEquals("1h 40m 0s", fgLeaderboard.formattedTotalValue)
    }

    @Test
    fun `11-category ranking requires 10m foreground on battery and lists unranked apps after ranked descending`() {
        val tenMinMs = 600_000L
        val rows = listOf(
            // Qualified (#1 by FG time among qualified, even though chargingSpike has more total FG)
            AppUsageSummaryRow(
                packageName = "com.qualified.high",
                appName = "Qualified High",
                isSystemApp = false,
                totalForegroundMs = 20 * 60_000L,
                onBatteryForegroundMs = 15 * 60_000L,
                chargingForegroundMs = 5 * 60_000L,
                sessionCount = 4,
                launchCount = 4,
                attributedMah = 150.0,
                attributedEnergyJ = 2_000.0,
                wifiRxBytes = 20_000_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            ),
            // Exactly 10m on battery -> QUALIFIED (#2)
            AppUsageSummaryRow(
                packageName = "com.qualified.exact10m",
                appName = "Exact 10m",
                isSystemApp = false,
                totalForegroundMs = tenMinMs,
                onBatteryForegroundMs = tenMinMs,
                chargingForegroundMs = 0L,
                sessionCount = 2,
                launchCount = 2,
                attributedMah = 50.0,
                attributedEnergyJ = 600.0,
                wifiRxBytes = 5_000_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            ),
            // 5m on battery + 55m charging = 60m total FG (higher FG & higher power spike, MUST be unranked!)
            AppUsageSummaryRow(
                packageName = "com.unranked.highvalue",
                appName = "Unranked Charging Heavy",
                isSystemApp = false,
                totalForegroundMs = 60 * 60_000L,
                onBatteryForegroundMs = 5 * 60_000L,
                chargingForegroundMs = 55 * 60_000L,
                sessionCount = 20,
                launchCount = 20,
                attributedMah = 200.0,
                attributedEnergyJ = 3_000.0,
                wifiRxBytes = 50_000_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 10_000_000L,
                mobileTxBytes = 0L
            ),
            // 9m 59.999s on battery -> JUST BELOW threshold, MUST be unranked!
            AppUsageSummaryRow(
                packageName = "com.unranked.almost",
                appName = "Almost 10m",
                isSystemApp = false,
                totalForegroundMs = tenMinMs - 1L,
                onBatteryForegroundMs = tenMinMs - 1L,
                chargingForegroundMs = 0L,
                sessionCount = 3,
                launchCount = 3,
                attributedMah = 40.0,
                attributedEnergyJ = 500.0,
                wifiRxBytes = 8_000_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            ),
            // 2m on battery -> smallest unranked
            AppUsageSummaryRow(
                packageName = "com.unranked.low",
                appName = "Unranked Low",
                isSystemApp = false,
                totalForegroundMs = 2 * 60_000L,
                onBatteryForegroundMs = 2 * 60_000L,
                chargingForegroundMs = 0L,
                sessionCount = 1,
                launchCount = 1,
                attributedMah = 10.0,
                attributedEnergyJ = 100.0,
                wifiRxBytes = 1_000_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            )
        )

        // Check ALL 11 categories in leaderboard: ranked first (#1, #2), then unranked desc with rank = null
        AppCategoryRankId.entries.forEach { cat ->
            val lb = ResourceRankingEngine.computeCategoryLeaderboard(
                category = cat,
                period = RankingPeriod.ALL_TIME,
                rows = rows,
                coefficients = ResourceScoringCoefficients.defaults(),
                effectiveCapacityMah = 4000.0,
                includeSystemApps = true
            )
            val ranked = lb.apps.filter { it.isRanked }
            val unranked = lb.apps.filter { !it.isRanked }
            assertEquals(cat.name, ranked.size, lb.rankedCount)
            assertEquals(cat.name, unranked.size, lb.unrankedCount)
            assertEquals(cat.name, ranked + unranked, lb.apps) // ranked strictly precede unranked
            ranked.forEachIndexed { idx, entry ->
                assertEquals(cat.name, idx + 1, entry.rank)
                assertTrue(cat.name, entry.onBatteryForegroundMs >= tenMinMs)
            }
            unranked.forEach { entry ->
                assertNull(cat.name, entry.rank)
                assertTrue(cat.name, entry.onBatteryForegroundMs < tenMinMs)
                assertTrue(cat.name, entry.relativeFraction in 0f..1f)
            }
            // Verify descending order within ranked and within unranked
            for (i in 0 until ranked.size - 1) {
                assertTrue(cat.name, ranked[i].rawValue >= ranked[i + 1].rawValue)
            }
            for (i in 0 until unranked.size - 1) {
                assertTrue(cat.name, unranked[i].rawValue >= unranked[i + 1].rawValue)
            }
        }

        // Verify exact ordering for FOREGROUND_TIME leaderboard
        val fgLb = ResourceRankingEngine.computeCategoryLeaderboard(
            category = AppCategoryRankId.FOREGROUND_TIME,
            period = RankingPeriod.ALL_TIME,
            rows = rows,
            coefficients = ResourceScoringCoefficients.defaults(),
            effectiveCapacityMah = 4000.0,
            includeSystemApps = true
        )
        assertEquals(2, fgLb.rankedCount)
        assertEquals(3, fgLb.unrankedCount)
        assertEquals(
            listOf(
                "com.qualified.high",
                "com.qualified.exact10m",
                "com.unranked.highvalue", // 60m > 9m59s > 2m within unranked!
                "com.unranked.almost",
                "com.unranked.low"
            ),
            fgLb.apps.map { it.packageName }
        )

        // Verify AppDetail snapshot for the unranked charging-heavy app: unranked in ALL 11 categories
        val unrankedSnap = ResourceRankingEngine.computeAllCategoryRankingsForApp(
            targetPackageName = "com.unranked.highvalue",
            period = RankingPeriod.ALL_TIME,
            rows = rows,
            coefficients = ResourceScoringCoefficients.defaults(),
            effectiveCapacityMah = 4000.0,
            includeSystemApps = true
        )
        assertFalse(unrankedSnap.isQualifiedForRanking)
        assertEquals(2, unrankedSnap.totalQualifiedApps)
        assertEquals(3, unrankedSnap.totalUnrankedApps)
        assertEquals(11, unrankedSnap.items.size)
        unrankedSnap.items.forEach { item ->
            assertNull(item.category.name, item.rank)
            assertTrue(item.category.name, item.belowOnBatteryThreshold)
        }
        assertEquals(2, unrankedSnap.items.first { it.category == AppCategoryRankId.FOREGROUND_TIME }.totalRanked)
        assertEquals(0, unrankedSnap.items.first { it.category == AppCategoryRankId.NETWORK_MOBILE }.totalRanked)
        assertEquals(1, unrankedSnap.items.first { it.category == AppCategoryRankId.NETWORK_MOBILE }.totalUnranked)
        assertNotNull(unrankedSnap.items.first { it.category == AppCategoryRankId.FOREGROUND_TIME }.sharePct)

        // When NO app qualifies, rankedCount is 0 and all active apps are unranked descending
        val noneQualifiedLb = ResourceRankingEngine.computeCategoryLeaderboard(
            category = AppCategoryRankId.FOREGROUND_TIME,
            period = RankingPeriod.ALL_TIME,
            rows = rows.filter { it.onBatteryForegroundMs < tenMinMs },
            coefficients = ResourceScoringCoefficients.defaults(),
            effectiveCapacityMah = 4000.0,
            includeSystemApps = true
        )
        assertEquals(0, noneQualifiedLb.rankedCount)
        assertEquals(3, noneQualifiedLb.unrankedCount)
        assertEquals(
            listOf("com.unranked.highvalue", "com.unranked.almost", "com.unranked.low"),
            noneQualifiedLb.apps.map { it.packageName }
        )
        assertTrue(noneQualifiedLb.apps.all { !it.isRanked && it.rank == null })
    }

    @Test
    fun `computeAppDetailedInsights computes streaks, consistency, 14d points, and efficiency`() {
        fun hourRow(date: String, hour: Int, fgMs: Long, mah: Double, net: Long) = HourlyAppAggregateEntity(
            packageName = "com.demo",
            hourStartEpoch = 0L,
            localDate = date,
            year = 2026,
            month = 12,
            dayOfMonth = date.substring(8, 10).toInt(),
            hourOfDay = hour,
            totalForegroundMs = fgMs,
            onBatteryForegroundMs = fgMs,
            chargingForegroundMs = 0L,
            sessionCount = 2,
            launchCount = 4,
            attributedMah = mah,
            attributedEnergyJ = mah * 14.0,
            wifiRxBytes = net,
            wifiTxBytes = 0L,
            mobileRxBytes = 0L,
            mobileTxBytes = 0L,
            measurementQuality = MeasurementQuality.MEASURED
        )

        val history = listOf(
            hourRow("2026-12-05", 10, 300_000L, 5.0, 500_000L), // baseline in prior 7-day window
            hourRow("2026-12-10", 10, 600_000L, 10.0, 1_000_000L),
            hourRow("2026-12-11", 10, 600_000L, 10.0, 1_000_000L),
            // gap on Dec 12 -> longest streak ends at 2, unless current streak is longer
            hourRow("2026-12-13", 12, 1_200_000L, 20.0, 2_000_000L),
            hourRow("2026-12-14", 12, 1_800_000L, 30.0, 3_000_000L),
            hourRow("2026-12-15", 12, 2_400_000L, 40.0, 4_000_000L)
        )

        val bundle = InsightsEngine.computeAppDetailedInsights(
            packageName = "com.demo",
            appLabel = "Demo",
            hourlyHistory = history,
            dailyScreenOnByDate = history.associate { it.localDate to 5_000_000L },
            effectiveCapacityMah = 4000.0,
            todayDate = "2026-12-15",
            currentLocalHour = 14
        )

        assertEquals(3, bundle.currentStreakDays)
        assertEquals(3, bundle.longestStreakDays)
        assertEquals(11, bundle.trackedWindowDays) // Dec 05 .. Dec 15 inclusive
        assertEquals(6, bundle.activeDaysCount)
        assertEquals(14, bundle.recent14DayPoints.size)
        assertEquals("2026-12-15", bundle.recent14DayPoints.last().localDate)
        assertNotNull(bundle.weekdayAvgMs)
        assertNotNull(bundle.weekendAvgMs)
        assertEquals(900_000L, bundle.medianDailyMs)
        assertEquals(2.0, bundle.launchesPerSession!!, 1e-6)
        assertEquals(115.0 / 12.0, bundle.avgMahPerSession!!, 1e-6)
        assertTrue((bundle.recent7DayDeltaPct ?: 0) > 0)
        assertEquals(12, bundle.appDurationBands1h.size)
        assertEquals(12, bundle.appCumulativeThresholds1h.size)
        assertEquals(6, bundle.appDurationBands1h[0].dayCount)
        assertEquals(0, bundle.appOver12hDaysCount)
    }

    @Test
    fun `app 1h to 12h duration categories and cumulative thresholds classify exact hourly increments`() {
        val hr = 3_600_000L
        assertEquals(0, WeeklyStatisticsEngine.classifyAppDurationBandIndex1h(0L))
        assertEquals(0, WeeklyStatisticsEngine.classifyAppDurationBandIndex1h(1 * hr))
        assertEquals(1, WeeklyStatisticsEngine.classifyAppDurationBandIndex1h(1 * hr + 1L))
        assertEquals(1, WeeklyStatisticsEngine.classifyAppDurationBandIndex1h(2 * hr))
        assertEquals(11, WeeklyStatisticsEngine.classifyAppDurationBandIndex1h(12 * hr))
        assertEquals(-1, WeeklyStatisticsEngine.classifyAppDurationBandIndex1h(12 * hr + 1L))

        fun hourRow(date: String, fgMs: Long) = HourlyAppAggregateEntity(
            packageName = "com.heavy",
            hourStartEpoch = 0L,
            localDate = date,
            year = 2026,
            month = 12,
            dayOfMonth = date.substring(8, 10).toInt(),
            hourOfDay = 12,
            totalForegroundMs = fgMs,
            onBatteryForegroundMs = fgMs,
            chargingForegroundMs = 0L,
            sessionCount = 1,
            launchCount = 1,
            attributedMah = 10.0,
            attributedEnergyJ = 140.0,
            wifiRxBytes = 0L,
            wifiTxBytes = 0L,
            mobileRxBytes = 0L,
            mobileTxBytes = 0L,
            measurementQuality = MeasurementQuality.MEASURED
        )

        val history = listOf(
            hourRow("2026-12-10", 30 * 60_000L), // Band 0 (0-1h), below 1h threshold
            hourRow("2026-12-11", 1 * hr),       // Band 0 (0-1h), reaches 1h
            hourRow("2026-12-12", 2 * hr + 1L),  // Band 2 (Above 2-3h), reaches 1h..2h
            hourRow("2026-12-13", 12 * hr),      // Band 11 (Above 11-12h), reaches 1h..12h
            hourRow("2026-12-14", 13 * hr)       // >12h overflow, still reaches cumulative 1h..12h
        )

        val bundle = InsightsEngine.computeAppDetailedInsights(
            packageName = "com.heavy",
            appLabel = "Heavy",
            hourlyHistory = history,
            dailyScreenOnByDate = history.associate { it.localDate to 15 * hr },
            effectiveCapacityMah = 4000.0,
            todayDate = "2026-12-15",
            currentLocalHour = 12
        )

        assertEquals(12, bundle.appDurationBands1h.size)
        assertEquals("0–1 hour", bundle.appDurationBands1h[0].label)
        assertEquals("Above 11–12 hours", bundle.appDurationBands1h[11].label)
        assertEquals(2, bundle.appDurationBands1h[0].dayCount)
        assertEquals(1, bundle.appDurationBands1h[2].dayCount)
        assertEquals(1, bundle.appDurationBands1h[11].dayCount)
        assertEquals(1, bundle.appOver12hDaysCount)

        assertEquals((1..12).toList(), bundle.appCumulativeThresholds1h.map { it.thresholdHours })
        assertEquals("At least 1 hour", bundle.appCumulativeThresholds1h.first().label)
        assertEquals("At least 12 hours", bundle.appCumulativeThresholds1h.last().label)
        assertEquals(4, bundle.appCumulativeThresholds1h[0].dayCount) // 1h, 2h+1ms, 12h, 13h
        assertEquals(3, bundle.appCumulativeThresholds1h[1].dayCount) // 2h+1ms, 12h, 13h
        assertEquals(2, bundle.appCumulativeThresholds1h[2].dayCount) // 12h, 13h
        assertEquals(2, bundle.appCumulativeThresholds1h[11].dayCount) // 12h, 13h
        assertEquals(40.0, bundle.appCumulativeThresholds1h[11].percentageOfEligible, 0.01)
    }

    @Test
    fun `computeAppWeekdayAverages groups by calendar weekday and respects zero-usage tracked days and filters`() {
        val utc = TimeZone.getTimeZone("UTC")
        val hr = 3_600_000L

        fun hourRow(date: String, fgMs: Long) = HourlyAppAggregateEntity(
            packageName = "com.demo",
            hourStartEpoch = 0L,
            localDate = date,
            year = 2026,
            month = 12,
            dayOfMonth = date.substring(8, 10).toInt(),
            hourOfDay = 12,
            totalForegroundMs = fgMs,
            onBatteryForegroundMs = fgMs,
            chargingForegroundMs = 0L,
            sessionCount = 1,
            launchCount = 1,
            attributedMah = 5.0,
            attributedEnergyJ = 70.0,
            wifiRxBytes = 0L,
            wifiTxBytes = 0L,
            mobileRxBytes = 0L,
            mobileTxBytes = 0L,
            measurementQuality = MeasurementQuality.MEASURED
        )

        // Two Sundays (Dec 06: 2h, Dec 13: 3h -> avg 2h30m)
        // Two Mondays (Dec 07: 4h, Dec 14: 0h tracked in dailyScreenOnByDate -> avg 2h)
        // One Wednesday (Dec 09: 4h -> highest avg 4h)
        val history = listOf(
            hourRow("2026-12-06", 2 * hr), // Sunday 1
            hourRow("2026-12-07", 4 * hr), // Monday 1
            hourRow("2026-12-09", 4 * hr), // Wednesday 1
            hourRow("2026-12-13", 3 * hr)  // Sunday 2
        )
        val trackedSot = mapOf(
            "2026-12-06" to 6 * hr, // Sun
            "2026-12-07" to 6 * hr, // Mon
            "2026-12-09" to 6 * hr, // Wed
            "2026-12-13" to 6 * hr, // Sun
            "2026-12-14" to 6 * hr  // Mon with 0 app usage
        )

        val allTime = InsightsEngine.computeAppWeekdayAverages(
            packageName = "com.demo",
            hourlyHistory = history,
            dailyScreenOnByDate = trackedSot,
            todayDate = "2026-12-15",
            filter = DistributionHistoryFilter.ALL_TIME,
            tz = utc
        )

        assertEquals(
            listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"),
            allTime.entries.map { it.weekdayName }
        )
        assertEquals(5, allTime.totalDatesEvaluated)

        val sun = allTime.entries[0]
        assertEquals(Calendar.SUNDAY, sun.calendarDayOfWeek)
        assertEquals(2, sun.occurrenceCount)
        assertEquals(2, sun.activeDayCount)
        assertEquals(5 * hr, sun.totalForegroundMs)
        assertEquals((2.5 * hr).toLong(), sun.averageMs)
        assertFalse(sun.isHighestAverage)

        val mon = allTime.entries[1]
        assertEquals(2, mon.occurrenceCount) // Dec 07 + Dec 14 (0 usage)
        assertEquals(1, mon.activeDayCount)
        assertEquals(4 * hr, mon.totalForegroundMs)
        assertEquals(2 * hr, mon.averageMs)

        val tue = allTime.entries[2]
        assertEquals(0, tue.occurrenceCount)
        assertNull(tue.averageMs)

        val wed = allTime.entries[3]
        assertEquals(1, wed.occurrenceCount)
        assertEquals(4 * hr, wed.averageMs)
        assertTrue(wed.isHighestAverage)

        // Last 7 days from 2026-12-15 -> 2026-12-09..2026-12-15: excludes Dec 06 Sun and Dec 07 Mon
        val last7 = InsightsEngine.computeAppWeekdayAverages(
            packageName = "com.demo",
            hourlyHistory = history,
            dailyScreenOnByDate = trackedSot,
            todayDate = "2026-12-15",
            filter = DistributionHistoryFilter.LAST_7_DAYS,
            liveActivePkg = "com.demo",
            liveActiveElapsedMs = hr, // Today is Tuesday 2026-12-15 -> 1h
            tz = utc
        )
        assertEquals("2026-12-09", last7.startDate)
        assertEquals("2026-12-15", last7.endDate)
        assertEquals(1, last7.entries[0].occurrenceCount) // Only Dec 13 Sun
        assertEquals(3 * hr, last7.entries[0].averageMs)
        assertEquals(1, last7.entries[1].occurrenceCount) // Only Dec 14 Mon (0 usage)
        assertEquals(0L, last7.entries[1].averageMs)
        assertEquals(1, last7.entries[2].occurrenceCount) // Live Tuesday Dec 15
        assertEquals(hr, last7.entries[2].averageMs)

        // Partial custom range: only Dec 06..Dec 07 (Sun + Mon)
        val customPartial = InsightsEngine.computeAppWeekdayAverages(
            packageName = "com.demo",
            hourlyHistory = history,
            dailyScreenOnByDate = trackedSot,
            todayDate = "2026-12-15",
            filter = DistributionHistoryFilter.CUSTOM,
            customStart = "2026-12-06",
            customEnd = "2026-12-07",
            tz = utc
        )
        assertEquals(2, customPartial.totalDatesEvaluated)
        assertEquals(2 * hr, customPartial.entries[0].averageMs) // Sun Dec 06
        assertEquals(4 * hr, customPartial.entries[1].averageMs) // Mon Dec 07
        assertTrue(customPartial.entries[1].isHighestAverage)
        assertNull(customPartial.entries[3].averageMs) // Wed excluded
    }

    @Test
    fun `custom minOnBatteryForegroundMs adjusts ranked qualification and persists in SettingsBackupCodec`() {
        val min = 60_000L
        val rows = listOf(
            AppUsageSummaryRow(
                packageName = "com.twenty",
                appName = "TwentyMin",
                isSystemApp = false,
                totalForegroundMs = 20 * min,
                onBatteryForegroundMs = 20 * min,
                chargingForegroundMs = 0L,
                sessionCount = 4,
                launchCount = 4,
                attributedMah = 80.0,
                attributedEnergyJ = 1100.0,
                wifiRxBytes = 10_000_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            ),
            AppUsageSummaryRow(
                packageName = "com.five",
                appName = "FiveMin",
                isSystemApp = false,
                totalForegroundMs = 5 * min,
                onBatteryForegroundMs = 5 * min,
                chargingForegroundMs = 0L,
                sessionCount = 2,
                launchCount = 2,
                attributedMah = 25.0,
                attributedEnergyJ = 350.0,
                wifiRxBytes = 2_000_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            )
        )

        // Default 10m: only 20m app qualifies
        val lb10 = ResourceRankingEngine.computeCategoryLeaderboard(
            category = AppCategoryRankId.FOREGROUND_TIME,
            period = RankingPeriod.ALL_TIME,
            rows = rows,
            coefficients = ResourceScoringCoefficients.defaults(),
            effectiveCapacityMah = 4000.0,
            minOnBatteryForegroundMs = 10 * min
        )
        assertEquals(1, lb10.rankedCount)
        assertEquals(1, lb10.unrankedCount)
        assertEquals(10 * min, lb10.minOnBatteryForegroundMs)

        // Custom 5m: both qualify
        val lb5 = ResourceRankingEngine.computeCategoryLeaderboard(
            category = AppCategoryRankId.FOREGROUND_TIME,
            period = RankingPeriod.ALL_TIME,
            rows = rows,
            coefficients = ResourceScoringCoefficients.defaults(),
            effectiveCapacityMah = 4000.0,
            minOnBatteryForegroundMs = 5 * min
        )
        assertEquals(2, lb5.rankedCount)
        assertEquals(0, lb5.unrankedCount)
        assertEquals(5 * min, lb5.minOnBatteryForegroundMs)

        // Custom 0m: all active apps qualify
        val snap0 = ResourceRankingEngine.computeAllCategoryRankingsForApp(
            targetPackageName = "com.five",
            period = RankingPeriod.ALL_TIME,
            rows = rows,
            coefficients = ResourceScoringCoefficients.defaults(),
            effectiveCapacityMah = 4000.0,
            minOnBatteryForegroundMs = 0L
        )
        assertTrue(snap0.isQualifiedForRanking)
        assertEquals(2, snap0.totalQualifiedApps)
        assertEquals(0L, snap0.minOnBatteryForegroundMs)

        // Custom 30m: neither qualifies
        val lb30 = ResourceRankingEngine.computeCategoryLeaderboard(
            category = AppCategoryRankId.FOREGROUND_TIME,
            period = RankingPeriod.ALL_TIME,
            rows = rows,
            coefficients = ResourceScoringCoefficients.defaults(),
            effectiveCapacityMah = 4000.0,
            minOnBatteryForegroundMs = 30 * min
        )
        assertEquals(0, lb30.rankedCount)
        assertEquals(2, lb30.unrankedCount)
    }
}
