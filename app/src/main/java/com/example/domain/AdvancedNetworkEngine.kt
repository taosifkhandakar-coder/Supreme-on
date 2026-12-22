package com.example.domain

import java.util.Locale
import kotlin.math.abs

enum class SpeedDisplayUnit(val key: String, val label: String) {
    MBPS("MBPS", "Mbps"),
    MB_PER_SEC("MB_PER_SEC", "MB/s");

    companion object {
        fun fromKey(key: String?): SpeedDisplayUnit =
            entries.firstOrNull { it.key == key } ?: MBPS
    }
}

enum class SignalQualityRating(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    WEAK("Weak"),
    UNAVAILABLE("Unavailable")
}

enum class AppNetworkTransportFilter(val label: String) {
    ALL("All"),
    MOBILE("Mobile Data"),
    WIFI("Wi-Fi")
}

enum class AppNetworkSortBy(val label: String) {
    TOTAL("Total Data"),
    MOBILE("Mobile Data"),
    WIFI("Wi-Fi Data"),
    DOWNLOAD("Download"),
    UPLOAD("Upload")
}

data class TrafficCounterSample(
    val timestampMs: Long,
    val totalRxBytes: Long,
    val totalTxBytes: Long,
    val connectionKey: String,
    val transportType: TransportAttribution? = null,
    val integrityStatus: SampleIntegrityStatus = SampleIntegrityStatus.VALID,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null
)

data class SpeedDeltaInterval(
    val timestampMs: Long,
    val dtMs: Long,
    val rxDeltaBytes: Long,
    val txDeltaBytes: Long,
    val rxBytesPerSec: Double,
    val txBytesPerSec: Double,
    val transportType: TransportAttribution = TransportAttribution.WIFI,
    val integrityStatus: SampleIntegrityStatus = SampleIntegrityStatus.VALID,
    val wifiRxDeltaBytes: Long? = null,
    val wifiTxDeltaBytes: Long? = null,
    val mobileRxDeltaBytes: Long? = null,
    val mobileTxDeltaBytes: Long? = null
)

data class SpeedGraphPoint(
    val timestampMs: Long,
    val downloadBytesPerSec: Double,
    val uploadBytesPerSec: Double,
    val transportType: TransportAttribution = TransportAttribution.WIFI,
    val breakBefore: Boolean = false
)

data class SpeedIntervalRecord(
    val intervalIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val elapsedDurationMs: Long,
    val isActiveCurrent: Boolean,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val avgDownloadBytesPerSec: Double,
    val avgUploadBytesPerSec: Double,
    val transportType: TransportAttribution = TransportAttribution.WIFI,
    val integrityStatus: SampleIntegrityStatus = SampleIntegrityStatus.VALID,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val isInitialBucket: Boolean = false,
    val bucketLabel: String? = null
) {
    val combinedBytes: Long get() = downloadedBytes + uploadedBytes
    val avgCombinedBytesPerSec: Double get() = avgDownloadBytesPerSec + avgUploadBytesPerSec
}

data class RollingSpeedSnapshot(
    val enabled: Boolean = false,
    val intervalSec: Int = 10,
    val sessionStartMs: Long = 0L,
    val collectedDurationMs: Long = 0L,
    val effectiveWindowMs: Long = 0L,
    val isWarmUp: Boolean = true,
    val trafficStatsSupported: Boolean = true,
    val viewFilter: NetworkViewFilter = NetworkViewFilter.COMBINED,
    val connectionState: NetworkConnectionState = NetworkConnectionState.STOPPED,
    val isSpeedStale: Boolean = false,
    val avgDownloadBytesPerSec: Double = 0.0,
    val avgUploadBytesPerSec: Double = 0.0,
    val avgCombinedBytesPerSec: Double = 0.0,
    val instDownloadBytesPerSec: Double = 0.0,
    val instUploadBytesPerSec: Double = 0.0,
    val instCombinedBytesPerSec: Double = 0.0,
    val totalDownloadedBytes: Long = 0L,
    val totalUploadedBytes: Long = 0L,
    val totalCombinedBytes: Long = 0L,
    val ambiguousSampleCount: Int = 0,
    val unavailableSampleCount: Int = 0,
    val graphPoints: List<SpeedGraphPoint> = emptyList(),
    val sparklinePoints: List<SpeedGraphPoint> = emptyList(),
    val intervalHistory: List<SpeedIntervalRecord> = emptyList(),
    val sessionDownloadedBytes: Long = 0L,
    val sessionUploadedBytes: Long = 0L,
    val sessionCombinedBytes: Long = 0L,
    val sessionWifiBytes: Long = 0L,
    val sessionMobileBytes: Long = 0L,
    val sessionPeakDownloadBytesPerSec: Double = 0.0,
    val sessionPeakUploadBytesPerSec: Double = 0.0,
    val lastSampleEpochMs: Long = 0L
)

/**
 * Shared precomputed live metering presentation model computed ONCE per sample tick/unit change
 * so overview tiles, live speed chart, interval bar chart, and overlays never duplicate conversions
 * or peak scans independently.
 */
data class LiveMeterPresentationState(
    val speed: RollingSpeedSnapshot = RollingSpeedSnapshot(enabled = false),
    val unit: SpeedDisplayUnit = SpeedDisplayUnit.MBPS,
    val graphDownValues: List<Double> = emptyList(),
    val graphUpValues: List<Double> = emptyList(),
    val peakDownIdx: Int = -1,
    val peakDownVal: Double = 0.0,
    val peakUpVal: Double = 0.0,
    val graphRawPeak: Double = 0.0,
    val chartIntervals: List<SpeedIntervalRecord> = emptyList(),
    val latestFourIntervals: List<SpeedIntervalRecord> = emptyList(),
    val intervalDownSpeeds: List<Double> = emptyList(),
    val intervalUpSpeeds: List<Double> = emptyList(),
    val intervalRawPeak: Double = 0.0,
    val latestTimestampMs: Long = 0L,
    val formattedAvgDown: String = "0.00 Mbps",
    val formattedAvgUp: String = "0.00 Mbps",
    val formattedAvgCombined: String = "0.00 Mbps",
    val formattedInstDown: String = "0.00 Mbps",
    val formattedInstUp: String = "0.00 Mbps"
) {
    companion object {
        fun fromSnapshot(
            speed: RollingSpeedSnapshot,
            unit: SpeedDisplayUnit
        ): LiveMeterPresentationState {
            val pts = speed.graphPoints
            val downVals = ArrayList<Double>(pts.size)
            val upVals = ArrayList<Double>(pts.size)
            var peakDownIdx = -1
            var peakDownVal = 0.0
            var peakUpVal = 0.0
            for (i in pts.indices) {
                val p = pts[i]
                val dv = AdvancedNetworkEngine.convertSpeed(p.downloadBytesPerSec, unit)
                val uv = AdvancedNetworkEngine.convertSpeed(p.uploadBytesPerSec, unit)
                downVals.add(dv)
                upVals.add(uv)
                if (peakDownIdx < 0 || dv > peakDownVal) {
                    peakDownVal = dv
                    peakDownIdx = i
                }
                if (uv > peakUpVal) {
                    peakUpVal = uv
                }
            }
            val graphRawPeak = maxOf(peakDownVal, peakUpVal)

            val allIntervals = speed.intervalHistory
            val chartIntervals = if (allIntervals.size > 30) allIntervals.takeLast(30) else allIntervals
            val latestFour = if (allIntervals.size > 4) allIntervals.takeLast(4).asReversed() else allIntervals.asReversed()
            val intDown = ArrayList<Double>(chartIntervals.size)
            val intUp = ArrayList<Double>(chartIntervals.size)
            var intPeak = 0.0
            for (rec in chartIntervals) {
                val dv = AdvancedNetworkEngine.convertSpeed(rec.avgDownloadBytesPerSec, unit)
                val uv = AdvancedNetworkEngine.convertSpeed(rec.avgUploadBytesPerSec, unit)
                intDown.add(dv)
                intUp.add(uv)
                if (dv > intPeak) intPeak = dv
                if (uv > intPeak) intPeak = uv
            }

            val latestTs = maxOf(
                speed.lastSampleEpochMs,
                pts.lastOrNull()?.timestampMs ?: 0L,
                chartIntervals.lastOrNull()?.endMs ?: 0L
            )

            return LiveMeterPresentationState(
                speed = speed,
                unit = unit,
                graphDownValues = downVals,
                graphUpValues = upVals,
                peakDownIdx = peakDownIdx,
                peakDownVal = peakDownVal,
                peakUpVal = peakUpVal,
                graphRawPeak = graphRawPeak,
                chartIntervals = chartIntervals,
                latestFourIntervals = latestFour,
                intervalDownSpeeds = intDown,
                intervalUpSpeeds = intUp,
                intervalRawPeak = intPeak,
                latestTimestampMs = latestTs,
                formattedAvgDown = AdvancedNetworkEngine.formatSpeed(speed.avgDownloadBytesPerSec, unit),
                formattedAvgUp = AdvancedNetworkEngine.formatSpeed(speed.avgUploadBytesPerSec, unit),
                formattedAvgCombined = AdvancedNetworkEngine.formatSpeed(speed.avgCombinedBytesPerSec, unit),
                formattedInstDown = AdvancedNetworkEngine.formatSpeed(speed.instDownloadBytesPerSec, unit),
                formattedInstUp = AdvancedNetworkEngine.formatSpeed(speed.instUploadBytesPerSec, unit)
            )
        }
    }
}

data class WifiSignalSnapshot(
    val connected: Boolean = false,
    val ssid: String? = null,
    val rssiDbm: Int? = null,
    val signalBars: Int = 0, // 0..4
    val quality: SignalQualityRating = SignalQualityRating.UNAVAILABLE,
    val frequencyMhz: Int? = null,
    val bandLabel: String? = null,
    val rxLinkSpeedMbps: Int? = null,
    val txLinkSpeedMbps: Int? = null,
    val linkSpeedMbps: Int? = null,
    val ssidMissingReason: String? = null
)

data class CellularSignalSnapshot(
    val connected: Boolean = false,
    val isActiveDefaultNetwork: Boolean = false,
    val networkTechnology: String = "Unavailable",
    val signalDbm: Int? = null,
    val signalBars: Int = 0, // 0..4
    val quality: SignalQualityRating = SignalQualityRating.UNAVAILABLE,
    val rsrpDbm: Int? = null,
    val rsrqDb: Int? = null,
    val sinrDb: Int? = null,
    val nrSsRsrpDbm: Int? = null,
    val nrSsRsrqDb: Int? = null,
    val nrSsSinrDb: Int? = null,
    val nrCsiRsrpDbm: Int? = null,
    val nrCsiRsrqDb: Int? = null,
    val nrCsiSinrDb: Int? = null,
    val carrierName: String? = null,
    val detailNote: String? = null
)

data class LiveSignalSnapshot(
    val enabled: Boolean = false,
    val activeConnectionType: String = "Offline",
    val isConnected: Boolean = false,
    val isMetered: Boolean = false,
    val wifi: WifiSignalSnapshot = WifiSignalSnapshot(),
    val cellular: CellularSignalSnapshot = CellularSignalSnapshot(),
    val lastUpdatedEpochMs: Long = 0L
)

data class RawUidNetworkUsage(
    val uid: Int,
    val primaryPackageName: String,
    val sharedPackages: List<String>,
    val appName: String,
    val isSystemApp: Boolean,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long
)

data class AppNetworkAnalyticsItem(
    val uid: Int,
    val primaryPackageName: String,
    val sharedPackages: List<String>,
    val appName: String,
    val isSystemApp: Boolean,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long,
    val pctOfDeviceTotal: Double,
    val pctOfDeviceMobile: Double,
    val pctOfDeviceWifi: Double,
    val pctOfDeviceDownload: Double,
    val pctOfDeviceUpload: Double,
    val activeMetricSharePct: Double
) {
    val wifiTotalBytes: Long get() = wifiRxBytes + wifiTxBytes
    val mobileTotalBytes: Long get() = mobileRxBytes + mobileTxBytes
    val downloadTotalBytes: Long get() = wifiRxBytes + mobileRxBytes
    val uploadTotalBytes: Long get() = wifiTxBytes + mobileTxBytes
    val combinedTotalBytes: Long get() = wifiTotalBytes + mobileTotalBytes
}

data class AppNetworkAnalyticsBundle(
    val items: List<AppNetworkAnalyticsItem> = emptyList(),
    val totalWifiRxBytes: Long = 0L,
    val totalWifiTxBytes: Long = 0L,
    val totalMobileRxBytes: Long = 0L,
    val totalMobileTxBytes: Long = 0L,
    val filterDenominatorBytes: Long = 0L,
    val sortMetricDenominatorBytes: Long = 0L
) {
    val totalWifiBytes: Long get() = totalWifiRxBytes + totalWifiTxBytes
    val totalMobileBytes: Long get() = totalMobileRxBytes + totalMobileTxBytes
    val totalDownloadBytes: Long get() = totalWifiRxBytes + totalMobileRxBytes
    val totalUploadBytes: Long get() = totalWifiTxBytes + totalMobileTxBytes
    val totalCombinedBytes: Long get() = totalWifiBytes + totalMobileBytes
}

data class AppNetworkBucketPoint(
    val startMs: Long,
    val endMs: Long,
    val label: String,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long
) {
    val wifiTotalBytes: Long get() = wifiRxBytes + wifiTxBytes
    val mobileTotalBytes: Long get() = mobileRxBytes + mobileTxBytes
    val downloadTotalBytes: Long get() = wifiRxBytes + mobileRxBytes
    val uploadTotalBytes: Long get() = wifiTxBytes + mobileTxBytes
    val combinedTotalBytes: Long get() = wifiTotalBytes + mobileTotalBytes
}

data class UidNetworkBaseline(
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long
)

/**
 * Pure domain rolling speed accumulator & network signal / app analytics math engine.
 * Keeps up to 24 hours (86,405 seconds) of delta intervals in memory so interval changes (1..3600s),
 * cumulative volume curves, and interval sampling history recalculate over the collected live session cleanly.
 */
class RollingSpeedBuffer(
    private val maxRetentionMs: Long = 86_405_000L
) {
    private val intervals = ArrayDeque<SpeedDeltaInterval>()
    private var previousSample: TrafficCounterSample? = null
    private var sessionStartMs: Long = 0L

    // Cumulative session counters & peaks across the entire monitoring session (not capped by rolling window)
    private var sessionTotalRxBytes: Long = 0L
    private var sessionTotalTxBytes: Long = 0L
    private var sessionWifiRxBytes: Long = 0L
    private var sessionWifiTxBytes: Long = 0L
    private var sessionMobileRxBytes: Long = 0L
    private var sessionMobileTxBytes: Long = 0L
    private var peakDownCombinedBps: Double = 0.0
    private var peakUpCombinedBps: Double = 0.0
    private var peakDownWifiBps: Double = 0.0
    private var peakUpWifiBps: Double = 0.0
    private var peakDownMobileBps: Double = 0.0
    private var peakUpMobileBps: Double = 0.0

    @Synchronized
    fun reset() {
        intervals.clear()
        previousSample = null
        sessionStartMs = 0L
        sessionTotalRxBytes = 0L
        sessionTotalTxBytes = 0L
        sessionWifiRxBytes = 0L
        sessionWifiTxBytes = 0L
        sessionMobileRxBytes = 0L
        sessionMobileTxBytes = 0L
        peakDownCombinedBps = 0.0
        peakUpCombinedBps = 0.0
        peakDownWifiBps = 0.0
        peakUpWifiBps = 0.0
        peakDownMobileBps = 0.0
        peakUpMobileBps = 0.0
    }

    @Synchronized
    fun setSessionStartAnchor(startMs: Long) {
        if (startMs > 0L) {
            sessionStartMs = startMs
        }
    }

    @Synchronized
    fun getSessionStartMs(): Long = sessionStartMs

    @Synchronized
    fun getSessionMobileBytes(): Long = sessionMobileRxBytes + sessionMobileTxBytes

    @Synchronized
    fun getSessionWifiBytes(): Long = sessionWifiRxBytes + sessionWifiTxBytes

    @Synchronized
    fun getIntervalsSnapshot(): List<SpeedDeltaInterval> = intervals.toList()

    @Synchronized
    fun seedSessionAnchorAndIntervals(
        anchorStartMs: Long,
        restoredIntervals: List<SpeedDeltaInterval>
    ) {
        reset()
        sessionStartMs = anchorStartMs
        val cutoff = System.currentTimeMillis() - maxRetentionMs
        for (item in restoredIntervals.sortedBy { it.timestampMs }) {
            accumulateSessionMetrics(item)
            if (item.timestampMs >= cutoff) {
                intervals.addLast(item)
            }
        }
    }

    private fun accumulateSessionMetrics(item: SpeedDeltaInterval) {
        if (item.integrityStatus != SampleIntegrityStatus.VALID) return
        val dtSec = (item.dtMs.coerceAtLeast(1L)) / 1000.0
        when (item.transportType) {
            TransportAttribution.WIFI -> {
                val rx = item.wifiRxDeltaBytes ?: item.rxDeltaBytes
                val tx = item.wifiTxDeltaBytes ?: item.txDeltaBytes
                sessionWifiRxBytes += rx
                sessionWifiTxBytes += tx
                sessionTotalRxBytes += item.rxDeltaBytes
                sessionTotalTxBytes += item.txDeltaBytes
                peakDownWifiBps = maxOf(peakDownWifiBps, rx / dtSec)
                peakUpWifiBps = maxOf(peakUpWifiBps, tx / dtSec)
                peakDownCombinedBps = maxOf(peakDownCombinedBps, item.rxDeltaBytes / dtSec)
                peakUpCombinedBps = maxOf(peakUpCombinedBps, item.txDeltaBytes / dtSec)
            }
            TransportAttribution.MOBILE -> {
                val rx = item.mobileRxDeltaBytes ?: item.rxDeltaBytes
                val tx = item.mobileTxDeltaBytes ?: item.txDeltaBytes
                sessionMobileRxBytes += rx
                sessionMobileTxBytes += tx
                sessionTotalRxBytes += item.rxDeltaBytes
                sessionTotalTxBytes += item.txDeltaBytes
                peakDownMobileBps = maxOf(peakDownMobileBps, rx / dtSec)
                peakUpMobileBps = maxOf(peakUpMobileBps, tx / dtSec)
                peakDownCombinedBps = maxOf(peakDownCombinedBps, item.rxDeltaBytes / dtSec)
                peakUpCombinedBps = maxOf(peakUpCombinedBps, item.txDeltaBytes / dtSec)
            }
            TransportAttribution.BOTH -> {
                val wRx = item.wifiRxDeltaBytes ?: 0L
                val wTx = item.wifiTxDeltaBytes ?: 0L
                val mRx = item.mobileRxDeltaBytes ?: 0L
                val mTx = item.mobileTxDeltaBytes ?: 0L
                sessionWifiRxBytes += wRx
                sessionWifiTxBytes += wTx
                sessionMobileRxBytes += mRx
                sessionMobileTxBytes += mTx
                sessionTotalRxBytes += item.rxDeltaBytes
                sessionTotalTxBytes += item.txDeltaBytes
                if (item.wifiRxDeltaBytes != null && item.wifiTxDeltaBytes != null) {
                    peakDownWifiBps = maxOf(peakDownWifiBps, wRx / dtSec)
                    peakUpWifiBps = maxOf(peakUpWifiBps, wTx / dtSec)
                }
                if (item.mobileRxDeltaBytes != null && item.mobileTxDeltaBytes != null) {
                    peakDownMobileBps = maxOf(peakDownMobileBps, mRx / dtSec)
                    peakUpMobileBps = maxOf(peakUpMobileBps, mTx / dtSec)
                }
                peakDownCombinedBps = maxOf(peakDownCombinedBps, item.rxDeltaBytes / dtSec)
                peakUpCombinedBps = maxOf(peakUpCombinedBps, item.txDeltaBytes / dtSec)
            }
            else -> Unit
        }
    }

    private fun inferTransport(sample: TrafficCounterSample): TransportAttribution {
        sample.transportType?.let { return it }
        val key = sample.connectionKey.uppercase(Locale.US)
        return when {
            key.startsWith("WIFI") -> TransportAttribution.WIFI
            key.startsWith("MOBILE") -> TransportAttribution.MOBILE
            key.startsWith("AMBIGUOUS") -> TransportAttribution.AMBIGUOUS
            key.startsWith("OFFLINE") || key.startsWith("NO INTERNET") -> TransportAttribution.UNAVAILABLE
            else -> TransportAttribution.WIFI
        }
    }

    @Synchronized
    fun recordSample(sample: TrafficCounterSample): Boolean {
        if (sample.totalRxBytes < 0L || sample.totalTxBytes < 0L) {
            return false
        }
        val prev = previousSample
        if (prev == null) {
            previousSample = sample
            if (sessionStartMs <= 0L) {
                sessionStartMs = sample.timestampMs
            }
            return true
        }
        val dtMs = sample.timestampMs - prev.timestampMs
        if (dtMs <= 0L) {
            return true
        }

        val resolvedTransport = inferTransport(sample)
        val prevTransport = inferTransport(prev)
        val transportChanged = prevTransport != resolvedTransport &&
            prevTransport != TransportAttribution.UNAVAILABLE &&
            resolvedTransport != TransportAttribution.UNAVAILABLE &&
            prevTransport != TransportAttribution.AMBIGUOUS &&
            resolvedTransport != TransportAttribution.AMBIGUOUS &&
            !(prevTransport == TransportAttribution.BOTH && (resolvedTransport == TransportAttribution.WIFI || resolvedTransport == TransportAttribution.MOBILE)) &&
            !(resolvedTransport == TransportAttribution.BOTH && (prevTransport == TransportAttribution.WIFI || prevTransport == TransportAttribution.MOBILE))
        val counterReset = sample.totalRxBytes < prev.totalRxBytes || sample.totalTxBytes < prev.totalTxBytes
        val largeGap = dtMs > 15_000L

        val effectiveIntegrity = when {
            sample.integrityStatus != SampleIntegrityStatus.VALID -> sample.integrityStatus
            resolvedTransport == TransportAttribution.AMBIGUOUS -> SampleIntegrityStatus.AMBIGUOUS
            resolvedTransport == TransportAttribution.UNAVAILABLE -> SampleIntegrityStatus.UNAVAILABLE
            counterReset -> SampleIntegrityStatus.COUNTER_RESET
            transportChanged -> SampleIntegrityStatus.INTERFACE_CHANGE
            largeGap -> SampleIntegrityStatus.DISCONTINUITY
            else -> SampleIntegrityStatus.VALID
        }

        val (rxDelta, txDelta) = if (
            transportChanged || counterReset || largeGap ||
            resolvedTransport == TransportAttribution.AMBIGUOUS ||
            resolvedTransport == TransportAttribution.UNAVAILABLE ||
            effectiveIntegrity != SampleIntegrityStatus.VALID
        ) {
            0L to 0L
        } else {
            (sample.totalRxBytes - prev.totalRxBytes).coerceAtLeast(0L) to
                (sample.totalTxBytes - prev.totalTxBytes).coerceAtLeast(0L)
        }

        val decomposedMobRx = if (sample.mobileRxBytes != null && prev.mobileRxBytes != null && sample.mobileRxBytes >= prev.mobileRxBytes) {
            (sample.mobileRxBytes - prev.mobileRxBytes).coerceIn(0L, rxDelta)
        } else null
        val decomposedMobTx = if (sample.mobileTxBytes != null && prev.mobileTxBytes != null && sample.mobileTxBytes >= prev.mobileTxBytes) {
            (sample.mobileTxBytes - prev.mobileTxBytes).coerceIn(0L, txDelta)
        } else null

        var wifiRxDelta: Long? = null
        var wifiTxDelta: Long? = null
        var mobileRxDelta: Long? = null
        var mobileTxDelta: Long? = null
        if (effectiveIntegrity == SampleIntegrityStatus.VALID) {
            when (resolvedTransport) {
                TransportAttribution.WIFI -> {
                    wifiRxDelta = rxDelta
                    wifiTxDelta = txDelta
                }
                TransportAttribution.MOBILE -> {
                    mobileRxDelta = rxDelta
                    mobileTxDelta = txDelta
                }
                TransportAttribution.BOTH -> {
                    val mRx = decomposedMobRx ?: sample.mobileRxBytes?.coerceIn(0L, rxDelta) ?: 0L
                    val mTx = decomposedMobTx ?: sample.mobileTxBytes?.coerceIn(0L, txDelta) ?: 0L
                    mobileRxDelta = mRx
                    mobileTxDelta = mTx
                    wifiRxDelta = (rxDelta - mRx).coerceAtLeast(0L)
                    wifiTxDelta = (txDelta - mTx).coerceAtLeast(0L)
                }
                else -> Unit
            }
        }

        val dtSec = dtMs / 1000.0
        val newDelta = SpeedDeltaInterval(
            timestampMs = sample.timestampMs,
            dtMs = dtMs,
            rxDeltaBytes = rxDelta,
            txDeltaBytes = txDelta,
            rxBytesPerSec = rxDelta / dtSec,
            txBytesPerSec = txDelta / dtSec,
            transportType = resolvedTransport,
            integrityStatus = effectiveIntegrity,
            wifiRxDeltaBytes = wifiRxDelta,
            wifiTxDeltaBytes = wifiTxDelta,
            mobileRxDeltaBytes = mobileRxDelta,
            mobileTxDeltaBytes = mobileTxDelta
        )
        intervals.addLast(newDelta)
        accumulateSessionMetrics(newDelta)
        previousSample = sample
        pruneOlderThan(sample.timestampMs - maxRetentionMs)
        return true
    }

    private fun isDeltaConfirmedForFilter(delta: SpeedDeltaInterval, filter: NetworkViewFilter): Boolean {
        if (delta.integrityStatus != SampleIntegrityStatus.VALID) return false
        return when (filter) {
            NetworkViewFilter.COMBINED -> delta.transportType == TransportAttribution.WIFI ||
                delta.transportType == TransportAttribution.MOBILE ||
                delta.transportType == TransportAttribution.BOTH
            NetworkViewFilter.WIFI -> delta.transportType == TransportAttribution.WIFI ||
                (delta.transportType == TransportAttribution.BOTH && delta.wifiRxDeltaBytes != null && delta.wifiTxDeltaBytes != null)
            NetworkViewFilter.MOBILE -> delta.transportType == TransportAttribution.MOBILE ||
                (delta.transportType == TransportAttribution.BOTH && delta.mobileRxDeltaBytes != null && delta.mobileTxDeltaBytes != null)
        }
    }

    private fun deltaBytesForFilter(delta: SpeedDeltaInterval, filter: NetworkViewFilter): Pair<Long, Long> {
        if (!isDeltaConfirmedForFilter(delta, filter)) return 0L to 0L
        return when (filter) {
            NetworkViewFilter.COMBINED -> delta.rxDeltaBytes to delta.txDeltaBytes
            NetworkViewFilter.WIFI -> (delta.wifiRxDeltaBytes ?: delta.rxDeltaBytes) to (delta.wifiTxDeltaBytes ?: delta.txDeltaBytes)
            NetworkViewFilter.MOBILE -> (delta.mobileRxDeltaBytes ?: delta.rxDeltaBytes) to (delta.mobileTxDeltaBytes ?: delta.txDeltaBytes)
        }
    }

    @Synchronized
    fun computeSnapshot(
        intervalSec: Int,
        nowMs: Long = previousSample?.timestampMs ?: System.currentTimeMillis(),
        enabled: Boolean = true,
        trafficStatsSupported: Boolean = true,
        viewFilter: NetworkViewFilter = NetworkViewFilter.COMBINED,
        alignToWallClockMinutes: Boolean = false,
        connectionState: NetworkConnectionState = if (enabled) NetworkConnectionState.WIFI_ACTIVE else NetworkConnectionState.STOPPED,
        forceStale: Boolean = false
    ): RollingSpeedSnapshot {
        val clampedSec = intervalSec.coerceIn(1, 3600)
        if (!enabled) {
            return RollingSpeedSnapshot(
                enabled = false,
                intervalSec = clampedSec,
                viewFilter = viewFilter,
                connectionState = NetworkConnectionState.STOPPED,
                isSpeedStale = true,
                sessionWifiBytes = sessionWifiRxBytes + sessionWifiTxBytes,
                sessionMobileBytes = sessionMobileRxBytes + sessionMobileTxBytes
            )
        }
        val windowDurationMs = clampedSec * 1000L
        val windowStartMs = nowMs - windowDurationMs

        val inWindowAll = intervals.filter { it.timestampMs > windowStartMs && it.timestampMs <= nowMs }
        val inWindowConfirmed = inWindowAll.filter { isDeltaConfirmedForFilter(it, viewFilter) }

        val collectedSpanMs = if (sessionStartMs > 0L && nowMs > sessionStartMs) {
            (nowMs - sessionStartMs).coerceAtMost(windowDurationMs)
        } else 0L

        val confirmedInWindowDtMs = inWindowConfirmed.sumOf { it.dtMs }
        // Exact confirmed duration in the active window (disconnected/unconfirmed ticks never dilute speeds)
        val effectiveWindowMs = if (inWindowConfirmed.isNotEmpty()) {
            confirmedInWindowDtMs.coerceIn(1000L, windowDurationMs)
        } else {
            0L
        }
        val effectiveSec = effectiveWindowMs / 1000.0

        var totalDown = 0L
        var totalUp = 0L
        for (d in inWindowConfirmed) {
            val (rx, tx) = deltaBytesForFilter(d, viewFilter)
            totalDown += rx
            totalUp += tx
        }
        val totalCombined = totalDown + totalUp

        val avgDown = if (effectiveSec > 0.0) totalDown / effectiveSec else 0.0
        val avgUp = if (effectiveSec > 0.0) totalUp / effectiveSec else 0.0
        val avgCombined = avgDown + avgUp

        val latest = inWindowConfirmed.lastOrNull() ?: intervals.lastOrNull { isDeltaConfirmedForFilter(it, viewFilter) }
        val isFresh = latest != null && (nowMs - latest.timestampMs) <= 5_000L
        val (instDown, instUp) = if (isFresh && latest != null) {
            val (lrx, ltx) = deltaBytesForFilter(latest, viewFilter)
            val lSec = (latest.dtMs.coerceAtLeast(1L)) / 1000.0
            (lrx / lSec) to (ltx / lSec)
        } else 0.0 to 0.0

        val graphWindowMs = maxOf(windowDurationMs, 30_000L)
        val graphWindowStartMs = nowMs - graphWindowMs
        val graphConfirmed = intervals.filter {
            it.timestampMs > graphWindowStartMs && it.timestampMs <= nowMs && isDeltaConfirmedForFilter(it, viewFilter)
        }
        val rawPoints = graphConfirmed.mapIndexed { idx, d ->
            val prev = if (idx > 0) graphConfirmed[idx - 1] else null
            val (drx, dtx) = deltaBytesForFilter(d, viewFilter)
            val dSec = (d.dtMs.coerceAtLeast(1L)) / 1000.0
            val breakBefore = prev != null && ((d.timestampMs - d.dtMs) - prev.timestampMs > 5_000L || d.transportType != prev.transportType)
            SpeedGraphPoint(
                timestampMs = d.timestampMs,
                downloadBytesPerSec = drx / dSec,
                uploadBytesPerSec = dtx / dSec,
                transportType = d.transportType,
                breakBefore = breakBefore
            )
        }
        val downsampledPoints = AdvancedNetworkEngine.downsampleGraphPointsTimeAligned(
            points = rawPoints,
            windowMs = graphWindowMs,
            maxPoints = 90
        )
        val sparkStartMs = nowMs - 60_000L
        val sparkRaw = if (graphWindowStartMs <= sparkStartMs) {
            rawPoints.filter { it.timestampMs > sparkStartMs }
        } else {
            val sparkConfirmed = intervals.filter {
                it.timestampMs > sparkStartMs && it.timestampMs <= nowMs && isDeltaConfirmedForFilter(it, viewFilter)
            }
            sparkConfirmed.mapIndexed { idx, d ->
                val prev = if (idx > 0) sparkConfirmed[idx - 1] else null
                val (drx, dtx) = deltaBytesForFilter(d, viewFilter)
                val dSec = (d.dtMs.coerceAtLeast(1L)) / 1000.0
                val breakBefore = prev != null && ((d.timestampMs - d.dtMs) - prev.timestampMs > 5_000L || d.transportType != prev.transportType)
                SpeedGraphPoint(
                    timestampMs = d.timestampMs,
                    downloadBytesPerSec = drx / dSec,
                    uploadBytesPerSec = dtx / dSec,
                    transportType = d.transportType,
                    breakBefore = breakBefore
                )
            }
        }
        val sparklinePoints = AdvancedNetworkEngine.downsampleGraphPointsTimeAligned(
            points = sparkRaw,
            windowMs = 60_000L,
            maxPoints = 45
        )
        val isWarmUp = collectedSpanMs + 250L < windowDurationMs

        val ambigCount = inWindowAll.count {
            it.transportType == TransportAttribution.AMBIGUOUS || it.integrityStatus == SampleIntegrityStatus.AMBIGUOUS
        }
        val unavailCount = inWindowAll.count {
            it.transportType == TransportAttribution.UNAVAILABLE || it.integrityStatus == SampleIntegrityStatus.UNAVAILABLE
        }

        val intervalHistory: List<SpeedIntervalRecord> = if (sessionStartMs > 0L && nowMs >= sessionStartMs) {
            val useInitialMinuteAlignment = alignToWallClockMinutes &&
                clampedSec >= 60 &&
                (clampedSec % 60 == 0) &&
                (sessionStartMs % 60_000L != 0L)
            val firstBoundaryMs = if (useInitialMinuteAlignment) {
                NetworkSessionLifecycleEngine.nextMinuteBoundaryMs(sessionStartMs)
            } else {
                sessionStartMs
            }

            val (totalIntervals, startIdx) = if (!useInitialMinuteAlignment) {
                val sessionElapsedMs = (nowMs - sessionStartMs).coerceAtLeast(0L)
                val total = if (sessionElapsedMs == 0L) {
                    1
                } else {
                    (((sessionElapsedMs - 1L) / windowDurationMs) + 1L).toInt().coerceAtLeast(1)
                }
                total to (total - 720).coerceAtLeast(0)
            } else {
                val postFirstMs = (nowMs - firstBoundaryMs).coerceAtLeast(0L)
                val postBuckets = if (nowMs < firstBoundaryMs) {
                    0
                } else if (postFirstMs == 0L) {
                    1
                } else {
                    (((postFirstMs - 1L) / windowDurationMs) + 1L).toInt().coerceAtLeast(1)
                }
                val total = 1 + postBuckets
                total to (total - 720).coerceAtLeast(0)
            }

            val bucketCount = totalIntervals - startIdx
            val bucketRx = LongArray(bucketCount)
            val bucketTx = LongArray(bucketCount)
            val bucketDt = LongArray(bucketCount)
            val bucketConfirmedDt = LongArray(bucketCount)
            val bucketWifiRx = LongArray(bucketCount)
            val bucketWifiTx = LongArray(bucketCount)
            val bucketMobRx = LongArray(bucketCount)
            val bucketMobTx = LongArray(bucketCount)
            val bucketWifiCount = IntArray(bucketCount)
            val bucketMobCount = IntArray(bucketCount)
            val bucketAmbigCount = IntArray(bucketCount)
            val bucketUnavailCount = IntArray(bucketCount)
            val bucketDiscontCount = IntArray(bucketCount)

            for (sampleDelta in intervals) {
                if (sampleDelta.timestampMs <= sessionStartMs || sampleDelta.timestampMs > nowMs) continue
                val bucketIndex = if (!useInitialMinuteAlignment) {
                    ((sampleDelta.timestampMs - 1L - sessionStartMs) / windowDurationMs).toInt()
                } else {
                    if (sampleDelta.timestampMs <= firstBoundaryMs) 0
                    else 1 + ((sampleDelta.timestampMs - 1L - firstBoundaryMs) / windowDurationMs).toInt()
                }
                if (bucketIndex in startIdx until totalIntervals) {
                    val localIdx = bucketIndex - startIdx
                    bucketDt[localIdx] += sampleDelta.dtMs
                    when {
                        sampleDelta.integrityStatus == SampleIntegrityStatus.AMBIGUOUS ||
                            sampleDelta.transportType == TransportAttribution.AMBIGUOUS -> {
                            bucketAmbigCount[localIdx]++
                        }
                        sampleDelta.integrityStatus == SampleIntegrityStatus.UNAVAILABLE ||
                            sampleDelta.transportType == TransportAttribution.UNAVAILABLE -> {
                            bucketUnavailCount[localIdx]++
                        }
                        sampleDelta.integrityStatus != SampleIntegrityStatus.VALID -> {
                            bucketDiscontCount[localIdx]++
                        }
                        else -> {
                            val (frx, ftx) = deltaBytesForFilter(sampleDelta, viewFilter)
                            if (isDeltaConfirmedForFilter(sampleDelta, viewFilter)) {
                                bucketRx[localIdx] += frx
                                bucketTx[localIdx] += ftx
                                bucketConfirmedDt[localIdx] += sampleDelta.dtMs
                            }
                            if (sampleDelta.transportType == TransportAttribution.WIFI || sampleDelta.transportType == TransportAttribution.BOTH) {
                                bucketWifiCount[localIdx]++
                                bucketWifiRx[localIdx] += sampleDelta.wifiRxDeltaBytes ?: sampleDelta.rxDeltaBytes
                                bucketWifiTx[localIdx] += sampleDelta.wifiTxDeltaBytes ?: sampleDelta.txDeltaBytes
                            }
                            if (sampleDelta.transportType == TransportAttribution.MOBILE || sampleDelta.transportType == TransportAttribution.BOTH) {
                                bucketMobCount[localIdx]++
                                bucketMobRx[localIdx] += sampleDelta.mobileRxDeltaBytes ?: sampleDelta.rxDeltaBytes
                                bucketMobTx[localIdx] += sampleDelta.mobileTxDeltaBytes ?: sampleDelta.txDeltaBytes
                            }
                        }
                    }
                }
            }

            val built = ArrayList<SpeedIntervalRecord>(bucketCount)
            for (offset in 0 until bucketCount) {
                val globalIdx = startIdx + offset
                val (bStart, bEnd, isInitialBucket) = if (!useInitialMinuteAlignment) {
                    val s = sessionStartMs + globalIdx * windowDurationMs
                    Triple(s, s + windowDurationMs, false)
                } else if (globalIdx == 0) {
                    Triple(sessionStartMs, firstBoundaryMs, true)
                } else {
                    val s = firstBoundaryMs + (globalIdx - 1) * windowDurationMs
                    Triple(s, s + windowDurationMs, false)
                }
                val isLast = (globalIdx == totalIntervals - 1)
                val actualEnd = if (isLast) minOf(nowMs.coerceAtLeast(bStart), bEnd) else bEnd

                val hasWifi = bucketWifiCount[offset] > 0
                val hasMob = bucketMobCount[offset] > 0
                val confirmedDt = bucketConfirmedDt[offset]

                val hasConfirmedForFilter = when (viewFilter) {
                    NetworkViewFilter.COMBINED -> (hasWifi || hasMob) && confirmedDt > 0L
                    NetworkViewFilter.WIFI -> hasWifi && confirmedDt > 0L
                    NetworkViewFilter.MOBILE -> hasMob && confirmedDt > 0L
                }
                if (!hasConfirmedForFilter) {
                    continue
                }

                val bucketTransport = when (viewFilter) {
                    NetworkViewFilter.WIFI -> TransportAttribution.WIFI
                    NetworkViewFilter.MOBILE -> TransportAttribution.MOBILE
                    NetworkViewFilter.COMBINED -> when {
                        hasWifi && hasMob -> TransportAttribution.BOTH
                        hasWifi -> TransportAttribution.WIFI
                        else -> TransportAttribution.MOBILE
                    }
                }
                val confirmedDurationMs = confirmedDt.coerceIn(1L, (bEnd - bStart).coerceAtLeast(1L))
                val speedDivSec = confirmedDt.coerceAtLeast(1000L) / 1000.0
                val rx = bucketRx[offset]
                val tx = bucketTx[offset]
                built.add(
                    SpeedIntervalRecord(
                        intervalIndex = built.size + 1,
                        startMs = bStart,
                        endMs = actualEnd,
                        elapsedDurationMs = confirmedDurationMs,
                        isActiveCurrent = isLast,
                        downloadedBytes = rx,
                        uploadedBytes = tx,
                        avgDownloadBytesPerSec = rx / speedDivSec,
                        avgUploadBytesPerSec = tx / speedDivSec,
                        transportType = bucketTransport,
                        integrityStatus = SampleIntegrityStatus.VALID,
                        wifiRxBytes = if (hasWifi) bucketWifiRx[offset] else null,
                        wifiTxBytes = if (hasWifi) bucketWifiTx[offset] else null,
                        mobileRxBytes = if (hasMob) bucketMobRx[offset] else null,
                        mobileTxBytes = if (hasMob) bucketMobTx[offset] else null,
                        isInitialBucket = isInitialBucket,
                        bucketLabel = if (isInitialBucket) NetworkSessionLifecycleEngine.INITIAL_BUCKET_LABEL else null
                    )
                )
            }
            built
        } else {
            emptyList()
        }

        val (sessDown, sessUp) = when (viewFilter) {
            NetworkViewFilter.COMBINED -> sessionTotalRxBytes to sessionTotalTxBytes
            NetworkViewFilter.WIFI -> sessionWifiRxBytes to sessionWifiTxBytes
            NetworkViewFilter.MOBILE -> sessionMobileRxBytes to sessionMobileTxBytes
        }
        val (sessPeakDown, sessPeakUp) = when (viewFilter) {
            NetworkViewFilter.COMBINED -> peakDownCombinedBps to peakUpCombinedBps
            NetworkViewFilter.WIFI -> peakDownWifiBps to peakUpWifiBps
            NetworkViewFilter.MOBILE -> peakDownMobileBps to peakUpMobileBps
        }

        val isSpeedStale = forceStale || !isFresh
        val safeInstDown = if (isSpeedStale) 0.0 else instDown
        val safeInstUp = if (isSpeedStale) 0.0 else instUp

        return RollingSpeedSnapshot(
            enabled = true,
            intervalSec = clampedSec,
            sessionStartMs = sessionStartMs,
            collectedDurationMs = collectedSpanMs,
            effectiveWindowMs = effectiveWindowMs,
            isWarmUp = isWarmUp,
            trafficStatsSupported = trafficStatsSupported,
            viewFilter = viewFilter,
            connectionState = connectionState,
            isSpeedStale = isSpeedStale,
            avgDownloadBytesPerSec = avgDown,
            avgUploadBytesPerSec = avgUp,
            avgCombinedBytesPerSec = avgCombined,
            instDownloadBytesPerSec = safeInstDown,
            instUploadBytesPerSec = safeInstUp,
            instCombinedBytesPerSec = safeInstDown + safeInstUp,
            totalDownloadedBytes = totalDown,
            totalUploadedBytes = totalUp,
            totalCombinedBytes = totalCombined,
            ambiguousSampleCount = ambigCount,
            unavailableSampleCount = unavailCount,
            graphPoints = downsampledPoints,
            sparklinePoints = sparklinePoints,
            intervalHistory = intervalHistory,
            sessionDownloadedBytes = sessDown,
            sessionUploadedBytes = sessUp,
            sessionCombinedBytes = sessDown + sessUp,
            sessionWifiBytes = sessionWifiRxBytes + sessionWifiTxBytes,
            sessionMobileBytes = sessionMobileRxBytes + sessionMobileTxBytes,
            sessionPeakDownloadBytesPerSec = sessPeakDown,
            sessionPeakUploadBytesPerSec = sessPeakUp,
            lastSampleEpochMs = previousSample?.timestampMs ?: 0L
        )
    }

    private fun pruneOlderThan(cutoffMs: Long) {
        while (intervals.isNotEmpty() && intervals.first().timestampMs < cutoffMs) {
            intervals.removeFirst()
        }
    }
}

object AdvancedNetworkEngine {

    const val MIN_INTERVAL_SEC = 1
    const val MAX_INTERVAL_SEC = 3600

    /** Validates numeric interval text strictly in 1..3600 seconds. */
    fun parseSpeedIntervalSeconds(input: String): Int? {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || !trimmed.all { it.isDigit() }) return null
        val parsed = trimmed.toIntOrNull() ?: return null
        return if (parsed in MIN_INTERVAL_SEC..MAX_INTERVAL_SEC) parsed else null
    }

    fun formatIntervalHuman(seconds: Int): String {
        val clamped = seconds.coerceIn(MIN_INTERVAL_SEC, MAX_INTERVAL_SEC)
        val hours = clamped / 3600
        val minutes = (clamped % 3600) / 60
        val secs = clamped % 60
        val parts = mutableListOf<String>()
        if (hours > 0) parts.add("$hours ${if (hours == 1) "hour" else "hours"}")
        if (minutes > 0) parts.add("$minutes ${if (minutes == 1) "minute" else "minutes"}")
        if (secs > 0 || parts.isEmpty()) parts.add("$secs ${if (secs == 1) "second" else "seconds"}")
        return parts.joinToString(" ")
    }

    /** Compact relative axis label: e.g. 3600 -> "-1h", 1800 -> "-30m", 45 -> "-45s". */
    fun formatCompactRelativeTime(seconds: Int): String {
        val clamped = seconds.coerceAtLeast(0)
        if (clamped == 0) return "Now"
        val h = clamped / 3600
        val m = (clamped % 3600) / 60
        val s = clamped % 60
        return when {
            h > 0 && m == 0 && s == 0 -> "-${h}h"
            h > 0 -> "-${h}h${m}m"
            m > 0 && s == 0 -> "-${m}m"
            m > 0 -> "-${m}m${s}s"
            else -> "-${s}s"
        }
    }

    /** 1 MB/s = 8 Mbps (SI decimal consistency). */
    fun bytesPerSecToMbps(bytesPerSec: Double): Double = (bytesPerSec.coerceAtLeast(0.0) * 8.0) / 1_000_000.0

    fun bytesPerSecToMbPerSec(bytesPerSec: Double): Double = bytesPerSec.coerceAtLeast(0.0) / 1_000_000.0

    fun mbpsToMbPerSec(mbps: Double): Double = mbps / 8.0

    fun mbPerSecToMbps(mbPerSec: Double): Double = mbPerSec * 8.0

    fun convertSpeed(bytesPerSec: Double, unit: SpeedDisplayUnit): Double = when (unit) {
        SpeedDisplayUnit.MBPS -> bytesPerSecToMbps(bytesPerSec)
        SpeedDisplayUnit.MB_PER_SEC -> bytesPerSecToMbPerSec(bytesPerSec)
    }

    fun formatSpeed(bytesPerSec: Double?, unit: SpeedDisplayUnit): String {
        if (bytesPerSec == null || bytesPerSec.isNaN() || bytesPerSec.isInfinite()) return "Unavailable"
        val value = convertSpeed(bytesPerSec, unit)
        val numStr = when {
            value >= 100.0 -> String.format(Locale.US, "%.1f", value)
            value >= 10.0 -> String.format(Locale.US, "%.2f", value)
            else -> String.format(Locale.US, "%.2f", value)
        }
        return "$numStr ${unit.label}"
    }

    fun downsampleGraphPoints(
        points: List<SpeedGraphPoint>,
        maxPoints: Int = 90
    ): List<SpeedGraphPoint> {
        if (points.size <= maxPoints || maxPoints <= 2) return points
        val bucketSize = (points.size.toDouble() / maxPoints).coerceAtLeast(1.0)
        val result = ArrayList<SpeedGraphPoint>(maxPoints)
        var i = 0
        while (i < maxPoints) {
            val startIdx = (i * bucketSize).toInt().coerceIn(0, points.lastIndex)
            val endIdx = (((i + 1) * bucketSize).toInt()).coerceIn(startIdx + 1, points.size)
            val slice = points.subList(startIdx, endIdx)
            result.add(
                SpeedGraphPoint(
                    timestampMs = slice.last().timestampMs,
                    downloadBytesPerSec = slice.map { it.downloadBytesPerSec }.average(),
                    uploadBytesPerSec = slice.map { it.uploadBytesPerSec }.average(),
                    transportType = slice.last().transportType,
                    breakBefore = slice.any { it.breakBefore }
                )
            )
            i++
        }
        return result
    }

    /**
     * Time-aligned epoch-anchored downsampling so historical points keep fixed time buckets and
     * do not jitter or reshape when new 1-second samples arrive at the right edge.
     */
    fun downsampleGraphPointsTimeAligned(
        points: List<SpeedGraphPoint>,
        windowMs: Long,
        maxPoints: Int = 90
    ): List<SpeedGraphPoint> {
        if (points.size <= maxPoints || maxPoints <= 2) return points
        val rawBucketSec = kotlin.math.ceil((windowMs.coerceAtLeast(1_000L) / 1000.0) / maxPoints.toDouble()).toLong()
        val niceBucketSec = when {
            rawBucketSec <= 1L -> 1L
            rawBucketSec <= 2L -> 2L
            rawBucketSec <= 3L -> 3L
            rawBucketSec <= 5L -> 5L
            rawBucketSec <= 10L -> 10L
            rawBucketSec <= 15L -> 15L
            rawBucketSec <= 20L -> 20L
            rawBucketSec <= 30L -> 30L
            rawBucketSec <= 60L -> 60L
            else -> ((rawBucketSec + 29L) / 30L) * 30L
        }
        val bucketMs = niceBucketSec * 1_000L
        if (bucketMs <= 1_000L) {
            return if (points.size <= maxPoints) points else points.takeLast(maxPoints)
        }
        val result = ArrayList<SpeedGraphPoint>(maxPoints + 4)
        var currentKey = Long.MIN_VALUE
        var sumDl = 0.0
        var sumUl = 0.0
        var count = 0
        var lastPoint: SpeedGraphPoint? = null
        var anyBreak = false

        fun flush() {
            val lp = lastPoint ?: return
            if (count <= 0) return
            result.add(
                SpeedGraphPoint(
                    timestampMs = lp.timestampMs,
                    downloadBytesPerSec = sumDl / count.toDouble(),
                    uploadBytesPerSec = sumUl / count.toDouble(),
                    transportType = lp.transportType,
                    breakBefore = anyBreak
                )
            )
            sumDl = 0.0
            sumUl = 0.0
            count = 0
            lastPoint = null
            anyBreak = false
        }

        for (pt in points) {
            val key = ((pt.timestampMs - 1L).coerceAtLeast(0L)) / bucketMs
            if (key != currentKey) {
                flush()
                currentKey = key
            }
            sumDl += pt.downloadBytesPerSec
            sumUl += pt.uploadBytesPerSec
            count += 1
            lastPoint = pt
            if (pt.breakBefore) anyBreak = true
        }
        flush()
        return if (result.size > maxPoints) result.takeLast(maxPoints) else result
    }

    /**
     * Computes clean Y-axis scale ceiling & [stepCount]+1 tick labels descending from max down to 0.
     * [peakConverted] is already in display units (Mbps or MB/s).
     */
    fun computeSpeedAxisTicks(
        peakConverted: Double,
        unit: SpeedDisplayUnit,
        stepCount: Int = 4
    ): Pair<Double, List<Double>> {
        val steps = stepCount.coerceIn(2, 8)
        val floorPeak = if (unit == SpeedDisplayUnit.MBPS) 1.0 else 0.2
        val targetPeak = maxOf(
            if (peakConverted.isFinite() && peakConverted > 0.0) peakConverted else 0.0,
            floorPeak
        )
        val rawStep = targetPeak / steps.toDouble()
        val exp = kotlin.math.floor(kotlin.math.log10(rawStep))
        val pow10 = Math.pow(10.0, exp)
        val norm = rawStep / pow10
        val niceNorm = when {
            norm <= 1.0 -> 1.0
            norm <= 1.25 -> 1.25
            norm <= 1.5 -> 1.5
            norm <= 2.0 -> 2.0
            norm <= 2.5 -> 2.5
            norm <= 3.0 -> 3.0
            norm <= 4.0 -> 4.0
            norm <= 5.0 -> 5.0
            norm <= 7.5 -> 7.5
            else -> 10.0
        }
        val niceStep = niceNorm * pow10
        val axisMax = niceStep * steps
        val ticks = List(steps + 1) { idx ->
            val v = axisMax - idx * niceStep
            if (idx == steps || v < 1e-9) 0.0 else v
        }
        return axisMax to ticks
    }

    /**
     * Steps [currentAxisMax] down by exactly one rounded nice axis interval toward [targetMinAxisMax],
     * enabling gradual, non-abrupt Y-axis contraction during sustained low traffic.
     */
    fun stepDownAxisMaxOneStep(
        currentAxisMax: Double,
        targetMinAxisMax: Double,
        unit: SpeedDisplayUnit,
        stepCount: Int = 4
    ): Pair<Double, List<Double>> {
        val steps = stepCount.coerceIn(2, 8)
        val (floorAxisMax, floorTicks) = computeSpeedAxisTicks(0.0, unit, steps)
        val minBound = maxOf(floorAxisMax, targetMinAxisMax)
        if (currentAxisMax <= minBound * 1.001) {
            return computeSpeedAxisTicks(minBound, unit, steps)
        }
        val ladder = doubleArrayOf(1.0, 1.25, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0, 7.5)
        val currentStep = currentAxisMax / steps.toDouble()
        val exp = kotlin.math.floor(kotlin.math.log10(currentStep))
        val pow10 = Math.pow(10.0, exp)
        val norm = currentStep / pow10

        var prevStep: Double? = null
        for (i in ladder.indices.reversed()) {
            if (ladder[i] < norm - 1e-4) {
                prevStep = ladder[i] * pow10
                break
            }
        }
        if (prevStep == null) {
            prevStep = ladder.last() * (pow10 / 10.0)
        }
        val candidateMax = (prevStep * steps).coerceAtLeast(minBound)
        if (candidateMax <= floorAxisMax * 1.001) {
            return floorAxisMax to floorTicks
        }
        val finalStep = candidateMax / steps.toDouble()
        val ticks = List(steps + 1) { idx ->
            val v = candidateMax - idx * finalStep
            if (idx == steps || v < 1e-9) 0.0 else v
        }
        return candidateMax to ticks
    }

    fun formatAxisSpeed(value: Double): String {
        val safe = if (value.isFinite() && value > 0.0) value else 0.0
        if (safe == 0.0) return "0"
        return when {
            safe >= 100.0 -> String.format(Locale.US, "%.0f", safe)
            safe >= 10.0 -> String.format(Locale.US, "%.1f", safe).removeSuffix(".0")
            else -> String.format(Locale.US, "%.2f", safe).trimEnd('0').trimEnd('.')
        }
    }

    /**
     * Subtracts the session-start per-UID counter snapshot from cumulative counters
     * so App Analytics reports strictly live-session usage with zero all-time/pre-session data.
     */
    fun computeLiveSessionUidDeltas(
        baselineByUid: Map<Int, UidNetworkBaseline>,
        currentRecords: List<RawUidNetworkUsage>
    ): List<RawUidNetworkUsage> {
        if (currentRecords.isEmpty()) return emptyList()
        return currentRecords.mapNotNull { rec ->
            val base = baselineByUid[rec.uid]
            val wRx = (rec.wifiRxBytes - (base?.wifiRxBytes ?: 0L)).coerceAtLeast(0L)
            val wTx = (rec.wifiTxBytes - (base?.wifiTxBytes ?: 0L)).coerceAtLeast(0L)
            val mRx = (rec.mobileRxBytes - (base?.mobileRxBytes ?: 0L)).coerceAtLeast(0L)
            val mTx = (rec.mobileTxBytes - (base?.mobileTxBytes ?: 0L)).coerceAtLeast(0L)
            if (wRx + wTx + mRx + mTx <= 0L) {
                null
            } else {
                rec.copy(
                    wifiRxBytes = wRx,
                    wifiTxBytes = wTx,
                    mobileRxBytes = mRx,
                    mobileTxBytes = mTx
                )
            }
        }
    }

    fun classifyWifiRssi(rssiDbm: Int?): Pair<SignalQualityRating, Int> {
        if (rssiDbm == null || rssiDbm <= -127 || rssiDbm >= 0) {
            return SignalQualityRating.UNAVAILABLE to 0
        }
        return when {
            rssiDbm >= -55 -> SignalQualityRating.EXCELLENT to 4
            rssiDbm >= -67 -> SignalQualityRating.GOOD to 3
            rssiDbm >= -79 -> SignalQualityRating.FAIR to 2
            else -> SignalQualityRating.WEAK to 1
        }
    }

    fun wifiBandFromFrequencyMhz(freqMhz: Int?): String? {
        if (freqMhz == null || freqMhz <= 0) return null
        return when {
            freqMhz in 2400..2500 -> "2.4 GHz"
            freqMhz in 4900..5899 -> "5 GHz"
            freqMhz in 5925..7125 -> "6 GHz"
            else -> null
        }
    }

    fun cleanWifiSsid(rawSsid: String?): String? {
        if (rawSsid.isNullOrBlank()) return null
        val cleaned = rawSsid.trim().removeSurrounding("\"")
        if (cleaned.isBlank() || cleaned.equals("<unknown ssid>", ignoreCase = true)) return null
        return cleaned
    }

    fun classifyCellularDbm(dbm: Int?, techLabel: String = ""): Pair<SignalQualityRating, Int> {
        if (dbm == null || dbm > -20 || dbm < -150) {
            return SignalQualityRating.UNAVAILABLE to 0
        }
        val isLteOrNr = techLabel.contains("LTE", ignoreCase = true) ||
            techLabel.contains("4G", ignoreCase = true) ||
            techLabel.contains("5G", ignoreCase = true) ||
            techLabel.contains("NR", ignoreCase = true)
        return if (isLteOrNr) {
            when {
                dbm >= -85 -> SignalQualityRating.EXCELLENT to 4
                dbm >= -97 -> SignalQualityRating.GOOD to 3
                dbm >= -109 -> SignalQualityRating.FAIR to 2
                else -> SignalQualityRating.WEAK to 1
            }
        } else {
            when {
                dbm >= -75 -> SignalQualityRating.EXCELLENT to 4
                dbm >= -89 -> SignalQualityRating.GOOD to 3
                dbm >= -101 -> SignalQualityRating.FAIR to 2
                else -> SignalQualityRating.WEAK to 1
            }
        }
    }

    fun buildAppNetworkAnalytics(
        rawRecords: List<RawUidNetworkUsage>,
        transportFilter: AppNetworkTransportFilter,
        sortBy: AppNetworkSortBy,
        includeSystemApps: Boolean,
        searchQuery: String
    ): AppNetworkAnalyticsBundle {
        if (rawRecords.isEmpty()) return AppNetworkAnalyticsBundle()

        // Deduplicate strictly by UID so multi-package shared UIDs are never double-counted
        val dedupedByUid = rawRecords.groupBy { it.uid }.values.map { group ->
            val first = group.first()
            if (group.size == 1) first else {
                first.copy(
                    sharedPackages = group.flatMap { it.sharedPackages }.distinct()
                )
            }
        }

        // Device-wide totals across ALL UIDs (used as true denominators for percentages)
        val totalWifiRx = dedupedByUid.sumOf { it.wifiRxBytes.coerceAtLeast(0L) }
        val totalWifiTx = dedupedByUid.sumOf { it.wifiTxBytes.coerceAtLeast(0L) }
        val totalMobileRx = dedupedByUid.sumOf { it.mobileRxBytes.coerceAtLeast(0L) }
        val totalMobileTx = dedupedByUid.sumOf { it.mobileTxBytes.coerceAtLeast(0L) }
        val totalWifiAll = totalWifiRx + totalWifiTx
        val totalMobileAll = totalMobileRx + totalMobileTx
        val totalDownAll = totalWifiRx + totalMobileRx
        val totalUpAll = totalWifiTx + totalMobileTx
        val totalCombinedAll = totalWifiAll + totalMobileAll

        val effectiveSort = when (transportFilter) {
            AppNetworkTransportFilter.MOBILE -> if (sortBy == AppNetworkSortBy.WIFI) AppNetworkSortBy.MOBILE else sortBy
            AppNetworkTransportFilter.WIFI -> if (sortBy == AppNetworkSortBy.MOBILE) AppNetworkSortBy.WIFI else sortBy
            AppNetworkTransportFilter.ALL -> sortBy
        }

        val query = searchQuery.trim()
        val filtered = dedupedByUid.filter { rec ->
            if (!includeSystemApps && rec.isSystemApp) return@filter false
            val matchesTransport = when (transportFilter) {
                AppNetworkTransportFilter.ALL -> (rec.wifiRxBytes + rec.wifiTxBytes + rec.mobileRxBytes + rec.mobileTxBytes) > 0L
                AppNetworkTransportFilter.MOBILE -> (rec.mobileRxBytes + rec.mobileTxBytes) > 0L
                AppNetworkTransportFilter.WIFI -> (rec.wifiRxBytes + rec.wifiTxBytes) > 0L
            }
            if (!matchesTransport) return@filter false
            if (query.isEmpty()) return@filter true
            rec.appName.contains(query, ignoreCase = true) ||
                rec.primaryPackageName.contains(query, ignoreCase = true) ||
                rec.sharedPackages.any { it.contains(query, ignoreCase = true) }
        }

        fun metricValueFor(rec: RawUidNetworkUsage): Long = when (transportFilter) {
            AppNetworkTransportFilter.ALL -> when (effectiveSort) {
                AppNetworkSortBy.TOTAL -> rec.wifiRxBytes + rec.wifiTxBytes + rec.mobileRxBytes + rec.mobileTxBytes
                AppNetworkSortBy.MOBILE -> rec.mobileRxBytes + rec.mobileTxBytes
                AppNetworkSortBy.WIFI -> rec.wifiRxBytes + rec.wifiTxBytes
                AppNetworkSortBy.DOWNLOAD -> rec.wifiRxBytes + rec.mobileRxBytes
                AppNetworkSortBy.UPLOAD -> rec.wifiTxBytes + rec.mobileTxBytes
            }
            AppNetworkTransportFilter.MOBILE -> when (effectiveSort) {
                AppNetworkSortBy.DOWNLOAD -> rec.mobileRxBytes
                AppNetworkSortBy.UPLOAD -> rec.mobileTxBytes
                else -> rec.mobileRxBytes + rec.mobileTxBytes
            }
            AppNetworkTransportFilter.WIFI -> when (effectiveSort) {
                AppNetworkSortBy.DOWNLOAD -> rec.wifiRxBytes
                AppNetworkSortBy.UPLOAD -> rec.wifiTxBytes
                else -> rec.wifiRxBytes + rec.wifiTxBytes
            }
        }

        val sortDenominator = when (transportFilter) {
            AppNetworkTransportFilter.ALL -> when (effectiveSort) {
                AppNetworkSortBy.TOTAL -> totalCombinedAll
                AppNetworkSortBy.MOBILE -> totalMobileAll
                AppNetworkSortBy.WIFI -> totalWifiAll
                AppNetworkSortBy.DOWNLOAD -> totalDownAll
                AppNetworkSortBy.UPLOAD -> totalUpAll
            }
            AppNetworkTransportFilter.MOBILE -> when (effectiveSort) {
                AppNetworkSortBy.DOWNLOAD -> totalMobileRx
                AppNetworkSortBy.UPLOAD -> totalMobileTx
                else -> totalMobileAll
            }
            AppNetworkTransportFilter.WIFI -> when (effectiveSort) {
                AppNetworkSortBy.DOWNLOAD -> totalWifiRx
                AppNetworkSortBy.UPLOAD -> totalWifiTx
                else -> totalWifiAll
            }
        }

        val filterDenominator = when (transportFilter) {
            AppNetworkTransportFilter.ALL -> totalCombinedAll
            AppNetworkTransportFilter.MOBILE -> totalMobileAll
            AppNetworkTransportFilter.WIFI -> totalWifiAll
        }

        val items = filtered
            .sortedWith(compareByDescending<RawUidNetworkUsage> { metricValueFor(it) }
                .thenBy { it.appName.lowercase(Locale.US) })
            .map { rec ->
                val wifiTot = rec.wifiRxBytes + rec.wifiTxBytes
                val mobTot = rec.mobileRxBytes + rec.mobileTxBytes
                val downTot = rec.wifiRxBytes + rec.mobileRxBytes
                val upTot = rec.wifiTxBytes + rec.mobileTxBytes
                val combTot = wifiTot + mobTot
                val activeMetricVal = metricValueFor(rec)

                AppNetworkAnalyticsItem(
                    uid = rec.uid,
                    primaryPackageName = rec.primaryPackageName,
                    sharedPackages = rec.sharedPackages,
                    appName = rec.appName,
                    isSystemApp = rec.isSystemApp,
                    wifiRxBytes = rec.wifiRxBytes,
                    wifiTxBytes = rec.wifiTxBytes,
                    mobileRxBytes = rec.mobileRxBytes,
                    mobileTxBytes = rec.mobileTxBytes,
                    pctOfDeviceTotal = safePct(combTot, totalCombinedAll),
                    pctOfDeviceMobile = safePct(mobTot, totalMobileAll),
                    pctOfDeviceWifi = safePct(wifiTot, totalWifiAll),
                    pctOfDeviceDownload = safePct(downTot, totalDownAll),
                    pctOfDeviceUpload = safePct(upTot, totalUpAll),
                    activeMetricSharePct = safePct(activeMetricVal, sortDenominator)
                )
            }

        return AppNetworkAnalyticsBundle(
            items = items,
            totalWifiRxBytes = totalWifiRx,
            totalWifiTxBytes = totalWifiTx,
            totalMobileRxBytes = totalMobileRx,
            totalMobileTxBytes = totalMobileTx,
            filterDenominatorBytes = filterDenominator,
            sortMetricDenominatorBytes = sortDenominator
        )
    }

    data class ReconciledTrafficDeltas(
        val countersSupported: Boolean,
        val totalCounterReset: Boolean,
        val mobileCounterReset: Boolean,
        val transport: TransportAttribution,
        val integrity: SampleIntegrityStatus,
        val totalRxDelta: Long,
        val totalTxDelta: Long,
        val wifiRxDelta: Long,
        val wifiTxDelta: Long,
        val mobileRxDelta: Long,
        val mobileTxDelta: Long
    )

    /**
     * Reconciles OS total and mobile TrafficStats deltas without discarding cellular traffic
     * when total counters return UNSUPPORTED or lag behind mobile interface counters (e.g. 464xlat).
     */
    fun resolveEffectiveTrafficDeltas(
        hasWifiInternet: Boolean,
        hasMobileInternet: Boolean,
        hasOtherInternet: Boolean,
        hasVpnActive: Boolean,
        interfaceChanged: Boolean,
        largeTickGap: Boolean,
        preferredTransportHint: TransportAttribution,
        totalSupported: Boolean,
        prevTotalRx: Long?,
        prevTotalTx: Long?,
        currTotalRx: Long,
        currTotalTx: Long,
        mobileSupported: Boolean,
        prevMobileRx: Long?,
        prevMobileTx: Long?,
        currMobileRx: Long?,
        currMobileTx: Long?
    ): ReconciledTrafficDeltas {
        val mobOnlyFallbackSupported = hasMobileInternet && !hasWifiInternet && mobileSupported &&
            currMobileRx != null && currMobileTx != null
        val effectiveCountersSupported = totalSupported || mobOnlyFallbackSupported

        val totalDecreased = totalSupported && prevTotalRx != null && prevTotalTx != null &&
            (currTotalRx < prevTotalRx || currTotalTx < prevTotalTx)
        val mobileDecreased = mobileSupported && prevMobileRx != null && prevMobileTx != null &&
            currMobileRx != null && currMobileTx != null &&
            (currMobileRx < prevMobileRx || currMobileTx < prevMobileTx)

        // When only mobile internet is active and mobile counters are healthy, do not let a
        // lagging/stale total counter drop wipe legitimate mobile measurements.
        val counterDecreased = if (mobOnlyFallbackSupported && !mobileDecreased) {
            false
        } else {
            totalDecreased || (hasMobileInternet && mobileDecreased)
        }

        val rawTotalRxDelta = if (totalSupported && prevTotalRx != null && prevTotalTx != null &&
            !totalDecreased && !largeTickGap
        ) {
            (currTotalRx - prevTotalRx).coerceAtLeast(0L)
        } else 0L

        val rawTotalTxDelta = if (totalSupported && prevTotalRx != null && prevTotalTx != null &&
            !totalDecreased && !largeTickGap
        ) {
            (currTotalTx - prevTotalTx).coerceAtLeast(0L)
        } else 0L

        val unclampedMobRxDelta = if (mobileSupported && prevMobileRx != null && prevMobileTx != null &&
            currMobileRx != null && currMobileTx != null && !mobileDecreased && !largeTickGap
        ) {
            (currMobileRx - prevMobileRx).coerceAtLeast(0L)
        } else 0L

        val unclampedMobTxDelta = if (mobileSupported && prevMobileRx != null && prevMobileTx != null &&
            currMobileRx != null && currMobileTx != null && !mobileDecreased && !largeTickGap
        ) {
            (currMobileTx - prevMobileTx).coerceAtLeast(0L)
        } else 0L

        var prelimTotalRx = 0L
        var prelimTotalTx = 0L
        var prelimMobRx = 0L
        var prelimMobTx = 0L
        var prelimWifiRx = 0L
        var prelimWifiTx = 0L

        when {
            counterDecreased || largeTickGap -> Unit
            hasMobileInternet && !hasWifiInternet -> {
                val effRx = maxOf(rawTotalRxDelta, unclampedMobRxDelta)
                val effTx = maxOf(rawTotalTxDelta, unclampedMobTxDelta)
                prelimTotalRx = effRx
                prelimTotalTx = effTx
                prelimMobRx = effRx
                prelimMobTx = effTx
            }
            hasWifiInternet && !hasMobileInternet -> {
                prelimTotalRx = rawTotalRxDelta
                prelimTotalTx = rawTotalTxDelta
                prelimWifiRx = rawTotalRxDelta
                prelimWifiTx = rawTotalTxDelta
            }
            hasWifiInternet && hasMobileInternet -> {
                val mRx = unclampedMobRxDelta
                val mTx = unclampedMobTxDelta
                val wRx = (rawTotalRxDelta - mRx).coerceAtLeast(0L)
                val wTx = (rawTotalTxDelta - mTx).coerceAtLeast(0L)
                prelimTotalRx = maxOf(rawTotalRxDelta, wRx + mRx)
                prelimTotalTx = maxOf(rawTotalTxDelta, wTx + mTx)
                prelimMobRx = mRx
                prelimMobTx = mTx
                prelimWifiRx = wRx
                prelimWifiTx = wTx
            }
            else -> Unit
        }

        val decomposedTrafficStats = effectiveCountersSupported &&
            (!hasWifiInternet || !hasMobileInternet || mobileSupported)

        val (sampleTransport, sampleIntegrity) = NetworkSessionLifecycleEngine.evaluateTransportAttribution(
            hasWifiInternet = hasWifiInternet,
            hasMobileInternet = hasMobileInternet,
            hasOtherInternet = hasOtherInternet,
            hasVpnActive = hasVpnActive,
            countersSupported = effectiveCountersSupported,
            counterDecreased = counterDecreased,
            interfaceChanged = interfaceChanged,
            wifiOnlyMobileBytesLeaked = false,
            decomposedTrafficStats = decomposedTrafficStats,
            wifiMovedBytes = prelimWifiRx + prelimWifiTx,
            mobileMovedBytes = prelimMobRx + prelimMobTx,
            primaryTransportHint = preferredTransportHint
        )

        val validConfirmed = sampleIntegrity == SampleIntegrityStatus.VALID &&
            (sampleTransport == TransportAttribution.WIFI ||
                sampleTransport == TransportAttribution.MOBILE ||
                sampleTransport == TransportAttribution.BOTH)

        if (!validConfirmed) {
            return ReconciledTrafficDeltas(
                countersSupported = effectiveCountersSupported,
                totalCounterReset = totalDecreased,
                mobileCounterReset = mobileDecreased,
                transport = sampleTransport,
                integrity = sampleIntegrity,
                totalRxDelta = 0L,
                totalTxDelta = 0L,
                wifiRxDelta = 0L,
                wifiTxDelta = 0L,
                mobileRxDelta = 0L,
                mobileTxDelta = 0L
            )
        }

        var outWifiRx = 0L
        var outWifiTx = 0L
        var outMobRx = 0L
        var outMobTx = 0L
        when (sampleTransport) {
            TransportAttribution.WIFI -> {
                outWifiRx = prelimTotalRx
                outWifiTx = prelimTotalTx
            }
            TransportAttribution.MOBILE -> {
                outMobRx = prelimTotalRx
                outMobTx = prelimTotalTx
            }
            TransportAttribution.BOTH -> {
                outMobRx = prelimMobRx.coerceIn(0L, prelimTotalRx)
                outMobTx = prelimMobTx.coerceIn(0L, prelimTotalTx)
                outWifiRx = (prelimTotalRx - outMobRx).coerceAtLeast(0L)
                outWifiTx = (prelimTotalTx - outMobTx).coerceAtLeast(0L)
            }
            else -> Unit
        }

        return ReconciledTrafficDeltas(
            countersSupported = effectiveCountersSupported,
            totalCounterReset = totalDecreased,
            mobileCounterReset = mobileDecreased,
            transport = sampleTransport,
            integrity = sampleIntegrity,
            totalRxDelta = prelimTotalRx,
            totalTxDelta = prelimTotalTx,
            wifiRxDelta = outWifiRx,
            wifiTxDelta = outWifiTx,
            mobileRxDelta = outMobRx,
            mobileTxDelta = outMobTx
        )
    }

    private fun safePct(numerator: Long, denominator: Long): Double =
        if (denominator > 0L && numerator > 0L) {
            ((numerator.toDouble() / denominator.toDouble()) * 100.0).coerceIn(0.0, 100.0)
        } else 0.0

    // =========================================================================
    // 1. Live Speed Graph Y-Axis Hysteresis & Monotone Spline Math
    // =========================================================================

    data class SpeedAxisHysteresisState(
        val heldMax: Double,
        val axisTicks: List<Double>,
        val lowTrafficSinceMs: Long? = null,
        val lastShrinkStepMs: Long? = null
    )

    fun updateSpeedAxisHysteresis(
        previous: SpeedAxisHysteresisState?,
        rawPeak: Double,
        nowMs: Long,
        unit: SpeedDisplayUnit,
        stepCount: Int = 4,
        expandTriggerRatio: Double = 0.90,
        headroomMultiplier: Double = 1.15,
        shrinkTriggerRatio: Double = 0.52,
        shrinkHoldMs: Long = 16_000L,
        shrinkStepCooldownMs: Long = 2_500L
    ): SpeedAxisHysteresisState {
        val safePeak = if (rawPeak.isFinite() && rawPeak > 0.0) rawPeak else 0.0
        val paddedTarget = safePeak * headroomMultiplier
        if (previous == null || previous.heldMax <= 0.0) {
            val (initMax, initTicks) = computeSpeedAxisTicks(paddedTarget, unit, stepCount)
            return SpeedAxisHysteresisState(
                heldMax = initMax,
                axisTicks = initTicks,
                lowTrafficSinceMs = null,
                lastShrinkStepMs = null
            )
        }

        // Fast expansion with headroom when peak approaches (~90%) or exceeds current ceiling
        if (safePeak >= previous.heldMax * expandTriggerRatio || safePeak > previous.heldMax) {
            val (newMax, newTicks) = computeSpeedAxisTicks(maxOf(paddedTarget, safePeak * 1.10), unit, stepCount)
            return SpeedAxisHysteresisState(
                heldMax = maxOf(newMax, previous.heldMax),
                axisTicks = if (newMax >= previous.heldMax) newTicks else previous.axisTicks,
                lowTrafficSinceMs = null,
                lastShrinkStepMs = null
            )
        }

        // Check if comfortably below range (~52% of heldMax)
        val (targetCeiling, _) = computeSpeedAxisTicks(paddedTarget, unit, stepCount)
        if (safePeak <= previous.heldMax * shrinkTriggerRatio && targetCeiling < previous.heldMax * 0.999) {
            val lowSince = previous.lowTrafficSinceMs ?: nowMs
            val sustainedMs = (nowMs - lowSince).coerceAtLeast(0L)
            val cooldownElapsed = previous.lastShrinkStepMs == null ||
                (nowMs - previous.lastShrinkStepMs) >= shrinkStepCooldownMs
            if (sustainedMs >= shrinkHoldMs && cooldownElapsed) {
                val (steppedMax, steppedTicks) = stepDownAxisMaxOneStep(
                    currentAxisMax = previous.heldMax,
                    targetMinAxisMax = targetCeiling,
                    unit = unit,
                    stepCount = stepCount
                )
                return SpeedAxisHysteresisState(
                    heldMax = steppedMax,
                    axisTicks = steppedTicks,
                    lowTrafficSinceMs = lowSince,
                    lastShrinkStepMs = nowMs
                )
            }
            return previous.copy(lowTrafficSinceMs = lowSince)
        }

        // Retain scale in mid-band (between shrinkTriggerRatio and expandTriggerRatio)
        return previous.copy(
            lowTrafficSinceMs = null,
            lastShrinkStepMs = null
        )
    }

    data class MonotoneCubicSegment(
        val x0: Float,
        val y0: Float,
        val c1x: Float,
        val c1y: Float,
        val c2x: Float,
        val c2y: Float,
        val x1: Float,
        val y1: Float
    )

    /**
     * Fritsch-Carlson monotone cubic Hermite spline segments.
     * Guarantees zero interpolation overshoot, zero artificial peaks/dips, and bounded y inside [min, max]
     * of adjacent knots (critical for both non-negative speed curves and cumulative volume curves).
     */
    fun computeMonotoneCubicSegments(
        xs: FloatArray,
        ys: FloatArray,
        minY: Float = Float.NEGATIVE_INFINITY,
        maxY: Float = Float.POSITIVE_INFINITY
    ): List<MonotoneCubicSegment> {
        val n = minOf(xs.size, ys.size)
        if (n < 2) return emptyList()

        val secants = FloatArray(n - 1)
        val dxArr = FloatArray(n - 1)
        for (i in 0 until n - 1) {
            val dx = (xs[i + 1] - xs[i]).coerceAtLeast(1e-3f)
            dxArr[i] = dx
            secants[i] = (ys[i + 1] - ys[i]) / dx
        }

        val tangents = FloatArray(n)
        tangents[0] = secants[0]
        tangents[n - 1] = secants[n - 2]
        for (i in 1 until n - 1) {
            val dPrev = secants[i - 1]
            val dNext = secants[i]
            tangents[i] = if (dPrev == 0f || dNext == 0f || (dPrev > 0f) != (dNext > 0f)) {
                0f
            } else {
                // Harmonic mean weighted toward shorter adjacent segment prevents overshoot
                (2f / ((1f / dPrev) + (1f / dNext)))
            }
        }

        // Fritsch-Carlson monotonicity clamp: alpha^2 + beta^2 <= 9
        for (i in 0 until n - 1) {
            val dk = secants[i]
            if (abs(dk) < 1e-7f) {
                tangents[i] = 0f
                tangents[i + 1] = 0f
            } else {
                val alpha = tangents[i] / dk
                val beta = tangents[i + 1] / dk
                val sqSum = alpha * alpha + beta * beta
                if (sqSum > 9f) {
                    val tau = 3f / kotlin.math.sqrt(sqSum)
                    tangents[i] = tau * alpha * dk
                    tangents[i + 1] = tau * beta * dk
                }
            }
        }

        val out = ArrayList<MonotoneCubicSegment>(n - 1)
        for (i in 0 until n - 1) {
            val h = dxArr[i]
            val segLo = maxOf(minY, minOf(ys[i], ys[i + 1]))
            val segHi = minOf(maxY, maxOf(ys[i], ys[i + 1]))
            val c1x = xs[i] + h / 3f
            val c2x = xs[i + 1] - h / 3f
            val c1y = (ys[i] + tangents[i] * h / 3f).coerceIn(segLo, segHi)
            val c2y = (ys[i + 1] - tangents[i + 1] * h / 3f).coerceIn(segLo, segHi)
            out.add(
                MonotoneCubicSegment(
                    x0 = xs[i],
                    y0 = ys[i],
                    c1x = c1x,
                    c1y = c1y,
                    c2x = c2x,
                    c2y = c2y,
                    x1 = xs[i + 1],
                    y1 = ys[i + 1]
                )
            )
        }
        return out
    }

    fun evaluateCubicBezierY(seg: MonotoneCubicSegment, t: Float): Float {
        val u = t.coerceIn(0f, 1f)
        val inv = 1f - u
        return inv * inv * inv * seg.y0 +
            3f * inv * inv * u * seg.c1y +
            3f * inv * u * u * seg.c2y +
            u * u * u * seg.y1
    }

    // =========================================================================
    // 2. Cumulative Download / Upload / Combined Volume Over Time Engine
    // =========================================================================

    private const val KIB = 1024.0
    private const val MIB = 1_048_576.0
    private const val GIB = 1_073_741_824.0

    /**
     * Computes nice binary (1024-based) Y-axis ticks matching [TimeAndFormatUtils.formatBytes].
     */
    fun computeByteAxisTicks(
        peakBytes: Long,
        stepCount: Int = 4
    ): Pair<Long, List<Long>> {
        val steps = stepCount.coerceIn(2, 8)
        val safePeak = peakBytes.coerceAtLeast(0L)
        val effectivePeak = maxOf(safePeak.toDouble(), 4.0 * KIB)

        val unitScale: Double = when {
            effectivePeak >= GIB -> GIB
            effectivePeak >= MIB -> MIB
            effectivePeak >= KIB -> KIB
            else -> 1.0
        }

        val scaledPeak = effectivePeak / unitScale
        val rawStep = scaledPeak / steps.toDouble()
        val exp = kotlin.math.floor(kotlin.math.log10(rawStep.coerceAtLeast(1e-6)))
        val pow10 = Math.pow(10.0, exp)
        val norm = rawStep / pow10
        val niceNorm = when {
            norm <= 1.0 -> 1.0
            norm <= 1.25 -> 1.25
            norm <= 1.5 -> 1.5
            norm <= 2.0 -> 2.0
            norm <= 2.5 -> 2.5
            norm <= 3.0 -> 3.0
            norm <= 4.0 -> 4.0
            norm <= 5.0 -> 5.0
            norm <= 7.5 -> 7.5
            else -> 10.0
        }
        val niceStepBytes = kotlin.math.ceil(niceNorm * pow10 * unitScale).toLong().coerceAtLeast(1024L)
        val axisMax = niceStepBytes * steps
        val ticks = List(steps + 1) { idx ->
            (axisMax - idx * niceStepBytes).coerceAtLeast(0L)
        }
        return axisMax to ticks
    }

    fun formatAxisBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe == 0L) return "0 B"
        val d = safe.toDouble()
        return when {
            d >= GIB -> {
                val v = d / GIB
                if (v >= 100.0) String.format(Locale.US, "%.0f GB", v)
                else String.format(Locale.US, "%.2f GB", v).replace(".00 ", " ").replace(Regex("\\.(\\d)0 "), ".$1 ")
            }
            d >= MIB -> {
                val v = d / MIB
                if (v >= 100.0) String.format(Locale.US, "%.0f MB", v)
                else String.format(Locale.US, "%.1f MB", v).removeSuffix(".0 MB").let {
                    if (it.endsWith(" MB")) it else "$it MB"
                }
            }
            d >= KIB -> {
                val v = d / KIB
                if (v >= 10.0) String.format(Locale.US, "%.0f KB", v)
                else String.format(Locale.US, "%.1f KB", v).replace(".0 KB", " KB")
            }
            else -> "$safe B"
        }
    }

    /**
     * Clamps a floating badge near ([anchorX], [anchorY]) strictly inside [0..containerWidth] x [0..containerHeight].
     * Defaults to left/above the endpoint, flipping right or below smoothly near chart boundaries.
     */
    fun computeClampedBadgeOffsetPx(
        anchorX: Float,
        anchorY: Float,
        badgeWidth: Float,
        badgeHeight: Float,
        containerWidth: Float,
        containerHeight: Float,
        marginPx: Float = 4f,
        gapPx: Float = 8f
    ): Pair<Float, Float> {
        val minX = marginPx
        val maxX = (containerWidth - badgeWidth - marginPx).coerceAtLeast(minX)
        val minY = marginPx
        val maxY = (containerHeight - badgeHeight - marginPx).coerceAtLeast(minY)

        val preferredLeftX = anchorX - badgeWidth - gapPx
        val x = if (preferredLeftX >= minX) {
            preferredLeftX.coerceIn(minX, maxX)
        } else {
            (anchorX + gapPx).coerceIn(minX, maxX)
        }

        val preferredAboveY = anchorY - badgeHeight - gapPx * 0.5f
        val y = if (preferredAboveY >= minY) {
            preferredAboveY.coerceIn(minY, maxY)
        } else {
            (anchorY + gapPx).coerceIn(minY, maxY)
        }
        return x to y
    }

    private data class NormalizedVolumeSlice(
        val startMs: Long,
        val endMs: Long,
        val dtMs: Long,
        val rxBytes: Long,
        val txBytes: Long,
        val wifiRxBytes: Long?,
        val wifiTxBytes: Long?,
        val mobileRxBytes: Long?,
        val mobileTxBytes: Long?,
        val transportType: TransportAttribution,
        val integrityStatus: SampleIntegrityStatus
    )

    private fun extractVolumeDelta(
        slice: NormalizedVolumeSlice,
        viewFilter: NetworkViewFilter,
        metric: CumulativeVolumeMetric
    ): Pair<Boolean, Long> {
        if (slice.integrityStatus != SampleIntegrityStatus.VALID) {
            return false to 0L
        }
        val confirmedForFilter = when (viewFilter) {
            NetworkViewFilter.COMBINED ->
                slice.transportType == TransportAttribution.WIFI ||
                    slice.transportType == TransportAttribution.MOBILE ||
                    slice.transportType == TransportAttribution.BOTH
            NetworkViewFilter.WIFI ->
                slice.transportType == TransportAttribution.WIFI ||
                    (slice.transportType == TransportAttribution.BOTH &&
                        slice.wifiRxBytes != null && slice.wifiTxBytes != null)
            NetworkViewFilter.MOBILE ->
                slice.transportType == TransportAttribution.MOBILE ||
                    (slice.transportType == TransportAttribution.BOTH &&
                        slice.mobileRxBytes != null && slice.mobileTxBytes != null)
        }
        if (!confirmedForFilter) return false to 0L

        val (rx, tx) = when (viewFilter) {
            NetworkViewFilter.COMBINED -> slice.rxBytes to slice.txBytes
            NetworkViewFilter.WIFI ->
                (slice.wifiRxBytes ?: slice.rxBytes) to (slice.wifiTxBytes ?: slice.txBytes)
            NetworkViewFilter.MOBILE ->
                (slice.mobileRxBytes ?: slice.rxBytes) to (slice.mobileTxBytes ?: slice.txBytes)
        }
        val metricBytes = when (metric) {
            CumulativeVolumeMetric.DOWNLOAD -> rx
            CumulativeVolumeMetric.UPLOAD -> tx
            CumulativeVolumeMetric.COMBINED -> rx + tx
        }.coerceAtLeast(0L)
        return true to metricBytes
    }

    fun buildCumulativeVolumeSnapshot(
        liveIntervals: List<SpeedDeltaInterval>,
        historicalDbSamples: List<NetworkSamplePoint>,
        liveSessionId: String?,
        liveSessionStartMs: Long,
        range: CumulativeVolumeRange,
        metric: CumulativeVolumeMetric,
        viewFilter: NetworkViewFilter,
        nowMs: Long,
        maxRenderPoints: Int = 120
    ): CumulativeVolumeSnapshot {
        val safeNow = maxOf(nowMs, liveSessionStartMs)
        val liveStartCutoff = if (liveSessionStartMs > 0L) liveSessionStartMs else Long.MAX_VALUE

        val combinedSlices = ArrayList<NormalizedVolumeSlice>(historicalDbSamples.size + liveIntervals.size)

        if (range != CumulativeVolumeRange.CURRENT_SESSION) {
            // Historical DB samples strictly outside the active live session prevent any double-counting
            for (sample in historicalDbSamples) {
                if (liveSessionId != null && sample.sessionId == liveSessionId) continue
                if (sample.intervalEndMs > liveStartCutoff) continue
                val startMs = minOf(sample.intervalStartMs, sample.intervalEndMs)
                val endMs = maxOf(sample.intervalEndMs, startMs + 1L)
                combinedSlices.add(
                    NormalizedVolumeSlice(
                        startMs = startMs,
                        endMs = endMs,
                        dtMs = sample.actualDurationMs.coerceAtLeast(1L),
                        rxBytes = sample.downloadedBytes.coerceAtLeast(0L),
                        txBytes = sample.uploadedBytes.coerceAtLeast(0L),
                        wifiRxBytes = sample.wifiRxBytes,
                        wifiTxBytes = sample.wifiTxBytes,
                        mobileRxBytes = sample.mobileRxBytes,
                        mobileTxBytes = sample.mobileTxBytes,
                        transportType = sample.transportType,
                        integrityStatus = sample.integrityStatus
                    )
                )
            }
        }

        for (d in liveIntervals) {
            val endMs = d.timestampMs
            val startMs = (endMs - d.dtMs.coerceAtLeast(1L)).coerceAtLeast(0L)
            if (range == CumulativeVolumeRange.CURRENT_SESSION && liveSessionStartMs > 0L && endMs <= liveSessionStartMs) {
                continue
            }
            combinedSlices.add(
                NormalizedVolumeSlice(
                    startMs = startMs,
                    endMs = endMs,
                    dtMs = d.dtMs.coerceAtLeast(1L),
                    rxBytes = d.rxDeltaBytes.coerceAtLeast(0L),
                    txBytes = d.txDeltaBytes.coerceAtLeast(0L),
                    wifiRxBytes = d.wifiRxDeltaBytes,
                    wifiTxBytes = d.wifiTxDeltaBytes,
                    mobileRxBytes = d.mobileRxDeltaBytes,
                    mobileTxBytes = d.mobileTxDeltaBytes,
                    transportType = d.transportType,
                    integrityStatus = d.integrityStatus
                )
            )
        }

        combinedSlices.sortBy { it.endMs }

        val windowEndMs = safeNow
        val windowStartMs = when {
            range == CumulativeVolumeRange.CURRENT_SESSION && liveSessionStartMs > 0L -> liveSessionStartMs
            range.durationMs != null -> (windowEndMs - range.durationMs).coerceAtLeast(0L)
            combinedSlices.isNotEmpty() -> combinedSlices.first().startMs
            else -> (windowEndMs - 60_000L).coerceAtLeast(0L)
        }

        val hasSession = (liveSessionId != null && liveSessionStartMs > 0L) || combinedSlices.any { it.endMs > windowStartMs }
        if (!hasSession && range == CumulativeVolumeRange.CURRENT_SESSION && liveIntervals.isEmpty()) {
            return CumulativeVolumeSnapshot(
                range = range,
                metric = metric,
                viewFilter = viewFilter,
                startMs = windowStartMs,
                endMs = windowEndMs,
                totalBytes = 0L,
                points = emptyList(),
                hasSession = false,
                discontinuityCount = 0
            )
        }

        val rawPoints = ArrayList<CumulativeVolumePoint>(combinedSlices.size + 4)
        // Strict zero baseline at windowStartMs: pre-window traffic never leaks into the curve
        rawPoints.add(
            CumulativeVolumePoint(
                timestampMs = windowStartMs,
                cumulativeBytes = 0L,
                intervalDeltaBytes = 0L,
                dtMs = 0L,
                hasDiscontinuityBefore = false
            )
        )

        var runningTotal = 0L
        var discontinuityCount = 0
        var pendingDiscontinuity = false

        for (slice in combinedSlices) {
            if (slice.endMs <= windowStartMs || slice.startMs >= windowEndMs) continue

            val isInvalid = slice.integrityStatus != SampleIntegrityStatus.VALID
            if (isInvalid) {
                discontinuityCount += 1
                pendingDiscontinuity = true
                // Maintain flat continuity without resetting to 0 or inventing traffic
                if (slice.endMs > rawPoints.last().timestampMs) {
                    rawPoints.add(
                        CumulativeVolumePoint(
                            timestampMs = slice.endMs.coerceAtMost(windowEndMs),
                            cumulativeBytes = runningTotal,
                            intervalDeltaBytes = 0L,
                            dtMs = slice.dtMs,
                            hasDiscontinuityBefore = true
                        )
                    )
                }
                continue
            }

            val (validForFilter, fullDelta) = extractVolumeDelta(slice, viewFilter, metric)
            if (!validForFilter) continue

            // Prorate cleanly only if a multi-second historical bucket straddles windowStartMs or windowEndMs
            val sliceSpan = (slice.endMs - slice.startMs).coerceAtLeast(1L)
            val clippedStart = maxOf(slice.startMs, windowStartMs)
            val clippedEnd = minOf(slice.endMs, windowEndMs)
            val overlapMs = (clippedEnd - clippedStart).coerceAtLeast(0L)
            val effectiveDelta = if (overlapMs <= 0L) {
                0L
            } else if (clippedStart == slice.startMs && clippedEnd == slice.endMs) {
                fullDelta
            } else {
                kotlin.math.round(fullDelta.toDouble() * (overlapMs.toDouble() / sliceSpan.toDouble())).toLong()
                    .coerceIn(0L, fullDelta)
            }

            runningTotal += effectiveDelta
            val prevPt = rawPoints.last()
            if (clippedEnd == prevPt.timestampMs) {
                rawPoints[rawPoints.lastIndex] = prevPt.copy(
                    cumulativeBytes = maxOf(prevPt.cumulativeBytes, runningTotal),
                    intervalDeltaBytes = prevPt.intervalDeltaBytes + effectiveDelta,
                    dtMs = prevPt.dtMs + overlapMs,
                    hasDiscontinuityBefore = prevPt.hasDiscontinuityBefore || pendingDiscontinuity
                )
            } else {
                rawPoints.add(
                    CumulativeVolumePoint(
                        timestampMs = clippedEnd,
                        cumulativeBytes = runningTotal,
                        intervalDeltaBytes = effectiveDelta,
                        dtMs = overlapMs.coerceAtLeast(1L),
                        hasDiscontinuityBefore = pendingDiscontinuity
                    )
                )
            }
            pendingDiscontinuity = false
        }

        // Extend horizontal plateau to windowEndMs ("Now")
        if (rawPoints.last().timestampMs < windowEndMs) {
            val gapDt = (windowEndMs - rawPoints.last().timestampMs).coerceAtLeast(1L)
            rawPoints.add(
                CumulativeVolumePoint(
                    timestampMs = windowEndMs,
                    cumulativeBytes = runningTotal,
                    intervalDeltaBytes = 0L,
                    dtMs = gapDt,
                    hasDiscontinuityBefore = false
                )
            )
        }

        val finalPoints = downsampleCumulativePoints(rawPoints, maxRenderPoints)
        return CumulativeVolumeSnapshot(
            range = range,
            metric = metric,
            viewFilter = viewFilter,
            startMs = windowStartMs,
            endMs = windowEndMs,
            totalBytes = runningTotal,
            points = finalPoints,
            hasSession = hasSession || runningTotal > 0L,
            discontinuityCount = discontinuityCount
        )
    }

    /**
     * Downsamples cumulative curve cleanly while preserving:
     * 1) exact zero baseline start point,
     * 2) exact final endpoint cumulative total,
     * 3) strict monotonicity D[i] >= D[i-1],
     * 4) proportional real timestamps via epoch buckets.
     */
    fun downsampleCumulativePoints(
        points: List<CumulativeVolumePoint>,
        maxPoints: Int = 120
    ): List<CumulativeVolumePoint> {
        if (points.size <= maxPoints || maxPoints < 4) return points
        val startMs = points.first().timestampMs
        val endMs = points.last().timestampMs
        val spanMs = (endMs - startMs).coerceAtLeast(1L)
        val bucketMs = (spanMs / (maxPoints - 2).coerceAtLeast(1)).coerceAtLeast(1_000L)

        val out = ArrayList<CumulativeVolumePoint>(maxPoints)
        out.add(points.first())

        var currentBucket = Long.MIN_VALUE
        var bucketLast: CumulativeVolumePoint? = null
        var bucketDeltaSum = 0L
        var bucketDtSum = 0L
        var bucketDisc = false

        fun flushBucket() {
            val last = bucketLast ?: return
            val prevCum = out.last().cumulativeBytes
            out.add(
                CumulativeVolumePoint(
                    timestampMs = last.timestampMs,
                    cumulativeBytes = maxOf(prevCum, last.cumulativeBytes),
                    intervalDeltaBytes = bucketDeltaSum.coerceAtLeast(0L),
                    dtMs = bucketDtSum.coerceAtLeast(1L),
                    hasDiscontinuityBefore = bucketDisc
                )
            )
            bucketLast = null
            bucketDeltaSum = 0L
            bucketDtSum = 0L
            bucketDisc = false
        }

        for (idx in 1 until points.lastIndex) {
            val pt = points[idx]
            val bucketIdx = (pt.timestampMs - startMs).coerceAtLeast(0L) / bucketMs
            if (bucketIdx != currentBucket) {
                flushBucket()
                currentBucket = bucketIdx
            }
            bucketLast = pt
            bucketDeltaSum += pt.intervalDeltaBytes.coerceAtLeast(0L)
            bucketDtSum += pt.dtMs.coerceAtLeast(0L)
            if (pt.hasDiscontinuityBefore) bucketDisc = true
        }
        flushBucket()

        val lastOrig = points.last()
        val prevCum = out.last().cumulativeBytes
        if (out.last().timestampMs == lastOrig.timestampMs) {
            out[out.lastIndex] = lastOrig.copy(
                cumulativeBytes = maxOf(prevCum, lastOrig.cumulativeBytes)
            )
        } else {
            out.add(
                lastOrig.copy(
                    cumulativeBytes = maxOf(prevCum, lastOrig.cumulativeBytes)
                )
            )
        }
        return out
    }
}

