package com.example.domain

import android.os.Build
import androidx.room.withTransaction
import com.example.data.db.MeasurementQuality
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.MonitoringEventEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import com.example.monitoring.NetworkAndUsageStatsReader
import com.example.monitoring.ParsedUsageTimeline
import com.example.monitoring.PermissionChecker
import com.example.monitoring.ReconciledForegroundInterval
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.min

data class RecoveryRunState(
    val isRunning: Boolean = false,
    val progressLabel: String = "",
    val lastRunEpochMs: Long = 0L,
    val lastSummary: String = "",
    val earliestAvailableEventMs: Long = 0L,
    val deviceScreenEventsSupported: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P,
    val lastRecoveredHoursCount: Int = 0,
    val lastRecoveredAppMs: Long = 0L,
    val lastRecoveredDeviceScreenOnMs: Long = 0L,
    val lastError: String? = null
)

data class RecoveryComputationInput(
    val timeline: ParsedUsageTimeline,
    val measuredAppHours: Map<Long, Long>,
    val measuredDeviceScreenOnHours: Map<Long, Long>,
    val measuredDeviceScreenOffHours: Map<Long, Long>,
    val coverageLedger: Map<Long, MeasuredCoverageHourEntity>,
    val retainedRawAppSpansByHour: Map<Long, List<TimeSpan>>,
    val retainedRawScreenOnSpansByHour: Map<Long, List<TimeSpan>>,
    val windowStartMs: Long,
    val windowEndMs: Long,
    val nowMs: Long,
    val existingRecoveredAppSpansByKey: Map<Pair<String, Long>, List<TimeSpan>> = emptyMap(),
    val existingRecoveredScreenOnSpansByHour: Map<Long, List<TimeSpan>> = emptyMap(),
    val existingRecoveredScreenOffSpansByHour: Map<Long, List<TimeSpan>> = emptyMap(),
    val existingRecoveredAppMsByHour: Map<Long, Long> = emptyMap(),
    val existingRecoveredScreenOnMsByHour: Map<Long, Long> = emptyMap(),
    val existingRecoveredScreenOffMsByHour: Map<Long, Long> = emptyMap()
)

data class RecoveryComputationOutput(
    val hourlyAppRows: List<RecoveredHourlyAppScreenEntity>,
    val hourlyDeviceRows: List<RecoveredHourlyDeviceScreenEntity>,
    val touchedHourStarts: Set<Long>,
    val touchedDates: Set<String>,
    val totalRecoveredAppMs: Long,
    val totalRecoveredDeviceScreenOnMs: Long,
    val recoveredAppIntervalsByKey: Map<Pair<String, Long>, List<TimeSpan>> = emptyMap(),
    val recoveredScreenOnIntervalsByHour: Map<Long, List<TimeSpan>> = emptyMap(),
    val recoveredScreenOffIntervalsByHour: Map<Long, List<TimeSpan>> = emptyMap()
)

data class MergedRecoveryResult(
    val appRowsToUpsert: List<RecoveredHourlyAppScreenEntity>,
    val appIdsToDelete: List<Long>,
    val deviceRowsToUpsert: List<RecoveredHourlyDeviceScreenEntity>,
    val deviceHoursToDelete: List<Long>,
    val touchedDates: Set<String>,
    val newlyAddedDeviceScreenOnMs: Long,
    val newlyAddedAppMs: Long,
    val totalStoredDeviceScreenOnMs: Long,
    val totalStoredAppMs: Long,
    val hoursUpdatedCount: Int
)

/**
 * Pure Kotlin computation engine for gap-only screen-time recovery.
 * 100% unit-testable on the JVM without Android mocks or databases.
 *
 * Guarantees:
 * - Strictly gap-only against persistent measured coverage ledger + retained raw sessions.
 * - Never turns measured launcher/ignored-app time into recovered app time.
 * - Ties per-app missing windows to missing device screen-on windows when device screen events exist.
 * - Splits cleanly across hour, midnight, and DST boundaries.
 * - Enforces <= 60 min/hour combined (measured + recovered) caps for both device and app totals.
 * - Never invents battery mAh, energy, or charging/on-battery splits.
 */
object ScreenTimeRecoveryCalculator {
    const val ONE_HOUR_MS = 3_600_000L
    const val MIN_RECOVERED_GAP_MS = 100L

    fun compute(input: RecoveryComputationInput): RecoveryComputationOutput {
        val timeline = input.timeline
        val nowMs = input.nowMs
        // If Android still exposes history from before this hour, a fresh scan is authoritative.
        // Otherwise this is an incremental/partial scan and must subtract previously recovered H intervals.
        fun isAuthoritativeHour(hourStart: Long): Boolean =
            timeline.earliestEventMs?.let { it <= hourStart } == true

        fun takeDurationFromSpans(spans: List<TimeSpan>, durationMs: Long): List<TimeSpan> {
            var remaining = durationMs.coerceAtLeast(0L)
            val out = mutableListOf<TimeSpan>()
            for (span in TimeIntervalUtils.mergeSpans(spans)) {
                if (remaining <= 0L) break
                val take = minOf(span.durationMs, remaining)
                if (take > 0L) out.add(TimeSpan(span.startMs, span.startMs + take))
                remaining -= take
            }
            return out
        }

        // Build per-hour covered device screen-on & app spans (ledger union retained raw)
        fun coveredScreenSpansForHour(hourStart: Long): List<TimeSpan> {
            val fromLedger = input.coverageLedger[hourStart]?.let {
                TimeIntervalUtils.decodeRelativeOffsets(hourStart, it.measuredScreenIntervalsCompact)
            }.orEmpty()
            val fromRaw = input.retainedRawScreenOnSpansByHour[hourStart].orEmpty()
            return TimeIntervalUtils.mergeSpans(fromLedger + fromRaw)
        }

        fun coveredAppSpansForHour(hourStart: Long): List<TimeSpan> {
            val fromLedger = input.coverageLedger[hourStart]?.let {
                TimeIntervalUtils.decodeRelativeOffsets(hourStart, it.measuredAppIntervalsCompact)
            }.orEmpty()
            val fromRaw = input.retainedRawAppSpansByHour[hourStart].orEmpty()
            return TimeIntervalUtils.mergeSpans(fromLedger + fromRaw)
        }

        // Collect recovered device screen-on/off intervals split by hour
        val missingScreenOnSpansByHour = mutableMapOf<Long, MutableList<TimeSpan>>()
        val osScreenOnSpansByHour = mutableMapOf<Long, MutableList<TimeSpan>>()
        val recoveredScreenOnMsByHour = mutableMapOf<Long, Long>()
        val osScreenOnMsByHour = mutableMapOf<Long, Long>()
        val recoveredScreenOffMsByHour = mutableMapOf<Long, Long>()
        val recoveredScreenOnSpansByHour = mutableMapOf<Long, MutableList<TimeSpan>>()
        val recoveredScreenOffSpansByHour = mutableMapOf<Long, MutableList<TimeSpan>>()
        val hourMeta = mutableMapOf<Long, HourSlice>()
        val touchedHours = mutableSetOf<Long>()
        val touchedDates = mutableSetOf<String>()

        if (timeline.sawDeviceScreenEvents) {
            for (span in timeline.deviceScreenOnIntervals) {
                val clampedStart = maxOf(span.startMs, input.windowStartMs)
                val clampedEnd = minOf(span.endMs, input.windowEndMs)
                if (clampedEnd - clampedStart < MIN_RECOVERED_GAP_MS) continue
                for (slice in TimeAndFormatUtils.splitAcrossLocalHours(clampedStart, clampedEnd)) {
                    val h = slice.hourStartEpoch
                    hourMeta[h] = slice
                    touchedHours.add(h)
                    touchedDates.add(slice.localDate)
                    osScreenOnSpansByHour.getOrPut(h) { mutableListOf() }
                        .add(TimeSpan(slice.startMs, slice.endMs))
                }
            }

            // Reconcile each hour strictly through ScreenTimeReconciler (I1, I3, I5, I6)
            for ((hourStart, rawOsSpans) in osScreenOnSpansByHour) {
                val mergedOsSpans = TimeIntervalUtils.mergeSpans(rawOsSpans)
                osScreenOnSpansByHour[hourStart] = mergedOsSpans.toMutableList()
                val ledger = input.coverageLedger[hourStart]
                val measuredSpans = coveredScreenSpansForHour(hourStart)
                val hasKnownMeasuredIntervals = (ledger == null || !ledger.durationOnly) && measuredSpans.isNotEmpty()
                val measuredOn = input.measuredDeviceScreenOnHours[hourStart] ?: 0L

                val reconciled = ScreenTimeReconciler.reconcileHourScreenOn(
                    hourStartEpoch = hourStart,
                    measuredOnMs = measuredOn,
                    measuredSpans = measuredSpans,
                    osScreenOnSpans = mergedOsSpans,
                    hasKnownMeasuredIntervals = hasKnownMeasuredIntervals
                )
                osScreenOnMsByHour[hourStart] = reconciled.osScreenOnMs

                val authoritativeHour = isAuthoritativeHour(hourStart)
                val priorRecoveredOn = if (authoritativeHour) emptyList() else
                    input.existingRecoveredScreenOnSpansByHour[hourStart].orEmpty()
                val screenGaps = if (hasKnownMeasuredIntervals) {
                    TimeIntervalUtils.subtractSpansFromList(mergedOsSpans, measuredSpans)
                } else {
                    // Legacy duration-only hour: retain the existing fallback, but also avoid
                    // assigning screen intervals already represented by recovered H coverage.
                    val knownAppSpans = coveredAppSpansForHour(hourStart)
                    if (knownAppSpans.isNotEmpty()) {
                        TimeIntervalUtils.subtractSpansFromList(mergedOsSpans, knownAppSpans)
                    } else mergedOsSpans
                }
                val uncoveredScreenGaps = TimeIntervalUtils.subtractSpansFromList(screenGaps, priorRecoveredOn)
                    .filter { it.durationMs >= MIN_RECOVERED_GAP_MS }
                val allowedNewOnMs = if (hasKnownMeasuredIntervals) {
                    TimeIntervalUtils.totalDurationMs(uncoveredScreenGaps)
                } else {
                    minOf(TimeIntervalUtils.totalDurationMs(uncoveredScreenGaps), reconciled.recoveredOnMs)
                }
                val newScreenGaps = takeDurationFromSpans(uncoveredScreenGaps, allowedNewOnMs)
                if (newScreenGaps.isNotEmpty()) {
                    missingScreenOnSpansByHour[hourStart] = newScreenGaps.toMutableList()
                    recoveredScreenOnSpansByHour[hourStart] = newScreenGaps.toMutableList()
                    recoveredScreenOnMsByHour[hourStart] = TimeIntervalUtils.totalDurationMs(newScreenGaps)
                }
            }

            // Optional screen-off gaps (only within remaining hour budget after screen-on)
            for (span in timeline.deviceScreenOffIntervals) {
                val clampedStart = maxOf(span.startMs, input.windowStartMs)
                val clampedEnd = minOf(span.endMs, input.windowEndMs)
                if (clampedEnd - clampedStart < MIN_RECOVERED_GAP_MS) continue
                for (slice in TimeAndFormatUtils.splitAcrossLocalHours(clampedStart, clampedEnd)) {
                    hourMeta[slice.hourStartEpoch] = slice
                    val hLen = ScreenTimeReconciler.hourLengthMs(slice.hourStartEpoch)
                    val measuredOn = input.measuredDeviceScreenOnHours[slice.hourStartEpoch] ?: 0L
                    val measuredOff = input.measuredDeviceScreenOffHours[slice.hourStartEpoch] ?: 0L
                    val recOn = recoveredScreenOnMsByHour[slice.hourStartEpoch] ?: 0L
                    val existingOff = recoveredScreenOffMsByHour[slice.hourStartEpoch] ?: 0L
                    val priorOnSpans = if (isAuthoritativeHour(slice.hourStartEpoch)) emptyList() else
                        input.existingRecoveredScreenOnSpansByHour[slice.hourStartEpoch].orEmpty()
                    val priorOffSpans = if (isAuthoritativeHour(slice.hourStartEpoch)) emptyList() else
                        input.existingRecoveredScreenOffSpansByHour[slice.hourStartEpoch].orEmpty()
                    val candidateOff = if (isAuthoritativeHour(slice.hourStartEpoch)) listOf(TimeSpan(slice.startMs, slice.endMs))
                        else TimeIntervalUtils.subtractSpans(TimeSpan(slice.startMs, slice.endMs), priorOffSpans)
                    val priorOnMs = if (isAuthoritativeHour(slice.hourStartEpoch)) 0L else
                        input.existingRecoveredScreenOnMsByHour[slice.hourStartEpoch] ?: TimeIntervalUtils.totalDurationMs(priorOnSpans)
                    val priorOffMs = if (isAuthoritativeHour(slice.hourStartEpoch)) 0L else
                        input.existingRecoveredScreenOffMsByHour[slice.hourStartEpoch] ?: TimeIntervalUtils.totalDurationMs(priorOffSpans)
                    val budget = (hLen - measuredOn - measuredOff - priorOnMs - priorOffMs - recOn - existingOff).coerceAtLeast(0L)
                    val acceptedOff = takeDurationFromSpans(candidateOff, budget)
                    if (TimeIntervalUtils.totalDurationMs(acceptedOff) >= MIN_RECOVERED_GAP_MS) {
                        val acceptedMs = TimeIntervalUtils.totalDurationMs(acceptedOff)
                        recoveredScreenOffMsByHour[slice.hourStartEpoch] = existingOff + acceptedMs
                        recoveredScreenOffSpansByHour.getOrPut(slice.hourStartEpoch) { mutableListOf() }.addAll(acceptedOff)
                        touchedHours.add(slice.hourStartEpoch)
                        touchedDates.add(slice.localDate)
                    }
                }
            }
        }

        // Pre-index explicit screen-off spans per hour so app recovery only avoids confirmed screen-off intervals
        val screenOffSpansByHour = mutableMapOf<Long, MutableList<TimeSpan>>()
        if (timeline.sawDeviceScreenEvents) {
            for (span in timeline.deviceScreenOffIntervals) {
                val clampedStart = maxOf(span.startMs, input.windowStartMs)
                val clampedEnd = minOf(span.endMs, input.windowEndMs)
                if (clampedEnd <= clampedStart) continue
                for (slice in TimeAndFormatUtils.splitAcrossLocalHours(clampedStart, clampedEnd)) {
                    screenOffSpansByHour.getOrPut(slice.hourStartEpoch) { mutableListOf() }
                        .add(TimeSpan(slice.startMs, slice.endMs))
                }
            }
        }
        for ((hourStart, spans) in input.existingRecoveredScreenOffSpansByHour) {
            if (!isAuthoritativeHour(hourStart)) {
                screenOffSpansByHour.getOrPut(hourStart) { mutableListOf() }.addAll(spans)
            }
        }

        // Collect recovered per-app foreground intervals independently of whether device screen-on was already measured.
        // Only exclude already-measured app spans and explicitly confirmed screen-off spans.
        data class AppHourAccum(
            var ms: Long = 0L,
            var sessions: Int = 0,
            val spans: MutableList<TimeSpan> = mutableListOf()
        )

        val appAccumByHour = mutableMapOf<Long, MutableMap<String, AppHourAccum>>()
        val appSessionAlreadyRecovered = mutableMapOf<String, MutableList<TimeSpan>>()
        input.existingRecoveredAppSpansByKey.forEach { (key, spans) ->
            appSessionAlreadyRecovered.getOrPut(key.first) { mutableListOf() }.addAll(spans)
        }
        for (iv in timeline.appIntervals) {
            val clampedStart = maxOf(iv.startTime, input.windowStartMs)
            val clampedEnd = minOf(iv.endTime, input.windowEndMs)
            if (clampedEnd - clampedStart < MIN_RECOVERED_GAP_MS) continue

            val slices = TimeAndFormatUtils.splitAcrossLocalHours(clampedStart, clampedEnd)
            // A recovered tail of a session that already overlaps measured M is not a new session.
            // This is especially important when a session crosses an hour boundary and only its
            // later portion is missing from the measured ledger.
            val sessionAlreadyRepresentedByMeasured = slices.any { slice ->
                TimeIntervalUtils.intersectSpan(
                    TimeSpan(clampedStart, clampedEnd),
                    coveredAppSpansForHour(slice.hourStartEpoch)
                ).isNotEmpty()
            }
            var countedInAnyHour = false
            for (slice in slices) {
                val h = slice.hourStartEpoch
                hourMeta[h] = slice
                touchedHours.add(h)
                touchedDates.add(slice.localDate)

                val measuredAppSpans = coveredAppSpansForHour(h)
                val baseAfterAppLedger = TimeIntervalUtils.subtractSpans(
                    TimeSpan(slice.startMs, slice.endMs),
                    measuredAppSpans
                )
                val offSpans = screenOffSpansByHour[h].orEmpty()
                val afterScreenOff = if (offSpans.isNotEmpty()) {
                    TimeIntervalUtils.subtractSpansFromList(baseAfterAppLedger, offSpans)
                } else baseAfterAppLedger
                val priorRecovered = if (isAuthoritativeHour(h)) emptyList() else
                    input.existingRecoveredAppSpansByKey[iv.packageName to h].orEmpty()
                val eligibleSpans = TimeIntervalUtils.subtractSpansFromList(afterScreenOff, priorRecovered)
                val dur = TimeIntervalUtils.totalDurationMs(eligibleSpans)
                if (dur >= MIN_RECOVERED_GAP_MS) {
                    val pkgMap = appAccumByHour.getOrPut(h) { mutableMapOf() }
                    val acc = pkgMap.getOrPut(iv.packageName) { AppHourAccum() }
                    acc.ms += dur
                    acc.spans.addAll(eligibleSpans)
                    if (!countedInAnyHour) {
                        val priorSessionSpans = appSessionAlreadyRecovered[iv.packageName].orEmpty()
                        val sameRecoveredSession = priorSessionSpans.any { prior ->
                            val belongsToEarlierHour = prior.startMs < h ||
                                prior.endMs > h + ScreenTimeReconciler.hourLengthMs(h)
                            prior.endMs >= clampedStart && prior.startMs <= clampedEnd &&
                                (!isAuthoritativeHour(h) || belongsToEarlierHour)
                        }
                        if (!sessionAlreadyRepresentedByMeasured && !sameRecoveredSession) acc.sessions += 1
                        countedInAnyHour = true
                    }
                }
            }
        }

        // Enforce I1/I3 per-hour using the full effective screen-on ceiling (measured + recovered, or OS ceiling),
        // allowing app attribution recovery inside already-measured device screen-on hours.
        val appRows = mutableListOf<RecoveredHourlyAppScreenEntity>()
        val recoveredAppIntervalsByKey = mutableMapOf<Pair<String, Long>, List<TimeSpan>>()
        var totalRecAppMs = 0L
        for ((hourStart, pkgMap) in appAccumByHour) {
            val meta = hourMeta[hourStart] ?: continue
            val hLen = ScreenTimeReconciler.hourLengthMs(hourStart)
            val measuredAppSum = input.measuredAppHours[hourStart] ?: 0L
            val measuredDevOn = input.measuredDeviceScreenOnHours[hourStart] ?: 0L
            val recDevOn = recoveredScreenOnMsByHour[hourStart] ?: 0L
            val priorRecDevOn = if (isAuthoritativeHour(hourStart)) 0L else
                input.existingRecoveredScreenOnMsByHour[hourStart] ?: 0L
            val priorRecAppMs = if (isAuthoritativeHour(hourStart)) 0L else
                input.existingRecoveredAppMsByHour[hourStart] ?: 0L
            val osCeil = osScreenOnMsByHour[hourStart] ?: 0L
            val effectiveFullScreenOn = when {
                osCeil > 0L -> maxOf(measuredDevOn + priorRecDevOn + recDevOn, osCeil).coerceIn(0L, hLen)
                measuredDevOn > 0L || priorRecDevOn > 0L || recDevOn > 0L ->
                    (measuredDevOn + priorRecDevOn + recDevOn).coerceIn(0L, hLen)
                else -> hLen
            }
            val alreadyAttributedAppMs = measuredAppSum + priorRecAppMs
            val maxAllowedRecovered = (effectiveFullScreenOn - alreadyAttributedAppMs)
                .coerceIn(0L, (hLen - alreadyAttributedAppMs).coerceAtLeast(0L))
            if (maxAllowedRecovered < MIN_RECOVERED_GAP_MS) continue

            val rawDurations = pkgMap.mapValues { it.value.ms }
            val scaled = ScreenTimeReconciler.scaleAppsDownToScreenOn(rawDurations, maxAllowedRecovered)

            for ((pkg, finalMs) in scaled.appDurationsMs) {
                if (finalMs < MIN_RECOVERED_GAP_MS) continue
                val acc = pkgMap[pkg] ?: continue
                val acceptedSpans = takeDurationFromSpans(acc.spans, finalMs)
                recoveredAppIntervalsByKey[pkg to hourStart] = acceptedSpans
                totalRecAppMs += finalMs
                appRows.add(
                    RecoveredHourlyAppScreenEntity(
                        packageName = pkg,
                        hourStartEpoch = hourStart,
                        localDate = meta.localDate,
                        year = meta.year,
                        month = meta.month,
                        dayOfMonth = meta.dayOfMonth,
                        hourOfDay = meta.hourOfDay,
                        totalForegroundMs = finalMs,
                        sessionCount = acc.sessions,
                        source = MeasurementQuality.RECOVERED,
                        updatedAtMs = nowMs,
                        foregroundIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(hourStart, acceptedSpans)
                    )
                )
            }
        }

        // Build recovered hourly device rows persisting osScreenOnMs ceiling for read-time self-healing
        val allDeviceHours = recoveredScreenOnMsByHour.keys + osScreenOnMsByHour.keys +
            recoveredScreenOffMsByHour.keys + appRows.map { it.hourStartEpoch }
        val deviceRows = mutableListOf<RecoveredHourlyDeviceScreenEntity>()
        var totalRecDevOnMs = 0L
        for (hourStart in allDeviceHours) {
            val meta = hourMeta[hourStart] ?: continue
            val hLen = ScreenTimeReconciler.hourLengthMs(hourStart)
            val measuredOn = input.measuredDeviceScreenOnHours[hourStart] ?: 0L
            val measuredOff = input.measuredDeviceScreenOffHours[hourStart] ?: 0L
            val recAppSumForHour = appRows.filter { it.hourStartEpoch == hourStart }.sumOf { it.totalForegroundMs }
            val osCeiling = osScreenOnMsByHour[hourStart] ?: 0L
            val appSpansForHour = appRows.filter { it.hourStartEpoch == hourStart }
                .flatMap { recoveredAppIntervalsByKey[it.packageName to hourStart].orEmpty() }
            val newOnSpans = if (timeline.sawDeviceScreenEvents) {
                recoveredScreenOnSpansByHour[hourStart].orEmpty()
            } else {
                TimeIntervalUtils.mergeSpans(appSpansForHour)
            }
            val rawRecOn = if (timeline.sawDeviceScreenEvents) {
                recoveredScreenOnMsByHour[hourStart] ?: 0L
            } else {
                maxOf(recoveredScreenOnMsByHour[hourStart] ?: 0L, recAppSumForHour)
            }
            val recOn = rawRecOn.coerceIn(0L, (hLen - measuredOn).coerceAtLeast(0L))
            val recOff = (recoveredScreenOffMsByHour[hourStart] ?: 0L)
                .coerceIn(0L, (hLen - measuredOn - measuredOff - recOn).coerceAtLeast(0L))
            // Keep row if it has an OS ceiling (even if recovered==0) so read-time diagnostics/healing stay accurate
            if (recOn < MIN_RECOVERED_GAP_MS && recOff < MIN_RECOVERED_GAP_MS && osCeiling < MIN_RECOVERED_GAP_MS) continue
            totalRecDevOnMs += recOn
            deviceRows.add(
                RecoveredHourlyDeviceScreenEntity(
                    hourStartEpoch = hourStart,
                    localDate = meta.localDate,
                    year = meta.year,
                    month = meta.month,
                    dayOfMonth = meta.dayOfMonth,
                    hourOfDay = meta.hourOfDay,
                    screenOnMs = recOn,
                    screenOffMs = recOff,
                    source = MeasurementQuality.RECOVERED,
                    updatedAtMs = nowMs,
                    osScreenOnMs = osCeiling,
                    screenOnIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(hourStart, takeDurationFromSpans(newOnSpans, rawRecOn)),
                    screenOffIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(hourStart, recoveredScreenOffSpansByHour[hourStart].orEmpty())
                )
            )
        }

        return RecoveryComputationOutput(
            hourlyAppRows = appRows,
            hourlyDeviceRows = deviceRows,
            touchedHourStarts = touchedHours,
            touchedDates = touchedDates,
            totalRecoveredAppMs = totalRecAppMs,
            totalRecoveredDeviceScreenOnMs = totalRecDevOnMs,
            recoveredAppIntervalsByKey = recoveredAppIntervalsByKey,
            recoveredScreenOnIntervalsByHour = recoveredScreenOnSpansByHour.mapValues { TimeIntervalUtils.mergeSpans(it.value) },
            recoveredScreenOffIntervalsByHour = recoveredScreenOffSpansByHour.mapValues { TimeIntervalUtils.mergeSpans(it.value) }
        )
    }

    /**
     * Pure incremental reconciliation merging freshly scanned OS gaps with BOTH:
     * 1) measured hourly aggregates (measured always wins; never double-counts), and
     * 2) permanently stored recovered hourly aggregations (never wiped when OS buffers expire).
     *
     * Rules:
     * - Uses persisted recovered interval coverage for true interval-union semantics on partial scans.
     * - Legacy rows without interval provenance retain conservative max() semantics until an authoritative scan.
     * - Preserves permanently saved recovered rows when Android UsageEvents drops older days.
     * - Shrinks or removes a recovered row ONLY if new measured data later fills that hour.
     */
    fun mergeWithExistingRecovered(
        fresh: RecoveryComputationOutput,
        existingApps: List<RecoveredHourlyAppScreenEntity>,
        existingDevices: List<RecoveredHourlyDeviceScreenEntity>,
        measuredAppHours: Map<Long, Long>,
        measuredDeviceScreenOnHours: Map<Long, Long>,
        measuredDeviceScreenOffHours: Map<Long, Long>,
        sawDeviceScreenEvents: Boolean,
        nowMs: Long,
        authoritativeFreshHours: Set<Long> = emptySet()
    ): MergedRecoveryResult {
        fun takeIntervals(spans: List<TimeSpan>, maxDurationMs: Long): List<TimeSpan> {
            var remaining = maxDurationMs.coerceAtLeast(0L)
            val selected = mutableListOf<TimeSpan>()
            for (span in TimeIntervalUtils.mergeSpans(spans)) {
                if (remaining <= 0L) break
                val duration = minOf(span.durationMs, remaining)
                if (duration > 0L) selected += TimeSpan(span.startMs, span.startMs + duration)
                remaining -= duration
            }
            return selected
        }

        val freshAppsByHour = fresh.hourlyAppRows.groupBy { it.hourStartEpoch }
        val existingAppsByHour = existingApps.groupBy { it.hourStartEpoch }
        val freshDevByHour = fresh.hourlyDeviceRows.associateBy { it.hourStartEpoch }
        val existingDevByHour = existingDevices.associateBy { it.hourStartEpoch }

        val allHours = (freshAppsByHour.keys + existingAppsByHour.keys +
            freshDevByHour.keys + existingDevByHour.keys).sorted()

        val appUpserts = mutableListOf<RecoveredHourlyAppScreenEntity>()
        val appIdsToDelete = mutableListOf<Long>()
        val devUpserts = mutableListOf<RecoveredHourlyDeviceScreenEntity>()
        val devHoursToDelete = mutableListOf<Long>()
        val touchedDates = mutableSetOf<String>()
        val updatedHours = mutableSetOf<Long>()

        var addedDevMs = 0L
        var addedAppMs = 0L
        var totalDevMs = 0L
        var totalAppMs = 0L

        for (h in allHours) {
            val hLen = ScreenTimeReconciler.hourLengthMs(h)
            val measuredOn = measuredDeviceScreenOnHours[h] ?: 0L
            val measuredOff = measuredDeviceScreenOffHours[h] ?: 0L
            val measuredAppSum = measuredAppHours[h] ?: 0L
            // When the OS UsageEvents buffer still contains events for this hour, fresh scan is authoritative
            // so stale over-recovered rows shrink cleanly after coverage ledger fixes.
            // Expired hours (absent from authoritativeFreshHours) strictly preserve historical max(existing, fresh).
            val isAuthoritativeHour = h in authoritativeFreshHours

            val existingDev = existingDevByHour[h]
            val freshDev = freshDevByHour[h]
            val existingHourApps = existingAppsByHour[h].orEmpty().associateBy { it.packageName }
            val freshHourApps = freshAppsByHour[h].orEmpty().associateBy { it.packageName }

            val mergedOsCeiling = if (isAuthoritativeHour) {
                freshDev?.osScreenOnMs ?: 0L
            } else {
                maxOf(existingDev?.osScreenOnMs ?: 0L, freshDev?.osScreenOnMs ?: 0L)
            }
            val deviceHasKnownOnCoverage = existingDev == null || existingDev.screenOnMs <= 0L ||
                existingDev.screenOnIntervalsCompact != null
            val deviceHasKnownOffCoverage = existingDev == null || existingDev.screenOffMs <= 0L ||
                existingDev.screenOffIntervalsCompact != null
            val rawRecOn = if (isAuthoritativeHour) {
                freshDev?.screenOnMs ?: 0L
            } else if (deviceHasKnownOnCoverage) {
                (existingDev?.screenOnMs ?: 0L) + (freshDev?.screenOnMs ?: 0L)
            } else {
                maxOf(existingDev?.screenOnMs ?: 0L, freshDev?.screenOnMs ?: 0L)
            }
            val clampedRecOn = rawRecOn.coerceIn(0L, (hLen - measuredOn).coerceAtLeast(0L))
            val rawRecOff = if (isAuthoritativeHour) {
                freshDev?.screenOffMs ?: 0L
            } else if (deviceHasKnownOffCoverage) {
                (existingDev?.screenOffMs ?: 0L) + (freshDev?.screenOffMs ?: 0L)
            } else {
                maxOf(existingDev?.screenOffMs ?: 0L, freshDev?.screenOffMs ?: 0L)
            }
            val clampedRecOff = rawRecOff.coerceIn(0L, (hLen - measuredOn - measuredOff - clampedRecOn).coerceAtLeast(0L))

            val allPkgs = (existingHourApps.keys + freshHourApps.keys).sorted()
            val mergedRawDurations = mutableMapOf<String, Long>()
            val mergedSessions = mutableMapOf<String, Int>()
            val metaByPkg = mutableMapOf<String, RecoveredHourlyAppScreenEntity>()
            for (pkg in allPkgs) {
                val ex = existingHourApps[pkg]
                val fr = freshHourApps[pkg]
                // A network-only row with zero screen time has known-empty interval coverage;
                // do not treat its null compact field as a legacy unknown screen aggregate.
                val appHasKnownCoverage = ex == null || ex.totalForegroundMs <= 0L ||
                    ex.foregroundIntervalsCompact != null
                val existingSpans = ex?.foregroundIntervalsCompact?.let {
                    TimeIntervalUtils.decodeRelativeOffsets(h, it)
                }.orEmpty()
                val freshSpans = fr?.foregroundIntervalsCompact?.let {
                    TimeIntervalUtils.decodeRelativeOffsets(h, it)
                }.orEmpty()
                val hasExactUnion = fr?.foregroundIntervalsCompact != null && appHasKnownCoverage
                val dur = if (isAuthoritativeHour) {
                    fr?.totalForegroundMs ?: 0L
                } else if (hasExactUnion) {
                    TimeIntervalUtils.totalDurationMs(existingSpans + freshSpans)
                } else if (appHasKnownCoverage && fr == null) {
                    ex?.totalForegroundMs ?: 0L
                } else if (appHasKnownCoverage && ex == null) {
                    fr?.totalForegroundMs ?: 0L
                } else {
                    maxOf(ex?.totalForegroundMs ?: 0L, fr?.totalForegroundMs ?: 0L)
                }
                if (dur >= MIN_RECOVERED_GAP_MS) {
                    mergedRawDurations[pkg] = dur
                    mergedSessions[pkg] = if (isAuthoritativeHour) {
                        (fr?.sessionCount ?: 0).coerceAtLeast(0)
                    } else if (appHasKnownCoverage) {
                        (ex?.sessionCount ?: 0) + (fr?.sessionCount ?: 0)
                    } else {
                        maxOf(ex?.sessionCount ?: 0, fr?.sessionCount ?: 0)
                    }
                    metaByPkg[pkg] = fr ?: ex!!
                } else if (ex != null && ex.id != 0L && !ex.hasRecoveredSidecarMetrics()) {
                    // Network-only H rows intentionally have zero foreground/session values.
                    // They must survive a screen-time-only refresh instead of being mistaken for
                    // empty screen recovery and deleted.
                    appIdsToDelete.add(ex.id)
                    touchedDates.add(ex.localDate)
                    updatedHours.add(h)
                }
            }

            // Reconcile per-app recovered durations against the full effective screen-on ceiling for this hour
            // so recovered app attribution inside already-measured device screen-on hours is preserved.
            val hasDeviceBudget = mergedOsCeiling > 0L ||
                measuredOn > 0L ||
                clampedRecOn > 0L ||
                (!isAuthoritativeHour && existingDev != null && existingDev.screenOnMs > 0L)
            val existingAppSum = if (!isAuthoritativeHour) existingHourApps.values.sumOf { it.totalForegroundMs } else 0L
            val nonAuthFloor = when {
                isAuthoritativeHour -> 0L
                existingDev == null -> hLen
                else -> (measuredAppSum + existingAppSum).coerceAtMost(hLen)
            }
            val effectiveFullScreenOn = if (hasDeviceBudget) {
                maxOf(measuredOn + clampedRecOn, mergedOsCeiling, nonAuthFloor).coerceIn(0L, hLen)
            } else {
                hLen
            }
            val maxAllowedAppRec = (effectiveFullScreenOn - measuredAppSum)
                .coerceIn(0L, (hLen - measuredAppSum).coerceAtLeast(0L))
            val mergedAppSum = mergedRawDurations.values.sum()
            val scaledApps = if (mergedAppSum <= maxAllowedAppRec) {
                ReconciledAppHourResult(
                    finalScreenOnMs = maxAllowedAppRec,
                    appDurationsMs = mergedRawDurations,
                    unattributedMs = (maxAllowedAppRec - mergedAppSum).coerceAtLeast(0L)
                )
            } else {
                ScreenTimeReconciler.scaleAppsDownToScreenOn(mergedRawDurations, maxAllowedAppRec)
            }

            var hourAppTotal = 0L
            for (pkg in allPkgs) {
                val ex = existingHourApps[pkg]
                val fr = freshHourApps[pkg]
                val finalMs = scaledApps.appDurationsMs[pkg] ?: 0L
                if (finalMs < MIN_RECOVERED_GAP_MS) {
                    if (ex != null && ex.id != 0L && !ex.hasRecoveredSidecarMetrics()) {
                        appIdsToDelete.add(ex.id)
                        touchedDates.add(ex.localDate)
                        updatedHours.add(h)
                    }
                    continue
                }
                val meta = metaByPkg[pkg] ?: continue
                val sess = mergedSessions[pkg] ?: 1
                hourAppTotal += finalMs
                totalAppMs += finalMs

                val prevMs = ex?.totalForegroundMs ?: 0L
                if (finalMs > prevMs) {
                    addedAppMs += (finalMs - prevMs)
                }
                val freshIntervals = fr?.foregroundIntervalsCompact.orEmpty()
                val mergedIntervals = when {
                    isAuthoritativeHour -> fr?.foregroundIntervalsCompact
                    ex == null -> fr?.foregroundIntervalsCompact
                    ex.totalForegroundMs <= 0L && ex.foregroundIntervalsCompact == null -> fr?.foregroundIntervalsCompact
                    ex.foregroundIntervalsCompact == null -> null // legacy aggregate has no precise interval provenance
                    fr?.foregroundIntervalsCompact == null -> ex.foregroundIntervalsCompact
                    else -> {
                        // Keep already-persisted H intervals first if an hour budget forced scaling.
                        // The compact coverage must never claim more duration than the stored aggregate.
                        val oldSpans = TimeIntervalUtils.decodeRelativeOffsets(h, ex.foregroundIntervalsCompact)
                        val addedSpans = TimeIntervalUtils.subtractSpansFromList(
                            TimeIntervalUtils.decodeRelativeOffsets(h, freshIntervals), oldSpans
                        )
                        val selectedOld = takeIntervals(oldSpans, finalMs)
                        val selectedNew = takeIntervals(
                            TimeIntervalUtils.subtractSpansFromList(addedSpans, selectedOld),
                            (finalMs - TimeIntervalUtils.totalDurationMs(selectedOld)).coerceAtLeast(0L)
                        )
                        TimeIntervalUtils.encodeRelativeOffsets(h, selectedOld + selectedNew)
                    }
                }
                if (ex == null || ex.totalForegroundMs != finalMs || ex.sessionCount != sess ||
                    ex.foregroundIntervalsCompact != mergedIntervals
                ) {
                    appUpserts.add(
                        RecoveredHourlyAppScreenEntity(
                            id = ex?.id ?: 0L,
                            packageName = pkg,
                            hourStartEpoch = h,
                            localDate = meta.localDate,
                            year = meta.year,
                            month = meta.month,
                            dayOfMonth = meta.dayOfMonth,
                            hourOfDay = meta.hourOfDay,
                            totalForegroundMs = finalMs,
                            sessionCount = sess,
                            source = MeasurementQuality.RECOVERED,
                            updatedAtMs = nowMs,
                            onBatteryForegroundMs = ex?.onBatteryForegroundMs,
                            chargingForegroundMs = ex?.chargingForegroundMs,
                            launchCount = ex?.launchCount,
                            attributedMah = ex?.attributedMah,
                            attributedEnergyJ = ex?.attributedEnergyJ,
                            wifiRxBytes = ex?.wifiRxBytes,
                            wifiTxBytes = ex?.wifiTxBytes,
                            mobileRxBytes = ex?.mobileRxBytes,
                            mobileTxBytes = ex?.mobileTxBytes,
                            estimateConfidence = ex?.estimateConfidence,
                            estimateSourceTier = ex?.estimateSourceTier,
                            estimateModelVersion = ex?.estimateModelVersion,
                            estimatedAtMs = ex?.estimatedAtMs,
                            foregroundIntervalsCompact = mergedIntervals
                        )
                    )
                    touchedDates.add(meta.localDate)
                    updatedHours.add(h)
                }
            }

            // Finalize device row
            val effectiveRecOn = if (sawDeviceScreenEvents) {
                clampedRecOn
            } else {
                maxOf(clampedRecOn, hourAppTotal).coerceIn(0L, (hLen - measuredOn).coerceAtLeast(0L))
            }
            val effectiveRecOff = clampedRecOff.coerceIn(0L, (hLen - measuredOn - measuredOff - effectiveRecOn).coerceAtLeast(0L))
            val devMeta = freshDev ?: existingDev

            val mergedScreenOnIntervals = when {
                isAuthoritativeHour -> freshDev?.screenOnIntervalsCompact
                existingDev == null -> freshDev?.screenOnIntervalsCompact
                existingDev.screenOnMs <= 0L && existingDev.screenOnIntervalsCompact == null -> freshDev?.screenOnIntervalsCompact
                existingDev.screenOnIntervalsCompact == null -> null
                freshDev?.screenOnIntervalsCompact == null -> existingDev.screenOnIntervalsCompact
                else -> {
                    val oldSpans = TimeIntervalUtils.decodeRelativeOffsets(h, existingDev.screenOnIntervalsCompact)
                    val newSpans = TimeIntervalUtils.subtractSpansFromList(
                        TimeIntervalUtils.decodeRelativeOffsets(h, freshDev.screenOnIntervalsCompact), oldSpans
                    )
                    val selectedOld = takeIntervals(oldSpans, clampedRecOn)
                    val selectedNew = takeIntervals(
                        TimeIntervalUtils.subtractSpansFromList(newSpans, selectedOld),
                        (clampedRecOn - TimeIntervalUtils.totalDurationMs(selectedOld)).coerceAtLeast(0L)
                    )
                    TimeIntervalUtils.encodeRelativeOffsets(h, selectedOld + selectedNew)
                }
            }
            val mergedScreenOffIntervals = when {
                isAuthoritativeHour -> freshDev?.screenOffIntervalsCompact
                existingDev == null -> freshDev?.screenOffIntervalsCompact
                existingDev.screenOffMs <= 0L && existingDev.screenOffIntervalsCompact == null -> freshDev?.screenOffIntervalsCompact
                existingDev.screenOffIntervalsCompact == null -> null
                freshDev?.screenOffIntervalsCompact == null -> existingDev.screenOffIntervalsCompact
                else -> {
                    val oldSpans = TimeIntervalUtils.decodeRelativeOffsets(h, existingDev.screenOffIntervalsCompact)
                    val newSpans = TimeIntervalUtils.subtractSpansFromList(
                        TimeIntervalUtils.decodeRelativeOffsets(h, freshDev.screenOffIntervalsCompact), oldSpans
                    )
                    val selectedOld = takeIntervals(oldSpans, clampedRecOff)
                    val selectedNew = takeIntervals(
                        TimeIntervalUtils.subtractSpansFromList(newSpans, selectedOld),
                        (clampedRecOff - TimeIntervalUtils.totalDurationMs(selectedOld)).coerceAtLeast(0L)
                    )
                    TimeIntervalUtils.encodeRelativeOffsets(h, selectedOld + selectedNew)
                }
            }
            val hasDeviceSidecar = existingDev?.hasRecoveredSidecarMetrics() == true
            if (effectiveRecOn < MIN_RECOVERED_GAP_MS && effectiveRecOff < MIN_RECOVERED_GAP_MS &&
                mergedOsCeiling < MIN_RECOVERED_GAP_MS && !hasDeviceSidecar
            ) {
                if (existingDev != null) {
                    devHoursToDelete.add(h)
                    touchedDates.add(existingDev.localDate)
                    updatedHours.add(h)
                }
            } else if (devMeta != null) {
                totalDevMs += effectiveRecOn
                val prevDevOn = existingDev?.screenOnMs ?: 0L
                if (effectiveRecOn > prevDevOn) {
                    addedDevMs += (effectiveRecOn - prevDevOn)
                }
                if (existingDev == null ||
                    existingDev.screenOnMs != effectiveRecOn ||
                    existingDev.screenOffMs != effectiveRecOff ||
                    existingDev.osScreenOnMs != mergedOsCeiling ||
                    existingDev.screenOnIntervalsCompact != mergedScreenOnIntervals ||
                    existingDev.screenOffIntervalsCompact != mergedScreenOffIntervals
                ) {
                    devUpserts.add(
                        RecoveredHourlyDeviceScreenEntity(
                            hourStartEpoch = h,
                            localDate = devMeta.localDate,
                            year = devMeta.year,
                            month = devMeta.month,
                            dayOfMonth = devMeta.dayOfMonth,
                            hourOfDay = devMeta.hourOfDay,
                            screenOnMs = effectiveRecOn,
                            screenOffMs = effectiveRecOff,
                            source = MeasurementQuality.RECOVERED,
                            updatedAtMs = nowMs,
                            osScreenOnMs = mergedOsCeiling,
                            wholeDeviceDischargeMah = existingDev?.wholeDeviceDischargeMah,
                            screenOnDischargeMah = existingDev?.screenOnDischargeMah,
                            screenOffDischargeMah = existingDev?.screenOffDischargeMah,
                            appAttributedMah = existingDev?.appAttributedMah,
                            unallocatedMah = existingDev?.unallocatedMah,
                            reconciliationAdjustmentMah = existingDev?.reconciliationAdjustmentMah,
                            totalEnergyJ = existingDev?.totalEnergyJ,
                            screenOffEnergyJ = existingDev?.screenOffEnergyJ,
                            wifiRxBytes = existingDev?.wifiRxBytes,
                            wifiTxBytes = existingDev?.wifiTxBytes,
                            mobileRxBytes = existingDev?.mobileRxBytes,
                            mobileTxBytes = existingDev?.mobileTxBytes,
                            estimateConfidence = existingDev?.estimateConfidence,
                            estimateModelVersion = existingDev?.estimateModelVersion,
                            estimatedAtMs = existingDev?.estimatedAtMs,
                            screenOnIntervalsCompact = mergedScreenOnIntervals,
                            screenOffIntervalsCompact = mergedScreenOffIntervals
                        )
                    )
                    touchedDates.add(devMeta.localDate)
                    updatedHours.add(h)
                }
            }
        }

        return MergedRecoveryResult(
            appRowsToUpsert = appUpserts,
            appIdsToDelete = appIdsToDelete,
            deviceRowsToUpsert = devUpserts,
            deviceHoursToDelete = devHoursToDelete,
            touchedDates = touchedDates,
            newlyAddedDeviceScreenOnMs = addedDevMs,
            newlyAddedAppMs = addedAppMs,
            totalStoredDeviceScreenOnMs = totalDevMs,
            totalStoredAppMs = totalAppMs,
            hoursUpdatedCount = updatedHours.size
        )
    }
}

private fun RecoveredHourlyAppScreenEntity.hasRecoveredSidecarMetrics(): Boolean =
    onBatteryForegroundMs != null || chargingForegroundMs != null || launchCount != null ||
        attributedMah != null || attributedEnergyJ != null || wifiRxBytes != null || wifiTxBytes != null ||
        mobileRxBytes != null || mobileTxBytes != null || estimateConfidence != null ||
        estimateSourceTier != null || estimateModelVersion != null || estimatedAtMs != null

private fun RecoveredHourlyDeviceScreenEntity.hasRecoveredSidecarMetrics(): Boolean =
    wholeDeviceDischargeMah != null || screenOnDischargeMah != null || screenOffDischargeMah != null ||
        appAttributedMah != null || unallocatedMah != null || reconciliationAdjustmentMah != null ||
        totalEnergyJ != null || screenOffEnergyJ != null || wifiRxBytes != null || wifiTxBytes != null ||
        mobileRxBytes != null || mobileTxBytes != null || estimateConfidence != null ||
        estimateModelVersion != null || estimatedAtMs != null

/**
 * Coordinates automatic & manual screen-time recovery from Android UsageStatsManager.queryEvents().
 * - Runs strictly under [aggregationEngine.withAggregationLock].
 * - Never holds SupremeMonitoringService's stateMutex.
 * - Writes exclusively to separate recovered_* tables (never mutating measured tables).
 */
class ScreenTimeRecoveryEngine(
    private val context: android.content.Context,
    private val db: SupremeOnDatabase,
    private val settingsStore: SettingsStore,
    private val statsReader: NetworkAndUsageStatsReader,
    private val aggregationEngine: AggregationAndCleanupEngine
) {
    @Volatile
    var onRecoveryCompleted: ((reason: String) -> Unit)? = null
    private val _state = MutableStateFlow(RecoveryRunState())
    val state: StateFlow<RecoveryRunState> = _state.asStateFlow()

    companion object {
        // Android retains UsageEvents for ~7-10 days on most devices; query up to 14 days
        const val MAX_LOOKBACK_MS = 14L * 24L * 3_600_000L

        /**
         * Rebuilds a single day's permanent [RecoveredDailyScreenEntity] from its hourly recovered rows.
         * Enforces per-hour foreground caps against recovered device screen-on and suppresses empty
         * zero-duration daily rows (while keeping hourly osScreenOnMs ceiling rows untouched).
         */
        suspend fun rebuildRecoveredDailyForDate(
            date: String,
            recDao: com.example.data.db.RecoveredScreenDao,
            usageDao: com.example.data.db.UsageDao,
            sawDeviceScreenEvents: Boolean,
            nowMs: Long,
            measuredDailyOverride: com.example.data.db.DailyAggregateEntity? = null
        ) {
            val parts = date.split("-")
            if (parts.size != 3) return
            val year = parts[0].toIntOrNull() ?: return
            val month = parts[1].toIntOrNull() ?: return
            val day = parts[2].toIntOrNull() ?: return

            val dApps = recDao.getRecoveredHourlyAppsForDateSync(date)
            val dDevs = recDao.getRecoveredHourlyDeviceForDateSync(date)
            if (dApps.isEmpty() && dDevs.isEmpty()) {
                recDao.deleteRecoveredDailyForDate(date)
                return
            }

            val dayLen = ScreenTimeReconciler.dayLengthMs(date)
            val appsByHour = dApps.groupBy { it.hourStartEpoch }
            val devByHour = dDevs.associateBy { it.hourStartEpoch }
            val combinedFg = appsByHour.entries.sumOf { (hEpoch, hApps) ->
                val rawHourSum = hApps.sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
                val hLen = ScreenTimeReconciler.hourLengthMs(hEpoch)
                val hDev = devByHour[hEpoch]
                val cap = if (hDev != null && (sawDeviceScreenEvents || hDev.screenOnMs > 0L || hDev.osScreenOnMs > 0L)) {
                    hDev.screenOnMs.coerceIn(0L, hLen)
                } else {
                    hLen
                }
                minOf(rawHourSum, cap)
            }.coerceIn(0L, dayLen)

            val screenOn = maxOf(
                dDevs.sumOf { it.screenOnMs.coerceAtLeast(0L) },
                if (sawDeviceScreenEvents) 0L else combinedFg
            ).coerceIn(0L, dayLen)
            val screenOff = dDevs.sumOf { it.screenOffMs.coerceAtLeast(0L) }
                .coerceIn(0L, (dayLen - screenOn).coerceAtLeast(0L))

            if (screenOn == 0L && screenOff == 0L && combinedFg == 0L && dApps.isEmpty()) {
                recDao.deleteRecoveredDailyForDate(date)
                return
            }

            val measuredDaily = measuredDailyOverride ?: usageDao.getDailyAggregatesInRangeSync(date, date).firstOrNull()
            val confirmedZeroConflict = measuredDaily != null &&
                measuredDaily.screenOnMs == 0L &&
                measuredDaily.combinedAppForegroundMs == 0L &&
                (screenOn > 0L || combinedFg > 0L)

            recDao.upsertRecoveredDaily(
                RecoveredDailyScreenEntity(
                    localDate = date,
                    year = year,
                    month = month,
                    dayOfMonth = day,
                    screenOnMs = screenOn,
                    screenOffMs = screenOff,
                    combinedAppForegroundMs = combinedFg,
                    appsUsedCount = dApps.map { it.packageName }.distinct().size,
                    totalSessions = dApps.sumOf { it.sessionCount },
                    hasConflictWithConfirmedZero = confirmedZeroConflict,
                    source = MeasurementQuality.RECOVERED,
                    updatedAtMs = nowMs
                )
            )
        }
    }

    suspend fun runRecovery(
        reason: String,
        lookbackMs: Long = MAX_LOOKBACK_MS,
        nowMs: Long = System.currentTimeMillis()
    ): RecoveryRunState = withContext(Dispatchers.IO) {
        if (!PermissionChecker.hasUsageAccess(context)) {
            val s = _state.value.copy(
                isRunning = false,
                progressLabel = "",
                lastError = "Usage Access permission is required to recover screen time."
            )
            _state.value = s
            return@withContext s
        }

        _state.value = _state.value.copy(
            isRunning = true,
            progressLabel = "Reading Android usage events…",
            lastError = null
        )

        try {
            val settings = settingsStore.getCurrent()
            val installMs = settingsStore.ensureInstallTimestamp()
            val windowStart = if (settings.includePreInstallHistory) {
                (nowMs - lookbackMs).coerceAtLeast(0L)
            } else {
                maxOf(installMs, nowMs - lookbackMs)
            }

            if (nowMs <= windowStart) {
                val done = _state.value.copy(
                    isRunning = false,
                    progressLabel = "",
                    lastRunEpochMs = nowMs,
                    lastSummary = "No history window available yet."
                )
                _state.value = done
                return@withContext done
            }

            // Read UsageEvents OUTSIDE any DB/aggregation lock
            val timeline = statsReader.readUsageRecoverySnapshot(
                sinceMs = windowStart,
                untilMs = nowMs,
                confirmedOpenPackageAtEnd = null,
                isScreenOnAtEnd = null
            )

            // Resolve app identities outside DB transaction
            val distinctPkgs = timeline.appIntervals.map { it.packageName }.distinct()
            val resolvedIdentities = distinctPkgs.map { statsReader.resolveAppIdentity(it, nowMs) }

            _state.value = _state.value.copy(progressLabel = "Comparing against measured coverage…")

            val resultState = aggregationEngine.withAggregationLock {
                val usageDao = db.usageDao()
                val recDao = db.recoveredScreenDao()

                val merged: MergedRecoveryResult = db.withTransaction {
                    for (id in resolvedIdentities) {
                        usageDao.upsertAppIdentity(id)
                    }

                    val startHour = TimeAndFormatUtils.startOfLocalHour(windowStart)
                    val endHour = TimeAndFormatUtils.startOfLocalHour(nowMs)

                    // Gather measured hourly totals using indexed epoch-range queries
                    val measuredAppMap = usageDao.getHourlyAppAggregatesInEpochRange(startHour, endHour)
                        .groupBy { it.hourStartEpoch }
                        .mapValues { (_, list) -> list.sumOf { it.totalForegroundMs } }
                    val measuredDevRows = usageDao.getHourlyDeviceAggregatesInEpochRange(startHour, endHour)
                    val measuredDevOnMap = measuredDevRows.associate { it.hourStartEpoch to it.screenOnMs }
                    val measuredDevOffMap = measuredDevRows.associate { it.hourStartEpoch to it.screenOffMs }

                    // Persistent coverage ledger (survives 24h raw cleanup)
                    val ledgerMap = recDao.getCoverageHoursInEpochRange(startHour, endHour)
                        .associateBy { it.hourStartEpoch }

                    // Existing permanently stored recovered hourly aggregations in scanned window
                    val existingRecApps = recDao.getRecoveredHourlyAppsInEpochRangeSync(startHour, endHour)
                    val existingRecDevs = recDao.getRecoveredHourlyDeviceInEpochRangeSync(startHour, endHour)

                    // Also include any still-retained non-recovered raw sessions
                    val rawAppSpans = mutableMapOf<Long, MutableList<TimeSpan>>()
                    for (raw in usageDao.getForegroundSessionsOverlappingWindow(windowStart, nowMs)) {
                        if (raw.measurementQuality == MeasurementQuality.RECOVERED) continue
                        for (slice in TimeAndFormatUtils.splitAcrossLocalHours(raw.startTime, raw.endTime)) {
                            rawAppSpans.getOrPut(slice.hourStartEpoch) { mutableListOf() }
                                .add(TimeSpan(slice.startMs, slice.endMs))
                        }
                    }
                    val rawScreenOnSpans = mutableMapOf<Long, MutableList<TimeSpan>>()
                    for (raw in usageDao.getScreenSessionsOverlappingWindowByType(SessionTypes.SCREEN_ON, windowStart, nowMs)) {
                        if (raw.quality == MeasurementQuality.RECOVERED) continue
                        for (slice in TimeAndFormatUtils.splitAcrossLocalHours(raw.startTime, raw.endTime)) {
                            rawScreenOnSpans.getOrPut(slice.hourStartEpoch) { mutableListOf() }
                                .add(TimeSpan(slice.startMs, slice.endMs))
                        }
                    }

                    // 1) Compute genuinely missing gaps strictly outside measured data
                    val computed = ScreenTimeRecoveryCalculator.compute(
                        RecoveryComputationInput(
                            timeline = timeline,
                            measuredAppHours = measuredAppMap,
                            measuredDeviceScreenOnHours = measuredDevOnMap,
                            measuredDeviceScreenOffHours = measuredDevOffMap,
                            coverageLedger = ledgerMap,
                            retainedRawAppSpansByHour = rawAppSpans,
                            retainedRawScreenOnSpansByHour = rawScreenOnSpans,
                            windowStartMs = windowStart,
                            windowEndMs = nowMs,
                            nowMs = nowMs,
                            existingRecoveredAppSpansByKey = existingRecApps.mapNotNull { row ->
                                row.foregroundIntervalsCompact?.let { encoded ->
                                    (row.packageName to row.hourStartEpoch) to
                                        TimeIntervalUtils.decodeRelativeOffsets(row.hourStartEpoch, encoded)
                                }
                            }.toMap(),
                            existingRecoveredScreenOnSpansByHour = existingRecDevs.mapNotNull { row ->
                                row.screenOnIntervalsCompact?.let { encoded ->
                                    row.hourStartEpoch to TimeIntervalUtils.decodeRelativeOffsets(row.hourStartEpoch, encoded)
                                }
                            }.toMap(),
                            existingRecoveredScreenOffSpansByHour = existingRecDevs.mapNotNull { row ->
                                row.screenOffIntervalsCompact?.let { encoded ->
                                    row.hourStartEpoch to TimeIntervalUtils.decodeRelativeOffsets(row.hourStartEpoch, encoded)
                                }
                            }.toMap(),
                            existingRecoveredAppMsByHour = existingRecApps.groupBy { it.hourStartEpoch }
                                .mapValues { (_, rows) -> rows.sumOf { it.totalForegroundMs } },
                            existingRecoveredScreenOnMsByHour = existingRecDevs.associate { it.hourStartEpoch to it.screenOnMs },
                            existingRecoveredScreenOffMsByHour = existingRecDevs.associate { it.hourStartEpoch to it.screenOffMs }
                        )
                    )

                    // 2) Reconcile with permanently stored recovered hourly aggregations (preserve expired history,
                    //    and never let a partially-evicted boundary hour overwrite earlier recovered sub-hour data).
                    val earliestAvailable = timeline.earliestEventMs
                    val authoritativeHours = if (earliestAvailable != null) {
                        computed.touchedHourStarts.filter { h -> earliestAvailable <= h }.toSet()
                    } else {
                        emptySet()
                    }
                    val reconciled = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
                        fresh = computed,
                        existingApps = existingRecApps,
                        existingDevices = existingRecDevs,
                        measuredAppHours = measuredAppMap,
                        measuredDeviceScreenOnHours = measuredDevOnMap,
                        measuredDeviceScreenOffHours = measuredDevOffMap,
                        sawDeviceScreenEvents = timeline.sawDeviceScreenEvents,
                        nowMs = nowMs,
                        authoritativeFreshHours = authoritativeHours
                    )

                    val sealedUntilMs = settings.sealedUntilEpochMs
                    val sealedDateBoundary = if (sealedUntilMs > 0L) {
                        TimeAndFormatUtils.formatLocalDate(sealedUntilMs)
                    } else null

                    // Persist only changed/new UNSEALED hourly rows; never modify sealed hours.
                    val appIdsToDeleteUnsealed = if (sealedUntilMs > 0L) {
                        val sealedAppIds = existingRecApps.filter { it.hourStartEpoch < sealedUntilMs }.map { it.id }.toSet()
                        reconciled.appIdsToDelete.filter { it !in sealedAppIds }
                    } else reconciled.appIdsToDelete
                    val devHoursToDeleteUnsealed = if (sealedUntilMs > 0L) {
                        reconciled.deviceHoursToDelete.filter { it >= sealedUntilMs }
                    } else reconciled.deviceHoursToDelete
                    val appRowsToUpsertUnsealed = if (sealedUntilMs > 0L) {
                        reconciled.appRowsToUpsert.filter { it.hourStartEpoch >= sealedUntilMs }
                    } else reconciled.appRowsToUpsert
                    val devRowsToUpsertUnsealed = if (sealedUntilMs > 0L) {
                        reconciled.deviceRowsToUpsert.filter { it.hourStartEpoch >= sealedUntilMs }
                    } else reconciled.deviceRowsToUpsert

                    if (appIdsToDeleteUnsealed.isNotEmpty()) {
                        appIdsToDeleteUnsealed.chunked(500).forEach { chunk ->
                            recDao.deleteRecoveredHourlyAppsByIds(chunk)
                        }
                    }
                    for (h in devHoursToDeleteUnsealed) {
                        recDao.deleteRecoveredHourlyDeviceForHour(h)
                    }
                    if (appRowsToUpsertUnsealed.isNotEmpty()) {
                        recDao.upsertRecoveredHourlyApps(appRowsToUpsertUnsealed)
                    }
                    if (devRowsToUpsertUnsealed.isNotEmpty()) {
                        recDao.upsertRecoveredHourlyDevices(devRowsToUpsertUnsealed)
                    }

                    // Rebuild permanent recovered_daily_screen rows for all unsealed affected dates
                    val allAffectedDates = (reconciled.touchedDates + computed.touchedDates)
                        .filter { sealedDateBoundary == null || it >= sealedDateBoundary }
                        .toSet()
                    if (allAffectedDates.isNotEmpty()) {
                        val minDate = allAffectedDates.minOrNull()!!
                        val maxDate = allAffectedDates.maxOrNull()!!
                        val measuredDailies = usageDao.getDailyAggregatesInRangeSync(minDate, maxDate)
                            .associateBy { it.localDate }
                        for (date in allAffectedDates) {
                            rebuildRecoveredDailyForDate(
                                date = date,
                                recDao = recDao,
                                usageDao = usageDao,
                                sawDeviceScreenEvents = timeline.sawDeviceScreenEvents,
                                nowMs = nowMs,
                                measuredDailyOverride = measuredDailies[date]
                            )
                        }
                    }
                    reconciled
                }

                val earliestMs = timeline.earliestEventMs ?: 0L
                val devSupportNote = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                    " (app-only on Android <9)"
                } else if (!timeline.sawDeviceScreenEvents && merged.appRowsToUpsert.isEmpty()) {
                    " (no device screen events in OS buffer)"
                } else ""

                val summary = if (merged.newlyAddedDeviceScreenOnMs > 0L || merged.newlyAddedAppMs > 0L) {
                    val devStr = TimeAndFormatUtils.formatDurationSeconds(merged.newlyAddedDeviceScreenOnMs)
                    val appStr = TimeAndFormatUtils.formatDurationSeconds(merged.newlyAddedAppMs)
                    "Added $devStr screen-on and $appStr app time to permanent recovered storage$devSupportNote."
                } else {
                    "All scanned hours are already covered (measured + stored recovered); no new gaps added$devSupportNote."
                }

                settingsStore.updateRecoveryMetadata(
                    epochMs = nowMs,
                    summary = summary,
                    earliestEventMs = earliestMs
                )
                db.monitoringEventDao().insert(
                    MonitoringEventEntity(
                        timestamp = nowMs,
                        category = "RECOVERY",
                        status = "OK",
                        message = "[$reason] $summary"
                    )
                )

                RecoveryRunState(
                    isRunning = false,
                    progressLabel = "",
                    lastRunEpochMs = nowMs,
                    lastSummary = summary,
                    earliestAvailableEventMs = earliestMs,
                    deviceScreenEventsSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && (timeline.sawDeviceScreenEvents || timeline.earliestEventMs == null),
                    lastRecoveredHoursCount = merged.hoursUpdatedCount,
                    lastRecoveredAppMs = merged.totalStoredAppMs,
                    lastRecoveredDeviceScreenOnMs = merged.totalStoredDeviceScreenOnMs,
                    lastError = null
                )
            }

            _state.value = resultState
            val didChange = resultState.lastRecoveredHoursCount > 0 ||
                reason.contains("manual", ignoreCase = true) ||
                reason.contains("restore", ignoreCase = true)
            if (didChange) {
                onRecoveryCompleted?.invoke("recovery_$reason")
            }
            resultState
        } catch (e: Exception) {
            val err = _state.value.copy(
                isRunning = false,
                progressLabel = "",
                lastError = e.message ?: "Recovery failed."
            )
            _state.value = err
            err
        }
    }

    suspend fun deleteRecoveredDataOnly(): Int = withContext(Dispatchers.IO) {
        aggregationEngine.withAggregationLock {
            val (deletedRec, deletedEst) = db.withTransaction {
                val rec = db.recoveredScreenDao().deleteAllRecoveredDataOnly()
                val est = db.estimationDao().deleteAllEstimatedData()
                rec to est
            }
            val deleted = deletedRec + deletedEst
            val now = System.currentTimeMillis()
            val summary = "Deleted $deletedRec recovered and $deletedEst derived estimated record(s). Measured data untouched."
            settingsStore.updateRecoveryMetadata(
                epochMs = now,
                summary = summary,
                earliestEventMs = _state.value.earliestAvailableEventMs
            )
            db.monitoringEventDao().insert(
                MonitoringEventEntity(
                    timestamp = now,
                    category = "CLEANUP",
                    status = "OK",
                    message = summary
                )
            )
            _state.value = _state.value.copy(
                isRunning = false,
                lastRunEpochMs = now,
                lastSummary = summary,
                lastRecoveredHoursCount = 0,
                lastRecoveredAppMs = 0L,
                lastRecoveredDeviceScreenOnMs = 0L
            )
            deleted
        }
    }

    suspend fun deleteRecoveredDataInRange(
        startDate: String,
        endDate: String
    ): Int = withContext(Dispatchers.IO) {
        val lo = minOf(startDate.trim(), endDate.trim())
        val hi = maxOf(startDate.trim(), endDate.trim())
        aggregationEngine.withAggregationLock {
            val (deletedRec, deletedEst) = db.withTransaction {
                val rec = db.recoveredScreenDao().deleteRecoveredDataInRange(lo, hi)
                val est = db.estimationDao().deleteEstimatedDataInRange(lo, hi)
                rec to est
            }
            val deleted = deletedRec + deletedEst
            val now = System.currentTimeMillis()
            val rangeLabel = if (lo == hi) lo else "$lo to $hi"
            val summary = "Deleted $deletedRec recovered and $deletedEst derived estimated record(s) for $rangeLabel. Rows outside range & measured data untouched."
            settingsStore.updateRecoveryMetadata(
                epochMs = now,
                summary = summary,
                earliestEventMs = _state.value.earliestAvailableEventMs
            )
            db.monitoringEventDao().insert(
                MonitoringEventEntity(
                    timestamp = now,
                    category = "CLEANUP",
                    status = "OK",
                    message = summary
                )
            )
            val remainingApps = db.recoveredScreenDao().countRecoveredAppRows()
            _state.value = _state.value.copy(
                isRunning = false,
                lastRunEpochMs = now,
                lastSummary = summary,
                lastRecoveredHoursCount = if (remainingApps == 0) 0 else _state.value.lastRecoveredHoursCount,
                lastRecoveredAppMs = if (remainingApps == 0) 0L else _state.value.lastRecoveredAppMs,
                lastRecoveredDeviceScreenOnMs = if (remainingApps == 0) 0L else _state.value.lastRecoveredDeviceScreenOnMs
            )
            deleted
        }
    }
}
