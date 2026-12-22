package com.example.domain

import androidx.room.withTransaction
import com.example.data.db.AppIdentityEntity
import com.example.data.db.BatteryHealthRecordEntity
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.EstimatedTrueBatteryAppEntity
import com.example.data.db.EstimatedTrueBatteryDeviceEntity
import com.example.data.db.ExternalPowerEventEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.MonitoringEventEntity
import com.example.data.db.MonitoringIntervalAppUsageEntity
import com.example.data.db.MonitoringSampleEntity
import com.example.data.db.MonitoringSessionAppUsageEntity
import com.example.data.db.MonitoringSessionEntity
import com.example.data.db.PowerSources
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.RecoveredAppCoverageHourEntity
import com.example.data.db.RecoveredCoverageHourEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.TrueBatteryCheckpointEntity
import com.example.data.db.TrueBatteryHourlyAppEntity
import com.example.data.db.TrueBatteryHourlyDeviceEntity
import com.example.data.db.UsbConnectionEventEntity
import com.example.data.db.UsbDeviceEntity
import kotlin.math.abs

data class TimeInterval(
    val start: Long,
    val end: Long
) {
    val durationMs: Long get() = (end - start).coerceAtLeast(0L)
}

data class BackupDataset(
    val appIdentities: List<AppIdentityEntity> = emptyList(),
    val rawForegroundSessions: List<RawForegroundSessionEntity> = emptyList(),
    val rawScreenSessions: List<RawScreenSessionEntity> = emptyList(),
    val rawBatterySamples: List<RawBatterySampleEntity> = emptyList(),
    val hourlyAppAggregates: List<HourlyAppAggregateEntity> = emptyList(),
    val hourlyDeviceAggregates: List<HourlyDeviceAggregateEntity> = emptyList(),
    val dailyAggregates: List<DailyAggregateEntity> = emptyList(),
    val batterySessions: List<BatterySessionEntity> = emptyList(),
    val batteryHealthRecords: List<BatteryHealthRecordEntity> = emptyList(),
    val usbDevices: List<UsbDeviceEntity> = emptyList(),
    val usbConnectionEvents: List<UsbConnectionEventEntity> = emptyList(),
    val externalPowerEvents: List<ExternalPowerEventEntity> = emptyList(),
    val monitoringEvents: List<MonitoringEventEntity> = emptyList(),
    val trueBatteryHourlyApps: List<TrueBatteryHourlyAppEntity> = emptyList(),
    val trueBatteryHourlyDevices: List<TrueBatteryHourlyDeviceEntity> = emptyList(),
    val trueBatteryCheckpoints: List<TrueBatteryCheckpointEntity> = emptyList(),
    val monitoringSessions: List<MonitoringSessionEntity> = emptyList(),
    val monitoringSamples: List<MonitoringSampleEntity> = emptyList(),
    val monitoringSessionAppUsage: List<MonitoringSessionAppUsageEntity> = emptyList(),
    val monitoringIntervalAppUsage: List<MonitoringIntervalAppUsageEntity> = emptyList(),
    val measuredCoverageHours: List<MeasuredCoverageHourEntity> = emptyList(),
    val recoveredCoverageHours: List<RecoveredCoverageHourEntity> = emptyList(),
    val recoveredAppCoverageHours: List<RecoveredAppCoverageHourEntity> = emptyList(),
    val recoveredHourlyAppScreen: List<RecoveredHourlyAppScreenEntity> = emptyList(),
    val recoveredHourlyDeviceScreen: List<RecoveredHourlyDeviceScreenEntity> = emptyList(),
    val recoveredDailyScreen: List<RecoveredDailyScreenEntity> = emptyList(),
    val estimatedHourlyApps: List<EstimatedHourlyAppEntity> = emptyList(),
    val estimatedHourlyDevices: List<EstimatedHourlyDeviceEntity> = emptyList(),
    val estimatedDaily: List<EstimatedDailyEntity> = emptyList(),
    val estimatedTrueBatteryApps: List<EstimatedTrueBatteryAppEntity> = emptyList(),
    val estimatedTrueBatteryDevices: List<EstimatedTrueBatteryDeviceEntity> = emptyList()
) {
    fun totalRecordCount(): Int =
        appIdentities.size +
            rawForegroundSessions.size +
            rawScreenSessions.size +
            rawBatterySamples.size +
            hourlyAppAggregates.size +
            hourlyDeviceAggregates.size +
            dailyAggregates.size +
            batterySessions.size +
            batteryHealthRecords.size +
            usbDevices.size +
            usbConnectionEvents.size +
            externalPowerEvents.size +
            monitoringEvents.size +
            trueBatteryHourlyApps.size +
            trueBatteryHourlyDevices.size +
            trueBatteryCheckpoints.size +
            monitoringSessions.size +
            monitoringSamples.size +
            monitoringSessionAppUsage.size +
            monitoringIntervalAppUsage.size +
            measuredCoverageHours.size +
            recoveredHourlyAppScreen.size +
            recoveredHourlyDeviceScreen.size +
            recoveredDailyScreen.size +
            estimatedHourlyApps.size +
            estimatedHourlyDevices.size +
            estimatedDaily.size +
            estimatedTrueBatteryApps.size +
            estimatedTrueBatteryDevices.size
}

data class RestoreCategorySummary(
    val category: String,
    val foundInBackup: Int,
    val toImport: Int,
    val splitSlices: Int,
    val preservedExisting: Int,
    val duplicatesSkipped: Int,
    val conflictsDetected: Int,
    val invalidOrUnsupported: Int
)

data class RestoreMergePreview(
    val totalRecordsFound: Int,
    val newRecordsToImport: Int,
    val splitIntervalsToImport: Int,
    val existingRecordsToPreserve: Int,
    val duplicateRecordsToSkip: Int,
    val conflictingRecordsDetected: Int,
    val invalidOrUnsupportedRecords: Int,
    val categories: List<RestoreCategorySummary>,
    val finalizedOpenSessions: Int = 0
) {
    val isEmptyBackup: Boolean get() = totalRecordsFound == 0
}

data class RestoreMergeReport(
    val successfullyImported: Int,
    val splitSlicesImported: Int,
    val preservedExisting: Int,
    val skippedDuplicates: Int,
    val unresolvedConflicts: Int,
    val failedRecords: Int,
    val invalidOrUnsupported: Int,
    val categories: List<RestoreCategorySummary>,
    val datesWithNewHourlyData: Set<String>,
    val datesWithNewBatteryOrUsb: Set<String>,
    val hasUnaggregatedRaw: Boolean,
    val summaryMessage: String,
    val finalizedOpenSessions: Int = 0,
    val settingsRestored: Boolean = false,
    val restoredSettingsCount: Int = 0
)

data class PlannedBatterySessionImport(
    val session: BatterySessionEntity,
    val samples: List<RawBatterySampleEntity>,
    val healthRecord: BatteryHealthRecordEntity?
)

data class MergePlan(
    val preview: RestoreMergePreview,
    val appIdentitiesToInsert: List<AppIdentityEntity>,
    val batterySessionImports: List<PlannedBatterySessionImport>,
    val rawScreenToInsert: List<RawScreenSessionEntity>,
    val rawForegroundToInsert: List<RawForegroundSessionEntity>,
    val hourlyAppToInsert: List<HourlyAppAggregateEntity>,
    val hourlyDeviceToInsert: List<HourlyDeviceAggregateEntity>,
    val dailyToInsert: List<DailyAggregateEntity>,
    val usbDevicesToInsert: List<UsbDeviceEntity>,
    val usbEventsToInsert: List<UsbConnectionEventEntity>,
    val usbDeviceKeysToRecount: Set<String>,
    val externalPowerToInsert: List<ExternalPowerEventEntity>,
    val monitoringEventsToInsert: List<MonitoringEventEntity>,
    val trueBatteryAppToInsert: List<TrueBatteryHourlyAppEntity> = emptyList(),
    val trueBatteryDeviceToInsert: List<TrueBatteryHourlyDeviceEntity> = emptyList(),
    val trueBatteryCheckpointsToInsert: List<TrueBatteryCheckpointEntity> = emptyList(),
    val monitoringSessionsToInsert: List<MonitoringSessionEntity> = emptyList(),
    val monitoringSamplesToInsert: List<MonitoringSampleEntity> = emptyList(),
    val monitoringSessionAppUsageToInsert: List<MonitoringSessionAppUsageEntity> = emptyList(),
    val monitoringIntervalAppUsageToInsert: List<MonitoringIntervalAppUsageEntity> = emptyList(),
    val measuredCoverageToUpsert: List<MeasuredCoverageHourEntity> = emptyList(),
    val recoveredCoverageToUpsert: List<RecoveredCoverageHourEntity> = emptyList(),
    val recoveredAppCoverageToUpsert: List<RecoveredAppCoverageHourEntity> = emptyList(),
    val recoveredHourlyAppToInsert: List<RecoveredHourlyAppScreenEntity> = emptyList(),
    val recoveredHourlyDeviceToInsert: List<RecoveredHourlyDeviceScreenEntity> = emptyList(),
    val recoveredDailyToInsert: List<RecoveredDailyScreenEntity> = emptyList(),
    val estimatedHourlyAppToUpsert: List<EstimatedHourlyAppEntity> = emptyList(),
    val estimatedHourlyDeviceToUpsert: List<EstimatedHourlyDeviceEntity> = emptyList(),
    val estimatedDailyToUpsert: List<EstimatedDailyEntity> = emptyList(),
    val estimatedTrueBatteryAppToUpsert: List<EstimatedTrueBatteryAppEntity> = emptyList(),
    val estimatedTrueBatteryDeviceToUpsert: List<EstimatedTrueBatteryDeviceEntity> = emptyList(),
    val compactMonitoringSessionIds: Set<String> = emptySet(),
    val rawScreenIdsToMarkAggregated: List<Long> = emptyList(),
    val rawForegroundIdsToMarkAggregated: List<Long> = emptyList(),
    val datesWithNewHourlyData: Set<String>,
    val datesWithNewBatteryOrUsb: Set<String>,
    val hasUnaggregatedRaw: Boolean
)

/**
 * Dynamic, non-destructive, record- and timeline-level backup merge engine.
 *
 * Guarantees:
 * - Existing database records are NEVER wiped or overwritten by conflicting backup entries.
 * - Missing timelines (Scenario A) and non-overlapping timelines (Scenario C) are imported in full.
 * - Partially overlapping intervals (Scenario B) preserve existing intervals and split & import only
 *   the genuinely missing portion when underlying telemetry supports reliable splitting (never fabricating data).
 * - Repeated restores over multiple backups are idempotent and prevent duplicate records.
 */
object IntelligentBackupMergeEngine {
    private const val EXACT_TIME_TOLERANCE_MS = 2_000L
    private const val SESSION_EXACT_TOLERANCE_MS = 1_000L
    private const val MIN_BATTERY_SPLIT_SLICE_MS = 5_000L
    private const val MIN_GENERIC_SPLIT_SLICE_MS = 1_000L

    private val LOCAL_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun mergeSortedIntervals(intervals: List<TimeInterval>): List<TimeInterval> {
        val valid = intervals.filter { it.end > it.start }.sortedBy { it.start }
        if (valid.isEmpty()) return emptyList()
        val out = mutableListOf(valid.first())
        for (i in 1 until valid.size) {
            val cur = valid[i]
            val last = out.last()
            if (cur.start <= last.end) {
                out[out.lastIndex] = TimeInterval(last.start, maxOf(last.end, cur.end))
            } else {
                out.add(cur)
            }
        }
        return out
    }

    /**
     * Subtracts sorted/merged [existingMerged] intervals from [targetStart, targetEnd], returning
     * strictly non-overlapping sub-intervals of length >= [minSliceMs].
     */
    fun subtractIntervals(
        targetStart: Long,
        targetEnd: Long,
        existingMerged: List<TimeInterval>,
        minSliceMs: Long = MIN_GENERIC_SPLIT_SLICE_MS
    ): List<TimeInterval> {
        if (targetEnd - targetStart < minSliceMs) return emptyList()
        if (existingMerged.isEmpty()) return listOf(TimeInterval(targetStart, targetEnd))

        val result = mutableListOf<TimeInterval>()
        var cursor = targetStart
        for (ex in existingMerged) {
            if (ex.end <= cursor) continue
            if (ex.start >= targetEnd) break
            if (ex.start > cursor) {
                val gapEnd = minOf(ex.start, targetEnd)
                if (gapEnd - cursor >= minSliceMs) {
                    result.add(TimeInterval(cursor, gapEnd))
                }
            }
            cursor = maxOf(cursor, ex.end)
            if (cursor >= targetEnd) break
        }
        if (cursor < targetEnd && targetEnd - cursor >= minSliceMs) {
            result.add(TimeInterval(cursor, targetEnd))
        }
        return result
    }

    fun hasAnyOverlap(
        targetStart: Long,
        targetEnd: Long,
        existingMerged: List<TimeInterval>,
        toleranceMs: Long = 0L
    ): Boolean {
        for (ex in existingMerged) {
            if (ex.end <= targetStart) continue
            if (ex.start >= targetEnd) break
            val overlap = minOf(targetEnd, ex.end) - maxOf(targetStart, ex.start)
            if (overlap > toleranceMs) return true
        }
        return false
    }

    fun isValidLocalDate(localDate: String): Boolean {
        if (!LOCAL_DATE_REGEX.matches(localDate)) return false
        val p = localDate.split("-")
        val y = p[0].toIntOrNull() ?: return false
        val m = p[1].toIntOrNull() ?: return false
        val d = p[2].toIntOrNull() ?: return false
        return y in 2000..2100 && m in 1..12 && d in 1..31
    }

    /**
     * Pure deterministic merge planner (testable cleanly on JVM without Android framework).
     */
    fun planMerge(
        existing: BackupDataset,
        incoming: BackupDataset,
        sealedUntilEpochMs: Long = 0L
    ): MergePlan {
        fun isSealedHour(hourStart: Long): Boolean =
            sealedUntilEpochMs > 0L && hourStart < sealedUntilEpochMs
        val sealedDateBoundary: String? = if (sealedUntilEpochMs > 0L) {
            TimeAndFormatUtils.formatLocalDate(sealedUntilEpochMs)
        } else {
            null
        }
        val categories = mutableListOf<RestoreCategorySummary>()
        val datesWithNewHourly = mutableSetOf<String>()
        val datesWithNewBatOrUsb = mutableSetOf<String>()
        var hasUnaggregatedRaw = false
        var finalizedOpenSessionsCount = 0

        // Snapshot valid raw sessions & hourly buckets BEFORE Sections 3 & 4 mutate lists
        // so Priority 1 detection accurately checks whether raw data exists in BOTH sources.
        val rawScreenExistingValid = existing.rawScreenSessions.filter {
            (it.type == SessionTypes.SCREEN_ON || it.type == SessionTypes.SCREEN_OFF) &&
                it.startTime > 0L && it.endTime > it.startTime && isValidLocalDate(it.localDate)
        }
        val rawScreenIncomingValid = incoming.rawScreenSessions.filter {
            (it.type == SessionTypes.SCREEN_ON || it.type == SessionTypes.SCREEN_OFF) &&
                it.startTime > 0L && it.endTime > it.startTime && isValidLocalDate(it.localDate)
        }
        val rawFgExistingValid = existing.rawForegroundSessions.filter {
            it.packageName.isNotBlank() &&
                it.startTime > 0L &&
                it.endTime > it.startTime &&
                isValidLocalDate(it.localDate) &&
                it.onBatteryDurationMs >= 0L &&
                it.chargingDurationMs >= 0L
        }
        val rawFgIncomingValid = incoming.rawForegroundSessions.filter {
            it.packageName.isNotBlank() &&
                it.startTime > 0L &&
                it.endTime > it.startTime &&
                isValidLocalDate(it.localDate) &&
                it.onBatteryDurationMs >= 0L &&
                it.chargingDurationMs >= 0L
        }

        val existingAppHours = existing.hourlyAppAggregates.mapTo(mutableSetOf()) { it.hourStartEpoch }
        val incomingValidAppAggs = incoming.hourlyAppAggregates.filter { ha ->
            ha.packageName.isNotBlank() &&
                ha.hourStartEpoch > 0L &&
                isValidLocalDate(ha.localDate) &&
                ha.hourOfDay in 0..23 &&
                ha.totalForegroundMs >= 0L
        }
        val haInvalid = incoming.hourlyAppAggregates.size - incomingValidAppAggs.size
        val incomingAppHours = incomingValidAppAggs.mapTo(mutableSetOf()) { it.hourStartEpoch }
        val overlappingAppHours = existingAppHours intersect incomingAppHours
        val priority1AppHours = overlappingAppHours.filterTo(mutableSetOf()) { h ->
            if (isSealedHour(h)) return@filterTo false
            val hEnd = h + ScreenTimeReconciler.hourLengthMs(h)
            rawFgExistingValid.any { it.endTime > h && it.startTime < hEnd } &&
                rawFgIncomingValid.any { it.endTime > h && it.startTime < hEnd }
        }

        val existingDevHours = existing.hourlyDeviceAggregates.mapTo(mutableSetOf()) { it.hourStartEpoch }
        val incomingValidDevAggs = incoming.hourlyDeviceAggregates.filter { hd ->
            hd.hourStartEpoch > 0L &&
                isValidLocalDate(hd.localDate) &&
                hd.hourOfDay in 0..23 &&
                hd.screenOnMs >= 0L &&
                hd.screenOffMs >= 0L
        }
        val hdInvalid = incoming.hourlyDeviceAggregates.size - incomingValidDevAggs.size
        val incomingDevHours = incomingValidDevAggs.mapTo(mutableSetOf()) { it.hourStartEpoch }
        val overlappingDevHours = existingDevHours intersect incomingDevHours
        val priority1DevHours = overlappingDevHours.filterTo(mutableSetOf()) { h ->
            if (isSealedHour(h)) return@filterTo false
            val hEnd = h + ScreenTimeReconciler.hourLengthMs(h)
            rawScreenExistingValid.any { it.endTime > h && it.startTime < hEnd } &&
                rawScreenIncomingValid.any { it.endTime > h && it.startTime < hEnd }
        }

        // -------------------------------------------------------------------------
        // 1. App Identities (key = packageName)
        // -------------------------------------------------------------------------
        val existingApps = existing.appIdentities.associateBy { it.packageName }.toMutableMap()
        val appToInsert = mutableListOf<AppIdentityEntity>()
        var appDup = 0
        var appConflict = 0
        var appInvalid = 0

        for (app in incoming.appIdentities) {
            if (app.packageName.isBlank() || app.firstSeenAt < 0L || app.lastSeenAt < app.firstSeenAt) {
                appInvalid++
                continue
            }
            val ex = existingApps[app.packageName]
            if (ex == null) {
                appToInsert.add(app)
                existingApps[app.packageName] = app
            } else if (ex.appName == app.appName && ex.uid == app.uid && ex.isSystemApp == app.isSystemApp) {
                appDup++
            } else {
                // Prioritize existing identity on conflict
                appConflict++
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "App Identities",
                foundInBackup = incoming.appIdentities.size,
                toImport = appToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.appIdentities.size,
                duplicatesSkipped = appDup,
                conflictsDetected = appConflict,
                invalidOrUnsupported = appInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 2. Battery Sessions + Child Raw Samples + Health Records
        // -------------------------------------------------------------------------
        val existingBatResolved = existing.batterySessions.map { s ->
            val maxSampleTs = existing.rawBatterySamples
                .filter { it.sessionId == s.id }
                .maxOfOrNull { it.timestamp }
            val end = s.endTime ?: maxOf(s.startTime + s.durationMs + s.totalGapMs, maxSampleTs ?: s.startTime)
            s to end.coerceAtLeast(s.startTime)
        }
        var claimedBatteryIntervals = mergeSortedIntervals(
            existingBatResolved.map { (s, end) -> TimeInterval(s.startTime, end) }
        )
        val existingBatSignatures = existingBatResolved.toMutableList()

        val incomingSamplesBySession = incoming.rawBatterySamples.groupBy { it.sessionId }
        val incomingHealthBySession = incoming.batteryHealthRecords.associateBy { it.sessionId }
        val handledSampleIds = mutableSetOf<Long>()
        val handledHealthSessionIds = mutableSetOf<Long>()

        val batImports = mutableListOf<PlannedBatterySessionImport>()
        var batImported = 0
        var batSplit = 0
        var batDup = 0
        var batConflict = 0
        var batInvalid = 0

        var sampleImported = 0
        var sampleSplit = 0
        var sampleDup = 0
        var sampleConflict = 0
        var sampleInvalid = 0

        var healthImported = 0
        var healthDup = 0
        var healthConflict = 0
        var healthInvalid = 0

        for (rawSession in incoming.batterySessions.sortedBy { it.startTime }) {
            val childSamplesAll = incomingSamplesBySession[rawSession.id].orEmpty()
            val childHealth = incomingHealthBySession[rawSession.id]
            handledHealthSessionIds.add(rawSession.id)
            childSamplesAll.forEach { handledSampleIds.add(it.id) }

            val validSamples = childSamplesAll.filter {
                val ok = it.timestamp > 0L && it.levelPct in 0..100
                if (!ok) sampleInvalid++
                ok
            }.sortedBy { it.timestamp }.distinctBy { it.timestamp }

            val resolvedEnd = rawSession.endTime
                ?: maxOf(
                    rawSession.startTime + rawSession.durationMs + rawSession.totalGapMs,
                    validSamples.maxOfOrNull { it.timestamp } ?: rawSession.startTime
                )

            val sessionValid = (rawSession.sessionType == SessionTypes.CHARGING ||
                rawSession.sessionType == SessionTypes.DISCHARGING) &&
                rawSession.startTime > 0L &&
                resolvedEnd >= rawSession.startTime &&
                rawSession.initialPct in 0..100 &&
                rawSession.finalPct in 0..100 &&
                isValidLocalDate(rawSession.localDate)

            if (!sessionValid) {
                batInvalid++
                sampleInvalid += validSamples.size
                if (childHealth != null) healthInvalid++
                continue
            }

            // Always import as finalized so imported records never collide with the target device's active session.
            // Recompute duration when the incoming session was open/unfinalized or missing a valid endTime.
            val wasOpenIncoming = !rawSession.isFinalized || rawSession.endTime == null
            val resolvedDurationMs = if (!wasOpenIncoming && rawSession.durationMs > 0L) {
                rawSession.durationMs
            } else {
                (resolvedEnd - rawSession.startTime - rawSession.totalGapMs).coerceAtLeast(0L)
            }
            val normalizedSession = rawSession.copy(
                id = 0L,
                endTime = resolvedEnd,
                durationMs = resolvedDurationMs,
                isFinalized = true
            )

            // Validate child health record if present
            val validHealth = childHealth?.takeIf { h ->
                val ok = (h.sessionType == SessionTypes.CHARGING || h.sessionType == SessionTypes.DISCHARGING) &&
                    h.timestamp > 0L &&
                    h.estimatedCapacityMah > 0.0 &&
                    h.deltaPct in 1..100
                if (!ok) healthInvalid++
                ok
            }

            // Check exact / tolerance duplicate match
            val exactMatch = existingBatSignatures.any { (ex, exEnd) ->
                ex.sessionType == normalizedSession.sessionType &&
                    abs(ex.startTime - normalizedSession.startTime) <= EXACT_TIME_TOLERANCE_MS &&
                    abs(exEnd - resolvedEnd) <= EXACT_TIME_TOLERANCE_MS &&
                    ex.initialPct == normalizedSession.initialPct &&
                    ex.finalPct == normalizedSession.finalPct
            }
            if (exactMatch) {
                batDup++
                sampleDup += validSamples.size
                if (validHealth != null) healthDup++
                continue
            }

            // Check timeline overlap against claimed intervals
            val overlaps = hasAnyOverlap(
                normalizedSession.startTime,
                resolvedEnd,
                claimedBatteryIntervals,
                toleranceMs = EXACT_TIME_TOLERANCE_MS
            )

            if (!overlaps) {
                // Scenario A or Scenario C: non-overlapping timeline -> import whole session + samples + health
                if (wasOpenIncoming) finalizedOpenSessionsCount++
                val rebuiltSamples = validSamples.map { it.copy(id = 0L, sessionId = 0L) }
                val finalSession = ensureSessionDerivedFields(normalizedSession, rebuiltSamples)
                val finalHealth = validHealth?.copy(id = 0L, sessionId = 0L)
                batImports.add(PlannedBatterySessionImport(finalSession, rebuiltSamples, finalHealth))
                claimedBatteryIntervals = mergeSortedIntervals(
                    claimedBatteryIntervals + TimeInterval(finalSession.startTime, resolvedEnd)
                )
                existingBatSignatures.add(finalSession to resolvedEnd)
                datesWithNewBatOrUsb.add(finalSession.localDate)
                batImported++
                sampleImported += rebuiltSamples.size
                if (finalHealth != null) healthImported++
                continue
            }

            // Scenario B or Full Cover: subtract existing intervals to find genuinely missing portions
            val gaps = subtractIntervals(
                targetStart = normalizedSession.startTime,
                targetEnd = resolvedEnd,
                existingMerged = claimedBatteryIntervals,
                minSliceMs = MIN_BATTERY_SPLIT_SLICE_MS
            )
            if (gaps.isEmpty()) {
                batConflict++
                sampleConflict += validSamples.size
                if (validHealth != null) healthConflict++
                continue
            }

            var anyGapImported = false
            var anyGapUnresolvable = false
            val importedSamplesInGaps = mutableSetOf<Long>()
            val isCharging = normalizedSession.sessionType == SessionTypes.CHARGING
            val decompressedPts = BatteryMathEngine.decompressSessionProfile(normalizedSession.compressedProfileJson)

            for (gap in gaps) {
                val subSamples = validSamples
                    .filter { it.timestamp in gap.start..gap.end }
                    .map { it.copy(id = 0L, sessionId = 0L) }

                if (subSamples.size >= 2) {
                    val splitSession = buildSplitSessionFromRawSamples(
                        parent = normalizedSession,
                        subStart = gap.start,
                        subEnd = gap.end,
                        samples = subSamples,
                        isCharging = isCharging
                    )
                    val capEval = BatteryMathEngine.evaluateSessionCapacity(
                        isCharging = isCharging,
                        initialPct = splitSession.initialPct,
                        finalPct = splitSession.finalPct,
                        initialChargeMah = splitSession.initialChargeMah,
                        finalChargeMah = splitSession.finalChargeMah
                    )
                    val splitHealth = if (capEval.eligible &&
                        capEval.estimatedCapacityMah != null &&
                        capEval.deltaMah != null
                    ) {
                        BatteryHealthRecordEntity(
                            id = 0L,
                            sessionId = 0L,
                            sessionType = splitSession.sessionType,
                            timestamp = gap.end,
                            deltaMah = capEval.deltaMah,
                            deltaPct = capEval.deltaPct,
                            estimatedCapacityMah = capEval.estimatedCapacityMah,
                            quality = validHealth?.quality ?: MeasurementQuality.MEASURED,
                            isOutlier = false
                        )
                    } else null

                    batImports.add(PlannedBatterySessionImport(splitSession, subSamples, splitHealth))
                    claimedBatteryIntervals = mergeSortedIntervals(
                        claimedBatteryIntervals + TimeInterval(gap.start, gap.end)
                    )
                    existingBatSignatures.add(splitSession to gap.end)
                    datesWithNewBatOrUsb.add(splitSession.localDate)
                    subSamples.forEach { importedSamplesInGaps.add(it.timestamp) }
                    batImported++
                    batSplit++
                    sampleImported += subSamples.size
                    if (splitHealth != null) healthImported++
                    anyGapImported = true
                } else {
                    val subPoints = decompressedPts.filter { pt ->
                        val absTs = normalizedSession.startTime + (pt.relSec * 1000L)
                        absTs in gap.start..gap.end
                    }
                    if (subPoints.size >= 2) {
                        val splitSession = buildSplitSessionFromCompressedPoints(
                            parent = normalizedSession,
                            subStart = gap.start,
                            subEnd = gap.end,
                            pts = subPoints,
                            isCharging = isCharging
                        )
                        batImports.add(PlannedBatterySessionImport(splitSession, emptyList(), null))
                        claimedBatteryIntervals = mergeSortedIntervals(
                            claimedBatteryIntervals + TimeInterval(gap.start, gap.end)
                        )
                        existingBatSignatures.add(splitSession to gap.end)
                        datesWithNewBatOrUsb.add(splitSession.localDate)
                        batImported++
                        batSplit++
                        anyGapImported = true
                    } else {
                        // Insufficient underlying measurements in missing interval -> never fabricate
                        anyGapUnresolvable = true
                    }
                }
            }

            if (anyGapUnresolvable && !anyGapImported) {
                batConflict++
            }
            val leftoverSamples = validSamples.count { it.timestamp !in importedSamplesInGaps }
            sampleConflict += leftoverSamples
            if (validHealth != null && !anyGapImported) {
                healthConflict++
            } else if (validHealth != null && anyGapImported && gaps.size == 1) {
                // Original parent health record spanned an overlapped interval; new capacity is only created if eligible on split
                healthConflict++
            }
        }

        // Count any orphan samples / health records whose parent session wasn't in incoming.batterySessions
        for (orphanSample in incoming.rawBatterySamples) {
            if (orphanSample.id !in handledSampleIds) sampleInvalid++
        }
        for (orphanHealth in incoming.batteryHealthRecords) {
            if (orphanHealth.sessionId !in handledHealthSessionIds) healthInvalid++
        }

        categories.add(
            RestoreCategorySummary(
                category = "Battery Sessions",
                foundInBackup = incoming.batterySessions.size,
                toImport = batImported,
                splitSlices = batSplit,
                preservedExisting = existing.batterySessions.size,
                duplicatesSkipped = batDup,
                conflictsDetected = batConflict,
                invalidOrUnsupported = batInvalid
            )
        )
        categories.add(
            RestoreCategorySummary(
                category = "Battery Telemetry Samples",
                foundInBackup = incoming.rawBatterySamples.size,
                toImport = sampleImported,
                splitSlices = sampleSplit,
                preservedExisting = existing.rawBatterySamples.size,
                duplicatesSkipped = sampleDup,
                conflictsDetected = sampleConflict,
                invalidOrUnsupported = sampleInvalid
            )
        )
        categories.add(
            RestoreCategorySummary(
                category = "Battery Health Records",
                foundInBackup = incoming.batteryHealthRecords.size,
                toImport = healthImported,
                splitSlices = 0,
                preservedExisting = existing.batteryHealthRecords.size,
                duplicatesSkipped = healthDup,
                conflictsDetected = healthConflict,
                invalidOrUnsupported = healthInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 3. Raw Screen Sessions (SCREEN_ON / SCREEN_OFF)
        // -------------------------------------------------------------------------
        var claimedScreenIntervals = mergeSortedIntervals(
            existing.rawScreenSessions.map { TimeInterval(it.startTime, it.endTime) }
        )
        val existingScreenList = existing.rawScreenSessions.toMutableList()
        val screenToInsert = mutableListOf<RawScreenSessionEntity>()
        var scrImported = 0
        var scrSplit = 0
        var scrDup = 0
        var scrConflict = 0
        var scrInvalid = 0

        for (scr in incoming.rawScreenSessions.sortedBy { it.startTime }) {
            val valid = (scr.type == SessionTypes.SCREEN_ON || scr.type == SessionTypes.SCREEN_OFF) &&
                scr.startTime > 0L && scr.endTime > scr.startTime && isValidLocalDate(scr.localDate)
            if (!valid) {
                scrInvalid++
                continue
            }
            val exact = existingScreenList.any { ex ->
                ex.type == scr.type &&
                    abs(ex.startTime - scr.startTime) <= SESSION_EXACT_TOLERANCE_MS &&
                    abs(ex.endTime - scr.endTime) <= SESSION_EXACT_TOLERANCE_MS
            }
            if (exact) {
                scrDup++
                continue
            }

            if (!hasAnyOverlap(scr.startTime, scr.endTime, claimedScreenIntervals, SESSION_EXACT_TOLERANCE_MS)) {
                val copy = scr.copy(id = 0L)
                screenToInsert.add(copy)
                existingScreenList.add(copy)
                claimedScreenIntervals = mergeSortedIntervals(
                    claimedScreenIntervals + TimeInterval(copy.startTime, copy.endTime)
                )
                if (!copy.isAggregated) hasUnaggregatedRaw = true
                scrImported++
            } else {
                val gaps = subtractIntervals(
                    scr.startTime,
                    scr.endTime,
                    claimedScreenIntervals,
                    MIN_GENERIC_SPLIT_SLICE_MS
                )
                if (gaps.isEmpty()) {
                    scrConflict++
                } else {
                    for (gap in gaps) {
                        val keepsStart = abs(gap.start - scr.startTime) <= SESSION_EXACT_TOLERANCE_MS
                        val keepsEnd = abs(gap.end - scr.endTime) <= SESSION_EXACT_TOLERANCE_MS
                        val slice = scr.copy(
                            id = 0L,
                            startTime = gap.start,
                            endTime = gap.end,
                            localDate = TimeAndFormatUtils.formatLocalDate(gap.start),
                            startChargeUah = if (keepsStart) scr.startChargeUah else null,
                            endChargeUah = if (keepsEnd) scr.endChargeUah else null,
                            startLevelPct = if (keepsStart) scr.startLevelPct else null,
                            endLevelPct = if (keepsEnd) scr.endLevelPct else null,
                            // Never fabricate boundary mAh / energy across a partial split
                            deviceDischargeMah = if (keepsStart && keepsEnd) scr.deviceDischargeMah else null,
                            deviceEnergyJ = if (keepsStart && keepsEnd) scr.deviceEnergyJ else null,
                            quality = MeasurementQuality.PARTIAL
                        )
                        screenToInsert.add(slice)
                        existingScreenList.add(slice)
                        claimedScreenIntervals = mergeSortedIntervals(
                            claimedScreenIntervals + TimeInterval(slice.startTime, slice.endTime)
                        )
                        if (!slice.isAggregated) hasUnaggregatedRaw = true
                        scrImported++
                        scrSplit++
                    }
                }
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Screen On/Off Sessions",
                foundInBackup = incoming.rawScreenSessions.size,
                toImport = scrImported,
                splitSlices = scrSplit,
                preservedExisting = existing.rawScreenSessions.size,
                duplicatesSkipped = scrDup,
                conflictsDetected = scrConflict,
                invalidOrUnsupported = scrInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 4. Raw Foreground App Sessions
        // -------------------------------------------------------------------------
        var claimedFgIntervals = mergeSortedIntervals(
            existing.rawForegroundSessions.map { TimeInterval(it.startTime, it.endTime) }
        )
        val existingFgList = existing.rawForegroundSessions.toMutableList()
        val fgToInsert = mutableListOf<RawForegroundSessionEntity>()
        var fgImported = 0
        var fgSplit = 0
        var fgDup = 0
        var fgConflict = 0
        var fgInvalid = 0

        for (fg in incoming.rawForegroundSessions.sortedBy { it.startTime }) {
            val valid = fg.packageName.isNotBlank() &&
                fg.startTime > 0L &&
                fg.endTime > fg.startTime &&
                isValidLocalDate(fg.localDate) &&
                fg.onBatteryDurationMs >= 0L &&
                fg.chargingDurationMs >= 0L
            if (!valid) {
                fgInvalid++
                continue
            }
            val exact = existingFgList.any { ex ->
                ex.packageName == fg.packageName &&
                    abs(ex.startTime - fg.startTime) <= SESSION_EXACT_TOLERANCE_MS &&
                    abs(ex.endTime - fg.endTime) <= SESSION_EXACT_TOLERANCE_MS
            }
            if (exact) {
                fgDup++
                continue
            }

            if (!hasAnyOverlap(fg.startTime, fg.endTime, claimedFgIntervals, SESSION_EXACT_TOLERANCE_MS)) {
                val copy = fg.copy(id = 0L)
                fgToInsert.add(copy)
                existingFgList.add(copy)
                claimedFgIntervals = mergeSortedIntervals(
                    claimedFgIntervals + TimeInterval(copy.startTime, copy.endTime)
                )
                if (!copy.isAggregated) hasUnaggregatedRaw = true
                fgImported++
            } else {
                val gaps = subtractIntervals(
                    fg.startTime,
                    fg.endTime,
                    claimedFgIntervals,
                    MIN_GENERIC_SPLIT_SLICE_MS
                )
                if (gaps.isEmpty()) {
                    fgConflict++
                } else {
                    val fullDur = (fg.endTime - fg.startTime).coerceAtLeast(1L).toDouble()
                    for (gap in gaps) {
                        val frac = (gap.durationMs.toDouble() / fullDur).coerceIn(0.0, 1.0)
                        val slice = fg.copy(
                            id = 0L,
                            startTime = gap.start,
                            endTime = gap.end,
                            localDate = TimeAndFormatUtils.formatLocalDate(gap.start),
                            hourStartEpoch = TimeAndFormatUtils.startOfLocalHour(gap.start),
                            onBatteryDurationMs = (fg.onBatteryDurationMs * frac).toLong(),
                            chargingDurationMs = (fg.chargingDurationMs * frac).toLong(),
                            attributedMah = fg.attributedMah?.times(frac),
                            attributedEnergyJ = fg.attributedEnergyJ?.times(frac),
                            sampleCount = maxOf(1, (fg.sampleCount * frac).toInt()),
                            measurementQuality = MeasurementQuality.PARTIAL
                        )
                        fgToInsert.add(slice)
                        existingFgList.add(slice)
                        claimedFgIntervals = mergeSortedIntervals(
                            claimedFgIntervals + TimeInterval(slice.startTime, slice.endTime)
                        )
                        if (!slice.isAggregated) hasUnaggregatedRaw = true
                        fgImported++
                        fgSplit++
                    }
                }
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Foreground App Sessions",
                foundInBackup = incoming.rawForegroundSessions.size,
                toImport = fgImported,
                splitSlices = fgSplit,
                preservedExisting = existing.rawForegroundSessions.size,
                duplicatesSkipped = fgDup,
                conflictsDetected = fgConflict,
                invalidOrUnsupported = fgInvalid
            )
        )

        // Prevent double-counting: raw screen slices inside Priority 1 hours are already
        // re-evaluated directly in Section 6, so mark those sub-slices isAggregated = true.
        val finalScreenToInsert = mutableListOf<RawScreenSessionEntity>()
        for (s in screenToInsert) {
            if (s.isAggregated || priority1DevHours.isEmpty()) {
                finalScreenToInsert.add(s)
            } else {
                val hourSlices = TimeAndFormatUtils.splitAcrossLocalHours(s.startTime, s.endTime)
                if (hourSlices.none { it.hourStartEpoch in priority1DevHours }) {
                    finalScreenToInsert.add(s)
                } else if (hourSlices.all { it.hourStartEpoch in priority1DevHours }) {
                    finalScreenToInsert.add(s.copy(isAggregated = true))
                } else {
                    val totalDur = (s.endTime - s.startTime).coerceAtLeast(1L).toDouble()
                    for (hs in hourSlices) {
                        val frac = (hs.durationMs.toDouble() / totalDur).coerceIn(0.0, 1.0)
                        finalScreenToInsert.add(
                            s.copy(
                                id = 0L,
                                startTime = hs.startMs,
                                endTime = hs.endMs,
                                localDate = hs.localDate,
                                startChargeUah = if (hs.startMs == s.startTime) s.startChargeUah else null,
                                endChargeUah = if (hs.endMs == s.endTime) s.endChargeUah else null,
                                startLevelPct = if (hs.startMs == s.startTime) s.startLevelPct else null,
                                endLevelPct = if (hs.endMs == s.endTime) s.endLevelPct else null,
                                deviceDischargeMah = s.deviceDischargeMah?.times(frac),
                                deviceEnergyJ = s.deviceEnergyJ?.times(frac),
                                isAggregated = hs.hourStartEpoch in priority1DevHours
                            )
                        )
                    }
                }
            }
        }
        val rawScreenIdsToMarkAggregated = if (priority1DevHours.isEmpty()) {
            emptyList()
        } else {
            rawScreenExistingValid
                .filter { !it.isAggregated && it.id > 0L }
                .filter { ex ->
                    val slices = TimeAndFormatUtils.splitAcrossLocalHours(ex.startTime, ex.endTime)
                    slices.isNotEmpty() && slices.all { it.hourStartEpoch in priority1DevHours }
                }
                .map { it.id }
        }

        val finalFgToInsert = mutableListOf<RawForegroundSessionEntity>()
        for (s in fgToInsert) {
            if (s.isAggregated || priority1AppHours.isEmpty()) {
                finalFgToInsert.add(s)
            } else {
                val hourSlices = TimeAndFormatUtils.splitAcrossLocalHours(s.startTime, s.endTime)
                if (hourSlices.none { it.hourStartEpoch in priority1AppHours }) {
                    finalFgToInsert.add(s)
                } else if (hourSlices.all { it.hourStartEpoch in priority1AppHours }) {
                    finalFgToInsert.add(s.copy(isAggregated = true))
                } else {
                    val totalDur = (s.endTime - s.startTime).coerceAtLeast(1L).toDouble()
                    for (hs in hourSlices) {
                        val frac = (hs.durationMs.toDouble() / totalDur).coerceIn(0.0, 1.0)
                        finalFgToInsert.add(
                            s.copy(
                                id = 0L,
                                startTime = hs.startMs,
                                endTime = hs.endMs,
                                localDate = hs.localDate,
                                hourStartEpoch = hs.hourStartEpoch,
                                onBatteryDurationMs = (s.onBatteryDurationMs * frac).toLong().coerceIn(0L, hs.durationMs),
                                chargingDurationMs = (s.chargingDurationMs * frac).toLong().coerceIn(0L, hs.durationMs),
                                attributedMah = s.attributedMah?.times(frac),
                                attributedEnergyJ = s.attributedEnergyJ?.times(frac),
                                sampleCount = maxOf(1, (s.sampleCount * frac).toInt()),
                                isAggregated = hs.hourStartEpoch in priority1AppHours
                            )
                        )
                    }
                }
            }
        }
        val rawForegroundIdsToMarkAggregated = if (priority1AppHours.isEmpty()) {
            emptyList()
        } else {
            rawFgExistingValid
                .filter { !it.isAggregated && it.id > 0L }
                .filter { ex ->
                    val slices = TimeAndFormatUtils.splitAcrossLocalHours(ex.startTime, ex.endTime)
                    slices.isNotEmpty() && slices.all { it.hourStartEpoch in priority1AppHours }
                }
                .map { it.id }
        }
        hasUnaggregatedRaw = finalScreenToInsert.any { !it.isAggregated } || finalFgToInsert.any { !it.isAggregated }

        // -------------------------------------------------------------------------
        // 5. Hourly App Aggregates (unique key = packageName + hourStartEpoch)
        //    - Sealed hours: insert if absent; otherwise fill ONLY NULL columns. Never sum, never replace.
        //    - Open hours: Priority 1 rebuild from combined raw (never deleting live-only packages);
        //      otherwise idempotent per-(packageName, hourStartEpoch) union. Never sum rows from same device.
        // -------------------------------------------------------------------------
        val existingHourlyAppByHour = existing.hourlyAppAggregates.groupBy { it.hourStartEpoch }
        val incomingHourlyAppByHour = incomingValidAppAggs.groupBy { it.hourStartEpoch }
        val hourlyAppToInsert = mutableListOf<HourlyAppAggregateEntity>()
        val mergedAppMahByHour = mutableMapOf<Long, Double?>()
        val mergedAppEnergyByHour = mutableMapOf<Long, Double?>()
        val mergedAppTotalFgByHour = mutableMapOf<Long, Long>()
        var haDup = 0
        var haConflict = 0

        for ((hourStart, incList) in incomingHourlyAppByHour.toSortedMap()) {
            val exList = existingHourlyAppByHour[hourStart].orEmpty()
            if (exList.isEmpty()) {
                for (ha in incList) {
                    val copy = ha.copy(id = 0L)
                    hourlyAppToInsert.add(copy)
                    datesWithNewHourly.add(copy.localDate)
                }
                continue
            }

            val exByPkg = exList.associateBy { it.packageName }
            if (isSealedHour(hourStart)) {
                for (inc in incList) {
                    val ex = exByPkg[inc.packageName]
                    if (ex == null) {
                        val copy = inc.copy(id = 0L)
                        hourlyAppToInsert.add(copy)
                        datesWithNewHourly.add(copy.localDate)
                    } else {
                        val filled = fillNullsHourlyApp(ex, inc)
                        if (hourlyAppRowsMatch(ex, filled)) {
                            haDup++
                        } else {
                            hourlyAppToInsert.add(filled)
                            datesWithNewHourly.add(filled.localDate)
                        }
                    }
                }
                continue
            }

            if (hourStart in priority1AppHours) {
                val rebuiltList = rebuildHourlyAppFromCombinedRaw(
                    hourStart = hourStart,
                    rawFgExisting = rawFgExistingValid,
                    rawFgIncoming = rawFgIncomingValid,
                    existingHourRows = exList,
                    incomingHourRows = incList
                )
                val hourCapMs = ScreenTimeReconciler.hourLengthMs(hourStart)
                for (rebuilt in rebuiltList) {
                    val ex = exByPkg[rebuilt.packageName]
                    if (ex == null) {
                        hourlyAppToInsert.add(rebuilt.copy(id = 0L))
                        datesWithNewHourly.add(rebuilt.localDate)
                    } else if (hourlyAppRowsMatch(ex, rebuilt)) {
                        haDup++
                    } else {
                        hourlyAppToInsert.add(rebuilt.copy(id = ex.id))
                        datesWithNewHourly.add(rebuilt.localDate)
                    }
                }
                mergedAppTotalFgByHour[hourStart] = rebuiltList.sumOf { it.totalForegroundMs }
                    .coerceAtMost(hourCapMs)
                val mahVals = rebuiltList.mapNotNull { it.attributedMah }
                mergedAppMahByHour[hourStart] = if (mahVals.isNotEmpty()) mahVals.sum() else null
                val energyVals = rebuiltList.mapNotNull { it.attributedEnergyJ }
                mergedAppEnergyByHour[hourStart] = if (energyVals.isNotEmpty()) energyVals.sum() else null
            } else {
                // Open hour without raw on both sides: idempotent per-(packageName, hourStartEpoch) union.
                // Never sum foreground/mAh/bytes; never drop packages that exist only in live data.
                for (inc in incList) {
                    val ex = exByPkg[inc.packageName]
                    if (ex == null) {
                        val copy = inc.copy(id = 0L)
                        hourlyAppToInsert.add(copy)
                        datesWithNewHourly.add(copy.localDate)
                    } else if (ex.isSealed) {
                        haDup++
                    } else {
                        val merged = mergeHourlyAppUnion(ex, inc)
                        if (hourlyAppRowsMatch(ex, merged)) {
                            haDup++
                        } else {
                            hourlyAppToInsert.add(merged)
                            datesWithNewHourly.add(merged.localDate)
                        }
                    }
                }
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Hourly App Summaries",
                foundInBackup = incoming.hourlyAppAggregates.size,
                toImport = hourlyAppToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.hourlyAppAggregates.size,
                duplicatesSkipped = haDup,
                conflictsDetected = haConflict,
                invalidOrUnsupported = haInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 6. Hourly Device Aggregates (PK = hourStartEpoch)
        //    - Sealed hours: insert if absent; otherwise fill ONLY NULL columns. Never sum, never replace.
        //    - Open hours: Priority 1 rebuild from combined raw; otherwise idempotent non-summing union.
        // -------------------------------------------------------------------------
        val existingHourlyDevMap = existing.hourlyDeviceAggregates.associateBy { it.hourStartEpoch }
        val hourlyDevToInsert = mutableListOf<HourlyDeviceAggregateEntity>()
        var hdDup = 0
        var hdConflict = 0

        for (hd in incomingValidDevAggs.sortedBy { it.hourStartEpoch }) {
            val ex = existingHourlyDevMap[hd.hourStartEpoch]
            if (ex == null) {
                hourlyDevToInsert.add(hd)
                datesWithNewHourly.add(hd.localDate)
                continue
            }

            if (isSealedHour(hd.hourStartEpoch) || ex.isSealed) {
                if (ex.isSealed) {
                    hdDup++
                } else {
                    val filled = fillNullsHourlyDevice(ex, hd)
                    if (hourlyDevicesMatch(ex, filled)) {
                        hdDup++
                    } else {
                        hourlyDevToInsert.add(filled)
                        datesWithNewHourly.add(filled.localDate)
                    }
                }
                continue
            }

            if (hd.hourStartEpoch in priority1DevHours) {
                val rebuiltHd = rebuildHourlyDeviceFromCombinedRaw(
                    hourStart = hd.hourStartEpoch,
                    rawScreenExisting = rawScreenExistingValid,
                    rawScreenIncoming = rawScreenIncomingValid,
                    existingDev = ex,
                    incomingDev = hd,
                    mergedAppTotalFgMs = mergedAppTotalFgByHour[hd.hourStartEpoch],
                    mergedAppMah = if (hd.hourStartEpoch in mergedAppMahByHour) mergedAppMahByHour[hd.hourStartEpoch] else null,
                    hasRebuiltAppMetrics = hd.hourStartEpoch in mergedAppMahByHour,
                    mergedAppEnergyJ = if (hd.hourStartEpoch in mergedAppEnergyByHour) mergedAppEnergyByHour[hd.hourStartEpoch] else null
                )
                if (hourlyDevicesMatch(ex, rebuiltHd)) {
                    hdDup++
                } else {
                    hourlyDevToInsert.add(rebuiltHd)
                    datesWithNewHourly.add(rebuiltHd.localDate)
                }
            } else {
                // Open hour without raw on both sides: idempotent union (never sum)
                val mergedHd = mergeHourlyDeviceUnion(ex, hd)
                if (hourlyDevicesMatch(ex, mergedHd)) {
                    hdDup++
                } else {
                    hourlyDevToInsert.add(mergedHd)
                    datesWithNewHourly.add(mergedHd.localDate)
                }
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Hourly Device Summaries",
                foundInBackup = incoming.hourlyDeviceAggregates.size,
                toImport = hourlyDevToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.hourlyDeviceAggregates.size,
                duplicatesSkipped = hdDup,
                conflictsDetected = hdConflict,
                invalidOrUnsupported = hdInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 7. Daily Aggregates (PK = localDate)
        //    - Sealed dates: insert if absent; otherwise fill ONLY NULL columns.
        //    - Open dates: insert if absent; otherwise fill NULL columns (never sum/wipe live values).
        // -------------------------------------------------------------------------
        val existingDailyMap = existing.dailyAggregates.associateBy { it.localDate }.toMutableMap()
        val dailyToInsert = mutableListOf<DailyAggregateEntity>()
        var dDup = 0
        var dConflict = 0
        var dInvalid = 0

        for (d in incoming.dailyAggregates) {
            val valid = isValidLocalDate(d.localDate) &&
                d.year in 2000..2100 &&
                d.month in 1..12 &&
                d.dayOfMonth in 1..31 &&
                d.screenOnMs >= 0L &&
                d.screenOffMs >= 0L
            if (!valid) {
                dInvalid++
                continue
            }
            val ex = existingDailyMap[d.localDate]
            if (ex == null) {
                dailyToInsert.add(d)
                existingDailyMap[d.localDate] = d
            } else {
                val filled = fillNullsDaily(ex, d)
                if (filled != ex) {
                    dailyToInsert.add(filled)
                    existingDailyMap[d.localDate] = filled
                } else if (sealedDateBoundary != null && d.localDate < sealedDateBoundary) {
                    dDup++
                } else if (ex.screenOnMs == d.screenOnMs &&
                    ex.screenOffMs == d.screenOffMs &&
                    ex.combinedAppForegroundMs == d.combinedAppForegroundMs &&
                    ex.chargingSessionsCount == d.chargingSessionsCount &&
                    ex.usbConnectionsCount == d.usbConnectionsCount &&
                    nullableDoublesClose(ex.wholeDeviceDischargeMah, d.wholeDeviceDischargeMah)
                ) {
                    dDup++
                } else {
                    // Keep existing day summary (if hourly rows were added for this date, daily rebuild reconciles below)
                    dConflict++
                }
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Daily Summaries",
                foundInBackup = incoming.dailyAggregates.size,
                toImport = dailyToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.dailyAggregates.size,
                duplicatesSkipped = dDup,
                conflictsDetected = dConflict,
                invalidOrUnsupported = dInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 8. USB Peripherals & Connection Events
        // -------------------------------------------------------------------------
        val existingUsbDevMap = existing.usbDevices.associateBy { it.deviceKey }.toMutableMap()
        val usbDevToInsert = mutableListOf<UsbDeviceEntity>()
        var udDup = 0
        var udConflict = 0
        var udInvalid = 0

        for (ud in incoming.usbDevices) {
            if (ud.deviceKey.isBlank() || ud.firstSeenAt < 0L || ud.lastSeenAt < ud.firstSeenAt) {
                udInvalid++
                continue
            }
            val ex = existingUsbDevMap[ud.deviceKey]
            if (ex == null) {
                usbDevToInsert.add(ud)
                existingUsbDevMap[ud.deviceKey] = ud
            } else if (ex.vendorId == ud.vendorId && ex.productId == ud.productId && ex.displayName == ud.displayName) {
                udDup++
            } else {
                udConflict++
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "USB Peripherals",
                foundInBackup = incoming.usbDevices.size,
                toImport = usbDevToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.usbDevices.size,
                duplicatesSkipped = udDup,
                conflictsDetected = udConflict,
                invalidOrUnsupported = udInvalid
            )
        )

        val claimedUsbByKey = existing.usbConnectionEvents
            .groupBy { it.deviceKey }
            .mapValues { (_, list) ->
                mergeSortedIntervals(
                    list.map { ev ->
                        val end = ev.detachedAt ?: (ev.attachedAt + ev.durationMs)
                        TimeInterval(ev.attachedAt, end.coerceAtLeast(ev.attachedAt))
                    }
                )
            }
            .toMutableMap()
        val existingUsbEvents = existing.usbConnectionEvents.toMutableList()
        val usbEventsToInsert = mutableListOf<UsbConnectionEventEntity>()
        val usbKeysToRecount = mutableSetOf<String>()
        var ueImported = 0
        var ueSplit = 0
        var ueDup = 0
        var ueConflict = 0
        var ueInvalid = 0

        for (ev in incoming.usbConnectionEvents.sortedBy { it.attachedAt }) {
            val end = ev.detachedAt ?: (ev.attachedAt + ev.durationMs)
            val valid = ev.deviceKey.isNotBlank() &&
                ev.attachedAt > 0L &&
                end >= ev.attachedAt &&
                isValidLocalDate(ev.localDate)
            if (!valid) {
                ueInvalid++
                continue
            }
            val exact = existingUsbEvents.any { ex ->
                val exEnd = ex.detachedAt ?: (ex.attachedAt + ex.durationMs)
                ex.deviceKey == ev.deviceKey &&
                    abs(ex.attachedAt - ev.attachedAt) <= EXACT_TIME_TOLERANCE_MS &&
                    abs(exEnd - end) <= EXACT_TIME_TOLERANCE_MS
            }
            if (exact) {
                ueDup++
                continue
            }

            val existingForDev = claimedUsbByKey[ev.deviceKey].orEmpty()
            val normalizedEnd = end.coerceAtLeast(ev.attachedAt + 1L)
            if (!hasAnyOverlap(ev.attachedAt, normalizedEnd, existingForDev, EXACT_TIME_TOLERANCE_MS)) {
                if (ev.detachedAt == null) finalizedOpenSessionsCount++
                val copy = ev.copy(
                    id = 0L,
                    detachedAt = end,
                    durationMs = (end - ev.attachedAt).coerceAtLeast(0L),
                    isEstimatedDisconnect = if (ev.detachedAt == null) true else ev.isEstimatedDisconnect
                )
                usbEventsToInsert.add(copy)
                existingUsbEvents.add(copy)
                claimedUsbByKey[ev.deviceKey] = mergeSortedIntervals(
                    existingForDev + TimeInterval(copy.attachedAt, end)
                )
                usbKeysToRecount.add(copy.deviceKey)
                datesWithNewBatOrUsb.add(copy.localDate)
                ueImported++
            } else {
                val gaps = subtractIntervals(
                    ev.attachedAt,
                    normalizedEnd,
                    existingForDev,
                    MIN_GENERIC_SPLIT_SLICE_MS
                )
                if (gaps.isEmpty()) {
                    ueConflict++
                } else {
                    for (gap in gaps) {
                        val slice = ev.copy(
                            id = 0L,
                            attachedAt = gap.start,
                            detachedAt = gap.end,
                            localDate = TimeAndFormatUtils.formatLocalDate(gap.start),
                            durationMs = gap.durationMs,
                            isEstimatedDisconnect = if (gap.end < normalizedEnd) true else ev.isEstimatedDisconnect
                        )
                        usbEventsToInsert.add(slice)
                        existingUsbEvents.add(slice)
                        claimedUsbByKey[ev.deviceKey] = mergeSortedIntervals(
                            claimedUsbByKey[ev.deviceKey].orEmpty() + TimeInterval(gap.start, gap.end)
                        )
                        usbKeysToRecount.add(slice.deviceKey)
                        datesWithNewBatOrUsb.add(slice.localDate)
                        ueImported++
                        ueSplit++
                    }
                }
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "USB Connection Events",
                foundInBackup = incoming.usbConnectionEvents.size,
                toImport = ueImported,
                splitSlices = ueSplit,
                preservedExisting = existing.usbConnectionEvents.size,
                duplicatesSkipped = ueDup,
                conflictsDetected = ueConflict,
                invalidOrUnsupported = ueInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 9. External Power Events
        // -------------------------------------------------------------------------
        var claimedPowerIntervals = mergeSortedIntervals(
            existing.externalPowerEvents.map { ev ->
                val end = ev.endTime ?: (ev.startTime + ev.durationMs)
                TimeInterval(ev.startTime, end.coerceAtLeast(ev.startTime))
            }
        )
        val existingPowerList = existing.externalPowerEvents.toMutableList()
        val powerToInsert = mutableListOf<ExternalPowerEventEntity>()
        var pwImported = 0
        var pwSplit = 0
        var pwDup = 0
        var pwConflict = 0
        var pwInvalid = 0

        for (pw in incoming.externalPowerEvents.sortedBy { it.startTime }) {
            val end = pw.endTime ?: (pw.startTime + pw.durationMs)
            val valid = pw.powerSource in setOf(
                PowerSources.AC, PowerSources.USB, PowerSources.WIRELESS, PowerSources.OTHER, PowerSources.BATTERY
            ) &&
                pw.startTime > 0L &&
                end >= pw.startTime &&
                pw.initialPct in 0..100 &&
                pw.finalPct in 0..100 &&
                isValidLocalDate(pw.localDate)
            if (!valid) {
                pwInvalid++
                continue
            }
            val exact = existingPowerList.any { ex ->
                val exEnd = ex.endTime ?: (ex.startTime + ex.durationMs)
                ex.powerSource == pw.powerSource &&
                    abs(ex.startTime - pw.startTime) <= EXACT_TIME_TOLERANCE_MS &&
                    abs(exEnd - end) <= EXACT_TIME_TOLERANCE_MS
            }
            if (exact) {
                pwDup++
                continue
            }
            val normalizedEnd = end.coerceAtLeast(pw.startTime + 1L)
            if (!hasAnyOverlap(pw.startTime, normalizedEnd, claimedPowerIntervals, EXACT_TIME_TOLERANCE_MS)) {
                if (pw.endTime == null) finalizedOpenSessionsCount++
                val copy = pw.copy(
                    id = 0L,
                    endTime = end,
                    durationMs = (end - pw.startTime).coerceAtLeast(0L)
                )
                powerToInsert.add(copy)
                existingPowerList.add(copy)
                claimedPowerIntervals = mergeSortedIntervals(
                    claimedPowerIntervals + TimeInterval(copy.startTime, end)
                )
                pwImported++
            } else {
                val gaps = subtractIntervals(
                    pw.startTime,
                    normalizedEnd,
                    claimedPowerIntervals,
                    MIN_GENERIC_SPLIT_SLICE_MS
                )
                if (gaps.isEmpty()) {
                    pwConflict++
                } else {
                    for (gap in gaps) {
                        val slice = pw.copy(
                            id = 0L,
                            startTime = gap.start,
                            endTime = gap.end,
                            localDate = TimeAndFormatUtils.formatLocalDate(gap.start),
                            durationMs = gap.durationMs,
                            // Never fabricate split power/energy metrics
                            avgPowerW = null,
                            energyJ = null
                        )
                        powerToInsert.add(slice)
                        existingPowerList.add(slice)
                        claimedPowerIntervals = mergeSortedIntervals(
                            claimedPowerIntervals + TimeInterval(gap.start, gap.end)
                        )
                        pwImported++
                        pwSplit++
                    }
                }
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "External Power Events",
                foundInBackup = incoming.externalPowerEvents.size,
                toImport = pwImported,
                splitSlices = pwSplit,
                preservedExisting = existing.externalPowerEvents.size,
                duplicatesSkipped = pwDup,
                conflictsDetected = pwConflict,
                invalidOrUnsupported = pwInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 10. Monitoring Events
        // -------------------------------------------------------------------------
        val existingEventKeys = existing.monitoringEvents
            .mapTo(mutableSetOf()) { MonitoringEventKey(it.timestamp, it.category, it.status, it.message) }
        val eventsToInsert = mutableListOf<MonitoringEventEntity>()
        var evDup = 0
        var evInvalid = 0

        for (ev in incoming.monitoringEvents) {
            if (ev.timestamp <= 0L || ev.category.isBlank() || ev.status.isBlank()) {
                evInvalid++
                continue
            }
            val key = MonitoringEventKey(ev.timestamp, ev.category, ev.status, ev.message)
            if (key in existingEventKeys) {
                evDup++
            } else {
                existingEventKeys.add(key)
                eventsToInsert.add(ev.copy(id = 0L))
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Monitoring Events",
                foundInBackup = incoming.monitoringEvents.size,
                toImport = eventsToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.monitoringEvents.size,
                duplicatesSkipped = evDup,
                conflictsDetected = 0,
                invalidOrUnsupported = evInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 11. True Battery Use Hourly App & Device Context
        // -------------------------------------------------------------------------
        val existingTrueAppMap = existing.trueBatteryHourlyApps
            .associateBy { it.packageName to it.hourStartEpoch }
            .toMutableMap()
        val trueAppToInsert = mutableListOf<TrueBatteryHourlyAppEntity>()
        var tbaDup = 0
        var tbaConflict = 0
        var tbaInvalid = 0

        for (tba in incoming.trueBatteryHourlyApps) {
            val valid = tba.packageName.isNotBlank() &&
                tba.hourStartEpoch > 0L &&
                tba.hourEndEpoch > tba.hourStartEpoch &&
                isValidLocalDate(tba.localDate) &&
                tba.hourOfDay in 0..23 &&
                tba.totalMah >= 0.0
            if (!valid) {
                tbaInvalid++
                continue
            }
            val key = tba.packageName to tba.hourStartEpoch
            val ex = existingTrueAppMap[key]
            if (ex == null) {
                val copy = tba.copy(id = 0L)
                trueAppToInsert.add(copy)
                existingTrueAppMap[key] = copy
            } else if (nullableDoublesClose(ex.totalMah, tba.totalMah) &&
                nullableDoublesClose(ex.foregroundMah, tba.foregroundMah) &&
                nullableDoublesClose(ex.backgroundMah, tba.backgroundMah)
            ) {
                tbaDup++
            } else {
                tbaConflict++
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "True Battery Hourly Apps",
                foundInBackup = incoming.trueBatteryHourlyApps.size,
                toImport = trueAppToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.trueBatteryHourlyApps.size,
                duplicatesSkipped = tbaDup,
                conflictsDetected = tbaConflict,
                invalidOrUnsupported = tbaInvalid
            )
        )

        val existingTrueDevMap = existing.trueBatteryHourlyDevices
            .associateBy { it.hourStartEpoch }
            .toMutableMap()
        val trueDevToInsert = mutableListOf<TrueBatteryHourlyDeviceEntity>()
        var tbdDup = 0
        var tbdConflict = 0
        var tbdInvalid = 0

        for (tbd in incoming.trueBatteryHourlyDevices) {
            val valid = tbd.hourStartEpoch > 0L &&
                tbd.hourEndEpoch > tbd.hourStartEpoch &&
                isValidLocalDate(tbd.localDate) &&
                tbd.hourOfDay in 0..23
            if (!valid) {
                tbdInvalid++
                continue
            }
            val ex = existingTrueDevMap[tbd.hourStartEpoch]
            if (ex == null) {
                trueDevToInsert.add(tbd)
                existingTrueDevMap[tbd.hourStartEpoch] = tbd
            } else if (nullableDoublesClose(ex.appAttributableMah, tbd.appAttributableMah) &&
                nullableDoublesClose(ex.wholeDeviceDischargeMah, tbd.wholeDeviceDischargeMah)
            ) {
                tbdDup++
            } else {
                tbdConflict++
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "True Battery Device Baseline",
                foundInBackup = incoming.trueBatteryHourlyDevices.size,
                toImport = trueDevToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.trueBatteryHourlyDevices.size,
                duplicatesSkipped = tbdDup,
                conflictsDetected = tbdConflict,
                invalidOrUnsupported = tbdInvalid
            )
        )

        // -------------------------------------------------------------------------
        // 12. Network Monitoring Sessions, Samples & Per-App Usage
        // -------------------------------------------------------------------------
        val existingNetSessions = existing.monitoringSessions.associateBy { it.sessionId }.toMutableMap()
        val netSessionsToInsert = mutableListOf<MonitoringSessionEntity>()
        var netSessDup = 0
        var netSessConflict = 0
        var netSessInvalid = 0

        val maxSampleEndBySession = incoming.monitoringSamples
            .groupBy { it.sessionId }
            .mapValues { (_, list) -> list.maxOfOrNull { it.intervalEndMs } ?: 0L }

        for (ms in incoming.monitoringSessions) {
            if (ms.sessionId.isBlank() || ms.startTimeMs <= 0L) {
                netSessInvalid++
                continue
            }
            val parsedStatus = MonitoringSessionStatus.fromKey(ms.status)
            val normalizedMs = if (parsedStatus.isOpen || ms.endTimeMs == null) {
                val maxSampleEnd = maxSampleEndBySession[ms.sessionId] ?: 0L
                val resolvedEnd = ms.endTimeMs ?: maxOf(ms.startTimeMs, ms.lastVerifiedSampleAtMs, maxSampleEnd)
                ms.copy(
                    status = MonitoringSessionStatus.FINALIZED.key,
                    endTimeMs = resolvedEnd,
                    graceStartedAtMs = null,
                    graceDeadlineMs = null,
                    graceReason = ms.graceReason ?: "Finalized during restore",
                    lastVerifiedSampleAtMs = maxOf(ms.lastVerifiedSampleAtMs, resolvedEnd)
                )
            } else {
                ms
            }
            val ex = existingNetSessions[ms.sessionId]
            if (ex == null) {
                if (parsedStatus.isOpen || ms.endTimeMs == null) finalizedOpenSessionsCount++
                netSessionsToInsert.add(normalizedMs)
                existingNetSessions[ms.sessionId] = normalizedMs
            } else if (
                (ex.startTimeMs == ms.startTimeMs && ex.endTimeMs == ms.endTimeMs && ex.status == ms.status) ||
                (ex.startTimeMs == normalizedMs.startTimeMs && ex.endTimeMs == normalizedMs.endTimeMs && ex.status == normalizedMs.status)
            ) {
                netSessDup++
            } else {
                netSessConflict++
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Network Monitor Sessions",
                foundInBackup = incoming.monitoringSessions.size,
                toImport = netSessionsToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.monitoringSessions.size,
                duplicatesSkipped = netSessDup,
                conflictsDetected = netSessConflict,
                invalidOrUnsupported = netSessInvalid
            )
        )

        val knownNetSessionIds = existingNetSessions.keys
        val existingSampleKeys = existing.monitoringSamples.mapTo(mutableSetOf()) {
            MonitoringSampleKey(it.sessionId, it.intervalStartMs, it.intervalEndMs, it.transportType)
        }
        val netSamplesToInsert = mutableListOf<MonitoringSampleEntity>()
        val compactSessionIds = mutableSetOf<String>()
        var netSampleDup = 0
        var netSampleInvalid = 0

        for (sample in incoming.monitoringSamples) {
            val valid = sample.sessionId.isNotBlank() &&
                sample.sessionId in knownNetSessionIds &&
                sample.intervalStartMs > 0L &&
                sample.intervalEndMs >= sample.intervalStartMs &&
                sample.configuredIntervalSec > 1
            if (!valid) {
                netSampleInvalid++
                continue
            }
            val key = MonitoringSampleKey(
                sessionId = sample.sessionId,
                intervalStartMs = sample.intervalStartMs,
                intervalEndMs = sample.intervalEndMs,
                transportType = sample.transportType
            )
            if (key in existingSampleKeys) {
                netSampleDup++
            } else {
                existingSampleKeys.add(key)
                netSamplesToInsert.add(sample.copy(id = 0L))
                if (sample.configuredIntervalSec < NetworkSessionLifecycleEngine.HISTORY_BUCKET_MIN_SEC) {
                    compactSessionIds.add(sample.sessionId)
                }
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Network Monitor Samples",
                foundInBackup = incoming.monitoringSamples.size,
                toImport = netSamplesToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.monitoringSamples.size,
                duplicatesSkipped = netSampleDup,
                conflictsDetected = 0,
                invalidOrUnsupported = netSampleInvalid
            )
        )

        val existingSessionAppKeys = existing.monitoringSessionAppUsage.mapTo(mutableSetOf()) { it.sessionId to it.uid }
        val sessionAppToInsert = mutableListOf<MonitoringSessionAppUsageEntity>()
        var sessAppDup = 0
        var sessAppInvalid = 0

        for (sa in incoming.monitoringSessionAppUsage) {
            if (sa.sessionId.isBlank() || sa.sessionId !in knownNetSessionIds || sa.uid < 0) {
                sessAppInvalid++
                continue
            }
            val key = sa.sessionId to sa.uid
            if (key in existingSessionAppKeys) {
                sessAppDup++
            } else {
                existingSessionAppKeys.add(key)
                sessionAppToInsert.add(sa)
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Network Session App Usage",
                foundInBackup = incoming.monitoringSessionAppUsage.size,
                toImport = sessionAppToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.monitoringSessionAppUsage.size,
                duplicatesSkipped = sessAppDup,
                conflictsDetected = 0,
                invalidOrUnsupported = sessAppInvalid
            )
        )

        val existingIntervalAppKeys = existing.monitoringIntervalAppUsage.mapTo(mutableSetOf()) {
            MonitoringIntervalAppKey(it.sessionId, it.intervalStartMs, it.intervalEndMs, it.uid)
        }
        val intervalAppToInsert = mutableListOf<MonitoringIntervalAppUsageEntity>()
        var intAppDup = 0
        var intAppInvalid = 0

        for (ia in incoming.monitoringIntervalAppUsage) {
            if (ia.sessionId.isBlank() || ia.sessionId !in knownNetSessionIds ||
                ia.intervalStartMs <= 0L || ia.intervalEndMs < ia.intervalStartMs || ia.uid < 0
            ) {
                intAppInvalid++
                continue
            }
            val key = MonitoringIntervalAppKey(ia.sessionId, ia.intervalStartMs, ia.intervalEndMs, ia.uid)
            if (key in existingIntervalAppKeys) {
                intAppDup++
            } else {
                existingIntervalAppKeys.add(key)
                intervalAppToInsert.add(ia.copy(id = 0L))
            }
        }
        categories.add(
            RestoreCategorySummary(
                category = "Network Interval App Usage",
                foundInBackup = incoming.monitoringIntervalAppUsage.size,
                toImport = intervalAppToInsert.size,
                splitSlices = 0,
                preservedExisting = existing.monitoringIntervalAppUsage.size,
                duplicatesSkipped = intAppDup,
                conflictsDetected = 0,
                invalidOrUnsupported = intAppInvalid
            )
        )

        // --- Measured Coverage Ledger (merge union of covered millisecond offsets per hour) ---
        val existingCoverageByHour = existing.measuredCoverageHours.associateBy { it.hourStartEpoch }
        val coverageToUpsert = mutableListOf<MeasuredCoverageHourEntity>()
        var covDup = 0
        for (inc in incoming.measuredCoverageHours) {
            val cur = existingCoverageByHour[inc.hourStartEpoch]
            if (cur == null) {
                coverageToUpsert.add(inc)
            } else {
                val mergedApp = TimeIntervalUtils.mergeEncodedHourOffsets(
                    inc.hourStartEpoch,
                    cur.measuredAppIntervalsCompact,
                    TimeIntervalUtils.decodeRelativeOffsets(inc.hourStartEpoch, inc.measuredAppIntervalsCompact)
                )
                val mergedScr = TimeIntervalUtils.mergeEncodedHourOffsets(
                    inc.hourStartEpoch,
                    cur.measuredScreenIntervalsCompact,
                    TimeIntervalUtils.decodeRelativeOffsets(inc.hourStartEpoch, inc.measuredScreenIntervalsCompact)
                )
                val mergedAppMs = TimeIntervalUtils.totalDurationMs(TimeIntervalUtils.decodeRelativeOffsets(inc.hourStartEpoch, mergedApp))
                val mergedScrMs = TimeIntervalUtils.totalDurationMs(TimeIntervalUtils.decodeRelativeOffsets(inc.hourStartEpoch, mergedScr))
                val nextAppMs = maxOf(cur.measuredAppMs, inc.measuredAppMs, mergedAppMs)
                val nextScrMs = maxOf(cur.measuredScreenOnMs, inc.measuredScreenOnMs, mergedScrMs)
                val nextDurationOnly = mergedScr.isEmpty() && (cur.durationOnly || inc.durationOnly)
                val unchanged = mergedApp == cur.measuredAppIntervalsCompact &&
                    mergedScr == cur.measuredScreenIntervalsCompact &&
                    nextAppMs == cur.measuredAppMs &&
                    nextScrMs == cur.measuredScreenOnMs &&
                    nextDurationOnly == cur.durationOnly
                if (unchanged) {
                    covDup++
                } else {
                    coverageToUpsert.add(
                        cur.copy(
                            measuredAppMs = nextAppMs,
                            measuredScreenOnMs = nextScrMs,
                            measuredAppIntervalsCompact = mergedApp,
                            measuredScreenIntervalsCompact = mergedScr,
                            hasMeasuredAppCoverage = cur.hasMeasuredAppCoverage || inc.hasMeasuredAppCoverage || nextAppMs > 0L,
                            hasMeasuredDeviceCoverage = cur.hasMeasuredDeviceCoverage || inc.hasMeasuredDeviceCoverage || nextScrMs > 0L,
                            updatedAtMs = maxOf(cur.updatedAtMs, inc.updatedAtMs),
                            durationOnly = nextDurationOnly
                        )
                    )
                }
            }
        }
        if (incoming.measuredCoverageHours.isNotEmpty()) {
            categories.add(
                RestoreCategorySummary(
                    category = "Measured Coverage Ledger",
                    foundInBackup = incoming.measuredCoverageHours.size,
                    toImport = coverageToUpsert.size,
                    splitSlices = 0,
                    preservedExisting = existing.measuredCoverageHours.size,
                    duplicatesSkipped = covDup,
                    conflictsDetected = 0,
                    invalidOrUnsupported = 0
                )
            )
        }

        // --- Recovered Coverage Tables (interval union, never overwrite existing spans) ---
        val existingRecCovByHour = existing.recoveredCoverageHours.associateBy { it.hourStartEpoch }
        val recCovToUpsert = mutableListOf<RecoveredCoverageHourEntity>()
        for (rc in incoming.recoveredCoverageHours) {
            val ex = existingRecCovByHour[rc.hourStartEpoch]
            if (ex == null) {
                recCovToUpsert.add(rc)
            } else {
                val mergedOn = TimeIntervalUtils.mergeEncodedHourOffsets(
                    rc.hourStartEpoch,
                    ex.recoveredScreenIntervalsCompact,
                    TimeIntervalUtils.decodeRelativeOffsets(rc.hourStartEpoch, rc.recoveredScreenIntervalsCompact)
                )
                val mergedOff = TimeIntervalUtils.mergeEncodedHourOffsets(
                    rc.hourStartEpoch,
                    ex.recoveredScreenOffIntervalsCompact,
                    TimeIntervalUtils.decodeRelativeOffsets(rc.hourStartEpoch, rc.recoveredScreenOffIntervalsCompact)
                )
                if (mergedOn != ex.recoveredScreenIntervalsCompact || mergedOff != ex.recoveredScreenOffIntervalsCompact) {
                    recCovToUpsert.add(
                        ex.copy(
                            recoveredScreenIntervalsCompact = mergedOn,
                            recoveredScreenOffIntervalsCompact = mergedOff,
                            updatedAtMs = maxOf(ex.updatedAtMs, rc.updatedAtMs)
                        )
                    )
                }
            }
        }

        val existingRecAppCovByKey = existing.recoveredAppCoverageHours.associateBy { it.packageName to it.hourStartEpoch }
        val recAppCovToUpsert = mutableListOf<RecoveredAppCoverageHourEntity>()
        for (rac in incoming.recoveredAppCoverageHours) {
            val key = rac.packageName to rac.hourStartEpoch
            val ex = existingRecAppCovByKey[key]
            if (ex == null) {
                recAppCovToUpsert.add(rac)
            } else {
                val mergedCompact = TimeIntervalUtils.mergeEncodedHourOffsets(
                    rac.hourStartEpoch,
                    ex.recoveredIntervalsCompact,
                    TimeIntervalUtils.decodeRelativeOffsets(rac.hourStartEpoch, rac.recoveredIntervalsCompact)
                )
                if (mergedCompact != ex.recoveredIntervalsCompact) {
                    recAppCovToUpsert.add(
                        ex.copy(
                            recoveredIntervalsCompact = mergedCompact,
                            updatedAtMs = maxOf(ex.updatedAtMs, rac.updatedAtMs)
                        )
                    )
                }
            }
        }

        // --- Recovered Screen-Time Tables (preserve provenance & metrics; never overwrite existing/sealed) ---
        val existingRecAppKeys = existing.recoveredHourlyAppScreen.mapTo(mutableSetOf()) { it.packageName to it.hourStartEpoch }
        val recAppToInsert = mutableListOf<RecoveredHourlyAppScreenEntity>()
        var recAppDup = 0
        for (ra in incoming.recoveredHourlyAppScreen) {
            val key = ra.packageName to ra.hourStartEpoch
            if (key in existingRecAppKeys) {
                recAppDup++
            } else {
                existingRecAppKeys.add(key)
                recAppToInsert.add(ra.copy(id = 0L))
            }
        }
        if (incoming.recoveredHourlyAppScreen.isNotEmpty()) {
            categories.add(
                RestoreCategorySummary(
                    category = "Recovered Hourly App Screen",
                    foundInBackup = incoming.recoveredHourlyAppScreen.size,
                    toImport = recAppToInsert.size,
                    splitSlices = 0,
                    preservedExisting = existing.recoveredHourlyAppScreen.size,
                    duplicatesSkipped = recAppDup,
                    conflictsDetected = 0,
                    invalidOrUnsupported = 0
                )
            )
        }

        val existingRecDevHours = existing.recoveredHourlyDeviceScreen.mapTo(mutableSetOf()) { it.hourStartEpoch }
        val recDevToInsert = mutableListOf<RecoveredHourlyDeviceScreenEntity>()
        var recDevDup = 0
        for (rd in incoming.recoveredHourlyDeviceScreen) {
            if (rd.hourStartEpoch in existingRecDevHours) {
                recDevDup++
            } else {
                existingRecDevHours.add(rd.hourStartEpoch)
                recDevToInsert.add(rd)
            }
        }
        if (incoming.recoveredHourlyDeviceScreen.isNotEmpty()) {
            categories.add(
                RestoreCategorySummary(
                    category = "Recovered Hourly Device Screen",
                    foundInBackup = incoming.recoveredHourlyDeviceScreen.size,
                    toImport = recDevToInsert.size,
                    splitSlices = 0,
                    preservedExisting = existing.recoveredHourlyDeviceScreen.size,
                    duplicatesSkipped = recDevDup,
                    conflictsDetected = 0,
                    invalidOrUnsupported = 0
                )
            )
        }

        val existingRecDailyDates = existing.recoveredDailyScreen.mapTo(mutableSetOf()) { it.localDate }
        val recDailyToInsert = mutableListOf<RecoveredDailyScreenEntity>()
        var recDailyDup = 0
        for (rday in incoming.recoveredDailyScreen) {
            if (rday.localDate in existingRecDailyDates) {
                recDailyDup++
            } else {
                existingRecDailyDates.add(rday.localDate)
                recDailyToInsert.add(rday.copy(source = MeasurementQuality.RECOVERED))
            }
        }
        if (incoming.recoveredDailyScreen.isNotEmpty()) {
            categories.add(
                RestoreCategorySummary(
                    category = "Recovered Daily Screen",
                    foundInBackup = incoming.recoveredDailyScreen.size,
                    toImport = recDailyToInsert.size,
                    splitSlices = 0,
                    preservedExisting = existing.recoveredDailyScreen.size,
                    duplicatesSkipped = recDailyDup,
                    conflictsDetected = 0,
                    invalidOrUnsupported = 0
                )
            )
        }

        // --- True Battery UID Checkpoints (only import missing UIDs; never overwrite live device checkpoints) ---
        val existingCheckpointsByUid = existing.trueBatteryCheckpoints.associateBy { it.uid }
        val checkpointsToInsert = mutableListOf<TrueBatteryCheckpointEntity>()
        var cpDup = 0
        var cpInvalid = 0
        for (cp in incoming.trueBatteryCheckpoints) {
            if (cp.capturedAtEpochMs < 0L) {
                cpInvalid++
                continue
            }
            val ex = existingCheckpointsByUid[cp.uid]
            if (ex == null) {
                checkpointsToInsert.add(cp)
            } else {
                cpDup++
            }
        }
        if (incoming.trueBatteryCheckpoints.isNotEmpty()) {
            categories.add(
                RestoreCategorySummary(
                    category = "True Battery Checkpoints",
                    foundInBackup = incoming.trueBatteryCheckpoints.size,
                    toImport = checkpointsToInsert.size,
                    splitSlices = 0,
                    preservedExisting = existing.trueBatteryCheckpoints.size,
                    duplicatesSkipped = cpDup,
                    conflictsDetected = 0,
                    invalidOrUnsupported = cpInvalid
                )
            )
        }

        // --- Estimated (H) tables: separate from M; insert if absent, fill ONLY NULL columns on collision (never sum or overwrite) ---
        val existingEstAppsByKey = existing.estimatedHourlyApps.associateBy { it.packageName to it.hourStartEpoch }.toMutableMap()
        val estAppToUpsert = mutableListOf<EstimatedHourlyAppEntity>()
        var estAppDup = 0
        for (ea in incoming.estimatedHourlyApps) {
            val key = ea.packageName to ea.hourStartEpoch
            val ex = existingEstAppsByKey[key]
            if (ex == null) {
                val safe = ea.copy(id = 0L, measurementQuality = MeasurementQuality.RECOVERY_ESTIMATED)
                existingEstAppsByKey[key] = safe
                estAppToUpsert.add(safe)
            } else {
                val filled = ex.copy(
                    attributedMah = ex.attributedMah ?: ea.attributedMah,
                    attributedEnergyJ = ex.attributedEnergyJ ?: ea.attributedEnergyJ,
                    wifiRxBytes = ex.wifiRxBytes ?: ea.wifiRxBytes,
                    wifiTxBytes = ex.wifiTxBytes ?: ea.wifiTxBytes,
                    mobileRxBytes = ex.mobileRxBytes ?: ea.mobileRxBytes,
                    mobileTxBytes = ex.mobileTxBytes ?: ea.mobileTxBytes
                )
                if (filled != ex) {
                    existingEstAppsByKey[key] = filled
                    estAppToUpsert.add(filled)
                } else {
                    estAppDup++
                }
            }
        }
        if (incoming.estimatedHourlyApps.isNotEmpty()) {
            categories.add(
                RestoreCategorySummary(
                    category = "Estimated Hourly Apps (H)",
                    foundInBackup = incoming.estimatedHourlyApps.size,
                    toImport = estAppToUpsert.size,
                    splitSlices = 0,
                    preservedExisting = existing.estimatedHourlyApps.size,
                    duplicatesSkipped = estAppDup,
                    conflictsDetected = 0,
                    invalidOrUnsupported = 0
                )
            )
        }

        val existingEstDevsByHour = existing.estimatedHourlyDevices.associateBy { it.hourStartEpoch }.toMutableMap()
        val estDevToUpsert = mutableListOf<EstimatedHourlyDeviceEntity>()
        var estDevDup = 0
        for (ed in incoming.estimatedHourlyDevices) {
            val ex = existingEstDevsByHour[ed.hourStartEpoch]
            if (ex == null) {
                val safe = ed.copy(quality = MeasurementQuality.RECOVERY_ESTIMATED)
                existingEstDevsByHour[ed.hourStartEpoch] = safe
                estDevToUpsert.add(safe)
            } else {
                val filled = ex.copy(
                    wholeDeviceDischargeMah = ex.wholeDeviceDischargeMah ?: ed.wholeDeviceDischargeMah,
                    screenOnDischargeMah = ex.screenOnDischargeMah ?: ed.screenOnDischargeMah,
                    screenOffDischargeMah = ex.screenOffDischargeMah ?: ed.screenOffDischargeMah,
                    appAttributedMah = ex.appAttributedMah ?: ed.appAttributedMah,
                    unallocatedMah = ex.unallocatedMah ?: ed.unallocatedMah,
                    reconciliationAdjustmentMah = ex.reconciliationAdjustmentMah ?: ed.reconciliationAdjustmentMah,
                    totalEnergyJ = ex.totalEnergyJ ?: ed.totalEnergyJ,
                    screenOffEnergyJ = ex.screenOffEnergyJ ?: ed.screenOffEnergyJ,
                    wifiRxBytes = ex.wifiRxBytes ?: ed.wifiRxBytes,
                    wifiTxBytes = ex.wifiTxBytes ?: ed.wifiTxBytes,
                    mobileRxBytes = ex.mobileRxBytes ?: ed.mobileRxBytes,
                    mobileTxBytes = ex.mobileTxBytes ?: ed.mobileTxBytes
                )
                if (filled != ex) {
                    existingEstDevsByHour[ed.hourStartEpoch] = filled
                    estDevToUpsert.add(filled)
                } else {
                    estDevDup++
                }
            }
        }
        if (incoming.estimatedHourlyDevices.isNotEmpty()) {
            categories.add(
                RestoreCategorySummary(
                    category = "Estimated Hourly Device (H)",
                    foundInBackup = incoming.estimatedHourlyDevices.size,
                    toImport = estDevToUpsert.size,
                    splitSlices = 0,
                    preservedExisting = existing.estimatedHourlyDevices.size,
                    duplicatesSkipped = estDevDup,
                    conflictsDetected = 0,
                    invalidOrUnsupported = 0
                )
            )
        }

        val existingEstDailyByDate = existing.estimatedDaily.associateBy { it.localDate }.toMutableMap()
        val estDailyToUpsert = mutableListOf<EstimatedDailyEntity>()
        var estDailyDup = 0
        for (eday in incoming.estimatedDaily) {
            val ex = existingEstDailyByDate[eday.localDate]
            if (ex == null) {
                existingEstDailyByDate[eday.localDate] = eday
                estDailyToUpsert.add(eday)
            } else {
                val filled = ex.copy(
                    wholeDeviceDischargeMah = ex.wholeDeviceDischargeMah ?: eday.wholeDeviceDischargeMah,
                    appAttributedMah = ex.appAttributedMah ?: eday.appAttributedMah,
                    screenOffDischargeMah = ex.screenOffDischargeMah ?: eday.screenOffDischargeMah,
                    unallocatedMah = ex.unallocatedMah ?: eday.unallocatedMah,
                    totalEnergyJ = ex.totalEnergyJ ?: eday.totalEnergyJ,
                    wifiRxBytes = ex.wifiRxBytes ?: eday.wifiRxBytes,
                    wifiTxBytes = ex.wifiTxBytes ?: eday.wifiTxBytes,
                    mobileRxBytes = ex.mobileRxBytes ?: eday.mobileRxBytes,
                    mobileTxBytes = ex.mobileTxBytes ?: eday.mobileTxBytes
                )
                if (filled != ex) {
                    existingEstDailyByDate[eday.localDate] = filled
                    estDailyToUpsert.add(filled)
                } else {
                    estDailyDup++
                }
            }
        }
        if (incoming.estimatedDaily.isNotEmpty()) {
            categories.add(
                RestoreCategorySummary(
                    category = "Estimated Daily (H)",
                    foundInBackup = incoming.estimatedDaily.size,
                    toImport = estDailyToUpsert.size,
                    splitSlices = 0,
                    preservedExisting = existing.estimatedDaily.size,
                    duplicatesSkipped = estDailyDup,
                    conflictsDetected = 0,
                    invalidOrUnsupported = 0
                )
            )
        }

        val existingEstTbAppsByKey = existing.estimatedTrueBatteryApps.associateBy { it.packageName to it.hourStartEpoch }.toMutableMap()
        val estTbAppToUpsert = mutableListOf<EstimatedTrueBatteryAppEntity>()
        for (eta in incoming.estimatedTrueBatteryApps) {
            val key = eta.packageName to eta.hourStartEpoch
            if (key !in existingEstTbAppsByKey) {
                val safe = eta.copy(id = 0L, measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED)
                existingEstTbAppsByKey[key] = safe
                estTbAppToUpsert.add(safe)
            }
        }

        val existingEstTbDevsByHour = existing.estimatedTrueBatteryDevices.associateBy { it.hourStartEpoch }.toMutableMap()
        val estTbDevToUpsert = mutableListOf<EstimatedTrueBatteryDeviceEntity>()
        for (etd in incoming.estimatedTrueBatteryDevices) {
            if (etd.hourStartEpoch !in existingEstTbDevsByHour) {
                val safe = etd.copy(measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED)
                existingEstTbDevsByHour[etd.hourStartEpoch] = safe
                estTbDevToUpsert.add(safe)
            }
        }

        val preview = RestoreMergePreview(
            totalRecordsFound = categories.sumOf { it.foundInBackup },
            newRecordsToImport = categories.sumOf { it.toImport },
            splitIntervalsToImport = categories.sumOf { it.splitSlices },
            existingRecordsToPreserve = existing.totalRecordCount(),
            duplicateRecordsToSkip = categories.sumOf { it.duplicatesSkipped },
            conflictingRecordsDetected = categories.sumOf { it.conflictsDetected },
            invalidOrUnsupportedRecords = categories.sumOf { it.invalidOrUnsupported },
            categories = categories,
            finalizedOpenSessions = finalizedOpenSessionsCount
        )

        return MergePlan(
            preview = preview,
            appIdentitiesToInsert = appToInsert,
            batterySessionImports = batImports,
            rawScreenToInsert = finalScreenToInsert,
            rawForegroundToInsert = finalFgToInsert,
            hourlyAppToInsert = hourlyAppToInsert,
            hourlyDeviceToInsert = hourlyDevToInsert,
            dailyToInsert = dailyToInsert,
            usbDevicesToInsert = usbDevToInsert,
            usbEventsToInsert = usbEventsToInsert,
            usbDeviceKeysToRecount = usbKeysToRecount,
            externalPowerToInsert = powerToInsert,
            monitoringEventsToInsert = eventsToInsert,
            trueBatteryAppToInsert = trueAppToInsert,
            trueBatteryDeviceToInsert = trueDevToInsert,
            trueBatteryCheckpointsToInsert = checkpointsToInsert,
            monitoringSessionsToInsert = netSessionsToInsert,
            monitoringSamplesToInsert = netSamplesToInsert,
            monitoringSessionAppUsageToInsert = sessionAppToInsert,
            monitoringIntervalAppUsageToInsert = intervalAppToInsert,
            measuredCoverageToUpsert = coverageToUpsert,
            recoveredCoverageToUpsert = recCovToUpsert,
            recoveredAppCoverageToUpsert = recAppCovToUpsert,
            recoveredHourlyAppToInsert = recAppToInsert,
            recoveredHourlyDeviceToInsert = recDevToInsert,
            recoveredDailyToInsert = recDailyToInsert,
            estimatedHourlyAppToUpsert = estAppToUpsert,
            estimatedHourlyDeviceToUpsert = estDevToUpsert,
            estimatedDailyToUpsert = estDailyToUpsert,
            estimatedTrueBatteryAppToUpsert = estTbAppToUpsert,
            estimatedTrueBatteryDeviceToUpsert = estTbDevToUpsert,
            compactMonitoringSessionIds = compactSessionIds,
            rawScreenIdsToMarkAggregated = rawScreenIdsToMarkAggregated,
            rawForegroundIdsToMarkAggregated = rawForegroundIdsToMarkAggregated,
            datesWithNewHourlyData = datesWithNewHourly,
            datesWithNewBatteryOrUsb = datesWithNewBatOrUsb,
            hasUnaggregatedRaw = hasUnaggregatedRaw
        )
    }

    suspend fun readExistingDataset(db: SupremeOnDatabase): BackupDataset {
        val usageDao = db.usageDao()
        val batteryDao = db.batteryDao()
        val usbDao = db.usbAndPowerDao()
        val eventDao = db.monitoringEventDao()
        val trueBatteryDao = db.trueBatteryDao()
        val netDao = db.networkMonitoringDao()
        val recDao = db.recoveredScreenDao()
        val estDao = db.estimationDao()
        return BackupDataset(
            appIdentities = usageDao.getAllAppIdentitiesSync(),
            rawForegroundSessions = usageDao.getAllRawForegroundSessionsSync(),
            rawScreenSessions = usageDao.getAllRawScreenSessionsSync(),
            rawBatterySamples = batteryDao.getAllRawBatterySamplesSync(),
            hourlyAppAggregates = usageDao.getAllHourlyAppAggregatesSync(),
            hourlyDeviceAggregates = usageDao.getAllHourlyDeviceAggregatesSync(),
            dailyAggregates = usageDao.getAllDailyAggregatesSync(),
            batterySessions = batteryDao.getAllBatterySessionsSync(),
            batteryHealthRecords = batteryDao.getAllBatteryHealthRecordsSync(),
            usbDevices = usbDao.getAllUsbDevicesSync(),
            usbConnectionEvents = usbDao.getAllUsbConnectionEventsSync(),
            externalPowerEvents = usbDao.getAllExternalPowerEventsSync(),
            monitoringEvents = eventDao.getAllEventsSync(),
            trueBatteryHourlyApps = trueBatteryDao.getAllHourlyAppsSync(),
            trueBatteryHourlyDevices = trueBatteryDao.getAllHourlyDevicesSync(),
            trueBatteryCheckpoints = trueBatteryDao.getAllCheckpointsSync(),
            monitoringSessions = netDao.getAllSessionsSync(),
            monitoringSamples = netDao.getAllSamplesSync(),
            monitoringSessionAppUsage = netDao.getAllSessionAppUsageSync(),
            monitoringIntervalAppUsage = netDao.getAllIntervalAppUsageSync(),
            measuredCoverageHours = recDao.getAllCoverageHoursSync(),
            recoveredCoverageHours = recDao.getAllRecoveredCoverageHoursSync(),
            recoveredAppCoverageHours = recDao.getAllRecoveredAppCoverageSync(),
            recoveredHourlyAppScreen = recDao.getAllRecoveredHourlyAppsSync(),
            recoveredHourlyDeviceScreen = recDao.getAllRecoveredHourlyDeviceSync(),
            recoveredDailyScreen = recDao.getAllRecoveredDailySync(),
            estimatedHourlyApps = estDao.getAllEstimatedHourlyAppsSync(),
            estimatedHourlyDevices = estDao.getAllEstimatedHourlyDevicesSync(),
            estimatedDaily = estDao.getAllEstimatedDailySync(),
            estimatedTrueBatteryApps = estDao.getAllEstimatedTrueBatteryAppsSync(),
            estimatedTrueBatteryDevices = estDao.getAllEstimatedTrueBatteryDevicesSync()
        )
    }

    /**
     * Atomically executes [plan] inside a single Room database transaction.
     * Any failure rolls back cleanly without leaving the database partially modified.
     */
    suspend fun executeMerge(db: SupremeOnDatabase, plan: MergePlan): RestoreMergeReport {
        val usageDao = db.usageDao()
        val batteryDao = db.batteryDao()
        val usbDao = db.usbAndPowerDao()
        val eventDao = db.monitoringEventDao()
        val trueBatteryDao = db.trueBatteryDao()
        val netDao = db.networkMonitoringDao()

        db.withTransaction {
            for (app in plan.appIdentitiesToInsert) {
                usageDao.upsertAppIdentity(app)
            }

            for (batImport in plan.batterySessionImports) {
                val newSessionId = batteryDao.insertSession(batImport.session.copy(id = 0L))
                for (sample in batImport.samples) {
                    batteryDao.insertSample(sample.copy(id = 0L, sessionId = newSessionId))
                }
                batImport.healthRecord?.let { hr ->
                    batteryDao.insertHealthRecord(hr.copy(id = 0L, sessionId = newSessionId))
                }
            }
            if (plan.batterySessionImports.isNotEmpty()) {
                batteryDao.deleteAllCheckpoints()
            }

            for (scr in plan.rawScreenToInsert) {
                usageDao.insertRawScreenSession(scr.copy(id = 0L))
            }

            if (plan.rawScreenIdsToMarkAggregated.isNotEmpty()) {
                usageDao.markScreenSessionsAggregated(plan.rawScreenIdsToMarkAggregated)
            }

            for (fg in plan.rawForegroundToInsert) {
                usageDao.insertRawForegroundSession(fg.copy(id = 0L))
            }

            if (plan.rawForegroundIdsToMarkAggregated.isNotEmpty()) {
                usageDao.markForegroundSessionsAggregated(plan.rawForegroundIdsToMarkAggregated)
            }

            for (ha in plan.hourlyAppToInsert) {
                usageDao.upsertHourlyAppAggregate(ha)
            }

            for (hd in plan.hourlyDeviceToInsert) {
                usageDao.upsertHourlyDeviceAggregate(hd)
            }

            for (d in plan.dailyToInsert) {
                usageDao.upsertDailyAggregate(d)
            }

            for (ud in plan.usbDevicesToInsert) {
                usbDao.upsertUsbDevice(ud)
            }

            for (ue in plan.usbEventsToInsert) {
                usbDao.insertUsbConnectionEvent(ue.copy(id = 0L))
            }

            for (deviceKey in plan.usbDeviceKeysToRecount) {
                val count = usbDao.countUsbConnectionsForDevice(deviceKey)
                if (count > 0) {
                    usbDao.updateUsbDeviceTotalInsertions(deviceKey, count)
                }
            }

            for (pw in plan.externalPowerToInsert) {
                usbDao.insertExternalPowerEvent(pw.copy(id = 0L))
            }

            for (ev in plan.monitoringEventsToInsert) {
                eventDao.insert(ev.copy(id = 0L))
            }

            if (plan.trueBatteryAppToInsert.isNotEmpty()) {
                trueBatteryDao.upsertHourlyApps(plan.trueBatteryAppToInsert.map { it.copy(id = 0L) })
            }
            if (plan.trueBatteryDeviceToInsert.isNotEmpty()) {
                trueBatteryDao.upsertHourlyDevices(plan.trueBatteryDeviceToInsert)
            }
            if (plan.trueBatteryCheckpointsToInsert.isNotEmpty()) {
                trueBatteryDao.upsertCheckpoints(plan.trueBatteryCheckpointsToInsert)
            }

            for (ms in plan.monitoringSessionsToInsert) {
                netDao.upsertSession(ms)
            }
            if (plan.monitoringSamplesToInsert.isNotEmpty()) {
                netDao.insertSamples(plan.monitoringSamplesToInsert.map { it.copy(id = 0L) })
            }
            if (plan.monitoringSessionAppUsageToInsert.isNotEmpty()) {
                netDao.upsertSessionAppUsage(plan.monitoringSessionAppUsageToInsert)
            }
            if (plan.monitoringIntervalAppUsageToInsert.isNotEmpty()) {
                netDao.upsertIntervalAppUsage(plan.monitoringIntervalAppUsageToInsert.map { it.copy(id = 0L) })
            }

            val recDao = db.recoveredScreenDao()
            if (plan.measuredCoverageToUpsert.isNotEmpty()) {
                recDao.upsertCoverageHours(plan.measuredCoverageToUpsert)
            }
            if (plan.recoveredCoverageToUpsert.isNotEmpty()) {
                recDao.upsertRecoveredCoverageHours(plan.recoveredCoverageToUpsert)
            }
            if (plan.recoveredAppCoverageToUpsert.isNotEmpty()) {
                recDao.upsertRecoveredAppCoverage(plan.recoveredAppCoverageToUpsert)
            }
            if (plan.recoveredHourlyAppToInsert.isNotEmpty()) {
                recDao.upsertRecoveredHourlyApps(plan.recoveredHourlyAppToInsert.map { it.copy(id = 0L) })
            }
            if (plan.recoveredHourlyDeviceToInsert.isNotEmpty()) {
                recDao.upsertRecoveredHourlyDevices(plan.recoveredHourlyDeviceToInsert)
            }
            if (plan.recoveredDailyToInsert.isNotEmpty()) {
                recDao.upsertRecoveredDailyList(plan.recoveredDailyToInsert)
            }
            val estDao = db.estimationDao()
            if (plan.estimatedHourlyAppToUpsert.isNotEmpty()) {
                estDao.upsertEstimatedHourlyApps(plan.estimatedHourlyAppToUpsert)
            }
            if (plan.estimatedHourlyDeviceToUpsert.isNotEmpty()) {
                estDao.upsertEstimatedHourlyDevices(plan.estimatedHourlyDeviceToUpsert)
            }
            if (plan.estimatedDailyToUpsert.isNotEmpty()) {
                estDao.upsertEstimatedDailyList(plan.estimatedDailyToUpsert)
            }
            if (plan.estimatedTrueBatteryAppToUpsert.isNotEmpty()) {
                estDao.upsertEstimatedTrueBatteryApps(plan.estimatedTrueBatteryAppToUpsert)
            }
            if (plan.estimatedTrueBatteryDeviceToUpsert.isNotEmpty()) {
                estDao.upsertEstimatedTrueBatteryDevices(plan.estimatedTrueBatteryDeviceToUpsert)
            }
        }

        val p = plan.preview
        return RestoreMergeReport(
            successfullyImported = p.newRecordsToImport,
            splitSlicesImported = p.splitIntervalsToImport,
            preservedExisting = p.existingRecordsToPreserve,
            skippedDuplicates = p.duplicateRecordsToSkip,
            unresolvedConflicts = p.conflictingRecordsDetected,
            failedRecords = 0,
            invalidOrUnsupported = p.invalidOrUnsupportedRecords,
            categories = p.categories,
            datesWithNewHourlyData = plan.datesWithNewHourlyData,
            datesWithNewBatteryOrUsb = plan.datesWithNewBatteryOrUsb,
            hasUnaggregatedRaw = plan.hasUnaggregatedRaw,
            summaryMessage = buildString {
                append("Merged backup: ${p.newRecordsToImport} imported")
                if (p.splitIntervalsToImport > 0) append(" (${p.splitIntervalsToImport} split)")
                append(", ${p.existingRecordsToPreserve} existing preserved")
                if (p.duplicateRecordsToSkip > 0) append(", ${p.duplicateRecordsToSkip} duplicates skipped")
                if (p.conflictingRecordsDetected > 0) append(", ${p.conflictingRecordsDetected} conflicts kept existing")
                if (p.finalizedOpenSessions > 0) append(", ${p.finalizedOpenSessions} open session(s) safely closed")
                append(".")
            },
            finalizedOpenSessions = p.finalizedOpenSessions
        )
    }

    private fun ensureSessionDerivedFields(
        session: BatterySessionEntity,
        samples: List<RawBatterySampleEntity>
    ): BatterySessionEntity {
        if (samples.size < 2) return session
        val needsBreakdown = session.avgPowerW == null || session.compressedProfileJson.isBlank()
        if (!needsBreakdown) return session
        val isCharging = session.sessionType == SessionTypes.CHARGING
        val breakdown = BatteryMathEngine.computeSessionPowerBreakdown(samples, isCharging)
        val compressed = session.compressedProfileJson.ifBlank {
            BatteryMathEngine.compressSessionProfile(samples)
        }
        return session.copy(
            avgPowerW = session.avgPowerW ?: breakdown.overallAvgW,
            minPowerW = session.minPowerW ?: breakdown.overallMinW,
            maxPowerW = session.maxPowerW ?: breakdown.overallMaxW,
            avgCurrentMa = session.avgCurrentMa ?: breakdown.activeCurrentMa,
            screenOnMinPowerW = session.screenOnMinPowerW ?: breakdown.screenOnMinW,
            screenOnAvgPowerW = session.screenOnAvgPowerW ?: breakdown.screenOnAvgW,
            screenOnMaxPowerW = session.screenOnMaxPowerW ?: breakdown.screenOnMaxW,
            screenOffMinPowerW = session.screenOffMinPowerW ?: breakdown.screenOffMinW,
            screenOffAvgPowerW = session.screenOffAvgPowerW ?: breakdown.screenOffAvgW,
            screenOffMaxPowerW = session.screenOffMaxPowerW ?: breakdown.screenOffMaxW,
            plateauExcludedMs = maxOf(session.plateauExcludedMs, breakdown.plateauExcludedMs),
            totalEnergyJ = session.totalEnergyJ ?: breakdown.activeEnergyJ,
            avgTempC = session.avgTempC ?: breakdown.avgTempC,
            compressedProfileJson = compressed
        )
    }

    private fun buildSplitSessionFromRawSamples(
        parent: BatterySessionEntity,
        subStart: Long,
        subEnd: Long,
        samples: List<RawBatterySampleEntity>,
        isCharging: Boolean
    ): BatterySessionEntity {
        val sorted = samples.sortedBy { it.timestamp }
        var activeMs = 0L
        var screenOnMs = 0L
        var screenOffMs = 0L
        var gapCount = 0
        var totalGapMs = 0L

        for (i in 1 until sorted.size) {
            val dt = (sorted[i].timestamp - sorted[i - 1].timestamp).coerceAtLeast(0L)
            if (dt > BatteryMathEngine.MAX_VALID_INTEGRATION_GAP_MS) {
                gapCount++
                totalGapMs += dt
            } else {
                activeMs += dt
                if (sorted[i].isScreenOn) screenOnMs += dt else screenOffMs += dt
            }
        }
        val wallDur = (subEnd - subStart).coerceAtLeast(sorted.last().timestamp - sorted.first().timestamp)
        if (activeMs == 0L && wallDur > totalGapMs) {
            activeMs = wallDur - totalGapMs
        }

        val initialPct = sorted.first().levelPct
        val finalPct = sorted.last().levelPct
        val initMah = sorted.first().chargeCounterUah?.takeIf { it > 0L }?.div(1000.0)
        val finMah = sorted.last().chargeCounterUah?.takeIf { it > 0L }?.div(1000.0)
        val deltaMah = if (initMah != null && finMah != null) abs(finMah - initMah) else null

        val breakdown = BatteryMathEngine.computeSessionPowerBreakdown(sorted, isCharging)
        val capEval = BatteryMathEngine.evaluateSessionCapacity(isCharging, initialPct, finalPct, initMah, finMah)
        val compressed = BatteryMathEngine.compressSessionProfile(sorted)

        return parent.copy(
            id = 0L,
            startTime = subStart,
            endTime = subEnd,
            localDate = TimeAndFormatUtils.formatLocalDate(subStart),
            initialPct = initialPct,
            finalPct = finalPct,
            initialChargeMah = initMah,
            finalChargeMah = finMah,
            deltaMah = deltaMah,
            durationMs = wallDur,
            activeDurationMs = activeMs,
            screenOnMs = screenOnMs,
            screenOffMs = screenOffMs,
            screenOnMah = null,
            screenOffMah = null,
            screenOnEnergyJ = breakdown.screenOnAvgW?.let { it * (screenOnMs / 1000.0) },
            screenOffEnergyJ = breakdown.screenOffAvgW?.let { it * (screenOffMs / 1000.0) },
            avgCurrentMa = breakdown.activeCurrentMa,
            avgPowerW = breakdown.overallAvgW,
            minPowerW = breakdown.overallMinW,
            maxPowerW = breakdown.overallMaxW,
            screenOnMinPowerW = breakdown.screenOnMinW,
            screenOnAvgPowerW = breakdown.screenOnAvgW,
            screenOnMaxPowerW = breakdown.screenOnMaxW,
            screenOffMinPowerW = breakdown.screenOffMinW,
            screenOffAvgPowerW = breakdown.screenOffAvgW,
            screenOffMaxPowerW = breakdown.screenOffMaxW,
            plateauExcludedMs = breakdown.plateauExcludedMs,
            plateauUncertain = breakdown.plateauUncertain,
            totalEnergyJ = breakdown.activeEnergyJ,
            avgTempC = breakdown.avgTempC,
            sampleCount = sorted.size,
            gapCount = gapCount,
            totalGapMs = totalGapMs,
            capacityEligible = capEval.eligible,
            estimatedCapacityMah = capEval.estimatedCapacityMah,
            eligibilityReason = capEval.reason,
            compressedProfileJson = compressed,
            isFinalized = true
        )
    }

    private fun buildSplitSessionFromCompressedPoints(
        parent: BatterySessionEntity,
        subStart: Long,
        subEnd: Long,
        pts: List<CompressedSamplePoint>,
        isCharging: Boolean
    ): BatterySessionEntity {
        val sortedPts = pts.sortedBy { it.relSec }
        val syntheticSamples = sortedPts.map { pt ->
            val absTs = (parent.startTime + pt.relSec * 1000L).coerceIn(subStart, subEnd)
            RawBatterySampleEntity(
                id = 0L,
                sessionId = 0L,
                timestamp = absTs,
                levelPct = pt.pct,
                chargeCounterUah = null,
                currentMicroAmps = (pt.currentMa * 1000.0).toLong(),
                voltageMv = (pt.voltageV * 1000.0).toInt(),
                powerWatts = pt.powerW,
                tempTenthsC = (pt.tempC * 10.0).toInt(),
                isCharging = isCharging,
                powerSource = parent.powerSource,
                isScreenOn = pt.screenOn,
                foregroundPackage = null
            )
        }
        return buildSplitSessionFromRawSamples(parent, subStart, subEnd, syntheticSamples, isCharging).copy(
            // Compressed profiles only record up to 120 downsampled points; preserve honest quality
            initialChargeMah = null,
            finalChargeMah = null,
            deltaMah = null,
            capacityEligible = false,
            estimatedCapacityMah = null,
            eligibilityReason = "Split from compressed historical session profile"
        )
    }

    private fun rebuildHourlyAppFromCombinedRaw(
        hourStart: Long,
        rawFgExisting: List<RawForegroundSessionEntity>,
        rawFgIncoming: List<RawForegroundSessionEntity>,
        existingHourRows: List<HourlyAppAggregateEntity>,
        incomingHourRows: List<HourlyAppAggregateEntity>
    ): List<HourlyAppAggregateEntity> {
        val hourEnd = hourStart + AggregationAndCleanupEngine.ONE_HOUR_MS
        val overlappingRaw = (rawFgExisting + rawFgIncoming).filter {
            it.endTime > hourStart && it.startTime < hourEnd
        }
        val cleanFg = AggregationAndCleanupEngine.deduplicateForegroundSessions(overlappingRaw)

        val exByPkg = existingHourRows.associateBy { it.packageName }
        val incByPkg = incomingHourRows.associateBy { it.packageName }

        val templateRow = existingHourRows.firstOrNull() ?: incomingHourRows.first()
        val rebuiltByPkg = linkedMapOf<String, HourlyAppAggregateEntity>()
        var hourTotalFgMs = 0L

        for (session in cleanFg) {
            val totalDur = (session.endTime - session.startTime).coerceAtLeast(1L)
            val safeMah = AggregationAndCleanupEngine.sanitizeMahAgainstEnergy(
                session.attributedMah,
                session.attributedEnergyJ
            )
            val slices = TimeAndFormatUtils.splitAcrossLocalHours(session.startTime, session.endTime)
            for ((sliceIndex, slice) in slices.withIndex()) {
                if (slice.hourStartEpoch != hourStart) continue
                val remaining = (AggregationAndCleanupEngine.ONE_HOUR_MS - hourTotalFgMs).coerceAtLeast(0L)
                if (remaining <= 0L) continue
                val effectiveMs = slice.durationMs.coerceAtMost(remaining)
                val fraction = effectiveMs.toDouble() / totalDur.toDouble()
                val onBatSlice = kotlin.math.round(session.onBatteryDurationMs * fraction).toLong()
                    .coerceIn(0L, effectiveMs)
                val chgSlice = kotlin.math.round(session.chargingDurationMs * fraction).toLong()
                    .coerceIn(0L, effectiveMs - onBatSlice)
                val mahSlice = safeMah?.times(fraction)
                val energySlice = session.attributedEnergyJ?.times(fraction)
                val addCount = if (sliceIndex == 0) 1 else 0

                val exNet = exByPkg[session.packageName]
                val incNet = incByPkg[session.packageName]
                val prev = rebuiltByPkg[session.packageName]
                rebuiltByPkg[session.packageName] = if (prev == null) {
                    HourlyAppAggregateEntity(
                        packageName = session.packageName,
                        hourStartEpoch = slice.hourStartEpoch,
                        localDate = slice.localDate,
                        year = slice.year,
                        month = slice.month,
                        dayOfMonth = slice.dayOfMonth,
                        hourOfDay = slice.hourOfDay,
                        totalForegroundMs = effectiveMs,
                        onBatteryForegroundMs = onBatSlice,
                        chargingForegroundMs = chgSlice,
                        sessionCount = addCount,
                        launchCount = addCount,
                        attributedMah = mahSlice,
                        attributedEnergyJ = energySlice,
                        wifiRxBytes = maxOfNullableLong(exNet?.wifiRxBytes, incNet?.wifiRxBytes),
                        wifiTxBytes = maxOfNullableLong(exNet?.wifiTxBytes, incNet?.wifiTxBytes),
                        mobileRxBytes = maxOfNullableLong(exNet?.mobileRxBytes, incNet?.mobileRxBytes),
                        mobileTxBytes = maxOfNullableLong(exNet?.mobileTxBytes, incNet?.mobileTxBytes),
                        measurementQuality = session.measurementQuality
                    )
                } else {
                    val newTotal = (prev.totalForegroundMs + effectiveMs)
                        .coerceAtMost(AggregationAndCleanupEngine.ONE_HOUR_MS)
                    val newOnBat = (prev.onBatteryForegroundMs + onBatSlice).coerceAtMost(newTotal)
                    val newChg = (prev.chargingForegroundMs + chgSlice).coerceAtMost(newTotal - newOnBat)
                    prev.copy(
                        totalForegroundMs = newTotal,
                        onBatteryForegroundMs = newOnBat,
                        chargingForegroundMs = newChg,
                        sessionCount = prev.sessionCount + addCount,
                        launchCount = prev.launchCount + addCount,
                        attributedMah = addNullableDouble(prev.attributedMah, mahSlice),
                        attributedEnergyJ = addNullableDouble(prev.attributedEnergyJ, energySlice)
                    )
                }
                hourTotalFgMs = (hourTotalFgMs + effectiveMs)
                    .coerceAtMost(AggregationAndCleanupEngine.ONE_HOUR_MS)
            }
        }

        // Preserve pure network-only rows (0ms foreground) present in existing or incoming
        val allPkgs = (exByPkg.keys + incByPkg.keys).distinct()
        for (pkg in allPkgs) {
            if (pkg in rebuiltByPkg) continue
            val exRow = exByPkg[pkg]
            val incRow = incByPkg[pkg]
            val hasNet = (exRow?.wifiRxBytes ?: 0L) > 0L || (exRow?.wifiTxBytes ?: 0L) > 0L ||
                (exRow?.mobileRxBytes ?: 0L) > 0L || (exRow?.mobileTxBytes ?: 0L) > 0L ||
                (incRow?.wifiRxBytes ?: 0L) > 0L || (incRow?.wifiTxBytes ?: 0L) > 0L ||
                (incRow?.mobileRxBytes ?: 0L) > 0L || (incRow?.mobileTxBytes ?: 0L) > 0L
            if (hasNet && (exRow?.totalForegroundMs == 0L || incRow?.totalForegroundMs == 0L)) {
                val base = exRow ?: incRow!!
                rebuiltByPkg[pkg] = base.copy(
                    id = 0L,
                    localDate = templateRow.localDate,
                    year = templateRow.year,
                    month = templateRow.month,
                    dayOfMonth = templateRow.dayOfMonth,
                    hourOfDay = templateRow.hourOfDay,
                    totalForegroundMs = 0L,
                    onBatteryForegroundMs = 0L,
                    chargingForegroundMs = 0L,
                    sessionCount = 0,
                    launchCount = 0,
                    wifiRxBytes = maxOfNullableLong(exRow?.wifiRxBytes, incRow?.wifiRxBytes),
                    wifiTxBytes = maxOfNullableLong(exRow?.wifiTxBytes, incRow?.wifiTxBytes),
                    mobileRxBytes = maxOfNullableLong(exRow?.mobileRxBytes, incRow?.mobileRxBytes),
                    mobileTxBytes = maxOfNullableLong(exRow?.mobileTxBytes, incRow?.mobileTxBytes)
                )
            }
        }
        return rebuiltByPkg.values.toList()
    }

    private fun fillNullsHourlyApp(
        ex: HourlyAppAggregateEntity,
        inc: HourlyAppAggregateEntity
    ): HourlyAppAggregateEntity = ex.copy(
        attributedMah = ex.attributedMah ?: inc.attributedMah,
        attributedEnergyJ = ex.attributedEnergyJ ?: inc.attributedEnergyJ,
        wifiRxBytes = ex.wifiRxBytes ?: inc.wifiRxBytes,
        wifiTxBytes = ex.wifiTxBytes ?: inc.wifiTxBytes,
        mobileRxBytes = ex.mobileRxBytes ?: inc.mobileRxBytes,
        mobileTxBytes = ex.mobileTxBytes ?: inc.mobileTxBytes
    )

    private fun mergeHourlyAppUnion(
        ex: HourlyAppAggregateEntity,
        inc: HourlyAppAggregateEntity
    ): HourlyAppAggregateEntity {
        val hourCapMs = ScreenTimeReconciler.hourLengthMs(ex.hourStartEpoch)
        val mergedTotal = maxOf(ex.totalForegroundMs, inc.totalForegroundMs).coerceAtMost(hourCapMs)
        val mergedOnBat = maxOf(ex.onBatteryForegroundMs, inc.onBatteryForegroundMs).coerceIn(0L, mergedTotal)
        val mergedChg = maxOf(ex.chargingForegroundMs, inc.chargingForegroundMs)
            .coerceIn(0L, (mergedTotal - mergedOnBat).coerceAtLeast(0L))
        val primary = if (inc.totalForegroundMs > ex.totalForegroundMs) inc else ex
        val secondary = if (primary === inc) ex else inc
        return ex.copy(
            totalForegroundMs = mergedTotal,
            onBatteryForegroundMs = mergedOnBat,
            chargingForegroundMs = mergedChg,
            sessionCount = maxOf(ex.sessionCount, inc.sessionCount),
            launchCount = maxOf(ex.launchCount, inc.launchCount),
            attributedMah = primary.attributedMah ?: secondary.attributedMah,
            attributedEnergyJ = primary.attributedEnergyJ ?: secondary.attributedEnergyJ,
            wifiRxBytes = ex.wifiRxBytes ?: inc.wifiRxBytes,
            wifiTxBytes = ex.wifiTxBytes ?: inc.wifiTxBytes,
            mobileRxBytes = ex.mobileRxBytes ?: inc.mobileRxBytes,
            mobileTxBytes = ex.mobileTxBytes ?: inc.mobileTxBytes,
            measurementQuality = AggregationAndCleanupEngine.preferQuality(
                ex.measurementQuality,
                inc.measurementQuality
            )
        )
    }

    private fun fillNullsHourlyDevice(
        ex: HourlyDeviceAggregateEntity,
        inc: HourlyDeviceAggregateEntity
    ): HourlyDeviceAggregateEntity = ex.copy(
        wholeDeviceDischargeMah = ex.wholeDeviceDischargeMah ?: inc.wholeDeviceDischargeMah,
        screenOnDischargeMah = ex.screenOnDischargeMah ?: inc.screenOnDischargeMah,
        screenOffDischargeMah = ex.screenOffDischargeMah ?: inc.screenOffDischargeMah,
        appAttributedMah = ex.appAttributedMah ?: inc.appAttributedMah,
        unallocatedMah = ex.unallocatedMah ?: inc.unallocatedMah,
        reconciliationAdjustmentMah = ex.reconciliationAdjustmentMah ?: inc.reconciliationAdjustmentMah,
        totalEnergyJ = ex.totalEnergyJ ?: inc.totalEnergyJ,
        screenOffEnergyJ = ex.screenOffEnergyJ ?: inc.screenOffEnergyJ,
        wifiRxBytes = ex.wifiRxBytes ?: inc.wifiRxBytes,
        wifiTxBytes = ex.wifiTxBytes ?: inc.wifiTxBytes,
        mobileRxBytes = ex.mobileRxBytes ?: inc.mobileRxBytes,
        mobileTxBytes = ex.mobileTxBytes ?: inc.mobileTxBytes
    )

    private fun mergeHourlyDeviceUnion(
        ex: HourlyDeviceAggregateEntity,
        hd: HourlyDeviceAggregateEntity
    ): HourlyDeviceAggregateEntity {
        val hourCapMs = ScreenTimeReconciler.hourLengthMs(ex.hourStartEpoch)
        val mergedOn = maxOf(ex.screenOnMs, hd.screenOnMs).coerceAtMost(hourCapMs)
        val mergedOff = maxOf(ex.screenOffMs, hd.screenOffMs)
            .coerceAtMost((hourCapMs - mergedOn).coerceAtLeast(0L))
        val incomingPrimary = hd.screenOnMs > ex.screenOnMs ||
            (hd.screenOnMs == ex.screenOnMs && (hd.screenOnMs + hd.screenOffMs) > (ex.screenOnMs + ex.screenOffMs))
        val primary = if (incomingPrimary) hd else ex
        val secondary = if (incomingPrimary) ex else hd
        return ex.copy(
            screenOnMs = mergedOn,
            screenOffMs = mergedOff,
            wholeDeviceDischargeMah = primary.wholeDeviceDischargeMah ?: secondary.wholeDeviceDischargeMah,
            screenOnDischargeMah = primary.screenOnDischargeMah ?: secondary.screenOnDischargeMah,
            screenOffDischargeMah = primary.screenOffDischargeMah ?: secondary.screenOffDischargeMah,
            appAttributedMah = primary.appAttributedMah ?: secondary.appAttributedMah,
            unallocatedMah = primary.unallocatedMah ?: secondary.unallocatedMah,
            reconciliationAdjustmentMah = primary.reconciliationAdjustmentMah ?: secondary.reconciliationAdjustmentMah,
            totalEnergyJ = primary.totalEnergyJ ?: secondary.totalEnergyJ,
            screenOffEnergyJ = primary.screenOffEnergyJ ?: secondary.screenOffEnergyJ,
            wifiRxBytes = ex.wifiRxBytes ?: hd.wifiRxBytes,
            wifiTxBytes = ex.wifiTxBytes ?: hd.wifiTxBytes,
            mobileRxBytes = ex.mobileRxBytes ?: hd.mobileRxBytes,
            mobileTxBytes = ex.mobileTxBytes ?: hd.mobileTxBytes,
            quality = AggregationAndCleanupEngine.preferQuality(ex.quality, hd.quality)
        )
    }

    private fun fillNullsDaily(
        ex: DailyAggregateEntity,
        inc: DailyAggregateEntity
    ): DailyAggregateEntity = ex.copy(
        wholeDeviceDischargeMah = ex.wholeDeviceDischargeMah ?: inc.wholeDeviceDischargeMah,
        appAttributedMah = ex.appAttributedMah ?: inc.appAttributedMah,
        screenOffDischargeMah = ex.screenOffDischargeMah ?: inc.screenOffDischargeMah,
        unallocatedMah = ex.unallocatedMah ?: inc.unallocatedMah,
        totalEnergyJ = ex.totalEnergyJ ?: inc.totalEnergyJ,
        wifiRxBytes = ex.wifiRxBytes ?: inc.wifiRxBytes,
        wifiTxBytes = ex.wifiTxBytes ?: inc.wifiTxBytes,
        mobileRxBytes = ex.mobileRxBytes ?: inc.mobileRxBytes,
        mobileTxBytes = ex.mobileTxBytes ?: inc.mobileTxBytes
    )

    private fun rebuildHourlyDeviceFromCombinedRaw(
        hourStart: Long,
        rawScreenExisting: List<RawScreenSessionEntity>,
        rawScreenIncoming: List<RawScreenSessionEntity>,
        existingDev: HourlyDeviceAggregateEntity,
        incomingDev: HourlyDeviceAggregateEntity,
        mergedAppTotalFgMs: Long?,
        mergedAppMah: Double?,
        hasRebuiltAppMetrics: Boolean,
        mergedAppEnergyJ: Double?
    ): HourlyDeviceAggregateEntity {
        val hourEnd = hourStart + AggregationAndCleanupEngine.ONE_HOUR_MS
        val overlappingScr = (rawScreenExisting + rawScreenIncoming).filter {
            it.endTime > hourStart && it.startTime < hourEnd
        }
        val cleanScr = AggregationAndCleanupEngine.deduplicateScreenSessions(overlappingScr)
        var screenOnMs = 0L
        var rawScreenOffMs = 0L
        var offMah: Double? = null
        var offEnergyJ: Double? = null

        for (scr in cleanScr) {
            val totalDur = (scr.endTime - scr.startTime).coerceAtLeast(1L)
            val slices = TimeAndFormatUtils.splitAcrossLocalHours(scr.startTime, scr.endTime)
            for (slice in slices) {
                if (slice.hourStartEpoch != hourStart) continue
                val fraction = slice.durationMs.toDouble() / totalDur.toDouble()
                if (scr.type == SessionTypes.SCREEN_ON) {
                    screenOnMs += slice.durationMs
                } else {
                    rawScreenOffMs += slice.durationMs
                    offMah = addNullableDouble(offMah, scr.deviceDischargeMah?.times(fraction))
                    offEnergyJ = addNullableDouble(offEnergyJ, scr.deviceEnergyJ?.times(fraction))
                }
            }
        }

        val finalScreenOn = maxOf(screenOnMs, mergedAppTotalFgMs ?: 0L)
            .coerceAtMost(AggregationAndCleanupEngine.ONE_HOUR_MS)
        val finalScreenOff = rawScreenOffMs
            .coerceAtMost((AggregationAndCleanupEngine.ONE_HOUR_MS - finalScreenOn).coerceAtLeast(0L))

        val finalAppMah = if (hasRebuiltAppMetrics) {
            mergedAppMah
        } else {
            maxOfNullableDouble(existingDev.appAttributedMah, incomingDev.appAttributedMah)
        }
        val finalScreenOnMah = if (hasRebuiltAppMetrics) {
            mergedAppMah
        } else {
            maxOfNullableDouble(existingDev.screenOnDischargeMah, incomingDev.screenOnDischargeMah)
        }
        val finalOffMah = offMah ?: maxOfNullableDouble(existingDev.screenOffDischargeMah, incomingDev.screenOffDischargeMah)
        val activeSumMah = addNullableDouble(finalScreenOnMah, finalOffMah)
        val existingMaxWhole = maxOfNullableDouble(existingDev.wholeDeviceDischargeMah, incomingDev.wholeDeviceDischargeMah)
        val finalWholeMah = maxOfNullableDouble(activeSumMah, existingMaxWhole)
        val finalUnallocated = if (finalWholeMah != null && finalAppMah != null) {
            (finalWholeMah - finalAppMah - (finalOffMah ?: 0.0)).coerceAtLeast(0.0)
        } else null
        val finalOffEnergy = offEnergyJ ?: maxOfNullableDouble(existingDev.screenOffEnergyJ, incomingDev.screenOffEnergyJ)
        val finalTotalEnergy = if (hasRebuiltAppMetrics) {
            addNullableDouble(mergedAppEnergyJ, finalOffEnergy)
                ?: maxOfNullableDouble(existingDev.totalEnergyJ, incomingDev.totalEnergyJ)
        } else {
            maxOfNullableDouble(existingDev.totalEnergyJ, incomingDev.totalEnergyJ)
        }

        return existingDev.copy(
            screenOnMs = finalScreenOn,
            screenOffMs = finalScreenOff,
            wholeDeviceDischargeMah = finalWholeMah,
            screenOnDischargeMah = finalScreenOnMah,
            screenOffDischargeMah = finalOffMah,
            appAttributedMah = finalAppMah,
            unallocatedMah = finalUnallocated,
            totalEnergyJ = finalTotalEnergy,
            screenOffEnergyJ = finalOffEnergy,
            wifiRxBytes = maxOfNullableLong(existingDev.wifiRxBytes, incomingDev.wifiRxBytes),
            wifiTxBytes = maxOfNullableLong(existingDev.wifiTxBytes, incomingDev.wifiTxBytes),
            mobileRxBytes = maxOfNullableLong(existingDev.mobileRxBytes, incomingDev.mobileRxBytes),
            mobileTxBytes = maxOfNullableLong(existingDev.mobileTxBytes, incomingDev.mobileTxBytes)
        )
    }

    private fun hourlyAppRowsMatch(
        rowA: HourlyAppAggregateEntity,
        rowB: HourlyAppAggregateEntity
    ): Boolean =
        rowA.totalForegroundMs == rowB.totalForegroundMs &&
            rowA.onBatteryForegroundMs == rowB.onBatteryForegroundMs &&
            rowA.chargingForegroundMs == rowB.chargingForegroundMs &&
            rowA.sessionCount == rowB.sessionCount &&
            rowA.launchCount == rowB.launchCount &&
            rowA.measurementQuality == rowB.measurementQuality &&
            nullableDoublesClose(rowA.attributedMah, rowB.attributedMah) &&
            nullableDoublesClose(rowA.attributedEnergyJ, rowB.attributedEnergyJ) &&
            rowA.wifiRxBytes == rowB.wifiRxBytes &&
            rowA.wifiTxBytes == rowB.wifiTxBytes &&
            rowA.mobileRxBytes == rowB.mobileRxBytes &&
            rowA.mobileTxBytes == rowB.mobileTxBytes

    private fun hourlyDevicesMatch(
        a: HourlyDeviceAggregateEntity,
        b: HourlyDeviceAggregateEntity
    ): Boolean =
        a.screenOnMs == b.screenOnMs &&
            a.screenOffMs == b.screenOffMs &&
            a.quality == b.quality &&
            nullableDoublesClose(a.wholeDeviceDischargeMah, b.wholeDeviceDischargeMah) &&
            nullableDoublesClose(a.screenOnDischargeMah, b.screenOnDischargeMah) &&
            nullableDoublesClose(a.screenOffDischargeMah, b.screenOffDischargeMah) &&
            nullableDoublesClose(a.appAttributedMah, b.appAttributedMah) &&
            nullableDoublesClose(a.unallocatedMah, b.unallocatedMah) &&
            nullableDoublesClose(a.reconciliationAdjustmentMah, b.reconciliationAdjustmentMah) &&
            nullableDoublesClose(a.totalEnergyJ, b.totalEnergyJ) &&
            nullableDoublesClose(a.screenOffEnergyJ, b.screenOffEnergyJ) &&
            a.wifiRxBytes == b.wifiRxBytes &&
            a.wifiTxBytes == b.wifiTxBytes &&
            a.mobileRxBytes == b.mobileRxBytes &&
            a.mobileTxBytes == b.mobileTxBytes

    private fun addNullableDouble(a: Double?, b: Double?): Double? = when {
        a == null && b == null -> null
        else -> (a ?: 0.0) + (b ?: 0.0)
    }

    private fun addNullableLong(a: Long?, b: Long?): Long? = when {
        a == null && b == null -> null
        else -> (a ?: 0L) + (b ?: 0L)
    }

    private fun maxOfNullableLong(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }

    private fun maxOfNullableDouble(a: Double?, b: Double?): Double? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }

    private fun nullableDoublesClose(a: Double?, b: Double?): Boolean = when {
        a == null && b == null -> true
        a == null || b == null -> false
        else -> abs(a - b) <= 0.05
    }

    private data class MonitoringEventKey(
        val timestamp: Long,
        val category: String,
        val status: String,
        val message: String
    )

    private data class MonitoringSampleKey(
        val sessionId: String,
        val intervalStartMs: Long,
        val intervalEndMs: Long,
        val transportType: String
    )

    private data class MonitoringIntervalAppKey(
        val sessionId: String,
        val intervalStartMs: Long,
        val intervalEndMs: Long,
        val uid: Int
    )
}
