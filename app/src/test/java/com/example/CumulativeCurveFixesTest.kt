package com.example

import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.domain.AppCumulativeMetric
import com.example.domain.CumulativeCurveEngine
import com.example.domain.CumulativeCurvePoint
import com.example.domain.CumulativeTransportFilter
import com.example.domain.CumulativeVolumeMetric
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.StandardTimePreset
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.resolveTimeFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class CumulativeCurveFixesTest {

    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun findNearestIndexByTimestamp_handlesExactNearestAndBounds() {
        val pts = listOf(
            CumulativeCurvePoint(1000L, 1.0),
            CumulativeCurvePoint(2000L, 2.0),
            CumulativeCurvePoint(5000L, 5.0)
        )
        assertNull(CumulativeCurveEngine.findNearestIndexByTimestamp(emptyList(), 1000L))
        assertEquals(0, CumulativeCurveEngine.findNearestIndexByTimestamp(pts, 0L))
        assertEquals(2, CumulativeCurveEngine.findNearestIndexByTimestamp(pts, 9000L))
        assertEquals(1, CumulativeCurveEngine.findNearestIndexByTimestamp(pts, 2000L))
        assertEquals(1, CumulativeCurveEngine.findNearestIndexByTimestamp(pts, 3000L))
        assertEquals(2, CumulativeCurveEngine.findNearestIndexByTimestamp(pts, 4000L))
    }

    @Test
    fun transportFilters_wifiPlusMobileEqualsAllForEveryDirection() {
        val date = "2026-12-18"
        val startMs = TimeAndFormatUtils.parseLocalDateStartMs(date, utc)
        val rows = listOf(
            HourlyAppAggregateEntity(
                packageName = "com.example.net",
                hourStartEpoch = startMs + 3_600_000L,
                localDate = date,
                year = 2026,
                month = 12,
                dayOfMonth = 18,
                hourOfDay = 1,
                totalForegroundMs = 600_000L,
                onBatteryForegroundMs = 600_000L,
                chargingForegroundMs = 0L,
                sessionCount = 1,
                launchCount = 1,
                attributedMah = 50.0,
                attributedEnergyJ = 700.0,
                wifiRxBytes = 1000L,
                wifiTxBytes = 400L,
                mobileRxBytes = 600L,
                mobileTxBytes = 200L
            )
        )
        val window = resolveTimeFilter(
            TimeFilterState(type = StandardTimePreset.DATE_RANGE, rangeStart = date, rangeEnd = date),
            todayDate = "2026-12-19",
            tz = utc
        )

        CumulativeVolumeMetric.entries.forEach { dir ->
            val wifi = CumulativeCurveEngine.buildAppCumulativeCurveSeries(
                "com.example.net", window, rows, emptyList(),
                AppCumulativeMetric.DATA_USED, dir, CumulativeTransportFilter.WIFI,
                ScreenTimeDisplayMode.COMPLETE, "2026-12-19", tz = utc
            ).totalValue
            val mobile = CumulativeCurveEngine.buildAppCumulativeCurveSeries(
                "com.example.net", window, rows, emptyList(),
                AppCumulativeMetric.DATA_USED, dir, CumulativeTransportFilter.MOBILE,
                ScreenTimeDisplayMode.COMPLETE, "2026-12-19", tz = utc
            ).totalValue
            val all = CumulativeCurveEngine.buildAppCumulativeCurveSeries(
                "com.example.net", window, rows, emptyList(),
                AppCumulativeMetric.DATA_USED, dir, CumulativeTransportFilter.ALL,
                ScreenTimeDisplayMode.COMPLETE, "2026-12-19", tz = utc
            ).totalValue
            assertEquals(all, wifi + mobile, 0.001)
        }
    }

    @Test
    fun buildDeviceVsAppSeries_clampsAppAndSharesTimestamps() {
        val date = "2026-12-18"
        val startMs = TimeAndFormatUtils.parseLocalDateStartMs(date, utc)
        val devRows = listOf(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = startMs + 3_600_000L,
                localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 1,
                screenOnMs = 1_000_000L, screenOffMs = 2_600_000L,
                wholeDeviceDischargeMah = 100.0,
                screenOnDischargeMah = 90.0,
                screenOffDischargeMah = 10.0,
                appAttributedMah = 90.0,
                unallocatedMah = 10.0,
                reconciliationAdjustmentMah = 0.0,
                totalEnergyJ = 1400.0,
                screenOffEnergyJ = 140.0,
                wifiRxBytes = 1000L, wifiTxBytes = 200L,
                mobileRxBytes = 500L, mobileTxBytes = 100L
            )
        )
        // Intentionally exceed device screen-on to verify clamping
        val appRows = listOf(
            HourlyAppAggregateEntity(
                packageName = "com.example.heavy",
                hourStartEpoch = startMs + 3_600_000L,
                localDate = date, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 1,
                totalForegroundMs = 1_500_000L, onBatteryForegroundMs = 1_500_000L,
                chargingForegroundMs = 0L, sessionCount = 1, launchCount = 1,
                attributedMah = 120.0, attributedEnergyJ = 1600.0,
                wifiRxBytes = 1500L, wifiTxBytes = 500L, mobileRxBytes = 800L, mobileTxBytes = 200L
            )
        )
        val window = resolveTimeFilter(
            TimeFilterState(type = StandardTimePreset.DATE_RANGE, rangeStart = date, rangeEnd = date),
            todayDate = "2026-12-19",
            tz = utc
        )
        val (devSeries, appSeries) = CumulativeCurveEngine.buildDeviceVsAppSeries(
            window = window,
            deviceHourly = devRows,
            appHourly = appRows,
            selectedPackageName = "com.example.heavy",
            metric = AppCumulativeMetric.SCREEN_TIME,
            displayMode = ScreenTimeDisplayMode.COMPLETE,
            todayDate = "2026-12-19",
            tz = utc
        )
        assertEquals(devSeries.points.size, appSeries.points.size)
        devSeries.points.indices.forEach { i ->
            assertEquals(devSeries.points[i].timestampMs, appSeries.points[i].timestampMs)
            assertTrue(appSeries.points[i].cumulativeValue <= devSeries.points[i].cumulativeValue + 0.001)
        }
        assertEquals(1_000_000.0, devSeries.totalValue, 0.001)
        assertEquals(1_000_000.0, appSeries.totalValue, 0.001)
    }

    @Test
    fun buildDeviceVsAppSeries_populatesPriorPeriodGhostPointsAndDelta() {
        val prevDate = "2026-12-17"
        val currDate = "2026-12-18"
        val prevStartMs = TimeAndFormatUtils.parseLocalDateStartMs(prevDate, utc)
        val currStartMs = TimeAndFormatUtils.parseLocalDateStartMs(currDate, utc)
        val devRows = listOf(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = prevStartMs + 3_600_000L,
                localDate = prevDate, year = 2026, month = 12, dayOfMonth = 17, hourOfDay = 1,
                screenOnMs = 500_000L, screenOffMs = 3_100_000L,
                wholeDeviceDischargeMah = 50.0, screenOnDischargeMah = 40.0, screenOffDischargeMah = 10.0,
                appAttributedMah = 40.0, unallocatedMah = 10.0, reconciliationAdjustmentMah = 0.0,
                totalEnergyJ = 700.0, screenOffEnergyJ = 140.0,
                wifiRxBytes = 500L, wifiTxBytes = 100L, mobileRxBytes = 200L, mobileTxBytes = 50L
            ),
            HourlyDeviceAggregateEntity(
                hourStartEpoch = currStartMs + 3_600_000L,
                localDate = currDate, year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 1,
                screenOnMs = 1_000_000L, screenOffMs = 2_600_000L,
                wholeDeviceDischargeMah = 100.0, screenOnDischargeMah = 80.0, screenOffDischargeMah = 20.0,
                appAttributedMah = 80.0, unallocatedMah = 20.0, reconciliationAdjustmentMah = 0.0,
                totalEnergyJ = 1400.0, screenOffEnergyJ = 280.0,
                wifiRxBytes = 1000L, wifiTxBytes = 200L, mobileRxBytes = 400L, mobileTxBytes = 100L
            )
        )
        val window = resolveTimeFilter(
            TimeFilterState(type = StandardTimePreset.DATE_RANGE, rangeStart = currDate, rangeEnd = currDate),
            todayDate = "2026-12-19",
            tz = utc
        )
        val (devSeries, _) = CumulativeCurveEngine.buildDeviceVsAppSeries(
            window = window,
            deviceHourly = devRows,
            appHourly = emptyList(),
            selectedPackageName = null,
            metric = AppCumulativeMetric.SCREEN_TIME,
            displayMode = ScreenTimeDisplayMode.COMPLETE,
            todayDate = "2026-12-19",
            tz = utc
        )
        assertTrue(devSeries.ghostPoints.size >= 2)
        assertEquals(500_000.0, devSeries.previousTotalValue ?: 0.0, 0.001)
        assertEquals(100.0, devSeries.deltaPct ?: 0.0, 0.01)
        assertEquals(devSeries.startMs, devSeries.ghostPoints.first().timestampMs)
        assertEquals(devSeries.endMs, devSeries.ghostPoints.last().timestampMs)
    }
}
