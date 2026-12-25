package com.example.domain

import com.example.data.db.AppDailyRecordRow
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.SessionTypes
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

data class LiveTodayOverlay(
    val todayDate: String,
    val liveScreenOnExtraMs: Long = 0L,
    val liveWholeDeviceExtraMah: Double = 0.0,
    val liveAppAttributedExtraMah: Double = 0.0,
    val liveEnergyExtraJ: Double = 0.0
)

/**
 * Pure Kotlin analytical engine implementing Supreme ON's Complete Weekly Analytics System.
 * Strictly reads Supreme ON's authoritative records without altering historical data or
 * creating duplicate tracking pipelines.
 */
object WeeklyAnalyticsEngine {

    /**
     * Classifies every calendar date strictly from authoritative records:
     * - FUTURE: date > todayDate (never treated as zero, excluded from averages).
     * - INCOMPLETE_TODAY: date == todayDate with live or persisted tracking.
     * - RECORDED: authoritative daily row with screenOnMs > 0.
     * - CONFIRMED_ZERO: date has verified telemetry presence (daily row with screenOff/battery/network,
     *   hourly device row, or battery session) and screenOnMs == 0.
     * - MISSING: no authoritative record exists for the date (including completely deleted days; never coerced to zero).
     */
    fun buildAuthoritativeDayRecord(
        localDate: String,
        todayDate: String,
        dailyMap: Map<String, DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        liveToday: LiveTodayOverlay?,
        tz: TimeZone = TimeZone.getDefault(),
        recoveredDailyMap: Map<String, com.example.data.db.RecoveredDailyScreenEntity> = emptyMap(),
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE,
        measuredHourlyByDate: Map<String, List<com.example.data.db.HourlyDeviceAggregateEntity>> = emptyMap(),
        recoveredHourlyByDate: Map<String, List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>> = emptyMap(),
        hiddenSystemMsByDate: Map<String, Long> = emptyMap()
    ): AuthoritativeDayRecord {
        val wdIdx = WeeklyCalendarUtils.weekdayIndexSatToFri(localDate, tz)
        val wdName = WeeklyCalendarUtils.WEEKDAY_NAMES_SAT_TO_FRI[wdIdx]
        val wdShort = WeeklyCalendarUtils.WEEKDAY_SHORTS_SAT_TO_FRI[wdIdx]

        if (localDate > todayDate) {
            return AuthoritativeDayRecord(
                localDate = localDate,
                weekdayIndexSatToFri = wdIdx,
                weekdayName = wdName,
                weekdayShort = wdShort,
                status = AuthoritativeDayStatus.FUTURE,
                screenOnMs = null,
                screenOffMs = null,
                wholeDeviceDischargeMah = null,
                appAttributedMah = null,
                totalEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                chargingSessionsCount = 0
            )
        }

        val row = dailyMap[localDate]
        val recRow = recoveredDailyMap[localDate]
        val includeRec = displayMode == ScreenTimeDisplayMode.FULL
        val recSotMs = if (includeRec) (recRow?.screenOnMs ?: 0L).coerceAtLeast(0L) else 0L
        val isToday = localDate == todayDate
        val extraSot = if (isToday && liveToday?.todayDate == todayDate) liveToday.liveScreenOnExtraMs.coerceAtLeast(0L) else 0L
        val extraWholeMah = if (isToday && liveToday?.todayDate == todayDate) liveToday.liveWholeDeviceExtraMah.coerceAtLeast(0.0) else 0.0
        val extraAppMah = if (isToday && liveToday?.todayDate == todayDate) liveToday.liveAppAttributedExtraMah.coerceAtLeast(0.0) else 0.0
        val extraEnergyJ = if (isToday && liveToday?.todayDate == todayDate) liveToday.liveEnergyExtraJ.coerceAtLeast(0.0) else 0.0

        val hasAuthoritativePresence = row != null ||
            localDate in trackingEvidenceDates ||
            (isToday && (extraSot > 0L || extraWholeMah > 0.0))

        if (!hasAuthoritativePresence) {
            if (includeRec && recSotMs > 0L) {
                return AuthoritativeDayRecord(
                    localDate = localDate,
                    weekdayIndexSatToFri = wdIdx,
                    weekdayName = wdName,
                    weekdayShort = wdShort,
                    status = AuthoritativeDayStatus.RECOVERED,
                    screenOnMs = recSotMs,
                    screenOffMs = recRow?.screenOffMs,
                    wholeDeviceDischargeMah = null,
                    appAttributedMah = null,
                    totalEnergyJ = null,
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null,
                    chargingSessionsCount = 0,
                    isPartialCoverage = false,
                    recoveredScreenOnMs = recSotMs,
                    hasRecoveredConflict = false
                )
            }
            return AuthoritativeDayRecord(
                localDate = localDate,
                weekdayIndexSatToFri = wdIdx,
                weekdayName = wdName,
                weekdayShort = wdShort,
                status = AuthoritativeDayStatus.MISSING,
                screenOnMs = null,
                screenOffMs = null,
                wholeDeviceDischargeMah = null,
                appAttributedMah = null,
                totalEnergyJ = null,
                wifiRxBytes = null,
                wifiTxBytes = null,
                mobileRxBytes = null,
                mobileTxBytes = null,
                chargingSessionsCount = 0
            )
        }

        val measuredSotMs = ((row?.screenOnMs ?: 0L) + extraSot).coerceAtLeast(0L)
        val dayCapMs = ScreenTimeReconciler.dayLengthMs(localDate, tz)
        val mHoursForDay = measuredHourlyByDate[localDate].orEmpty()
        val rHoursForDay = recoveredHourlyByDate[localDate].orEmpty()
        val resolvedRecMs: Long
        val displaySotMs: Long
        val isConfirmedZeroWithConflict: Boolean
        if (includeRec && (mHoursForDay.isNotEmpty() || rHoursForDay.isNotEmpty())) {
            val mByEpoch = mHoursForDay.associateBy { it.hourStartEpoch }
            val rByEpoch = rHoursForDay.associateBy { it.hourStartEpoch }
            val allHourEpochs = (mByEpoch.keys + rByEpoch.keys)
            val combinedRecByHour = allHourEpochs.associateWith { h ->
                val recRow = rByEpoch[h]
                val mRow = mByEpoch[h]
                val recOn = (recRow?.screenOnMs ?: 0L).coerceAtLeast(0L)
                // In v11 unified schema, osScreenOnMs (R) lives on hourly_device_aggregates as well.
                val osCeil = maxOf(mRow?.osScreenOnMs ?: 0L, recRow?.osScreenOnMs ?: 0L).coerceAtLeast(0L)
                recOn to osCeil
            }
            val resolved = ScreenTimeReconciler.resolveDayDisplayScreen(
                localDate = localDate,
                measuredHourlyByEpoch = mByEpoch.mapValues { it.value.screenOnMs },
                recoveredHourlyByEpoch = combinedRecByHour,
                fallbackMeasuredDailyMs = measuredSotMs,
                fallbackRecoveredDailyMs = recSotMs,
                tz = tz
            )
            resolvedRecMs = resolved.recoveredMs
            isConfirmedZeroWithConflict = !isToday && measuredSotMs == 0L && resolvedRecMs > 0L
            displaySotMs = if (isConfirmedZeroWithConflict) {
                0L
            } else {
                val baseFullMs = (resolved.measuredMs + resolved.recoveredMs + extraSot).coerceAtMost(dayCapMs)
                maxOf(measuredSotMs.coerceAtMost(dayCapMs), baseFullMs)
            }
        } else {
            resolvedRecMs = if (includeRec) {
                recSotMs.coerceAtMost((dayCapMs - measuredSotMs).coerceAtLeast(0L))
            } else 0L
            isConfirmedZeroWithConflict = !isToday && measuredSotMs == 0L && resolvedRecMs > 0L
            displaySotMs = if (isConfirmedZeroWithConflict) {
                // Surface CONFIRMED_ZERO conflict visibly without silently overwriting the confirmed-zero status
                0L
            } else {
                (measuredSotMs + resolvedRecMs).coerceAtMost(dayCapMs)
            }
        }
        val status = when {
            isToday -> AuthoritativeDayStatus.INCOMPLETE_TODAY
            measuredSotMs > 0L -> AuthoritativeDayStatus.RECORDED
            else -> AuthoritativeDayStatus.CONFIRMED_ZERO
        }

        val wholeMah = when {
            row?.wholeDeviceDischargeMah != null -> row.wholeDeviceDischargeMah + extraWholeMah
            extraWholeMah > 0.0 -> extraWholeMah
            else -> null
        }
        val appMah = when {
            row?.appAttributedMah != null -> row.appAttributedMah + extraAppMah
            extraAppMah > 0.0 -> extraAppMah
            else -> null
        }
        val energyJ = when {
            row?.totalEnergyJ != null -> row.totalEnergyJ + extraEnergyJ
            extraEnergyJ > 0.0 -> extraEnergyJ
            else -> null
        }

        val hiddenSysMs = hiddenSystemMsByDate[localDate]?.coerceAtLeast(0L) ?: 0L
        val adjustedDisplaySotMs = if (hiddenSysMs > 0L) {
            SystemAppScreenTimeFilter.subtractHiddenDuration(displaySotMs, hiddenSysMs)
        } else displaySotMs
        val adjustedRecSotMs = if (hiddenSysMs > 0L && resolvedRecMs > 0L && displaySotMs > 0L) {
            resolvedRecMs.coerceAtMost(adjustedDisplaySotMs)
        } else resolvedRecMs

        // Flag partial coverage for today (in-progress) or days with suspiciously tiny (<60s) total screen-on + screen-off
        val totalTrackedMs = displaySotMs + (row?.screenOffMs ?: 0L)
        val isPartial = isToday || (row != null && totalTrackedMs in 1L..59_999L && row.wholeDeviceDischargeMah == null)

        return AuthoritativeDayRecord(
            localDate = localDate,
            weekdayIndexSatToFri = wdIdx,
            weekdayName = wdName,
            weekdayShort = wdShort,
            status = status,
            screenOnMs = adjustedDisplaySotMs,
            screenOffMs = row?.screenOffMs,
            wholeDeviceDischargeMah = wholeMah,
            appAttributedMah = appMah,
            totalEnergyJ = energyJ,
            wifiRxBytes = row?.wifiRxBytes,
            wifiTxBytes = row?.wifiTxBytes,
            mobileRxBytes = row?.mobileRxBytes,
            mobileTxBytes = row?.mobileTxBytes,
            chargingSessionsCount = row?.chargingSessionsCount ?: 0,
            isPartialCoverage = isPartial,
            recoveredScreenOnMs = adjustedRecSotMs,
            hasRecoveredConflict = isConfirmedZeroWithConflict || (includeRec && recRow?.hasConflictWithConfirmedZero == true)
        )
    }

    fun buildAllEligibleHistoricalDays(
        dailyRows: List<DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        todayDate: String,
        liveToday: LiveTodayOverlay?,
        tz: TimeZone = TimeZone.getDefault(),
        recoveredDailyMap: Map<String, com.example.data.db.RecoveredDailyScreenEntity> = emptyMap(),
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE,
        measuredHourlyByDate: Map<String, List<com.example.data.db.HourlyDeviceAggregateEntity>> = emptyMap(),
        recoveredHourlyByDate: Map<String, List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>> = emptyMap(),
        hiddenSystemMsByDate: Map<String, Long> = emptyMap()
    ): List<AuthoritativeDayRecord> {
        val dailyMap = dailyRows.associateBy { it.localDate }
        val recDates = if (displayMode == ScreenTimeDisplayMode.FULL) (recoveredDailyMap.keys + recoveredHourlyByDate.keys) else emptySet()
        val allDates = (dailyMap.keys + trackingEvidenceDates + recDates + setOfNotNull(liveToday?.todayDate))
            .filter { it <= todayDate }
            .sorted()
        return allDates.map { d ->
            buildAuthoritativeDayRecord(d, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz, recoveredDailyMap, displayMode, measuredHourlyByDate, recoveredHourlyByDate, hiddenSystemMsByDate)
        }.filter { it.isEligibleObservation }
    }

    fun buildWeekWindowSummary(
        anyDateInWeek: String,
        todayDate: String,
        dailyMap: Map<String, DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        liveToday: LiveTodayOverlay?,
        tz: TimeZone = TimeZone.getDefault(),
        recoveredDailyMap: Map<String, com.example.data.db.RecoveredDailyScreenEntity> = emptyMap(),
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE,
        measuredHourlyByDate: Map<String, List<com.example.data.db.HourlyDeviceAggregateEntity>> = emptyMap(),
        recoveredHourlyByDate: Map<String, List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>> = emptyMap(),
        hiddenSystemMsByDate: Map<String, Long> = emptyMap()
    ): WeekWindowSummary {
        val startSat = WeeklyCalendarUtils.startOfSatFriWeek(anyDateInWeek, tz)
        val endFri = WeeklyCalendarUtils.endOfSatFriWeek(startSat, tz)
        val weekDates = WeeklyCalendarUtils.datesInInclusiveRange(startSat, endFri, tz, maxDays = 7)
        val days = weekDates.map { d ->
            buildAuthoritativeDayRecord(d, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz, recoveredDailyMap, displayMode, measuredHourlyByDate, recoveredHourlyByDate, hiddenSystemMsByDate)
        }
        val currentWeekSat = WeeklyCalendarUtils.startOfSatFriWeek(todayDate, tz)
        val isCurrentWeek = startSat == currentWeekSat
        val occurred = days.count { it.status != AuthoritativeDayStatus.FUTURE }
        val futureCount = days.count { it.status == AuthoritativeDayStatus.FUTURE }
        val eligibleDays = days.filter { it.isEligibleObservation }
        val activeDays = days.filter { it.isActiveDay }
        val confirmedZeroCount = days.count { it.status == AuthoritativeDayStatus.CONFIRMED_ZERO }
        val missingCount = days.count { it.status == AuthoritativeDayStatus.MISSING }
        val totalSot = eligibleDays.sumOf { it.screenOnMs ?: 0L }
        val avgEligible = if (eligibleDays.isNotEmpty()) totalSot.toDouble() / eligibleDays.size.toDouble() else null
        val avgActive = if (activeDays.isNotEmpty()) totalSot.toDouble() / activeDays.size.toDouble() else null
        // Complete week: all 7 calendar days are in the past (endFri < todayDate) AND all 7 have eligible records
        val isComplete = endFri < todayDate && eligibleDays.size == 7 && missingCount == 0

        return WeekWindowSummary(
            weekStartDate = startSat,
            weekEndDate = endFri,
            label = WeeklyCalendarUtils.formatWeekRangeLabel(startSat, endFri, tz),
            isCurrentWeek = isCurrentWeek,
            isCompleteWeek = isComplete,
            occurredDaysCount = occurred,
            eligibleDaysCount = eligibleDays.size,
            activeDaysCount = activeDays.size,
            confirmedZeroDaysCount = confirmedZeroCount,
            missingDaysCount = missingCount,
            futureDaysCount = futureCount,
            totalScreenOnMs = totalSot,
            avgPerEligibleDayMs = avgEligible,
            avgPerActiveDayMs = avgActive,
            days = days
        )
    }

    fun listHistoricalWeekStartsDesc(
        dailyRows: List<DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        todayDate: String,
        tz: TimeZone = TimeZone.getDefault(),
        recoveredDates: Set<String> = emptySet()
    ): List<String> {
        val currentSat = WeeklyCalendarUtils.startOfSatFriWeek(todayDate, tz)
        val earliest = (dailyRows.map { it.localDate } + trackingEvidenceDates + recoveredDates)
            .filter { it <= todayDate }
            .minOrNull() ?: return listOf(currentSat)
        val firstSat = WeeklyCalendarUtils.startOfSatFriWeek(earliest, tz)
        val result = mutableListOf<String>()
        var cursor = currentSat
        var guard = 0
        while (cursor >= firstSat && guard < 600) {
            result.add(cursor)
            cursor = WeeklyCalendarUtils.shiftLocalDate(cursor, -7, tz)
            guard++
        }
        return result
    }

    fun buildWeeklyOverview(
        selectedWeekStart: String,
        todayDate: String,
        dailyMap: Map<String, DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        liveToday: LiveTodayOverlay?,
        installEpochMs: Long,
        allAppDailyRecords: List<AppDailyRecordRow>,
        dayBasedAvg: DayBasedAverageSnapshot,
        tz: TimeZone = TimeZone.getDefault(),
        recoveredDailyMap: Map<String, com.example.data.db.RecoveredDailyScreenEntity> = emptyMap(),
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE,
        measuredHourlyByDate: Map<String, List<com.example.data.db.HourlyDeviceAggregateEntity>> = emptyMap(),
        recoveredHourlyByDate: Map<String, List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>> = emptyMap(),
        hiddenSystemMsByDate: Map<String, Long> = emptyMap()
    ): WeeklyOverviewSnapshot {
        val week = buildWeekWindowSummary(selectedWeekStart, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz, recoveredDailyMap, displayMode, measuredHourlyByDate, recoveredHourlyByDate, hiddenSystemMsByDate)
        val prevSat = WeeklyCalendarUtils.shiftLocalDate(week.weekStartDate, -7, tz)
        val prevWeek = buildWeekWindowSummary(prevSat, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz, recoveredDailyMap, displayMode, measuredHourlyByDate, recoveredHourlyByDate, hiddenSystemMsByDate)

        val eligible = week.days.filter { it.isEligibleObservation }
        val highest = eligible.maxByOrNull { it.screenOnMs ?: -1L }
        val lowest = if (eligible.size >= 2) eligible.minByOrNull { it.screenOnMs ?: Long.MAX_VALUE } else null

        val prevDeltaMs = if (week.eligibleDaysCount > 0 && prevWeek.eligibleDaysCount > 0) {
            week.totalScreenOnMs - prevWeek.totalScreenOnMs
        } else null
        val prevDeltaPct = if (prevDeltaMs != null && prevWeek.totalScreenOnMs > 0L) {
            (prevDeltaMs.toDouble() / prevWeek.totalScreenOnMs.toDouble()) * 100.0
        } else null

        val matched = computeMatchedWeekComparison(week, prevWeek)

        val completenessText = when {
            week.isCompleteWeek -> "Complete week (7/7 recorded)"
            week.isCurrentWeek -> "Incomplete current week (${week.eligibleDaysCount}/${week.occurredDaysCount} elapsed days recorded, ${week.futureDaysCount} future excluded)"
            week.missingDaysCount > 0 -> "Partial historical week (${week.eligibleDaysCount}/7 recorded, ${week.missingDaysCount} missing)"
            else -> "${week.eligibleDaysCount}/7 recorded"
        }

        // Authoritative tracking coverage: only compute when installEpochMs gives a reliable trackable baseline
        val installDate = if (installEpochMs > 0L) TimeAndFormatUtils.formatLocalDate(installEpochMs, tz) else null
        val (coveragePct, coverageNote) = if (installDate != null) {
            val expectedTrackable = week.days.count {
                it.status != AuthoritativeDayStatus.FUTURE && it.localDate >= installDate
            }
            if (expectedTrackable > 0) {
                val pct = ((week.eligibleDaysCount.toDouble() / expectedTrackable.toDouble()) * 100.0).coerceIn(0.0, 100.0)
                pct to "Coverage: ${week.eligibleDaysCount}/$expectedTrackable trackable days since install (${"%.0f".format(pct)}%)"
            } else {
                null to "Tracking coverage unknown (predates install date)"
            }
        } else {
            null to "Tracking coverage unknown"
        }

        val insights = buildWeeklyInsights(
            week = week,
            prevWeek = prevWeek,
            matched = matched,
            dayBasedAvg = dayBasedAvg,
            dailyMap = dailyMap,
            trackingEvidenceDates = trackingEvidenceDates,
            todayDate = todayDate,
            liveToday = liveToday,
            allAppDailyRecords = allAppDailyRecords,
            tz = tz,
            recoveredDailyMap = recoveredDailyMap,
            displayMode = displayMode
        )

        return WeeklyOverviewSnapshot(
            week = week,
            highestDay = highest,
            lowestDay = lowest,
            previousWeekDeltaMs = prevDeltaMs,
            previousWeekDeltaPct = prevDeltaPct,
            matchedDeltaAvgMs = matched.absoluteAvgDiffMs,
            matchedComparableDays = matched.comparableDaysCount,
            completenessText = completenessText,
            coveragePct = coveragePct,
            coverageNote = coverageNote,
            insights = insights
        )
    }

    /**
     * Section 5 — Day-Based Average Analytics (Saturday through Friday).
     * Uses all eligible historical daily observations grouped strictly by weekday.
     */
    fun buildDayBasedAverages(
        allEligibleDays: List<AuthoritativeDayRecord>
    ): DayBasedAverageSnapshot {
        val grouped = allEligibleDays.groupBy { it.weekdayIndexSatToFri }
        val rawEntries = (0..6).map { wdIdx ->
            val days = grouped[wdIdx].orEmpty()
            val values = days.mapNotNull { it.screenOnMs?.toDouble() }
            val stats = WeeklyStatisticsEngine.computeDescriptiveStats(values)
            val confirmedZeros = days.count { it.status == AuthoritativeDayStatus.CONFIRMED_ZERO }
            val activeCount = days.count { it.isActiveDay }
            WeekdayAverageEntry(
                weekdayIndexSatToFri = wdIdx,
                weekdayName = WeeklyCalendarUtils.WEEKDAY_NAMES_SAT_TO_FRI[wdIdx],
                weekdayShort = WeeklyCalendarUtils.WEEKDAY_SHORTS_SAT_TO_FRI[wdIdx],
                stats = stats,
                confirmedZeroCount = confirmedZeros,
                activeCount = activeCount,
                isHighestAverage = false,
                isLowestAverage = false,
                isMostConsistentByCv = false,
                isLeastConsistentByCv = false,
                isMostConsistentBySd = false,
                isLeastConsistentBySd = false
            )
        }

        val withMean = rawEntries.filter { it.stats.mean != null }
        val highMeanIdx = withMean.maxByOrNull { it.stats.mean!! }?.weekdayIndexSatToFri
        val lowMeanIdx = if (withMean.size >= 2) withMean.minByOrNull { it.stats.mean!! }?.weekdayIndexSatToFri else null

        // Consistency requires at least 3 observations per weekday so we never produce noisy conclusions
        val cvEligible = rawEntries.filter { it.stats.sampleCount >= 3 && it.stats.coefficientOfVariationPct != null }
        val mostCvIdx = if (cvEligible.size >= 2) cvEligible.minByOrNull { it.stats.coefficientOfVariationPct!! }?.weekdayIndexSatToFri else null
        val leastCvIdx = if (cvEligible.size >= 2) cvEligible.maxByOrNull { it.stats.coefficientOfVariationPct!! }?.weekdayIndexSatToFri else null

        val sdEligible = rawEntries.filter { it.stats.sampleCount >= 3 && it.stats.sampleStdDev != null }
        val mostSdIdx = if (sdEligible.size >= 2) sdEligible.minByOrNull { it.stats.sampleStdDev!! }?.weekdayIndexSatToFri else null
        val leastSdIdx = if (sdEligible.size >= 2) sdEligible.maxByOrNull { it.stats.sampleStdDev!! }?.weekdayIndexSatToFri else null

        val annotated = rawEntries.map { e ->
            e.copy(
                isHighestAverage = e.weekdayIndexSatToFri == highMeanIdx,
                isLowestAverage = e.weekdayIndexSatToFri == lowMeanIdx,
                isMostConsistentByCv = e.weekdayIndexSatToFri == mostCvIdx,
                isLeastConsistentByCv = e.weekdayIndexSatToFri == leastCvIdx,
                isMostConsistentBySd = e.weekdayIndexSatToFri == mostSdIdx,
                isLeastConsistentBySd = e.weekdayIndexSatToFri == leastSdIdx
            )
        }

        val highEntry = annotated.firstOrNull { it.isHighestAverage }
        val lowEntry = annotated.firstOrNull { it.isLowestAverage }
        val spread = if (highEntry?.stats?.mean != null && lowEntry?.stats?.mean != null) {
            highEntry.stats.mean - lowEntry.stats.mean
        } else null

        val gapCandidates = annotated.filter { it.stats.sampleCount >= 3 && it.stats.mean != null && it.stats.median != null }
        val maxGapEntry = gapCandidates.maxByOrNull { abs(it.stats.mean!! - it.stats.median!!) }
        val maxGapMs = maxGapEntry?.let { abs(it.stats.mean!! - it.stats.median!!) }

        return DayBasedAverageSnapshot(
            entries = annotated,
            totalEligibleDaysAllTime = allEligibleDays.size,
            highestAvgWeekday = highEntry,
            lowestAvgWeekday = lowEntry,
            highLowSpreadMs = spread,
            mostConsistentByCv = annotated.firstOrNull { it.isMostConsistentByCv },
            leastConsistentByCv = annotated.firstOrNull { it.isLeastConsistentByCv },
            mostConsistentBySd = annotated.firstOrNull { it.isMostConsistentBySd },
            leastConsistentBySd = annotated.firstOrNull { it.isLeastConsistentBySd },
            largestMeanMedianGapWeekday = maxGapEntry,
            largestMeanMedianGapMs = maxGapMs
        )
    }

    /**
     * Section 5.4 — Completely Independent All-Time Daily Usage Duration Distribution.
     * Evaluates every eligible calendar date without weekday grouping using its own filter.
     */
    fun resolveIndependentDistributionRange(
        filter: DistributionHistoryFilter,
        customStart: String,
        customEnd: String,
        allEligibleDays: List<AuthoritativeDayRecord>,
        todayDate: String,
        tz: TimeZone = TimeZone.getDefault()
    ): Pair<String, String> {
        val earliestDate = allEligibleDays.minOfOrNull { it.localDate } ?: todayDate
        return when (filter) {
            DistributionHistoryFilter.ALL_TIME -> earliestDate to todayDate
            DistributionHistoryFilter.LAST_7_DAYS -> WeeklyCalendarUtils.shiftLocalDate(todayDate, -6, tz) to todayDate
            DistributionHistoryFilter.LAST_30_DAYS -> WeeklyCalendarUtils.shiftLocalDate(todayDate, -29, tz) to todayDate
            DistributionHistoryFilter.LAST_90_DAYS -> WeeklyCalendarUtils.shiftLocalDate(todayDate, -89, tz) to todayDate
            DistributionHistoryFilter.LAST_6_MONTHS -> WeeklyCalendarUtils.shiftLocalMonths(todayDate, -6, tz) to todayDate
            DistributionHistoryFilter.LAST_1_YEAR -> WeeklyCalendarUtils.shiftLocalMonths(todayDate, -12, tz) to todayDate
            DistributionHistoryFilter.CUSTOM -> {
                val s = customStart.takeIf { it.length == 10 } ?: earliestDate
                val e = customEnd.takeIf { it.length == 10 } ?: todayDate
                val clampedEnd = minOf(e, todayDate)
                if (s <= clampedEnd) s to clampedEnd else clampedEnd to s
            }
        }
    }

    fun buildIndependentDurationDistribution(
        filter: DistributionHistoryFilter,
        customStart: String,
        customEnd: String,
        dailyMap: Map<String, DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        todayDate: String,
        liveToday: LiveTodayOverlay?,
        tz: TimeZone = TimeZone.getDefault(),
        recoveredDailyMap: Map<String, com.example.data.db.RecoveredDailyScreenEntity> = emptyMap(),
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE,
        measuredHourlyByDate: Map<String, List<com.example.data.db.HourlyDeviceAggregateEntity>> = emptyMap(),
        recoveredHourlyByDate: Map<String, List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>> = emptyMap(),
        hiddenSystemMsByDate: Map<String, Long> = emptyMap()
    ): Triple<String, String, DurationDistributionResult> {
        val allEligible = buildAllEligibleHistoricalDays(dailyMap.values.toList(), trackingEvidenceDates, todayDate, liveToday, tz, recoveredDailyMap, displayMode, measuredHourlyByDate, recoveredHourlyByDate, hiddenSystemMsByDate)
        val (startDate, endDate) = resolveIndependentDistributionRange(filter, customStart, customEnd, allEligible, todayDate, tz)

        val scopedEligible = allEligible.filter { it.localDate in startDate..endDate }
        val eligibleDatesSet = scopedEligible.map { it.localDate }.toSet()
        val spanDates = WeeklyCalendarUtils.datesInInclusiveRange(startDate, minOf(endDate, todayDate), tz)
        val missingCount = spanDates.count { it !in eligibleDatesSet }
        val confirmedZeroCount = scopedEligible.count { it.status == AuthoritativeDayStatus.CONFIRMED_ZERO }

        val dist = WeeklyStatisticsEngine.computeDurationDistribution(
            eligibleDailyRecords = scopedEligible.mapNotNull { d -> d.screenOnMs?.let { d.localDate to it } },
            confirmedZeroCount = confirmedZeroCount,
            missingDaysCount = missingCount
        )
        return Triple(startDate, endDate, dist)
    }

    /**
     * Section 6 — Total Usage Analytics (Actual Usage during Selected Scope).
     * Strictly separates Calendar-Day Average vs Active-Day Average denominators.
     */
    fun buildTotalUsageAnalytics(
        startDate: String,
        endDate: String,
        sortOrder: TotalUsageSortOrder,
        todayDate: String,
        dailyMap: Map<String, DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        liveToday: LiveTodayOverlay?,
        tz: TimeZone = TimeZone.getDefault()
    ): TotalUsageSnapshot {
        val effectiveStart = if (startDate <= endDate) startDate else endDate
        val effectiveEnd = if (startDate <= endDate) endDate else startDate
        val allCalendarDates = WeeklyCalendarUtils.datesInInclusiveRange(effectiveStart, effectiveEnd, tz)
        val allDays = allCalendarDates.map { d ->
            buildAuthoritativeDayRecord(d, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz)
        }

        val eligible = allDays.filter { it.isEligibleObservation }
        val active = eligible.filter { it.isActiveDay }
        val confirmedZeroCount = eligible.count { it.status == AuthoritativeDayStatus.CONFIRMED_ZERO }
        val missingCount = allDays.count { it.status == AuthoritativeDayStatus.MISSING }
        val futureCount = allDays.count { it.status == AuthoritativeDayStatus.FUTURE }

        val totalSot = eligible.sumOf { it.screenOnMs ?: 0L }
        val calendarDayAvg = if (eligible.isNotEmpty()) totalSot.toDouble() / eligible.size.toDouble() else null
        val activeDayAvg = if (active.isNotEmpty()) totalSot.toDouble() / active.size.toDouble() else null

        val highest = eligible.maxByOrNull { it.screenOnMs ?: -1L }
        val lowest = if (eligible.size >= 2) eligible.minByOrNull { it.screenOnMs ?: Long.MAX_VALUE } else null

        val sortedBreakdown = when (sortOrder) {
            TotalUsageSortOrder.DATE_DESC -> eligible.sortedByDescending { it.localDate }
            TotalUsageSortOrder.DURATION_DESC -> eligible.sortedWith(
                compareByDescending<AuthoritativeDayRecord> { it.screenOnMs ?: -1L }.thenByDescending { it.localDate }
            )
            TotalUsageSortOrder.DURATION_ASC -> eligible.sortedWith(
                compareBy<AuthoritativeDayRecord> { it.screenOnMs ?: Long.MAX_VALUE }.thenByDescending { it.localDate }
            )
        }

        // Reuse Section 5.4's exact 12-band calculation engine scoped strictly to Total Usage range
        val dist = WeeklyStatisticsEngine.computeDurationDistribution(
            eligibleDailyRecords = eligible.mapNotNull { d -> d.screenOnMs?.let { d.localDate to it } },
            confirmedZeroCount = confirmedZeroCount,
            missingDaysCount = missingCount
        )

        return TotalUsageSnapshot(
            startDate = effectiveStart,
            endDate = effectiveEnd,
            totalCalendarSpanDays = allDays.size,
            eligibleDaysCount = eligible.size,
            activeDaysCount = active.size,
            confirmedZeroDaysCount = confirmedZeroCount,
            missingDaysCount = missingCount,
            futureDaysCount = futureCount,
            totalScreenOnMs = totalSot,
            calendarDayAverageMs = calendarDayAvg,
            activeDayAverageMs = activeDayAvg,
            highestDay = highest,
            lowestDay = lowest,
            stats = dist.stats,
            dailyBreakdown = sortedBreakdown,
            calendarDays = allDays,
            distribution = dist
        )
    }

    /**
     * Section 7.1 & 12.6E — Matched-Week Comparison.
     * Intersects ONLY identical weekdays (Sat..Fri) that are eligible in BOTH weeks.
     */
    fun computeMatchedWeekComparison(
        targetWeek: WeekWindowSummary,
        baselineWeek: WeekWindowSummary
    ): MatchedWeekComparison {
        val comparablePairs = (0..6).mapNotNull { idx ->
            val t = targetWeek.days.getOrNull(idx)
            val b = baselineWeek.days.getOrNull(idx)
            if (t != null && b != null && t.isEligibleObservation && b.isEligibleObservation) {
                t to b
            } else null
        }
        val count = comparablePairs.size
        val targetSum = comparablePairs.sumOf { it.first.screenOnMs ?: 0L }
        val baseSum = comparablePairs.sumOf { it.second.screenOnMs ?: 0L }
        val targetAvg = if (count > 0) targetSum.toDouble() / count.toDouble() else null
        val baseAvg = if (count > 0) baseSum.toDouble() / count.toDouble() else null
        val absDiff = if (targetAvg != null && baseAvg != null) targetAvg - baseAvg else null
        val pct = if (absDiff != null && baseAvg != null && baseAvg > 0.0) {
            (absDiff / baseAvg) * 100.0
        } else null

        return MatchedWeekComparison(
            comparableDaysCount = count,
            comparableWeekdayShorts = comparablePairs.map { it.first.weekdayShort },
            targetMatchedTotalMs = targetSum,
            baselineMatchedTotalMs = baseSum,
            targetMatchedAvgMs = targetAvg,
            baselineMatchedAvgMs = baseAvg,
            absoluteAvgDiffMs = absDiff,
            percentageChange = pct
        )
    }

    /**
     * Section 7 — Full Weekly Comparison, Weekday-to-Weekday, Multiweek Trends,
     * Moving Averages, Linear Regression, and Historical Extremes.
     */
    fun buildWeeklyComparison(
        targetWeekStart: String,
        baselineWeekStart: String?,
        multiweekSpan: MultiweekSpan,
        customMultiweekStart: String,
        customMultiweekEnd: String,
        todayDate: String,
        dailyMap: Map<String, DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        liveToday: LiveTodayOverlay?,
        tz: TimeZone = TimeZone.getDefault(),
        recoveredDailyMap: Map<String, com.example.data.db.RecoveredDailyScreenEntity> = emptyMap(),
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE,
        measuredHourlyByDate: Map<String, List<com.example.data.db.HourlyDeviceAggregateEntity>> = emptyMap(),
        recoveredHourlyByDate: Map<String, List<com.example.data.db.RecoveredHourlyDeviceScreenEntity>> = emptyMap(),
        hiddenSystemMsByDate: Map<String, Long> = emptyMap()
    ): WeeklyComparisonSnapshot {
        val targetSat = WeeklyCalendarUtils.startOfSatFriWeek(targetWeekStart, tz)
        val baseSat = baselineWeekStart?.let { WeeklyCalendarUtils.startOfSatFriWeek(it, tz) }
            ?: WeeklyCalendarUtils.shiftLocalDate(targetSat, -7, tz)

        val targetWeek = buildWeekWindowSummary(targetSat, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz, recoveredDailyMap, displayMode, measuredHourlyByDate, recoveredHourlyByDate, hiddenSystemMsByDate)
        val baselineWeek = buildWeekWindowSummary(baseSat, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz, recoveredDailyMap, displayMode, measuredHourlyByDate, recoveredHourlyByDate, hiddenSystemMsByDate)

        val actualTotalDiff = if (targetWeek.eligibleDaysCount > 0 && baselineWeek.eligibleDaysCount > 0) {
            targetWeek.totalScreenOnMs - baselineWeek.totalScreenOnMs
        } else null
        val actualTotalPct = if (actualTotalDiff != null && baselineWeek.totalScreenOnMs > 0L) {
            (actualTotalDiff.toDouble() / baselineWeek.totalScreenOnMs.toDouble()) * 100.0
        } else null
        val avgDailyDiff = if (targetWeek.avgPerEligibleDayMs != null && baselineWeek.avgPerEligibleDayMs != null) {
            targetWeek.avgPerEligibleDayMs - baselineWeek.avgPerEligibleDayMs
        } else null
        val activeDaysDiff = if (targetWeek.eligibleDaysCount > 0 && baselineWeek.eligibleDaysCount > 0) {
            targetWeek.activeDaysCount - baselineWeek.activeDaysCount
        } else null
        val isIncompleteComp = !targetWeek.isCompleteWeek || !baselineWeek.isCompleteWeek

        val matched = computeMatchedWeekComparison(targetWeek, baselineWeek)

        // All historical eligible days (strictly excluding targetWeek dates when computing weekday Z-scores / fences!)
        val allEligible = buildAllEligibleHistoricalDays(dailyMap.values.toList(), trackingEvidenceDates, todayDate, liveToday, tz, recoveredDailyMap, displayMode, measuredHourlyByDate, recoveredHourlyByDate, hiddenSystemMsByDate)
        val targetWeekDateSet = targetWeek.days.map { it.localDate }.toSet()

        val weekdayPairs = (0..6).map { idx ->
            val tDay = targetWeek.days[idx]
            val bDay = baselineWeek.days[idx]
            val delta = if (tDay.isEligibleObservation && bDay.isEligibleObservation) {
                (tDay.screenOnMs ?: 0L) - (bDay.screenOnMs ?: 0L)
            } else null
            val deviation = if (tDay.isEligibleObservation && tDay.screenOnMs != null) {
                val historicalSameWeekday = allEligible
                    .filter { it.weekdayIndexSatToFri == idx && it.localDate !in targetWeekDateSet }
                    .mapNotNull { it.screenOnMs }
                WeeklyStatisticsEngine.computeWeekdayDeviation(tDay.screenOnMs, historicalSameWeekday)
            } else null

            WeekdayPairComparisonRow(
                weekdayIndexSatToFri = idx,
                weekdayName = WeeklyCalendarUtils.WEEKDAY_NAMES_SAT_TO_FRI[idx],
                weekdayShort = WeeklyCalendarUtils.WEEKDAY_SHORTS_SAT_TO_FRI[idx],
                targetDay = tDay,
                baselineDay = bDay,
                deltaMs = delta,
                historicalDeviation = deviation
            )
        }

        // Chronological multiweek series
        val recDates = if (displayMode == ScreenTimeDisplayMode.FULL) (recoveredDailyMap.keys + recoveredHourlyByDate.keys) else emptySet()
        val allWeekStartsDesc = listHistoricalWeekStartsDesc(dailyMap.values.toList(), trackingEvidenceDates, todayDate, tz, recDates)
        val allWeekStartsAsc = allWeekStartsDesc.reversed()
        val allWeekSummariesAsc = allWeekStartsAsc.map { sat ->
            buildWeekWindowSummary(sat, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz, recoveredDailyMap, displayMode, measuredHourlyByDate, recoveredHourlyByDate)
        }

        val scopedWeeksAsc = when (multiweekSpan) {
            MultiweekSpan.LAST_4_WEEKS -> allWeekSummariesAsc.takeLast(4)
            MultiweekSpan.LAST_8_WEEKS -> allWeekSummariesAsc.takeLast(8)
            MultiweekSpan.LAST_12_WEEKS -> allWeekSummariesAsc.takeLast(12)
            MultiweekSpan.ALL_WEEKS -> allWeekSummariesAsc
            MultiweekSpan.CUSTOM -> {
                val s = customMultiweekStart.takeIf { it.length == 10 } ?: allWeekSummariesAsc.firstOrNull()?.weekStartDate ?: targetSat
                val e = customMultiweekEnd.takeIf { it.length == 10 } ?: todayDate
                val lo = minOf(s, e)
                val hi = maxOf(s, e)
                allWeekSummariesAsc.filter { it.weekEndDate >= lo && it.weekStartDate <= hi }
            }
        }

        // Compute moving averages across full chronological history so trailing windows at the start of the scoped view remain accurate, then slice
        val allMaPoints = WeeklyStatisticsEngine.computeMovingAverages(
            allWeekSummariesAsc.map { w ->
                MovingAveragePoint(
                    weekStartDate = w.weekStartDate,
                    weekEndDate = w.weekEndDate,
                    isCompleteWeek = w.isCompleteWeek,
                    eligibleDaysInWeek = w.eligibleDaysCount,
                    actualAvgDailyMs = w.avgPerEligibleDayMs,
                    ma4Ms = null,
                    ma8Ms = null,
                    ma12Ms = null,
                    ma4WeeksUsed = 0,
                    ma8WeeksUsed = 0,
                    ma12WeeksUsed = 0
                )
            }
        )
        val scopedStartSet = scopedWeeksAsc.map { it.weekStartDate }.toSet()
        val scopedMaPoints = allMaPoints.filter { it.weekStartDate in scopedStartSet }

        // Linear regression on chronological complete weeks inside the selected multiweek span (never interpolating missing weeks)
        val completePointsForTrend = scopedWeeksAsc.mapIndexedNotNull { idx, w ->
            if (w.isCompleteWeek && w.avgPerEligibleDayMs != null) idx to w.avgPerEligibleDayMs else null
        }
        val linearTrend = WeeklyStatisticsEngine.computeLinearTrend(completePointsForTrend)

        // Historical extremes across complete weeks in the selected multiweek span (or full history if span is short)
        val completeInScope = scopedWeeksAsc.filter { it.isCompleteWeek }
        val extremesPool = if (completeInScope.size >= 2) completeInScope else allWeekSummariesAsc.filter { it.isCompleteWeek }
        val highComplete = extremesPool.maxByOrNull { it.totalScreenOnMs }
        val lowComplete = if (extremesPool.size >= 2) extremesPool.minByOrNull { it.totalScreenOnMs } else null
        val mostActive = extremesPool.maxByOrNull { it.activeDaysCount }

        var maxInc: Pair<WeekWindowSummary, Double>? = null
        var maxDec: Pair<WeekWindowSummary, Double>? = null
        for (i in 1 until extremesPool.size) {
            val prev = extremesPool[i - 1]
            val curr = extremesPool[i]
            // Verify consecutive calendar weeks (7 days apart)
            if (WeeklyCalendarUtils.shiftLocalDate(prev.weekStartDate, 7, tz) == curr.weekStartDate) {
                val prevAvg = prev.avgPerEligibleDayMs
                val currAvg = curr.avgPerEligibleDayMs
                if (prevAvg != null && currAvg != null) {
                    val delta = currAvg - prevAvg
                    if (delta > 0.0 && (maxInc == null || delta > maxInc.second)) {
                        maxInc = curr to delta
                    }
                    if (delta < 0.0 && (maxDec == null || delta < maxDec.second)) {
                        maxDec = curr to delta
                    }
                }
            }
        }
        val rangeLabel = if (extremesPool.isNotEmpty()) {
            "${WeeklyCalendarUtils.formatShortDate(extremesPool.first().weekStartDate, tz)} – ${WeeklyCalendarUtils.formatShortDate(extremesPool.last().weekEndDate, tz)}"
        } else "No complete weeks yet"

        return WeeklyComparisonSnapshot(
            targetWeek = targetWeek,
            baselineWeek = baselineWeek,
            actualTotalDiffMs = actualTotalDiff,
            actualTotalPctChange = actualTotalPct,
            avgDailyDiffMs = avgDailyDiff,
            activeDaysDiff = activeDaysDiff,
            isIncompleteComparison = isIncompleteComp,
            matchedComparison = matched,
            weekdayPairs = weekdayPairs,
            multiweekPoints = scopedMaPoints,
            linearTrend = linearTrend,
            extremes = HistoricalWeekExtremes(
                completeWeeksEvaluated = extremesPool.size,
                dateRangeLabel = rangeLabel,
                highestCompleteWeek = highComplete,
                lowestCompleteWeek = lowComplete,
                mostActiveDaysWeek = mostActive,
                largestIncreaseWeek = maxInc,
                largestDecreaseWeek = maxDec
            )
        )
    }

    /**
     * Section 8 — Application Analytics for a selected date range and metric.
     * Strictly uses metric-specific denominators (e.g. mobile share uses total mobile bytes, never screen time).
     */
    fun buildWeeklyAppAnalytics(
        startDate: String,
        endDate: String,
        metric: WeeklyAppMetric,
        ascending: Boolean,
        includeSystemApps: Boolean,
        allAppDailyRecords: List<AppDailyRecordRow>,
        appLabelResolver: (String) -> String
    ): WeeklyAppAnalyticsSnapshot {
        val scoped = allAppDailyRecords.filter {
            it.localDate in startDate..endDate && (includeSystemApps || it.isSystemApp != true)
        }
        val grouped = scoped.groupBy { it.packageName }

        data class AccApp(
            val pkg: String,
            val appName: String,
            val isSys: Boolean,
            val fgMs: Long,
            val onBatMs: Long,
            val sessions: Int,
            val launches: Int,
            val mah: Double?,
            val energyJ: Double?,
            val mRx: Long?,
            val mTx: Long?,
            val wRx: Long?,
            val wTx: Long?
        )

        val rawApps = grouped.map { (pkg, rows) ->
            val name = rows.firstOrNull { !it.appName.isNullOrBlank() }?.appName ?: appLabelResolver(pkg)
            val isSys = rows.any { it.isSystemApp == true }
            val fgMs = rows.sumOf { it.totalForegroundMs }
            val onBatMs = rows.sumOf { it.onBatteryForegroundMs }
            val sessions = rows.sumOf { it.sessionCount }
            val launches = rows.sumOf { it.launchCount }
            val mahList = rows.mapNotNull { it.attributedMah }
            val mah = if (mahList.isNotEmpty()) mahList.sum() else null
            val eList = rows.mapNotNull { it.attributedEnergyJ }
            val energyJ = if (eList.isNotEmpty()) eList.sum() else null
            val mRxList = rows.mapNotNull { it.mobileRxBytes }
            val mTxList = rows.mapNotNull { it.mobileTxBytes }
            val wRxList = rows.mapNotNull { it.wifiRxBytes }
            val wTxList = rows.mapNotNull { it.wifiTxBytes }
            AccApp(
                pkg = pkg,
                appName = name,
                isSys = isSys,
                fgMs = fgMs,
                onBatMs = onBatMs,
                sessions = sessions,
                launches = launches,
                mah = mah,
                energyJ = energyJ,
                mRx = if (mRxList.isNotEmpty()) mRxList.sum() else null,
                mTx = if (mTxList.isNotEmpty()) mTxList.sum() else null,
                wRx = if (wRxList.isNotEmpty()) wRxList.sum() else null,
                wTx = if (wTxList.isNotEmpty()) wTxList.sum() else null
            )
        }

        fun primaryVal(a: AccApp): Double? = when (metric) {
            WeeklyAppMetric.SCREEN_TIME -> a.fgMs.toDouble()
            WeeklyAppMetric.BATTERY -> a.mah
            WeeklyAppMetric.MOBILE_DATA -> if (a.mRx != null || a.mTx != null) ((a.mRx ?: 0L) + (a.mTx ?: 0L)).toDouble() else null
            WeeklyAppMetric.WIFI_DATA -> if (a.wRx != null || a.wTx != null) ((a.wRx ?: 0L) + (a.wTx ?: 0L)).toDouble() else null
        }

        val withValue = rawApps.filter {
            val v = primaryVal(it)
            v != null && v > 0.0
        }
        val pool = if (withValue.isNotEmpty()) withValue.sumOf { primaryVal(it) ?: 0.0 } else null

        val sorted = if (ascending) {
            withValue.sortedWith(compareBy<AccApp> { primaryVal(it) ?: Double.MAX_VALUE }.thenBy { it.appName.lowercase() })
        } else {
            withValue.sortedWith(compareByDescending<AccApp> { primaryVal(it) ?: -1.0 }.thenBy { it.appName.lowercase() })
        }

        val items = sorted.mapIndexed { idx, a ->
            val pVal = primaryVal(a)
            val share = if (pVal != null && pool != null && pool > 0.0) (pVal / pool) * 100.0 else null
            val mobTot = if (a.mRx != null || a.mTx != null) (a.mRx ?: 0L) + (a.mTx ?: 0L) else null
            val wifiTot = if (a.wRx != null || a.wTx != null) (a.wRx ?: 0L) + (a.wTx ?: 0L) else null
            val intensity = if (a.mah != null && a.onBatMs >= 60_000L) {
                a.mah / (a.onBatMs.toDouble() / 3_600_000.0)
            } else null

            WeeklyAppRankingItem(
                rank = idx + 1,
                packageName = a.pkg,
                appName = a.appName,
                isSystemApp = a.isSys,
                screenOnMs = a.fgMs,
                onBatteryMs = a.onBatMs,
                sessionCount = a.sessions,
                launchCount = a.launches,
                attributedMah = a.mah,
                attributedEnergyJ = a.energyJ,
                batteryIntensityMahPerHour = intensity,
                mobileRxBytes = a.mRx,
                mobileTxBytes = a.mTx,
                mobileTotalBytes = mobTot,
                wifiRxBytes = a.wRx,
                wifiTxBytes = a.wTx,
                wifiTotalBytes = wifiTot,
                primaryMetricValue = pVal,
                shareOfMetricPct = share
            )
        }

        return WeeklyAppAnalyticsSnapshot(
            startDate = startDate,
            endDate = endDate,
            metric = metric,
            totalMetricPool = pool,
            items = items
        )
    }

    /**
     * Section 8.3 — Period-Scoped Application Detail Analytics.
     */
    fun buildWeeklyAppDetail(
        packageName: String,
        startDate: String,
        endDate: String,
        todayDate: String,
        allAppDailyRecords: List<AppDailyRecordRow>,
        dailyMap: Map<String, DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        liveToday: LiveTodayOverlay?,
        appLabelResolver: (String) -> String,
        tz: TimeZone = TimeZone.getDefault()
    ): WeeklyAppDetailSnapshot {
        val periodDates = WeeklyCalendarUtils.datesInInclusiveRange(startDate, endDate, tz)
        val periodDays = periodDates.map { d ->
            buildAuthoritativeDayRecord(d, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz)
        }
        val eligiblePeriodDays = periodDays.filter { it.isEligibleObservation }

        val periodAllApps = allAppDailyRecords.filter { it.localDate in startDate..endDate }
        val appRows = periodAllApps.filter { it.packageName == packageName }
        val appName = appRows.firstOrNull { !it.appName.isNullOrBlank() }?.appName ?: appLabelResolver(packageName)

        val totalFg = appRows.sumOf { it.totalForegroundMs }
        val totalOnBat = appRows.sumOf { it.onBatteryForegroundMs }
        val sessions = appRows.sumOf { it.sessionCount }
        val launches = appRows.sumOf { it.launchCount }
        val mah = appRows.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
        val energyJ = appRows.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum()
        val mRx = appRows.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val mTx = appRows.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val mTot = if (mRx != null || mTx != null) (mRx ?: 0L) + (mTx ?: 0L) else null
        val wRx = appRows.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val wTx = appRows.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val wTot = if (wRx != null || wTx != null) (wRx ?: 0L) + (wTx ?: 0L) else null

        val sysSot = eligiblePeriodDays.sumOf { it.screenOnMs ?: 0L }
        val sysAppMah = periodAllApps.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
        val sysMobile = periodAllApps.mapNotNull { r ->
            if (r.mobileRxBytes != null || r.mobileTxBytes != null) (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L) else null
        }.takeIf { it.isNotEmpty() }?.sum()
        val sysWifi = periodAllApps.mapNotNull { r ->
            if (r.wifiRxBytes != null || r.wifiTxBytes != null) (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L) else null
        }.takeIf { it.isNotEmpty() }?.sum()

        // Previous period of identical day length for historical comparison
        val spanLen = periodDates.size.coerceAtLeast(1)
        val prevEnd = WeeklyCalendarUtils.shiftLocalDate(startDate, -1, tz)
        val prevStart = WeeklyCalendarUtils.shiftLocalDate(prevEnd, -(spanLen - 1), tz)
        val prevAppRows = allAppDailyRecords.filter { it.packageName == packageName && it.localDate in prevStart..prevEnd }
        val prevFg = if (prevAppRows.isNotEmpty()) prevAppRows.sumOf { it.totalForegroundMs } else null
        val prevDelta = prevFg?.let { totalFg - it }
        val prevPct = if (prevDelta != null && prevFg != null && prevFg > 0L) (prevDelta.toDouble() / prevFg.toDouble()) * 100.0 else null

        val rowByDate = appRows.associateBy { it.localDate }
        val dailyTrend = periodDates.filter { it <= todayDate }.map { d ->
            val r = rowByDate[d]
            val idx = WeeklyCalendarUtils.weekdayIndexSatToFri(d, tz)
            WeeklyAppDayPoint(
                localDate = d,
                weekdayShort = WeeklyCalendarUtils.WEEKDAY_SHORTS_SAT_TO_FRI[idx],
                screenOnMs = r?.totalForegroundMs ?: 0L,
                attributedMah = r?.attributedMah,
                mobileBytes = if (r?.mobileRxBytes != null || r?.mobileTxBytes != null) (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L) else null,
                wifiBytes = if (r?.wifiRxBytes != null || r?.wifiTxBytes != null) (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L) else null
            )
        }

        val availParts = buildList {
            if (mah != null) add("Battery")
            if (wTot != null || mTot != null) add("Network")
        }
        val availNote = if (availParts.isEmpty()) {
            "Foreground time recorded; battery and network attribution unavailable for this range."
        } else {
            "Attributed metrics available: Foreground Time, ${availParts.joinToString(", ")}."
        }

        return WeeklyAppDetailSnapshot(
            packageName = packageName,
            appName = appName,
            startDate = startDate,
            endDate = endDate,
            eligibleDaysInPeriod = eligiblePeriodDays.size,
            activeDaysForApp = appRows.count { it.totalForegroundMs > 0L },
            totalScreenOnMs = totalFg,
            avgDailyScreenOnMs = if (eligiblePeriodDays.isNotEmpty()) totalFg.toDouble() / eligiblePeriodDays.size.toDouble() else null,
            shareOfSystemScreenOnPct = if (sysSot > 0L) (totalFg.toDouble() / sysSot.toDouble()) * 100.0 else null,
            attributedMah = mah,
            shareOfSystemBatteryPct = if (mah != null && sysAppMah != null && sysAppMah > 0.0) (mah / sysAppMah) * 100.0 else null,
            batteryIntensityMahPerHour = if (mah != null && totalOnBat >= 60_000L) mah / (totalOnBat.toDouble() / 3_600_000.0) else null,
            attributedEnergyJ = energyJ,
            mobileRxBytes = mRx,
            mobileTxBytes = mTx,
            mobileTotalBytes = mTot,
            shareOfSystemMobilePct = if (mTot != null && sysMobile != null && sysMobile > 0L) (mTot.toDouble() / sysMobile.toDouble()) * 100.0 else null,
            wifiRxBytes = wRx,
            wifiTxBytes = wTx,
            wifiTotalBytes = wTot,
            shareOfSystemWifiPct = if (wTot != null && sysWifi != null && sysWifi > 0L) (wTot.toDouble() / sysWifi.toDouble()) * 100.0 else null,
            sessionsCount = sessions,
            launchesCount = launches,
            prevPeriodScreenOnDeltaMs = prevDelta,
            prevPeriodScreenOnDeltaPct = prevPct,
            attributionAvailabilityNote = availNote,
            dailyTrend = dailyTrend
        )
    }

    /**
     * Section 9 — Resource Analytics (7 Lenses: All, Screen Time, Battery, Mobile, Wi-Fi, Charging, Discharging).
     * Precisely intersects charging/discharging sessions across period date boundaries.
     */
    fun sliceBatterySessionsForPeriod(
        sessions: List<BatterySessionEntity>,
        sessionType: String,
        periodStartEpochMs: Long,
        periodEndEpochMs: Long,
        nowMs: Long
    ): SessionAggregateMetrics {
        val clipped = mutableListOf<SlicedBatterySession>()
        for (s in sessions) {
            if (s.sessionType != sessionType) continue
            val rawStart = s.startTime
            val rawEnd = s.endTime ?: max(s.startTime + s.durationMs + s.totalGapMs, nowMs).coerceAtMost(nowMs)
            if (rawEnd <= periodStartEpochMs || rawStart >= periodEndEpochMs) continue

            val cStart = max(rawStart, periodStartEpochMs)
            val cEnd = min(rawEnd, periodEndEpochMs)
            val overlapWallMs = (cEnd - cStart).coerceAtLeast(0L)
            if (overlapWallMs <= 0L) continue

            val rawWallMs = (rawEnd - rawStart).coerceAtLeast(1L)
            val wasClipped = cStart > rawStart || cEnd < rawEnd
            val ratio = (overlapWallMs.toDouble() / rawWallMs.toDouble()).coerceIn(0.0, 1.0)
            // Respect segment-isolated durationMs when intact, scaled proportionally if clipped at boundary
            val clippedDurMs = if (!wasClipped && s.durationMs > 0L) s.durationMs else {
                val baseDur = if (s.durationMs > 0L) s.durationMs else rawWallMs
                (baseDur.toDouble() * ratio).roundToLong().coerceAtLeast(1L)
            }
            val clippedMah = s.deltaMah?.let { if (!wasClipped) it else it * ratio }

            clipped.add(
                SlicedBatterySession(
                    sessionId = s.id,
                    sessionType = s.sessionType,
                    clippedStartMs = cStart,
                    clippedEndMs = cEnd,
                    clippedDurationMs = clippedDurMs,
                    initialPct = s.initialPct,
                    finalPct = s.finalPct,
                    deltaMah = clippedMah,
                    avgPowerW = s.avgPowerW,
                    powerSource = s.powerSource,
                    wasClippedAtBoundary = wasClipped
                )
            )
        }
        val sortedDesc = clipped.sortedByDescending { it.clippedStartMs }
        val durStats = WeeklyStatisticsEngine.computeDescriptiveStats(sortedDesc.map { it.clippedDurationMs.toDouble() })
        val totalMah = sortedDesc.mapNotNull { it.deltaMah }.takeIf { it.isNotEmpty() }?.sum()
        val avgPwr = sortedDesc.mapNotNull { it.avgPowerW }.takeIf { it.isNotEmpty() }?.average()

        return SessionAggregateMetrics(
            sessionType = sessionType,
            sessionCount = sortedDesc.size,
            totalDurationMs = sortedDesc.sumOf { it.clippedDurationMs },
            meanDurationMs = durStats.mean,
            medianDurationMs = durStats.median,
            totalDeltaMah = totalMah,
            avgPowerW = avgPwr,
            sessions = sortedDesc
        )
    }

    fun buildWeeklyResourceAnalytics(
        startDate: String,
        endDate: String,
        todayDate: String,
        nowMs: Long,
        includeSystemApps: Boolean,
        dailyMap: Map<String, DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        liveToday: LiveTodayOverlay?,
        allAppDailyRecords: List<AppDailyRecordRow>,
        allBatterySessions: List<BatterySessionEntity>,
        appLabelResolver: (String) -> String,
        tz: TimeZone = TimeZone.getDefault()
    ): WeeklyResourceSnapshot {
        val dates = WeeklyCalendarUtils.datesInInclusiveRange(startDate, endDate, tz)
        val days = dates.map { d ->
            buildAuthoritativeDayRecord(d, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz)
        }
        val eligible = days.filter { it.isEligibleObservation }
        val active = eligible.filter { it.isActiveDay }
        val confirmedZero = eligible.count { it.status == AuthoritativeDayStatus.CONFIRMED_ZERO }

        val totalSot = eligible.sumOf { it.screenOnMs ?: 0L }
        val sotPerEligible = if (eligible.isNotEmpty()) totalSot.toDouble() / eligible.size.toDouble() else null
        val sotPerActive = if (active.isNotEmpty()) totalSot.toDouble() / active.size.toDouble() else null
        val highSotDay = eligible.maxByOrNull { it.screenOnMs ?: -1L }

        val totalWholeMah = eligible.mapNotNull { it.wholeDeviceDischargeMah }.takeIf { it.isNotEmpty() }?.sum()
        val totalAppMah = eligible.mapNotNull { it.appAttributedMah }.takeIf { it.isNotEmpty() }?.sum()
        val totalEnergyJ = eligible.mapNotNull { it.totalEnergyJ }.takeIf { it.isNotEmpty() }?.sum()
        val mahPerEligible = if (totalWholeMah != null && eligible.isNotEmpty()) totalWholeMah / eligible.size.toDouble() else null

        val mRx = eligible.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val mTx = eligible.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val mTot = if (mRx != null || mTx != null) (mRx ?: 0L) + (mTx ?: 0L) else null
        val mPerEligible = if (mTot != null && eligible.isNotEmpty()) mTot.toDouble() / eligible.size.toDouble() else null

        val wRx = eligible.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val wTx = eligible.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val wTot = if (wRx != null || wTx != null) (wRx ?: 0L) + (wTx ?: 0L) else null
        val wPerEligible = if (wTot != null && eligible.isNotEmpty()) wTot.toDouble() / eligible.size.toDouble() else null

        val periodStartMs = TimeAndFormatUtils.parseLocalDateStartMs(startDate, tz)
        val periodEndMs = min(TimeAndFormatUtils.parseLocalDateEndMs(endDate, tz), nowMs)
        val charging = sliceBatterySessionsForPeriod(allBatterySessions, SessionTypes.CHARGING, periodStartMs, periodEndMs, nowMs)
        val discharging = sliceBatterySessionsForPeriod(allBatterySessions, SessionTypes.DISCHARGING, periodStartMs, periodEndMs, nowMs)

        val topScreen = buildWeeklyAppAnalytics(startDate, endDate, WeeklyAppMetric.SCREEN_TIME, false, includeSystemApps, allAppDailyRecords, appLabelResolver).items
        val topBat = buildWeeklyAppAnalytics(startDate, endDate, WeeklyAppMetric.BATTERY, false, includeSystemApps, allAppDailyRecords, appLabelResolver).items
        val topMob = buildWeeklyAppAnalytics(startDate, endDate, WeeklyAppMetric.MOBILE_DATA, false, includeSystemApps, allAppDailyRecords, appLabelResolver).items
        val topWifi = buildWeeklyAppAnalytics(startDate, endDate, WeeklyAppMetric.WIFI_DATA, false, includeSystemApps, allAppDailyRecords, appLabelResolver).items

        return WeeklyResourceSnapshot(
            startDate = startDate,
            endDate = endDate,
            eligibleDaysCount = eligible.size,
            activeDaysCount = active.size,
            confirmedZeroDaysCount = confirmedZero,
            totalScreenOnMs = totalSot,
            screenOnPerEligibleDayMs = sotPerEligible,
            screenOnPerActiveDayMs = sotPerActive,
            highestScreenOnDay = highSotDay,
            totalWholeDeviceMah = totalWholeMah,
            totalAppAttributedMah = totalAppMah,
            totalEnergyJ = totalEnergyJ,
            mahPerEligibleDay = mahPerEligible,
            totalMobileRxBytes = mRx,
            totalMobileTxBytes = mTx,
            totalMobileBytes = mTot,
            mobilePerEligibleDayBytes = mPerEligible,
            totalWifiRxBytes = wRx,
            totalWifiTxBytes = wTx,
            totalWifiBytes = wTot,
            wifiPerEligibleDayBytes = wPerEligible,
            chargingMetrics = charging,
            dischargingMetrics = discharging,
            dailySeries = days,
            topScreenApps = topScreen.take(10),
            topBatteryApps = topBat.take(10),
            topMobileApps = topMob.take(10),
            topWifiApps = topWifi.take(10),
            allResourceApps = topScreen.take(12)
        )
    }

    /**
     * Section 10 — Intelligent Weekly Insights.
     * Strictly data-backed, numerically accurate, completeness-aware, and suppressed when sample is insufficient.
     */
    fun buildWeeklyInsights(
        week: WeekWindowSummary,
        prevWeek: WeekWindowSummary,
        matched: MatchedWeekComparison,
        dayBasedAvg: DayBasedAverageSnapshot,
        dailyMap: Map<String, DailyAggregateEntity>,
        trackingEvidenceDates: Set<String>,
        todayDate: String,
        liveToday: LiveTodayOverlay?,
        allAppDailyRecords: List<AppDailyRecordRow>,
        tz: TimeZone = TimeZone.getDefault(),
        recoveredDailyMap: Map<String, com.example.data.db.RecoveredDailyScreenEntity> = emptyMap(),
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE
    ): List<WeeklyInsightItem> {
        val insights = mutableListOf<WeeklyInsightItem>()
        val eligible = week.days.filter { it.isEligibleObservation }
        if (eligible.isEmpty()) return insights

        // 1. Highest-usage day of the selected week
        val highDay = eligible.maxByOrNull { it.screenOnMs ?: -1L }
        if (highDay != null && (highDay.screenOnMs ?: 0L) > 0L) {
            val scopeNote = if (week.isCompleteWeek) "this week" else "so far (${week.eligibleDaysCount} recorded days)"
            insights.add(
                WeeklyInsightItem(
                    title = "Peak Day",
                    highlightValue = "${highDay.weekdayName} · ${TimeAndFormatUtils.formatDurationSeconds(highDay.screenOnMs!!)}",
                    detail = "Highest recorded screen-on time $scopeNote (${WeeklyCalendarUtils.formatShortDate(highDay.localDate, tz)}).",
                    tone = InsightTone.INFO
                )
            )
        }

        // 2. Matched-week comparison vs previous week (completeness-aware!)
        if (matched.comparableDaysCount >= 2 && matched.absoluteAvgDiffMs != null && matched.baselineMatchedAvgMs != null && matched.baselineMatchedAvgMs > 0.0) {
            val diffMs = matched.absoluteAvgDiffMs
            val pct = matched.percentageChange ?: 0.0
            if (abs(pct) >= 3.0) {
                val verb = if (diffMs > 0) "higher" else "lower"
                val sign = if (diffMs > 0) "+" else "-"
                insights.add(
                    WeeklyInsightItem(
                        title = "Matched Week-over-Week",
                        highlightValue = "$sign${TimeAndFormatUtils.formatRemainingHoursMinutes(abs(diffMs).roundToLong())}/day (${"%+.1f%%".format(pct)})",
                        detail = "Across ${matched.comparableDaysCount} matched weekdays (${matched.comparableWeekdayShorts.joinToString(", ")}), daily average was $verb than the previous week.",
                        tone = if (diffMs > 0) InsightTone.WARNING else InsightTone.POSITIVE
                    )
                )
            }
        }

        // 3. Largest weekday deviation vs leave-one-out historical weekday average
        val allEligible = buildAllEligibleHistoricalDays(dailyMap.values.toList(), trackingEvidenceDates, todayDate, liveToday, tz)
        val weekDates = week.days.map { it.localDate }.toSet()
        val deviations = eligible.mapNotNull { d ->
            val actual = d.screenOnMs ?: return@mapNotNull null
            val hist = allEligible
                .filter { it.weekdayIndexSatToFri == d.weekdayIndexSatToFri && it.localDate !in weekDates }
                .mapNotNull { it.screenOnMs }
            if (hist.size < 3) return@mapNotNull null
            val dev = WeeklyStatisticsEngine.computeWeekdayDeviation(actual, hist)
            dev.deltaMs?.let { Triple(d, dev, abs(it)) }
        }
        val topDev = deviations.maxByOrNull { it.third }
        if (topDev != null && topDev.third >= 30L * 60_000L) {
            val (day, dev, _) = topDev
            val delta = dev.deltaMs!!
            val dir = if (delta > 0) "higher" else "lower"
            val zPart = dev.zScore?.let { " (Z = ${"%+.2f".format(it)})" } ?: ""
            insights.add(
                WeeklyInsightItem(
                    title = "Historical Weekday Deviation",
                    highlightValue = "${day.weekdayName}: ${if (delta > 0) "+" else "-"}${TimeAndFormatUtils.formatRemainingHoursMinutes(abs(delta).roundToLong())}",
                    detail = "${day.weekdayName} usage was $dir than your historical ${day.weekdayName} mean of ${TimeAndFormatUtils.formatRemainingHoursMinutes(dev.historicalMeanMs?.roundToLong())} (n = ${dev.historicalSampleCount} prior ${day.weekdayName}s)$zPart.",
                    tone = if (dev.unusualFlag == UnusualUsageFlag.UNUSUALLY_HIGH) InsightTone.WARNING else InsightTone.INFO
                )
            )
        }

        // 4. Top app share of attributed screen time in this week
        val weekApps = allAppDailyRecords.filter { it.localDate in week.weekStartDate..week.weekEndDate }
        val appTotals = weekApps.groupBy { it.packageName }.mapValues { (_, r) ->
            (r.firstOrNull { !it.appName.isNullOrBlank() }?.appName ?: r.first().packageName) to r.sumOf { it.totalForegroundMs }
        }
        val totalAttrFg = appTotals.values.sumOf { it.second }
        val topApp = appTotals.values.maxByOrNull { it.second }
        if (topApp != null && totalAttrFg > 0L) {
            val share = (topApp.second.toDouble() / totalAttrFg.toDouble()) * 100.0
            if (share >= 20.0) {
                insights.add(
                    WeeklyInsightItem(
                        title = "Leading Application",
                        highlightValue = "${topApp.first} · ${"%.1f%%".format(share)}",
                        detail = "Contributed ${TimeAndFormatUtils.formatDurationSeconds(topApp.second)} of attributed screen time during this week.",
                        tone = InsightTone.INFO
                    )
                )
            }
        }

        // 5. Recent 4-week complete-week benchmark comparison
        val priorComplete4 = (1..4).mapNotNull { offset ->
            val sat = WeeklyCalendarUtils.shiftLocalDate(week.weekStartDate, -7 * offset, tz)
            val w = buildWeekWindowSummary(sat, todayDate, dailyMap, trackingEvidenceDates, liveToday, tz, recoveredDailyMap, displayMode)
            if (w.isCompleteWeek && w.avgPerEligibleDayMs != null) w.avgPerEligibleDayMs else null
        }
        if (priorComplete4.size >= 3 && week.avgPerEligibleDayMs != null) {
            val avg4 = priorComplete4.average()
            val diff = week.avgPerEligibleDayMs - avg4
            if (abs(diff) >= 15L * 60_000L && avg4 > 0.0) {
                val rel = if (diff > 0) "above" else "below"
                insights.add(
                    WeeklyInsightItem(
                        title = "4-Week Benchmark",
                        highlightValue = "${if (diff > 0) "+" else "-"}${TimeAndFormatUtils.formatRemainingHoursMinutes(abs(diff).roundToLong())}/day",
                        detail = "Selected week's daily average is $rel your recent ${priorComplete4.size}-week complete average (${TimeAndFormatUtils.formatRemainingHoursMinutes(avg4.roundToLong())}/day).",
                        tone = if (diff > 0) InsightTone.WARNING else InsightTone.POSITIVE
                    )
                )
            }
        }

        // 6. Consistency observation (CV-based) if enough weekday samples exist
        val mostCon = dayBasedAvg.mostConsistentByCv
        val leastCon = dayBasedAvg.leastConsistentByCv
        if (mostCon?.stats?.coefficientOfVariationPct != null && leastCon?.stats?.coefficientOfVariationPct != null &&
            mostCon.weekdayIndexSatToFri != leastCon.weekdayIndexSatToFri
        ) {
            insights.add(
                WeeklyInsightItem(
                    title = "Weekday Consistency (CV)",
                    highlightValue = "${mostCon.weekdayShort} ${"%.1f%%".format(mostCon.stats.coefficientOfVariationPct)} vs ${leastCon.weekdayShort} ${"%.1f%%".format(leastCon.stats.coefficientOfVariationPct)}",
                    detail = "${mostCon.weekdayName} shows the lowest relative variation (n = ${mostCon.stats.sampleCount}), while ${leastCon.weekdayName} varies most (n = ${leastCon.stats.sampleCount}).",
                    tone = InsightTone.POSITIVE
                )
            )
        }

        return insights.take(5)
    }
}
