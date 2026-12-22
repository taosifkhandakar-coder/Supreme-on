package com.example

import com.example.data.db.AppUsageSummaryRow
import com.example.domain.EffectiveAppUsageSummary
import com.example.ui.screens.resolveSortProvenanceIndicator
import com.example.ui.viewmodel.UsageSortOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageSortProvenanceTest {

    private fun sampleRow() = AppUsageSummaryRow(
        packageName = "com.example.app",
        appName = "Sample",
        isSystemApp = false,
        totalForegroundMs = 5_400_000L, // 1h30m
        onBatteryForegroundMs = 4_800_000L,
        chargingForegroundMs = 600_000L,
        sessionCount = 14,
        launchCount = 10,
        attributedMah = 250.0,
        attributedEnergyJ = 3_600.0,
        wifiRxBytes = 10_000_000L,
        wifiTxBytes = 2_000_000L,
        mobileRxBytes = 4_000_000L,
        mobileTxBytes = 1_000_000L
    )

    private fun sampleEff(row: AppUsageSummaryRow) = EffectiveAppUsageSummary(
        row = row,
        measuredForegroundMs = 3_600_000L, // 1h
        estimatedForegroundMs = 1_800_000L, // 30m
        measuredMah = 150.0,
        estimatedMah = 100.0,
        measuredEnergyJ = 2_160.0,
        estimatedEnergyJ = 1_440.0,
        measuredWifiBytes = 8_000_000L,
        estimatedWifiBytes = 4_000_000L,
        measuredMobileBytes = 3_000_000L,
        estimatedMobileBytes = 2_000_000L,
        hasEstimatedContribution = true,
        measuredOnBatteryForegroundMs = 3_600_000L,
        estimatedOnBatteryForegroundMs = 1_200_000L,
        measuredSessionCount = 10,
        estimatedSessionCount = 4
    )

    @Test
    fun resolveSortProvenanceIndicator_usesMetricSpecificValuesAndLabels() {
        val row = sampleRow()
        val eff = sampleEff(row)

        val fg = resolveSortProvenanceIndicator(
            UsageSortOption.FOREGROUND_TIME, row, eff,
            recoveredFgMs = 1_200_000L, recoveredSessions = 2,
            measuredTrueMah = 120.0, estimatedTrueMah = 40.0,
            effectiveCapacityMah = 5000.0, fullRankingScore = 80.0, measuredRankingScore = 55.0
        )!!
        assertTrue(fg.label.contains("Measured"))
        assertTrue(fg.label.contains("Recovered"))
        assertEquals(3_600_000.0, fg.measuredBarValue, 0.01)
        assertEquals(1_800_000.0, fg.extraBarValue, 0.01)

        val onBat = resolveSortProvenanceIndicator(
            UsageSortOption.ON_BATTERY_TIME, row, eff,
            0L, 0, 0.0, 0.0, 5000.0, null, null
        )!!
        assertTrue(onBat.label.contains("Recovered"))
        assertEquals(3_600_000.0, onBat.measuredBarValue, 0.01)
        assertEquals(1_200_000.0, onBat.extraBarValue, 0.01)

        val sess = resolveSortProvenanceIndicator(
            UsageSortOption.SESSIONS, row, eff,
            0L, 3, 0.0, 0.0, 5000.0, null, null
        )!!
        assertEquals("Measured 10× + Recovered 4×", sess.label)

        val mah = resolveSortProvenanceIndicator(
            UsageSortOption.BATTERY_MAH, row, eff,
            0L, 0, 0.0, 0.0, 5000.0, null, null
        )!!
        assertTrue(mah.label.contains("Estimated"))
        assertTrue(mah.label.contains("mAh"))
        assertEquals(150.0, mah.measuredBarValue, 0.01)
        assertEquals(100.0, mah.extraBarValue, 0.01)

        val trueMah = resolveSortProvenanceIndicator(
            UsageSortOption.TRUE_BATTERY_MAH, row, eff,
            0L, 0, 120.0, 40.0, 5000.0, null, null
        )!!
        assertTrue(trueMah.label.contains("Estimated"))
        assertEquals(120.0, trueMah.measuredBarValue, 0.01)
        assertEquals(40.0, trueMah.extraBarValue, 0.01)

        val rate = resolveSortProvenanceIndicator(
            UsageSortOption.BATTERY_RATE, row, eff,
            0L, 0, 0.0, 0.0, 5000.0, null, null
        )!!
        assertTrue(rate.label.contains("%/h"))
        assertTrue(rate.label.contains("Estimated"))

        val energy = resolveSortProvenanceIndicator(
            UsageSortOption.ENERGY_J, row, eff,
            0L, 0, 0.0, 0.0, 5000.0, null, null
        )!!
        assertTrue(energy.label.contains("Estimated"))
        assertEquals(2_160.0, energy.measuredBarValue, 0.01)
        assertEquals(1_440.0, energy.extraBarValue, 0.01)

        val power = resolveSortProvenanceIndicator(
            UsageSortOption.AVG_POWER, row, eff,
            0L, 0, 0.0, 0.0, 5000.0, null, null
        )!!
        assertTrue(power.label.contains("W"))
        assertTrue(power.label.contains("Estimated"))

        val netTotal = resolveSortProvenanceIndicator(
            UsageSortOption.NETWORK_TOTAL, row, eff,
            0L, 0, 0.0, 0.0, 5000.0, null, null
        )!!
        assertTrue(netTotal.label.contains("Recovered"))
        assertTrue(!netTotal.label.contains("Estimated"))
        assertEquals(11_000_000.0, netTotal.measuredBarValue, 0.01)
        assertEquals(6_000_000.0, netTotal.extraBarValue, 0.01)

        val netWifi = resolveSortProvenanceIndicator(
            UsageSortOption.NETWORK_WIFI, row, eff,
            0L, 0, 0.0, 0.0, 5000.0, null, null
        )!!
        assertTrue(netWifi.label.contains("Recovered"))
        assertEquals(8_000_000.0, netWifi.measuredBarValue, 0.01)
        assertEquals(4_000_000.0, netWifi.extraBarValue, 0.01)

        val netMob = resolveSortProvenanceIndicator(
            UsageSortOption.NETWORK_MOBILE, row, eff,
            0L, 0, 0.0, 0.0, 5000.0, null, null
        )!!
        assertTrue(netMob.label.contains("Recovered"))
        assertEquals(3_000_000.0, netMob.measuredBarValue, 0.01)
        assertEquals(2_000_000.0, netMob.extraBarValue, 0.01)

        val pts = resolveSortProvenanceIndicator(
            UsageSortOption.RANKING_POINTS, row, eff,
            0L, 0, 0.0, 0.0, 5000.0, fullRankingScore = 80.0, measuredRankingScore = 55.0
        )!!
        assertTrue(pts.label.contains("pts"))
        assertTrue(pts.label.contains("Estimated"))
        assertEquals(55.0, pts.measuredBarValue, 0.01)
        assertEquals(25.0, pts.extraBarValue, 0.01)
    }

    @Test
    fun resolveSortProvenanceIndicator_returnsNullWhenExtraPortionIsZeroForActiveSort() {
        val row = sampleRow()
        val fgOnlyEff = sampleEff(row).copy(
            estimatedMah = null,
            estimatedEnergyJ = null,
            estimatedWifiBytes = null,
            estimatedMobileBytes = null,
            estimatedSessionCount = 0,
            estimatedOnBatteryForegroundMs = 0L
        )
        assertNotNull(
            resolveSortProvenanceIndicator(
                UsageSortOption.FOREGROUND_TIME, row, fgOnlyEff,
                recoveredFgMs = 60_000L, recoveredSessions = 0,
                measuredTrueMah = 100.0, estimatedTrueMah = 0.0,
                effectiveCapacityMah = 5000.0, fullRankingScore = 40.0, measuredRankingScore = 40.0
            )
        )
        assertNull(
            resolveSortProvenanceIndicator(
                UsageSortOption.SESSIONS, row, fgOnlyEff,
                recoveredFgMs = 60_000L, recoveredSessions = 0,
                measuredTrueMah = 100.0, estimatedTrueMah = 0.0,
                effectiveCapacityMah = 5000.0, fullRankingScore = 40.0, measuredRankingScore = 40.0
            )
        )
        assertNull(
            resolveSortProvenanceIndicator(
                UsageSortOption.BATTERY_MAH, row, fgOnlyEff,
                recoveredFgMs = 60_000L, recoveredSessions = 0,
                measuredTrueMah = 100.0, estimatedTrueMah = 0.0,
                effectiveCapacityMah = 5000.0, fullRankingScore = 40.0, measuredRankingScore = 40.0
            )
        )
        assertNull(
            resolveSortProvenanceIndicator(
                UsageSortOption.NETWORK_TOTAL, row, fgOnlyEff,
                recoveredFgMs = 60_000L, recoveredSessions = 0,
                measuredTrueMah = 100.0, estimatedTrueMah = 0.0,
                effectiveCapacityMah = 5000.0, fullRankingScore = 40.0, measuredRankingScore = 40.0
            )
        )
        assertNull(
            resolveSortProvenanceIndicator(
                UsageSortOption.TRUE_BATTERY_MAH, row, fgOnlyEff,
                recoveredFgMs = 60_000L, recoveredSessions = 0,
                measuredTrueMah = 100.0, estimatedTrueMah = 0.0,
                effectiveCapacityMah = 5000.0, fullRankingScore = 40.0, measuredRankingScore = 40.0
            )
        )
        assertNull(
            resolveSortProvenanceIndicator(
                UsageSortOption.RANKING_POINTS, row, fgOnlyEff,
                recoveredFgMs = 60_000L, recoveredSessions = 0,
                measuredTrueMah = 100.0, estimatedTrueMah = 0.0,
                effectiveCapacityMah = 5000.0, fullRankingScore = 40.0, measuredRankingScore = 40.0
            )
        )
    }
}
