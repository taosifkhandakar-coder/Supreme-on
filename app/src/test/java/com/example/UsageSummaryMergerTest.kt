package com.example

import com.example.data.db.AppUsageSummaryRow
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.UsageSummaryMerger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageSummaryMergerTest {

    private val measuredA = AppUsageSummaryRow(
        packageName = "com.app.a",
        appName = "Alpha",
        isSystemApp = false,
        totalForegroundMs = 3_600_000L,
        onBatteryForegroundMs = 3_600_000L,
        chargingForegroundMs = 0L,
        sessionCount = 4,
        launchCount = 6,
        attributedMah = 120.0,
        attributedEnergyJ = 1700.0,
        wifiRxBytes = 10_000L,
        wifiTxBytes = 2_000L,
        mobileRxBytes = null,
        mobileTxBytes = null
    )

    private val estimatedA = AppUsageSummaryRow(
        packageName = "com.app.a",
        appName = "Alpha",
        isSystemApp = false,
        totalForegroundMs = 1_800_000L,
        onBatteryForegroundMs = 1_800_000L,
        chargingForegroundMs = 0L,
        sessionCount = 2,
        launchCount = 3,
        attributedMah = 60.0,
        attributedEnergyJ = 850.0,
        wifiRxBytes = 5_000L,
        wifiTxBytes = 1_000L,
        mobileRxBytes = 400L,
        mobileTxBytes = 100L
    )

    @Test
    fun completeMode_goldenUnchanged_ignoresAllEstimates() {
        val merged = UsageSummaryMerger.mergeAppSummaries(
            measured = listOf(measuredA),
            estimated = listOf(estimatedA),
            mode = ScreenTimeDisplayMode.COMPLETE
        )
        assertEquals(1, merged.size)
        val item = merged.first()
        assertEquals(measuredA, item.row)
        assertFalse(item.hasEstimatedContribution)
        assertEquals(0L, item.estimatedForegroundMs)
        assertEquals(0f, item.estimatedMahFraction, 0.0001f)
    }

    @Test
    fun fullMode_sumsValuesAndFlagsEstimatedFraction() {
        val merged = UsageSummaryMerger.mergeAppSummaries(
            measured = listOf(measuredA),
            estimated = listOf(estimatedA),
            mode = ScreenTimeDisplayMode.FULL,
            confidenceByPackage = mapOf("com.app.a" to 0.75)
        )
        assertEquals(1, merged.size)
        val item = merged.first()
        assertTrue(item.hasEstimatedContribution)
        assertEquals(5_400_000L, item.row.totalForegroundMs)
        assertEquals(180.0, item.row.attributedMah ?: 0.0, 0.001)
        assertEquals(2550.0, item.row.attributedEnergyJ ?: 0.0, 0.001)
        // Null measured mobile + non-null estimated mobile == estimated value
        assertEquals(400L, item.row.mobileRxBytes)
        assertEquals(100L, item.row.mobileTxBytes)
        assertEquals(1f / 3f, item.estimatedMahFraction, 0.001f)
        assertEquals(0.75, item.confidence, 0.001)
    }
}
