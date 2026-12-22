package com.example

import com.example.domain.AdaptiveNetworkGroupingEngine
import com.example.domain.AdvancedNetworkEngine
import com.example.domain.GroupedIntervalEntry
import com.example.domain.IntervalDisplayMode
import com.example.domain.MonitoringMode
import com.example.domain.MonitoringSessionStatus
import com.example.domain.NetworkSamplePoint
import com.example.domain.NetworkSessionLifecycleEngine
import com.example.domain.NetworkSortOrder
import com.example.domain.NetworkViewFilter
import com.example.domain.SampleIntegrityStatus
import com.example.domain.TransportAttribution
import com.example.overlay.LiveNetworkInfoField
import com.example.overlay.NetInfoCornerMode
import com.example.overlay.NetInfoSizePreset
import com.example.overlay.OverlayPositionCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkMonitoringDomainTest {

    private val t0 = 1_765_800_000_000L

    private fun sample(
        index: Int,
        startOffsetMs: Long,
        durationMs: Long = 10_000L,
        dlBytes: Long,
        ulBytes: Long,
        transport: TransportAttribution,
        integrity: SampleIntegrityStatus = SampleIntegrityStatus.VALID,
        wifiRx: Long? = if (transport == TransportAttribution.WIFI) dlBytes else null,
        wifiTx: Long? = if (transport == TransportAttribution.WIFI) ulBytes else null,
        mobileRx: Long? = if (transport == TransportAttribution.MOBILE) dlBytes else null,
        mobileTx: Long? = if (transport == TransportAttribution.MOBILE) ulBytes else null,
        isPostRecovery: Boolean = false
    ): NetworkSamplePoint {
        val start = t0 + startOffsetMs
        val end = start + durationMs
        return NetworkSamplePoint(
            id = index.toLong(),
            sessionId = "sess_1",
            timestampMs = end,
            intervalStartMs = start,
            intervalEndMs = end,
            actualDurationMs = durationMs,
            configuredIntervalSec = 10,
            downloadedBytes = dlBytes,
            uploadedBytes = ulBytes,
            wifiRxBytes = wifiRx,
            wifiTxBytes = wifiTx,
            mobileRxBytes = mobileRx,
            mobileTxBytes = mobileTx,
            transportType = transport,
            integrityStatus = integrity,
            networkKey = transport.key,
            isPostRecovery = isPostRecovery
        )
    }

    @Test
    fun canonicalThresholdFormula_matchesDecimalSI_60sAt1MbpsEquals7500000Bytes() {
        val thresh = AdaptiveNetworkGroupingEngine.computeThresholdBytes(
            actualDurationMs = 60_000L,
            thresholdBps = 1_000_000L
        )
        assertEquals(7_500_000.0, thresh, 0.001)

        val thresh10s = AdaptiveNetworkGroupingEngine.computeThresholdBytes(
            actualDurationMs = 10_000L,
            thresholdBps = 1_000_000L
        )
        assertEquals(1_250_000.0, thresh10s, 0.001)
    }

    @Test
    fun adaptiveGrouping_requiresAtLeastTwoConsecutive_skipsUnconfirmedWithoutBreakingGroup_andComputesWeightedAverage() {
        // Default threshold = 1 Mbps -> for 10s = 1,250,000 B; for 20s = 2,500,000 B
        val samples = listOf(
            // 1: Isolated single low-traffic Wi-Fi interval -> stays Single!
            sample(1, 0L, 10_000L, 100_000L, 50_000L, TransportAttribution.WIFI),
            // 2: Normal Wi-Fi interval (>= 1,250,000 B combined)
            sample(2, 10_000L, 10_000L, 1_500_000L, 100_000L, TransportAttribution.WIFI),
            // 3 & 4: Two consecutive low-traffic Wi-Fi intervals with different durations -> grouped!
            // Sum DL = 100k + 300k = 400k; Sum UL = 20k + 80k = 100k; Total dur = 10s + 20s = 30s
            // Weighted avg DL = 400_000 / 30 = 13333.33 B/s (NOT avg-of-avgs (10k + 15k)/2 = 12500!)
            sample(3, 20_000L, 10_000L, 100_000L, 20_000L, TransportAttribution.WIFI),
            sample(4, 30_000L, 20_000L, 300_000L, 80_000L, TransportAttribution.WIFI),
            // 5 & 6: Transport switched to MOBILE, two low-traffic intervals separated by skipped UNAVAILABLE/INTERFACE_CHANGE -> stay in ONE Mobile group!
            sample(5, 50_000L, 10_000L, 50_000L, 10_000L, TransportAttribution.MOBILE),
            sample(6, 60_000L, 10_000L, 0L, 0L, TransportAttribution.UNAVAILABLE, SampleIntegrityStatus.UNAVAILABLE),
            sample(7, 70_000L, 10_000L, 5_000L, 5_000L, TransportAttribution.AMBIGUOUS, SampleIntegrityStatus.AMBIGUOUS),
            sample(8, 80_000L, 10_000L, 0L, 0L, TransportAttribution.MOBILE, SampleIntegrityStatus.INTERFACE_CHANGE),
            sample(9, 90_000L, 10_000L, 60_000L, 15_000L, TransportAttribution.MOBILE, isPostRecovery = true)
        )

        val projected = AdaptiveNetworkGroupingEngine.projectSamples(
            samples = samples,
            viewFilter = NetworkViewFilter.COMBINED,
            thresholdBps = 1_000_000L
        )
        // Unconfirmed intervals (#6 UNAVAILABLE, #7 AMBIGUOUS, #8 INTERFACE_CHANGE) are cleanly skipped!
        assertEquals(6, projected.size)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), projected.map { it.intervalNumber })

        val smart = AdaptiveNetworkGroupingEngine.groupIntervals(projected, IntervalDisplayMode.SMART_GROUPING)

        // Expected entries:
        // [0] Single(#1), [1] Single(#2), [2] Group(Wi-Fi #3,#4), [3] Group(Mobile #5,#6 across skipped offline/unconfirmed period)
        assertEquals(4, smart.entries.size)
        assertEquals(2, smart.lowTrafficGroupCount)
        assertEquals(4, smart.groupedIntervalCount)
        assertEquals(6, smart.totalProjectedCount)

        assertTrue(smart.entries[0] is GroupedIntervalEntry.Single)
        assertTrue(smart.entries[1] is GroupedIntervalEntry.Single)

        val wifiGroup = smart.entries[2] as GroupedIntervalEntry.LowTrafficGroup
        assertEquals(TransportAttribution.WIFI, wifiGroup.transportType)
        assertEquals(2, wifiGroup.intervalCount)
        assertEquals(400_000L, wifiGroup.downloadedBytes)
        assertEquals(100_000L, wifiGroup.uploadedBytes)
        assertEquals(500_000L, wifiGroup.combinedBytes)
        assertEquals(30_000L, wifiGroup.totalElapsedMs)
        assertEquals(400_000.0 / 30.0, wifiGroup.avgDownloadBytesPerSec, 0.01)
        assertEquals(100_000.0 / 30.0, wifiGroup.avgUploadBytesPerSec, 0.01)
        assertEquals(listOf(3, 4), wifiGroup.items.map { it.sample.intervalNumber })

        val mobGroup = smart.entries[3] as GroupedIntervalEntry.LowTrafficGroup
        assertEquals(TransportAttribution.MOBILE, mobGroup.transportType)
        assertEquals(2, mobGroup.intervalCount)
        // Elapsed duration of mobile group strictly sums confirmed active intervals (20s), NOT the 30s skipped gap
        assertEquals(20_000L, mobGroup.totalElapsedMs)
        assertEquals(110_000L, mobGroup.downloadedBytes)
        assertEquals(25_000L, mobGroup.uploadedBytes)

        // SHOW_ALL preserves every single valid interval ungrouped
        val showAll = AdaptiveNetworkGroupingEngine.groupIntervals(projected, IntervalDisplayMode.SHOW_ALL)
        assertEquals(6, showAll.entries.size)
        assertEquals(0, showAll.lowTrafficGroupCount)

        // ACTIVE_ONLY hides low-traffic intervals, keeps normal #2
        val activeOnly = AdaptiveNetworkGroupingEngine.groupIntervals(projected, IntervalDisplayMode.ACTIVE_ONLY)
        assertEquals(1, activeOnly.entries.size)
        assertEquals(5, activeOnly.suppressedLowTrafficCount)
    }

    @Test
    fun networkSortOrder_togglesCleanlyBetweenDescendingAndAscending() {
        assertEquals(NetworkSortOrder.ASCENDING, NetworkSortOrder.DESCENDING.toggled())
        assertEquals(NetworkSortOrder.DESCENDING, NetworkSortOrder.ASCENDING.toggled())
        assertEquals(NetworkSortOrder.DESCENDING, NetworkSortOrder.fromKey(null))
        assertEquals(NetworkSortOrder.ASCENDING, NetworkSortOrder.fromKey("ASCENDING"))
    }

    @Test
    fun readOnlyViews_filterWifiAndMobileCleanlyWithoutMutatingSingleSession_andIsolateAmbiguous() {
        val samples = listOf(
            sample(1, 0L, 10_000L, 2_000_000L, 500_000L, TransportAttribution.WIFI),
            sample(2, 10_000L, 10_000L, 1_500_000L, 300_000L, TransportAttribution.MOBILE),
            sample(3, 20_000L, 10_000L, 900_000L, 100_000L, TransportAttribution.AMBIGUOUS, SampleIntegrityStatus.AMBIGUOUS),
            sample(
                4,
                30_000L,
                10_000L,
                1_100_000L,
                200_000L,
                TransportAttribution.BOTH,
                wifiRx = 600_000L,
                wifiTx = 100_000L,
                mobileRx = 500_000L,
                mobileTx = 100_000L
            )
        )

        val combined = AdaptiveNetworkGroupingEngine.analyzeSession(
            sessionId = "sess_unified",
            startTimeMs = t0,
            endTimeMs = t0 + 40_000L,
            status = MonitoringSessionStatus.FINALIZED,
            mode = MonitoringMode.KEEP_ON,
            samples = samples,
            viewFilter = NetworkViewFilter.COMBINED
        )
        assertEquals(4_600_000L, combined.totalDownloadedBytes)
        assertEquals(1_000_000L, combined.totalUploadedBytes)
        assertEquals(1, combined.ambiguousSampleCount)
        assertTrue(combined.hasWifiData)
        assertTrue(combined.hasMobileData)

        val wifiOnly = AdaptiveNetworkGroupingEngine.analyzeSession(
            sessionId = "sess_unified",
            startTimeMs = t0,
            endTimeMs = t0 + 40_000L,
            status = MonitoringSessionStatus.FINALIZED,
            mode = MonitoringMode.KEEP_ON,
            samples = samples,
            viewFilter = NetworkViewFilter.WIFI
        )
        assertEquals(2_600_000L, wifiOnly.totalDownloadedBytes)
        assertEquals(600_000L, wifiOnly.totalUploadedBytes)

        val mobileOnly = AdaptiveNetworkGroupingEngine.analyzeSession(
            sessionId = "sess_unified",
            startTimeMs = t0,
            endTimeMs = t0 + 40_000L,
            status = MonitoringSessionStatus.FINALIZED,
            mode = MonitoringMode.KEEP_ON,
            samples = samples,
            viewFilter = NetworkViewFilter.MOBILE
        )
        assertEquals(2_000_000L, mobileOnly.totalDownloadedBytes)
        assertEquals(400_000L, mobileOnly.totalUploadedBytes)

        // Graph points must insert breakBefore across gaps/transport switches without fake zero points
        val graph = combined.graphPoints
        assertEquals(3, graph.size) // confirmable samples #1, #2, #4
        assertFalse(graph[0].breakBefore)
        assertTrue(graph[1].breakBefore) // WIFI -> MOBILE
        assertTrue(graph[2].breakBefore) // gap from #3 (ambiguous) + MOBILE -> BOTH
    }

    @Test
    fun lifecycleEngine_handlesModeAB_directSwitch_120sGrace_andZeroGraceMasterOff() {
        // Mode B (Mobile Only): Wi-Fi alone does NOT start a session
        val modeBWifiIdle = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.MOBILE_ONLY,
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
        assertTrue(modeBWifiIdle is NetworkSessionLifecycleEngine.LifecycleTransition.StayIdle)

        // Mode A (Keep ON): Wi-Fi starts session
        val started = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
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
        ) as NetworkSessionLifecycleEngine.LifecycleTransition.StartNewSession
        assertEquals(TransportAttribution.WIFI, started.initialTransport)

        // Direct Wi-Fi -> Mobile switch in Mode A continues SAME session ID with zero grace
        val switched = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            hasWifiInternet = false,
            hasMobileInternet = true,
            hasOtherInternet = false,
            activeSessionId = started.sessionId,
            activeStatus = MonitoringSessionStatus.ACTIVE,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.WIFI,
            lastVerifiedSampleAtMs = t0 + 10_000L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = t0 + 12_000L
        ) as NetworkSessionLifecycleEngine.LifecycleTransition.ContinueActive
        assertEquals(started.sessionId, switched.sessionId)
        assertTrue(switched.transportSwitched)
        assertFalse(switched.resumedFromGrace)

        // Lose connectivity -> enters WAITING_FOR_CONNECTION with exact 120s deadline
        val lost = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            hasWifiInternet = false,
            hasMobileInternet = false,
            hasOtherInternet = false,
            activeSessionId = started.sessionId,
            activeStatus = MonitoringSessionStatus.ACTIVE,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.MOBILE,
            lastVerifiedSampleAtMs = t0 + 20_000L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = t0 + 21_000L
        ) as NetworkSessionLifecycleEngine.LifecycleTransition.EnterWaitingForConnection
        assertEquals(t0 + 21_000L + 120_000L, lost.graceDeadlineMs)

        // Reconnect at 119s inside grace -> resumes SAME session ID
        val resumed = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            hasWifiInternet = true,
            hasMobileInternet = false,
            hasOtherInternet = false,
            activeSessionId = started.sessionId,
            activeStatus = MonitoringSessionStatus.WAITING_FOR_CONNECTION,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.MOBILE,
            lastVerifiedSampleAtMs = t0 + 20_000L,
            graceStartedAtMs = lost.graceStartedAtMs,
            graceDeadlineMs = lost.graceDeadlineMs,
            nowMs = lost.graceStartedAtMs + 119_000L
        ) as NetworkSessionLifecycleEngine.LifecycleTransition.ContinueActive
        assertEquals(started.sessionId, resumed.sessionId)
        assertTrue(resumed.resumedFromGrace)

        // Expiry at 120s -> finalizes strictly at lastVerifiedSampleAtMs
        val expired = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            hasWifiInternet = false,
            hasMobileInternet = false,
            hasOtherInternet = false,
            activeSessionId = started.sessionId,
            activeStatus = MonitoringSessionStatus.WAITING_FOR_CONNECTION,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.WIFI,
            lastVerifiedSampleAtMs = t0 + 20_000L,
            graceStartedAtMs = lost.graceStartedAtMs,
            graceDeadlineMs = lost.graceDeadlineMs,
            nowMs = lost.graceDeadlineMs + 1_000L
        ) as NetworkSessionLifecycleEngine.LifecycleTransition.FinalizeSession
        assertEquals(t0 + 20_000L, expired.endTimeMs)
        assertEquals(MonitoringSessionStatus.FINALIZED, expired.finalStatus)

        // Master OFF -> immediately stops with STOPPED_BY_USER and ZERO grace
        val stopped = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = false,
            mode = MonitoringMode.KEEP_ON,
            hasWifiInternet = true,
            hasMobileInternet = false,
            hasOtherInternet = false,
            activeSessionId = started.sessionId,
            activeStatus = MonitoringSessionStatus.ACTIVE,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.WIFI,
            lastVerifiedSampleAtMs = t0 + 30_000L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = t0 + 31_000L
        ) as NetworkSessionLifecycleEngine.LifecycleTransition.FinalizeSession
        assertEquals(MonitoringSessionStatus.STOPPED_BY_USER, stopped.finalStatus)
    }

    @Test
    fun startupRecovery_handlesGraceExpiry_timelyResume_andClockRegression() {
        val expired = NetworkSessionLifecycleEngine.evaluateStartupRecovery(
            sessionId = "s1",
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            persistedStatus = MonitoringSessionStatus.ACTIVE,
            sessionStartTimeMs = t0,
            lastVerifiedSampleAtMs = t0 + 60_000L,
            persistedGraceStartedAtMs = null,
            persistedGraceDeadlineMs = null,
            currentHasWifi = true,
            currentHasMobile = false,
            nowMs = t0 + 60_000L + 121_000L
        )
        assertTrue(expired is NetworkSessionLifecycleEngine.StartupRecoveryOutcome.FinalizeInterruptedOrExpired)

        val resumed = NetworkSessionLifecycleEngine.evaluateStartupRecovery(
            sessionId = "s1",
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            persistedStatus = MonitoringSessionStatus.WAITING_FOR_CONNECTION,
            sessionStartTimeMs = t0,
            lastVerifiedSampleAtMs = t0 + 60_000L,
            persistedGraceStartedAtMs = t0 + 65_000L,
            persistedGraceDeadlineMs = t0 + 185_000L,
            currentHasWifi = false,
            currentHasMobile = true,
            nowMs = t0 + 100_000L
        ) as NetworkSessionLifecycleEngine.StartupRecoveryOutcome.ResumeActive
        assertEquals("s1", resumed.sessionId)
        assertTrue(resumed.markPostRecoveryDiscontinuity)
    }

    @Test
    fun lifecycleEngine_andStartupRecovery_finalizeSessionAfter24Hours() {
        val rolloverTime = t0 + NetworkSessionLifecycleEngine.MAX_SESSION_DURATION_MS + 1_000L
        val step = NetworkSessionLifecycleEngine.evaluateStep(
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            hasWifiInternet = true,
            hasMobileInternet = false,
            hasOtherInternet = false,
            activeSessionId = "s_24h",
            activeStatus = MonitoringSessionStatus.ACTIVE,
            activeSessionStartMs = t0,
            lastActiveTransport = TransportAttribution.WIFI,
            lastVerifiedSampleAtMs = rolloverTime - 1_000L,
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            nowMs = rolloverTime
        ) as NetworkSessionLifecycleEngine.LifecycleTransition.FinalizeSession
        assertEquals("s_24h", step.sessionId)
        assertEquals(MonitoringSessionStatus.FINALIZED, step.finalStatus)
        assertEquals(t0 + NetworkSessionLifecycleEngine.MAX_SESSION_DURATION_MS, step.endTimeMs)

        val recovery = NetworkSessionLifecycleEngine.evaluateStartupRecovery(
            sessionId = "s_24h",
            masterEnabled = true,
            mode = MonitoringMode.KEEP_ON,
            persistedStatus = MonitoringSessionStatus.ACTIVE,
            sessionStartTimeMs = t0,
            lastVerifiedSampleAtMs = rolloverTime - 500L,
            persistedGraceStartedAtMs = null,
            persistedGraceDeadlineMs = null,
            currentHasWifi = true,
            currentHasMobile = false,
            nowMs = rolloverTime
        )
        assertTrue(recovery is NetworkSessionLifecycleEngine.StartupRecoveryOutcome.FinalizeInterruptedOrExpired)
    }

    @Test
    fun resolveHistoryBucketBounds_creates54sInitialBucketAndAlignsFollowingMinutesOn00() {
        val minuteBase = 1_765_800_000_000L // multiple of 60_000
        assertEquals(0L, minuteBase % 60_000L)

        // Started at +06s (e.g. 09:04:06)
        val sessionStartMs = minuteBase + 6_000L
        val firstBounds = NetworkSessionLifecycleEngine.resolveHistoryBucketBounds(
            sessionStartMs = sessionStartMs,
            pointTimestampMs = sessionStartMs + 1_000L
        )
        assertTrue(firstBounds.isInitialBucket)
        assertEquals(NetworkSessionLifecycleEngine.INITIAL_BUCKET_LABEL, firstBounds.bucketLabel)
        assertEquals(sessionStartMs, firstBounds.startMs)
        assertEquals(minuteBase + 60_000L, firstBounds.endMs)
        assertEquals(54_000L, firstBounds.endMs - firstBounds.startMs)

        // Next minute (09:05:00) aligns cleanly to 60s wall-clock boundaries
        val secondBounds = NetworkSessionLifecycleEngine.resolveHistoryBucketBounds(
            sessionStartMs = sessionStartMs,
            pointTimestampMs = minuteBase + 60_000L
        )
        assertFalse(secondBounds.isInitialBucket)
        assertEquals(null, secondBounds.bucketLabel)
        assertEquals(minuteBase + 60_000L, secondBounds.startMs)
        assertEquals(minuteBase + 120_000L, secondBounds.endMs)

        // If started cleanly on :00, no Initial Bucket is emitted
        val alignedBounds = NetworkSessionLifecycleEngine.resolveHistoryBucketBounds(
            sessionStartMs = minuteBase,
            pointTimestampMs = minuteBase + 10_000L
        )
        assertFalse(alignedBounds.isInitialBucket)
        assertEquals(minuteBase, alignedBounds.startMs)
        assertEquals(minuteBase + 60_000L, alignedBounds.endMs)
    }

    @Test
    fun reaggregateHistorySamples_preservesInitialBucket_compacts6sTo1mAnd5m() {
        val minuteBase = 1_765_800_000_000L
        val sStart = minuteBase + 6_000L
        val raw = listOf(
            // Initial Bucket (09:04:06..09:05:00) split into two 6s checkpoints
            NetworkSamplePoint(
                id = 1L, sessionId = "s", timestampMs = sStart + 6_000L,
                intervalStartMs = sStart, intervalEndMs = sStart + 6_000L, actualDurationMs = 6_000L,
                configuredIntervalSec = 6, downloadedBytes = 100_000L, uploadedBytes = 10_000L,
                wifiRxBytes = 100_000L, wifiTxBytes = 10_000L,
                transportType = TransportAttribution.WIFI, integrityStatus = SampleIntegrityStatus.VALID,
                isInitialBucket = true, bucketLabel = "Initial Bucket"
            ),
            NetworkSamplePoint(
                id = 2L, sessionId = "s", timestampMs = minuteBase + 60_000L,
                intervalStartMs = sStart + 6_000L, intervalEndMs = minuteBase + 60_000L, actualDurationMs = 48_000L,
                configuredIntervalSec = 6, downloadedBytes = 400_000L, uploadedBytes = 40_000L,
                wifiRxBytes = 400_000L, wifiTxBytes = 40_000L,
                transportType = TransportAttribution.WIFI, integrityStatus = SampleIntegrityStatus.VALID,
                isInitialBucket = true, bucketLabel = "Initial Bucket"
            ),
            // Two normal minute samples in same 5m block (09:05 & 09:06)
            NetworkSamplePoint(
                id = 3L, sessionId = "s", timestampMs = minuteBase + 120_000L,
                intervalStartMs = minuteBase + 60_000L, intervalEndMs = minuteBase + 120_000L, actualDurationMs = 60_000L,
                configuredIntervalSec = 60, downloadedBytes = 1_000_000L, uploadedBytes = 100_000L,
                wifiRxBytes = 1_000_000L, wifiTxBytes = 100_000L,
                transportType = TransportAttribution.WIFI, integrityStatus = SampleIntegrityStatus.VALID
            ),
            NetworkSamplePoint(
                id = 4L, sessionId = "s", timestampMs = minuteBase + 180_000L,
                intervalStartMs = minuteBase + 120_000L, intervalEndMs = minuteBase + 180_000L, actualDurationMs = 60_000L,
                configuredIntervalSec = 60, downloadedBytes = 2_000_000L, uploadedBytes = 200_000L,
                wifiRxBytes = 2_000_000L, wifiTxBytes = 200_000L,
                transportType = TransportAttribution.WIFI, integrityStatus = SampleIntegrityStatus.VALID
            )
        )

        val oneMin = AdaptiveNetworkGroupingEngine.reaggregateHistorySamples(raw, targetIntervalSec = 60)
        assertEquals(3, oneMin.size)
        assertTrue(oneMin[0].isInitialBucket)
        assertEquals("Initial Bucket", oneMin[0].bucketLabel)
        assertEquals(500_000L, oneMin[0].downloadedBytes)
        assertEquals(50_000L, oneMin[0].uploadedBytes)
        assertEquals(54_000L, oneMin[0].actualDurationMs)

        val fiveMin = AdaptiveNetworkGroupingEngine.reaggregateHistorySamples(raw, targetIntervalSec = 300)
        assertEquals(2, fiveMin.size)
        assertTrue(fiveMin[0].isInitialBucket)
        assertEquals(500_000L, fiveMin[0].downloadedBytes)
        assertFalse(fiveMin[1].isInitialBucket)
        assertEquals(3_000_000L, fiveMin[1].downloadedBytes)
        assertEquals(300_000L, fiveMin[1].uploadedBytes)
    }

    @Test
    fun evaluateTransportAttribution_decomposesSimultaneousWifiMobileAndVpnCleanly() {
        val (transportBoth, integrityBoth) = NetworkSessionLifecycleEngine.evaluateTransportAttribution(
            hasWifiInternet = true,
            hasMobileInternet = true,
            hasOtherInternet = false,
            hasVpnActive = true,
            countersSupported = true,
            counterDecreased = false,
            interfaceChanged = false,
            decomposedTrafficStats = true,
            wifiMovedBytes = 120_000L,
            mobileMovedBytes = 40_000L
        )
        assertEquals(TransportAttribution.BOTH, transportBoth)
        assertEquals(SampleIntegrityStatus.VALID, integrityBoth)

        val (transportWifi, integrityWifi) = NetworkSessionLifecycleEngine.evaluateTransportAttribution(
            hasWifiInternet = true,
            hasMobileInternet = true,
            hasOtherInternet = false,
            hasVpnActive = false,
            countersSupported = true,
            counterDecreased = false,
            interfaceChanged = false,
            decomposedTrafficStats = true,
            wifiMovedBytes = 500_000L,
            mobileMovedBytes = 0L
        )
        assertEquals(TransportAttribution.WIFI, transportWifi)
        assertEquals(SampleIntegrityStatus.VALID, integrityWifi)
    }

    @Test
    fun resolveEffectiveTrafficDeltas_usesMobileCountersEvenWhenTotalCountersUnsupportedOrLagging() {
        // Case 1: TrafficStats.getTotalRxBytes returns UNSUPPORTED, while mobile counters work
        val unsupportedTotal = AdvancedNetworkEngine.resolveEffectiveTrafficDeltas(
            hasWifiInternet = false,
            hasMobileInternet = true,
            hasOtherInternet = false,
            hasVpnActive = false,
            interfaceChanged = false,
            largeTickGap = false,
            preferredTransportHint = TransportAttribution.MOBILE,
            totalSupported = false,
            prevTotalRx = null,
            prevTotalTx = null,
            currTotalRx = -1L,
            currTotalTx = -1L,
            mobileSupported = true,
            prevMobileRx = 1_000_000L,
            prevMobileTx = 200_000L,
            currMobileRx = 1_250_000L,
            currMobileTx = 245_000L
        )
        assertTrue(unsupportedTotal.countersSupported)
        assertEquals(TransportAttribution.MOBILE, unsupportedTotal.transport)
        assertEquals(SampleIntegrityStatus.VALID, unsupportedTotal.integrity)
        assertEquals(250_000L, unsupportedTotal.totalRxDelta)
        assertEquals(45_000L, unsupportedTotal.totalTxDelta)
        assertEquals(250_000L, unsupportedTotal.mobileRxDelta)
        assertEquals(45_000L, unsupportedTotal.mobileTxDelta)

        // Case 2: Total counters are supported but lag below mobile counters (e.g. 464xlat / clat interface)
        val laggingTotal = AdvancedNetworkEngine.resolveEffectiveTrafficDeltas(
            hasWifiInternet = false,
            hasMobileInternet = true,
            hasOtherInternet = false,
            hasVpnActive = false,
            interfaceChanged = false,
            largeTickGap = false,
            preferredTransportHint = TransportAttribution.MOBILE,
            totalSupported = true,
            prevTotalRx = 5_000_000L,
            prevTotalTx = 500_000L,
            currTotalRx = 5_000_000L,
            currTotalTx = 505_000L,
            mobileSupported = true,
            prevMobileRx = 2_000_000L,
            prevMobileTx = 300_000L,
            currMobileRx = 2_400_000L,
            currMobileTx = 360_000L
        )
        assertTrue(laggingTotal.countersSupported)
        assertEquals(TransportAttribution.MOBILE, laggingTotal.transport)
        assertEquals(SampleIntegrityStatus.VALID, laggingTotal.integrity)
        assertEquals(400_000L, laggingTotal.totalRxDelta)
        assertEquals(60_000L, laggingTotal.totalTxDelta)
        assertEquals(400_000L, laggingTotal.mobileRxDelta)
        assertEquals(60_000L, laggingTotal.mobileTxDelta)
    }

    @Test
    fun floatingNetHud_presetsCornerSnapAndDefaultFieldsAreConsistent() {
        assertEquals(listOf(NetInfoSizePreset.COMPACT, NetInfoSizePreset.NORMAL, NetInfoSizePreset.LARGE), NetInfoSizePreset.SELECTABLE)
        assertTrue(NetInfoSizePreset.COMPACT.widthDp < NetInfoSizePreset.NORMAL.widthDp)
        assertTrue(NetInfoSizePreset.NORMAL.widthDp < NetInfoSizePreset.LARGE.widthDp)

        val defaultFields = LiveNetworkInfoField.parseSelectedCsv(LiveNetworkInfoField.DEFAULT_SELECTED_KEYS.joinToString(","))
        assertTrue(LiveNetworkInfoField.SESSION_TOTAL_DATA in defaultFields)
        assertTrue(LiveNetworkInfoField.SESSION_TIMER in defaultFields)
        assertTrue(LiveNetworkInfoField.MINI_SPARKLINE in defaultFields)
        assertTrue(LiveNetworkInfoField.SIGNAL_STRENGTH in defaultFields)

        assertNull(
            OverlayPositionCalculator.computeNetInfoCornerTargetPx(
                screenWidthPx = 1080,
                screenHeightPx = 2400,
                windowWidthPx = 400,
                windowHeightPx = 250,
                cornerMode = NetInfoCornerMode.FREE,
                edgeMarginX = 20,
                topMarginY = 80,
                bottomMarginY = 140
            )
        )
        assertEquals(
            20 to 80,
            OverlayPositionCalculator.computeNetInfoCornerTargetPx(1080, 2400, 400, 250, NetInfoCornerMode.TOP_LEFT, 20, 80, 140)
        )
        assertEquals(
            660 to 80,
            OverlayPositionCalculator.computeNetInfoCornerTargetPx(1080, 2400, 400, 250, NetInfoCornerMode.TOP_RIGHT, 20, 80, 140)
        )
        assertEquals(
            20 to 2010,
            OverlayPositionCalculator.computeNetInfoCornerTargetPx(1080, 2400, 400, 250, NetInfoCornerMode.BOTTOM_LEFT, 20, 80, 140)
        )
        assertEquals(
            660 to 2010,
            OverlayPositionCalculator.computeNetInfoCornerTargetPx(1080, 2400, 400, 250, NetInfoCornerMode.BOTTOM_RIGHT, 20, 80, 140)
        )
    }
}

