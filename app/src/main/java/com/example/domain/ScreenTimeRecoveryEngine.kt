package com.example.domain

import android.os.Build
import androidx.room.withTransaction
import com.example.data.db.AppIdentityEntity
import com.example.data.db.EstimationSourceTiers
import com.example.data.db.MeasurementQuality
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.MonitoringEventEntity
import com.example.data.db.RecoveredAppCoverageHourEntity
import com.example.data.db.RecoveredCoverageHourEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import com.example.monitoring.InputMethodFilter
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
    val nowMs: Long
)

data class RecoveryComputationOutput(
    val hourlyAppRows: List<RecoveredHourlyAppScreenEntity>,
    val hourlyDeviceRows: List<RecoveredHourlyDeviceScreenEntity>,
    val touchedHourStarts: Set<Long>,
    val touchedDates: Set<String>,
    val totalRecoveredAppMs: Long,
    val totalRecoveredDeviceScreenOnMs: Long,
    val appSpansByKey: Map<Pair<String, Long>, List<TimeSpan>> = emptyMap(),
    val screenOnSpansByHour: Map<Long, List<TimeSpan>> = emptyMap(),
    val screenOffSpansByHour: Map<Long, List<TimeSpan>> = emptyMap(),
    val durationOnlyHours: Set<Long> = emptySet()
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
    val hoursUpdatedCount: Int,
    val appCoverageToUpsert: List<RecoveredAppCoverageHourEntity> = emptyList(),
    val appCoverageKeysToDelete: List<Pair<String, Long>> = emptyList(),
    val deviceCoverageToUpsert: List<RecoveredCoverageHourEntity> = emptyList(),
    val deviceCoverageHoursToDelete: List<Long> = emptyList()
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
        val missingScreenOffSpansByHour = mutableMapOf<Long, MutableList<TimeSpan>>()
        val osScreenOnSpansByHour = mutableMapOf<Long, MutableList<TimeSpan>>()
        val recoveredScreenOnMsByHour = mutableMapOf<Long, Long>()
        val osScreenOnMsByHour = mutableMapOf<Long, Long>()
        val recoveredScreenOffMsByHour = mutableMapOf<Long, Long>()
        val hourMeta = mutableMapOf<Long, HourSlice>()
        val touchedHours = mutableSetOf<Long>()
        val touchedDates = mutableSetOf<String>()
        val durationOnlyHours = mutableSetOf<Long>()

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
                val measuredOn = input.measuredDeviceScreenOnHours[hourStart] ?: 0L
                val hasKnownMeasuredIntervals = ScreenTimeReconciler.hasCompleteMeasuredCoverage(
                    measuredOnMs = measuredOn,
                    measuredSpans = measuredSpans,
                    isDurationOnly = ledger?.durationOnly == true
                )
                if (!hasKnownMeasuredIntervals && measuredOn > 0L) {
                    durationOnlyHours.add(hourStart)
                }

                val reconciled = ScreenTimeReconciler.reconcileHourScreenOn(
                    hourStartEpoch = hourStart,
                    measuredOnMs = measuredOn,
                    measuredSpans = measuredSpans,
                    osScreenOnSpans = mergedOsSpans,
                    hasKnownMeasuredIntervals = hasKnownMeasuredIntervals
                )
                osScreenOnMsByHour[hourStart] = reconciled.osScreenOnMs

                if (hasKnownMeasuredIntervals) {
                    val gaps = TimeIntervalUtils.subtractSpansFromList(mergedOsSpans, measuredSpans)
                        .filter { it.durationMs >= MIN_RECOVERED_GAP_MS }
                    if (gaps.isNotEmpty()) {
                        missingScreenOnSpansByHour[hourStart] = gaps.toMutableList()
                    }
                } else if (reconciled.recoveredOnMs >= MIN_RECOVERED_GAP_MS) {
                    // Legacy duration-only or partial-coverage hour: ONLY emit intervals when
                    // known measured app spans exist to subtract real overlap. Never emit raw
                    // mergedOsSpans as "missing" intervals when measured timestamps are unavailable
                    // (duration-only recovery is bounded strictly by max(measured, OS) - measured).
                    val knownAppSpans = coveredAppSpansForHour(hourStart)
                    if (knownAppSpans.isNotEmpty()) {
                        val remaining = TimeIntervalUtils.subtractSpansFromList(mergedOsSpans, knownAppSpans)
                            .filter { it.durationMs >= MIN_RECOVERED_GAP_MS }
                        val remainingDur = TimeIntervalUtils.totalDurationMs(remaining)
                        if (remaining.isNotEmpty() && remainingDur <= reconciled.recoveredOnMs + ScreenTimeReconciler.MEASURED_COVERAGE_TOLERANCE_MS) {
                            missingScreenOnSpansByHour[hourStart] = remaining.toMutableList()
                        }
                    }
                }

                if (reconciled.recoveredOnMs >= MIN_RECOVERED_GAP_MS) {
                    recoveredScreenOnMsByHour[hourStart] = reconciled.recoveredOnMs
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
                    val budget = (hLen - measuredOn - measuredOff - recOn - existingOff).coerceAtLeast(0L)
                    if (budget >= MIN_RECOVERED_GAP_MS) {
                        val add = min(slice.durationMs, budget)
                        recoveredScreenOffMsByHour[slice.hourStartEpoch] = existingOff + add
                        missingScreenOffSpansByHour.getOrPut(slice.hourStartEpoch) { mutableListOf() }
                            .add(TimeSpan(slice.startMs, slice.startMs + add))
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

        // Collect recovered per-app foreground intervals independently of whether device screen-on was already measured.
        // Only exclude already-measured app spans and explicitly confirmed screen-off spans.
        data class AppHourAccum(
            var ms: Long = 0L,
            var sessions: Int = 0,
            val spans: MutableList<TimeSpan> = mutableListOf()
        )

        val appAccumByHour = mutableMapOf<Long, MutableMap<String, AppHourAccum>>()
        for (iv in timeline.appIntervals) {
            val clampedStart = maxOf(iv.startTime, input.windowStartMs)
            val clampedEnd = minOf(iv.endTime, input.windowEndMs)
            if (clampedEnd - clampedStart < MIN_RECOVERED_GAP_MS) continue

            val slices = TimeAndFormatUtils.splitAcrossLocalHours(clampedStart, clampedEnd)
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
                val eligibleSpans = if (offSpans.isNotEmpty()) {
                    TimeIntervalUtils.subtractSpansFromList(baseAfterAppLedger, offSpans)
                } else {
                    baseAfterAppLedger
                }

                val dur = TimeIntervalUtils.totalDurationMs(eligibleSpans)
                if (dur >= MIN_RECOVERED_GAP_MS) {
                    val pkgMap = appAccumByHour.getOrPut(h) { mutableMapOf() }
                    val acc = pkgMap.getOrPut(iv.packageName) { AppHourAccum() }
                    acc.ms += dur
                    acc.spans.addAll(eligibleSpans.filter { it.durationMs >= MIN_RECOVERED_GAP_MS })
                    if (!countedInAnyHour) {
                        acc.sessions += 1
                        countedInAnyHour = true
                    }
                }
            }
        }

        // Enforce I1/I3 per-hour using the full effective screen-on ceiling (measured + recovered, or OS ceiling),
        // allowing app attribution recovery inside already-measured device screen-on hours.
        val appRows = mutableListOf<RecoveredHourlyAppScreenEntity>()
        val appSpansOut = mutableMapOf<Pair<String, Long>, List<TimeSpan>>()
        var totalRecAppMs = 0L
        for ((hourStart, pkgMap) in appAccumByHour) {
            val meta = hourMeta[hourStart] ?: continue
            val hLen = ScreenTimeReconciler.hourLengthMs(hourStart)
            val measuredAppSum = input.measuredAppHours[hourStart] ?: 0L
            val measuredDevOn = input.measuredDeviceScreenOnHours[hourStart] ?: 0L
            val recDevOn = recoveredScreenOnMsByHour[hourStart] ?: 0L
            val osCeil = osScreenOnMsByHour[hourStart] ?: 0L
            val effectiveFullScreenOn = when {
                osCeil > 0L && hourStart in durationOnlyHours ->
                    maxOf(measuredDevOn, osCeil).coerceIn(0L, hLen)
                osCeil > 0L -> maxOf(measuredDevOn + recDevOn, osCeil).coerceIn(0L, hLen)
                measuredDevOn > 0L || recDevOn > 0L -> (measuredDevOn + recDevOn).coerceIn(0L, hLen)
                else -> hLen
            }
            val maxAllowedRecovered = (effectiveFullScreenOn - measuredAppSum)
                .coerceIn(0L, (hLen - measuredAppSum).coerceAtLeast(0L))
            if (maxAllowedRecovered < MIN_RECOVERED_GAP_MS) continue

            val rawDurations = pkgMap.mapValues { it.value.ms }
            val scaled = ScreenTimeReconciler.scaleAppsDownToScreenOn(rawDurations, maxAllowedRecovered)

            for ((pkg, finalMs) in scaled.appDurationsMs) {
                if (finalMs < MIN_RECOVERED_GAP_MS) continue
                val acc = pkgMap[pkg] ?: continue
                val mergedPkgSpans = TimeIntervalUtils.mergeSpans(acc.spans)
                    .filter { it.durationMs >= MIN_RECOVERED_GAP_MS }
                if (mergedPkgSpans.isNotEmpty()) {
                    appSpansOut[pkg to hourStart] = mergedPkgSpans
                }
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
                        sessionCount = acc.sessions.coerceAtLeast(1),
                        measurementQuality = MeasurementQuality.RECOVERED,
                        updatedAtMs = nowMs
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
                    quality = MeasurementQuality.RECOVERED,
                    updatedAtMs = nowMs,
                    osScreenOnMs = osCeiling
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
            appSpansByKey = appSpansOut,
            screenOnSpansByHour = missingScreenOnSpansByHour.mapValues { TimeIntervalUtils.mergeSpans(it.value) },
            screenOffSpansByHour = missingScreenOffSpansByHour.mapValues { TimeIntervalUtils.mergeSpans(it.value) },
            durationOnlyHours = durationOnlyHours
        )
    }

    /**
     * Pure incremental reconciliation merging freshly scanned OS gaps with BOTH:
     * 1) measured hourly aggregates (measured always wins; never double-counts), and
     * 2) permanently stored recovered hourly aggregations (never wiped when OS buffers expire).
     *
     * Rules:
     * - Uses per-hour union semantics (`max(existing, fresh)`) so re-scanning the same gap is
     *   100% idempotent and never double-counts already-recovered minutes.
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
        authoritativeFreshHours: Set<Long> = emptySet(),
        existingAppSpans: Map<Pair<String, Long>, List<TimeSpan>> = emptyMap(),
        existingScreenOnSpans: Map<Long, List<TimeSpan>> = emptyMap(),
        existingScreenOffSpans: Map<Long, List<TimeSpan>> = emptyMap(),
        measuredAppSpansByHour: Map<Long, List<TimeSpan>> = emptyMap(),
        measuredScreenOnSpansByHour: Map<Long, List<TimeSpan>> = emptyMap(),
        durationOnlyMeasuredHours: Set<Long> = emptySet()
    ): MergedRecoveryResult {
        val freshAppsByHour = fresh.hourlyAppRows.groupBy { it.hourStartEpoch }
        val existingAppsByHour = existingApps.groupBy { it.hourStartEpoch }
        val freshDevByHour = fresh.hourlyDeviceRows.associateBy { it.hourStartEpoch }
        val existingDevByHour = existingDevices.associateBy { it.hourStartEpoch }

        val allHours = (freshAppsByHour.keys + existingAppsByHour.keys +
            freshDevByHour.keys + existingDevByHour.keys +
            existingScreenOnSpans.keys + fresh.screenOnSpansByHour.keys).sorted()

        val appUpserts = mutableListOf<RecoveredHourlyAppScreenEntity>()
        val appIdsToDelete = mutableListOf<Long>()
        val devUpserts = mutableListOf<RecoveredHourlyDeviceScreenEntity>()
        val devHoursToDelete = mutableListOf<Long>()
        val appCovUpserts = mutableListOf<RecoveredAppCoverageHourEntity>()
        val appCovDeletes = mutableListOf<Pair<String, Long>>()
        val devCovUpserts = mutableListOf<RecoveredCoverageHourEntity>()
        val devCovDeletes = mutableListOf<Long>()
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
            val measuredAppSpans = measuredAppSpansByHour[h].orEmpty()
            val measuredScrSpans = measuredScreenOnSpansByHour[h].orEmpty()
            val isAuthoritativeHour = h in authoritativeFreshHours

            val existingDev = existingDevByHour[h]
            val freshDev = freshDevByHour[h]
            val existingHourApps = existingAppsByHour[h].orEmpty().associateBy { it.packageName }
            val freshHourApps = freshAppsByHour[h].orEmpty().associateBy { it.packageName }

            // Sealed device hours are permanently immutable.
            val devIsSealed = existingDev?.isSealed == true

            val hasCompleteMeasuredIntervals = ScreenTimeReconciler.hasCompleteMeasuredCoverage(
                measuredOnMs = measuredOn,
                measuredSpans = measuredScrSpans,
                isDurationOnly = h in durationOnlyMeasuredHours || h in fresh.durationOnlyHours
            )

            val exScrOnSpans = existingScreenOnSpans[h].orEmpty()
            val frScrOnSpans = fresh.screenOnSpansByHour[h].orEmpty()
            val hasScrOnIntervals = exScrOnSpans.isNotEmpty() || frScrOnSpans.isNotEmpty()
            val mergedScrOnSpans = if (hasScrOnIntervals) {
                val baseUnion = if (isAuthoritativeHour && frScrOnSpans.isNotEmpty() && exScrOnSpans.isEmpty()) {
                    TimeIntervalUtils.mergeSpans(frScrOnSpans)
                } else {
                    TimeIntervalUtils.mergeSpans(exScrOnSpans + frScrOnSpans)
                }
                if (measuredScrSpans.isNotEmpty()) {
                    TimeIntervalUtils.subtractSpansFromList(baseUnion, measuredScrSpans)
                        .filter { it.durationMs >= MIN_RECOVERED_GAP_MS }
                } else {
                    baseUnion.filter { it.durationMs >= MIN_RECOVERED_GAP_MS }
                }
            } else emptyList()

            val exScrOffSpans = existingScreenOffSpans[h].orEmpty()
            val frScrOffSpans = fresh.screenOffSpansByHour[h].orEmpty()
            val hasScrOffIntervals = exScrOffSpans.isNotEmpty() || frScrOffSpans.isNotEmpty()
            val mergedScrOffSpans = if (hasScrOffIntervals) {
                TimeIntervalUtils.mergeSpans(exScrOffSpans + frScrOffSpans)
                    .filter { it.durationMs >= MIN_RECOVERED_GAP_MS }
            } else emptyList()

            val mergedOsCeiling = if (!hasCompleteMeasuredIntervals) {
                // Missing, duration-only, or partial measured interval coverage:
                // NEVER compute |mergedScrOnSpans| + measuredOn (that causes OS + measured double-counting!).
                // Use strictly conservative OS duration floor = max(OS evidence) clamped to hour length.
                val spanDur = if (hasScrOnIntervals) TimeIntervalUtils.totalDurationMs(mergedScrOnSpans) else 0L
                val knownOsCeil = maxOf(
                    if (isAuthoritativeHour) 0L else (existingDev?.osScreenOnMs ?: 0L),
                    freshDev?.osScreenOnMs ?: 0L
                ).coerceAtMost(hLen)
                if (knownOsCeil > 0L) knownOsCeil else spanDur.coerceAtMost(hLen)
            } else if (isAuthoritativeHour) {
                maxOf(freshDev?.osScreenOnMs ?: 0L, TimeIntervalUtils.totalDurationMs(mergedScrOnSpans) + measuredOn)
                    .coerceAtMost(hLen)
            } else if (hasScrOnIntervals) {
                maxOf(
                    existingDev?.osScreenOnMs ?: 0L,
                    freshDev?.osScreenOnMs ?: 0L,
                    TimeIntervalUtils.totalDurationMs(mergedScrOnSpans) + measuredOn
                ).coerceAtMost(hLen)
            } else {
                maxOf(existingDev?.osScreenOnMs ?: 0L, freshDev?.osScreenOnMs ?: 0L)
                    .coerceAtMost(hLen)
            }
            val rawRecOn = when {
                !hasCompleteMeasuredIntervals && mergedOsCeiling > 0L ->
                    (maxOf(measuredOn, mergedOsCeiling) - measuredOn).coerceAtLeast(0L)
                !hasCompleteMeasuredIntervals && isAuthoritativeHour ->
                    freshDev?.screenOnMs ?: 0L
                !hasCompleteMeasuredIntervals ->
                    maxOf(existingDev?.screenOnMs ?: 0L, freshDev?.screenOnMs ?: 0L)
                hasScrOnIntervals -> TimeIntervalUtils.totalDurationMs(mergedScrOnSpans)
                isAuthoritativeHour -> freshDev?.screenOnMs ?: 0L
                else -> maxOf(existingDev?.screenOnMs ?: 0L, freshDev?.screenOnMs ?: 0L)
            }
            val osCapRemaining = if ((isAuthoritativeHour || !hasCompleteMeasuredIntervals) && mergedOsCeiling > 0L) {
                (mergedOsCeiling - measuredOn).coerceAtLeast(0L)
            } else {
                (hLen - measuredOn).coerceAtLeast(0L)
            }
            val clampedRecOn = rawRecOn.coerceIn(0L, osCapRemaining)
            val rawRecOff = when {
                hasScrOffIntervals && !isAuthoritativeHour -> TimeIntervalUtils.totalDurationMs(mergedScrOffSpans)
                isAuthoritativeHour -> freshDev?.screenOffMs ?: 0L
                else -> maxOf(existingDev?.screenOffMs ?: 0L, freshDev?.screenOffMs ?: 0L)
            }
            val clampedRecOff = rawRecOff.coerceIn(0L, (hLen - measuredOn - measuredOff - clampedRecOn).coerceAtLeast(0L))

            val allPkgs = (existingHourApps.keys + freshHourApps.keys).sorted()
            val mergedRawDurations = mutableMapOf<String, Long>()
            val mergedSessions = mutableMapOf<String, Int>()
            val mergedAppSpansMap = mutableMapOf<String, List<TimeSpan>>()
            val metaByPkg = mutableMapOf<String, RecoveredHourlyAppScreenEntity>()
            for (pkg in allPkgs) {
                val ex = existingHourApps[pkg]
                val fr = freshHourApps[pkg]
                // Never modify or delete sealed recovered app rows
                if (ex?.isSealed == true) {
                    if (!InputMethodFilter.isInvalidRecoveredForegroundPackage(pkg)) {
                        mergedRawDurations[pkg] = ex.totalForegroundMs
                        mergedSessions[pkg] = ex.sessionCount
                        metaByPkg[pkg] = ex
                    }
                    continue
                }
                val hasExNetBytes = ex != null && (
                    ex.wifiRxBytes != null || ex.wifiTxBytes != null ||
                        ex.mobileRxBytes != null || ex.mobileTxBytes != null
                    )
                // System UI / transient overlay packages must never carry recovered foreground time or sessions.
                if (InputMethodFilter.isInvalidRecoveredForegroundPackage(pkg)) {
                    if (hasExNetBytes) {
                        mergedRawDurations[pkg] = 0L
                        mergedSessions[pkg] = 0
                        metaByPkg[pkg] = ex
                        appCovDeletes.add(pkg to h)
                    } else if (ex != null && ex.id != 0L) {
                        appIdsToDelete.add(ex.id)
                        appCovDeletes.add(pkg to h)
                        touchedDates.add(ex.localDate)
                        updatedHours.add(h)
                    }
                    continue
                }
                val exSpans = existingAppSpans[pkg to h].orEmpty()
                val frSpans = fresh.appSpansByKey[pkg to h].orEmpty()
                val hasIntervalData = exSpans.isNotEmpty() || frSpans.isNotEmpty()
                val netPkgSpans = if (hasIntervalData) {
                    val unionSpans = TimeIntervalUtils.mergeSpans(exSpans + frSpans)
                    val afterMeasured = if (measuredAppSpans.isNotEmpty()) {
                        TimeIntervalUtils.subtractSpansFromList(unionSpans, measuredAppSpans)
                    } else unionSpans
                    afterMeasured.filter { it.durationMs >= MIN_RECOVERED_GAP_MS }
                } else emptyList()

                val dur = when {
                    hasIntervalData -> TimeIntervalUtils.totalDurationMs(netPkgSpans)
                    isAuthoritativeHour -> fr?.totalForegroundMs ?: 0L
                    else -> maxOf(ex?.totalForegroundMs ?: 0L, fr?.totalForegroundMs ?: 0L)
                }

                if (dur >= MIN_RECOVERED_GAP_MS) {
                    mergedRawDurations[pkg] = dur
                    if (hasIntervalData) {
                        mergedAppSpansMap[pkg] = netPkgSpans
                        mergedSessions[pkg] = maxOf(
                            netPkgSpans.size,
                            if (exSpans.isEmpty()) ex?.sessionCount ?: 0 else 0,
                            if (frSpans.isEmpty()) fr?.sessionCount ?: 0 else 0
                        ).coerceAtLeast(1)
                    } else {
                        mergedSessions[pkg] = if (isAuthoritativeHour) {
                            (fr?.sessionCount ?: 1).coerceAtLeast(1)
                        } else {
                            maxOf(ex?.sessionCount ?: 0, fr?.sessionCount ?: 0).coerceAtLeast(1)
                        }
                    }
                    metaByPkg[pkg] = fr ?: ex!!
                } else if (hasExNetBytes) {
                    // Preserve background-only app rows carrying real recovered OS network bytes
                    mergedRawDurations[pkg] = 0L
                    mergedSessions[pkg] = 0
                    metaByPkg[pkg] = ex
                    if (hasIntervalData) appCovDeletes.add(pkg to h)
                } else if (ex != null && ex.id != 0L) {
                    appIdsToDelete.add(ex.id)
                    appCovDeletes.add(pkg to h)
                    touchedDates.add(ex.localDate)
                    updatedHours.add(h)
                }
            }

            // Reconcile per-app recovered durations strictly against verified device screen-on ceiling.
            // Never expand the screen-on budget by summing measured + recovered app totals (prevents overlap inflation).
            val hasDistinctExistingOsCeiling = existingDev != null &&
                existingDev.osScreenOnMs > 0L &&
                existingDev.osScreenOnMs > existingDev.screenOnMs
            val isPartialEvictedFreshOnly = !isAuthoritativeHour && existingDev == null && exScrOnSpans.isEmpty()
            val hasDeviceBudget = mergedOsCeiling > 0L ||
                measuredOn > 0L ||
                clampedRecOn > 0L ||
                (!isAuthoritativeHour && existingDev != null && existingDev.screenOnMs > 0L)
            val effectiveFullScreenOn = when {
                !hasCompleteMeasuredIntervals && mergedOsCeiling > 0L ->
                    maxOf(measuredOn, mergedOsCeiling).coerceIn(0L, hLen)
                isAuthoritativeHour && mergedOsCeiling > 0L -> maxOf(measuredOn, mergedOsCeiling).coerceIn(0L, hLen)
                isPartialEvictedFreshOnly -> hLen
                hasDistinctExistingOsCeiling && existingDev.osScreenOnMs > measuredOn ->
                    maxOf(measuredOn, mergedOsCeiling).coerceIn(0L, hLen)
                hasScrOnIntervals && mergedOsCeiling > 0L ->
                    maxOf(measuredOn + clampedRecOn, mergedOsCeiling).coerceIn(0L, hLen)
                hasDeviceBudget -> (measuredOn + clampedRecOn).coerceIn(0L, hLen)
                else -> hLen
            }
            val maxAllowedAppRec = (effectiveFullScreenOn - measuredAppSum)
                .coerceIn(0L, (hLen - measuredAppSum).coerceAtLeast(0L))
            val fgOnlyDurations = mergedRawDurations.filterValues { it >= MIN_RECOVERED_GAP_MS }
            val mergedAppSum = fgOnlyDurations.values.sum()
            val scaledApps = if (mergedAppSum <= maxAllowedAppRec) {
                ReconciledAppHourResult(
                    finalScreenOnMs = maxAllowedAppRec,
                    appDurationsMs = fgOnlyDurations,
                    unattributedMs = (maxAllowedAppRec - mergedAppSum).coerceAtLeast(0L)
                )
            } else {
                ScreenTimeReconciler.scaleAppsDownToScreenOn(fgOnlyDurations, maxAllowedAppRec)
            }

            var hourAppTotal = 0L
            for (pkg in allPkgs) {
                val ex = existingHourApps[pkg]
                if (ex?.isSealed == true) {
                    hourAppTotal += ex.totalForegroundMs
                    totalAppMs += ex.totalForegroundMs
                    continue
                }
                val hasExNetBytes = ex != null && (
                    ex.wifiRxBytes != null || ex.wifiTxBytes != null ||
                        ex.mobileRxBytes != null || ex.mobileTxBytes != null
                    )
                val finalMs = scaledApps.appDurationsMs[pkg] ?: 0L
                if (finalMs < MIN_RECOVERED_GAP_MS && !hasExNetBytes) {
                    if (ex != null && ex.id != 0L) {
                        appIdsToDelete.add(ex.id)
                        appCovDeletes.add(pkg to h)
                        touchedDates.add(ex.localDate)
                        updatedHours.add(h)
                    }
                    continue
                }
                val meta = metaByPkg[pkg] ?: continue
                val sess = if (finalMs >= MIN_RECOVERED_GAP_MS) (mergedSessions[pkg] ?: 1) else 0
                hourAppTotal += finalMs
                totalAppMs += finalMs

                val prevMs = ex?.totalForegroundMs ?: 0L
                if (finalMs > prevMs) {
                    addedAppMs += (finalMs - prevMs)
                }

                // Persist merged compact interval offsets for future interval-union runs
                val netPkgSpans = mergedAppSpansMap[pkg].orEmpty()
                if (netPkgSpans.isNotEmpty() && finalMs >= MIN_RECOVERED_GAP_MS) {
                    val encoded = TimeIntervalUtils.mergeEncodedHourOffsets(h, "", netPkgSpans)
                    appCovUpserts.add(
                        RecoveredAppCoverageHourEntity(
                            packageName = pkg,
                            hourStartEpoch = h,
                            localDate = meta.localDate,
                            recoveredIntervalsCompact = encoded,
                            updatedAtMs = nowMs
                        )
                    )
                }

                if (ex == null || ex.totalForegroundMs != finalMs || ex.sessionCount != sess) {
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
                            onBatteryForegroundMs = ex?.onBatteryForegroundMs?.coerceAtMost(finalMs) ?: 0L,
                            chargingForegroundMs = ex?.chargingForegroundMs?.coerceAtMost(finalMs) ?: 0L,
                            sessionCount = sess,
                            launchCount = ex?.launchCount ?: 0,
                            attributedMah = ex?.attributedMah,
                            attributedEnergyJ = ex?.attributedEnergyJ,
                            wifiRxBytes = ex?.wifiRxBytes,
                            wifiTxBytes = ex?.wifiTxBytes,
                            mobileRxBytes = ex?.mobileRxBytes,
                            mobileTxBytes = ex?.mobileTxBytes,
                            measurementQuality = ex?.measurementQuality ?: MeasurementQuality.RECOVERED,
                            isSealed = false,
                            confidence = ex?.confidence ?: 0.0,
                            sourceTier = ex?.sourceTier ?: EstimationSourceTiers.RECOVERY_MODEL,
                            updatedAtMs = nowMs
                        )
                    )
                    touchedDates.add(meta.localDate)
                    updatedHours.add(h)
                }
            }

            if (devIsSealed) {
                totalDevMs += existingDev!!.screenOnMs
                continue
            }

            val hasExDevNetBytes = existingDev != null && (
                existingDev.wifiRxBytes != null || existingDev.wifiTxBytes != null ||
                    existingDev.mobileRxBytes != null || existingDev.mobileTxBytes != null
                )
            val effectiveRecOn = if (sawDeviceScreenEvents) {
                clampedRecOn
            } else {
                maxOf(clampedRecOn, hourAppTotal).coerceIn(0L, (hLen - measuredOn).coerceAtLeast(0L))
            }
            val effectiveRecOff = clampedRecOff.coerceIn(0L, (hLen - measuredOn - measuredOff - effectiveRecOn).coerceAtLeast(0L))
            val devMeta = freshDev ?: existingDev

            if (effectiveRecOn < MIN_RECOVERED_GAP_MS &&
                effectiveRecOff < MIN_RECOVERED_GAP_MS &&
                mergedOsCeiling < MIN_RECOVERED_GAP_MS &&
                !hasExDevNetBytes
            ) {
                if (existingDev != null) {
                    devHoursToDelete.add(h)
                    devCovDeletes.add(h)
                    touchedDates.add(existingDev.localDate)
                    updatedHours.add(h)
                }
            } else if (devMeta != null) {
                totalDevMs += effectiveRecOn
                val prevDevOn = existingDev?.screenOnMs ?: 0L
                if (effectiveRecOn > prevDevOn) {
                    addedDevMs += (effectiveRecOn - prevDevOn)
                }
                // Persist recovered interval spans only when measured coverage was complete (never fabricate disjoint spans).
                val persistScrOnSpans = if (hasCompleteMeasuredIntervals) mergedScrOnSpans else emptyList()
                if (persistScrOnSpans.isNotEmpty() || mergedScrOffSpans.isNotEmpty()) {
                    devCovUpserts.add(
                        RecoveredCoverageHourEntity(
                            hourStartEpoch = h,
                            localDate = devMeta.localDate,
                            recoveredScreenIntervalsCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h, "", persistScrOnSpans),
                            recoveredScreenOffIntervalsCompact = TimeIntervalUtils.mergeEncodedHourOffsets(h, "", mergedScrOffSpans),
                            updatedAtMs = nowMs
                        )
                    )
                }
                if (existingDev == null ||
                    existingDev.screenOnMs != effectiveRecOn ||
                    existingDev.screenOffMs != effectiveRecOff ||
                    existingDev.osScreenOnMs != mergedOsCeiling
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
                            quality = existingDev?.quality ?: MeasurementQuality.RECOVERED,
                            isSealed = false,
                            osScreenOnMs = mergedOsCeiling,
                            confidence = existingDev?.confidence ?: 0.0,
                            updatedAtMs = nowMs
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
            hoursUpdatedCount = updatedHours.size,
            appCoverageToUpsert = appCovUpserts,
            appCoverageKeysToDelete = appCovDeletes,
            deviceCoverageToUpsert = devCovUpserts,
            deviceCoverageHoursToDelete = devCovDeletes
        )
    }

    /** Dedicated fallback category for verified screen-on time that lacks both measured & OS app events. */
    const val UNATTRIBUTED_SCREEN_ON_PKG = InputMethodFilter.UNATTRIBUTED_SCREEN_ON_PACKAGE

    /**
     * Previously synthesized fallback `system.unknown` rows for residual screen-on gaps.
     * That synthetic package is never measured in foreground app tracking, so recovery no longer
     * creates `system.unknown` rows and cleans up any unsealed legacy `system.unknown` rows.
     * Sealed (>10d) rows are never modified or deleted.
     */
    fun attributeResidualScreenOnGaps(
        merged: MergedRecoveryResult,
        existingApps: List<RecoveredHourlyAppScreenEntity>,
        existingDevices: List<RecoveredHourlyDeviceScreenEntity>,
        measuredAppHours: Map<Long, Long>,
        measuredDeviceScreenOnHours: Map<Long, Long>,
        sealedUntilMs: Long,
        nowMs: Long
    ): MergedRecoveryResult {
        val cleanedUpserts = merged.appRowsToUpsert.filterNot { row ->
            row.packageName == UNATTRIBUTED_SCREEN_ON_PKG &&
                !row.isSealed &&
                (sealedUntilMs <= 0L || row.hourStartEpoch >= sealedUntilMs)
        }
        val legacyUnknownIdsToDelete = existingApps.filter { row ->
            row.id != 0L &&
                row.packageName == UNATTRIBUTED_SCREEN_ON_PKG &&
                !row.isSealed &&
                (sealedUntilMs <= 0L || row.hourStartEpoch >= sealedUntilMs)
        }.map { it.id }

        if (cleanedUpserts.size == merged.appRowsToUpsert.size && legacyUnknownIdsToDelete.isEmpty()) {
            return merged
        }
        val removedUpserts = merged.appRowsToUpsert.filter { row ->
            row.packageName == UNATTRIBUTED_SCREEN_ON_PKG &&
                !row.isSealed &&
                (sealedUntilMs <= 0L || row.hourStartEpoch >= sealedUntilMs)
        }
        val removedUpsertIds = removedUpserts.mapNotNull { it.id.takeIf { id -> id != 0L } }.toSet()
        val extraDeletedMs = existingApps
            .filter { it.id in legacyUnknownIdsToDelete && it.id !in removedUpsertIds }
            .sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
        val removedUpsertMs = removedUpserts.sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
        val combinedDeleteIds = (merged.appIdsToDelete + legacyUnknownIdsToDelete).distinct()
        val extraTouchedDates = existingApps
            .filter { it.id in legacyUnknownIdsToDelete }
            .map { it.localDate }
            .toSet()

        return merged.copy(
            appRowsToUpsert = cleanedUpserts,
            appIdsToDelete = combinedDeleteIds,
            touchedDates = merged.touchedDates + extraTouchedDates,
            totalStoredAppMs = (merged.totalStoredAppMs - extraDeletedMs - removedUpsertMs).coerceAtLeast(0L),
            hoursUpdatedCount = merged.hoursUpdatedCount + extraTouchedDates.size
        )
    }
}

/**
 * Coordinates automatic & manual screen-time recovery from Android UsageStatsManager.queryEvents().
 * - Runs strictly under [aggregationEngine.withAggregationLock].
 * - Never holds SupremeMonitoringService's stateMutex.
 * - Writes exclusively to the recovered (H) columns inside the unified hourly_app_aggregates and
 *   hourly_device_aggregates tables (never mutating measured M columns).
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
                .filter { !InputMethodFilter.isInvalidRecoveredForegroundPackage(it.packageName) }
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
        nowMs: Long = System.currentTimeMillis(),
        windowStartOverrideMs: Long? = null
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
            val baseWindowStart = windowStartOverrideMs?.coerceAtLeast(0L)
                ?: (nowMs - lookbackMs).coerceAtLeast(0L)
            val windowStart = if (settings.includePreInstallHistory) {
                baseWindowStart
            } else {
                maxOf(installMs, baseWindowStart)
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

                    // Existing permanently stored recovered hourly aggregations & compact interval coverage
                    val existingRecApps = recDao.getRecoveredHourlyAppsInEpochRangeSync(startHour, endHour)
                    val existingRecDevs = recDao.getRecoveredHourlyDeviceInEpochRangeSync(startHour, endHour)
                    val existingDevCov = recDao.getRecoveredCoverageHoursInEpochRange(startHour, endHour)
                    val existingAppCov = recDao.getRecoveredAppCoverageInEpochRange(startHour, endHour)
                    val existingScreenOnSpansMap = existingDevCov.associate { row ->
                        row.hourStartEpoch to TimeIntervalUtils.decodeRelativeOffsets(row.hourStartEpoch, row.recoveredScreenIntervalsCompact)
                    }
                    val existingScreenOffSpansMap = existingDevCov.associate { row ->
                        row.hourStartEpoch to TimeIntervalUtils.decodeRelativeOffsets(row.hourStartEpoch, row.recoveredScreenOffIntervalsCompact)
                    }
                    val existingAppSpansMap = existingAppCov.associate { row ->
                        (row.packageName to row.hourStartEpoch) to TimeIntervalUtils.decodeRelativeOffsets(row.hourStartEpoch, row.recoveredIntervalsCompact)
                    }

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

                    val measuredAppSpansUnion = (ledgerMap.keys + rawAppSpans.keys).associateWith { h ->
                        val fromLedger = ledgerMap[h]?.let {
                            TimeIntervalUtils.decodeRelativeOffsets(h, it.measuredAppIntervalsCompact)
                        }.orEmpty()
                        TimeIntervalUtils.mergeSpans(fromLedger + rawAppSpans[h].orEmpty())
                    }
                    val measuredScreenSpansUnion = (ledgerMap.keys + rawScreenOnSpans.keys).associateWith { h ->
                        val fromLedger = ledgerMap[h]?.let {
                            TimeIntervalUtils.decodeRelativeOffsets(h, it.measuredScreenIntervalsCompact)
                        }.orEmpty()
                        TimeIntervalUtils.mergeSpans(fromLedger + rawScreenOnSpans[h].orEmpty())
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
                            nowMs = nowMs
                        )
                    )

                    // 2) Reconcile with permanently stored recovered hourly aggregations using true interval union
                    val earliestAvailable = timeline.earliestEventMs
                    val authoritativeHours = if (earliestAvailable != null) {
                        computed.touchedHourStarts.filter { h -> earliestAvailable <= h }.toSet()
                    } else {
                        emptySet()
                    }
                    // Identify measured hours with missing, duration-only, or partial interval coverage
                    val durationOnlyMeasuredHours = buildSet {
                        for (h in (measuredDevOnMap.keys + ledgerMap.keys)) {
                            val mOn = measuredDevOnMap[h] ?: 0L
                            val ledger = ledgerMap[h]
                            val mSpans = measuredScreenSpansUnion[h].orEmpty()
                            if (mOn > 0L && !ScreenTimeReconciler.hasCompleteMeasuredCoverage(
                                    measuredOnMs = mOn,
                                    measuredSpans = mSpans,
                                    isDurationOnly = ledger?.durationOnly == true
                                )
                            ) {
                                add(h)
                            }
                        }
                    }

                    val reconciledRaw = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
                        fresh = computed,
                        existingApps = existingRecApps,
                        existingDevices = existingRecDevs,
                        measuredAppHours = measuredAppMap,
                        measuredDeviceScreenOnHours = measuredDevOnMap,
                        measuredDeviceScreenOffHours = measuredDevOffMap,
                        sawDeviceScreenEvents = timeline.sawDeviceScreenEvents,
                        nowMs = nowMs,
                        authoritativeFreshHours = authoritativeHours,
                        existingAppSpans = existingAppSpansMap,
                        existingScreenOnSpans = existingScreenOnSpansMap,
                        existingScreenOffSpans = existingScreenOffSpansMap,
                        measuredAppSpansByHour = measuredAppSpansUnion,
                        measuredScreenOnSpansByHour = measuredScreenSpansUnion,
                        durationOnlyMeasuredHours = durationOnlyMeasuredHours
                    )

                    val tenDayCutoffMs = TimeAndFormatUtils.startOfLocalDay(
                        nowMs - AggregationAndCleanupEngine.RAW_SESSION_RETENTION_MS
                    )
                    val sealedUntilMs = maxOf(settings.sealedUntilEpochMs, tenDayCutoffMs)
                    val effectiveWriteFloorMs = if (windowStartOverrideMs != null) {
                        maxOf(sealedUntilMs, windowStartOverrideMs)
                    } else sealedUntilMs
                    val reconciled = ScreenTimeRecoveryCalculator.attributeResidualScreenOnGaps(
                        merged = reconciledRaw,
                        existingApps = existingRecApps,
                        existingDevices = existingRecDevs,
                        measuredAppHours = measuredAppMap,
                        measuredDeviceScreenOnHours = measuredDevOnMap,
                        sealedUntilMs = effectiveWriteFloorMs,
                        nowMs = nowMs
                    )
                    val writeDateBoundary = if (effectiveWriteFloorMs > 0L) {
                        TimeAndFormatUtils.formatLocalDate(effectiveWriteFloorMs)
                    } else null

                    // Persist only changed/new UNSEALED hourly rows inside the allowed write window; never modify sealed or older rows.
                    val appIdsToDeleteUnsealed = if (effectiveWriteFloorMs > 0L) {
                        val protectedAppIds = existingRecApps.filter { it.hourStartEpoch < effectiveWriteFloorMs || it.isSealed }.map { it.id }.toSet()
                        reconciled.appIdsToDelete.filter { it !in protectedAppIds }
                    } else reconciled.appIdsToDelete
                    val devHoursToDeleteUnsealed = if (effectiveWriteFloorMs > 0L) {
                        val sealedDevHours = existingRecDevs.filter { it.isSealed }.map { it.hourStartEpoch }.toSet()
                        reconciled.deviceHoursToDelete.filter { it >= effectiveWriteFloorMs && it !in sealedDevHours }
                    } else reconciled.deviceHoursToDelete
                    val appRowsToUpsertUnsealed = if (effectiveWriteFloorMs > 0L) {
                        reconciled.appRowsToUpsert.filter { it.hourStartEpoch >= effectiveWriteFloorMs }
                    } else reconciled.appRowsToUpsert
                    val devRowsToUpsertUnsealed = if (effectiveWriteFloorMs > 0L) {
                        reconciled.deviceRowsToUpsert.filter { it.hourStartEpoch >= effectiveWriteFloorMs }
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

                    // Persist recovered interval coverage ledger (unsealed hours within write window only)
                    val appCovToUpsertUnsealed = reconciled.appCoverageToUpsert.filter { effectiveWriteFloorMs <= 0L || it.hourStartEpoch >= effectiveWriteFloorMs }
                    val appCovToDeleteUnsealed = reconciled.appCoverageKeysToDelete.filter { effectiveWriteFloorMs <= 0L || it.second >= effectiveWriteFloorMs }
                    val devCovToUpsertUnsealed = reconciled.deviceCoverageToUpsert.filter { effectiveWriteFloorMs <= 0L || it.hourStartEpoch >= effectiveWriteFloorMs }
                    val devCovToDeleteUnsealed = reconciled.deviceCoverageHoursToDelete.filter { effectiveWriteFloorMs <= 0L || it >= effectiveWriteFloorMs }
                    if (appCovToDeleteUnsealed.isNotEmpty()) {
                        for ((pkg, h) in appCovToDeleteUnsealed) recDao.deleteRecoveredAppCoverage(pkg, h)
                    }
                    if (appCovToUpsertUnsealed.isNotEmpty()) {
                        recDao.upsertRecoveredAppCoverage(appCovToUpsertUnsealed)
                    }
                    if (devCovToDeleteUnsealed.isNotEmpty()) {
                        for (h in devCovToDeleteUnsealed) recDao.deleteRecoveredCoverageHour(h)
                    }
                    if (devCovToUpsertUnsealed.isNotEmpty()) {
                        recDao.upsertRecoveredCoverageHours(devCovToUpsertUnsealed)
                    }

                    // Rebuild permanent recovered_daily_screen rows for all unsealed affected dates within write window
                    val allAffectedDates = (reconciled.touchedDates + computed.touchedDates)
                        .filter { writeDateBoundary == null || it >= writeDateBoundary }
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
