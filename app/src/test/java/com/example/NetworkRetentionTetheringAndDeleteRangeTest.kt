package com.example

import android.app.usage.NetworkStats
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.MonitoringSampleEntity
import com.example.data.db.MonitoringSessionEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsBackupCodec
import com.example.data.prefs.SupremeSettings
import com.example.domain.MonitoringHistoryTimeFilter
import com.example.domain.MonitoringMode
import com.example.domain.MonitoringSessionOverview
import com.example.domain.MonitoringSessionStatus
import com.example.domain.NetworkSessionLifecycleEngine
import com.example.domain.NetworkSessionRepository
import com.example.domain.TimeAndFormatUtils
import com.example.monitoring.NetworkAndUsageStatsReader
import com.example.ui.components.computeNetworkPeriodInsights
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NetworkRetentionTetheringAndDeleteRangeTest {

    @After
    fun tearDown() {
        SupremeOnDatabase.closeAndReset()
    }

    @Test
    fun retentionDays_clampsTo1DayThrough10Years_andFormatsLabels() {
        assertEquals(1, NetworkSessionLifecycleEngine.clampRetentionDays(0))
        assertEquals(1, NetworkSessionLifecycleEngine.clampRetentionDays(-5))
        assertEquals(7, NetworkSessionLifecycleEngine.clampRetentionDays(7))
        assertEquals(365, NetworkSessionLifecycleEngine.clampRetentionDays(365))
        assertEquals(3650, NetworkSessionLifecycleEngine.clampRetentionDays(3650))
        assertEquals(3650, NetworkSessionLifecycleEngine.clampRetentionDays(9999))

        assertEquals("1 day", NetworkSessionLifecycleEngine.formatRetentionLabel(1))
        assertEquals("7 days", NetworkSessionLifecycleEngine.formatRetentionLabel(7))
        assertEquals("30 days", NetworkSessionLifecycleEngine.formatRetentionLabel(30))
        assertEquals("1 year", NetworkSessionLifecycleEngine.formatRetentionLabel(365))
        assertEquals("10 years", NetworkSessionLifecycleEngine.formatRetentionLabel(3650))
        assertEquals("1y", NetworkSessionLifecycleEngine.shortRetentionLabel(365))
        assertEquals("10y", NetworkSessionLifecycleEngine.shortRetentionLabel(3650))
        assertEquals("90d", NetworkSessionLifecycleEngine.shortRetentionLabel(90))
    }

    @Test
    fun resolveHistoryTimeWindow_honorsCustomRetentionUpTo10Years() {
        val nowMs = 1_800_000_000_000L
        val twoYearsAgoMs = nowMs - (730L * 86_400_000L)

        // Default 7d clamps a 2-year-old start to 7d ago
        val (clamped7dStart, _) = NetworkSessionLifecycleEngine.resolveHistoryTimeWindow(
            filter = MonitoringHistoryTimeFilter.CUSTOM,
            customStartMs = twoYearsAgoMs,
            customEndMs = nowMs,
            nowMs = nowMs,
            retentionDays = 7
        )
        assertEquals(NetworkSessionLifecycleEngine.retentionCutoffMs(nowMs, 7), clamped7dStart)

        // 10-year retention allows querying 2 years back without clamping
        val (tenYearStart, tenYearEnd) = NetworkSessionLifecycleEngine.resolveHistoryTimeWindow(
            filter = MonitoringHistoryTimeFilter.CUSTOM,
            customStartMs = twoYearsAgoMs,
            customEndMs = nowMs,
            nowMs = nowMs,
            retentionDays = 3650
        )
        assertEquals(twoYearsAgoMs, tenYearStart)
        assertEquals(nowMs, tenYearEnd)
    }

    @Test
    fun resolveHistoryBucketBounds_preservesInitialBucket_thenFullMinuteAlignment() {
        val minuteBase = 60_000L * 30_000_000L // exact :00 boundary
        val midMinuteStart = minuteBase + 12_000L // :12 seconds

        val initial = NetworkSessionLifecycleEngine.resolveHistoryBucketBounds(
            sessionStartMs = midMinuteStart,
            pointTimestampMs = midMinuteStart + 5_000L
        )
        assertTrue(initial.isInitialBucket)
        assertEquals(NetworkSessionLifecycleEngine.INITIAL_BUCKET_LABEL, initial.bucketLabel)
        assertEquals(midMinuteStart, initial.startMs)
        assertEquals(minuteBase + 60_000L, initial.endMs)

        val steadyState = NetworkSessionLifecycleEngine.resolveHistoryBucketBounds(
            sessionStartMs = midMinuteStart,
            pointTimestampMs = minuteBase + 65_000L
        )
        assertFalse(steadyState.isInitialBucket)
        assertNull(steadyState.bucketLabel)
        assertEquals(minuteBase + 60_000L, steadyState.startMs)
        assertEquals(minuteBase + 120_000L, steadyState.endMs)
    }

    @Test
    fun virtualUidResolution_mapsTetheringRemovedAndSystemCleanly() {
        assertEquals(
            NetworkAndUsageStatsReader.PKG_TETHERING,
            NetworkAndUsageStatsReader.resolveUidPackageKey(NetworkStats.Bucket.UID_TETHERING, emptyList())
        )
        assertEquals(
            NetworkAndUsageStatsReader.PKG_REMOVED,
            NetworkAndUsageStatsReader.resolveUidPackageKey(NetworkStats.Bucket.UID_REMOVED, emptyList())
        )
        assertEquals(
            NetworkAndUsageStatsReader.PKG_SYSTEM_OS,
            NetworkAndUsageStatsReader.resolveUidPackageKey(0, emptyList())
        )
        assertEquals(
            "com.example.browser",
            NetworkAndUsageStatsReader.resolveUidPackageKey(10123, listOf("com.example.browser"))
        )

        val tetherId = NetworkAndUsageStatsReader.resolveVirtualPackageIdentity(NetworkAndUsageStatsReader.PKG_TETHERING)
        assertNotNull(tetherId)
        assertEquals("Hotspot & Tethering", tetherId!!.appName)
        assertTrue(tetherId.isSystemApp)
    }

    @Test
    fun settingsBackupCodec_roundTripsLiveNetworkRetentionDays() {
        val original = SupremeSettings(liveNetworkRetentionDays = 730)
        val encoded = SettingsBackupCodec.encodeToJson(original)
        val decoded = SettingsBackupCodec.mergeIntoCurrent(
            current = SupremeSettings(liveNetworkRetentionDays = 7),
            json = encoded,
            mergedInstallEpochMs = 1_000L
        )
        assertEquals(730, decoded.merged.liveNetworkRetentionDays)

        encoded.put("liveNetworkRetentionDays", 99999)
        val clamped = SettingsBackupCodec.mergeIntoCurrent(
            current = SupremeSettings(liveNetworkRetentionDays = 7),
            json = encoded,
            mergedInstallEpochMs = 1_000L
        )
        assertEquals(3650, clamped.merged.liveNetworkRetentionDays)
    }

    @Test
    fun periodInsights_computesAveragePeakPriorDeltaAndSessionStats() {
        fun dayRow(date: String, wRx: Long, wTx: Long, mRx: Long, mTx: Long) = DailyAggregateEntity(
            localDate = date, year = 2026, month = 12, dayOfMonth = date.takeLast(2).toInt(),
            screenOnMs = 0L, screenOffMs = 0L, combinedAppForegroundMs = 0L, appsUsedCount = 0,
            totalSessions = 0, wholeDeviceDischargeMah = null, appAttributedMah = null,
            screenOffDischargeMah = null, unallocatedMah = null, totalEnergyJ = null,
            chargingSessionsCount = 0, wifiRxBytes = wRx, wifiTxBytes = wTx,
            mobileRxBytes = mRx, mobileTxBytes = mTx, usbConnectionsCount = 0
        )

        val prior = listOf(
            dayRow("2026-12-09", 100L, 0L, 0L, 0L),
            dayRow("2026-12-10", 100L, 0L, 0L, 0L)
        )
        val current = listOf(
            dayRow("2026-12-11", 100L, 100L, 0L, 0L),
            dayRow("2026-12-12", 200L, 0L, 100L, 0L)
        )
        val session = MonitoringSessionOverview(
            sessionId = "s1", startTimeMs = 1_000L, endTimeMs = 61_000L,
            status = MonitoringSessionStatus.FINALIZED, mode = MonitoringMode.KEEP_ON,
            totalDownloadedBytes = 300L, totalUploadedBytes = 100L, totalCombinedBytes = 400L,
            avgDownloadBytesPerSec = 5.0, avgUploadBytesPerSec = 1.6,
            confirmedDurationMs = 60_000L, wallDurationMs = 60_000L,
            confirmedSampleCount = 1, ambiguousSampleCount = 0, unavailableSampleCount = 0,
            discontinuityCount = 2, hasWifi = true, hasMobile = true,
            transportSummaryLabel = "Wi-Fi + Mobile"
        )

        val insights = computeNetworkPeriodInsights(
            dailyRows = current,
            last30Rows = prior + current,
            rangeStartDate = "2026-12-11",
            rangeEndDate = "2026-12-12",
            rangeCombinedBytes = 500L,
            rangeRxBytes = 400L,
            rangeTxBytes = 100L,
            sessionsInRange = listOf(session)
        )
        assertEquals(2, insights.dayCount)
        assertEquals(2, insights.activeTrafficDays)
        assertEquals(250L, insights.dailyAverageBytes)
        assertEquals("2026-12-12", insights.peakDayDate)
        assertEquals(300L, insights.peakDayBytes)
        assertEquals(80, insights.downloadSharePct)
        assertEquals(20, insights.uploadSharePct)
        assertEquals(150, insights.priorDeltaPct) // (500 - 200) / 200 = +150%
        assertEquals(1, insights.sessionCountInRange)
        assertEquals(60_000L, insights.totalSessionDurationMs)
        assertEquals(2, insights.totalTransportTransitions)
    }

    @Test
    fun deleteInDateRange_deletesOnlyTargetedDatesAcrossRecoveredEstimatedAndLiveNetwork() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<SupremeOnApplication>()
        val db = Room.inMemoryDatabaseBuilder(ctx, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val recDao = db.recoveredScreenDao()
        val estDao = db.estimationDao()
        val netDao = db.networkMonitoringDao()

        val dates = listOf("2026-12-01", "2026-12-05", "2026-12-10")
        for ((idx, d) in dates.withIndex()) {
            val hourEpoch = TimeAndFormatUtils.parseLocalDateStartMs(d) + 3_600_000L
            val day = d.takeLast(2).toInt()
            recDao.upsertRecoveredHourlyApp(
                RecoveredHourlyAppScreenEntity(
                    packageName = "pkg.a", hourStartEpoch = hourEpoch, localDate = d,
                    year = 2026, month = 12, dayOfMonth = day, hourOfDay = 1,
                    totalForegroundMs = 60_000L, sessionCount = 1
                )
            )
            recDao.upsertRecoveredHourlyDevice(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = hourEpoch, localDate = d,
                    year = 2026, month = 12, dayOfMonth = day, hourOfDay = 1,
                    screenOnMs = 60_000L, screenOffMs = 0L
                )
            )
            recDao.upsertRecoveredDaily(
                RecoveredDailyScreenEntity(
                    localDate = d, year = 2026, month = 12, dayOfMonth = day,
                    screenOnMs = 60_000L, screenOffMs = 0L, combinedAppForegroundMs = 60_000L,
                    appsUsedCount = 1, totalSessions = 1
                )
            )
            estDao.upsertEstimatedHourlyApp(
                EstimatedHourlyAppEntity(
                    packageName = "pkg.a", hourStartEpoch = hourEpoch, localDate = d,
                    year = 2026, month = 12, dayOfMonth = day, hourOfDay = 1,
                    totalForegroundMs = 60_000L, onBatteryForegroundMs = 60_000L,
                    chargingForegroundMs = 0L, sessionCount = 1, launchCount = 1,
                    attributedMah = 5.0, attributedEnergyJ = 20.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
                )
            )
            estDao.upsertEstimatedHourlyDevice(
                EstimatedHourlyDeviceEntity(
                    hourStartEpoch = hourEpoch, localDate = d,
                    year = 2026, month = 12, dayOfMonth = day, hourOfDay = 1,
                    screenOnMs = 60_000L, screenOffMs = 0L,
                    wholeDeviceDischargeMah = 10.0, screenOnDischargeMah = 10.0, screenOffDischargeMah = 0.0,
                    appAttributedMah = 5.0, unallocatedMah = 5.0, reconciliationAdjustmentMah = 0.0,
                    totalEnergyJ = 40.0, screenOffEnergyJ = 0.0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
                )
            )
            estDao.upsertEstimatedDaily(
                EstimatedDailyEntity(
                    localDate = d, year = 2026, month = 12, dayOfMonth = day,
                    screenOnMs = 60_000L, screenOffMs = 0L, combinedAppForegroundMs = 60_000L,
                    appsUsedCount = 1, totalSessions = 1,
                    wholeDeviceDischargeMah = 10.0, appAttributedMah = 5.0, screenOffDischargeMah = 0.0,
                    unallocatedMah = 5.0, totalEnergyJ = 40.0, chargingSessionsCount = 0,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null,
                    usbConnectionsCount = 0
                )
            )
            val sid = "sess_$idx"
            netDao.upsertSession(
                MonitoringSessionEntity(
                    sessionId = sid, startTimeMs = hourEpoch, endTimeMs = hourEpoch + 60_000L,
                    status = MonitoringSessionStatus.FINALIZED.key, monitoringMode = MonitoringMode.KEEP_ON.key,
                    lastActiveTransport = "WIFI", lastVerifiedSampleAtMs = hourEpoch + 60_000L,
                    graceStartedAtMs = null, graceDeadlineMs = null, graceReason = null,
                    discontinuityCount = 0, transportTransitionsJson = "[]",
                    createdAtMs = hourEpoch, updatedAtMs = hourEpoch + 60_000L
                )
            )
            netDao.insertSamples(
                listOf(
                    MonitoringSampleEntity(
                        sessionId = sid, timestampMs = hourEpoch + 60_000L,
                        intervalStartMs = hourEpoch, intervalEndMs = hourEpoch + 60_000L,
                        actualDurationMs = 60_000L, configuredIntervalSec = 60,
                        downloadedBytes = 1024L, uploadedBytes = 256L,
                        wifiRxBytes = 1024L, wifiTxBytes = 256L,
                        mobileRxBytes = null, mobileTxBytes = null,
                        transportType = "WIFI", integrityStatus = "VALID",
                        networkKey = "WIFI", wifiSsid = null
                    )
                )
            )
        }

        // Delete ONLY 2026-12-05
        val delStartMs = TimeAndFormatUtils.parseLocalDateStartMs("2026-12-05")
        val delEndMs = TimeAndFormatUtils.parseLocalDateEndMs("2026-12-05")
        recDao.deleteRecoveredDataInRange("2026-12-05", "2026-12-05")
        estDao.deleteEstimatedDataInRange("2026-12-05", "2026-12-05")
        netDao.deleteSamplesInWindow(delStartMs, delEndMs)
        netDao.deleteClosedSessionsInWindowWithoutSamples(delStartMs, delEndMs)

        // Recovered data strictly kept for Dec 1 and Dec 10, deleted for Dec 5
        val remRecDates = recDao.getAllRecoveredHourlyAppsSync().map { it.localDate }.toSet()
        assertEquals(setOf("2026-12-01", "2026-12-10"), remRecDates)
        assertEquals(2, recDao.getAllRecoveredDailySync().size)

        // Estimated data strictly kept for Dec 1 and Dec 10, deleted for Dec 5
        val remEstDates = estDao.getAllEstimatedHourlyAppsSync().map { it.localDate }.toSet()
        assertEquals(setOf("2026-12-01", "2026-12-10"), remEstDates)
        assertEquals(2, estDao.getAllEstimatedDailySync().size)

        // Live network sessions/samples strictly kept for sess_0 and sess_2, deleted for sess_1
        assertEquals(listOf("sess_0", "sess_2"), netDao.getAllSessionsSync().map { it.sessionId }.sorted())
        assertTrue(netDao.getSamplesForSessionSync("sess_1").isEmpty())
        assertEquals(1, netDao.getSamplesForSessionSync("sess_0").size)
        assertEquals(1, netDao.getSamplesForSessionSync("sess_2").size)

        // 10-year retention does NOT prune Dec 1 / Dec 10 sessions when queried today
        val repo = NetworkSessionRepository(db)
        val (deletedSamples, deletedSessions) = repo.pruneRollingSevenDayHistory(
            nowMs = TimeAndFormatUtils.parseLocalDateEndMs("2027-06-01"),
            retentionDays = 3650
        )
        assertEquals(0, deletedSamples)
        assertEquals(0, deletedSessions)

        db.close()
    }
}
