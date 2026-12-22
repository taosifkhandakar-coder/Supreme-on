package com.example.overlay

import com.example.domain.RawUidNetworkUsage
import java.util.Locale

enum class FloatingNetActivityStyle(val key: String, val label: String) {
    CURVED_DRIFT("CURVED_DRIFT", "Curved Drift"),
    EDGE_GLIDE("EDGE_GLIDE", "Edge Glide");

    companion object {
        fun fromKey(key: String?): FloatingNetActivityStyle =
            if (key.equals(EDGE_GLIDE.key, ignoreCase = true)) EDGE_GLIDE else CURVED_DRIFT
    }
}

enum class FloatingNetActivityMetric(
    val key: String,
    val label: String,
    val shortLabel: String,
    val symbol: String,
    val mobileOnly: Boolean,
    val requiresActiveLiveMeter: Boolean
) {
    INTERVAL_TOP_APP(
        key = "INTERVAL_TOP_APP",
        label = "Top App Interval Bytes",
        shortLabel = "Top App",
        symbol = "",
        mobileOnly = false,
        requiresActiveLiveMeter = false
    ),
    CURRENT_APP_TODAY(
        key = "CURRENT_APP_TODAY",
        label = "Current App Today",
        shortLabel = "App",
        symbol = "◆",
        mobileOnly = false,
        requiresActiveLiveMeter = false
    ),
    TODAY_TOTAL(
        key = "TODAY_TOTAL",
        label = "Today Total Data",
        shortLabel = "Today",
        symbol = "Σ",
        mobileOnly = false,
        requiresActiveLiveMeter = false
    ),
    TODAY_MOBILE(
        key = "TODAY_MOBILE",
        label = "Today Mobile Data",
        shortLabel = "Mob",
        symbol = "▲",
        mobileOnly = true,
        requiresActiveLiveMeter = false
    ),
    SESSION_MOBILE(
        key = "SESSION_MOBILE",
        label = "Session Mobile Data",
        shortLabel = "Sess",
        symbol = "●",
        mobileOnly = true,
        requiresActiveLiveMeter = true
    );

    companion object {
        const val MAX_SELECTED_METRICS = 5
        val DEFAULT_SELECTED_KEYS: List<String> = listOf(INTERVAL_TOP_APP.key)

        fun fromKey(key: String?): FloatingNetActivityMetric? =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) }

        fun parseSelectedCsv(csv: String?): List<FloatingNetActivityMetric> {
            if (csv.isNullOrBlank()) return listOf(INTERVAL_TOP_APP)
            val parsed = csv.split(",")
                .mapNotNull { fromKey(it) }
                .distinct()
                .take(MAX_SELECTED_METRICS)
            return parsed.ifEmpty { listOf(INTERVAL_TOP_APP) }
        }

        fun serializeCsv(metrics: List<FloatingNetActivityMetric>): String =
            metrics.distinct().take(MAX_SELECTED_METRICS).ifEmpty { listOf(INTERVAL_TOP_APP) }
                .joinToString(",") { it.key }

        fun parseIntervalsCsv(
            csv: String?,
            defaultSec: Int = FloatingNetActivityMath.DEFAULT_INTERVAL_SEC
        ): Map<FloatingNetActivityMetric, Int> {
            val safeDefault = defaultSec.coerceIn(
                FloatingNetActivityMath.MIN_INTERVAL_SEC,
                FloatingNetActivityMath.MAX_INTERVAL_SEC
            )
            val result = mutableMapOf<FloatingNetActivityMetric, Int>()
            if (!csv.isNullOrBlank()) {
                for (entry in csv.split(",")) {
                    val parts = entry.split("=")
                    if (parts.size != 2) continue
                    val metric = fromKey(parts[0]) ?: continue
                    val sec = parts[1].trim().toIntOrNull() ?: continue
                    result[metric] = sec.coerceIn(
                        FloatingNetActivityMath.MIN_INTERVAL_SEC,
                        FloatingNetActivityMath.MAX_INTERVAL_SEC
                    )
                }
            }
            for (m in entries) {
                result.putIfAbsent(m, safeDefault)
            }
            return result
        }

        fun serializeIntervalsCsv(intervals: Map<FloatingNetActivityMetric, Int>): String =
            entries.joinToString(",") { m ->
                val s = (intervals[m] ?: FloatingNetActivityMath.DEFAULT_INTERVAL_SEC).coerceIn(
                    FloatingNetActivityMath.MIN_INTERVAL_SEC,
                    FloatingNetActivityMath.MAX_INTERVAL_SEC
                )
                "${m.key}=$s"
            }

        fun intervalSecFor(
            metric: FloatingNetActivityMetric,
            intervalsCsv: String?,
            defaultSec: Int
        ): Int = parseIntervalsCsv(intervalsCsv, defaultSec)[metric]
            ?: defaultSec.coerceIn(
                FloatingNetActivityMath.MIN_INTERVAL_SEC,
                FloatingNetActivityMath.MAX_INTERVAL_SEC
            )

        fun toggleMetric(
            current: List<FloatingNetActivityMetric>,
            target: FloatingNetActivityMetric
        ): List<FloatingNetActivityMetric> {
            val clean = current.distinct().take(MAX_SELECTED_METRICS)
            return if (target in clean) {
                val next = clean.filterNot { it == target }
                next.ifEmpty { listOf(target) } // Keep at least 1 metric selected
            } else if (clean.size < MAX_SELECTED_METRICS) {
                clean + target
            } else {
                clean
            }
        }

        /**
         * Enforces conditional visibility rules:
         * - [TODAY_MOBILE] shown only when mobile data is ON.
         * - [SESSION_MOBILE] shown only when mobile data is ON and live meter is active.
         */
        fun resolveVisibleMetrics(
            selected: List<FloatingNetActivityMetric>,
            mobileDataActive: Boolean,
            liveMeterActive: Boolean
        ): List<FloatingNetActivityMetric> = selected.distinct().take(MAX_SELECTED_METRICS).filter { metric ->
            when {
                metric.mobileOnly && !mobileDataActive -> false
                metric.requiresActiveLiveMeter && !liveMeterActive -> false
                else -> true
            }
        }
    }
}

/**
 * Pure deterministic selection, formatting, gating, and trajectory math for the GlassWire-inspired
 * Floating Network Activity Indicator.
 *
 * Guarantees:
 * - Every indicator runs for the full 5 seconds (5,000 ms) independently at a smooth, consistent
 *   30 FPS cadence (~33.3 ms step) to minimize CPU/GPU/battery overhead.
 * - Interval byte pills strictly filter out noise below [MIN_INTERVAL_PILL_BYTES] (10 KB = 10,240 B).
 * - KB values render in green (`#4ADE80`); MB / GB values stay white (`#FFFFFF`).
 * - NO text words inside pills — strictly icon + symbol + number/unit only.
 * - CURVED_DRIFT: curves upward & inward from lower-right edge within <= 1/3 usable width.
 * - EDGE_GLIDE: glides straight up hugging the right edge and fades out strictly before reaching
 *   33% of usable height in portrait mode and 50% of usable height in landscape mode.
 */
object FloatingNetActivityMath {

    const val MIN_INTERVAL_SEC = 1
    const val MAX_INTERVAL_SEC = 60
    const val DEFAULT_INTERVAL_SEC = 5
    const val ANIMATION_DURATION_MS = 5_000L
    const val TARGET_FPS = 30
    const val FRAME_INTERVAL_NS = 33_333_333L // ~30 FPS consistent cadence
    const val MIN_INTERVAL_PILL_BYTES = 10_240L // Drop any interval pill < 10 KB
    const val BYTES_PER_MB = 1_048_576L
    const val COLOR_KB_GREEN_HEX = 0xFF4ADE80.toInt()
    const val COLOR_MB_WHITE_HEX = 0xFFFFFFFF.toInt()
    const val MAX_CONCURRENT_PILLS = 10
    const val MAX_SELECTED_METRICS = FloatingNetActivityMetric.MAX_SELECTED_METRICS
    const val PORTRAIT_EDGE_GLIDE_LIMIT = 0.33f
    const val LANDSCAPE_EDGE_GLIDE_LIMIT = 0.50f

    data class TopAppIntervalActivity(
        val uid: Int,
        val packageName: String,
        val totalBytes: Long
    )

    data class FloatingFrameState(
        /** Horizontal offset inward (LEFT) from the right-edge anchor in pixels (>= 0). */
        val inwardOffsetPx: Float,
        /** Vertical offset upward (UP) from the anchor in pixels (>= 0). */
        val upwardOffsetPx: Float,
        /** Continuous scale multiplier (never shrinks before disappearing). */
        val scale: Float,
        /** Smooth opacity (0f -> 1f fade-in, 1f hold, 1f -> 0f fade-out by progress == 1f). */
        val alpha: Float
    )

    /**
     * Returns green for KB values (`< 1 MB`) and white for MB / GB values (`>= 1 MB`).
     */
    fun isKbGreenColor(bytes: Long): Boolean = bytes.coerceAtLeast(0L) < BYTES_PER_MB

    fun resolvePillTextColor(bytes: Long): Int =
        if (isKbGreenColor(bytes)) COLOR_KB_GREEN_HEX else COLOR_MB_WHITE_HEX

    /**
     * Formats symbol-only metric pill text (NO text words — strictly symbol + numeric value/unit).
     */
    fun formatSymbolOnlyMetricText(metric: FloatingNetActivityMetric, bytes: Long): String {
        val value = formatIntervalBytes(bytes)
        return if (metric.symbol.isBlank()) value else "${metric.symbol} $value"
    }

    /**
     * Strictly gates indicator activity against the live network monitor toggles & active transport:
     * - Returns true ONLY if the user's live monitor is enabled for the currently active transport.
     * - If Wi-Fi monitor is OFF, Wi-Fi traffic never wakes/shows the overlay.
     * - If only Mobile monitor is ON, overlay activates strictly while Mobile data is active.
     */
    fun shouldAllowSamplingForActiveTransport(
        wifiMonitorEnabled: Boolean,
        mobileMonitorEnabled: Boolean,
        hasWifiInternet: Boolean,
        hasMobileInternet: Boolean
    ): Boolean {
        if (!wifiMonitorEnabled && !mobileMonitorEnabled) return false
        return (wifiMonitorEnabled && hasWifiInternet) || (mobileMonitorEnabled && hasMobileInternet)
    }

    /**
     * Given previous per-UID cumulative totals and current per-UID cumulative totals for a completed
     * interval, returns the single UID with the highest positive combined delta (rx + tx) that meets
     * [minBytesThreshold] (default [MIN_INTERVAL_PILL_BYTES] = 10 KB).
     */
    fun selectTopIntervalApp(
        previousByUid: Map<Int, Long>,
        currentRows: List<RawUidNetworkUsage>,
        minBytesThreshold: Long = MIN_INTERVAL_PILL_BYTES
    ): TopAppIntervalActivity? {
        if (previousByUid.isEmpty() || currentRows.isEmpty()) return null
        var bestUid = 0
        var bestPkg = ""
        var bestDelta = 0L
        for (row in currentRows) {
            val currentTotal = row.wifiRxBytes.coerceAtLeast(0L) +
                row.wifiTxBytes.coerceAtLeast(0L) +
                row.mobileRxBytes.coerceAtLeast(0L) +
                row.mobileTxBytes.coerceAtLeast(0L)
            val prev = previousByUid[row.uid] ?: 0L
            // Handle counter resets safely (never report bogus spikes or negative deltas)
            val delta = if (currentTotal >= prev) currentTotal - prev else 0L
            if (delta > bestDelta) {
                bestDelta = delta
                bestUid = row.uid
                bestPkg = row.primaryPackageName
            }
        }
        val safeMin = minBytesThreshold.coerceAtLeast(1L)
        if (bestDelta < safeMin || bestPkg.isBlank()) return null
        return TopAppIntervalActivity(
            uid = bestUid,
            packageName = bestPkg,
            totalBytes = bestDelta
        )
    }

    /**
     * Formats transferred interval bytes strictly as a volume (B, KB, MB, GB) — NEVER speed units.
     */
    fun formatIntervalBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b < 1_024L -> "$b B"
            b < 1_048_576L -> {
                val kb = b / 1_024.0
                if (kb >= 10.0) String.format(Locale.US, "%.0f KB", kb)
                else String.format(Locale.US, "%.1f KB", kb)
            }
            b < 1_073_741_824L -> {
                val mb = b / 1_048_576.0
                if (mb >= 10.0) String.format(Locale.US, "%.1f MB", mb)
                else String.format(Locale.US, "%.2f MB", mb)
            }
            else -> String.format(Locale.US, "%.2f GB", b / 1_073_741_824.0)
        }
    }

    /**
     * Evaluates the selected animation style at normalized [rawProgress] in [0f, 1f].
     */
    fun evaluateFloatingFrame(
        rawProgress: Float,
        usableWidthPx: Float,
        usableHeightPx: Float,
        pillWidthPx: Float,
        safeRightMarginPx: Float,
        style: FloatingNetActivityStyle = FloatingNetActivityStyle.CURVED_DRIFT,
        pillHeightPx: Float = 0f,
        bottomAnchorOffsetPx: Float = 0f
    ): FloatingFrameState {
        return when (style) {
            FloatingNetActivityStyle.CURVED_DRIFT -> evaluateCurvedDrift(
                rawProgress = rawProgress,
                usableWidthPx = usableWidthPx,
                usableHeightPx = usableHeightPx,
                pillWidthPx = pillWidthPx,
                safeRightMarginPx = safeRightMarginPx
            )
            FloatingNetActivityStyle.EDGE_GLIDE -> evaluateEdgeGlide(
                rawProgress = rawProgress,
                usableWidthPx = usableWidthPx,
                usableHeightPx = usableHeightPx,
                pillHeightPx = pillHeightPx,
                bottomAnchorOffsetPx = bottomAnchorOffsetPx
            )
        }
    }

    private fun evaluateCurvedDrift(
        rawProgress: Float,
        usableWidthPx: Float,
        usableHeightPx: Float,
        pillWidthPx: Float,
        safeRightMarginPx: Float
    ): FloatingFrameState {
        val p = rawProgress.coerceIn(0f, 1f)
        val maxInwardAllowed = (usableWidthPx / 3f - pillWidthPx - safeRightMarginPx).coerceAtLeast(18f)
        val targetInward = (usableWidthPx * 0.16f).coerceIn(24f, maxInwardAllowed)
        val targetUpward = (usableHeightPx * 0.18f).coerceIn(80f, 260f)

        val t = smoothStep(0f, 1f, p)
        val inv = 1f - t
        val inward = (
            3f * inv * inv * t * (targetInward * 0.18f) +
                3f * inv * t * t * (targetInward * 0.82f) +
                t * t * t * targetInward
            ).coerceIn(0f, maxInwardAllowed)
        val upward = (
            3f * inv * inv * t * (targetUpward * 0.55f) +
                3f * inv * t * t * (targetUpward * 0.68f) +
                t * t * t * targetUpward
            ).coerceAtLeast(0f)

        val growT = smoothStep(0.0f, 0.55f, p)
        val scale = 0.78f + (0.22f * growT)

        val alpha = when {
            p < 0.12f -> smoothStep(0.0f, 0.12f, p)
            p <= 0.78f -> 1f
            else -> 1f - smoothStep(0.78f, 1.0f, p)
        }.coerceIn(0f, 1f)

        return FloatingFrameState(
            inwardOffsetPx = inward,
            upwardOffsetPx = upward,
            scale = scale,
            alpha = alpha
        )
    }

    /**
     * EDGE_GLIDE: starts at the bottom-right side, glides straight up along the right edge, and
     * fades completely invisible in 5 seconds strictly BEFORE reaching:
     * - 33% of usable screen height in portrait mode (usableHeightPx >= usableWidthPx)
     * - 50% of usable screen height in landscape mode (usableWidthPx > usableHeightPx)
     */
    private fun evaluateEdgeGlide(
        rawProgress: Float,
        usableWidthPx: Float,
        usableHeightPx: Float,
        pillHeightPx: Float,
        bottomAnchorOffsetPx: Float
    ): FloatingFrameState {
        val p = rawProgress.coerceIn(0f, 1f)
        val isLandscape = usableWidthPx > usableHeightPx
        val heightLimitFraction = if (isLandscape) LANDSCAPE_EDGE_GLIDE_LIMIT else PORTRAIT_EDGE_GLIDE_LIMIT
        val safetyMarginPx = 6f
        val maxTravel = (usableHeightPx * heightLimitFraction - pillHeightPx - bottomAnchorOffsetPx - safetyMarginPx)
            .coerceAtLeast(24f)

        // Constant-velocity glide produces zero perceived acceleration/jitter at 30 FPS
        val upward = (maxTravel * p).coerceIn(0f, maxTravel)

        val growT = smoothStep(0.0f, 0.14f, p)
        val scale = 0.86f + (0.14f * growT)

        val alpha = when {
            p < 0.10f -> smoothStep(0.0f, 0.10f, p)
            p <= 0.80f -> 1f
            else -> 1f - smoothStep(0.80f, 1.0f, p)
        }.coerceIn(0f, 1f)

        return FloatingFrameState(
            inwardOffsetPx = 0f,
            upwardOffsetPx = upward,
            scale = scale,
            alpha = alpha
        )
    }

    private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return 1f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
