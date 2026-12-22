package com.example

import com.example.data.db.AppDailyRecordRow
import com.example.data.db.DailyDateMetricRow
import com.example.data.db.DailyDateScreenRow
import com.example.data.db.DateHourAppMetricRow
import com.example.data.db.DateHourAppMetricWithNameRow
import com.example.data.db.DateHourAppTotalRow
import com.example.data.db.DateHourDeviceMetricRow
import com.example.data.db.DateHourScreenRow
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.domain.UsageMetricFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TwentyFourHourAnalyticsTest {

    private fun minToMs(min: Long): Long = min * 60_000L

    @Test
    fun `time contribution subtracts app from device total without double counting`() {
        // 00:00-01:00 interval: 40m total device, 10m app -> 30m other, 25% of device, 16.7% of 60m
        val devRows = listOf(
            DateHourDeviceMetricRow(
                localDate = "2026-12-16",
                hourOfDay = 0,
                screenOnMs = minToMs(40),
                wholeDeviceDischargeMah = null,
                appAttributedMah = null,
                totalEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        )
        val appTotals = listOf(
            DateHourAppMetricRow(
                localDate = "2026-12-16",
                hourOfDay = 0,
                totalForegroundMs = minToMs(40),
                attributedMah = null,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        )
        val appHourly = listOf(
            DateHourAppMetricWithNameRow(
                localDate = "2026-12-16",
                hourOfDay = 0,
                packageName = "com.example.browser",
                appName = "Browser",
                totalForegroundMs = minToMs(10),
                onBatteryForegroundMs = minToMs(10),
                attributedMah = null,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            ),
            DateHourAppMetricWithNameRow(
                localDate = "2026-12-16",
                hourOfDay = 0,
                packageName = "com.example.video",
                appName = "Video",
                totalForegroundMs = minToMs(30),
                onBatteryForegroundMs = minToMs(30),
                attributedMah = null,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        )
        val appDaily = listOf(
            AppDailyRecordRow(
                packageName = "com.example.browser",
                appName = "Browser",
                isSystemApp = false,
                localDate = "2026-12-16",
                totalForegroundMs = minToMs(10),
                onBatteryForegroundMs = minToMs(10),
                chargingForegroundMs = 0L,
                sessionCount = 3,
                launchCount = 2,
                attributedMah = null,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        )

        val deviceProfile = TwentyFourHourAnalyticsEngine.buildMetricUsageProfile(
            metric = UsageMetricFilter.TIME,
            allHourlyDevice = devRows,
            allHourlyAppTotals = appTotals,
            allDailyRecords = emptyList(),
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-16",
            currentLocalHour = 12,
            includedDates = setOf("2026-12-16")
        )

        val (overlay, summary) = TwentyFourHourAnalyticsEngine.buildApp24hContributionAndSummary(
            selectedPackageName = "com.example.browser",
            metric = UsageMetricFilter.TIME,
            deviceProfile = deviceProfile,
            allHourlyAppMetricsWithName = appHourly,
            allAppDailyRecords = appDaily,
            allDailyDeviceRecords = emptyList(),
            todayDate = "2026-12-16",
            currentLocalHour = 12,
            includedDates = setOf("2026-12-16")
        )

        val h0 = overlay.hours[0]
        assertEquals(minToMs(40).toDouble(), h0.deviceAverageValue, 0.01)
        assertEquals(minToMs(10).toDouble(), h0.appAverageValue, 0.01)
        assertEquals(minToMs(30).toDouble(), h0.otherAverageValue, 0.01)
        assertEquals(25.0, h0.appShareOfDeviceHourPct ?: -1.0, 0.01)
        assertEquals(16.666, h0.appShareOf60MinPct ?: -1.0, 0.05)
        assertEquals(40f / 60f, h0.totalBarFraction, 0.001f)
        assertEquals(10f / 60f, h0.appBarFraction, 0.001f)
        assertEquals(30f / 60f, h0.otherBarFraction, 0.001f)
        assertEquals(minToMs(10), summary.totalTimeMs)
        assertEquals(minToMs(10), summary.avgDailyTimeMs)
        assertEquals(3, summary.totalSessions)
        assertEquals(2, summary.totalLaunches)
    }

    @Test
    fun `zero usage participating days are included in selected app average denominator`() {
        // 14 participating days; app was used 70m across only 2 days (5m/day avg over 14 days, NOT 35m/day)
        val includedDates = (1..14).map { String.format("2026-12-%02d", it) }.toSet()
        val devRows = includedDates.map { date ->
            DateHourDeviceMetricRow(
                localDate = date,
                hourOfDay = 20,
                screenOnMs = minToMs(30),
                wholeDeviceDischargeMah = 150.0,
                appAttributedMah = 120.0,
                totalEnergyJ = null,
                wifiRxBytes = 10_000L,
                wifiTxBytes = 2_000L,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        }
        val appHourly = listOf(
            DateHourAppMetricWithNameRow(
                localDate = "2026-12-03",
                hourOfDay = 20,
                packageName = "com.example.reader",
                appName = "Reader",
                totalForegroundMs = minToMs(28),
                onBatteryForegroundMs = minToMs(28),
                attributedMah = 84.0,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            ),
            DateHourAppMetricWithNameRow(
                localDate = "2026-12-10",
                hourOfDay = 20,
                packageName = "com.example.reader",
                appName = "Reader",
                totalForegroundMs = minToMs(42),
                onBatteryForegroundMs = minToMs(42),
                attributedMah = 56.0,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        )
        val appDaily = listOf(
            AppDailyRecordRow(
                packageName = "com.example.reader",
                appName = "Reader",
                isSystemApp = false,
                localDate = "2026-12-03",
                totalForegroundMs = minToMs(28),
                onBatteryForegroundMs = minToMs(28),
                chargingForegroundMs = 0L,
                sessionCount = 4,
                launchCount = 3,
                attributedMah = 84.0,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            ),
            AppDailyRecordRow(
                packageName = "com.example.reader",
                appName = "Reader",
                isSystemApp = false,
                localDate = "2026-12-10",
                totalForegroundMs = minToMs(42),
                onBatteryForegroundMs = minToMs(42),
                chargingForegroundMs = 0L,
                sessionCount = 5,
                launchCount = 4,
                attributedMah = 56.0,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        )

        val devProfile = TwentyFourHourAnalyticsEngine.buildMetricUsageProfile(
            metric = UsageMetricFilter.ALL,
            allHourlyDevice = devRows,
            allHourlyAppTotals = emptyList(),
            allDailyRecords = emptyList(),
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-16",
            currentLocalHour = 21,
            includedDates = includedDates
        )

        val (overlay, summary) = TwentyFourHourAnalyticsEngine.buildApp24hContributionAndSummary(
            selectedPackageName = "com.example.reader",
            metric = UsageMetricFilter.ALL,
            deviceProfile = devProfile,
            allHourlyAppMetricsWithName = appHourly,
            allAppDailyRecords = appDaily,
            allDailyDeviceRecords = emptyList(),
            todayDate = "2026-12-16",
            currentLocalHour = 21,
            includedDates = includedDates
        )

        assertEquals(14, summary.participatingDaysCount)
        assertEquals(2, summary.appActiveDaysCount)
        assertEquals(minToMs(70), summary.totalTimeMs)
        // Average must divide by 14 participating days (including 12 zero-usage days) -> 5m/day!
        assertEquals(minToMs(5), summary.avgDailyTimeMs)
        assertEquals(140.0, summary.totalBatteryMah ?: -1.0, 0.01)
        assertEquals(10.0, summary.avgDailyBatteryMah ?: -1.0, 0.01)
        // Network was never recorded for this app -> must remain null ("Unavailable")
        assertNull(summary.totalNetworkBytes)
        assertNull(overlay.hours[20].appAvgNetworkBytes)
        // Hour 20 app average = (28+42)/14 = 5m, device average = 30m -> 25m other
        assertEquals(minToMs(5).toDouble(), overlay.hours[20].appAvgTimeMs, 0.1)
        assertEquals(minToMs(25).toDouble(), overlay.hours[20].otherAvgTimeMs, 0.1)
        assertEquals("2026-12-10", summary.longestDayDate)
        assertEquals(20, summary.peakHour)
    }

    @Test
    fun `selectable apps retains historical apps with zero usage in selected date filter`() {
        val records = listOf(
            AppDailyRecordRow(
                packageName = "com.example.active",
                appName = "Active App",
                isSystemApp = false,
                localDate = "2026-12-16",
                totalForegroundMs = minToMs(20),
                onBatteryForegroundMs = minToMs(20),
                chargingForegroundMs = 0L,
                sessionCount = 2,
                launchCount = 2,
                attributedMah = 50.0,
                attributedEnergyJ = null,
                wifiRxBytes = 5000L,
                wifiTxBytes = 1000L,
                mobileRxBytes = null,
                mobileTxBytes = null
            ),
            AppDailyRecordRow(
                packageName = "com.example.dormant",
                appName = "Dormant History App",
                isSystemApp = false,
                localDate = "2026-12-05",
                totalForegroundMs = minToMs(90),
                onBatteryForegroundMs = minToMs(90),
                chargingForegroundMs = 0L,
                sessionCount = 5,
                launchCount = 3,
                attributedMah = null,
                attributedEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null
            )
        )

        val apps = TwentyFourHourAnalyticsEngine.buildSelectable24hApps(
            allAppDailyRecords = records,
            includedDates = setOf("2026-12-16"),
            todayDate = "2026-12-16",
            activeMetric = UsageMetricFilter.TIME
        )

        assertEquals(2, apps.size)
        assertEquals("com.example.active", apps[0].packageName)
        assertTrue(apps[0].hasActivityInSelectedDates)
        assertEquals("com.example.dormant", apps[1].packageName)
        assertFalse(apps[1].hasActivityInSelectedDates)
        assertEquals(0L, apps[1].foregroundMsInScope)
        assertEquals(minToMs(90), apps[1].lifetimeForegroundMs)
    }

    @Test
    fun `device hourly 24h context builds reconciled device totals for app intelligence`() {
        val devHourly = listOf(
            DateHourScreenRow("2026-12-15", 9, minToMs(20)),
            DateHourScreenRow("2026-12-16", 9, minToMs(35))
        )
        val appTotals = listOf(
            DateHourAppTotalRow("2026-12-15", 9, minToMs(25)), // higher than device row -> reconciled up
            DateHourAppTotalRow("2026-12-16", 9, minToMs(30))
        )
        val ctx = TwentyFourHourAnalyticsEngine.buildDeviceHourly24hContext(
            allHourlyDevice = devHourly,
            allHourlyAppTotals = appTotals,
            allDailyRecords = listOf(DailyDateScreenRow("2026-12-15", minToMs(25)), DailyDateScreenRow("2026-12-16", minToMs(35))),
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-16"
        )

        assertEquals(2, ctx.trackedDeviceDays)
        assertEquals(minToMs(25) + minToMs(35), ctx.hourlyDeviceTotalsMs[9])
        assertNotNull(ctx.hourlyDeviceTotalsMs)
    }

    @Test
    fun `expandLocalDateRange clamps future dates and app 24h pattern computes battery and network averages`() {
        val expanded = TwentyFourHourAnalyticsEngine.expandLocalDateRange(
            startDate = "2026-12-15",
            endDate = "2026-12-20",
            todayDate = "2026-12-16"
        )
        assertEquals(setOf("2026-12-15", "2026-12-16"), expanded)

        val devHourly = listOf(
            DateHourDeviceMetricRow(
                localDate = "2026-12-15",
                hourOfDay = 10,
                screenOnMs = minToMs(40),
                wholeDeviceDischargeMah = 100.0,
                appAttributedMah = 80.0,
                totalEnergyJ = null,
                wifiRxBytes = 2_000_000L,
                wifiTxBytes = 500_000L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            ),
            DateHourDeviceMetricRow(
                localDate = "2026-12-16",
                hourOfDay = 10,
                screenOnMs = minToMs(20),
                wholeDeviceDischargeMah = 60.0,
                appAttributedMah = 50.0,
                totalEnergyJ = null,
                wifiRxBytes = 1_500_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 500_000L,
                mobileTxBytes = 0L
            )
        )
        val appHourly = listOf(
            DateHourAppMetricWithNameRow(
                localDate = "2026-12-15",
                hourOfDay = 10,
                packageName = "com.example.alpha",
                appName = "Alpha",
                totalForegroundMs = minToMs(20),
                onBatteryForegroundMs = minToMs(20),
                attributedMah = 40.0,
                attributedEnergyJ = null,
                wifiRxBytes = 1_000_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            ),
            DateHourAppMetricWithNameRow(
                localDate = "2026-12-16",
                hourOfDay = 10,
                packageName = "com.example.alpha",
                appName = "Alpha",
                totalForegroundMs = minToMs(10),
                onBatteryForegroundMs = minToMs(10),
                attributedMah = 20.0,
                attributedEnergyJ = null,
                wifiRxBytes = 500_000L,
                wifiTxBytes = 0L,
                mobileRxBytes = 500_000L,
                mobileTxBytes = 0L
            )
        )
        val appDaily = listOf(
            AppDailyRecordRow("com.example.alpha", "Alpha", false, "2026-12-15", minToMs(20), minToMs(20), 0L, 2, 2, 40.0, 500.0, 1_000_000L, 0L, 0L, 0L),
            AppDailyRecordRow("com.example.alpha", "Alpha", false, "2026-12-16", minToMs(10), minToMs(10), 0L, 1, 1, 20.0, 250.0, 500_000L, 0L, 500_000L, 0L)
        )

        val batProfile = TwentyFourHourAnalyticsEngine.buildMetricUsageProfile(
            metric = UsageMetricFilter.BATTERY_USED,
            allHourlyDevice = devHourly,
            allHourlyAppTotals = emptyList(),
            allDailyRecords = emptyList(),
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-16",
            currentLocalHour = 12,
            includedDates = expanded
        )
        val (_, batSummary) = TwentyFourHourAnalyticsEngine.buildApp24hContributionAndSummary(
            selectedPackageName = "com.example.alpha",
            metric = UsageMetricFilter.BATTERY_USED,
            deviceProfile = batProfile,
            allHourlyAppMetricsWithName = appHourly,
            allAppDailyRecords = appDaily,
            allDailyDeviceRecords = emptyList(),
            todayDate = "2026-12-16",
            currentLocalHour = 12,
            includedDates = expanded
        )
        assertEquals(2, batSummary.participatingDaysCount)
        assertEquals(60.0, batSummary.totalBatteryMah ?: -1.0, 0.01)
        assertEquals(30.0, batSummary.avgDailyBatteryMah ?: -1.0, 0.01)
        assertEquals(160.0, batSummary.deviceTotalBatteryMah, 0.01)

        val netProfile = TwentyFourHourAnalyticsEngine.buildMetricUsageProfile(
            metric = UsageMetricFilter.NETWORK_USED,
            allHourlyDevice = devHourly,
            allHourlyAppTotals = emptyList(),
            allDailyRecords = emptyList(),
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-16",
            currentLocalHour = 12,
            includedDates = setOf("2026-12-15")
        )
        val (_, netSummary) = TwentyFourHourAnalyticsEngine.buildApp24hContributionAndSummary(
            selectedPackageName = "com.example.alpha",
            metric = UsageMetricFilter.NETWORK_USED,
            deviceProfile = netProfile,
            allHourlyAppMetricsWithName = appHourly,
            allAppDailyRecords = appDaily,
            allDailyDeviceRecords = emptyList(),
            todayDate = "2026-12-16",
            currentLocalHour = 12,
            includedDates = setOf("2026-12-15")
        )
        assertEquals(1, netSummary.participatingDaysCount)
        assertEquals(1_000_000L, netSummary.totalNetworkBytes)
        assertEquals(1_000_000L, netSummary.avgDailyNetworkBytes)
        assertEquals(2_500_000L, netSummary.deviceTotalNetworkBytes)
    }
}
