package com.example.domain

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToLong

/**
 * Pure Kotlin single source of truth for screen-time reconciliation and invariants.
 * Zero Android dependencies so every invariant is 100% JVM-testable.
 *
 * Enforced invariants:
 * - I1. Per hour: sum(app foreground) <= screenOn <= hourLengthMs (DST-aware).
 * - I2. Per day: sum(app) + unattributed == screenOn <= dayLengthMs (<= 24h normal, 23h/25h DST).
 * - I3. Screen-on is the single source of truth; apps are only clipped or scaled DOWN.
 * - I4. At any instant at most one app owns the foreground time (non-overlapping spans).
 * - I5. Recovered time covers only real gaps; never re-counts measured minutes.
 * - I6. Idempotent & self-healing: read-time Full recomputes from stored OS ceiling + live measured rows.
 */
data class ReconciledHourScreen(
    val hourStartEpoch: Long,
    val hourLengthMs: Long,
    val measuredOnMs: Long,
    val osScreenOnMs: Long,
    val finalOnMs: Long,
    val recoveredOnMs: Long,
    val unattributedOnMs: Long,
    val hasKnownMeasuredIntervals: Boolean
)

data class ReconciledAppHourResult(
    val finalScreenOnMs: Long,
    val appDurationsMs: Map<String, Long>,
    val unattributedMs: Long
) {
    val totalAppMs: Long get() = appDurationsMs.values.sum()
}

data class DailyDiagnosticsSnapshot(
    val localDate: String,
    val measuredScreenOnMs: Long,
    val recoveredScreenOnMs: Long,
    val osCeilingMs: Long,
    val fullScreenOnMs: Long,
    val totalAppMs: Long,
    val unattributedMs: Long
)

data class RecoveryWindowBounds(
    val startDate: String,
    val endDate: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val effectiveStartEpochMs: Long,
    val effectiveStartDate: String
)

object ScreenTimeReconciler {
    const val ONE_HOUR_MS = 3_600_000L
    const val NORMAL_DAY_MS = 24L * ONE_HOUR_MS
    const val RECOVERY_REBUILD_WINDOW_DAYS = 9
    const val MEASURED_COVERAGE_TOLERANCE_MS = 5_000L

    /**
     * Single source of truth for the inclusive 9-calendar-day unsealed recovery/restore/rebuild window.
     * Example: if today is 2026-12-23, covers 2026-12-15..2026-12-23 (exactly 9 distinct local dates);
     * 2026-12-14 (the 10th day) is strictly before [RecoveryWindowBounds.startDate] and left untouched.
     */
    fun computeNineDayWindow(
        nowMs: Long,
        sealedUntilEpochMs: Long = 0L,
        tz: TimeZone = TimeZone.getDefault()
    ): RecoveryWindowBounds {
        val endDate = TimeAndFormatUtils.formatLocalDate(nowMs, tz)
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = TimeAndFormatUtils.parseLocalDateStartMs(endDate, tz)
        cal.add(Calendar.DAY_OF_MONTH, -(RECOVERY_REBUILD_WINDOW_DAYS - 1))
        val startEpochMs = cal.timeInMillis
        val startDate = TimeAndFormatUtils.formatLocalDate(startEpochMs, tz)
        val effectiveStartEpochMs = if (sealedUntilEpochMs > 0L) {
            maxOf(sealedUntilEpochMs, startEpochMs)
        } else {
            startEpochMs
        }
        val effectiveStartDate = TimeAndFormatUtils.formatLocalDate(effectiveStartEpochMs, tz)
        return RecoveryWindowBounds(
            startDate = startDate,
            endDate = endDate,
            startEpochMs = startEpochMs,
            endEpochMs = nowMs,
            effectiveStartEpochMs = effectiveStartEpochMs,
            effectiveStartDate = effectiveStartDate
        )
    }

    /**
     * Returns true ONLY when measured screen-on duration is fully backed by timestamped intervals
     * (not marked duration-only, non-empty spans, and covering at least measuredOnMs - tolerance).
     * When false, callers must NEVER treat missing spans as zero overlap or add OS + measured.
     */
    fun hasCompleteMeasuredCoverage(
        measuredOnMs: Long,
        measuredSpans: List<TimeSpan>,
        isDurationOnly: Boolean
    ): Boolean {
        if (measuredOnMs <= 0L) return true
        if (isDurationOnly || measuredSpans.isEmpty()) return false
        val coveredMs = TimeIntervalUtils.totalDurationMs(measuredSpans)
        return coveredMs + MEASURED_COVERAGE_TOLERANCE_MS >= measuredOnMs
    }

    /** DST-aware duration of the local clock hour starting at [hourStartEpoch]. */
    fun hourLengthMs(hourStartEpoch: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = hourStartEpoch
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis
        cal.add(Calendar.HOUR_OF_DAY, 1)
        val end = cal.timeInMillis
        return (end - start).coerceIn(ONE_HOUR_MS / 2L, ONE_HOUR_MS * 2L)
    }

    /** DST-aware duration of a local calendar day (23h spring-forward, 24h normal, 25h fall-back). */
    fun dayLengthMs(localDate: String, tz: TimeZone = TimeZone.getDefault()): Long {
        return try {
            val start = TimeAndFormatUtils.parseLocalDateStartMs(localDate, tz)
            val cal = Calendar.getInstance(tz)
            cal.timeInMillis = start
            cal.add(Calendar.DAY_OF_MONTH, 1)
            val end = cal.timeInMillis
            (end - start).coerceIn(22L * ONE_HOUR_MS, 26L * ONE_HOUR_MS)
        } catch (_: Exception) {
            NORMAL_DAY_MS
        }
    }

    /**
     * Reconciles a single hour's screen-on time against OS SCREEN_INTERACTIVE evidence.
     * - If measured intervals are known (ledger or retained raw, and not duration-only):
     *   finalOn = |measured UNION osOn|, clamped to [hourLengthMs].
     * - If measured intervals are unknown (legacy / duration-only hour):
     *   finalOn = max(measuredOn, osOn), clamped to [hourLengthMs]. NEVER adds.
     * - recovered = (finalOn - measuredOn).coerceAtLeast(0L).
     */
    fun reconcileHourScreenOn(
        hourStartEpoch: Long,
        measuredOnMs: Long,
        measuredSpans: List<TimeSpan>,
        osScreenOnSpans: List<TimeSpan>,
        hasKnownMeasuredIntervals: Boolean,
        osScreenOnDurationFallbackMs: Long = 0L,
        tz: TimeZone = TimeZone.getDefault()
    ): ReconciledHourScreen {
        val hLen = hourLengthMs(hourStartEpoch, tz)
        val hEnd = hourStartEpoch + hLen
        val hSpan = TimeSpan(hourStartEpoch, hEnd)

        val clippedOsSpans = TimeIntervalUtils.intersectSpan(hSpan, osScreenOnSpans)
        val osMs = if (clippedOsSpans.isNotEmpty()) {
            TimeIntervalUtils.totalDurationMs(clippedOsSpans)
        } else {
            osScreenOnDurationFallbackMs.coerceAtLeast(0L)
        }.coerceIn(0L, hLen)

        val clippedMeasuredSpans = TimeIntervalUtils.intersectSpan(hSpan, measuredSpans)
        val safeMeasuredMs = if (hasKnownMeasuredIntervals && clippedMeasuredSpans.isNotEmpty()) {
            maxOf(measuredOnMs.coerceAtLeast(0L), TimeIntervalUtils.totalDurationMs(clippedMeasuredSpans))
        } else {
            measuredOnMs.coerceAtLeast(0L)
        }.coerceIn(0L, hLen)

        val finalOn = if (hasKnownMeasuredIntervals && clippedMeasuredSpans.isNotEmpty() && clippedOsSpans.isNotEmpty()) {
            val unionMs = TimeIntervalUtils.totalDurationMs(clippedMeasuredSpans + clippedOsSpans)
            maxOf(safeMeasuredMs, unionMs).coerceIn(0L, hLen)
        } else {
            maxOf(safeMeasuredMs, osMs).coerceIn(0L, hLen)
        }

        val recovered = (finalOn - safeMeasuredMs).coerceAtLeast(0L)
        return ReconciledHourScreen(
            hourStartEpoch = hourStartEpoch,
            hourLengthMs = hLen,
            measuredOnMs = safeMeasuredMs,
            osScreenOnMs = osMs,
            finalOnMs = finalOn,
            recoveredOnMs = recovered,
            unattributedOnMs = finalOn,
            hasKnownMeasuredIntervals = hasKnownMeasuredIntervals
        )
    }

    /**
     * Read-time self-healing screen-on resolver for a single hour.
     * Uses the stored OS ceiling (`osScreenOnMs`) and the CURRENT measured hourly screen-on
     * so late measured data automatically shrinks `recovered` without ever growing the total.
     */
    fun resolveHourDisplayScreen(
        hourStartEpoch: Long,
        measuredOnMs: Long,
        storedRecoveredScreenOnMs: Long,
        storedOsScreenOnMs: Long,
        tz: TimeZone = TimeZone.getDefault()
    ): ProvenanceDuration {
        val hLen = hourLengthMs(hourStartEpoch, tz)
        val safeMeasured = measuredOnMs.coerceIn(0L, hLen)
        val osCeiling = storedOsScreenOnMs.coerceIn(0L, hLen)
        val finalOn = if (osCeiling > 0L) {
            maxOf(safeMeasured, osCeiling).coerceIn(0L, hLen)
        } else {
            // Backward compatibility for pre-v6 rows where osScreenOnMs == 0:
            // never exceed hour length, and treat stored recovered only inside remaining budget.
            (safeMeasured + storedRecoveredScreenOnMs.coerceAtLeast(0L)).coerceAtMost(hLen)
        }
        val recovered = (finalOn - safeMeasured).coerceAtLeast(0L)
        return ProvenanceDuration(
            measuredMs = safeMeasured,
            recoveredMs = recovered
        )
    }

    /**
     * Read-time self-healing screen-on resolver for an entire calendar day.
     * Sums reconciled per-hour records (clamped to DST-aware day length <= 24h on normal days).
     */
    fun resolveDayDisplayScreen(
        localDate: String,
        measuredHourlyByEpoch: Map<Long, Long>,
        recoveredHourlyByEpoch: Map<Long, Pair<Long, Long>>, // hourStart -> (screenOnMs, osScreenOnMs)
        fallbackMeasuredDailyMs: Long = 0L,
        fallbackRecoveredDailyMs: Long = 0L,
        tz: TimeZone = TimeZone.getDefault()
    ): ProvenanceDuration {
        val dLen = dayLengthMs(localDate, tz)
        val allHours = (measuredHourlyByEpoch.keys + recoveredHourlyByEpoch.keys)
        if (allHours.isEmpty()) {
            val safeM = fallbackMeasuredDailyMs.coerceIn(0L, dLen)
            val safeR = fallbackRecoveredDailyMs.coerceAtLeast(0L).coerceAtMost((dLen - safeM).coerceAtLeast(0L))
            return ProvenanceDuration(measuredMs = safeM, recoveredMs = safeR)
        }
        var sumMeasured = 0L
        var sumRecovered = 0L
        for (h in allHours) {
            val m = measuredHourlyByEpoch[h] ?: 0L
            val recPair = recoveredHourlyByEpoch[h]
            val resolved = resolveHourDisplayScreen(
                hourStartEpoch = h,
                measuredOnMs = m,
                storedRecoveredScreenOnMs = recPair?.first ?: 0L,
                storedOsScreenOnMs = recPair?.second ?: 0L,
                tz = tz
            )
            sumMeasured += resolved.measuredMs
            sumRecovered += resolved.recoveredMs
        }
        val clampedM = sumMeasured.coerceIn(0L, dLen)
        val clampedR = sumRecovered.coerceIn(0L, (dLen - clampedM).coerceAtLeast(0L))
        return ProvenanceDuration(measuredMs = clampedM, recoveredMs = clampedR)
    }

    /**
     * Ensures app durations strictly obey I1/I2/I3:
     * sum(appDurations) <= screenOnMs, and unattributed = screenOnMs - sum(appDurations).
     * Apps are only ever scaled DOWN proportionally; screen-on is NEVER raised.
     */
    fun scaleAppsDownToScreenOn(
        appDurationsMs: Map<String, Long>,
        screenOnMs: Long
    ): ReconciledAppHourResult {
        val safeScreenOn = screenOnMs.coerceAtLeast(0L)
        val cleaned = appDurationsMs.filterValues { it > 0L }
        if (cleaned.isEmpty() || safeScreenOn == 0L) {
            return ReconciledAppHourResult(
                finalScreenOnMs = safeScreenOn,
                appDurationsMs = if (safeScreenOn == 0L) emptyMap() else cleaned,
                unattributedMs = safeScreenOn
            )
        }
        val total = cleaned.values.sum()
        if (total <= safeScreenOn) {
            return ReconciledAppHourResult(
                finalScreenOnMs = safeScreenOn,
                appDurationsMs = cleaned,
                unattributedMs = (safeScreenOn - total).coerceAtLeast(0L)
            )
        }

        // Scale down using floor + largest-remainder distribution so sum <= safeScreenOn strictly
        val scale = safeScreenOn.toDouble() / total.toDouble()
        val entries = cleaned.entries.toList()
        val scaled = LinkedHashMap<String, Long>(entries.size)
        val remainders = ArrayList<Pair<String, Double>>(entries.size)
        var assigned = 0L
        for ((pkg, dur) in entries) {
            val exact = dur.toDouble() * scale
            val floored = exact.toLong().coerceAtLeast(0L)
            scaled[pkg] = floored
            assigned += floored
            remainders.add(pkg to (exact - floored))
        }
        var leftover = (safeScreenOn - assigned).coerceAtLeast(0L)
        if (leftover > 0L) {
            val sortedRem = remainders.sortedByDescending { it.second }
            for ((pkg, _) in sortedRem) {
                if (leftover <= 0L) break
                scaled[pkg] = (scaled[pkg] ?: 0L) + 1L
                leftover--
            }
        }
        val finalClean = scaled.filterValues { it > 0L }
        val finalSum = finalClean.values.sum()
        return ReconciledAppHourResult(
            finalScreenOnMs = safeScreenOn,
            appDurationsMs = finalClean,
            unattributedMs = (safeScreenOn - finalSum).coerceAtLeast(0L)
        )
    }

    /**
     * Clips non-overlapping app ownership spans to [screenOnSpans] so no app receives
     * time while the device screen was off, then returns exact per-app totals and unattributed time.
     */
    fun clipOwnerSpansToScreenOn(
        ownerSpans: List<Pair<String, TimeSpan>>,
        screenOnSpans: List<TimeSpan>
    ): ReconciledAppHourResult {
        val mergedScreen = TimeIntervalUtils.mergeSpans(screenOnSpans)
        val totalScreenMs = TimeIntervalUtils.totalDurationMs(mergedScreen)
        if (totalScreenMs <= 0L) {
            return ReconciledAppHourResult(0L, emptyMap(), 0L)
        }
        // First enforce strict single-owner non-overlapping spans (sorted by start, later start trims earlier end)
        val valid = ownerSpans.filter { it.second.endMs > it.second.startMs }
            .sortedBy { it.second.startMs }
        val disjoint = ArrayList<Pair<String, TimeSpan>>(valid.size)
        var cursorEnd = Long.MIN_VALUE
        for ((pkg, span) in valid) {
            if (span.endMs <= cursorEnd) continue
            val s = maxOf(span.startMs, cursorEnd)
            if (span.endMs > s) {
                disjoint.add(pkg to TimeSpan(s, span.endMs))
                cursorEnd = span.endMs
            }
        }
        // Intersect each disjoint owner span with screen-on spans
        val accum = LinkedHashMap<String, Long>()
        for ((pkg, span) in disjoint) {
            val clipped = TimeIntervalUtils.intersectSpan(span, mergedScreen)
            val dur = TimeIntervalUtils.totalDurationMs(clipped)
            if (dur > 0L) {
                accum[pkg] = (accum[pkg] ?: 0L) + dur
            }
        }
        return scaleAppsDownToScreenOn(accum, totalScreenMs)
    }

    /**
     * Builds a proportional scale-down for a list of numeric weights when `total > capMs`.
     */
    fun proportionalCapFactor(totalMs: Long, capMs: Long): Double {
        val safeCap = capMs.coerceAtLeast(0L)
        if (totalMs <= safeCap || totalMs <= 0L) return 1.0
        return safeCap.toDouble() / totalMs.toDouble()
    }

    /**
     * Helper to scale a list of integer durations down to fit [capMs] strictly.
     */
    fun capDurationsToTotal(values: List<Long>, capMs: Long): List<Long> {
        val safeCap = capMs.coerceAtLeast(0L)
        val total = values.sumOf { it.coerceAtLeast(0L) }
        if (total <= safeCap) return values.map { it.coerceAtLeast(0L) }
        if (safeCap == 0L) return List(values.size) { 0L }
        val scale = safeCap.toDouble() / total.toDouble()
        val out = LongArray(values.size)
        var sum = 0L
        for (i in values.indices) {
            val v = (values[i].coerceAtLeast(0L) * scale).roundToLong().coerceAtMost(safeCap - sum)
            out[i] = v.coerceAtLeast(0L)
            sum += out[i]
        }
        return out.toList()
    }

    /**
     * Derives average power in Watts from energy (Joules) and elapsed duration (ms):
     * `P = E / t`. Returns null when energy is unavailable/non-finite or duration <= 0.
     */
    fun computeAveragePowerW(energyJ: Double?, durationMs: Long): Double? {
        if (energyJ == null || !energyJ.isFinite() || energyJ < 0.0 || durationMs <= 0L) return null
        val seconds = durationMs.toDouble() / 1000.0
        if (seconds <= 0.0) return null
        return energyJ / seconds
    }
}
