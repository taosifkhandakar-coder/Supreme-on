package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.EstimatedTrueBatteryAppEntity
import com.example.data.db.EstimatedTrueBatteryDeviceEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.NetworkTotalsSource
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.db.TrueBatteryHourlyAppEntity
import com.example.data.db.TrueBatteryHourlyDeviceEntity
import com.example.data.prefs.SettingsStore
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.EstimationBaselineInput
import com.example.domain.EstimationCoordinator
import com.example.domain.EstimationEngine
import com.example.domain.EstimationRepository
import com.example.domain.OsNetworkHourBytes
import com.example.domain.OsNetworkHourSnapshot
import com.example.domain.RecoveryComputationInput
import com.example.domain.RecoveryComputationOutput
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.ScreenTimeRecoveryCalculator
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan
import com.example.domain.UsageSummaryMerger
import com.example.monitoring.NetworkAndUsageStatsReader
import com.example.monitoring.ParsedUsageTimeline
import com.example.monitoring.ReconciledForegroundInterval
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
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
class PipelineSyncAndIntegrityTest {

    private lateinit var context: Context
    private lateinit var db: SupremeOnDatabase
    private lateinit var settingsStore: SettingsStore
    private lateinit var aggregationEngine: AggregationAndCleanupEngine
    private val oneHourMs = 3_600_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsStore(context)
        aggregationEngine = AggregationAndCleanupEngine(db, settingsStore)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun localHourEpoch(year: Int, month: Int, day: Int, hour: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.set(year, month - 1, day, hour, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun deviceNetworkSummaryIsAuthoritativeAndUidTotalsAreFallbackOnly() {
        // An inflated UID sum must never override Android's whole-device summary.
        assertEquals(
            200_800_000L,
            NetworkAndUsageStatsReader.selectDeviceOrUidTotal(
                deviceSummaryBytes = 200_800_000L,
                uidSummaryBytes = 300_200_000L,
                explicitTetherFallbackBytes = 55_600_000L
            )
        )
        // When the device summary API is unavailable, use UID sum plus only the missing tether UID.
        assertEquals(
            255L,
            NetworkAndUsageStatsReader.selectDeviceOrUidTotal(
                deviceSummaryBytes = null,
                uidSummaryBytes = 200L,
                explicitTetherFallbackBytes = 55L
            )
        )
        // A valid zero device summary is still authoritative; it is not replaced by a non-zero UID sum.
        assertEquals(
            0L,
            NetworkAndUsageStatsReader.selectDeviceOrUidTotal(
                deviceSummaryBytes = 0L,
                uidSummaryBytes = 300L,
                explicitTetherFallbackBytes = 50L
            )
        )
    }

    @Test
    fun dailyTransportPolicyNeverDowngradesDeviceSnapshotToUidFallback() {
        assertEquals(
            200L to NetworkTotalsSource.OS_DEVICE_SUMMARY,
            NetworkTotalsSource.resolveDailyTransportSnapshot(
                freshBytes = 300L,
                deviceSummaryAvailable = false,
                previousBytes = 200L,
                previousSource = NetworkTotalsSource.OS_DEVICE_SUMMARY
            )
        )
        assertEquals(
            240L to NetworkTotalsSource.OS_UID_FALLBACK,
            NetworkTotalsSource.resolveDailyTransportSnapshot(
                freshBytes = 240L,
                deviceSummaryAvailable = false,
                previousBytes = 200L,
                previousSource = NetworkTotalsSource.OS_UID_FALLBACK
            )
        )
        assertEquals(
            220L to NetworkTotalsSource.OS_DEVICE_SUMMARY,
            NetworkTotalsSource.resolveDailyTransportSnapshot(
                freshBytes = 220L,
                deviceSummaryAvailable = true,
                previousBytes = 200L,
                previousSource = NetworkTotalsSource.OS_DEVICE_SUMMARY
            )
        )
        assertEquals(
            NetworkTotalsSource.OS_MIXED_SUMMARY,
            NetworkTotalsSource.combineDirectionSources(
                NetworkTotalsSource.OS_DEVICE_SUMMARY,
                NetworkTotalsSource.OS_UID_FALLBACK
            )
        )
    }

    @Test
    fun dailyRebuildPreservesAuthoritativeOsNetworkWindowInsteadOfHourlySum() = runTest {
        val date = "2026-12-18"
        val hour = localHourEpoch(2026, 12, 18, 10)
        val daily = DailyAggregateEntity(
            localDate = date, year = 2026, month = 12, dayOfMonth = 18,
            screenOnMs = 0L, screenOffMs = 0L, combinedAppForegroundMs = 0L,
            appsUsedCount = 0, totalSessions = 0, wholeDeviceDischargeMah = null,
            appAttributedMah = null, screenOffDischargeMah = null, unallocatedMah = null,
            totalEnergyJ = null, chargingSessionsCount = 0,
            wifiRxBytes = 200_800_000L, wifiTxBytes = 0L,
            mobileRxBytes = 71_900_000L, mobileTxBytes = 0L,
            usbConnectionsCount = 0,
            networkTotalsSource = NetworkTotalsSource.OS_DEVICE_SUMMARY,
            networkTotalsUpdatedAtMs = 1_797_000_000_000L,
            wifiNetworkTotalsSource = NetworkTotalsSource.OS_DEVICE_SUMMARY,
            mobileNetworkTotalsSource = NetworkTotalsSource.OS_DEVICE_SUMMARY
        )
        db.usageDao().upsertDailyAggregate(daily)
        db.usageDao().upsertHourlyDeviceAggregate(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = hour, localDate = date, year = 2026, month = 12,
                dayOfMonth = 18, hourOfDay = 10, screenOnMs = 0L, screenOffMs = 0L,
                wholeDeviceDischargeMah = null, screenOnDischargeMah = null,
                screenOffDischargeMah = null, appAttributedMah = null, unallocatedMah = null,
                reconciliationAdjustmentMah = null, totalEnergyJ = null, screenOffEnergyJ = null,
                wifiRxBytes = 300_200_000L, wifiTxBytes = 0L,
                mobileRxBytes = 84_300_000L, mobileTxBytes = 0L,
                quality = MeasurementQuality.MEASURED
            )
        )

        aggregationEngine.rebuildDailyAggregateForDate(date)
        val rebuilt = db.usageDao().getDailyAggregateForDateSync(date)
        assertNotNull(rebuilt)
        assertEquals(200_800_000L, rebuilt!!.wifiRxBytes!!.toLong())
        assertEquals(71_900_000L, rebuilt.mobileRxBytes!!.toLong())
        assertEquals(NetworkTotalsSource.OS_DEVICE_SUMMARY, rebuilt.networkTotalsSource)
        assertEquals(daily.networkTotalsUpdatedAtMs, rebuilt.networkTotalsUpdatedAtMs)
    }

    @Test
    fun dailyRebuildPreservesWifiDeviceSnapshotButRebuildsMobileHourlyFallback() = runTest {
        val date = "2026-12-18"
        val hour = localHourEpoch(2026, 12, 18, 10)
        db.usageDao().upsertDailyAggregate(
            DailyAggregateEntity(
                localDate = date, year = 2026, month = 12, dayOfMonth = 18,
                screenOnMs = 0L, screenOffMs = 0L, combinedAppForegroundMs = 0L,
                appsUsedCount = 0, totalSessions = 0, wholeDeviceDischargeMah = null,
                appAttributedMah = null, screenOffDischargeMah = null, unallocatedMah = null,
                totalEnergyJ = null, chargingSessionsCount = 0,
                wifiRxBytes = 200L, wifiTxBytes = 20L,
                mobileRxBytes = null, mobileTxBytes = null,
                usbConnectionsCount = 0,
                networkTotalsSource = NetworkTotalsSource.OS_MIXED_SUMMARY,
                wifiNetworkTotalsSource = NetworkTotalsSource.OS_DEVICE_SUMMARY,
                mobileNetworkTotalsSource = NetworkTotalsSource.HOURLY_ROLLUP
            )
        )
        db.usageDao().upsertHourlyDeviceAggregate(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = hour, localDate = date, year = 2026, month = 12,
                dayOfMonth = 18, hourOfDay = 10, screenOnMs = 0L, screenOffMs = 0L,
                wholeDeviceDischargeMah = null, screenOnDischargeMah = null,
                screenOffDischargeMah = null, appAttributedMah = null, unallocatedMah = null,
                reconciliationAdjustmentMah = null, totalEnergyJ = null, screenOffEnergyJ = null,
                wifiRxBytes = 999L, wifiTxBytes = 999L,
                mobileRxBytes = 70L, mobileTxBytes = 7L,
                quality = MeasurementQuality.MEASURED
            )
        )

        aggregationEngine.rebuildDailyAggregateForDate(date)
        val rebuilt = db.usageDao().getDailyAggregateForDateSync(date)!!
        assertEquals(200L, rebuilt.wifiRxBytes!!.toLong())
        assertEquals(20L, rebuilt.wifiTxBytes!!.toLong())
        assertEquals(70L, rebuilt.mobileRxBytes!!.toLong())
        assertEquals(7L, rebuilt.mobileTxBytes!!.toLong())
        assertEquals(NetworkTotalsSource.OS_DEVICE_SUMMARY, rebuilt.wifiNetworkTotalsSource)
        assertEquals(NetworkTotalsSource.HOURLY_ROLLUP, rebuilt.mobileNetworkTotalsSource)
        assertEquals(NetworkTotalsSource.OS_MIXED_SUMMARY, rebuilt.networkTotalsSource)
    }

    @Test
    fun dailyRebuildDoesNotDeleteOsNetworkOnlyDate() = runTest {
        val date = "2026-12-18"
        db.usageDao().upsertDailyAggregate(
            DailyAggregateEntity(
                localDate = date, year = 2026, month = 12, dayOfMonth = 18,
                screenOnMs = 0L, screenOffMs = 0L, combinedAppForegroundMs = 0L,
                appsUsedCount = 0, totalSessions = 0, wholeDeviceDischargeMah = null,
                appAttributedMah = null, screenOffDischargeMah = null, unallocatedMah = null,
                totalEnergyJ = null, chargingSessionsCount = 0,
                wifiRxBytes = 123L, wifiTxBytes = 45L, mobileRxBytes = 67L, mobileTxBytes = 89L,
                usbConnectionsCount = 0,
                networkTotalsSource = NetworkTotalsSource.OS_UID_FALLBACK,
                networkTotalsUpdatedAtMs = 1_797_000_000_000L,
                wifiNetworkTotalsSource = NetworkTotalsSource.OS_UID_FALLBACK,
                mobileNetworkTotalsSource = NetworkTotalsSource.OS_UID_FALLBACK
            )
        )
        aggregationEngine.rebuildDailyAggregateForDate(date)
        val preserved = db.usageDao().getDailyAggregateForDateSync(date)
        assertNotNull(preserved)
        assertEquals(123L, preserved!!.wifiRxBytes!!.toLong())
        assertEquals(67L, preserved.mobileRxBytes!!.toLong())
    }

    @Test
    fun reconcileDailyNetworkRollup_mergesPerHourDevWithAppFallback() {
        val h10 = localHourEpoch(2026, 12, 18, 10)
        val h11 = localHourEpoch(2026, 12, 18, 11)
        val devRows = listOf(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = h10, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                screenOnMs = 600_000L, screenOffMs = 0L,
                wholeDeviceDischargeMah = null, screenOnDischargeMah = null, screenOffDischargeMah = null,
                appAttributedMah = null, unallocatedMah = null, reconciliationAdjustmentMah = null,
                totalEnergyJ = null, screenOffEnergyJ = null,
                wifiRxBytes = 100L, wifiTxBytes = 20L, mobileRxBytes = null, mobileTxBytes = null,
                quality = MeasurementQuality.MEASURED
            ),
            HourlyDeviceAggregateEntity(
                hourStartEpoch = h11, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 11,
                screenOnMs = 600_000L, screenOffMs = 0L,
                wholeDeviceDischargeMah = null, screenOnDischargeMah = null, screenOffDischargeMah = null,
                appAttributedMah = null, unallocatedMah = null, reconciliationAdjustmentMah = null,
                totalEnergyJ = null, screenOffEnergyJ = null,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = 300L, mobileTxBytes = 40L,
                quality = MeasurementQuality.MEASURED
            )
        )
        val appRows = listOf(
            HourlyAppAggregateEntity(
                packageName = "com.app.a", hourStartEpoch = h10, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                totalForegroundMs = 300_000L, onBatteryForegroundMs = 300_000L, chargingForegroundMs = 0L,
                sessionCount = 1, launchCount = 1, attributedMah = null, attributedEnergyJ = null,
                wifiRxBytes = 80L, wifiTxBytes = 10L, mobileRxBytes = 50L, mobileTxBytes = 5L,
                measurementQuality = MeasurementQuality.MEASURED
            ),
            HourlyAppAggregateEntity(
                packageName = "com.app.a", hourStartEpoch = h11, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 11,
                totalForegroundMs = 300_000L, onBatteryForegroundMs = 300_000L, chargingForegroundMs = 0L,
                sessionCount = 1, launchCount = 1, attributedMah = null, attributedEnergyJ = null,
                wifiRxBytes = 500L, wifiTxBytes = 60L, mobileRxBytes = 250L, mobileTxBytes = 30L,
                measurementQuality = MeasurementQuality.MEASURED
            )
        )

        val rollup = AggregationAndCleanupEngine.reconcileDailyNetworkRollup(devRows, appRows)
        // Hour 10 uses dev wifi (100/20) + app mobile (50/5); hour 11 uses app wifi (500/60) + dev mobile (300/40)
        assertEquals(600L, rollup.wifiRxBytes)
        assertEquals(80L, rollup.wifiTxBytes)
        assertEquals(350L, rollup.mobileRxBytes)
        assertEquals(45L, rollup.mobileTxBytes)
    }

    @Test
    fun aggregation_shrinksExistingRecoveredRowsImmediately_andUpdatesUnallocatedOnScreenOff() = runTest {
        val h10 = localHourEpoch(2026, 12, 18, 10)
        // Pre-seed recovered row covering 45 min in hour 10
        db.recoveredScreenDao().upsertRecoveredHourlyDevice(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = h10, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                screenOnMs = 45 * 60_000L, screenOffMs = 0L, osScreenOnMs = 45 * 60_000L
            )
        )
        db.recoveredScreenDao().upsertRecoveredHourlyApp(
            RecoveredHourlyAppScreenEntity(
                packageName = "com.app.a", hourStartEpoch = h10, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                totalForegroundMs = 45 * 60_000L, sessionCount = 1
            )
        )

        // Late measured foreground (30m) + screen-on (30m) + screen-off drain (20mAh) arrive for hour 10
        db.usageDao().insertRawForegroundSession(
            RawForegroundSessionEntity(
                packageName = "com.app.a",
                startTime = h10,
                endTime = h10 + 30 * 60_000L,
                localDate = "2026-12-18",
                hourStartEpoch = h10,
                onBatteryDurationMs = 30 * 60_000L,
                chargingDurationMs = 0L,
                attributedMah = 50.0,
                attributedEnergyJ = 50.0 * 3.85 * 3.6,
                sampleCount = 10,
                measurementQuality = MeasurementQuality.MEASURED,
                isAggregated = false
            )
        )
        db.usageDao().insertRawScreenSession(
            RawScreenSessionEntity(
                type = SessionTypes.SCREEN_ON,
                startTime = h10,
                endTime = h10 + 30 * 60_000L,
                localDate = "2026-12-18",
                startChargeUah = null, endChargeUah = null,
                startLevelPct = 90, endLevelPct = 88,
                deviceDischargeMah = null, deviceEnergyJ = null,
                quality = MeasurementQuality.MEASURED,
                isAggregated = false
            )
        )
        db.usageDao().insertRawScreenSession(
            RawScreenSessionEntity(
                type = SessionTypes.SCREEN_OFF,
                startTime = h10 + 30 * 60_000L,
                endTime = h10 + 50 * 60_000L,
                localDate = "2026-12-18",
                startChargeUah = null, endChargeUah = null,
                startLevelPct = 88, endLevelPct = 87,
                deviceDischargeMah = 20.0, deviceEnergyJ = 20.0 * 3.85 * 3.6,
                quality = MeasurementQuality.MEASURED,
                isAggregated = false
            )
        )

        val count = aggregationEngine.runAggregation()
        assertEquals(3, count)

        val dev = db.usageDao().getHourlyDeviceAggregate(h10)
        assertNotNull(dev)
        assertEquals(30 * 60_000L, dev!!.screenOnMs)
        assertEquals(20 * 60_000L, dev.screenOffMs)
        assertEquals(70.0, dev.wholeDeviceDischargeMah!!, 0.01)
        assertNotNull(dev.unallocatedMah)
        assertEquals(0.0, dev.unallocatedMah!!, 0.01)

        // Recovered row must immediately shrink to 30m remaining hour budget (60m - 30m measured)
        val recDev = db.recoveredScreenDao().getRecoveredHourlyDeviceForDateSync("2026-12-18").first()
        assertEquals(30 * 60_000L, recDev.screenOnMs)
        val recApp = db.recoveredScreenDao().getRecoveredHourlyAppsForDateSync("2026-12-18").first()
        assertEquals(30 * 60_000L, recApp.totalForegroundMs)

        // Raw sessions are retained for 10 days (not deleted at 48h), then deleted after 10d while preserving hourly rows
        val deletedAt48h = aggregationEngine.runSafe24HourCleanup(nowMs = h10 + 48 * oneHourMs)
        assertEquals(0, deletedAt48h)
        val deletedAfter10d = aggregationEngine.runSafe24HourCleanup(nowMs = h10 + 11 * 24 * oneHourMs)
        assertEquals(3, deletedAfter10d)
        assertNotNull(db.usageDao().getHourlyDeviceAggregate(h10))
    }

    @Test
    fun sanitizeCorruptedHourlyAggregates_preservesLegitimateUnallocatedMah() = runTest {
        val h10 = localHourEpoch(2026, 12, 18, 10)
        val validEnergyJ = 100.0 * 3.85 * 3.6
        // Corrupt duration overflow (70m) alongside valid wholeDeviceDischargeMah (100mAh > 60mAh app + 10mAh off -> 30mAh unallocated)
        db.usageDao().upsertHourlyAppAggregate(
            HourlyAppAggregateEntity(
                packageName = "com.app.a", hourStartEpoch = h10, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                totalForegroundMs = 70 * 60_000L, onBatteryForegroundMs = 70 * 60_000L, chargingForegroundMs = 0L,
                sessionCount = 1, launchCount = 1,
                attributedMah = 60.0, attributedEnergyJ = 60.0 * 3.85 * 3.6,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                measurementQuality = MeasurementQuality.MEASURED
            )
        )
        db.usageDao().upsertHourlyDeviceAggregate(
            HourlyDeviceAggregateEntity(
                hourStartEpoch = h10, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                screenOnMs = 60 * 60_000L, screenOffMs = 0L,
                wholeDeviceDischargeMah = 100.0, screenOnDischargeMah = 90.0, screenOffDischargeMah = 10.0,
                appAttributedMah = 60.0, unallocatedMah = 30.0, reconciliationAdjustmentMah = null,
                totalEnergyJ = validEnergyJ, screenOffEnergyJ = 10.0 * 3.85 * 3.6,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                quality = MeasurementQuality.MEASURED
            )
        )

        var notified = false
        aggregationEngine.onMeasuredDataChanged = { notified = true }
        val repaired = aggregationEngine.sanitizeCorruptedHourlyAggregates()
        assertEquals(1, repaired)
        assertTrue(notified)

        val fixedApp = db.usageDao().getHourlyAppAggregate("com.app.a", h10)!!
        assertEquals(60 * 60_000L, fixedApp.totalForegroundMs)

        val fixedDev = db.usageDao().getHourlyDeviceAggregate(h10)!!
        assertTrue("Expected positive unallocatedMah to be preserved, got ${fixedDev.unallocatedMah}", (fixedDev.unallocatedMah ?: 0.0) > 1.0)
        assertEquals(100.0, fixedDev.wholeDeviceDischargeMah!!, 0.01)
    }

    @Test
    fun recoveryCalculator_durationOnlyHour_subtractsKnownAppSpans_andAuthoritativeFreshShrinksStaleRow() {
        val h10 = localHourEpoch(2026, 12, 18, 10)
        val appCompact = TimeIntervalUtils.mergeEncodedHourOffsets(
            h10, "", listOf(TimeSpan(h10, h10 + 30 * 60_000L))
        )
        val ledger = mapOf(
            h10 to MeasuredCoverageHourEntity(
                hourStartEpoch = h10, localDate = "2026-12-18",
                measuredAppMs = 30 * 60_000L, measuredScreenOnMs = 30 * 60_000L,
                measuredAppIntervalsCompact = appCompact,
                measuredScreenIntervalsCompact = "",
                hasMeasuredDeviceCoverage = false, hasMeasuredAppCoverage = true,
                updatedAtMs = h10 + oneHourMs, durationOnly = true
            )
        )
        val timeline = ParsedUsageTimeline(
            earliestEventMs = h10,
            appIntervals = listOf(ReconciledForegroundInterval("com.app.a", h10, h10 + 45 * 60_000L)),
            deviceScreenOnIntervals = listOf(TimeSpan(h10, h10 + 45 * 60_000L)),
            deviceScreenOffIntervals = emptyList(),
            sawDeviceScreenEvents = true,
            sawAnyLifecycleEvent = true
        )
        val fresh = ScreenTimeRecoveryCalculator.compute(
            RecoveryComputationInput(
                timeline = timeline,
                measuredAppHours = mapOf(h10 to 30 * 60_000L),
                measuredDeviceScreenOnHours = mapOf(h10 to 30 * 60_000L),
                measuredDeviceScreenOffHours = emptyMap(),
                coverageLedger = ledger,
                retainedRawAppSpansByHour = emptyMap(),
                retainedRawScreenOnSpansByHour = emptyMap(),
                windowStartMs = h10,
                windowEndMs = h10 + oneHourMs,
                nowMs = h10 + oneHourMs
            )
        )
        assertEquals(15 * 60_000L, fresh.totalRecoveredDeviceScreenOnMs)
        assertEquals(15 * 60_000L, fresh.totalRecoveredAppMs)

        // Existing stale row had 40m; authoritative fresh hour shrinks it to 15m
        val staleApp = RecoveredHourlyAppScreenEntity(
            id = 5L, packageName = "com.app.a", hourStartEpoch = h10, localDate = "2026-12-18",
            year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
            totalForegroundMs = 40 * 60_000L, sessionCount = 2,
            attributedMah = 12.0, wifiRxBytes = 987L
        )
        val staleDev = RecoveredHourlyDeviceScreenEntity(
            hourStartEpoch = h10, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
            screenOnMs = 40 * 60_000L, screenOffMs = 0L, osScreenOnMs = 45 * 60_000L,
            wholeDeviceDischargeMah = 25.0, wifiRxBytes = 9_876L
        )
        val mergedAuth = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = fresh,
            existingApps = listOf(staleApp),
            existingDevices = listOf(staleDev),
            measuredAppHours = mapOf(h10 to 30 * 60_000L),
            measuredDeviceScreenOnHours = mapOf(h10 to 30 * 60_000L),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h10 + oneHourMs,
            authoritativeFreshHours = fresh.touchedHourStarts
        )
        assertEquals(15 * 60_000L, mergedAuth.totalStoredDeviceScreenOnMs)
        assertEquals(15 * 60_000L, mergedAuth.totalStoredAppMs)
        // Screen-time refreshes must preserve already-estimated/network H sidecar fields.
        assertEquals(987L, mergedAuth.appRowsToUpsert.single().wifiRxBytes)
        assertEquals(12.0, mergedAuth.appRowsToUpsert.single().attributedMah!!, 0.0001)
        assertEquals(9_876L, mergedAuth.deviceRowsToUpsert.single().wifiRxBytes)
        assertEquals(25.0, mergedAuth.deviceRowsToUpsert.single().wholeDeviceDischargeMah!!, 0.0001)

        // Empty authoritative output: this scan has no fresh rows and must not erase sidecar-only H rows.
        val emptyFresh = RecoveryComputationOutput(emptyList(), emptyList(), emptySet(), emptySet(), 0L, 0L)

        // Network-only H rows have zero foreground/screen time, but must survive later screen-only scans.
        val networkOnlyApp = RecoveredHourlyAppScreenEntity(
            id = 77L, packageName = "com.network.only", hourStartEpoch = h10,
            localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18,
            hourOfDay = 10, totalForegroundMs = 0L, sessionCount = 0, wifiRxBytes = 1234L
        )
        val networkOnlyDevice = RecoveredHourlyDeviceScreenEntity(
            hourStartEpoch = h10, localDate = "2026-12-18", year = 2026, month = 12,
            dayOfMonth = 18, hourOfDay = 10, screenOnMs = 0L, screenOffMs = 0L,
            wifiRxBytes = 4321L
        )
        val mergedNetworkOnly = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = emptyFresh,
            existingApps = listOf(networkOnlyApp),
            existingDevices = listOf(networkOnlyDevice),
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h10 + 10 * oneHourMs,
            authoritativeFreshHours = emptySet()
        )
        assertTrue(77L !in mergedNetworkOnly.appIdsToDelete)
        assertTrue(h10 !in mergedNetworkOnly.deviceHoursToDelete)

        // Expired hour NOT in authoritativeFreshHours preserves existing history when fresh is empty
        val mergedExpired = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = emptyFresh,
            existingApps = listOf(staleApp),
            existingDevices = listOf(staleDev),
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h10 + 10 * oneHourMs,
            authoritativeFreshHours = emptySet()
        )
        assertEquals(40 * 60_000L, mergedExpired.totalStoredDeviceScreenOnMs)
        assertEquals(40 * 60_000L, mergedExpired.totalStoredAppMs)
    }

    @Test
    fun recoveryMerge_appendsNewNonOverlappingIntervalsWithoutDoubleCounting() {
        val h = localHourEpoch(2026, 12, 18, 10)
        val first = TimeSpan(h, h + 25 * 60_000L)
        val later = TimeSpan(h + 30 * 60_000L, h + 35 * 60_000L)
        val existingApp = RecoveredHourlyAppScreenEntity(
            id = 1L, packageName = "com.app.a", hourStartEpoch = h, localDate = "2026-12-18",
            year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
            totalForegroundMs = 25 * 60_000L, sessionCount = 1,
            foregroundIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(h, listOf(first))
        )
        val existingDevice = RecoveredHourlyDeviceScreenEntity(
            hourStartEpoch = h, localDate = "2026-12-18", year = 2026, month = 12,
            dayOfMonth = 18, hourOfDay = 10, screenOnMs = 25 * 60_000L, screenOffMs = 0L,
            osScreenOnMs = 25 * 60_000L,
            screenOnIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(h, listOf(first)),
            screenOffIntervalsCompact = ""
        )
        val freshApp = RecoveredHourlyAppScreenEntity(
            packageName = "com.app.a", hourStartEpoch = h, localDate = "2026-12-18",
            year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
            totalForegroundMs = 5 * 60_000L, sessionCount = 1,
            foregroundIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(h, listOf(later))
        )
        val freshDevice = RecoveredHourlyDeviceScreenEntity(
            hourStartEpoch = h, localDate = "2026-12-18", year = 2026, month = 12,
            dayOfMonth = 18, hourOfDay = 10, screenOnMs = 5 * 60_000L, screenOffMs = 0L,
            osScreenOnMs = 30 * 60_000L,
            screenOnIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(h, listOf(later)),
            screenOffIntervalsCompact = ""
        )
        val result = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = RecoveryComputationOutput(
                hourlyAppRows = listOf(freshApp), hourlyDeviceRows = listOf(freshDevice),
                touchedHourStarts = setOf(h), touchedDates = setOf("2026-12-18"),
                totalRecoveredAppMs = 5 * 60_000L, totalRecoveredDeviceScreenOnMs = 5 * 60_000L
            ),
            existingApps = listOf(existingApp), existingDevices = listOf(existingDevice),
            measuredAppHours = emptyMap(), measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(), sawDeviceScreenEvents = true,
            nowMs = h + oneHourMs, authoritativeFreshHours = emptySet()
        )

        val app = result.appRowsToUpsert.single()
        val device = result.deviceRowsToUpsert.single()
        assertEquals(30 * 60_000L, app.totalForegroundMs)
        assertEquals(2, app.sessionCount)
        assertEquals(30 * 60_000L, device.screenOnMs)
        assertEquals(
            "0-1500000,1800000-2100000",
            app.foregroundIntervalsCompact
        )
        assertEquals(
            "0-1500000,1800000-2100000",
            device.screenOnIntervalsCompact
        )
    }

    @Test
    fun splitNetworkBucketAcrossHours_splitsTwoHourBucketExactlyWithRemainderPreserved() {
        val h10 = localHourEpoch(2026, 12, 18, 10)
        val h11 = localHourEpoch(2026, 12, 18, 11)
        val h12 = localHourEpoch(2026, 12, 18, 12)
        val slices = NetworkAndUsageStatsReader.splitNetworkBucketAcrossHours(
            startMs = h10,
            endMs = h12,
            rxBytes = 1001L,
            txBytes = 505L
        )
        assertEquals(2, slices.size)
        assertEquals(h10, slices[0].hourStartEpoch)
        assertEquals(h11, slices[1].hourStartEpoch)
        assertEquals(1001L, slices.sumOf { it.rxBytes })
        assertEquals(505L, slices.sumOf { it.txBytes })
    }

    @Test
    fun estimationEngine_enforcesMeasuredHours_perTransportNetwork_sharedUidDedup_voltageBounds_andDailyCap() {
        val base = localHourEpoch(2026, 12, 10, 10)
        val measuredApps = mutableListOf<HourlyAppAggregateEntity>()
        val measuredDevs = mutableListOf<HourlyDeviceAggregateEntity>()
        for (d in 0..3) {
            val h = base + d * 24 * oneHourMs
            val date = TimeAndFormatUtils.formatLocalDate(h)
            val cal = Calendar.getInstance().apply { timeInMillis = h }
            measuredApps.add(
                HourlyAppAggregateEntity(
                    packageName = "com.app.a", hourStartEpoch = h, localDate = date,
                    year = cal.get(Calendar.YEAR), month = cal.get(Calendar.MONTH) + 1,
                    dayOfMonth = cal.get(Calendar.DAY_OF_MONTH), hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                    totalForegroundMs = oneHourMs, onBatteryForegroundMs = oneHourMs, chargingForegroundMs = 0L,
                    sessionCount = 2, launchCount = 2, attributedMah = 120.0, attributedEnergyJ = 120.0 * 3.85 * 3.6,
                    wifiRxBytes = 1000L, wifiTxBytes = 200L, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            )
            measuredDevs.add(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date,
                    year = cal.get(Calendar.YEAR), month = cal.get(Calendar.MONTH) + 1,
                    dayOfMonth = cal.get(Calendar.DAY_OF_MONTH), hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                    screenOnMs = oneHourMs, screenOffMs = 0L,
                    wholeDeviceDischargeMah = 200.0, screenOnDischargeMah = 200.0, screenOffDischargeMah = 0.0,
                    appAttributedMah = 120.0, unallocatedMah = 80.0, reconciliationAdjustmentMah = 0.0,
                    totalEnergyJ = 200.0 * 3.85 * 3.6, screenOffEnergyJ = 0.0,
                    wifiRxBytes = 1000L, wifiTxBytes = 200L, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED
                )
            )
        }
        val profiles = EstimationEngine.computeProfiles(
            EstimationBaselineInput(
                measuredHourlyApps = measuredApps,
                measuredHourlyDevices = measuredDevs,
                measuredTrueBatteryApps = emptyList(),
                measuredTrueBatteryDevices = emptyList(),
                capacityMahUsed = 5000.0,
                nowMs = base + 10 * 24 * oneHourMs
            )
        )

        val hFullMeasured = localHourEpoch(2026, 12, 18, 9)
        val hGap = localHourEpoch(2026, 12, 18, 10)
        val sharedBytes = OsNetworkHourBytes(wifiRxBytes = 500L, wifiTxBytes = 100L, mobileRxBytes = 300L, mobileTxBytes = 50L)

        val result = EstimationEngine.estimateRecoveredHours(
            profileSet = profiles,
            recoveredApps = listOf(
                RecoveredHourlyAppScreenEntity(packageName = "com.app.a", hourStartEpoch = hFullMeasured, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 9, totalForegroundMs = 30 * 60_000L, sessionCount = 1),
                RecoveredHourlyAppScreenEntity(packageName = "com.shared.1", hourStartEpoch = hGap, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10, totalForegroundMs = 20 * 60_000L, sessionCount = 1),
                RecoveredHourlyAppScreenEntity(packageName = "com.shared.2", hourStartEpoch = hGap, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10, totalForegroundMs = 10 * 60_000L, sessionCount = 1)
            ),
            recoveredDevices = listOf(
                RecoveredHourlyDeviceScreenEntity(hourStartEpoch = hFullMeasured, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 9, screenOnMs = 30 * 60_000L, screenOffMs = 0L),
                RecoveredHourlyDeviceScreenEntity(hourStartEpoch = hGap, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10, screenOnMs = 30 * 60_000L, screenOffMs = 0L)
            ),
            osNetworkByAppHour = mapOf(
                ("com.shared.1" to hGap) to sharedBytes,
                ("com.shared.2" to hGap) to sharedBytes
            ),
            osNetworkByHour = emptyMap(),
            packageUids = mapOf("com.shared.1" to 10100, "com.shared.2" to 10100),
            measuredHourEpochs = setOf(hFullMeasured),
            measuredWifiHours = setOf(hGap),
            measuredMobileHours = emptySet(),
            nowMs = base + 10 * 24 * oneHourMs
        )

        // Fully measured hour skipped completely
        assertTrue(result.appRows.none { it.hourStartEpoch == hFullMeasured })
        assertTrue(result.deviceRows.none { it.hourStartEpoch == hFullMeasured })

        val devRow = result.deviceRows.single()
        // Wi-Fi already measured -> nulled out; Mobile recovered and shared-UID deduped (300/50, NOT 600/100)
        assertNull(devRow.wifiRxBytes)
        assertNull(devRow.wifiTxBytes)
        assertEquals(300L, devRow.mobileRxBytes)
        assertEquals(50L, devRow.mobileTxBytes)

        // Implied Li-ion voltage stays inside [3.0V, 4.45V]
        val impliedV = devRow.totalEnergyJ!! / (devRow.wholeDeviceDischargeMah!! * 3.6)
        assertTrue("Expected implied voltage in [3.0, 4.45], got $impliedV", impliedV in 3.0..4.45)

        // A measured RX counter must not block recovery of the missing TX counter.
        // This applies independently to app-level and device-level hourly records.
        val directionalResult = EstimationEngine.estimateRecoveredHours(
            profileSet = profiles,
            recoveredApps = listOf(
                RecoveredHourlyAppScreenEntity(
                    packageName = "com.directional", hourStartEpoch = hGap,
                    localDate = "2026-12-18", year = 2026, month = 12,
                    dayOfMonth = 18, hourOfDay = 10,
                    totalForegroundMs = 20 * 60_000L, sessionCount = 1
                )
            ),
            recoveredDevices = listOf(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = hGap, localDate = "2026-12-18",
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                    screenOnMs = 20 * 60_000L, screenOffMs = 0L
                )
            ),
            osNetworkByAppHour = mapOf(
                ("com.directional" to hGap) to OsNetworkHourBytes(
                    wifiRxBytes = 900L, wifiTxBytes = 500L,
                    mobileRxBytes = 300L, mobileTxBytes = 100L
                )
            ),
            osNetworkByHour = mapOf(
                hGap to OsNetworkHourSnapshot(
                    deviceWifiRxBytes = 9_000L,
                    deviceWifiTxBytes = 5_000L,
                    deviceMobileRxBytes = 3_000L,
                    deviceMobileTxBytes = 1_000L
                )
            ),
            measuredWifiRxHours = setOf(hGap),
            measuredAppNetworkByHour = mapOf(
                ("com.directional" to hGap) to OsNetworkHourBytes(
                    wifiRxBytes = 111L, wifiTxBytes = null,
                    mobileRxBytes = null, mobileTxBytes = null
                )
            ),
            nowMs = base + 10 * 24 * oneHourMs
        )
        val directionalApp = directionalResult.appRows.single()
        val directionalDevice = directionalResult.deviceRows.single()
        assertNull(directionalApp.wifiRxBytes)
        assertEquals(500L, directionalApp.wifiTxBytes)
        assertEquals(300L, directionalApp.mobileRxBytes)
        assertEquals(100L, directionalApp.mobileTxBytes)
        assertNull(directionalDevice.wifiRxBytes)
        assertEquals(5_000L, directionalDevice.wifiTxBytes)
        assertEquals(3_000L, directionalDevice.mobileRxBytes)
        assertEquals(1_000L, directionalDevice.mobileTxBytes)

        // rebuildEstimatedDaily caps combinedFgMs strictly per hour against device screenOnMs
        val daily = EstimationEngine.rebuildEstimatedDaily(
            appRows = listOf(
                EstimatedHourlyAppEntity(
                    packageName = "com.app.a", hourStartEpoch = hGap, localDate = "2026-12-18",
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                    totalForegroundMs = 50 * 60_000L, onBatteryForegroundMs = 50 * 60_000L, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 50.0, attributedEnergyJ = 600.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    confidence = 0.5, sourceTier = "APP_PROFILE", modelVersion = EstimationEngine.MODEL_VERSION, computedAtMs = hGap
                )
            ),
            deviceRows = listOf(
                EstimatedHourlyDeviceEntity(
                    hourStartEpoch = hGap, localDate = "2026-12-18",
                    year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                    screenOnMs = 20 * 60_000L, screenOffMs = 0L,
                    wholeDeviceDischargeMah = 50.0, screenOnDischargeMah = 50.0, screenOffDischargeMah = 0.0,
                    appAttributedMah = 50.0, unallocatedMah = 0.0, reconciliationAdjustmentMah = 0.0,
                    totalEnergyJ = 600.0, screenOffEnergyJ = 0.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    confidence = 0.5, modelVersion = EstimationEngine.MODEL_VERSION, computedAtMs = hGap
                )
            )
        ).single()
        assertEquals(20 * 60_000L, daily.combinedAppForegroundMs)
    }

    @Test
    fun estimationCoordinator_detectsSameCountDurationChangeViaFingerprint() = runTest {
        val base = localHourEpoch(2026, 12, 10, 10)
        for (d in 0..3) {
            val h = base + d * 24 * oneHourMs
            val date = TimeAndFormatUtils.formatLocalDate(h)
            val cal = Calendar.getInstance().apply { timeInMillis = h }
            db.usageDao().upsertHourlyAppAggregate(
                HourlyAppAggregateEntity(
                    packageName = "com.app.a", hourStartEpoch = h, localDate = date,
                    year = cal.get(Calendar.YEAR), month = cal.get(Calendar.MONTH) + 1,
                    dayOfMonth = cal.get(Calendar.DAY_OF_MONTH), hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                    totalForegroundMs = oneHourMs, onBatteryForegroundMs = oneHourMs, chargingForegroundMs = 0L,
                    sessionCount = 2, launchCount = 2, attributedMah = 120.0, attributedEnergyJ = 120.0 * 3.85 * 3.6,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    measurementQuality = MeasurementQuality.MEASURED
                )
            )
            db.usageDao().upsertHourlyDeviceAggregate(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h, localDate = date,
                    year = cal.get(Calendar.YEAR), month = cal.get(Calendar.MONTH) + 1,
                    dayOfMonth = cal.get(Calendar.DAY_OF_MONTH), hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
                    screenOnMs = oneHourMs, screenOffMs = 0L,
                    wholeDeviceDischargeMah = 200.0, screenOnDischargeMah = 200.0, screenOffDischargeMah = 0.0,
                    appAttributedMah = 120.0, unallocatedMah = 80.0, reconciliationAdjustmentMah = 0.0,
                    totalEnergyJ = 200.0 * 3.85 * 3.6, screenOffEnergyJ = 0.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    quality = MeasurementQuality.MEASURED
                )
            )
        }

        val hGap = localHourEpoch(2026, 12, 18, 10)
        db.recoveredScreenDao().upsertRecoveredHourlyDevice(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = hGap, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                screenOnMs = 15 * 60_000L, screenOffMs = 0L
            )
        )
        db.recoveredScreenDao().upsertRecoveredHourlyApp(
            RecoveredHourlyAppScreenEntity(
                id = 1L, packageName = "com.app.a", hourStartEpoch = hGap, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                totalForegroundMs = 15 * 60_000L, sessionCount = 1
            )
        )

        val coordinator = EstimationCoordinator(
            db = db,
            settingsStore = settingsStore,
            estimationRepository = EstimationRepository(db),
            debounceMs = 0L
        )
        val first = coordinator.runRecalculation(reason = "initial", forceFull = false, nowMs = hGap + oneHourMs)
        assertTrue(first.rowsWritten > 0)
        val firstEstimatedMah = db.estimationDao().getAllEstimatedHourlyAppsSync().single().attributedMah

        // Identical inputs -> fingerprint cache skips recomputation
        val skipped = coordinator.runRecalculation(reason = "repeat", forceFull = false, nowMs = hGap + oneHourMs + 1000L)
        assertEquals(0, skipped.rowsWritten)

        // SAME row count (1 app row), changed duration (15m -> 35m) -> fingerprint detects change and recomputes!
        db.recoveredScreenDao().upsertRecoveredHourlyDevice(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = hGap, localDate = "2026-12-18", year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                screenOnMs = 35 * 60_000L, screenOffMs = 0L
            )
        )
        db.recoveredScreenDao().upsertRecoveredHourlyApp(
            RecoveredHourlyAppScreenEntity(
                id = 1L, packageName = "com.app.a", hourStartEpoch = hGap, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 10,
                totalForegroundMs = 35 * 60_000L, sessionCount = 1
            )
        )
        val recomputed = coordinator.runRecalculation(reason = "duration_updated", forceFull = false, nowMs = hGap + 2 * oneHourMs)
        assertTrue("Expected recomputation after same-count duration change", recomputed.rowsWritten > 0)
        val updatedEst = db.estimationDao().getAllEstimatedHourlyAppsSync().single()
        assertEquals(35 * 60_000L, updatedEst.totalForegroundMs)
        // Screen time is recovered immediately, but resource estimates refresh only once per day.
        assertEquals(firstEstimatedMah, updatedEst.attributedMah)
    }

    @Test
    fun usageSummaryMerger_trueBatteryFullDayMeasuredSuppressesSameDayEstimatedHours() {
        val d1Start = localHourEpoch(2026, 12, 18, 0)
        val d1End = d1Start + 24 * oneHourMs
        val d1Hour5 = localHourEpoch(2026, 12, 18, 5)
        val d2Hour5 = localHourEpoch(2026, 12, 19, 5)

        val measuredApps = listOf(
            TrueBatteryHourlyAppEntity(
                id = 1L, packageName = "com.app.a", uid = 10001,
                hourStartEpoch = d1Start, hourEndEpoch = d1End, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 0,
                totalMah = 150.0, foregroundMah = 100.0, backgroundMah = 50.0,
                totalEnergyJ = 2000.0, foregroundEnergyJ = 1400.0, backgroundEnergyJ = 600.0,
                foregroundMs = 3_600_000L, backgroundActiveMs = 0L,
                cpuMah = 50.0, gpuMah = 30.0, networkMah = 20.0, wakelockMah = 10.0, otherResourceMah = 40.0,
                cpuTimeMs = 1000L, wakelockMs = 100L, wifiBytes = 1000L, mobileBytes = 0L,
                measurementClassification = MeasurementQuality.MEASURED, sourceTier = "CHECKIN", coverageRatio = 1.0
            )
        )
        val estApps = listOf(
            EstimatedTrueBatteryAppEntity(
                id = 10L, packageName = "com.app.a", uid = 10001,
                hourStartEpoch = d1Hour5, hourEndEpoch = d1Hour5 + oneHourMs, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 5,
                totalMah = 25.0, foregroundMah = 20.0, backgroundMah = 5.0,
                totalEnergyJ = 350.0, foregroundEnergyJ = 280.0, backgroundEnergyJ = 70.0,
                foregroundMs = 600_000L, backgroundActiveMs = 0L,
                cpuMah = 10.0, gpuMah = 5.0, networkMah = 5.0, wakelockMah = 2.0, otherResourceMah = 3.0,
                cpuTimeMs = 500L, wakelockMs = 50L, wifiBytes = 200L, mobileBytes = 0L,
                measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED, sourceTier = "RECOVERY_MODEL", coverageRatio = 0.7
            ),
            EstimatedTrueBatteryAppEntity(
                id = 11L, packageName = "com.app.a", uid = 10001,
                hourStartEpoch = d2Hour5, hourEndEpoch = d2Hour5 + oneHourMs, localDate = "2026-12-19",
                year = 2026, month = 12, dayOfMonth = 19, hourOfDay = 5,
                totalMah = 30.0, foregroundMah = 25.0, backgroundMah = 5.0,
                totalEnergyJ = 420.0, foregroundEnergyJ = 350.0, backgroundEnergyJ = 70.0,
                foregroundMs = 900_000L, backgroundActiveMs = 0L,
                cpuMah = 12.0, gpuMah = 6.0, networkMah = 6.0, wakelockMah = 2.0, otherResourceMah = 4.0,
                cpuTimeMs = 600L, wakelockMs = 60L, wifiBytes = 300L, mobileBytes = 0L,
                measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED, sourceTier = "RECOVERY_MODEL", coverageRatio = 0.7
            )
        )
        val mergedApps = UsageSummaryMerger.mergeTrueBatteryApps(measuredApps, estApps, ScreenTimeDisplayMode.FULL)
        // Dec 18 hour 5 must be suppressed; Dec 19 hour 5 must be included
        assertEquals(2, mergedApps.size)
        assertTrue(mergedApps.any { it.localDate == "2026-12-18" && it.totalMah == 150.0 })
        assertTrue(mergedApps.any { it.localDate == "2026-12-19" && it.totalMah == 30.0 })

        val measuredDevs = listOf(
            TrueBatteryHourlyDeviceEntity(
                hourStartEpoch = d1Start, hourEndEpoch = d1End, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 0,
                wholeDeviceDischargeMah = 400.0, displayExcludedMah = 100.0, systemServicesMah = 50.0,
                appAttributableMah = 200.0, unattributableMah = 50.0, avgVoltageMv = 3850,
                measurementClassification = MeasurementQuality.MEASURED, coverageRatio = 1.0
            )
        )
        val estDevs = listOf(
            EstimatedTrueBatteryDeviceEntity(
                hourStartEpoch = d1Hour5, hourEndEpoch = d1Hour5 + oneHourMs, localDate = "2026-12-18",
                year = 2026, month = 12, dayOfMonth = 18, hourOfDay = 5,
                wholeDeviceDischargeMah = 40.0, displayExcludedMah = 10.0, systemServicesMah = 5.0,
                appAttributableMah = 20.0, unattributableMah = 5.0, avgVoltageMv = 3850,
                measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED, coverageRatio = 0.7
            ),
            EstimatedTrueBatteryDeviceEntity(
                hourStartEpoch = d2Hour5, hourEndEpoch = d2Hour5 + oneHourMs, localDate = "2026-12-19",
                year = 2026, month = 12, dayOfMonth = 19, hourOfDay = 5,
                wholeDeviceDischargeMah = 50.0, displayExcludedMah = 12.0, systemServicesMah = 6.0,
                appAttributableMah = 25.0, unattributableMah = 7.0, avgVoltageMv = 3850,
                measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED, coverageRatio = 0.7
            )
        )
        val mergedDevs = UsageSummaryMerger.mergeTrueBatteryDevices(measuredDevs, estDevs, ScreenTimeDisplayMode.FULL)
        assertEquals(2, mergedDevs.size)
        assertTrue(mergedDevs.any { it.localDate == "2026-12-18" && it.wholeDeviceDischargeMah == 400.0 })
        assertTrue(mergedDevs.any { it.localDate == "2026-12-19" && it.wholeDeviceDischargeMah == 50.0 })
    }
}
