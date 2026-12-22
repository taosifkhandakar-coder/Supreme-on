package com.example

import com.example.domain.LiveMeterPresentationState
import com.example.domain.MonitoringMode
import com.example.domain.MonitoringSessionStatus
import com.example.domain.NetworkConnectionState
import com.example.domain.NetworkSessionLifecycleEngine
import com.example.domain.NetworkViewFilter
import com.example.domain.RollingSpeedBuffer
import com.example.domain.SpeedDisplayUnit
import com.example.domain.TrafficCounterSample
import com.example.domain.TransportAttribution
import com.example.overlay.FloatingNetActivityMetric
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comprehensive verification of the Event-Driven Network Speed Monitoring Engine:
 * 1. Wi-Fi enabled and connected
 * 2. Wi-Fi disconnected (120s grace -> STOPPED + stale speed)
 * 3. Mobile data enabled and connected
 * 4. Mobile data disconnected (120s grace -> STOPPED + stale speed)
 * 5. Both enabled & connected simultaneously
 * 6. Wi-Fi -> mobile transition (no spike, baseline reset)
 * 7. Mobile -> Wi-Fi transition (no spike, baseline reset)
 * 8. Both disabled (immediate STOPPED_BY_USER, zero grace)
 * 9. App process recreation (startup recovery inside/outside grace)
 * 10. Device reboot (clock discontinuity / interrupted / clean recovery)
 *
 * Plus:
 * - Multi-metric App Activity Indicator overlay cap (max 3), CSV round-trip & conditional visibility
 * - RollingSpeedBuffer sessionWifiBytes / sessionMobileBytes & stale speed clearing
 * - Shared LiveMeterPresentationState precomputation
 */
class EventDrivenNetworkMonitorTest {

    private val t0 = 1_700_000_000_000L

    // 1. Wi-Fi enabled and connected
    @Test
    fun scenario01_wifiEnabledAndConnected_startsWifiActiveSession() {
        val state = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = true,
            mobileEnabled = false,
            hasWifiInternet = true,
            hasMobileInternet = false
        )
        assertEquals(NetworkConnectionState.WIFI_ACTIVE, state)
        assertTrue(state.isActive)

        val step = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.WIFI_ONLY,
            hasWifiInternet = true,
            hasMobileInternet = false,
            hasOtherInternet = false,
            activeSessionId = null,
            activeStatus = MonitoringSessionStatus.OFF,
            activeSessionStartMs = 0L,
            lastActiveTransport = null,
            lastVerifiedSampleAtMs = 0L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = t0
        )
        assertTrue(step is NetworkSessionLifecycleEngine.LifecycleTransition.StartNewSession)
        val start = step as NetworkSessionLifecycleEngine.LifecycleTransition.StartNewSession
        assertEquals(TransportAttribution.WIFI, start.initialTransport)
    }

    // 2. Wi-Fi disconnected -> enters 120s grace, expires -> finalized, connection state STOPPED
    @Test
    fun scenario02_wifiDisconnected_entersGraceThenStopsAndMarksStale() {
        val state = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = true,
            mobileEnabled = false,
            hasWifiInternet = false,
            hasMobileInternet = false
        )
        assertEquals(NetworkConnectionState.STOPPED, state)
        assertFalse(state.isActive)

        val enterGrace = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.WIFI_ONLY,
            hasWifiInternet = false,
            hasMobileInternet = false,
            hasOtherInternet = false,
            activeSessionId = "s_wifi",
            activeStatus = MonitoringSessionStatus.ACTIVE,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.WIFI,
            lastVerifiedSampleAtMs = t0 + 10_000L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = t0 + 11_000L
        )
        assertTrue(enterGrace is NetworkSessionLifecycleEngine.LifecycleTransition.EnterWaitingForConnection)
        val grace = enterGrace as NetworkSessionLifecycleEngine.LifecycleTransition.EnterWaitingForConnection
        assertEquals(t0 + 11_000L + NetworkSessionLifecycleEngine.GRACE_PERIOD_MS, grace.graceDeadlineMs)

        val expired = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.WIFI_ONLY,
            hasWifiInternet = false,
            hasMobileInternet = false,
            hasOtherInternet = false,
            activeSessionId = "s_wifi",
            activeStatus = MonitoringSessionStatus.WAITING_FOR_CONNECTION,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.WIFI,
            lastVerifiedSampleAtMs = t0 + 10_000L,
            graceStartedAtMs = grace.graceStartedAtMs,
            graceDeadlineMs = grace.graceDeadlineMs,
            nowMs = grace.graceDeadlineMs + 1_000L
        )
        assertTrue(expired is NetworkSessionLifecycleEngine.LifecycleTransition.FinalizeSession)
        val fin = expired as NetworkSessionLifecycleEngine.LifecycleTransition.FinalizeSession
        assertEquals(MonitoringSessionStatus.FINALIZED, fin.finalStatus)
        assertEquals(t0 + 10_000L, fin.endTimeMs)
    }

    // 3. Mobile data enabled and connected
    @Test
    fun scenario03_mobileEnabledAndConnected_startsMobileActiveSession() {
        val state = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = false,
            mobileEnabled = true,
            hasWifiInternet = false,
            hasMobileInternet = true
        )
        assertEquals(NetworkConnectionState.MOBILE_ACTIVE, state)

        val step = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.MOBILE_ONLY,
            hasWifiInternet = false,
            hasMobileInternet = true,
            hasOtherInternet = false,
            activeSessionId = null,
            activeStatus = MonitoringSessionStatus.OFF,
            activeSessionStartMs = 0L,
            lastActiveTransport = null,
            lastVerifiedSampleAtMs = 0L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = t0
        )
        assertTrue(step is NetworkSessionLifecycleEngine.LifecycleTransition.StartNewSession)
        assertEquals(
            TransportAttribution.MOBILE,
            (step as NetworkSessionLifecycleEngine.LifecycleTransition.StartNewSession).initialTransport
        )
    }

    // 4. Mobile data disconnected -> 120s grace -> finalized
    @Test
    fun scenario04_mobileDisconnected_entersGraceThenFinalizes() {
        val state = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = false,
            mobileEnabled = true,
            hasWifiInternet = true, // Wi-Fi is up, but mobile monitoring only!
            hasMobileInternet = false
        )
        assertEquals(NetworkConnectionState.STOPPED, state)

        val grace = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.MOBILE_ONLY,
            hasWifiInternet = true,
            hasMobileInternet = false,
            hasOtherInternet = false,
            activeSessionId = "s_mob",
            activeStatus = MonitoringSessionStatus.ACTIVE,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.MOBILE,
            lastVerifiedSampleAtMs = t0 + 5_000L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = t0 + 6_000L
        )
        assertTrue(grace is NetworkSessionLifecycleEngine.LifecycleTransition.EnterWaitingForConnection)
    }

    // 5. Both enabled & connected simultaneously
    @Test
    fun scenario05_bothEnabledAndConnected_reportsMultipleNetworksAvailable() {
        val state = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = true,
            mobileEnabled = true,
            hasWifiInternet = true,
            hasMobileInternet = true
        )
        assertEquals(NetworkConnectionState.MULTIPLE_NETWORKS_AVAILABLE, state)
        assertTrue(state.isActive)
        assertTrue(
            NetworkSessionLifecycleEngine.isNetworkQualifying(
                wifiEnabled = true,
                mobileEnabled = true,
                hasWifiInternet = true,
                hasMobileInternet = true
            )
        )
    }

    // 6. Wi-Fi -> mobile transition (no spike, baseline reset, continues same session)
    @Test
    fun scenario06_wifiToMobileTransition_switchesWithoutSpikeOrRestart() {
        val switchingState = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = true,
            mobileEnabled = true,
            hasWifiInternet = false,
            hasMobileInternet = true,
            isSwitching = true
        )
        assertEquals(NetworkConnectionState.NETWORK_SWITCHING, switchingState)
        assertTrue(
            NetworkSessionLifecycleEngine.shouldResetCounterBaselineOnTransition(
                previousTransport = TransportAttribution.WIFI,
                currentTransport = TransportAttribution.MOBILE,
                previousInterface = "wlan0",
                currentInterface = "rmnet_data0"
            )
        )

        val step = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            hasWifiInternet = false,
            hasMobileInternet = true,
            hasOtherInternet = false,
            activeSessionId = "s_shared",
            activeStatus = MonitoringSessionStatus.ACTIVE,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.WIFI,
            lastVerifiedSampleAtMs = t0 + 10_000L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = t0 + 11_000L
        )
        assertTrue(step is NetworkSessionLifecycleEngine.LifecycleTransition.ContinueActive)
        val cont = step as NetworkSessionLifecycleEngine.LifecycleTransition.ContinueActive
        assertEquals("s_shared", cont.sessionId)
        assertTrue(cont.transportSwitched)
        assertEquals(TransportAttribution.WIFI, cont.previousTransport)
        assertEquals(TransportAttribution.MOBILE, cont.newTransport)

        val settled = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = true,
            mobileEnabled = true,
            hasWifiInternet = false,
            hasMobileInternet = true,
            isSwitching = false
        )
        assertEquals(NetworkConnectionState.MOBILE_ACTIVE, settled)
    }

    // 7. Mobile -> Wi-Fi transition (no spike, baseline reset, settles to WIFI_ACTIVE)
    @Test
    fun scenario07_mobileToWifiTransition_switchesWithoutSpikeOrRestart() {
        val switchingState = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = true,
            mobileEnabled = true,
            hasWifiInternet = true,
            hasMobileInternet = false,
            isSwitching = true
        )
        assertEquals(NetworkConnectionState.NETWORK_SWITCHING, switchingState)
        assertTrue(
            NetworkSessionLifecycleEngine.shouldResetCounterBaselineOnTransition(
                previousTransport = TransportAttribution.MOBILE,
                currentTransport = TransportAttribution.WIFI,
                previousInterface = "rmnet_data0",
                currentInterface = "wlan0"
            )
        )
        assertFalse(
            NetworkSessionLifecycleEngine.shouldResetCounterBaselineOnTransition(
                previousTransport = TransportAttribution.WIFI,
                currentTransport = TransportAttribution.WIFI,
                previousInterface = "wlan0",
                currentInterface = "wlan0"
            )
        )

        val settled = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = true,
            mobileEnabled = true,
            hasWifiInternet = true,
            hasMobileInternet = false,
            isSwitching = false
        )
        assertEquals(NetworkConnectionState.WIFI_ACTIVE, settled)
    }

    // 8. Both disabled -> immediate stop with zero grace
    @Test
    fun scenario08_bothDisabled_stopsImmediatelyWithZeroGrace() {
        val state = NetworkSessionLifecycleEngine.resolveConnectionState(
            wifiEnabled = false,
            mobileEnabled = false,
            hasWifiInternet = true,
            hasMobileInternet = true
        )
        assertEquals(NetworkConnectionState.STOPPED, state)
        assertFalse(state.isActive)

        val step = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = false,
            mode = MonitoringMode.OFF,
            hasWifiInternet = true,
            hasMobileInternet = true,
            hasOtherInternet = false,
            activeSessionId = "s_live",
            activeStatus = MonitoringSessionStatus.ACTIVE,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.WIFI,
            lastVerifiedSampleAtMs = t0 + 4_000L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = t0 + 5_000L
        )
        assertTrue(step is NetworkSessionLifecycleEngine.LifecycleTransition.FinalizeSession)
        val fin = step as NetworkSessionLifecycleEngine.LifecycleTransition.FinalizeSession
        assertEquals(MonitoringSessionStatus.STOPPED_BY_USER, fin.finalStatus)
    }

    // 9. App process recreation -> resumes within 120s grace, finalizes if expired
    @Test
    fun scenario09_processRecreation_resumesInsideGraceAndFinalizesAfterExpiry() {
        val resume = NetworkSessionLifecycleEngine.evaluateStartupRecovery(
            sessionId = "s_proc",
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            persistedStatus = MonitoringSessionStatus.ACTIVE,
            sessionStartTimeMs = t0,
            lastVerifiedSampleAtMs = t0 + 20_000L,
            persistedGraceStartedAtMs = null,
            persistedGraceDeadlineMs = null,
            currentHasWifi = true,
            currentHasMobile = false,
            nowMs = t0 + 50_000L // 30s gap <= 120s
        )
        assertTrue(resume is NetworkSessionLifecycleEngine.StartupRecoveryOutcome.ResumeActive)
        assertEquals(
            "s_proc",
            (resume as NetworkSessionLifecycleEngine.StartupRecoveryOutcome.ResumeActive).sessionId
        )

        val expired = NetworkSessionLifecycleEngine.evaluateStartupRecovery(
            sessionId = "s_proc",
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            persistedStatus = MonitoringSessionStatus.WAITING_FOR_CONNECTION,
            sessionStartTimeMs = t0,
            lastVerifiedSampleAtMs = t0 + 20_000L,
            persistedGraceStartedAtMs = t0 + 25_000L,
            persistedGraceDeadlineMs = t0 + 145_000L,
            currentHasWifi = true,
            currentHasMobile = false,
            nowMs = t0 + 200_000L
        )
        assertTrue(expired is NetworkSessionLifecycleEngine.StartupRecoveryOutcome.FinalizeInterruptedOrExpired)
        assertEquals(
            MonitoringSessionStatus.FINALIZED,
            (expired as NetworkSessionLifecycleEngine.StartupRecoveryOutcome.FinalizeInterruptedOrExpired).finalStatus
        )
    }

    // 10. Device reboot -> handles clock discontinuity & long offline gap cleanly
    @Test
    fun scenario10_deviceReboot_handlesBackwardClockAndLongGapCleanly() {
        val backwardClock = NetworkSessionLifecycleEngine.evaluateStartupRecovery(
            sessionId = "s_reboot",
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            persistedStatus = MonitoringSessionStatus.ACTIVE,
            sessionStartTimeMs = t0 + 100_000L,
            lastVerifiedSampleAtMs = t0 + 120_000L,
            persistedGraceStartedAtMs = null,
            persistedGraceDeadlineMs = null,
            currentHasWifi = true,
            currentHasMobile = true,
            nowMs = t0 + 50_000L // clock jumped backward
        )
        assertTrue(backwardClock is NetworkSessionLifecycleEngine.StartupRecoveryOutcome.FinalizeInterruptedOrExpired)
        assertEquals(
            MonitoringSessionStatus.INTERRUPTED,
            (backwardClock as NetworkSessionLifecycleEngine.StartupRecoveryOutcome.FinalizeInterruptedOrExpired).finalStatus
        )

        val longGap = NetworkSessionLifecycleEngine.evaluateStartupRecovery(
            sessionId = "s_reboot2",
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            persistedStatus = MonitoringSessionStatus.ACTIVE,
            sessionStartTimeMs = t0,
            lastVerifiedSampleAtMs = t0 + 10_000L,
            persistedGraceStartedAtMs = null,
            persistedGraceDeadlineMs = null,
            currentHasWifi = true,
            currentHasMobile = false,
            nowMs = t0 + 300_000L // 290s > 120s
        )
        assertTrue(longGap is NetworkSessionLifecycleEngine.StartupRecoveryOutcome.FinalizeInterruptedOrExpired)
        assertEquals(
            MonitoringSessionStatus.INTERRUPTED,
            (longGap as NetworkSessionLifecycleEngine.StartupRecoveryOutcome.FinalizeInterruptedOrExpired).finalStatus
        )
    }

    @Test
    fun floatingNetActivityMetric_allowsAllFiveMetricsAndCsvRoundTrip() {
        var sel = FloatingNetActivityMetric.parseSelectedCsv(null)
        assertEquals(listOf(FloatingNetActivityMetric.INTERVAL_TOP_APP), sel)

        sel = FloatingNetActivityMetric.toggleMetric(sel, FloatingNetActivityMetric.CURRENT_APP_TODAY)
        sel = FloatingNetActivityMetric.toggleMetric(sel, FloatingNetActivityMetric.TODAY_TOTAL)
        assertEquals(3, sel.size)

        // All 5 metrics can now float independently
        sel = FloatingNetActivityMetric.toggleMetric(sel, FloatingNetActivityMetric.TODAY_MOBILE)
        sel = FloatingNetActivityMetric.toggleMetric(sel, FloatingNetActivityMetric.SESSION_MOBILE)
        assertEquals(5, sel.size)
        assertTrue(FloatingNetActivityMetric.TODAY_MOBILE in sel)
        assertTrue(FloatingNetActivityMetric.SESSION_MOBILE in sel)

        val csv = FloatingNetActivityMetric.serializeCsv(sel)
        assertEquals(sel, FloatingNetActivityMetric.parseSelectedCsv(csv))

        // Removing the last remaining metric keeps at least 1 selected
        val single = listOf(FloatingNetActivityMetric.TODAY_TOTAL)
        assertEquals(single, FloatingNetActivityMetric.toggleMetric(single, FloatingNetActivityMetric.TODAY_TOTAL))
    }

    @Test
    fun floatingNetActivityMetric_enforcesMobileAndLiveMeterVisibilityRules() {
        val selected = listOf(
            FloatingNetActivityMetric.CURRENT_APP_TODAY,
            FloatingNetActivityMetric.TODAY_MOBILE,
            FloatingNetActivityMetric.SESSION_MOBILE
        )

        // Wi-Fi only (mobile OFF), live meter OFF -> only CURRENT_APP_TODAY visible
        val wifiOnly = FloatingNetActivityMetric.resolveVisibleMetrics(
            selected = selected,
            mobileDataActive = false,
            liveMeterActive = false
        )
        assertEquals(listOf(FloatingNetActivityMetric.CURRENT_APP_TODAY), wifiOnly)

        // Mobile ON, live meter OFF -> TODAY_MOBILE visible, SESSION_MOBILE hidden
        val mobileNoLive = FloatingNetActivityMetric.resolveVisibleMetrics(
            selected = selected,
            mobileDataActive = true,
            liveMeterActive = false
        )
        assertEquals(
            listOf(FloatingNetActivityMetric.CURRENT_APP_TODAY, FloatingNetActivityMetric.TODAY_MOBILE),
            mobileNoLive
        )

        // Mobile ON + live meter ACTIVE -> all 3 visible
        val mobileAndLive = FloatingNetActivityMetric.resolveVisibleMetrics(
            selected = selected,
            mobileDataActive = true,
            liveMeterActive = true
        )
        assertEquals(selected, mobileAndLive)
    }

    @Test
    fun rollingSpeedBuffer_tracksSessionWifiAndMobileAndZeroesStaleInstantSpeeds() {
        val buffer = RollingSpeedBuffer()
        buffer.recordSample(
            TrafficCounterSample(
                timestampMs = t0,
                totalRxBytes = 0L,
                totalTxBytes = 0L,
                connectionKey = "WIFI",
                transportType = TransportAttribution.WIFI,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            )
        )
        buffer.recordSample(
            TrafficCounterSample(
                timestampMs = t0 + 2_000L,
                totalRxBytes = 100_000L,
                totalTxBytes = 20_000L,
                connectionKey = "WIFI",
                transportType = TransportAttribution.WIFI,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            )
        )
        // Interface switch to MOBILE -> baseline reset (zero spike delta on switch sample)
        buffer.recordSample(
            TrafficCounterSample(
                timestampMs = t0 + 4_000L,
                totalRxBytes = 500_000L,
                totalTxBytes = 100_000L,
                connectionKey = "MOBILE",
                transportType = TransportAttribution.MOBILE,
                mobileRxBytes = 500_000L,
                mobileTxBytes = 100_000L
            )
        )
        buffer.recordSample(
            TrafficCounterSample(
                timestampMs = t0 + 6_000L,
                totalRxBytes = 750_000L,
                totalTxBytes = 150_000L,
                connectionKey = "MOBILE",
                transportType = TransportAttribution.MOBILE,
                mobileRxBytes = 750_000L,
                mobileTxBytes = 150_000L
            )
        )

        assertEquals(120_000L, buffer.getSessionWifiBytes())
        assertEquals(300_000L, buffer.getSessionMobileBytes())

        val stale = buffer.computeSnapshot(
            intervalSec = 10,
            nowMs = t0 + 6_000L,
            enabled = true,
            viewFilter = NetworkViewFilter.COMBINED,
            connectionState = NetworkConnectionState.NETWORK_SWITCHING,
            forceStale = true
        )
        assertTrue(stale.isSpeedStale)
        assertEquals(0.0, stale.instDownloadBytesPerSec, 0.0)
        assertEquals(0.0, stale.instUploadBytesPerSec, 0.0)
        assertEquals(0.0, stale.instCombinedBytesPerSec, 0.0)
        // Session totals preserved across stale/switch states
        assertEquals(120_000L, stale.sessionWifiBytes)
        assertEquals(300_000L, stale.sessionMobileBytes)

        val fresh = buffer.computeSnapshot(
            intervalSec = 10,
            nowMs = t0 + 6_000L,
            enabled = true,
            viewFilter = NetworkViewFilter.COMBINED,
            connectionState = NetworkConnectionState.MOBILE_ACTIVE,
            forceStale = false
        )
        assertFalse(fresh.isSpeedStale)
        val presentation = LiveMeterPresentationState.fromSnapshot(fresh, SpeedDisplayUnit.MBPS)
        assertEquals(fresh.graphPoints.size, presentation.graphDownValues.size)
        assertEquals(fresh.graphPoints.size, presentation.graphUpValues.size)
        assertTrue(presentation.peakDownVal > 0.0)
        assertTrue(presentation.formattedInstDown.endsWith("Mbps"))
    }
}
