package com.example

import com.example.data.db.EstimationStatuses
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.domain.EstimationBaselineInput
import com.example.domain.EstimationConfig
import com.example.domain.EstimationEngine
import com.example.domain.OsNetworkHourBytes
import com.example.domain.OsNetworkHourSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EstimationEngineTest {

    private val hourMs = 3_600_000L
    private val baseEpoch = 1_797_000_000_000L

    @Test
    fun shrinkage_nZeroSmallLarge_behavesCorrectly() {
        val prior = 100.0
        val appRate = 200.0
        assertEquals(prior, EstimationEngine.shrinkTowardPrior(appRate, prior, weightedHoursN = 0.0, shrinkageK = 1.5), 0.001)
        assertEquals(140.0, EstimationEngine.shrinkTowardPrior(appRate, prior, weightedHoursN = 1.0, shrinkageK = 1.5), 0.001)
        val largeN = EstimationEngine.shrinkTowardPrior(appRate, prior, weightedHoursN = 100.0, shrinkageK = 1.5)
        assertTrue(largeN > 195.0 && largeN < 200.0)
    }

    @Test
    fun insufficientBaseline_writesNoEstimates() {
        val profiles = EstimationEngine.computeProfiles(
            input = EstimationBaselineInput(
                measuredHourlyApps = emptyList(),
                measuredHourlyDevices = emptyList(),
                measuredTrueBatteryApps = emptyList(),
                measuredTrueBatteryDevices = emptyList(),
                capacityMahUsed = 5000.0,
                nowMs = baseEpoch
            )
        )
        assertEquals(EstimationStatuses.INSUFFICIENT_BASELINE, profiles.status)
        val res = EstimationEngine.estimateRecoveredHours(
            profileSet = profiles,
            recoveredApps = listOf(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.app.a", hourStartEpoch = baseEpoch,
                    localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                    totalForegroundMs = 1_800_000L, sessionCount = 2
                )
            ),
            recoveredDevices = emptyList(),
            nowMs = baseEpoch
        )
        assertTrue(res.appRows.isEmpty())
    }

    @Test
    fun baselineShareChange_25To30Pct_updatesFingerprintAndEstimates() {
        val now = baseEpoch + 10 * 24 * hourMs
        fun buildInput(appAMahPerHour: Double): EstimationBaselineInput {
            val apps = mutableListOf<HourlyAppAggregateEntity>()
            val devs = mutableListOf<HourlyDeviceAggregateEntity>()
            for (d in 0..3) {
                val h = baseEpoch + d * 24 * hourMs
                val date = "2026-12-${10 + d}"
                val otherMah = 300.0 - appAMahPerHour
                apps.add(
                    HourlyAppAggregateEntity(
                        packageName = "com.app.a", hourStartEpoch = h, localDate = date,
                        year = 2026, month = 12, dayOfMonth = 10 + d, hourOfDay = 12,
                        totalForegroundMs = hourMs, onBatteryForegroundMs = hourMs, chargingForegroundMs = 0L,
                        sessionCount = 2, launchCount = 2,
                        attributedMah = appAMahPerHour, attributedEnergyJ = appAMahPerHour * 14.0,
                        wifiRxBytes = 10_000L, wifiTxBytes = 2_000L, mobileRxBytes = null, mobileTxBytes = null,
                        measurementQuality = MeasurementQuality.MEASURED
                    )
                )
                apps.add(
                    HourlyAppAggregateEntity(
                        packageName = "com.app.b", hourStartEpoch = h, localDate = date,
                        year = 2026, month = 12, dayOfMonth = 10 + d, hourOfDay = 12,
                        totalForegroundMs = hourMs, onBatteryForegroundMs = hourMs, chargingForegroundMs = 0L,
                        sessionCount = 1, launchCount = 1,
                        attributedMah = otherMah, attributedEnergyJ = otherMah * 14.0,
                        wifiRxBytes = 5_000L, wifiTxBytes = 1_000L, mobileRxBytes = null, mobileTxBytes = null,
                        measurementQuality = MeasurementQuality.MEASURED
                    )
                )
                devs.add(
                    HourlyDeviceAggregateEntity(
                        hourStartEpoch = h, localDate = date,
                        year = 2026, month = 12, dayOfMonth = 10 + d, hourOfDay = 12,
                        screenOnMs = hourMs, screenOffMs = 0L,
                        wholeDeviceDischargeMah = 300.0,
                        screenOnDischargeMah = 300.0,
                        screenOffDischargeMah = 0.0,
                        appAttributedMah = 300.0,
                        unallocatedMah = 0.0,
                        reconciliationAdjustmentMah = 0.0,
                        totalEnergyJ = 4200.0,
                        screenOffEnergyJ = 0.0,
                        wifiRxBytes = 15_000L, wifiTxBytes = 3_000L,
                        mobileRxBytes = null, mobileTxBytes = null,
                        quality = MeasurementQuality.MEASURED
                    )
                )
            }
            return EstimationBaselineInput(apps, devs, emptyList(), emptyList(), 5000.0, now)
        }

        val p25 = EstimationEngine.computeProfiles(buildInput(75.0)) // 25% share
        val p30 = EstimationEngine.computeProfiles(buildInput(90.0)) // 30% share
        val profA25 = p25.appProfiles.getValue("com.app.a")
        val profA30 = p30.appProfiles.getValue("com.app.a")

        assertNotEquals(profA25.fingerprint, profA30.fingerprint)
        assertTrue(EstimationEngine.hasAppProfileChangedMeaningfully(profA25, profA30, EstimationConfig()))

        val recEpoch = baseEpoch - 24 * hourMs
        val recApps = listOf(
            RecoveredHourlyAppScreenEntity(
                packageName = "com.app.a", hourStartEpoch = recEpoch,
                localDate = "2026-12-09", year = 2026, month = 12, dayOfMonth = 9, hourOfDay = 10,
                totalForegroundMs = hourMs, sessionCount = 2
            )
        )
        val recDevs = listOf(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = recEpoch,
                localDate = "2026-12-09", year = 2026, month = 12, dayOfMonth = 9, hourOfDay = 10,
                screenOnMs = hourMs, screenOffMs = 0L
            )
        )
        val est25 = EstimationEngine.estimateRecoveredHours(p25, recApps, recDevs, nowMs = now).appRows.first()
        val est30 = EstimationEngine.estimateRecoveredHours(p30, recApps, recDevs, nowMs = now).appRows.first()

        assertTrue((est30.attributedMah ?: 0.0) > (est25.attributedMah ?: 0.0))
        assertEquals(MeasurementQuality.RECOVERY_ESTIMATED, est30.measurementQuality)
        // Without OS NetworkStatsManager recovery, network bytes must NEVER be estimated
        assertNull(est30.wifiRxBytes)
        assertNull(est30.wifiTxBytes)
        assertNull(est30.mobileRxBytes)
        assertNull(est30.mobileTxBytes)
    }

    @Test
    fun networkUsage_isNeverEstimated_andUsesRecoveredOsBucketsOnly() {
        val now = baseEpoch + 5 * 24 * hourMs
        val recEpoch = baseEpoch - 24 * hourMs

        fun baselineWithNetwork(wifiBytes: Long): EstimationBaselineInput {
            val h = baseEpoch
            val apps = listOf(
                HourlyAppAggregateEntity(
                    packageName = "com.app.net", hourStartEpoch = h, localDate = "2026-12-10",
                    year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 12,
                    totalForegroundMs = hourMs, onBatteryForegroundMs = hourMs, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1,
                    attributedMah = 150.0, attributedEnergyJ = 2100.0,
                    wifiRxBytes = wifiBytes, wifiTxBytes = wifiBytes / 2,
                    mobileRxBytes = 20_000L, mobileTxBytes = 5_000L,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            )
            val devs = listOf(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = "2026-12-10",
                    year = 2026, month = 12, dayOfMonth = 10, hourOfDay = 12,
                    screenOnMs = hourMs, screenOffMs = 0L,
                    wholeDeviceDischargeMah = 200.0, screenOnDischargeMah = 200.0, screenOffDischargeMah = 0.0,
                    appAttributedMah = 150.0, unallocatedMah = 50.0, reconciliationAdjustmentMah = 0.0,
                    totalEnergyJ = 2800.0, screenOffEnergyJ = 0.0,
                    wifiRxBytes = wifiBytes, wifiTxBytes = wifiBytes / 2,
                    mobileRxBytes = 20_000L, mobileTxBytes = 5_000L,
                    quality = MeasurementQuality.MEASURED
                )
            )
            return EstimationBaselineInput(apps, devs, emptyList(), emptyList(), 5000.0, now, packageUids = mapOf("com.app.net" to 10123))
        }

        val pLow = EstimationEngine.computeProfiles(baselineWithNetwork(10_000L))
        val pHigh = EstimationEngine.computeProfiles(baselineWithNetwork(50_000_000L))
        // Battery profile fingerprint must be completely unaffected by measured network volume changes
        assertEquals(
            pLow.appProfiles.getValue("com.app.net").fingerprint,
            pHigh.appProfiles.getValue("com.app.net").fingerprint
        )

        val recApps = listOf(
            RecoveredHourlyAppScreenEntity(
                packageName = "com.app.net", hourStartEpoch = recEpoch,
                localDate = "2026-12-09", year = 2026, month = 12, dayOfMonth = 9, hourOfDay = 10,
                totalForegroundMs = hourMs, sessionCount = 1
            )
        )
        val recDevs = listOf(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = recEpoch,
                localDate = "2026-12-09", year = 2026, month = 12, dayOfMonth = 9, hourOfDay = 10,
                screenOnMs = hourMs, screenOffMs = 0L
            )
        )

        // 1) No OS history -> battery estimated, network strictly NULL
        val noOs = EstimationEngine.estimateRecoveredHours(pHigh, recApps, recDevs, packageUids = mapOf("com.app.net" to 10123), nowMs = now)
        assertTrue((noOs.appRows.first().attributedMah ?: 0.0) > 0.0)
        assertNull(noOs.appRows.first().wifiRxBytes)
        assertNull(noOs.appRows.first().mobileRxBytes)
        assertNull(noOs.deviceRows.first().wifiRxBytes)
        assertNull(noOs.deviceRows.first().mobileRxBytes)
        assertNull(noOs.tbAppRows.first().wifiBytes)
        assertNull(noOs.dailyRows.first().wifiRxBytes)

        // 2) OS history present -> exact recovered bytes stored (including device-wide total from other UIDs)
        val snapshot = OsNetworkHourSnapshot(
            deviceWifiRxBytes = 900_000L,
            deviceWifiTxBytes = 100_000L,
            deviceMobileRxBytes = 40_000L,
            deviceMobileTxBytes = 10_000L,
            byUid = mapOf(
                10123 to OsNetworkHourBytes(
                    wifiRxBytes = 750_000L,
                    wifiTxBytes = 80_000L,
                    mobileRxBytes = null,
                    mobileTxBytes = null
                )
            ),
            hasAuthoritativeDeviceWifiTotals = true,
            hasAuthoritativeDeviceMobileTotals = true,
            hasCompleteWifiUidAttribution = true,
            hasCompleteMobileUidAttribution = true
        )
        val withOs = EstimationEngine.estimateRecoveredHours(
            profileSet = pHigh,
            recoveredApps = recApps,
            recoveredDevices = recDevs,
            osNetworkByHour = mapOf(recEpoch to snapshot),
            packageUids = mapOf("com.app.net" to 10123),
            nowMs = now
        )
        assertEquals(750_000L, withOs.appRows.first().wifiRxBytes)
        assertEquals(80_000L, withOs.appRows.first().wifiTxBytes)
        assertNull(withOs.appRows.first().mobileRxBytes)
        assertEquals(900_000L, withOs.deviceRows.first().wifiRxBytes)
        assertEquals(40_000L, withOs.deviceRows.first().mobileRxBytes)
        assertEquals(830_000L, withOs.tbAppRows.first().wifiBytes)
        assertNull(withOs.tbAppRows.first().mobileBytes)
        assertEquals(noOs.appRows.first().attributedMah ?: 0.0, withOs.appRows.first().attributedMah ?: 0.0, 0.0001)
    }
}
