package com.example

import com.example.data.db.DailyAggregateEntity
import com.example.data.prefs.SettingsBackupCodec
import com.example.data.prefs.SupremeSettings
import com.example.domain.MobileDataCycleEngine
import com.example.domain.MonitoringMode
import com.example.domain.MonitoringSessionOverview
import com.example.domain.MonitoringSessionStatus
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MobileDataCycleAndThresholdTest {

    private fun epochFor(year: Int, month1Based: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance().apply {
            set(year, month1Based - 1, day, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun dailyRow(date: String, mobileRx: Long, mobileTx: Long = 0L): DailyAggregateEntity {
        val parts = date.split("-")
        return DailyAggregateEntity(
            localDate = date,
            year = parts[0].toInt(),
            month = parts[1].toInt(),
            dayOfMonth = parts[2].toInt(),
            screenOnMs = 0L,
            screenOffMs = 0L,
            combinedAppForegroundMs = 0L,
            appsUsedCount = 0,
            totalSessions = 0,
            wholeDeviceDischargeMah = null,
            appAttributedMah = null,
            screenOffDischargeMah = null,
            unallocatedMah = null,
            totalEnergyJ = null,
            chargingSessionsCount = 0,
            wifiRxBytes = 0L,
            wifiTxBytes = 0L,
            mobileRxBytes = mobileRx,
            mobileTxBytes = mobileTx,
            usbConnectionsCount = 0
        )
    }

    private fun session(id: String, bytes: Long): MonitoringSessionOverview =
        MonitoringSessionOverview(
            sessionId = id,
            startTimeMs = 1_000L,
            endTimeMs = 61_000L,
            status = MonitoringSessionStatus.FINALIZED,
            mode = MonitoringMode.MOBILE_ONLY,
            totalDownloadedBytes = bytes,
            totalUploadedBytes = 0L,
            totalCombinedBytes = bytes,
            avgDownloadBytesPerSec = 0.0,
            avgUploadBytesPerSec = 0.0,
            confirmedDurationMs = 60_000L,
            wallDurationMs = 60_000L,
            confirmedSampleCount = 1,
            ambiguousSampleCount = 0,
            unavailableSampleCount = 0,
            discontinuityCount = 0,
            hasWifi = false,
            hasMobile = true,
            transportSummaryLabel = "Mobile"
        )

    @Test
    fun billingCycleWindow_afterStartDayInDecember_computesExactDatesAndDays() {
        val now = epochFor(2026, 12, 20)
        val cycle = MobileDataCycleEngine.resolveBillingCycleWindow(startDay = 19, nowMs = now)
        assertEquals("2026-12-19", cycle.startDate)
        assertEquals("2026-12-20", cycle.endDate)
        assertEquals("2027-01-19", cycle.nextCycleStartDate)
        assertEquals(31, cycle.totalCycleDays)
        assertEquals(2, cycle.elapsedDays)
        assertEquals(29, cycle.remainingDays)
    }

    @Test
    fun billingCycleWindow_beforeStartDayInDecember_wrapsToPreviousMonth() {
        val now = epochFor(2026, 12, 10)
        val cycle = MobileDataCycleEngine.resolveBillingCycleWindow(startDay = 19, nowMs = now)
        assertEquals("2026-11-19", cycle.startDate)
        assertEquals("2026-12-10", cycle.endDate)
        assertEquals("2026-12-19", cycle.nextCycleStartDate)
        assertEquals(30, cycle.totalCycleDays)
        assertEquals(22, cycle.elapsedDays)
        assertEquals(8, cycle.remainingDays)
    }

    @Test
    fun billingCycleWindow_startDayOne_matchesCalendarMonth() {
        val now = epochFor(2026, 11, 5)
        val cycle = MobileDataCycleEngine.resolveBillingCycleWindow(startDay = 1, nowMs = now)
        assertEquals("2026-11-01", cycle.startDate)
        assertEquals("2026-11-05", cycle.endDate)
        assertEquals(30, cycle.totalCycleDays)
        assertEquals(5, cycle.elapsedDays)
        assertEquals(25, cycle.remainingDays)
    }

    @Test
    fun computeCycleMobileBytes_strictlyExcludesPreCycleDays_andAvoidsDoubleCountingToday() {
        val now = epochFor(2026, 12, 20)
        val cycle = MobileDataCycleEngine.resolveBillingCycleWindow(startDay = 19, nowMs = now)
        val mb = MobileDataCycleEngine.BYTES_PER_MB
        val rows = listOf(
            dailyRow("2026-12-10", mobileRx = 5_000L * mb), // Must be excluded!
            dailyRow("2026-12-18", mobileRx = 3_000L * mb), // Day before cycle start — excluded!
            dailyRow("2026-12-19", mobileRx = 120L * mb, mobileTx = 30L * mb), // Included (150 MB)
            dailyRow("2026-12-20", mobileRx = 80L * mb, mobileTx = 20L * mb)   // Today DB (100 MB)
        )
        // Live today is 140 MB -> maxOf(100, 140) = 140 MB, total = 150 + 140 = 290 MB
        val total = MobileDataCycleEngine.computeCycleMobileBytes(
            dailyRows = rows,
            cycle = cycle,
            todayDate = "2026-12-20",
            liveTodayMobileBytes = 140L * mb
        )
        assertEquals(290L * mb, total)
    }

    @Test
    fun evaluateRelativeWarning_seedsSilentlyOnFirstEnable() {
        val mb = MobileDataCycleEngine.BYTES_PER_MB
        val eval = MobileDataCycleEngine.evaluateRelativeWarning(
            enabled = true,
            stepMb = 100,
            allowanceGb = 20.0,
            cycleStartDate = "2026-12-19",
            savedCycleStartDate = "",
            lastAlertedBytes = -1L,
            currentCycleMobileBytes = 450L * mb
        )
        assertFalse(eval.shouldTrigger)
        assertTrue(eval.shouldPersistBaseline)
        assertEquals(450L * mb, eval.nextBaselineBytes)
        assertEquals("2026-12-19", eval.nextCycleStartDate)
    }

    @Test
    fun evaluateRelativeWarning_triggersAtEveryStepAndMultiStepJump() {
        val mb = MobileDataCycleEngine.BYTES_PER_MB
        // Below 100 MB delta -> no trigger
        val below = MobileDataCycleEngine.evaluateRelativeWarning(
            enabled = true,
            stepMb = 100,
            allowanceGb = 1.0,
            cycleStartDate = "2026-12-19",
            savedCycleStartDate = "2026-12-19",
            lastAlertedBytes = 200L * mb,
            currentCycleMobileBytes = 299L * mb
        )
        assertFalse(below.shouldTrigger)
        assertFalse(below.shouldPersistBaseline)

        // +250 MB jump -> triggers actual 250 MB consumed, advances baseline to 450 MB
        val jumped = MobileDataCycleEngine.evaluateRelativeWarning(
            enabled = true,
            stepMb = 100,
            allowanceGb = 1.0,
            cycleStartDate = "2026-12-19",
            savedCycleStartDate = "2026-12-19",
            lastAlertedBytes = 200L * mb,
            currentCycleMobileBytes = 450L * mb
        )
        assertTrue(jumped.shouldTrigger)
        assertTrue(jumped.shouldPersistBaseline)
        assertEquals(250L * mb, jumped.triggeredDeltaBytes)
        assertEquals(450L * mb, jumped.nextBaselineBytes)
        assertEquals((1024L - 450L) * mb, jumped.remainingBytes)
    }

    @Test
    fun evaluateRelativeWarning_rollsOverOnNewCycleAndReanchorsOnDrop() {
        val mb = MobileDataCycleEngine.BYTES_PER_MB
        val rolled = MobileDataCycleEngine.evaluateRelativeWarning(
            enabled = true,
            stepMb = 100,
            allowanceGb = 10.0,
            cycleStartDate = "2027-01-19",
            savedCycleStartDate = "2026-12-19",
            lastAlertedBytes = 5_000L * mb,
            currentCycleMobileBytes = 130L * mb
        )
        assertTrue(rolled.shouldTrigger)
        assertEquals(130L * mb, rolled.triggeredDeltaBytes)
        assertEquals(130L * mb, rolled.nextBaselineBytes)
        assertEquals("2027-01-19", rolled.nextCycleStartDate)

        // Drop below baseline (e.g., data deleted) -> re-anchor downward silently
        val dropped = MobileDataCycleEngine.evaluateRelativeWarning(
            enabled = true,
            stepMb = 100,
            allowanceGb = 10.0,
            cycleStartDate = "2027-01-19",
            savedCycleStartDate = "2027-01-19",
            lastAlertedBytes = 800L * mb,
            currentCycleMobileBytes = 200L * mb
        )
        assertFalse(dropped.shouldTrigger)
        assertTrue(dropped.shouldPersistBaseline)
        assertEquals(200L * mb, dropped.nextBaselineBytes)
    }

    @Test
    fun filterSessionsByMinBytes_hidesStrictlyBelowThreshold() {
        val mb = MobileDataCycleEngine.BYTES_PER_MB
        val sessions = listOf(
            session("tiny", 512_000L),
            session("below", (10L * mb) - 1L),
            session("exact", 10L * mb),
            session("large", 120L * mb)
        )
        assertEquals(4, MobileDataCycleEngine.filterSessionsByMinBytes(sessions, 0L).size)
        val filtered = MobileDataCycleEngine.filterSessionsByMinBytes(sessions, 10L * mb)
        assertEquals(listOf("exact", "large"), filtered.map { it.sessionId })
    }

    @Test
    fun settingsBackupCodec_roundTripsNewRelativeWarningAndThresholdSettings() {
        val original = SupremeSettings(
            mobileRelativeWarningEnabled = true,
            mobileRelativeWarningStepMb = 250,
            mobileRelativeWarningSide = MobileDataCycleEngine.SIDE_LEFT,
            historySessionMinThresholdBytes = 50L * MobileDataCycleEngine.BYTES_PER_MB
        )
        val json = SettingsBackupCodec.encodeToJson(original)
        val decoded = SettingsBackupCodec.mergeIntoCurrent(
            current = SupremeSettings(),
            json = json,
            mergedInstallEpochMs = 0L
        ).merged
        assertTrue(decoded.mobileRelativeWarningEnabled)
        assertEquals(250, decoded.mobileRelativeWarningStepMb)
        assertEquals(MobileDataCycleEngine.SIDE_LEFT, decoded.mobileRelativeWarningSide)
        assertEquals(50L * MobileDataCycleEngine.BYTES_PER_MB, decoded.historySessionMinThresholdBytes)
    }
}
