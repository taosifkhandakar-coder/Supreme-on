package com.example.domain

import androidx.room.withTransaction
import com.example.data.db.MonitoringIntervalAppUsageEntity
import com.example.data.db.MonitoringSampleEntity
import com.example.data.db.MonitoringSessionAppUsageEntity
import com.example.data.db.MonitoringSessionEntity
import com.example.data.db.SupremeOnDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/**
 * Repository bridging persistent Room storage (`monitoring_sessions`, `monitoring_samples`)
 * with Supreme ON's pure single-session analytics, crash recovery, and rolling 7-day pruning.
 */
class NetworkSessionRepository(
    private val db: SupremeOnDatabase
) {
    private val dao = db.networkMonitoringDao()

    fun encodeTransitionsJson(transitions: List<TransportTransitionEvent>): String {
        val arr = JSONArray()
        for (ev in transitions) {
            arr.put(
                JSONObject().apply {
                    put("timestampMs", ev.timestampMs)
                    put("fromTransport", ev.fromTransport?.key ?: "")
                    put("toTransport", ev.toTransport.key)
                    put("note", ev.note)
                }
            )
        }
        return arr.toString()
    }

    fun decodeTransitionsJson(json: String?): List<TransportTransitionEvent> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val ts = obj.optLong("timestampMs", 0L)
                    val fromKey = obj.optString("fromTransport", "").takeIf { it.isNotBlank() }
                    val toKey = obj.optString("toTransport", "UNAVAILABLE")
                    val note = obj.optString("note", "")
                    if (ts > 0L) {
                        add(
                            TransportTransitionEvent(
                                timestampMs = ts,
                                fromTransport = fromKey?.let { TransportAttribution.fromKey(it) },
                                toTransport = TransportAttribution.fromKey(toKey),
                                note = note
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun toDomainSample(entity: MonitoringSampleEntity): NetworkSamplePoint = NetworkSamplePoint(
        id = entity.id,
        sessionId = entity.sessionId,
        timestampMs = entity.timestampMs,
        intervalStartMs = entity.intervalStartMs,
        intervalEndMs = entity.intervalEndMs,
        actualDurationMs = entity.actualDurationMs,
        configuredIntervalSec = entity.configuredIntervalSec,
        downloadedBytes = entity.downloadedBytes,
        uploadedBytes = entity.uploadedBytes,
        wifiRxBytes = entity.wifiRxBytes,
        wifiTxBytes = entity.wifiTxBytes,
        mobileRxBytes = entity.mobileRxBytes,
        mobileTxBytes = entity.mobileTxBytes,
        transportType = TransportAttribution.fromKey(entity.transportType),
        integrityStatus = SampleIntegrityStatus.fromKey(entity.integrityStatus),
        networkKey = entity.networkKey,
        wifiSsid = entity.wifiSsid,
        isPostRecovery = entity.isPostRecovery,
        isInitialBucket = entity.isInitialBucket,
        bucketLabel = entity.bucketLabel
    )

    fun toEntitySample(point: NetworkSamplePoint): MonitoringSampleEntity = MonitoringSampleEntity(
        id = point.id,
        sessionId = point.sessionId,
        timestampMs = point.timestampMs,
        intervalStartMs = point.intervalStartMs,
        intervalEndMs = point.intervalEndMs,
        actualDurationMs = point.actualDurationMs,
        configuredIntervalSec = point.configuredIntervalSec,
        downloadedBytes = point.downloadedBytes,
        uploadedBytes = point.uploadedBytes,
        wifiRxBytes = point.wifiRxBytes,
        wifiTxBytes = point.wifiTxBytes,
        mobileRxBytes = point.mobileRxBytes,
        mobileTxBytes = point.mobileTxBytes,
        transportType = point.transportType.key,
        integrityStatus = point.integrityStatus.key,
        networkKey = point.networkKey,
        wifiSsid = point.wifiSsid,
        isPostRecovery = point.isPostRecovery,
        isInitialBucket = point.isInitialBucket,
        bucketLabel = point.bucketLabel
    )

    suspend fun getSessionById(sessionId: String): MonitoringSessionEntity? = dao.getSessionById(sessionId)

    suspend fun getOpenSessions(): List<MonitoringSessionEntity> = dao.getOpenSessionsSync()

    suspend fun getSamplesForSession(sessionId: String): List<NetworkSamplePoint> =
        dao.getSamplesForSessionSync(sessionId).map(::toDomainSample)

    suspend fun getRecentSamplesForSession(sessionId: String, limit: Int): List<NetworkSamplePoint> =
        dao.getRecentSamplesForSessionSync(sessionId, limit)
            .asReversed()
            .map(::toDomainSample)

    fun observeSamplesSince(minTimestampMs: Long): Flow<List<NetworkSamplePoint>> =
        dao.observeSamplesSince(minTimestampMs).map { rows -> rows.map(::toDomainSample) }

    suspend fun upsertSession(session: MonitoringSessionEntity) {
        dao.upsertSession(session)
    }

    suspend fun persistBatchAndTouchSession(
        session: MonitoringSessionEntity,
        samples: List<NetworkSamplePoint>
    ) {
        db.withTransaction {
            dao.upsertSession(session)
            if (samples.isNotEmpty()) {
                dao.insertSamples(samples.map(::toEntitySample))
            }
        }
    }

    suspend fun finalizeSession(
        sessionId: String,
        finalStatus: MonitoringSessionStatus,
        endTimeMs: Long,
        reason: String?,
        transitions: List<TransportTransitionEvent>? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        db.withTransaction {
            val existing = dao.getSessionById(sessionId) ?: return@withTransaction
            val boundedEnd = endTimeMs.coerceAtLeast(existing.startTimeMs)
            dao.upsertSession(
                existing.copy(
                    status = finalStatus.key,
                    endTimeMs = boundedEnd,
                    graceStartedAtMs = null,
                    graceDeadlineMs = null,
                    graceReason = reason,
                    transportTransitionsJson = transitions?.let(::encodeTransitionsJson)
                        ?: existing.transportTransitionsJson,
                    updatedAtMs = nowMs
                )
            )
        }
    }

    /**
     * Compacts completed sub-minute (e.g. 6-second) checkpoints into 60-second (1-minute minimum)
     * history buckets aligned with the session's Initial Bucket + `:00` minute boundaries,
     * and deletes raw 1-second samples and compacted sub-minute rows.
     */
    suspend fun compactSessionSamplesToMinuteMinimum(
        sessionId: String,
        completedBeforeMs: Long,
        sessionStartMs: Long
    ) {
        db.withTransaction {
            dao.deleteOneSecondSamplesForSession(sessionId)
            val allSamples = dao.getSamplesForSessionSync(sessionId)
            val subMinute = allSamples.filter {
                it.configuredIntervalSec < HistorySampleIntervalOption.MIN_HISTORY_INTERVAL_SEC &&
                    it.intervalEndMs <= completedBeforeMs
            }
            if (subMinute.isEmpty()) return@withTransaction

            // Include any pre-existing 60s row in the exact same minute+transport bucket so re-compaction stays additive
            val existingMinuteByKey = allSamples
                .filter { it.configuredIntervalSec >= HistorySampleIntervalOption.MIN_HISTORY_INTERVAL_SEC }
                .groupBy { row ->
                    val bounds = NetworkSessionLifecycleEngine.resolveHistoryBucketBounds(sessionStartMs, row.intervalStartMs)
                    Triple(bounds.startMs, bounds.isInitialBucket, row.transportType)
                }

            val groupedSub = subMinute.groupBy { row ->
                val bounds = NetworkSessionLifecycleEngine.resolveHistoryBucketBounds(sessionStartMs, row.intervalStartMs)
                Triple(bounds.startMs, bounds.isInitialBucket, row.transportType)
            }

            val idsToDelete = mutableListOf<Long>()
            val mergedRows = mutableListOf<MonitoringSampleEntity>()

            for ((key, rows) in groupedSub) {
                val (bucketStartMs, isInitial, transportKey) = key
                val existingRows = existingMinuteByKey[key].orEmpty()
                val combined = (existingRows + rows).sortedBy { it.intervalStartMs }
                idsToDelete.addAll(rows.map { it.id })
                idsToDelete.addAll(existingRows.map { it.id })

                val first = combined.first()
                val last = combined.last()
                val dl = combined.sumOf { it.downloadedBytes }
                val ul = combined.sumOf { it.uploadedBytes }
                val dur = combined.sumOf { it.actualDurationMs }.coerceAtLeast(1L)
                val hasWifi = combined.any { it.wifiRxBytes != null || it.wifiTxBytes != null }
                val hasMob = combined.any { it.mobileRxBytes != null || it.mobileTxBytes != null }
                val wRx = if (hasWifi) combined.sumOf { it.wifiRxBytes ?: 0L } else null
                val wTx = if (hasWifi) combined.sumOf { it.wifiTxBytes ?: 0L } else null
                val mRx = if (hasMob) combined.sumOf { it.mobileRxBytes ?: 0L } else null
                val mTx = if (hasMob) combined.sumOf { it.mobileTxBytes ?: 0L } else null

                mergedRows.add(
                    MonitoringSampleEntity(
                        sessionId = sessionId,
                        timestampMs = last.intervalEndMs,
                        intervalStartMs = minOf(first.intervalStartMs, bucketStartMs).coerceAtLeast(sessionStartMs),
                        intervalEndMs = last.intervalEndMs,
                        actualDurationMs = dur,
                        configuredIntervalSec = HistorySampleIntervalOption.MIN_HISTORY_INTERVAL_SEC,
                        downloadedBytes = dl,
                        uploadedBytes = ul,
                        wifiRxBytes = wRx,
                        wifiTxBytes = wTx,
                        mobileRxBytes = mRx,
                        mobileTxBytes = mTx,
                        transportType = transportKey,
                        integrityStatus = first.integrityStatus,
                        networkKey = last.networkKey,
                        wifiSsid = combined.lastOrNull { !it.wifiSsid.isNullOrBlank() }?.wifiSsid,
                        isPostRecovery = combined.any { it.isPostRecovery },
                        isInitialBucket = isInitial || combined.any { it.isInitialBucket },
                        bucketLabel = if (isInitial || combined.any { it.isInitialBucket }) {
                            NetworkSessionLifecycleEngine.INITIAL_BUCKET_LABEL
                        } else {
                            null
                        }
                    )
                )
            }

            idsToDelete.distinct().chunked(500).forEach { chunk ->
                dao.deleteSamplesByIds(chunk)
            }
            if (mergedRows.isNotEmpty()) {
                dao.insertSamples(mergedRows)
            }
        }
    }

    suspend fun saveSessionAndIntervalAppUsage(
        sessionUsage: List<MonitoringSessionAppUsageEntity>,
        intervalUsage: List<MonitoringIntervalAppUsageEntity>
    ) {
        if (sessionUsage.isEmpty() && intervalUsage.isEmpty()) return
        db.withTransaction {
            if (sessionUsage.isNotEmpty()) {
                dao.upsertSessionAppUsage(sessionUsage)
            }
            if (intervalUsage.isNotEmpty()) {
                dao.upsertIntervalAppUsage(intervalUsage)
            }
        }
    }

    fun observeSessionAppUsage(sessionId: String): Flow<List<MonitoringSessionAppUsageEntity>> =
        dao.observeSessionAppUsage(sessionId)

    fun observeSessionAppUsage(
        sessionId: String,
        viewFilter: NetworkViewFilter
    ): Flow<List<IntervalAppUsageSummary>> =
        dao.observeSessionAppUsage(sessionId).map { rows ->
            rows.map { row ->
                IntervalAppUsageSummary(
                    uid = row.uid,
                    packageName = row.packageName,
                    appName = row.appName,
                    isSystemApp = row.isSystemApp,
                    wifiRxBytes = row.wifiRxBytes,
                    wifiTxBytes = row.wifiTxBytes,
                    mobileRxBytes = row.mobileRxBytes,
                    mobileTxBytes = row.mobileTxBytes
                )
            }
                .filter { it.totalBytesForFilter(viewFilter) > 0L }
                .sortedByDescending { it.totalBytesForFilter(viewFilter) }
        }

    fun observeIntervalAppUsageForSession(sessionId: String): Flow<List<MonitoringIntervalAppUsageEntity>> =
        dao.observeIntervalAppUsageForSession(sessionId)

    suspend fun getTopAppsForIntervalWindow(
        sessionId: String,
        windowStartMs: Long,
        windowEndMs: Long,
        viewFilter: NetworkViewFilter,
        limit: Int = 5
    ): List<IntervalAppUsageSummary> {
        val rows = dao.getIntervalAppUsageInWindowSync(sessionId, windowStartMs, windowEndMs)
        if (rows.isEmpty()) return emptyList()
        return rows
            .groupBy { it.uid }
            .values
            .map { group ->
                val first = group.first()
                IntervalAppUsageSummary(
                    uid = first.uid,
                    packageName = first.packageName,
                    appName = first.appName,
                    isSystemApp = first.isSystemApp,
                    wifiRxBytes = group.sumOf { it.wifiRxBytes },
                    wifiTxBytes = group.sumOf { it.wifiTxBytes },
                    mobileRxBytes = group.sumOf { it.mobileRxBytes },
                    mobileTxBytes = group.sumOf { it.mobileTxBytes }
                )
            }
            .filter { it.totalBytesForFilter(viewFilter) > 0L }
            .sortedByDescending { it.totalBytesForFilter(viewFilter) }
            .take(limit.coerceAtLeast(1))
    }

    /**
     * Rolling live network history cleanup (1 day to 10 years, default 7 days):
     * - Transactional deletion of expired samples & closed sessions older than `nowMs - retentionDays`.
     * - Never deletes an active/open session (ACTIVE / WAITING_FOR_CONNECTION).
     * - No artificial session-count cap.
     * - Zero orphan samples preserved via FK cascade + explicit cleanup check.
     */
    suspend fun pruneRollingSevenDayHistory(
        nowMs: Long = System.currentTimeMillis(),
        retentionDays: Int = NetworkSessionLifecycleEngine.RETENTION_DAYS.toInt()
    ): Pair<Int, Int> {
        val cutoffMs = NetworkSessionLifecycleEngine.retentionCutoffMs(nowMs, retentionDays)
        return db.withTransaction {
            val deletedSamples = dao.deleteExpiredSamplesForClosedSessions(cutoffMs)
            val deletedSessions = dao.deleteExpiredClosedSessions(cutoffMs)
            val deletedOrphans = dao.deleteOrphanSamples()
            (deletedSamples + deletedOrphans) to deletedSessions
        }
    }

    fun observeHistorySessionOverviews(
        viewFilter: NetworkViewFilter,
        windowStartMs: Long,
        windowEndMs: Long,
        thresholdBps: Long = AdaptiveNetworkGroupingEngine.DEFAULT_THRESHOLD_BPS
    ): Flow<List<MonitoringSessionOverview>> {
        return combine(
            dao.observeAllSessions(),
            dao.observeSamplesInWindow(windowStartMs, windowEndMs)
        ) { sessions, rawSamples ->
            val samplesBySession = rawSamples
                .map(::toDomainSample)
                .groupBy { it.sessionId }

            sessions.mapNotNull { sess ->
                val sessStatus = MonitoringSessionStatus.fromKey(sess.status)
                val sessEnd = sess.endTimeMs ?: System.currentTimeMillis()
                val overlapsWindow = sessEnd >= windowStartMs && sess.startTimeMs <= windowEndMs
                val sessSamples = samplesBySession[sess.sessionId].orEmpty()
                if (!overlapsWindow && sessSamples.isEmpty()) return@mapNotNull null

                // Also skip completely empty finished sessions with zero samples that fell before window
                val summary = AdaptiveNetworkGroupingEngine.analyzeSession(
                    sessionId = sess.sessionId,
                    startTimeMs = sess.startTimeMs,
                    endTimeMs = sess.endTimeMs,
                    status = sessStatus,
                    mode = MonitoringMode.fromKey(sess.monitoringMode),
                    samples = sessSamples,
                    transitions = decodeTransitionsJson(sess.transportTransitionsJson),
                    viewFilter = viewFilter,
                    displayMode = IntervalDisplayMode.SHOW_ALL,
                    thresholdBps = thresholdBps,
                    windowStartMs = windowStartMs,
                    windowEndMs = windowEndMs
                )

                if (viewFilter == NetworkViewFilter.WIFI && !summary.hasWifiData && summary.ambiguousSampleCount == 0 && !sessStatus.isOpen) {
                    return@mapNotNull null
                }
                if (viewFilter == NetworkViewFilter.MOBILE && !summary.hasMobileData && summary.ambiguousSampleCount == 0 && !sessStatus.isOpen) {
                    return@mapNotNull null
                }

                val transportLabel = when {
                    summary.hasWifiData && summary.hasMobileData -> "Wi-Fi + Mobile"
                    summary.hasWifiData -> "Wi-Fi"
                    summary.hasMobileData -> "Mobile Data"
                    summary.ambiguousSampleCount > 0 -> "Ambiguous"
                    else -> TransportAttribution.fromKey(sess.lastActiveTransport).label
                }

                MonitoringSessionOverview(
                    sessionId = sess.sessionId,
                    startTimeMs = sess.startTimeMs,
                    endTimeMs = sess.endTimeMs,
                    status = sessStatus,
                    mode = MonitoringMode.fromKey(sess.monitoringMode),
                    totalDownloadedBytes = summary.totalDownloadedBytes,
                    totalUploadedBytes = summary.totalUploadedBytes,
                    totalCombinedBytes = summary.totalCombinedBytes,
                    avgDownloadBytesPerSec = summary.avgDownloadBytesPerSec,
                    avgUploadBytesPerSec = summary.avgUploadBytesPerSec,
                    confirmedDurationMs = summary.confirmedDurationMs,
                    wallDurationMs = summary.wallDurationMs,
                    confirmedSampleCount = summary.confirmedSampleCount,
                    ambiguousSampleCount = summary.ambiguousSampleCount,
                    unavailableSampleCount = summary.unavailableSampleCount,
                    discontinuityCount = maxOf(sess.discontinuityCount, summary.discontinuityCount),
                    hasWifi = summary.hasWifiData,
                    hasMobile = summary.hasMobileData,
                    transportSummaryLabel = transportLabel
                )
            }
        }
    }

    fun observeSessionDetails(
        sessionId: String,
        viewFilter: NetworkViewFilter,
        displayMode: IntervalDisplayMode,
        thresholdBps: Long,
        windowStartMs: Long? = null,
        windowEndMs: Long? = null,
        historyInterval: HistorySampleIntervalOption = HistorySampleIntervalOption.ONE_MINUTE
    ): Flow<NetworkSessionAnalyticsSummary?> {
        return combine(
            dao.observeSessionById(sessionId),
            dao.observeSamplesForSession(sessionId)
        ) { sess, sampleEntities ->
            if (sess == null) return@combine null
            val domainSamples = sampleEntities.map(::toDomainSample)
            val transitions = decodeTransitionsJson(sess.transportTransitionsJson)
            val summary = AdaptiveNetworkGroupingEngine.analyzeSession(
                sessionId = sess.sessionId,
                startTimeMs = sess.startTimeMs,
                endTimeMs = sess.endTimeMs,
                status = MonitoringSessionStatus.fromKey(sess.status),
                mode = MonitoringMode.fromKey(sess.monitoringMode),
                samples = domainSamples,
                transitions = transitions,
                viewFilter = viewFilter,
                displayMode = displayMode,
                thresholdBps = thresholdBps,
                windowStartMs = windowStartMs,
                windowEndMs = windowEndMs,
                historyIntervalSec = historyInterval.seconds
            )
            summary.copy(
                discontinuityCount = maxOf(sess.discontinuityCount, summary.discontinuityCount)
            )
        }
    }
}
