package com.example.domain

import kotlin.math.max

/**
 * Pure presentation-only Adaptive Low-Traffic Interval Grouping & Read-Only View Filter engine.
 *
 * Architectural guarantees:
 * - Raw collected intervals are NEVER merged, deleted, altered, or overwritten.
 * - Canonical threshold formula: thresholdBytes = actualDurationSeconds * thresholdBps / 8.0
 *   (decimal SI: 1 Mbps = 1_000_000 bps -> 125_000 B/s -> 7,500,000 B per 60s interval).
 * - Low-traffic grouping evaluates COMBINED traffic (downloadedBytes + uploadedBytes).
 * - Never groups across transport changes, discontinuities, AMBIGUOUS/UNAVAILABLE samples, or gaps.
 * - Group average speeds are strictly totalBytes / combinedElapsedDurationSeconds (never avg of avgs).
 */
object AdaptiveNetworkGroupingEngine {

    const val DEFAULT_THRESHOLD_BPS: Long = 1_000_000L // 1 Mbps
    const val MIN_THRESHOLD_BPS: Long = 10_000L // 0.01 Mbps (10 kbps)
    const val MAX_THRESHOLD_BPS: Long = 10_000_000_000L // 10 Gbps
    const val DEFAULT_GAP_TOLERANCE_MS: Long = 120_000L // Within single-session grace window; offline time excluded from elapsed dur

    /** Canonical formula: thresholdBytes = actualDurationSeconds * thresholdBps / 8.0 */
    fun computeThresholdBytes(actualDurationMs: Long, thresholdBps: Long): Double {
        if (actualDurationMs <= 0L || thresholdBps <= 0L) return 0.0
        val actualDurationSec = actualDurationMs / 1000.0
        return actualDurationSec * (thresholdBps.toDouble() / 8.0)
    }

    /** Formats threshold nicely in Mbps or kbps using decimal SI units. */
    fun formatThresholdBps(thresholdBps: Long): String {
        val bps = thresholdBps.coerceIn(MIN_THRESHOLD_BPS, MAX_THRESHOLD_BPS)
        val mbps = bps / 1_000_000.0
        return if (mbps >= 1.0) {
            val formatted = if (mbps % 1.0 == 0.0) {
                mbps.toLong().toString()
            } else {
                String.format(java.util.Locale.US, "%.2f", mbps).trimEnd('0').trimEnd('.')
            }
            "$formatted Mbps"
        } else {
            val kbps = bps / 1_000.0
            val formatted = String.format(java.util.Locale.US, "%.0f", kbps)
            "$formatted kbps"
        }
    }

    /** Parses user threshold input expressed in Mbps (e.g. "1", "0.5", "2.5") into bps. */
    fun parseThresholdMbps(input: String): Long? {
        val value = input.trim().toDoubleOrNull() ?: return null
        if (!value.isFinite() || value <= 0.0) return null
        val bps = (value * 1_000_000.0).toLong()
        return if (bps in MIN_THRESHOLD_BPS..MAX_THRESHOLD_BPS) bps else null
    }

    /**
     * Re-aggregates stored history samples cleanly to [targetIntervalSec] (minimum 60s / 1 minute).
     * Initial buckets remain intact as dedicated Initial Bucket entries and are never merged into
     * subsequent full-minute windows.
     */
    fun reaggregateHistorySamples(
        samples: List<NetworkSamplePoint>,
        targetIntervalSec: Int = HistorySampleIntervalOption.MIN_HISTORY_INTERVAL_SEC
    ): List<NetworkSamplePoint> {
        if (samples.isEmpty()) return emptyList()
        val safeIntervalSec = targetIntervalSec.coerceAtLeast(HistorySampleIntervalOption.MIN_HISTORY_INTERVAL_SEC)
        val bucketSpanMs = safeIntervalSec * 1000L
        val sorted = samples.sortedBy { it.intervalStartMs }

        val out = ArrayList<NetworkSamplePoint>(sorted.size)
        var runBucketKey: String? = null
        var runItems = ArrayList<NetworkSamplePoint>()

        fun bucketKeyFor(s: NetworkSamplePoint): String {
            if (s.integrityStatus != SampleIntegrityStatus.VALID) {
                return "NONVALID:${s.intervalStartMs}:${s.id}"
            }
            if (s.isInitialBucket) {
                return "INITIAL:${s.sessionId}"
            }
            val anchorStart = (s.intervalStartMs / bucketSpanMs) * bucketSpanMs
            return "B:$anchorStart:${s.transportType.key}"
        }

        fun flushRun() {
            if (runItems.isEmpty()) return
            if (runItems.size == 1) {
                val single = runItems.first()
                out.add(
                    if (single.configuredIntervalSec < safeIntervalSec && single.integrityStatus == SampleIntegrityStatus.VALID) {
                        single.copy(configuredIntervalSec = safeIntervalSec)
                    } else {
                        single
                    }
                )
            } else {
                val first = runItems.first()
                val last = runItems.last()
                val dl = runItems.sumOf { it.downloadedBytes }
                val ul = runItems.sumOf { it.uploadedBytes }
                val dur = runItems.sumOf { it.actualDurationMs }.coerceAtLeast(1L)
                val hasWifi = runItems.any { it.wifiRxBytes != null || it.wifiTxBytes != null }
                val hasMob = runItems.any { it.mobileRxBytes != null || it.mobileTxBytes != null }
                val wRx = if (hasWifi) runItems.sumOf { it.wifiRxBytes ?: 0L } else null
                val wTx = if (hasWifi) runItems.sumOf { it.wifiTxBytes ?: 0L } else null
                val mRx = if (hasMob) runItems.sumOf { it.mobileRxBytes ?: 0L } else null
                val mTx = if (hasMob) runItems.sumOf { it.mobileTxBytes ?: 0L } else null
                out.add(
                    first.copy(
                        id = first.id,
                        timestampMs = last.intervalEndMs,
                        intervalStartMs = first.intervalStartMs,
                        intervalEndMs = last.intervalEndMs,
                        actualDurationMs = dur,
                        configuredIntervalSec = safeIntervalSec,
                        downloadedBytes = dl,
                        uploadedBytes = ul,
                        wifiRxBytes = wRx,
                        wifiTxBytes = wTx,
                        mobileRxBytes = mRx,
                        mobileTxBytes = mTx,
                        wifiSsid = runItems.mapNotNull { it.wifiSsid }.lastOrNull() ?: first.wifiSsid,
                        isPostRecovery = runItems.any { it.isPostRecovery },
                        isInitialBucket = first.isInitialBucket,
                        bucketLabel = first.bucketLabel
                    )
                )
            }
            runItems.clear()
        }

        for (s in sorted) {
            val key = bucketKeyFor(s)
            if (runBucketKey != null && runBucketKey != key) {
                flushRun()
            }
            runBucketKey = key
            runItems.add(s)
        }
        flushRun()
        return out
    }

    /**
     * Pure read-only projection of stored samples under a [NetworkViewFilter] and optional time window.
     * Isolates AMBIGUOUS and UNAVAILABLE samples from confirmed Wi-Fi/Mobile/Combined totals.
     */
    fun projectSamples(
        samples: List<NetworkSamplePoint>,
        viewFilter: NetworkViewFilter,
        thresholdBps: Long = DEFAULT_THRESHOLD_BPS,
        windowStartMs: Long? = null,
        windowEndMs: Long? = null
    ): List<ProjectedSample> {
        if (samples.isEmpty()) return emptyList()
        val safeThresholdBps = thresholdBps.coerceIn(MIN_THRESHOLD_BPS, MAX_THRESHOLD_BPS)

        val inWindow = samples
            .asSequence()
            .filter { s ->
                val startOk = windowStartMs == null || s.intervalEndMs >= windowStartMs
                val endOk = windowEndMs == null || s.intervalStartMs <= windowEndMs
                startOk && endOk
            }
            .sortedBy { it.intervalStartMs }
            .toList()

        val result = ArrayList<ProjectedSample>(inWindow.size)
        for (s in inWindow) {
            val validIntegrity = s.integrityStatus == SampleIntegrityStatus.VALID
            if (!validIntegrity) continue

            val durMs = s.actualDurationMs.coerceAtLeast(1L)
            val durSec = durMs / 1000.0

            val (effTransport, rx, tx, confirmable) = when (viewFilter) {
                NetworkViewFilter.COMBINED -> when (s.transportType) {
                    TransportAttribution.WIFI -> Quad(
                        TransportAttribution.WIFI,
                        s.wifiRxBytes ?: s.downloadedBytes,
                        s.wifiTxBytes ?: s.uploadedBytes,
                        true
                    )
                    TransportAttribution.MOBILE -> Quad(
                        TransportAttribution.MOBILE,
                        s.mobileRxBytes ?: s.downloadedBytes,
                        s.mobileTxBytes ?: s.uploadedBytes,
                        true
                    )
                    TransportAttribution.BOTH -> {
                        val wrx = s.wifiRxBytes
                        val wtx = s.wifiTxBytes
                        val mrx = s.mobileRxBytes
                        val mtx = s.mobileTxBytes
                        val dl = if (wrx != null && mrx != null) wrx + mrx else s.downloadedBytes
                        val ul = if (wtx != null && mtx != null) wtx + mtx else s.uploadedBytes
                        Quad(TransportAttribution.BOTH, dl, ul, true)
                    }
                    TransportAttribution.AMBIGUOUS,
                    TransportAttribution.UNAVAILABLE -> continue
                }

                NetworkViewFilter.WIFI -> when (s.transportType) {
                    TransportAttribution.WIFI -> Quad(
                        TransportAttribution.WIFI,
                        s.wifiRxBytes ?: s.downloadedBytes,
                        s.wifiTxBytes ?: s.uploadedBytes,
                        true
                    )
                    TransportAttribution.BOTH -> {
                        if (s.wifiRxBytes != null && s.wifiTxBytes != null) {
                            Quad(TransportAttribution.WIFI, s.wifiRxBytes, s.wifiTxBytes, true)
                        } else {
                            continue
                        }
                    }
                    TransportAttribution.MOBILE,
                    TransportAttribution.AMBIGUOUS,
                    TransportAttribution.UNAVAILABLE -> continue
                }

                NetworkViewFilter.MOBILE -> when (s.transportType) {
                    TransportAttribution.MOBILE -> Quad(
                        TransportAttribution.MOBILE,
                        s.mobileRxBytes ?: s.downloadedBytes,
                        s.mobileTxBytes ?: s.uploadedBytes,
                        true
                    )
                    TransportAttribution.BOTH -> {
                        if (s.mobileRxBytes != null && s.mobileTxBytes != null) {
                            Quad(TransportAttribution.MOBILE, s.mobileRxBytes, s.mobileTxBytes, true)
                        } else {
                            continue
                        }
                    }
                    TransportAttribution.WIFI,
                    TransportAttribution.AMBIGUOUS,
                    TransportAttribution.UNAVAILABLE -> continue
                }
            }

            if (!confirmable) continue

            val safeRx = rx.coerceAtLeast(0L)
            val safeTx = tx.coerceAtLeast(0L)
            val combined = safeRx + safeTx
            val thresholdBytes = computeThresholdBytes(durMs, safeThresholdBps)
            val isLowTraffic = combined.toDouble() < thresholdBytes

            result.add(
                ProjectedSample(
                    source = s,
                    intervalNumber = result.size + 1,
                    effectiveTransport = effTransport,
                    downloadedBytes = safeRx,
                    uploadedBytes = safeTx,
                    actualDurationMs = durMs,
                    avgDownloadBytesPerSec = safeRx / durSec,
                    avgUploadBytesPerSec = safeTx / durSec,
                    isConfirmable = true,
                    isLowTraffic = isLowTraffic,
                    thresholdBytesForInterval = thresholdBytes
                )
            )
        }
        return result
    }

    /**
     * Applies Adaptive Low-Traffic Grouping cleanly on top of projected intervals.
     * - [IntervalDisplayMode.SHOW_ALL]: all intervals remain individual.
     * - [IntervalDisplayMode.SMART_GROUPING]: consecutive low-traffic runs of size >= 2 form a LowTrafficGroup.
     * - [IntervalDisplayMode.ACTIVE_ONLY]: omits low-traffic intervals from displayed entries while counting suppressed intervals.
     */
    fun groupIntervals(
        projectedSamples: List<ProjectedSample>,
        displayMode: IntervalDisplayMode,
        gapToleranceMs: Long = DEFAULT_GAP_TOLERANCE_MS
    ): GroupingResult {
        if (projectedSamples.isEmpty()) return GroupingResult()

        if (displayMode == IntervalDisplayMode.SHOW_ALL) {
            val singles = projectedSamples.map { GroupedIntervalEntry.Single(it) }
            return GroupingResult(
                entries = singles,
                visibleIntervalCount = singles.size,
                totalProjectedCount = projectedSamples.size,
                lowTrafficGroupCount = 0,
                groupedIntervalCount = 0,
                suppressedLowTrafficCount = 0
            )
        }

        if (displayMode == IntervalDisplayMode.ACTIVE_ONLY) {
            val activeEntries = mutableListOf<GroupedIntervalEntry>()
            var suppressed = 0
            for (p in projectedSamples) {
                if (p.isLowTraffic) {
                    suppressed++
                } else {
                    activeEntries.add(GroupedIntervalEntry.Single(p))
                }
            }
            return GroupingResult(
                entries = activeEntries,
                visibleIntervalCount = activeEntries.size,
                totalProjectedCount = projectedSamples.size,
                lowTrafficGroupCount = 0,
                groupedIntervalCount = 0,
                suppressedLowTrafficCount = suppressed
            )
        }

        // SMART_GROUPING
        val entries = mutableListOf<GroupedIntervalEntry>()
        val runBuffer = mutableListOf<GroupedIntervalEntry.Single>()
        var groupCounter = 0
        var groupedCountTotal = 0

        fun flushRun() {
            if (runBuffer.isEmpty()) return
            if (runBuffer.size == 1) {
                // Single isolated low-traffic interval stays individual
                entries.add(runBuffer.first())
            } else {
                groupCounter++
                val items = runBuffer.toList()
                val sumDl = items.sumOf { it.sample.downloadedBytes }
                val sumUl = items.sumOf { it.sample.uploadedBytes }
                val sumCombined = sumDl + sumUl
                val sumDurationMs = items.sumOf { it.sample.actualDurationMs }.coerceAtLeast(1L)
                val sumDurationSec = sumDurationMs / 1000.0
                groupedCountTotal += items.size
                entries.add(
                    GroupedIntervalEntry.LowTrafficGroup(
                        groupIndex = groupCounter,
                        intervalCount = items.size,
                        startMs = items.first().sample.startMs,
                        endMs = items.last().sample.endMs,
                        totalElapsedMs = sumDurationMs,
                        downloadedBytes = sumDl,
                        uploadedBytes = sumUl,
                        combinedBytes = sumCombined,
                        avgDownloadBytesPerSec = sumDl / sumDurationSec,
                        avgUploadBytesPerSec = sumUl / sumDurationSec,
                        transportType = items.first().sample.effectiveTransport,
                        items = items
                    )
                )
            }
            runBuffer.clear()
        }

        for (p in projectedSamples) {
            if (!p.isLowTraffic) {
                // Active/normal traffic breaks any active low-traffic run
                flushRun()
                entries.add(GroupedIntervalEntry.Single(p))
                continue
            }

            if (runBuffer.isNotEmpty()) {
                val prev = runBuffer.last().sample
                val sameTransport = p.effectiveTransport == prev.effectiveTransport
                val gapMs = (p.startMs - prev.endMs).coerceAtLeast(0L)
                val contiguous = gapMs <= gapToleranceMs
                if (!sameTransport || !contiguous) {
                    flushRun()
                }
            }
            runBuffer.add(GroupedIntervalEntry.Single(p))
        }
        flushRun()

        return GroupingResult(
            entries = entries,
            visibleIntervalCount = projectedSamples.size,
            totalProjectedCount = projectedSamples.size,
            lowTrafficGroupCount = groupCounter,
            groupedIntervalCount = groupedCountTotal,
            suppressedLowTrafficCount = 0
        )
    }

    /**
     * Computes spike-preserving timestamp-based speed points with explicit discontinuity breaks
     * (never synthesizing fake zeroes over missing/offline/unavailable periods).
     */
    fun buildTimestampGraphPoints(
        projectedSamples: List<ProjectedSample>,
        maxPoints: Int = 140,
        gapToleranceMs: Long = 5_000L
    ): List<TimestampSpeedPoint> {
        val confirmable = projectedSamples.filter { it.isConfirmable }
        if (confirmable.isEmpty()) return emptyList()

        val raw = ArrayList<TimestampSpeedPoint>(confirmable.size)
        for (i in confirmable.indices) {
            val cur = confirmable[i]
            val prev = if (i > 0) confirmable[i - 1] else null
            val hasBreak = prev != null && (
                cur.isPostRecovery ||
                    (cur.startMs - prev.endMs) > gapToleranceMs ||
                    cur.effectiveTransport != prev.effectiveTransport
                )
            raw.add(
                TimestampSpeedPoint(
                    timestampMs = cur.endMs,
                    downloadBytesPerSec = cur.avgDownloadBytesPerSec,
                    uploadBytesPerSec = cur.avgUploadBytesPerSec,
                    transportType = cur.effectiveTransport,
                    breakBefore = hasBreak
                )
            )
        }

        if (raw.size <= maxPoints || maxPoints < 4) return raw

        // Spike-preserving downsampling: keep max download/upload peaks per bucket along with break markers
        val bucketSize = raw.size.toDouble() / maxPoints
        val out = ArrayList<TimestampSpeedPoint>(maxPoints)
        var i = 0
        while (i < maxPoints) {
            val startIdx = (i * bucketSize).toInt().coerceIn(0, raw.lastIndex)
            val endIdx = (((i + 1) * bucketSize).toInt()).coerceIn(startIdx + 1, raw.size)
            val slice = raw.subList(startIdx, endIdx)
            val peakDl = slice.maxOf { it.downloadBytesPerSec }
            val peakUl = slice.maxOf { it.uploadBytesPerSec }
            val anchor = slice.maxBy { max(it.downloadBytesPerSec, it.uploadBytesPerSec) }
            out.add(
                TimestampSpeedPoint(
                    timestampMs = anchor.timestampMs,
                    downloadBytesPerSec = peakDl,
                    uploadBytesPerSec = peakUl,
                    transportType = anchor.transportType,
                    breakBefore = slice.any { it.breakBefore }
                )
            )
            i++
        }
        return out
    }

    fun analyzeSession(
        sessionId: String,
        startTimeMs: Long,
        endTimeMs: Long?,
        status: MonitoringSessionStatus,
        mode: MonitoringMode,
        samples: List<NetworkSamplePoint>,
        transitions: List<TransportTransitionEvent> = emptyList(),
        viewFilter: NetworkViewFilter = NetworkViewFilter.COMBINED,
        displayMode: IntervalDisplayMode = IntervalDisplayMode.SMART_GROUPING,
        thresholdBps: Long = DEFAULT_THRESHOLD_BPS,
        windowStartMs: Long? = null,
        windowEndMs: Long? = null,
        nowMs: Long = System.currentTimeMillis(),
        historyIntervalSec: Int = HistorySampleIntervalOption.MIN_HISTORY_INTERVAL_SEC
    ): NetworkSessionAnalyticsSummary {
        val windowedRaw = samples.filter { s ->
            val sOk = windowStartMs == null || s.intervalEndMs >= windowStartMs
            val eOk = windowEndMs == null || s.intervalStartMs <= windowEndMs
            sOk && eOk
        }
        val effectiveHistorySec = historyIntervalSec.coerceAtLeast(HistorySampleIntervalOption.MIN_HISTORY_INTERVAL_SEC)
        val normalizedSamples = if (
            effectiveHistorySec > HistorySampleIntervalOption.MIN_HISTORY_INTERVAL_SEC ||
            windowedRaw.any { it.configuredIntervalSec < HistorySampleIntervalOption.MIN_HISTORY_INTERVAL_SEC }
        ) {
            reaggregateHistorySamples(windowedRaw, effectiveHistorySec)
        } else {
            windowedRaw
        }

        val projected = projectSamples(
            samples = normalizedSamples,
            viewFilter = viewFilter,
            thresholdBps = thresholdBps,
            windowStartMs = null,
            windowEndMs = null
        )
        val grouping = groupIntervals(projected, displayMode)
        val graphPts = buildTimestampGraphPoints(projected)

        val confirmable = projected.filter { it.isConfirmable }
        val totalDl = confirmable.sumOf { it.downloadedBytes }
        val totalUl = confirmable.sumOf { it.uploadedBytes }
        val totalComb = totalDl + totalUl
        val confirmedDurMs = confirmable.sumOf { it.actualDurationMs }
        val confirmedSec = confirmedDurMs / 1000.0

        val avgDl = if (confirmedSec > 0.0) totalDl / confirmedSec else 0.0
        val avgUl = if (confirmedSec > 0.0) totalUl / confirmedSec else 0.0
        val peakDl = confirmable.maxOfOrNull { it.avgDownloadBytesPerSec } ?: 0.0
        val peakUl = confirmable.maxOfOrNull { it.avgUploadBytesPerSec } ?: 0.0

        val effStart = max(startTimeMs, windowStartMs ?: startTimeMs)
        val rawEnd = endTimeMs ?: nowMs
        val effEnd = minOf(rawEnd, windowEndMs ?: rawEnd)
        val wallDurMs = (effEnd - effStart).coerceAtLeast(0L)

        val wifiCount = windowedRaw.count {
            it.transportType == TransportAttribution.WIFI || it.transportType == TransportAttribution.BOTH
        }
        val mobileCount = windowedRaw.count {
            it.transportType == TransportAttribution.MOBILE || it.transportType == TransportAttribution.BOTH
        }
        val ambigCount = windowedRaw.count {
            it.transportType == TransportAttribution.AMBIGUOUS || it.integrityStatus == SampleIntegrityStatus.AMBIGUOUS
        }
        val unavailCount = windowedRaw.count {
            it.transportType == TransportAttribution.UNAVAILABLE || it.integrityStatus == SampleIntegrityStatus.UNAVAILABLE
        }
        val discontCount = windowedRaw.count {
            it.isPostRecovery ||
                it.integrityStatus == SampleIntegrityStatus.COUNTER_RESET ||
                it.integrityStatus == SampleIntegrityStatus.DISCONTINUITY ||
                it.integrityStatus == SampleIntegrityStatus.INTERFACE_CHANGE
        }

        val filteredTransitions = transitions.filter { tr ->
            val sOk = windowStartMs == null || tr.timestampMs >= windowStartMs
            val eOk = windowEndMs == null || tr.timestampMs <= windowEndMs
            sOk && eOk
        }.sortedBy { it.timestampMs }

        return NetworkSessionAnalyticsSummary(
            sessionId = sessionId,
            startTimeMs = startTimeMs,
            endTimeMs = endTimeMs,
            status = status,
            mode = mode,
            viewFilter = viewFilter,
            displayMode = displayMode,
            thresholdBps = thresholdBps,
            totalDownloadedBytes = totalDl,
            totalUploadedBytes = totalUl,
            totalCombinedBytes = totalComb,
            avgDownloadBytesPerSec = avgDl,
            avgUploadBytesPerSec = avgUl,
            peakDownloadBytesPerSec = peakDl,
            peakUploadBytesPerSec = peakUl,
            confirmedDurationMs = confirmedDurMs,
            wallDurationMs = wallDurMs,
            confirmedSampleCount = confirmable.size,
            ambiguousSampleCount = ambigCount,
            unavailableSampleCount = unavailCount,
            discontinuityCount = discontCount,
            wifiSampleCount = wifiCount,
            mobileSampleCount = mobileCount,
            hasWifiData = wifiCount > 0,
            hasMobileData = mobileCount > 0,
            groupingResult = grouping,
            graphPoints = graphPts,
            transitions = filteredTransitions
        )
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
