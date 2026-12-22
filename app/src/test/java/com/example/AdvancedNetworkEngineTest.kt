package com.example

import com.example.domain.AdvancedNetworkEngine
import com.example.domain.CumulativeVolumeMetric
import com.example.domain.CumulativeVolumePoint
import com.example.domain.CumulativeVolumeRange
import com.example.domain.NetworkSamplePoint
import com.example.domain.NetworkViewFilter
import com.example.domain.RawUidNetworkUsage
import com.example.domain.RollingSpeedBuffer
import com.example.domain.SampleIntegrityStatus
import com.example.domain.SpeedDeltaInterval
import com.example.domain.SpeedDisplayUnit
import com.example.domain.SpeedGraphPoint
import com.example.domain.TrafficCounterSample
import com.example.domain.TransportAttribution
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.domain.UidNetworkBaseline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdvancedNetworkEngineTest {

    @Test
    fun `rolling speed buffer creates exact 16 intervals for 16 minutes at 1 minute interval`() {
        val buffer = RollingSpeedBuffer()
        val startMs = 1_700_000_000_000L
        var totalRx = 10_000_000L
        var totalTx = 1_000_000L

        buffer.recordSample(
            TrafficCounterSample(
                timestampMs = startMs,
                totalRxBytes = totalRx,
                totalTxBytes = totalTx,
                connectionKey = "WIFI:test"
            )
        )

        // Simulate 16 full minutes at 5-second ticks (16 * 12 = 192 ticks)
        // Each interval index k (1..16) downloads k * 600_000 bytes total across that minute (avg = k * 10_000 B/s)
        for (minute in 0 until 16) {
            val rxPerTick = (minute + 1) * 50_000L // 12 ticks * 50_000 = (minute+1)*600_000 bytes
            for (tick in 1..12) {
                totalRx += rxPerTick
                totalTx += 10_000L
                val ts = startMs + (minute * 60_000L) + (tick * 5_000L)
                buffer.recordSample(
                    TrafficCounterSample(
                        timestampMs = ts,
                        totalRxBytes = totalRx,
                        totalTxBytes = totalTx,
                        connectionKey = "WIFI:test"
                    )
                )
            }
        }

        val endMs = startMs + (16 * 60_000L)
        val snap = buffer.computeSnapshot(intervalSec = 60, nowMs = endMs, enabled = true)

        assertEquals(16, snap.intervalHistory.size)
        for (idx in 1..16) {
            val rec = snap.intervalHistory[idx - 1]
            assertEquals(idx, rec.intervalIndex)
            assertEquals(idx * 600_000L, rec.downloadedBytes)
            assertEquals(120_000L, rec.uploadedBytes)
            assertEquals((idx * 10_000).toDouble(), rec.avgDownloadBytesPerSec, 1e-3)
            assertEquals(2_000.0, rec.avgUploadBytesPerSec, 1e-3)
            assertFalse(snap.intervalHistory.take(15).any { it.isActiveCurrent })
        }
        assertTrue(snap.intervalHistory.last().isActiveCurrent)
    }

    @Test
    fun `speed axis ticks bracket peak cleanly down to zero and format nicely`() {
        val (axisMaxMbps, ticksMbps) = AdvancedNetworkEngine.computeSpeedAxisTicks(
            peakConverted = 47.2,
            unit = SpeedDisplayUnit.MBPS,
            stepCount = 4
        )
        assertTrue(axisMaxMbps >= 47.2)
        assertEquals(5, ticksMbps.size)
        assertEquals(axisMaxMbps, ticksMbps.first(), 1e-9)
        assertEquals(0.0, ticksMbps.last(), 1e-9)
        assertEquals("0", AdvancedNetworkEngine.formatAxisSpeed(0.0))
        assertEquals("12.5", AdvancedNetworkEngine.formatAxisSpeed(12.50))

        val (axisMaxMbSec, ticksMbSec) = AdvancedNetworkEngine.computeSpeedAxisTicks(
            peakConverted = 5.88,
            unit = SpeedDisplayUnit.MB_PER_SEC,
            stepCount = 4
        )
        assertTrue(axisMaxMbSec >= 5.88)
        assertEquals(5, ticksMbSec.size)
        assertEquals(0.0, ticksMbSec.last(), 1e-9)
    }

    @Test
    fun `live session uid delta subtracts baseline and excludes pre-session traffic`() {
        val baselines = mapOf(
            1001 to UidNetworkBaseline(wifiRxBytes = 5_000L, wifiTxBytes = 1_000L, mobileRxBytes = 2_000L, mobileTxBytes = 500L),
            1002 to UidNetworkBaseline(wifiRxBytes = 9_000L, wifiTxBytes = 3_000L, mobileRxBytes = 0L, mobileTxBytes = 0L)
        )
        val current = listOf(
            // Idle since session start -> exact zero delta -> omitted
            RawUidNetworkUsage(1001, "com.idle", listOf("com.idle"), "Idle", false, 5_000L, 1_000L, 2_000L, 500L),
            // Active since session start -> only session delta retained
            RawUidNetworkUsage(1002, "com.active", listOf("com.active"), "Active", false, 15_000L, 4_500L, 500L, 100L),
            // Newly active UID not present in baseline -> full current bytes retained
            RawUidNetworkUsage(1003, "com.new", listOf("com.new"), "NewApp", false, 2_000L, 0L, 0L, 0L)
        )

        val deltas = AdvancedNetworkEngine.computeLiveSessionUidDeltas(baselines, current)
        assertEquals(2, deltas.size)
        val active = deltas.first { it.uid == 1002 }
        assertEquals(6_000L, active.wifiRxBytes)
        assertEquals(1_500L, active.wifiTxBytes)
        assertEquals(500L, active.mobileRxBytes)
        assertEquals(100L, active.mobileTxBytes)

        val newApp = deltas.first { it.uid == 1003 }
        assertEquals(2_000L, newApp.wifiRxBytes)
    }

    @Test
    fun `single unconfirmed tick or same-transport label shift does not corrupt interval or dilute speeds`() {
        val buffer = RollingSpeedBuffer()
        val startMs = 1_700_000_000_000L
        var rx = 1_000_000L
        var tx = 100_000L

        buffer.recordSample(
            TrafficCounterSample(
                timestampMs = startMs,
                totalRxBytes = rx,
                totalTxBytes = tx,
                connectionKey = "WIFI:Wi-Fi",
                transportType = TransportAttribution.WIFI,
                integrityStatus = SampleIntegrityStatus.VALID
            )
        )

        // Bucket 1 (0..10s): 8 confirmed 1s ticks (500 KB/s each = 4 MB) + 2 disconnected UNAVAILABLE ticks
        // Note also connectionKey shifts "WIFI:Wi-Fi" -> "WIFI:wlan0" on tick 2 (same transport -> must NOT trigger INTERFACE_CHANGE!)
        for (sec in 1..10) {
            val isOffline = sec == 5 || sec == 6
            if (!isOffline) {
                rx += 500_000L
                tx += 50_000L
            }
            buffer.recordSample(
                TrafficCounterSample(
                    timestampMs = startMs + sec * 1_000L,
                    totalRxBytes = rx,
                    totalTxBytes = tx,
                    connectionKey = if (isOffline) "Offline" else if (sec >= 2) "WIFI:wlan0" else "WIFI:Wi-Fi",
                    transportType = if (isOffline) TransportAttribution.UNAVAILABLE else TransportAttribution.WIFI,
                    integrityStatus = if (isOffline) SampleIntegrityStatus.UNAVAILABLE else SampleIntegrityStatus.VALID
                )
            )
        }

        // Bucket 2 (10..20s): completely disconnected (all UNAVAILABLE) -> skipped completely!
        for (sec in 11..20) {
            buffer.recordSample(
                TrafficCounterSample(
                    timestampMs = startMs + sec * 1_000L,
                    totalRxBytes = rx,
                    totalTxBytes = tx,
                    connectionKey = "Offline",
                    transportType = TransportAttribution.UNAVAILABLE,
                    integrityStatus = SampleIntegrityStatus.UNAVAILABLE
                )
            )
        }

        val snap = buffer.computeSnapshot(intervalSec = 10, nowMs = startMs + 20_000L, enabled = true)
        // Only Bucket 1 has confirmed data; Bucket 2 (offline) is omitted
        assertEquals(1, snap.intervalHistory.size)
        val bucket1 = snap.intervalHistory.first()
        assertEquals(SampleIntegrityStatus.VALID, bucket1.integrityStatus)
        assertEquals(TransportAttribution.WIFI, bucket1.transportType)
        assertEquals(4_000_000L, bucket1.downloadedBytes)
        assertEquals(400_000L, bucket1.uploadedBytes)
        // Confirmed duration is 8s (disconnected 2s did NOT dilute speed!)
        assertEquals(8_000L, bucket1.elapsedDurationMs)
        assertEquals(500_000.0, bucket1.avgDownloadBytesPerSec, 1.0)
        assertEquals(50_000.0, bucket1.avgUploadBytesPerSec, 1.0)
    }

    @Test
    fun `ranking percentage share matches app points over total points`() {
        val shareA = TwentyFourHourAnalyticsEngine.computePercentageShare(300.0, 1200.0)
        val shareB = TwentyFourHourAnalyticsEngine.computePercentageShare(900.0, 1200.0)
        assertEquals(25.0, shareA!!, 1e-6)
        assertEquals(75.0, shareB!!, 1e-6)
        assertEquals(null, TwentyFourHourAnalyticsEngine.computePercentageShare(10.0, 0.0))
    }

    @Test
    fun `1s interval maintains continuous 30s speed trail while keeping 1s rolling interval history`() {
        val buffer = RollingSpeedBuffer()
        val startMs = 1_700_000_000_000L
        var rx = 1_000_000L
        var tx = 100_000L
        for (sec in 0..20) {
            if (sec > 0) {
                rx += 100_000L
                tx += 10_000L
            }
            buffer.recordSample(
                TrafficCounterSample(
                    timestampMs = startMs + sec * 1_000L,
                    totalRxBytes = rx,
                    totalTxBytes = tx,
                    connectionKey = "WIFI:test",
                    transportType = TransportAttribution.WIFI,
                    integrityStatus = SampleIntegrityStatus.VALID
                )
            )
        }
        val snap1s = buffer.computeSnapshot(intervalSec = 1, nowMs = startMs + 20_000L, enabled = true)
        // Speed curve keeps up to 30s trail so 1s mode never starves with < 2 points
        assertTrue(snap1s.graphPoints.size >= 15)
        // Rolling window total for 1s reflects ~1s of traffic while 20 1s interval buckets are emitted
        assertEquals(20, snap1s.intervalHistory.size)
        assertEquals(100_000L, snap1s.intervalHistory.first().downloadedBytes)
    }

    @Test
    fun `downsampleGraphPoints preserves transportType and breakBefore discontinuities`() {
        val base = 1_700_000_000_000L
        val raw = (0 until 120).map { idx ->
            SpeedGraphPoint(
                timestampMs = base + idx * 1_000L,
                downloadBytesPerSec = 50_000.0,
                uploadBytesPerSec = 5_000.0,
                transportType = if (idx < 60) TransportAttribution.WIFI else TransportAttribution.MOBILE,
                breakBefore = idx == 60
            )
        }
        val downsampled = AdvancedNetworkEngine.downsampleGraphPoints(raw, maxPoints = 30)
        assertEquals(30, downsampled.size)
        assertTrue(downsampled.any { it.breakBefore })
        assertTrue(downsampled.any { it.transportType == TransportAttribution.WIFI })
        assertTrue(downsampled.any { it.transportType == TransportAttribution.MOBILE })
    }

    @Test
    fun `rolling speed buffer with alignToWallClockMinutes emits Initial Bucket and splits BOTH transport bytes`() {
        val buffer = RollingSpeedBuffer()
        val minuteBase = 1_700_000_040_000L // exact multiple of 60_000
        assertEquals(0L, minuteBase % 60_000L)
        val startMs = minuteBase + 6_000L // :06s -> 54s initial bucket

        buffer.recordSample(
            TrafficCounterSample(
                timestampMs = startMs,
                totalRxBytes = 10_000L,
                totalTxBytes = 1_000L,
                mobileRxBytes = 2_000L,
                mobileTxBytes = 500L,
                connectionKey = "WIFI+MOBILE",
                transportType = TransportAttribution.BOTH
            )
        )
        // Continuous ticks every 9s within Initial Bucket (total +100_000 RX, +20_000 mobile RX)
        var curRx = 10_000L
        var curTx = 1_000L
        var curMobRx = 2_000L
        var curMobTx = 500L
        for (offsetMs in listOf(15_000L, 25_000L, 35_000L, 45_000L, 54_000L)) {
            curRx += 20_000L
            curTx += 2_000L
            curMobRx += 4_000L
            curMobTx += 400L
            buffer.recordSample(
                TrafficCounterSample(
                    timestampMs = startMs + offsetMs,
                    totalRxBytes = curRx,
                    totalTxBytes = curTx,
                    mobileRxBytes = curMobRx,
                    mobileTxBytes = curMobTx,
                    connectionKey = "WIFI+MOBILE",
                    transportType = TransportAttribution.BOTH
                )
            )
        }
        buffer.recordSample(
            TrafficCounterSample(
                timestampMs = minuteBase + 65_000L,
                totalRxBytes = 210_000L,
                totalTxBytes = 21_000L,
                mobileRxBytes = curMobRx,
                mobileTxBytes = curMobTx,
                connectionKey = "WIFI",
                transportType = TransportAttribution.WIFI
            )
        )

        val snap = buffer.computeSnapshot(
            intervalSec = 60,
            nowMs = minuteBase + 65_000L,
            enabled = true,
            alignToWallClockMinutes = true
        )
        assertEquals(2, snap.intervalHistory.size)
        val first = snap.intervalHistory[0]
        assertTrue(first.isInitialBucket)
        assertEquals("Initial Bucket", first.bucketLabel)
        assertEquals(startMs, first.startMs)
        assertEquals(minuteBase + 60_000L, first.endMs)
        assertEquals(100_000L, first.downloadedBytes)
        assertEquals(20_000L, first.mobileRxBytes)
        assertEquals(80_000L, first.wifiRxBytes)

        val second = snap.intervalHistory[1]
        assertFalse(second.isInitialBucket)
        assertEquals(minuteBase + 60_000L, second.startMs)
        assertEquals(100_000L, second.downloadedBytes)
    }

    @Test
    fun `session totals peaks and 60s sparkline accumulate independently of short rolling window`() {
        val buffer = RollingSpeedBuffer()
        val startMs = 1_700_000_000_000L
        var rx = 1_000_000L
        var tx = 200_000L

        buffer.recordSample(
            TrafficCounterSample(
                timestampMs = startMs,
                totalRxBytes = rx,
                totalTxBytes = tx,
                connectionKey = "WIFI:test",
                transportType = TransportAttribution.WIFI
            )
        )

        // Burst early (at 5s) then steady low traffic over 90s while viewing a 10s rolling window
        for (sec in 1..90) {
            val dlStep = if (sec == 5) 2_000_000L else 10_000L
            val ulStep = if (sec == 5) 500_000L else 2_000L
            rx += dlStep
            tx += ulStep
            buffer.recordSample(
                TrafficCounterSample(
                    timestampMs = startMs + sec * 1_000L,
                    totalRxBytes = rx,
                    totalTxBytes = tx,
                    connectionKey = "WIFI:test",
                    transportType = TransportAttribution.WIFI
                )
            )
        }

        val endMs = startMs + 90_000L
        val snap = buffer.computeSnapshot(
            intervalSec = 10,
            nowMs = endMs,
            enabled = true,
            viewFilter = NetworkViewFilter.COMBINED
        )

        // Rolling 10s window contains ~100 KB, while session total preserves the full 90s + early burst
        assertEquals(2_890_000L, snap.sessionDownloadedBytes)
        assertEquals(678_000L, snap.sessionUploadedBytes)
        assertEquals(3_568_000L, snap.sessionCombinedBytes)
        assertTrue(snap.totalDownloadedBytes < snap.sessionDownloadedBytes)
        assertEquals(2_000_000.0, snap.sessionPeakDownloadBytesPerSec, 1.0)
        assertEquals(500_000.0, snap.sessionPeakUploadBytesPerSec, 1.0)

        // 60s sparkline contains points within [endMs - 60s .. endMs] capped at <= 45 points
        assertTrue(snap.sparklinePoints.isNotEmpty())
        assertTrue(snap.sparklinePoints.size <= 45)
        assertTrue(snap.sparklinePoints.first().timestampMs >= endMs - 60_000L)
    }

    @Test
    fun `formatCompactRelativeTime formats Now seconds minutes and hours cleanly`() {
        assertEquals("Now", AdvancedNetworkEngine.formatCompactRelativeTime(0))
        assertEquals("-45s", AdvancedNetworkEngine.formatCompactRelativeTime(45))
        assertEquals("-30m", AdvancedNetworkEngine.formatCompactRelativeTime(1800))
        assertEquals("-1h", AdvancedNetworkEngine.formatCompactRelativeTime(3600))
        assertEquals("-1h30m", AdvancedNetworkEngine.formatCompactRelativeTime(5400))
    }

    private fun validInterval(
        ts: Long,
        dtMs: Long = 1_000L,
        rx: Long = 0L,
        tx: Long = 0L,
        transport: TransportAttribution = TransportAttribution.WIFI,
        status: SampleIntegrityStatus = SampleIntegrityStatus.VALID
    ): SpeedDeltaInterval = SpeedDeltaInterval(
        timestampMs = ts,
        dtMs = dtMs,
        rxDeltaBytes = rx,
        txDeltaBytes = tx,
        rxBytesPerSec = rx.toDouble() / (dtMs.coerceAtLeast(1L) / 1000.0),
        txBytesPerSec = tx.toDouble() / (dtMs.coerceAtLeast(1L) / 1000.0),
        transportType = transport,
        integrityStatus = status,
        wifiRxDeltaBytes = if (transport == TransportAttribution.WIFI) rx else null,
        wifiTxDeltaBytes = if (transport == TransportAttribution.WIFI) tx else null,
        mobileRxDeltaBytes = if (transport == TransportAttribution.MOBILE) rx else null,
        mobileTxDeltaBytes = if (transport == TransportAttribution.MOBILE) tx else null
    )

    @Test
    fun `cumulative volume continuous small downloads climb monotonically to exact total`() {
        val base = 1_700_000_000_000L
        val intervals = (1..60).map { sec ->
            validInterval(ts = base + sec * 1_000L, dtMs = 1_000L, rx = 10_240L, tx = 1_024L)
        }
        val snap = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = intervals,
            historicalDbSamples = emptyList(),
            liveSessionId = "s1",
            liveSessionStartMs = base,
            range = CumulativeVolumeRange.CURRENT_SESSION,
            metric = CumulativeVolumeMetric.DOWNLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = base + 60_000L
        )
        assertTrue(snap.hasSession)
        assertEquals(60L * 10_240L, snap.totalBytes)
        assertEquals(0L, snap.points.first().cumulativeBytes)
        assertEquals(snap.totalBytes, snap.points.last().cumulativeBytes)
        assertEquals(0, snap.discontinuityCount)
        for (i in 1 until snap.points.size) {
            assertTrue(snap.points[i].cumulativeBytes >= snap.points[i - 1].cumulativeBytes)
            assertTrue(snap.points[i].timestampMs >= snap.points[i - 1].timestampMs)
        }
    }

    @Test
    fun `cumulative volume large download burst rises steeply and holds plateau`() {
        val base = 1_700_000_000_000L
        val burstBytes = 50L * 1_048_576L
        val intervals = (1..30).map { sec ->
            val rx = if (sec == 10) burstBytes else 0L
            validInterval(ts = base + sec * 1_000L, dtMs = 1_000L, rx = rx, tx = 0L)
        }
        val snap = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = intervals,
            historicalDbSamples = emptyList(),
            liveSessionId = "burst",
            liveSessionStartMs = base,
            range = CumulativeVolumeRange.CURRENT_SESSION,
            metric = CumulativeVolumeMetric.DOWNLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = base + 30_000L
        )
        assertEquals(burstBytes, snap.totalBytes)
        val beforeBurst = snap.points.filter { it.timestampMs < base + 10_000L }
        val afterBurst = snap.points.filter { it.timestampMs >= base + 10_000L }
        assertTrue(beforeBurst.all { it.cumulativeBytes == 0L })
        assertTrue(afterBurst.all { it.cumulativeBytes == burstBytes })
    }

    @Test
    fun `cumulative volume upload only keeps download flat at zero while upload and combined climb`() {
        val base = 1_700_000_000_000L
        val intervals = (1..20).map { sec ->
            validInterval(ts = base + sec * 1_000L, dtMs = 1_000L, rx = 0L, tx = 50_000L)
        }
        val dlSnap = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = intervals,
            historicalDbSamples = emptyList(),
            liveSessionId = "ul",
            liveSessionStartMs = base,
            range = CumulativeVolumeRange.CURRENT_SESSION,
            metric = CumulativeVolumeMetric.DOWNLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = base + 20_000L
        )
        val ulSnap = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = intervals,
            historicalDbSamples = emptyList(),
            liveSessionId = "ul",
            liveSessionStartMs = base,
            range = CumulativeVolumeRange.CURRENT_SESSION,
            metric = CumulativeVolumeMetric.UPLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = base + 20_000L
        )
        val combSnap = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = intervals,
            historicalDbSamples = emptyList(),
            liveSessionId = "ul",
            liveSessionStartMs = base,
            range = CumulativeVolumeRange.CURRENT_SESSION,
            metric = CumulativeVolumeMetric.COMBINED,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = base + 20_000L
        )
        assertEquals(0L, dlSnap.totalBytes)
        assertTrue(dlSnap.points.all { it.cumulativeBytes == 0L })
        assertEquals(1_000_000L, ulSnap.totalBytes)
        assertEquals(1_000_000L, combSnap.totalBytes)
    }

    @Test
    fun `cumulative volume with no network activity renders flat zero line`() {
        val base = 1_700_000_000_000L
        val snap = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = emptyList(),
            historicalDbSamples = emptyList(),
            liveSessionId = "idle",
            liveSessionStartMs = base,
            range = CumulativeVolumeRange.CURRENT_SESSION,
            metric = CumulativeVolumeMetric.DOWNLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = base + 60_000L
        )
        assertTrue(snap.hasSession)
        assertEquals(0L, snap.totalBytes)
        assertTrue(snap.points.size >= 2)
        assertTrue(snap.points.all { it.cumulativeBytes == 0L })
    }

    @Test
    fun `cumulative volume handles wifi to mobile transitions and discontinuities without resetting to zero`() {
        val base = 1_700_000_000_000L
        val intervals = listOf(
            validInterval(ts = base + 1_000L, rx = 100_000L, transport = TransportAttribution.WIFI),
            validInterval(ts = base + 2_000L, rx = 200_000L, transport = TransportAttribution.WIFI),
            validInterval(
                ts = base + 3_000L,
                rx = 999_999L, // invalid spike during interface switch must be ignored
                transport = TransportAttribution.AMBIGUOUS,
                status = SampleIntegrityStatus.INTERFACE_CHANGE
            ),
            validInterval(
                ts = base + 4_000L,
                rx = 555_555L, // invalid discontinuity must be ignored
                transport = TransportAttribution.UNAVAILABLE,
                status = SampleIntegrityStatus.DISCONTINUITY
            ),
            validInterval(ts = base + 5_000L, rx = 150_000L, transport = TransportAttribution.MOBILE),
            validInterval(ts = base + 6_000L, rx = 50_000L, transport = TransportAttribution.MOBILE)
        )
        val snap = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = intervals,
            historicalDbSamples = emptyList(),
            liveSessionId = "handoff",
            liveSessionStartMs = base,
            range = CumulativeVolumeRange.CURRENT_SESSION,
            metric = CumulativeVolumeMetric.DOWNLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = base + 6_000L
        )
        assertEquals(500_000L, snap.totalBytes)
        assertEquals(2, snap.discontinuityCount)
        assertTrue(snap.points.any { it.hasDiscontinuityBefore })
        for (i in 1 until snap.points.size) {
            assertTrue(snap.points[i].cumulativeBytes >= snap.points[i - 1].cumulativeBytes)
        }
        val midDiscont = snap.points.first { it.timestampMs == base + 3_000L }
        assertEquals(300_000L, midDiscont.cumulativeBytes)
        assertEquals(0L, midDiscont.intervalDeltaBytes)
    }

    @Test
    fun `cumulative volume preserves irregular sampling intervals and proportional timestamps`() {
        val base = 1_700_000_000_000L
        val intervals = listOf(
            validInterval(ts = base + 2_000L, dtMs = 2_000L, rx = 20_000L),
            validInterval(ts = base + 17_000L, dtMs = 15_000L, rx = 150_000L),
            validInterval(ts = base + 18_500L, dtMs = 1_500L, rx = 30_000L),
            validInterval(ts = base + 50_000L, dtMs = 31_500L, rx = 100_000L)
        )
        val snap = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = intervals,
            historicalDbSamples = emptyList(),
            liveSessionId = "irreg",
            liveSessionStartMs = base,
            range = CumulativeVolumeRange.CURRENT_SESSION,
            metric = CumulativeVolumeMetric.DOWNLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = base + 50_000L
        )
        assertEquals(300_000L, snap.totalBytes)
        assertEquals(5, snap.points.size)
        assertEquals(base + 2_000L, snap.points[1].timestampMs)
        assertEquals(2_000L, snap.points[1].dtMs)
        assertEquals(base + 17_000L, snap.points[2].timestampMs)
        assertEquals(15_000L, snap.points[2].dtMs)
        assertEquals(base + 18_500L, snap.points[3].timestampMs)
        assertEquals(1_500L, snap.points[3].dtMs)
        assertEquals(base + 50_000L, snap.points[4].timestampMs)
        assertEquals(31_500L, snap.points[4].dtMs)
    }

    @Test
    fun `cumulative volume merges closed db session and live session without double counting`() {
        val now = 1_700_001_000_000L
        val liveStart = now - 60_000L
        val dbSamples = listOf(
            // Closed prior session inside 5m window -> included
            NetworkSamplePoint(
                sessionId = "old_closed",
                timestampMs = now - 180_000L,
                intervalStartMs = now - 240_000L,
                intervalEndMs = now - 180_000L,
                actualDurationMs = 60_000L,
                configuredIntervalSec = 60,
                downloadedBytes = 1_000_000L,
                uploadedBytes = 200_000L,
                transportType = TransportAttribution.WIFI,
                integrityStatus = SampleIntegrityStatus.VALID
            ),
            // Duplicate DB write from the active live session -> MUST be excluded
            NetworkSamplePoint(
                sessionId = "live_now",
                timestampMs = now - 30_000L,
                intervalStartMs = liveStart,
                intervalEndMs = now - 30_000L,
                actualDurationMs = 30_000L,
                configuredIntervalSec = 60,
                downloadedBytes = 999_999L,
                uploadedBytes = 111_111L,
                transportType = TransportAttribution.WIFI,
                integrityStatus = SampleIntegrityStatus.VALID
            )
        )
        val liveIntervals = listOf(
            validInterval(ts = now - 30_000L, dtMs = 30_000L, rx = 500_000L, tx = 50_000L),
            validInterval(ts = now, dtMs = 30_000L, rx = 300_000L, tx = 50_000L)
        )
        val snap5m = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = liveIntervals,
            historicalDbSamples = dbSamples,
            liveSessionId = "live_now",
            liveSessionStartMs = liveStart,
            range = CumulativeVolumeRange.FIVE_MIN,
            metric = CumulativeVolumeMetric.DOWNLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = now
        )
        // Expected: 1_000_000 (old_closed) + 500_000 + 300_000 (live) = 1_800_000 (no double-count of 999_999)
        assertEquals(1_800_000L, snap5m.totalBytes)

        // Current Session strictly excludes old_closed DB samples
        val snapSess = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = liveIntervals,
            historicalDbSamples = dbSamples,
            liveSessionId = "live_now",
            liveSessionStartMs = liveStart,
            range = CumulativeVolumeRange.CURRENT_SESSION,
            metric = CumulativeVolumeMetric.DOWNLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = now
        )
        assertEquals(800_000L, snapSess.totalBytes)
    }

    @Test
    fun `cumulative volume rolling ranges enforce zero baseline exclude pre-window bytes and prorate boundary bucket`() {
        val now = 1_700_090_000_000L
        val dbSamples = listOf(
            // Completely outside 5m window (older than 5m) -> excluded from 5m, included in 15m/1h/6h/24h
            NetworkSamplePoint(
                sessionId = "s_old",
                timestampMs = now - 600_000L,
                intervalStartMs = now - 660_000L,
                intervalEndMs = now - 600_000L,
                actualDurationMs = 60_000L,
                configuredIntervalSec = 60,
                downloadedBytes = 2_000_000L,
                uploadedBytes = 0L,
                transportType = TransportAttribution.WIFI,
                integrityStatus = SampleIntegrityStatus.VALID
            ),
            // Straddles 5m boundary (30s before, 30s inside) -> prorates half (500_000) into 5m
            NetworkSamplePoint(
                sessionId = "s_mid",
                timestampMs = now - 270_000L,
                intervalStartMs = now - 330_000L,
                intervalEndMs = now - 270_000L,
                actualDurationMs = 60_000L,
                configuredIntervalSec = 60,
                downloadedBytes = 1_000_000L,
                uploadedBytes = 0L,
                transportType = TransportAttribution.WIFI,
                integrityStatus = SampleIntegrityStatus.VALID
            ),
            // Entirely inside 24h window but older than 6h
            NetworkSamplePoint(
                sessionId = "s_12h",
                timestampMs = now - 43_200_000L,
                intervalStartMs = now - 43_260_000L,
                intervalEndMs = now - 43_200_000L,
                actualDurationMs = 60_000L,
                configuredIntervalSec = 60,
                downloadedBytes = 5_000_000L,
                uploadedBytes = 0L,
                transportType = TransportAttribution.WIFI,
                integrityStatus = SampleIntegrityStatus.VALID
            )
        )
        val liveIntervals = listOf(validInterval(ts = now - 10_000L, dtMs = 10_000L, rx = 100_000L))
        val liveStart = now - 30_000L

        fun snap(range: CumulativeVolumeRange) = AdvancedNetworkEngine.buildCumulativeVolumeSnapshot(
            liveIntervals = liveIntervals,
            historicalDbSamples = dbSamples,
            liveSessionId = "live",
            liveSessionStartMs = liveStart,
            range = range,
            metric = CumulativeVolumeMetric.DOWNLOAD,
            viewFilter = NetworkViewFilter.COMBINED,
            nowMs = now
        )

        val s5m = snap(CumulativeVolumeRange.FIVE_MIN)
        assertEquals(0L, s5m.points.first().cumulativeBytes)
        assertEquals(600_000L, s5m.totalBytes) // 500_000 prorated + 100_000 live

        val s15m = snap(CumulativeVolumeRange.FIFTEEN_MIN)
        assertEquals(0L, s15m.points.first().cumulativeBytes)
        assertEquals(3_100_000L, s15m.totalBytes) // 2M + 1M + 100k

        val s1h = snap(CumulativeVolumeRange.ONE_HOUR)
        assertEquals(3_100_000L, s1h.totalBytes)

        val s6h = snap(CumulativeVolumeRange.SIX_HOURS)
        assertEquals(3_100_000L, s6h.totalBytes)

        val s24h = snap(CumulativeVolumeRange.TWENTY_FOUR_HOURS)
        assertEquals(8_100_000L, s24h.totalBytes) // 5M + 2M + 1M + 100k

        val sCurr = snap(CumulativeVolumeRange.CURRENT_SESSION)
        assertEquals(100_000L, sCurr.totalBytes)
    }

    @Test
    fun `downsampleCumulativePoints preserves zero start exact final total and strict monotonicity`() {
        val base = 1_700_000_000_000L
        var running = 0L
        val raw = (0 until 400).map { idx ->
            val delta = if (idx == 0) 0L else (idx % 7) * 5_000L
            running += delta
            CumulativeVolumePoint(
                timestampMs = base + idx * 1_000L,
                cumulativeBytes = running,
                intervalDeltaBytes = delta,
                dtMs = if (idx == 0) 0L else 1_000L
            )
        }
        val ds = AdvancedNetworkEngine.downsampleCumulativePoints(raw, maxPoints = 60)
        assertTrue(ds.size <= 62)
        assertEquals(0L, ds.first().cumulativeBytes)
        assertEquals(running, ds.last().cumulativeBytes)
        for (i in 1 until ds.size) {
            assertTrue(ds[i].cumulativeBytes >= ds[i - 1].cumulativeBytes)
            assertTrue(ds[i].timestampMs >= ds[i - 1].timestampMs)
        }
    }

    @Test
    fun `computeClampedBadgeOffsetPx keeps badge strictly inside bounds at corners and edges`() {
        val containerW = 300f
        val containerH = 200f
        val badgeW = 90f
        val badgeH = 28f

        val topRight = AdvancedNetworkEngine.computeClampedBadgeOffsetPx(
            anchorX = 298f, anchorY = 2f,
            badgeWidth = badgeW, badgeHeight = badgeH,
            containerWidth = containerW, containerHeight = containerH
        )
        assertTrue(topRight.first in 4f..(containerW - badgeW - 4f))
        assertTrue(topRight.second in 4f..(containerH - badgeH - 4f))

        val bottomLeft = AdvancedNetworkEngine.computeClampedBadgeOffsetPx(
            anchorX = 2f, anchorY = 198f,
            badgeWidth = badgeW, badgeHeight = badgeH,
            containerWidth = containerW, containerHeight = containerH
        )
        assertTrue(bottomLeft.first in 4f..(containerW - badgeW - 4f))
        assertTrue(bottomLeft.second in 4f..(containerH - badgeH - 4f))

        val nearYAxis = AdvancedNetworkEngine.computeClampedBadgeOffsetPx(
            anchorX = 12f, anchorY = 100f,
            badgeWidth = badgeW, badgeHeight = badgeH,
            containerWidth = containerW, containerHeight = containerH
        )
        assertTrue(nearYAxis.first >= 4f)
        assertTrue(nearYAxis.first > 12f) // flipped to the right of anchor near left edge
    }

    @Test
    fun `updateSpeedAxisHysteresis expands rapidly retains on dip and steps down one interval after 16s`() {
        val t0 = 100_000L
        var state = AdvancedNetworkEngine.updateSpeedAxisHysteresis(
            previous = null,
            rawPeak = 4.0,
            nowMs = t0,
            unit = SpeedDisplayUnit.MBPS
        )
        val initialMax = state.heldMax
        assertTrue(initialMax >= 4.0)

        // Rapid expansion when approaching >= 90% of heldMax
        state = AdvancedNetworkEngine.updateSpeedAxisHysteresis(
            previous = state,
            rawPeak = initialMax * 0.95,
            nowMs = t0 + 1_000L,
            unit = SpeedDisplayUnit.MBPS
        )
        val expandedMax = state.heldMax
        assertTrue(expandedMax > initialMax)

        // Brief dip below 52% for only 10s (< 16s hold) -> MUST retain expandedMax
        state = AdvancedNetworkEngine.updateSpeedAxisHysteresis(
            previous = state,
            rawPeak = 1.0,
            nowMs = t0 + 2_000L,
            unit = SpeedDisplayUnit.MBPS
        )
        state = AdvancedNetworkEngine.updateSpeedAxisHysteresis(
            previous = state,
            rawPeak = 1.0,
            nowMs = t0 + 12_000L,
            unit = SpeedDisplayUnit.MBPS
        )
        assertEquals(expandedMax, state.heldMax, 1e-9)

        // Sustained low traffic reaching 16s hold -> steps down exactly ONE rounded interval
        val (expectedOneStep, _) = AdvancedNetworkEngine.stepDownAxisMaxOneStep(
            currentAxisMax = expandedMax,
            targetMinAxisMax = AdvancedNetworkEngine.computeSpeedAxisTicks(1.0 * 1.15, SpeedDisplayUnit.MBPS).first,
            unit = SpeedDisplayUnit.MBPS
        )
        state = AdvancedNetworkEngine.updateSpeedAxisHysteresis(
            previous = state,
            rawPeak = 1.0,
            nowMs = t0 + 18_500L,
            unit = SpeedDisplayUnit.MBPS
        )
        assertEquals(expectedOneStep, state.heldMax, 1e-9)
        assertTrue(state.heldMax < expandedMax)
        assertTrue(state.heldMax > 1.0)
    }

    @Test
    fun `computeMonotoneCubicSegments produces zero overshoot on step and spike curves`() {
        val xs = floatArrayOf(0f, 10f, 20f, 30f, 40f, 50f)
        val ys = floatArrayOf(100f, 100f, 10f, 10f, 90f, 90f)
        val segments = AdvancedNetworkEngine.computeMonotoneCubicSegments(xs, ys, minY = 0f, maxY = 100f)
        assertEquals(xs.size - 1, segments.size)

        for (i in segments.indices) {
            val seg = segments[i]
            val segMin = minOf(ys[i], ys[i + 1])
            val segMax = maxOf(ys[i], ys[i + 1])
            for (step in 0..20) {
                val y = AdvancedNetworkEngine.evaluateCubicBezierY(seg, step / 20f)
                assertTrue("Overshoot below segMin at seg $i: $y < $segMin", y >= segMin - 1e-3f)
                assertTrue("Overshoot above segMax at seg $i: $y > $segMax", y <= segMax + 1e-3f)
            }
        }
    }

    @Test
    fun `downsampleGraphPointsTimeAligned keeps historical epoch buckets stable when new sample arrives`() {
        val base = 1_700_000_000_000L
        val windowMs = 600_000L // 10m window -> epoch-aligned buckets
        val initial = (1..200).map { sec ->
            SpeedGraphPoint(
                timestampMs = base + sec * 1_000L,
                downloadBytesPerSec = (sec % 10) * 10_000.0,
                uploadBytesPerSec = 1_000.0
            )
        }
        val extended = initial + SpeedGraphPoint(
            timestampMs = base + 201_000L,
            downloadBytesPerSec = 500_000.0,
            uploadBytesPerSec = 50_000.0
        )
        val ds1 = AdvancedNetworkEngine.downsampleGraphPointsTimeAligned(initial, windowMs, maxPoints = 60)
        val ds2 = AdvancedNetworkEngine.downsampleGraphPointsTimeAligned(extended, windowMs, maxPoints = 60)

        // All completed historical buckets prior to the newest bucket remain identical
        val compareCount = minOf(ds1.size, ds2.size) - 1
        assertTrue(compareCount > 10)
        for (i in 0 until compareCount) {
            assertEquals(ds1[i].timestampMs, ds2[i].timestampMs)
            assertEquals(ds1[i].downloadBytesPerSec, ds2[i].downloadBytesPerSec, 1e-6)
        }
    }

    @Test
    fun `computeByteAxisTicks uses 1024-based binary units and formats cleanly`() {
        val (axisMaxMb, ticksMb) = AdvancedNetworkEngine.computeByteAxisTicks(
            peakBytes = 47L * 1_048_576L,
            stepCount = 4
        )
        assertTrue(axisMaxMb >= 47L * 1_048_576L)
        assertEquals(5, ticksMb.size)
        assertEquals(0L, ticksMb.last())
        assertEquals(axisMaxMb, ticksMb.first())

        assertEquals("0 B", AdvancedNetworkEngine.formatAxisBytes(0L))
        assertEquals("512 B", AdvancedNetworkEngine.formatAxisBytes(512L))
        assertEquals("10 KB", AdvancedNetworkEngine.formatAxisBytes(10L * 1024L))
        assertEquals("10 MB", AdvancedNetworkEngine.formatAxisBytes(10L * 1_048_576L))
        assertEquals("10.5 MB", AdvancedNetworkEngine.formatAxisBytes((10.5 * 1_048_576.0).toLong()))
        assertEquals("1.5 GB", AdvancedNetworkEngine.formatAxisBytes((1.5 * 1_073_741_824.0).toLong()))
    }
}


