package com.example.domain

import com.example.data.db.DailyAggregateEntity
import java.util.Calendar
import java.util.Locale

/**
 * Pure deterministic engine for:
 * 1. Exact billing-cycle windows anchored to [billingCycleStartDay] (1..28), never calendar month.
 * 2. Strict cycle-scoped mobile data totals (DB rows in [startDate..endDate] + non-double-counted live today).
 * 3. Relative mobile data warning milestones (e.g. every +100 MB used since baseline).
 * 4. Monitor Session History data-volume threshold filtering.
 */
object MobileDataCycleEngine {

    const val MIN_STEP_MB = 1
    const val MAX_STEP_MB = 102_400
    const val BYTES_PER_MB = 1_048_576L
    const val BYTES_PER_GB = 1_073_741_824L

    const val SIDE_LEFT = "LEFT"
    const val SIDE_RIGHT = "RIGHT"

    data class BillingCycleWindow(
        val startDay: Int,
        val startDate: String,
        val endDate: String,
        val nextCycleStartDate: String,
        val totalCycleDays: Int,
        val elapsedDays: Int,
        val remainingDays: Int
    )

    data class RelativeWarningEvaluation(
        val shouldTrigger: Boolean,
        val shouldPersistBaseline: Boolean,
        val nextBaselineBytes: Long,
        val nextCycleStartDate: String,
        val triggeredDeltaBytes: Long,
        val remainingBytes: Long
    )

    fun normalizeSide(side: String?): String =
        if (side.equals(SIDE_LEFT, ignoreCase = true)) SIDE_LEFT else SIDE_RIGHT

    /**
     * Resolves the exact current billing cycle anchored on [startDay] (1..28).
     * Example: If today is 2026-12-20 and startDay is 19 -> startDate=2026-12-19, next=2027-01-19,
     * totalCycleDays=31, elapsedDays=2, remainingDays=29.
     * Example: If today is 2026-12-10 and startDay is 19 -> startDate=2026-11-19, next=2026-12-19,
     * totalCycleDays=30, elapsedDays=22, remainingDays=8.
     */
    fun resolveBillingCycleWindow(
        startDay: Int,
        nowMs: Long = System.currentTimeMillis()
    ): BillingCycleWindow {
        val safeDay = startDay.coerceIn(1, 28)
        val todayCal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val todayDay = todayCal.get(Calendar.DAY_OF_MONTH)

        val startCal = (todayCal.clone() as Calendar).apply {
            if (todayDay < safeDay) {
                add(Calendar.MONTH, -1)
            }
            set(Calendar.DAY_OF_MONTH, safeDay.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH)))
        }
        val nextCal = (startCal.clone() as Calendar).apply {
            add(Calendar.MONTH, 1)
            set(Calendar.DAY_OF_MONTH, safeDay.coerceAtMost(getActualMaximum(Calendar.DAY_OF_MONTH)))
        }

        val startDate = formatCalendarDate(startCal)
        val endDate = formatCalendarDate(todayCal)
        val nextDate = formatCalendarDate(nextCal)

        val totalDays = calendarDaysBetween(startCal, nextCal).coerceAtLeast(1)
        val elapsedDays = (calendarDaysBetween(startCal, todayCal) + 1).coerceIn(1, totalDays)
        val remainingDays = (totalDays - elapsedDays).coerceAtLeast(0)

        return BillingCycleWindow(
            startDay = safeDay,
            startDate = startDate,
            endDate = endDate,
            nextCycleStartDate = nextDate,
            totalCycleDays = totalDays,
            elapsedDays = elapsedDays,
            remainingDays = remainingDays
        )
    }

    /**
     * Computes mobile bytes strictly from [cycle.startDate] through [cycle.endDate] (inclusive).
     * Never includes bytes from days prior to [cycle.startDate].
     * Uses `maxOf(todayDbMobile, liveTodayMobile)` for [todayDate] so real-time traffic is shown
     * immediately without double-counting already persisted today aggregates.
     */
    fun computeCycleMobileBytes(
        dailyRows: List<DailyAggregateEntity>,
        cycle: BillingCycleWindow,
        todayDate: String,
        liveTodayMobileBytes: Long?
    ): Long {
        var priorDaysTotal = 0L
        var todayDbTotal = 0L
        for (row in dailyRows) {
            if (row.localDate < cycle.startDate || row.localDate > cycle.endDate) continue
            val mob = (row.mobileRxBytes ?: 0L).coerceAtLeast(0L) +
                (row.mobileTxBytes ?: 0L).coerceAtLeast(0L)
            if (row.localDate == todayDate) {
                todayDbTotal = maxOf(todayDbTotal, mob)
            } else {
                priorDaysTotal += mob
            }
        }
        val todayEffective = maxOf(
            todayDbTotal,
            if (todayDate in cycle.startDate..cycle.endDate) (liveTodayMobileBytes ?: 0L).coerceAtLeast(0L) else 0L
        )
        return (priorDaysTotal + todayEffective).coerceAtLeast(0L)
    }

    /**
     * Evaluates whether a relative mobile data warning milestone has been crossed.
     *
     * Rules:
     * - First time enabled (`lastAlertedBytes < 0L`): seeds baseline to `currentCycleMobileBytes`
     *   so the user is NOT spammed with historical alerts retroactively.
     * - New billing cycle (`savedCycleStartDate.isNotBlank() && savedCycleStartDate != cycleStartDate`):
     *   resets baseline to `0L` and fires if current cycle usage already crossed `stepMb`.
     * - Deletion / cycle-day change (`currentCycleMobileBytes < lastAlertedBytes`):
     *   re-anchors baseline downward cleanly without firing.
     * - Crossing `>= stepMb` above `lastAlertedBytes`: fires once with exact `steps * stepBytes`
     *   milestone and advances `nextBaselineBytes` by `steps * stepBytes`.
     */
    fun evaluateRelativeWarning(
        enabled: Boolean,
        stepMb: Int,
        allowanceGb: Double,
        cycleStartDate: String,
        savedCycleStartDate: String,
        lastAlertedBytes: Long,
        currentCycleMobileBytes: Long
    ): RelativeWarningEvaluation {
        val allowanceBytes = (allowanceGb.coerceAtLeast(0.1) * BYTES_PER_GB).toLong().coerceAtLeast(1L)
        val remaining = (allowanceBytes - currentCycleMobileBytes).coerceAtLeast(0L)
        val safeCycleBytes = currentCycleMobileBytes.coerceAtLeast(0L)
        val stepBytes = stepMb.coerceIn(MIN_STEP_MB, MAX_STEP_MB).toLong() * BYTES_PER_MB

        if (!enabled) {
            return RelativeWarningEvaluation(
                shouldTrigger = false,
                shouldPersistBaseline = false,
                nextBaselineBytes = lastAlertedBytes,
                nextCycleStartDate = savedCycleStartDate,
                triggeredDeltaBytes = 0L,
                remainingBytes = remaining
            )
        }

        // First-ever activation: seed silently to current usage
        if (lastAlertedBytes < 0L || savedCycleStartDate.isBlank()) {
            return RelativeWarningEvaluation(
                shouldTrigger = false,
                shouldPersistBaseline = true,
                nextBaselineBytes = safeCycleBytes,
                nextCycleStartDate = cycleStartDate,
                triggeredDeltaBytes = 0L,
                remainingBytes = remaining
            )
        }

        // Rolled into a new billing cycle
        val baseBytes = if (savedCycleStartDate != cycleStartDate) 0L else lastAlertedBytes

        // Data deleted or cycle day moved forward so current < baseline
        if (safeCycleBytes < baseBytes) {
            return RelativeWarningEvaluation(
                shouldTrigger = false,
                shouldPersistBaseline = true,
                nextBaselineBytes = safeCycleBytes,
                nextCycleStartDate = cycleStartDate,
                triggeredDeltaBytes = 0L,
                remainingBytes = remaining
            )
        }

        val delta = safeCycleBytes - baseBytes
        if (delta >= stepBytes) {
            return RelativeWarningEvaluation(
                shouldTrigger = true,
                shouldPersistBaseline = true,
                nextBaselineBytes = safeCycleBytes,
                nextCycleStartDate = cycleStartDate,
                triggeredDeltaBytes = delta,
                remainingBytes = remaining
            )
        }

        val cycleChanged = savedCycleStartDate != cycleStartDate
        return RelativeWarningEvaluation(
            shouldTrigger = false,
            shouldPersistBaseline = cycleChanged,
            nextBaselineBytes = baseBytes,
            nextCycleStartDate = cycleStartDate,
            triggeredDeltaBytes = 0L,
            remainingBytes = remaining
        )
    }

    /**
     * Filters Monitoring History sessions strictly hiding any session whose total bytes
     * (already scoped to the active Combined / Wi-Fi / Mobile filter) is below [minThresholdBytes].
     */
    fun filterSessionsByMinBytes(
        sessions: List<MonitoringSessionOverview>,
        minThresholdBytes: Long
    ): List<MonitoringSessionOverview> {
        val threshold = minThresholdBytes.coerceAtLeast(0L)
        if (threshold <= 0L) return sessions
        return sessions.filter { it.totalCombinedBytes >= threshold }
    }

    fun formatThresholdChipLabel(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe == 0L -> "All"
            safe >= BYTES_PER_GB && safe % BYTES_PER_GB == 0L -> "≥ ${safe / BYTES_PER_GB} GB"
            safe >= BYTES_PER_MB && safe % BYTES_PER_MB == 0L -> "≥ ${safe / BYTES_PER_MB} MB"
            else -> "≥ ${TimeAndFormatUtils.formatBytes(safe)}"
        }
    }

    private fun formatCalendarDate(cal: Calendar): String = String.format(
        Locale.US,
        "%04d-%02d-%02d",
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH)
    )

    private fun calendarDaysBetween(from: Calendar, to: Calendar): Int {
        val startMs = from.timeInMillis
        val endMs = to.timeInMillis
        val diffHours = (endMs - startMs) / 3_600_000.0
        return kotlin.math.round(diffHours / 24.0).toInt()
    }
}
