package com.example.domain

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

/**
 * The single unified time-filter preset set used across Supreme ON.
 * Exactly 7 presets: Today, Last x days, This week, This month, This year, Lifetime, Date range.
 */
enum class StandardTimePreset(val label: String, val shortLabel: String) {
    TODAY("Today", "Today"),
    LAST_X_DAYS("Last x days", "Last x d"),
    THIS_WEEK("This week", "Week"),
    THIS_MONTH("This month", "Month"),
    THIS_YEAR("This year", "Year"),
    LIFETIME("Lifetime", "Lifetime"),
    DATE_RANGE("Date range", "Range")
}

data class TimeFilterState(
    val type: StandardTimePreset = StandardTimePreset.TODAY,
    val lastXDays: Int = 7,
    val rangeStart: String? = null,
    val rangeEnd: String? = null,
    val offset: Int = 0 // 0 = current window, -1 = previous window, etc.
) {
    /** Compact, process-death-safe encoding for rememberSaveable / DataStore. */
    fun encode(): String = listOf(
        type.name,
        lastXDays.coerceIn(1, 3650).toString(),
        rangeStart.orEmpty(),
        rangeEnd.orEmpty(),
        offset.coerceAtMost(0).toString()
    ).joinToString("|")

    /** Returns a state targeting [preset] with offset reset to 0. */
    fun selectPreset(preset: StandardTimePreset, defaultDays: Int = lastXDays): TimeFilterState =
        copy(
            type = preset,
            lastXDays = if (preset == StandardTimePreset.LAST_X_DAYS) defaultDays.coerceIn(1, 3650) else lastXDays,
            offset = 0
        )

    /** Returns a human-readable short badge for the active filter (e.g. "Last 30d", "Today", "Yesterday"). */
    fun badgeLabel(
        todayDate: String = TimeAndFormatUtils.todayLocalDate(),
        earliestDate: String? = null,
        tz: TimeZone = TimeZone.getDefault()
    ): String = resolveTimeFilter(this, todayDate, earliestDate, tz = tz).label

    companion object {
        fun decode(raw: String?, fallback: TimeFilterState = TimeFilterState()): TimeFilterState {
            if (raw.isNullOrBlank()) return fallback
            val parts = raw.split("|")
            if (parts.isEmpty()) return fallback
            val type = StandardTimePreset.entries.firstOrNull { it.name == parts[0] }
                ?: return fromLegacyName(parts[0]) ?: fallback
            val days = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 3650) ?: fallback.lastXDays
            val start = parts.getOrNull(2)?.takeIf { it.length == 10 }
            val end = parts.getOrNull(3)?.takeIf { it.length == 10 }
            val offset = parts.getOrNull(4)?.toIntOrNull()?.coerceAtMost(0) ?: 0
            return TimeFilterState(
                type = type,
                lastXDays = days,
                rangeStart = start,
                rangeEnd = end,
                offset = offset
            )
        }

        /** Maps any legacy enum name from older app versions onto the unified 7-preset model. */
        fun fromLegacyName(name: String?): TimeFilterState? {
            if (name.isNullOrBlank()) return null
            return when (name.trim().uppercase(Locale.US)) {
                "TODAY", "LAST_24_HOURS", "LAST_24H", "SINGLE_DATE" ->
                    TimeFilterState(type = StandardTimePreset.TODAY, offset = 0)
                "YESTERDAY" ->
                    TimeFilterState(type = StandardTimePreset.TODAY, offset = -1)
                "LAST_7_DAYS", "LAST_7D", "WEEK", "SEVEN_DAYS" ->
                    TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 7, offset = 0)
                "LAST_30_DAYS", "LAST_30D", "THIRTY_DAYS" ->
                    TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 30, offset = 0)
                "LAST_90_DAYS", "LAST_90D", "NINETY_DAYS" ->
                    TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 90, offset = 0)
                "THIS_WEEK", "CURRENT_WEEK" ->
                    TimeFilterState(type = StandardTimePreset.THIS_WEEK, offset = 0)
                "THIS_MONTH", "MONTHLY", "CURRENT_MONTH" ->
                    TimeFilterState(type = StandardTimePreset.THIS_MONTH, offset = 0)
                "LAST_MONTH", "PREVIOUS_MONTH" ->
                    TimeFilterState(type = StandardTimePreset.THIS_MONTH, offset = -1)
                "THIS_YEAR", "YEARLY", "CURRENT_YEAR" ->
                    TimeFilterState(type = StandardTimePreset.THIS_YEAR, offset = 0)
                "ALL_TIME", "ALL", "ALL_DAYS", "LIFETIME", "FULL_HISTORY" ->
                    TimeFilterState(type = StandardTimePreset.LIFETIME, offset = 0)
                "CUSTOM", "DATE_RANGE", "CUSTOM_RANGE" ->
                    TimeFilterState(type = StandardTimePreset.DATE_RANGE, offset = 0)
                else -> null
            }
        }
    }
}

data class ResolvedTimeWindow(
    val type: StandardTimePreset,
    val startDate: String,
    val endDate: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val label: String,
    val spanLabel: String,
    val canStepBackward: Boolean,
    val canStepForward: Boolean,
    val dayCount: Int,
    val previousStartDate: String?,
    val previousEndDate: String?,
    val offset: Int
) {
    fun toLocalDateRange(): LocalDateRange = LocalDateRange(
        startDate = startDate,
        endDate = endDate,
        startEpochMs = startEpochMs,
        endEpochMs = endEpochMs
    )
}

/**
 * Pure DST-safe resolver for [TimeFilterState].
 * Zero Android dependencies so every calendar boundary (month-end, leap year, DST, week start)
 * is 100% unit-testable on the JVM.
 */
fun resolveTimeFilter(
    state: TimeFilterState,
    todayDate: String = TimeAndFormatUtils.todayLocalDate(),
    earliestDate: String? = null,
    firstDayOfWeek: Int = Calendar.getInstance(Locale.getDefault()).firstDayOfWeek,
    tz: TimeZone = TimeZone.getDefault()
): ResolvedTimeWindow {
    val safeOffset = state.offset.coerceAtMost(0)
    val safeDays = state.lastXDays.coerceIn(1, 3650)
    val cleanEarliest = earliestDate?.takeIf { it.length == 10 && it <= todayDate } ?: todayDate

    fun calAtNoon(localDate: String): Calendar = Calendar.getInstance(tz).apply {
        timeInMillis = TimeAndFormatUtils.parseLocalDateStartMs(localDate, tz)
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    fun fmt(cal: Calendar): String = TimeAndFormatUtils.formatLocalDate(cal.timeInMillis, tz)

    fun shiftDays(localDate: String, delta: Int): String {
        val c = calAtNoon(localDate)
        c.add(Calendar.DAY_OF_MONTH, delta)
        return fmt(c)
    }

    fun startOfWeek(localDate: String): String {
        val c = calAtNoon(localDate)
        val curDow = c.get(Calendar.DAY_OF_WEEK)
        val diff = (curDow - firstDayOfWeek + 7) % 7
        c.add(Calendar.DAY_OF_MONTH, -diff)
        return fmt(c)
    }

    fun startOfMonth(year: Int, month0: Int): String {
        val c = Calendar.getInstance(tz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month0)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return fmt(c)
    }

    fun endOfMonth(year: Int, month0: Int): String {
        val c = Calendar.getInstance(tz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month0)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        c.set(Calendar.DAY_OF_MONTH, c.getActualMaximum(Calendar.DAY_OF_MONTH))
        return fmt(c)
    }

    fun shortDate(localDate: String): String {
        return try {
            val ms = calAtNoon(localDate).timeInMillis
            SimpleDateFormat("MMM d", Locale.getDefault()).apply { timeZone = tz }.format(ms)
        } catch (_: Exception) {
            localDate
        }
    }

    fun shortMonthYear(localDate: String): String {
        return try {
            val ms = calAtNoon(localDate).timeInMillis
            SimpleDateFormat("MMM yyyy", Locale.getDefault()).apply { timeZone = tz }.format(ms)
        } catch (_: Exception) {
            localDate.take(7)
        }
    }

    fun fullDateLabel(localDate: String): String {
        return try {
            val ms = calAtNoon(localDate).timeInMillis
            SimpleDateFormat("EEE, MMM d", Locale.getDefault()).apply { timeZone = tz }.format(ms)
        } catch (_: Exception) {
            localDate
        }
    }

    fun inclusiveDayCount(s: String, e: String): Int {
        if (s > e) return 1
        val sMs = calAtNoon(s).timeInMillis
        val eMs = calAtNoon(e).timeInMillis
        return (((eMs - sMs) / 86_400_000.0).roundToInt() + 1).coerceAtLeast(1)
    }

    val rawStart: String
    val rawEnd: String
    val label: String
    val supportsStepping: Boolean

    when (state.type) {
        StandardTimePreset.TODAY -> {
            val target = shiftDays(todayDate, safeOffset)
            rawStart = target
            rawEnd = target
            label = when (safeOffset) {
                0 -> "Today"
                -1 -> "Yesterday"
                else -> fullDateLabel(target)
            }
            supportsStepping = true
        }
        StandardTimePreset.LAST_X_DAYS -> {
            val end = shiftDays(todayDate, safeOffset * safeDays)
            val start = shiftDays(end, -(safeDays - 1))
            rawStart = start
            rawEnd = end
            label = if (safeOffset == 0) "Last $safeDays days" else "${shortDate(start)} – ${shortDate(end)}"
            supportsStepping = true
        }
        StandardTimePreset.THIS_WEEK -> {
            val curWeekStart = startOfWeek(todayDate)
            val wStart = shiftDays(curWeekStart, safeOffset * 7)
            val wEndUnclamped = shiftDays(wStart, 6)
            rawStart = wStart
            rawEnd = minOf(wEndUnclamped, todayDate)
            label = when (safeOffset) {
                0 -> "This week"
                -1 -> "Last week"
                else -> "${shortDate(wStart)} – ${shortDate(wEndUnclamped)}"
            }
            supportsStepping = true
        }
        StandardTimePreset.THIS_MONTH -> {
            val c = calAtNoon(todayDate)
            c.set(Calendar.DAY_OF_MONTH, 1) // Always step from day 1 to avoid Jan 31 -> Mar bug!
            c.add(Calendar.MONTH, safeOffset)
            val yr = c.get(Calendar.YEAR)
            val mo0 = c.get(Calendar.MONTH)
            val mStart = startOfMonth(yr, mo0)
            val mEndUnclamped = endOfMonth(yr, mo0)
            rawStart = mStart
            rawEnd = minOf(mEndUnclamped, todayDate)
            label = when (safeOffset) {
                0 -> "This month"
                -1 -> "Last month"
                else -> shortMonthYear(mStart)
            }
            supportsStepping = true
        }
        StandardTimePreset.THIS_YEAR -> {
            val c = calAtNoon(todayDate)
            val yr = c.get(Calendar.YEAR) + safeOffset
            val yStart = String.format(Locale.US, "%04d-01-01", yr)
            val yEndUnclamped = String.format(Locale.US, "%04d-12-31", yr)
            rawStart = yStart
            rawEnd = minOf(yEndUnclamped, todayDate)
            label = when (safeOffset) {
                0 -> "This year"
                -1 -> "Last year"
                else -> yr.toString()
            }
            supportsStepping = true
        }
        StandardTimePreset.LIFETIME -> {
            rawStart = cleanEarliest
            rawEnd = todayDate
            label = "Lifetime"
            supportsStepping = false
        }
        StandardTimePreset.DATE_RANGE -> {
            val s0 = state.rangeStart?.takeIf { it.length == 10 } ?: shiftDays(todayDate, -6)
            val e0 = state.rangeEnd?.takeIf { it.length == 10 } ?: todayDate
            val lo = minOf(s0, e0)
            val hi = minOf(maxOf(s0, e0), todayDate)
            rawStart = minOf(lo, hi)
            rawEnd = hi
            label = if (rawStart == rawEnd) fullDateLabel(rawStart) else "${shortDate(rawStart)} – ${shortDate(rawEnd)}"
            supportsStepping = true
        }
    }

    val clampedEnd = minOf(rawEnd, todayDate)
    val clampedStart = minOf(rawStart, clampedEnd)
    val days = inclusiveDayCount(clampedStart, clampedEnd)
    val spanLabel = if (clampedStart == clampedEnd) {
        fullDateLabel(clampedStart)
    } else {
        "${shortDate(clampedStart)} – ${shortDate(clampedEnd)} · ${days}d"
    }

    val startEpoch = TimeAndFormatUtils.parseLocalDateStartMs(clampedStart, tz)
    val endEpoch = if (clampedEnd == todayDate) {
        maxOf(startEpoch, TimeAndFormatUtils.parseLocalDateEndMs(clampedEnd, tz))
    } else {
        TimeAndFormatUtils.parseLocalDateEndMs(clampedEnd, tz)
    }

    val hasExplicitEarliest = earliestDate != null && earliestDate.length == 10 && earliestDate <= todayDate
    val canStepBack = supportsStepping && if (hasExplicitEarliest) clampedStart > cleanEarliest else true
    val canStepForward = supportsStepping && when (state.type) {
        StandardTimePreset.DATE_RANGE -> clampedEnd < todayDate
        else -> safeOffset < 0
    }

    val prevEnd: String?
    val prevStart: String?
    if (state.type == StandardTimePreset.LIFETIME) {
        prevStart = null
        prevEnd = null
    } else {
        prevEnd = shiftDays(clampedStart, -1)
        prevStart = shiftDays(prevEnd, -(days - 1))
    }

    return ResolvedTimeWindow(
        type = state.type,
        startDate = clampedStart,
        endDate = clampedEnd,
        startEpochMs = startEpoch,
        endEpochMs = endEpoch,
        label = label,
        spanLabel = spanLabel,
        canStepBackward = canStepBack,
        canStepForward = canStepForward,
        dayCount = days,
        previousStartDate = prevStart,
        previousEndDate = prevEnd,
        offset = safeOffset
    )
}

private fun shiftLocalDateByDays(localDate: String, deltaDays: Int, tz: TimeZone): String {
    val c = Calendar.getInstance(tz).apply {
        timeInMillis = TimeAndFormatUtils.parseLocalDateStartMs(localDate, tz)
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_MONTH, deltaDays)
    }
    return TimeAndFormatUtils.formatLocalDate(c.timeInMillis, tz)
}

fun canStepBackward(
    state: TimeFilterState,
    todayDate: String = TimeAndFormatUtils.todayLocalDate(),
    earliestDate: String? = null,
    tz: TimeZone = TimeZone.getDefault()
): Boolean = resolveTimeFilter(state, todayDate = todayDate, earliestDate = earliestDate, tz = tz).canStepBackward

fun canStepForward(
    state: TimeFilterState,
    todayDate: String = TimeAndFormatUtils.todayLocalDate(),
    earliestDate: String? = null,
    tz: TimeZone = TimeZone.getDefault()
): Boolean = resolveTimeFilter(state, todayDate = todayDate, earliestDate = earliestDate, tz = tz).canStepForward

/**
 * Pure single-source-of-truth backward step for any [TimeFilterState].
 * Presets decrement [TimeFilterState.offset]; DATE_RANGE shifts both bounds backward by its exact inclusive length.
 */
fun stepBackward(
    state: TimeFilterState,
    todayDate: String = TimeAndFormatUtils.todayLocalDate(),
    earliestDate: String? = null,
    tz: TimeZone = TimeZone.getDefault()
): TimeFilterState {
    val resolved = resolveTimeFilter(state, todayDate = todayDate, earliestDate = earliestDate, tz = tz)
    if (!resolved.canStepBackward) return state
    return if (state.type == StandardTimePreset.DATE_RANGE) {
        val len = resolved.dayCount.coerceAtLeast(1)
        val newStart = shiftLocalDateByDays(resolved.startDate, -len, tz)
        val newEnd = shiftLocalDateByDays(resolved.endDate, -len, tz)
        state.copy(rangeStart = newStart, rangeEnd = newEnd, offset = 0)
    } else {
        state.copy(offset = state.offset - 1)
    }
}

/**
 * Pure single-source-of-truth forward step for any [TimeFilterState].
 * Presets increment [TimeFilterState.offset] toward 0; DATE_RANGE shifts both bounds forward clamped to [todayDate].
 */
fun stepForward(
    state: TimeFilterState,
    todayDate: String = TimeAndFormatUtils.todayLocalDate(),
    earliestDate: String? = null,
    tz: TimeZone = TimeZone.getDefault()
): TimeFilterState {
    val resolved = resolveTimeFilter(state, todayDate = todayDate, earliestDate = earliestDate, tz = tz)
    if (!resolved.canStepForward) return state
    return if (state.type == StandardTimePreset.DATE_RANGE) {
        val len = resolved.dayCount.coerceAtLeast(1)
        val rawEnd = shiftLocalDateByDays(resolved.endDate, len, tz)
        val clampedEnd = minOf(rawEnd, todayDate)
        val clampedStart = shiftLocalDateByDays(clampedEnd, -(len - 1), tz)
        state.copy(rangeStart = clampedStart, rangeEnd = clampedEnd, offset = 0)
    } else {
        state.copy(offset = (state.offset + 1).coerceAtMost(0))
    }
}

/** Converts a legacy [RankingPeriod] into the unified [TimeFilterState]. */
fun TimeFilterState.Companion.fromRankingPeriod(period: RankingPeriod): TimeFilterState = when (period) {
    RankingPeriod.TODAY, RankingPeriod.LAST_24_HOURS -> TimeFilterState(type = StandardTimePreset.TODAY)
    RankingPeriod.LAST_7_DAYS -> TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 7)
    RankingPeriod.LAST_30_DAYS -> TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 30)
    RankingPeriod.MONTHLY -> TimeFilterState(type = StandardTimePreset.THIS_MONTH)
    RankingPeriod.YEARLY -> TimeFilterState(type = StandardTimePreset.THIS_YEAR)
    RankingPeriod.ALL_TIME -> TimeFilterState(type = StandardTimePreset.LIFETIME)
}

/** Best-effort mapping of [TimeFilterState] to the closest [RankingPeriod] for existing query APIs. */
fun TimeFilterState.toRankingPeriod(): RankingPeriod = when (type) {
    StandardTimePreset.TODAY -> RankingPeriod.TODAY
    StandardTimePreset.LAST_X_DAYS -> if (lastXDays <= 7) RankingPeriod.LAST_7_DAYS else RankingPeriod.LAST_30_DAYS
    StandardTimePreset.THIS_WEEK -> RankingPeriod.LAST_7_DAYS
    StandardTimePreset.THIS_MONTH -> RankingPeriod.MONTHLY
    StandardTimePreset.THIS_YEAR -> RankingPeriod.YEARLY
    StandardTimePreset.LIFETIME -> RankingPeriod.ALL_TIME
    StandardTimePreset.DATE_RANGE -> RankingPeriod.LAST_30_DAYS
}

/** Converts a legacy [DistributionHistoryFilter] into the unified [TimeFilterState]. */
fun TimeFilterState.Companion.fromDistributionFilter(
    filter: DistributionHistoryFilter,
    customStart: String? = null,
    customEnd: String? = null
): TimeFilterState = when (filter) {
    DistributionHistoryFilter.ALL_TIME -> TimeFilterState(type = StandardTimePreset.LIFETIME)
    DistributionHistoryFilter.LAST_7_DAYS -> TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 7)
    DistributionHistoryFilter.LAST_30_DAYS -> TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 30)
    DistributionHistoryFilter.LAST_90_DAYS -> TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 90)
    DistributionHistoryFilter.LAST_6_MONTHS -> TimeFilterState(type = StandardTimePreset.LAST_X_DAYS, lastXDays = 180)
    DistributionHistoryFilter.LAST_1_YEAR -> TimeFilterState(type = StandardTimePreset.THIS_YEAR)
    DistributionHistoryFilter.CUSTOM -> TimeFilterState(
        type = StandardTimePreset.DATE_RANGE,
        rangeStart = customStart?.takeIf { it.length == 10 },
        rangeEnd = customEnd?.takeIf { it.length == 10 }
    )
}

/** Maps [TimeFilterState] onto [DistributionHistoryFilter] + explicit (start, end) pair for exact window resolution. */
fun TimeFilterState.toDistributionFilterAndRange(
    todayDate: String = TimeAndFormatUtils.todayLocalDate(),
    earliestDate: String? = null,
    tz: TimeZone = TimeZone.getDefault()
): Triple<DistributionHistoryFilter, String, String> {
    val resolved = resolveTimeFilter(this, todayDate = todayDate, earliestDate = earliestDate, tz = tz)
    val filter = if (type == StandardTimePreset.LIFETIME && offset == 0) {
        DistributionHistoryFilter.ALL_TIME
    } else {
        DistributionHistoryFilter.CUSTOM
    }
    return Triple(filter, resolved.startDate, resolved.endDate)
}

