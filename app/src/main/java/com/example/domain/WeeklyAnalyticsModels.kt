package com.example.domain

import com.example.data.db.DailyAggregateEntity
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class WeeklySubTab(val label: String) {
    OVERVIEW("Overview"),
    WEEKDAYS("Weekdays"),
    DISTRIBUTION("Distribution"),
    COMPARE("Compare")
}

/**
 * Independent historical filter exclusively for Section 5.4 (All-Time Daily Usage Duration Distribution).
 * Must NEVER inherit or affect the general Weekly Analytics date selector.
 */
enum class DistributionHistoryFilter(val label: String) {
    ALL_TIME("All Time"),
    LAST_7_DAYS("Last 7 Days"),
    LAST_30_DAYS("Last 30 Days"),
    LAST_90_DAYS("Last 90 Days"),
    LAST_6_MONTHS("Last 6 Months"),
    LAST_1_YEAR("Last 1 Year"),
    CUSTOM("Custom Range")
}

enum class TotalUsageSortOrder(val label: String) {
    DATE_DESC("Date"),
    DURATION_DESC("Longest"),
    DURATION_ASC("Shortest")
}

enum class MultiweekSpan(val label: String, val weeksCount: Int?) {
    LAST_4_WEEKS("4 Weeks", 4),
    LAST_8_WEEKS("8 Weeks", 8),
    LAST_12_WEEKS("12 Weeks", 12),
    ALL_WEEKS("All Weeks", null),
    CUSTOM("Custom", null)
}

enum class WeeklyAppMetric(val label: String, val shortLabel: String) {
    SCREEN_TIME("Screen Time", "Time"),
    BATTERY("Battery / Energy", "Battery"),
    MOBILE_DATA("Mobile Data", "Mobile"),
    WIFI_DATA("Wi-Fi Data", "Wi-Fi")
}

enum class WeeklyResourceLens(val label: String) {
    ALL("All"),
    SCREEN_TIME("Screen Time"),
    BATTERY("Battery"),
    MOBILE_DATA("Mobile Data"),
    WIFI_DATA("Wi-Fi"),
    CHARGING("Charging"),
    DISCHARGING("Discharging")
}

enum class AuthoritativeDayStatus(val label: String) {
    RECORDED("Recorded"),
    RECOVERED("Recovered"),
    CONFIRMED_ZERO("Confirmed Zero"),
    INCOMPLETE_TODAY("In Progress (Today)"),
    MISSING("Missing"),
    FUTURE("Future")
}

data class AuthoritativeDayRecord(
    val localDate: String,               // YYYY-MM-DD
    val weekdayIndexSatToFri: Int,       // 0 = Saturday .. 6 = Friday
    val weekdayName: String,
    val weekdayShort: String,
    val status: AuthoritativeDayStatus,
    val screenOnMs: Long?,               // null for MISSING and FUTURE
    val screenOffMs: Long?,
    val wholeDeviceDischargeMah: Double?,
    val appAttributedMah: Double?,
    val totalEnergyJ: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val chargingSessionsCount: Int,
    val isPartialCoverage: Boolean = false,
    val recoveredScreenOnMs: Long = 0L,
    val hasRecoveredConflict: Boolean = false
) {
    val isEligibleObservation: Boolean
        get() = status == AuthoritativeDayStatus.RECORDED ||
            status == AuthoritativeDayStatus.RECOVERED ||
            status == AuthoritativeDayStatus.CONFIRMED_ZERO ||
            status == AuthoritativeDayStatus.INCOMPLETE_TODAY

    val isActiveDay: Boolean
        get() = isEligibleObservation && (screenOnMs ?: 0L) > 0L

    val wifiTotalBytes: Long?
        get() = if (wifiRxBytes != null || wifiTxBytes != null) (wifiRxBytes ?: 0L) + (wifiTxBytes ?: 0L) else null

    val mobileTotalBytes: Long?
        get() = if (mobileRxBytes != null || mobileTxBytes != null) (mobileRxBytes ?: 0L) + (mobileTxBytes ?: 0L) else null
}

data class WeekWindowSummary(
    val weekStartDate: String,           // Saturday YYYY-MM-DD
    val weekEndDate: String,             // Friday YYYY-MM-DD
    val label: String,                   // e.g., "Dec 12 – Dec 18"
    val isCurrentWeek: Boolean,
    val isCompleteWeek: Boolean,         // true only if all 7 days have elapsed AND all 7 are eligible
    val occurredDaysCount: Int,          // 1..7 (excludes future days)
    val eligibleDaysCount: Int,          // count of RECORDED/CONFIRMED_ZERO/INCOMPLETE_TODAY
    val activeDaysCount: Int,
    val confirmedZeroDaysCount: Int,
    val missingDaysCount: Int,
    val futureDaysCount: Int,
    val totalScreenOnMs: Long,
    val avgPerEligibleDayMs: Double?,
    val avgPerActiveDayMs: Double?,
    val days: List<AuthoritativeDayRecord>
)

data class WeeklyOverviewSnapshot(
    val week: WeekWindowSummary,
    val highestDay: AuthoritativeDayRecord?,
    val lowestDay: AuthoritativeDayRecord?,
    val previousWeekDeltaMs: Long?,
    val previousWeekDeltaPct: Double?,
    val matchedDeltaAvgMs: Double?,
    val matchedComparableDays: Int,
    val completenessText: String,
    val coveragePct: Double?,
    val coverageNote: String,
    val insights: List<WeeklyInsightItem>
)

data class WeekdayAverageEntry(
    val weekdayIndexSatToFri: Int,       // 0 = Sat .. 6 = Fri
    val weekdayName: String,
    val weekdayShort: String,
    val stats: DescriptiveStats,
    val confirmedZeroCount: Int,
    val activeCount: Int,
    val isHighestAverage: Boolean,
    val isLowestAverage: Boolean,
    val isMostConsistentByCv: Boolean,
    val isLeastConsistentByCv: Boolean,
    val isMostConsistentBySd: Boolean,
    val isLeastConsistentBySd: Boolean
)

data class DayBasedAverageSnapshot(
    val entries: List<WeekdayAverageEntry>,
    val totalEligibleDaysAllTime: Int,
    val highestAvgWeekday: WeekdayAverageEntry?,
    val lowestAvgWeekday: WeekdayAverageEntry?,
    val highLowSpreadMs: Double?,
    val mostConsistentByCv: WeekdayAverageEntry?,
    val leastConsistentByCv: WeekdayAverageEntry?,
    val mostConsistentBySd: WeekdayAverageEntry?,
    val leastConsistentBySd: WeekdayAverageEntry?,
    val largestMeanMedianGapWeekday: WeekdayAverageEntry?,
    val largestMeanMedianGapMs: Double?
)

data class TotalUsageSnapshot(
    val startDate: String,
    val endDate: String,
    val totalCalendarSpanDays: Int,
    val eligibleDaysCount: Int,
    val activeDaysCount: Int,
    val confirmedZeroDaysCount: Int,
    val missingDaysCount: Int,
    val futureDaysCount: Int,
    val totalScreenOnMs: Long,
    val calendarDayAverageMs: Double?,     // Total / Eligible Recorded Calendar Days
    val activeDayAverageMs: Double?,       // Total / Eligible Active Days
    val highestDay: AuthoritativeDayRecord?,
    val lowestDay: AuthoritativeDayRecord?,
    val stats: DescriptiveStats,
    val dailyBreakdown: List<AuthoritativeDayRecord>,
    val calendarDays: List<AuthoritativeDayRecord>,
    val distribution: DurationDistributionResult
)

data class MatchedWeekComparison(
    val comparableDaysCount: Int,
    val comparableWeekdayShorts: List<String>,
    val targetMatchedTotalMs: Long,
    val baselineMatchedTotalMs: Long,
    val targetMatchedAvgMs: Double?,
    val baselineMatchedAvgMs: Double?,
    val absoluteAvgDiffMs: Double?,
    val percentageChange: Double?
)

data class WeekdayPairComparisonRow(
    val weekdayIndexSatToFri: Int,
    val weekdayName: String,
    val weekdayShort: String,
    val targetDay: AuthoritativeDayRecord,
    val baselineDay: AuthoritativeDayRecord,
    val deltaMs: Long?,
    val historicalDeviation: WeekdayDeviationResult?
)

data class HistoricalWeekExtremes(
    val completeWeeksEvaluated: Int,
    val dateRangeLabel: String,
    val highestCompleteWeek: WeekWindowSummary?,
    val lowestCompleteWeek: WeekWindowSummary?,
    val mostActiveDaysWeek: WeekWindowSummary?,
    val largestIncreaseWeek: Pair<WeekWindowSummary, Double>?,   // week + deltaMs (avg/day)
    val largestDecreaseWeek: Pair<WeekWindowSummary, Double>?
)

data class WeeklyComparisonSnapshot(
    val targetWeek: WeekWindowSummary,
    val baselineWeek: WeekWindowSummary,
    val actualTotalDiffMs: Long?,
    val actualTotalPctChange: Double?,
    val avgDailyDiffMs: Double?,
    val activeDaysDiff: Int?,
    val isIncompleteComparison: Boolean,
    val matchedComparison: MatchedWeekComparison,
    val weekdayPairs: List<WeekdayPairComparisonRow>,
    val multiweekPoints: List<MovingAveragePoint>,
    val linearTrend: LinearTrendResult,
    val extremes: HistoricalWeekExtremes
)

data class WeeklyAppRankingItem(
    val rank: Int,
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val screenOnMs: Long,
    val onBatteryMs: Long,
    val sessionCount: Int,
    val launchCount: Int,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val batteryIntensityMahPerHour: Double?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val mobileTotalBytes: Long?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val wifiTotalBytes: Long?,
    val primaryMetricValue: Double?,
    val shareOfMetricPct: Double?
)

data class WeeklyAppAnalyticsSnapshot(
    val startDate: String,
    val endDate: String,
    val metric: WeeklyAppMetric,
    val totalMetricPool: Double?,
    val items: List<WeeklyAppRankingItem>
)

data class WeeklyAppDayPoint(
    val localDate: String,
    val weekdayShort: String,
    val screenOnMs: Long,
    val attributedMah: Double?,
    val mobileBytes: Long?,
    val wifiBytes: Long?
)

data class WeeklyAppDetailSnapshot(
    val packageName: String,
    val appName: String,
    val startDate: String,
    val endDate: String,
    val eligibleDaysInPeriod: Int,
    val activeDaysForApp: Int,
    val totalScreenOnMs: Long,
    val avgDailyScreenOnMs: Double?,
    val shareOfSystemScreenOnPct: Double?,
    val attributedMah: Double?,
    val shareOfSystemBatteryPct: Double?,
    val batteryIntensityMahPerHour: Double?,
    val attributedEnergyJ: Double?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?,
    val mobileTotalBytes: Long?,
    val shareOfSystemMobilePct: Double?,
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val wifiTotalBytes: Long?,
    val shareOfSystemWifiPct: Double?,
    val sessionsCount: Int,
    val launchesCount: Int,
    val prevPeriodScreenOnDeltaMs: Long?,
    val prevPeriodScreenOnDeltaPct: Double?,
    val attributionAvailabilityNote: String,
    val dailyTrend: List<WeeklyAppDayPoint>
)

data class SlicedBatterySession(
    val sessionId: Long,
    val sessionType: String,
    val clippedStartMs: Long,
    val clippedEndMs: Long,
    val clippedDurationMs: Long,
    val initialPct: Int,
    val finalPct: Int,
    val deltaMah: Double?,
    val avgPowerW: Double?,
    val powerSource: String,
    val wasClippedAtBoundary: Boolean
)

data class SessionAggregateMetrics(
    val sessionType: String,
    val sessionCount: Int,
    val totalDurationMs: Long,
    val meanDurationMs: Double?,
    val medianDurationMs: Double?,
    val totalDeltaMah: Double?,
    val avgPowerW: Double?,
    val sessions: List<SlicedBatterySession>
)

data class WeeklyResourceSnapshot(
    val startDate: String,
    val endDate: String,
    val eligibleDaysCount: Int,
    val activeDaysCount: Int,
    val confirmedZeroDaysCount: Int,
    val totalScreenOnMs: Long,
    val screenOnPerEligibleDayMs: Double?,
    val screenOnPerActiveDayMs: Double?,
    val highestScreenOnDay: AuthoritativeDayRecord?,
    val totalWholeDeviceMah: Double?,
    val totalAppAttributedMah: Double?,
    val totalEnergyJ: Double?,
    val mahPerEligibleDay: Double?,
    val totalMobileRxBytes: Long?,
    val totalMobileTxBytes: Long?,
    val totalMobileBytes: Long?,
    val mobilePerEligibleDayBytes: Double?,
    val totalWifiRxBytes: Long?,
    val totalWifiTxBytes: Long?,
    val totalWifiBytes: Long?,
    val wifiPerEligibleDayBytes: Double?,
    val chargingMetrics: SessionAggregateMetrics,
    val dischargingMetrics: SessionAggregateMetrics,
    val dailySeries: List<AuthoritativeDayRecord>,
    val topScreenApps: List<WeeklyAppRankingItem>,
    val topBatteryApps: List<WeeklyAppRankingItem>,
    val topMobileApps: List<WeeklyAppRankingItem>,
    val topWifiApps: List<WeeklyAppRankingItem>,
    val allResourceApps: List<WeeklyAppRankingItem>
)

enum class InsightTone { INFO, POSITIVE, WARNING }

data class WeeklyInsightItem(
    val title: String,
    val highlightValue: String,
    val detail: String,
    val tone: InsightTone
)

/**
 * Local-timezone calendar utilities enforcing Supreme ON's consistent Saturday-to-Friday week
 * throughout Weekly Analytics.
 */
object WeeklyCalendarUtils {
    val WEEKDAY_NAMES_SAT_TO_FRI = listOf(
        "Saturday", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday"
    )
    val WEEKDAY_SHORTS_SAT_TO_FRI = listOf(
        "Sat", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri"
    )

    /** Maps Calendar.DAY_OF_WEEK to 0=Saturday, 1=Sunday, ..., 6=Friday. */
    fun weekdayIndexSatToFri(localDate: String, tz: TimeZone = TimeZone.getDefault()): Int {
        val cal = calendarForLocalDate(localDate, tz)
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.SATURDAY -> 0
            Calendar.SUNDAY -> 1
            Calendar.MONDAY -> 2
            Calendar.TUESDAY -> 3
            Calendar.WEDNESDAY -> 4
            Calendar.THURSDAY -> 5
            Calendar.FRIDAY -> 6
            else -> 0
        }
    }

    /** Returns the Saturday localDate (YYYY-MM-DD) starting the Sat–Fri week containing [localDate]. */
    fun startOfSatFriWeek(localDate: String, tz: TimeZone = TimeZone.getDefault()): String {
        val offset = weekdayIndexSatToFri(localDate, tz)
        return shiftLocalDate(localDate, -offset, tz)
    }

    /** Returns the Friday localDate (YYYY-MM-DD) ending the Sat–Fri week starting at [weekStartDate]. */
    fun endOfSatFriWeek(weekStartDate: String, tz: TimeZone = TimeZone.getDefault()): String {
        val sat = startOfSatFriWeek(weekStartDate, tz)
        return shiftLocalDate(sat, 6, tz)
    }

    fun shiftLocalDate(localDate: String, deltaDays: Int, tz: TimeZone = TimeZone.getDefault()): String {
        val cal = calendarForLocalDate(localDate, tz)
        cal.add(Calendar.DAY_OF_MONTH, deltaDays)
        return formatCalDate(cal)
    }

    fun shiftLocalMonths(localDate: String, deltaMonths: Int, tz: TimeZone = TimeZone.getDefault()): String {
        val cal = calendarForLocalDate(localDate, tz)
        cal.add(Calendar.MONTH, deltaMonths)
        return formatCalDate(cal)
    }

    fun datesInInclusiveRange(
        startDate: String,
        endDate: String,
        tz: TimeZone = TimeZone.getDefault(),
        maxDays: Int = 5_000
    ): List<String> {
        if (startDate > endDate) return emptyList()
        val result = mutableListOf<String>()
        val cal = calendarForLocalDate(startDate, tz)
        var guard = 0
        while (guard < maxDays) {
            val d = formatCalDate(cal)
            if (d > endDate) break
            result.add(d)
            cal.add(Calendar.DAY_OF_MONTH, 1)
            guard++
        }
        return result
    }

    fun formatShortDate(localDate: String, tz: TimeZone = TimeZone.getDefault()): String {
        val parts = localDate.split("-")
        if (parts.size != 3) return localDate
        val m = parts[1].toIntOrNull() ?: return localDate
        val d = parts[2].toIntOrNull() ?: return localDate
        val monthShort = TimeAndFormatUtils.monthName(m).take(3)
        return "$monthShort $d"
    }

    fun formatWeekRangeLabel(weekStartDate: String, weekEndDate: String, tz: TimeZone = TimeZone.getDefault()): String {
        val startYear = weekStartDate.take(4)
        val endYear = weekEndDate.take(4)
        return if (startYear == endYear) {
            "${formatShortDate(weekStartDate, tz)} – ${formatShortDate(weekEndDate, tz)}, $endYear"
        } else {
            "${formatShortDate(weekStartDate, tz)}, $startYear – ${formatShortDate(weekEndDate, tz)}, $endYear"
        }
    }

    fun calendarForLocalDate(localDate: String, tz: TimeZone = TimeZone.getDefault()): Calendar {
        val parts = localDate.split("-")
        val cal = Calendar.getInstance(tz)
        cal.set(Calendar.YEAR, parts.getOrNull(0)?.toIntOrNull() ?: cal.get(Calendar.YEAR))
        cal.set(Calendar.MONTH, ((parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1).coerceIn(0, 11))
        cal.set(Calendar.DAY_OF_MONTH, (parts.getOrNull(2)?.toIntOrNull() ?: 1).coerceIn(1, 31))
        cal.set(Calendar.HOUR_OF_DAY, 12) // noon avoids DST midnight jump glitches when adding days
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal
    }

    private fun formatCalDate(cal: Calendar): String = String.format(
        Locale.US,
        "%04d-%02d-%02d",
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH) + 1,
        cal.get(Calendar.DAY_OF_MONTH)
    )
}
