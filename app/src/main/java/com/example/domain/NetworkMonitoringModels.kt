package com.example.domain

enum class TransportAttribution(val key: String, val label: String) {
    WIFI("WIFI", "Wi-Fi"),
    MOBILE("MOBILE", "Mobile Data"),
    BOTH("BOTH", "Wi-Fi + Mobile"),
    AMBIGUOUS("AMBIGUOUS", "Ambiguous"),
    UNAVAILABLE("UNAVAILABLE", "Unavailable");

    companion object {
        fun fromKey(key: String?): TransportAttribution =
            entries.firstOrNull { it.key == key } ?: UNAVAILABLE
    }
}

enum class SampleIntegrityStatus(val key: String, val label: String) {
    VALID("VALID", "Verified"),
    COUNTER_RESET("COUNTER_RESET", "Counter Reset"),
    INTERFACE_CHANGE("INTERFACE_CHANGE", "Interface Switch"),
    DISCONTINUITY("DISCONTINUITY", "Discontinuity"),
    AMBIGUOUS("AMBIGUOUS", "Ambiguous"),
    UNAVAILABLE("UNAVAILABLE", "Unavailable");

    companion object {
        fun fromKey(key: String?): SampleIntegrityStatus =
            entries.firstOrNull { it.key == key } ?: UNAVAILABLE
    }
}

enum class IntervalDisplayMode(val key: String, val label: String) {
    SHOW_ALL("SHOW_ALL", "Show All Intervals"),
    SMART_GROUPING("SMART_GROUPING", "Smart Grouping"),
    ACTIVE_ONLY("ACTIVE_ONLY", "Active Traffic Only");

    companion object {
        fun fromKey(key: String?): IntervalDisplayMode =
            entries.firstOrNull { it.key == key } ?: SMART_GROUPING
    }
}

enum class NetworkViewFilter(val key: String, val label: String) {
    COMBINED("COMBINED", "Combined"),
    WIFI("WIFI", "Wi-Fi"),
    MOBILE("MOBILE", "Mobile Data");

    companion object {
        fun fromKey(key: String?): NetworkViewFilter =
            entries.firstOrNull { it.key == key } ?: COMBINED
    }
}

enum class CumulativeTransportFilter(val key: String, val label: String) {
    ALL("ALL", "All networks"),
    WIFI("WIFI", "Wi-Fi"),
    MOBILE("MOBILE", "Mobile");

    companion object {
        fun fromKey(key: String?): CumulativeTransportFilter =
            entries.firstOrNull { it.key == key } ?: ALL
    }
}

enum class MonitoringSessionStatus(val key: String, val label: String) {
    OFF("OFF", "OFF"),
    ACTIVE("ACTIVE", "ACTIVE"),
    WAITING_FOR_CONNECTION("WAITING_FOR_CONNECTION", "WAITING FOR CONNECTION"),
    INTERRUPTED("INTERRUPTED", "INTERRUPTED"),
    FINALIZED("FINALIZED", "Completed"),
    STOPPED_BY_USER("STOPPED_BY_USER", "Stopped");

    val isOpen: Boolean
        get() = this == ACTIVE || this == WAITING_FOR_CONNECTION

    companion object {
        fun fromKey(key: String?): MonitoringSessionStatus =
            entries.firstOrNull { it.key == key } ?: FINALIZED
    }
}

enum class NetworkConnectionState(val key: String, val label: String) {
    STOPPED("STOPPED", "Stopped"),
    WIFI_ACTIVE("WIFI_ACTIVE", "Wi-Fi Active"),
    MOBILE_ACTIVE("MOBILE_ACTIVE", "Mobile Active"),
    NETWORK_SWITCHING("NETWORK_SWITCHING", "Switching"),
    MULTIPLE_NETWORKS_AVAILABLE("MULTIPLE_NETWORKS_AVAILABLE", "Multiple Networks");

    val isActive: Boolean
        get() = this == WIFI_ACTIVE || this == MOBILE_ACTIVE || this == MULTIPLE_NETWORKS_AVAILABLE || this == NETWORK_SWITCHING

    companion object {
        fun fromKey(key: String?): NetworkConnectionState =
            entries.firstOrNull { it.key == key } ?: STOPPED
    }
}

enum class MonitoringMode(val key: String, val label: String) {
    KEEP_ON("KEEP_ON", "Wi-Fi + Mobile Data"),
    WIFI_ONLY("WIFI_ONLY", "Wi-Fi Only"),
    MOBILE_ONLY("MOBILE_ONLY", "Mobile Data Only"),
    OFF("OFF", "Off");

    companion object {
        fun fromKey(key: String?): MonitoringMode =
            entries.firstOrNull { it.key == key } ?: MOBILE_ONLY

        fun fromTransportToggles(wifiEnabled: Boolean, mobileEnabled: Boolean): MonitoringMode = when {
            wifiEnabled && mobileEnabled -> KEEP_ON
            wifiEnabled -> WIFI_ONLY
            mobileEnabled -> MOBILE_ONLY
            else -> OFF
        }
    }
}

enum class MonitoringHistoryTimeFilter(val label: String) {
    TODAY("Today"),
    LAST_24_HOURS("Last 24 hours"),
    LAST_7_DAYS("Last 7 days"),
    CUSTOM("Custom")
}

enum class NetworkSortOrder(val key: String, val label: String, val shortLabel: String) {
    DESCENDING("DESCENDING", "Newest First", "Desc"),
    ASCENDING("ASCENDING", "Oldest First", "Asc");

    fun toggled(): NetworkSortOrder = if (this == DESCENDING) ASCENDING else DESCENDING

    companion object {
        fun fromKey(key: String?): NetworkSortOrder =
            entries.firstOrNull { it.key == key } ?: DESCENDING
    }
}

enum class HistorySampleIntervalOption(val seconds: Int, val shortLabel: String, val label: String) {
    ONE_MINUTE(60, "1m", "1 min"),
    FIVE_MINUTES(300, "5m", "5 min"),
    FIFTEEN_MINUTES(900, "15m", "15 min"),
    ONE_HOUR(3600, "1h", "1 hour");

    companion object {
        const val MIN_HISTORY_INTERVAL_SEC = 60
    }
}

data class IntervalAppUsageSummary(
    val uid: Int,
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val wifiRxBytes: Long,
    val wifiTxBytes: Long,
    val mobileRxBytes: Long,
    val mobileTxBytes: Long
) {
    val wifiTotalBytes: Long get() = wifiRxBytes + wifiTxBytes
    val mobileTotalBytes: Long get() = mobileRxBytes + mobileTxBytes
    val downloadedBytesForCombined: Long get() = wifiRxBytes + mobileRxBytes
    val uploadedBytesForCombined: Long get() = wifiTxBytes + mobileTxBytes
    val combinedTotalBytes: Long get() = wifiTotalBytes + mobileTotalBytes

    fun bytesForFilter(filter: NetworkViewFilter): Pair<Long, Long> = when (filter) {
        NetworkViewFilter.COMBINED -> downloadedBytesForCombined to uploadedBytesForCombined
        NetworkViewFilter.WIFI -> wifiRxBytes to wifiTxBytes
        NetworkViewFilter.MOBILE -> mobileRxBytes to mobileTxBytes
    }

    fun totalBytesForFilter(filter: NetworkViewFilter): Long {
        val (rx, tx) = bytesForFilter(filter)
        return rx + tx
    }
}

data class NetworkSamplePoint(
    val id: Long = 0L,
    val sessionId: String,
    val timestampMs: Long,
    val intervalStartMs: Long,
    val intervalEndMs: Long,
    val actualDurationMs: Long,
    val configuredIntervalSec: Int,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val transportType: TransportAttribution,
    val integrityStatus: SampleIntegrityStatus = SampleIntegrityStatus.VALID,
    val networkKey: String = "",
    val wifiSsid: String? = null,
    val isPostRecovery: Boolean = false,
    val isInitialBucket: Boolean = false,
    val bucketLabel: String? = null
) {
    val combinedBytes: Long get() = downloadedBytes + uploadedBytes
}

data class ProjectedSample(
    val source: NetworkSamplePoint,
    val intervalNumber: Int,
    val effectiveTransport: TransportAttribution,
    val downloadedBytes: Long,
    val uploadedBytes: Long,
    val actualDurationMs: Long,
    val avgDownloadBytesPerSec: Double,
    val avgUploadBytesPerSec: Double,
    val isConfirmable: Boolean,
    val isLowTraffic: Boolean,
    val thresholdBytesForInterval: Double
) {
    val combinedBytes: Long get() = downloadedBytes + uploadedBytes
    val avgCombinedBytesPerSec: Double get() = avgDownloadBytesPerSec + avgUploadBytesPerSec
    val startMs: Long get() = source.intervalStartMs
    val endMs: Long get() = source.intervalEndMs
    val integrityStatus: SampleIntegrityStatus get() = source.integrityStatus
    val isPostRecovery: Boolean get() = source.isPostRecovery
    val isInitialBucket: Boolean get() = source.isInitialBucket
    val bucketLabel: String? get() = source.bucketLabel
}

sealed interface GroupedIntervalEntry {
    data class Single(
        val sample: ProjectedSample
    ) : GroupedIntervalEntry

    data class LowTrafficGroup(
        val groupIndex: Int,
        val intervalCount: Int,
        val startMs: Long,
        val endMs: Long,
        val totalElapsedMs: Long,
        val downloadedBytes: Long,
        val uploadedBytes: Long,
        val combinedBytes: Long,
        val avgDownloadBytesPerSec: Double,
        val avgUploadBytesPerSec: Double,
        val transportType: TransportAttribution,
        val items: List<Single>
    ) : GroupedIntervalEntry {
        val avgCombinedBytesPerSec: Double get() = avgDownloadBytesPerSec + avgUploadBytesPerSec
    }
}

data class GroupingResult(
    val entries: List<GroupedIntervalEntry> = emptyList(),
    val visibleIntervalCount: Int = 0,
    val totalProjectedCount: Int = 0,
    val lowTrafficGroupCount: Int = 0,
    val groupedIntervalCount: Int = 0,
    val suppressedLowTrafficCount: Int = 0
)

data class TransportTransitionEvent(
    val timestampMs: Long,
    val fromTransport: TransportAttribution?,
    val toTransport: TransportAttribution,
    val note: String = ""
)

data class TimestampSpeedPoint(
    val timestampMs: Long,
    val downloadBytesPerSec: Double,
    val uploadBytesPerSec: Double,
    val transportType: TransportAttribution,
    val breakBefore: Boolean = false
)

data class NetworkSessionAnalyticsSummary(
    val sessionId: String = "",
    val startTimeMs: Long = 0L,
    val endTimeMs: Long? = null,
    val status: MonitoringSessionStatus = MonitoringSessionStatus.OFF,
    val mode: MonitoringMode = MonitoringMode.MOBILE_ONLY,
    val viewFilter: NetworkViewFilter = NetworkViewFilter.COMBINED,
    val displayMode: IntervalDisplayMode = IntervalDisplayMode.SMART_GROUPING,
    val thresholdBps: Long = 1_000_000L,
    val totalDownloadedBytes: Long = 0L,
    val totalUploadedBytes: Long = 0L,
    val totalCombinedBytes: Long = 0L,
    val avgDownloadBytesPerSec: Double = 0.0,
    val avgUploadBytesPerSec: Double = 0.0,
    val peakDownloadBytesPerSec: Double = 0.0,
    val peakUploadBytesPerSec: Double = 0.0,
    val confirmedDurationMs: Long = 0L,
    val wallDurationMs: Long = 0L,
    val confirmedSampleCount: Int = 0,
    val ambiguousSampleCount: Int = 0,
    val unavailableSampleCount: Int = 0,
    val discontinuityCount: Int = 0,
    val wifiSampleCount: Int = 0,
    val mobileSampleCount: Int = 0,
    val hasWifiData: Boolean = false,
    val hasMobileData: Boolean = false,
    val groupingResult: GroupingResult = GroupingResult(),
    val graphPoints: List<TimestampSpeedPoint> = emptyList(),
    val transitions: List<TransportTransitionEvent> = emptyList()
)

data class MonitoringSessionOverview(
    val sessionId: String,
    val startTimeMs: Long,
    val endTimeMs: Long?,
    val status: MonitoringSessionStatus,
    val mode: MonitoringMode,
    val totalDownloadedBytes: Long,
    val totalUploadedBytes: Long,
    val totalCombinedBytes: Long,
    val avgDownloadBytesPerSec: Double,
    val avgUploadBytesPerSec: Double,
    val confirmedDurationMs: Long,
    val wallDurationMs: Long,
    val confirmedSampleCount: Int,
    val ambiguousSampleCount: Int,
    val unavailableSampleCount: Int,
    val discontinuityCount: Int,
    val hasWifi: Boolean,
    val hasMobile: Boolean,
    val transportSummaryLabel: String
)

data class MonitoringLiveStateSnapshot(
    val sessionId: String? = null,
    val status: MonitoringSessionStatus = MonitoringSessionStatus.OFF,
    val connectionState: NetworkConnectionState = NetworkConnectionState.STOPPED,
    val mode: MonitoringMode = MonitoringMode.MOBILE_ONLY,
    val activeTransport: TransportAttribution = TransportAttribution.UNAVAILABLE,
    val hasWifiInternet: Boolean = false,
    val hasMobileInternet: Boolean = false,
    val simultaneousNetworksActive: Boolean = false,
    val isSpeedStale: Boolean = false,
    val sessionMobileBytes: Long = 0L,
    val sessionWifiBytes: Long = 0L,
    val measurementPolicy: String = "DEFAULT_WITH_DECOMPOSED_INTERFACES",
    val sessionStartTimeMs: Long = 0L,
    val elapsedDurationMs: Long = 0L,
    val graceStartedAtMs: Long? = null,
    val graceDeadlineMs: Long? = null,
    val graceRemainingSec: Int? = null,
    val graceReason: String? = null,
    val lastVerifiedSampleAtMs: Long = 0L,
    val discontinuityCount: Int = 0,
    val statusNote: String? = null
)

enum class CumulativeVolumeRange(
    val key: String,
    val label: String,
    val durationMs: Long?
) {
    FIVE_MIN("5M", "5m", 300_000L),
    FIFTEEN_MIN("15M", "15m", 900_000L),
    ONE_HOUR("1H", "1h", 3_600_000L),
    SIX_HOURS("6H", "6h", 21_600_000L),
    TWENTY_FOUR_HOURS("24H", "24h", 86_400_000L),
    CURRENT_SESSION("SESSION", "Current Session", null);

    companion object {
        fun fromKey(key: String?): CumulativeVolumeRange =
            entries.firstOrNull { it.key == key } ?: CURRENT_SESSION
    }
}

enum class CumulativeVolumeMetric(
    val key: String,
    val label: String,
    val arrow: String
) {
    DOWNLOAD("DOWNLOAD", "Download", "↓"),
    UPLOAD("UPLOAD", "Upload", "↑"),
    COMBINED("COMBINED", "Combined", "⇅");

    companion object {
        fun fromKey(key: String?): CumulativeVolumeMetric =
            entries.firstOrNull { it.key == key } ?: DOWNLOAD
    }
}

data class CumulativeVolumePoint(
    val timestampMs: Long,
    val cumulativeBytes: Long,
    val intervalDeltaBytes: Long,
    val dtMs: Long,
    val hasDiscontinuityBefore: Boolean = false
)

data class CumulativeVolumeSnapshot(
    val range: CumulativeVolumeRange = CumulativeVolumeRange.CURRENT_SESSION,
    val metric: CumulativeVolumeMetric = CumulativeVolumeMetric.DOWNLOAD,
    val viewFilter: NetworkViewFilter = NetworkViewFilter.COMBINED,
    val startMs: Long = 0L,
    val endMs: Long = 0L,
    val totalBytes: Long = 0L,
    val points: List<CumulativeVolumePoint> = emptyList(),
    val hasSession: Boolean = false,
    val discontinuityCount: Int = 0
)

