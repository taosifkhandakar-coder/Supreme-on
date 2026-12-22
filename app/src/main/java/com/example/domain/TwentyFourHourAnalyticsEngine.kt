package com.example.domain

import com.example.data.db.AppDailyRecordRow
import com.example.data.db.AppIdentityEntity
import com.example.data.db.DailyDateMetricRow
import com.example.data.db.DailyDateScreenRow
import com.example.data.db.DateHourAppMetricRow
import com.example.data.db.DateHourAppMetricWithNameRow
import com.example.data.db.DateHourAppTotalRow
import com.example.data.db.DateHourDeviceMetricRow
import com.example.data.db.DateHourScreenRow
import com.example.data.db.HourlyAppInRangeRow
import com.example.data.db.HourlyAppMetricInRangeRow
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class UsageMetricFilter(val label: String) {
    TIME("Time"),
    BATTERY_USED("Battery Used"),
    NETWORK_USED("Network Used"),
    ALL("All")
}

/**
 * Pure, deterministic analytics engine for:
 * - Fix 4: App usage percentage = App Foreground Time (current filter) / Total Screen-On Time (current filter)
 * - Improve 1 (24H):
 *   Part One — Long-term 24-Hour Usage Profile (average screen-on time per clock hour across
 *              all included calendar days from earliest tracking record through today, bar scaled to 60 min).
 *   Part Two — Total Hourly Timeline (exact chronological hourly totals for any selected days or range,
 *              plus Top 3 apps with foreground duration, attributed mAh when available, and on-battery duration).
 */
object TwentyFourHourAnalyticsEngine {

    const val ONE_HOUR_MS: Long = 3_600_000L

    /**
     * Fix 4: Total time of app used (current filter settings) / Total screen on time (current filter settings).
     * Returns null when totalScreenOnMs <= 0 so callers never divide by zero or invent percentages.
     */
    fun computeAppUsagePercentageOfSot(
        appForegroundMs: Long,
        totalScreenOnMs: Long
    ): Double? {
        if (totalScreenOnMs <= 0L) return null
        val safeApp = appForegroundMs.coerceAtLeast(0L)
        return (safeApp.toDouble() / totalScreenOnMs.toDouble() * 100.0).coerceIn(0.0, 100.0)
    }

    /** Formats local clock-hour interval: e.g. 0 -> "00:00–01:00", 23 -> "23:00–00:00". */
    fun formatClockHourInterval(hourOfDay: Int): String {
        val h = hourOfDay.coerceIn(0, 23)
        val next = (h + 1) % 24
        return String.format(Locale.US, "%02d:00–%02d:00", h, next)
    }

    /** Inclusive local calendar day count between [startDate] and [endDate] (YYYY-MM-DD), DST-safe. */
    fun countInclusiveCalendarDays(
        startDate: String,
        endDate: String,
        tz: TimeZone = TimeZone.getDefault()
    ): Int {
        if (startDate.length != 10 || endDate.length != 10) return 1
        val s = if (startDate <= endDate) startDate else endDate
        val e = if (startDate <= endDate) endDate else startDate
        if (s == e) return 1

        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = TimeAndFormatUtils.parseLocalDateStartMs(s, tz)
        // Set to noon to remain completely immune to DST 23h/25h transitions
        cal.set(Calendar.HOUR_OF_DAY, 12)
        val startNoon = cal.timeInMillis

        cal.timeInMillis = TimeAndFormatUtils.parseLocalDateStartMs(e, tz)
        cal.set(Calendar.HOUR_OF_DAY, 12)
        val endNoon = cal.timeInMillis

        val diffDays = Math.round((endNoon - startNoon) / 86_400_000.0).toInt()
        return (diffDays + 1).coerceAtLeast(1)
    }

    /** Shifts a YYYY-MM-DD local date string by [deltaDays] cleanly in local time zone. */
    fun shiftLocalDate(
        localDate: String,
        deltaDays: Int,
        tz: TimeZone = TimeZone.getDefault()
    ): String {
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = TimeAndFormatUtils.parseLocalDateStartMs(localDate, tz)
        cal.set(Calendar.HOUR_OF_DAY, 12)
        cal.add(Calendar.DAY_OF_MONTH, deltaDays)
        return TimeAndFormatUtils.formatLocalDate(cal.timeInMillis, tz)
    }

    /** Expands an inclusive YYYY-MM-DD range [startDate..endDate] clamped to <= [todayDate]. */
    fun expandLocalDateRange(
        startDate: String,
        endDate: String,
        todayDate: String = TimeAndFormatUtils.todayLocalDate(),
        tz: TimeZone = TimeZone.getDefault()
    ): Set<String> {
        if (startDate.length != 10 || endDate.length != 10) return emptySet()
        val rawS = minOf(startDate, endDate)
        val rawE = maxOf(startDate, endDate)
        val clampedE = minOf(rawE, todayDate)
        if (rawS > clampedE) return emptySet()
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = TimeAndFormatUtils.parseLocalDateStartMs(rawS, tz)
            set(Calendar.HOUR_OF_DAY, 12)
        }
        val result = LinkedHashSet<String>()
        var guard = 0
        while (guard < 3660) {
            val cur = TimeAndFormatUtils.formatLocalDate(cal.timeInMillis, tz)
            if (cur > clampedE) break
            result.add(cur)
            cal.add(Calendar.DAY_OF_MONTH, 1)
            guard++
        }
        return result
    }

    /**
     * Part One: Computes the complete 24-Hour Usage Profile across the entire tracking period
     * from the earliest available tracking-coverage or screen-time record through [todayDate].
     *
     * Formula for every clock hour h (0..23):
     *   avgScreenOnMs[h] = totalRecordedScreenOnMsDuringHour[h] / totalCalendarDays
     *   barFractionOf60Min[h] = (avgScreenOnMs[h] / 60 min).coerceIn(0..1)
     */
    fun buildUsageProfile(
        allHourlyDevice: List<DateHourScreenRow>,
        allHourlyAppTotals: List<DateHourAppTotalRow>,
        allDailyRecords: List<DailyDateScreenRow>,
        todayLiveOpenHourlyMs: List<Long>,
        todayDate: String,
        installEpochMs: Long,
        tz: TimeZone = TimeZone.getDefault(),
        includedDates: Set<String>? = null
    ): TwentyFourHourProfile {
        val devByDateHour = HashMap<Pair<String, Int>, Long>(allHourlyDevice.size)
        for (row in allHourlyDevice) {
            if (row.hourOfDay in 0..23 && row.localDate <= todayDate && (includedDates == null || row.localDate in includedDates)) {
                val key = row.localDate to row.hourOfDay
                devByDateHour[key] = maxOf(devByDateHour[key] ?: 0L, row.screenOnMs.coerceIn(0L, ONE_HOUR_MS))
            }
        }

        val appByDateHour = HashMap<Pair<String, Int>, Long>(allHourlyAppTotals.size)
        for (row in allHourlyAppTotals) {
            if (row.hourOfDay in 0..23 && row.localDate <= todayDate && (includedDates == null || row.localDate in includedDates)) {
                val key = row.localDate to row.hourOfDay
                appByDateHour[key] = maxOf(appByDateHour[key] ?: 0L, row.totalForegroundMs.coerceIn(0L, ONE_HOUR_MS))
            }
        }

        // Collect all unique (date, hour) pairs that have recorded hourly data or live open screen-on today
        val allDateHours = HashSet<Pair<String, Int>>(devByDateHour.size + appByDateHour.size + 24)
        allDateHours.addAll(devByDateHour.keys)
        allDateHours.addAll(appByDateHour.keys)
        if (includedDates == null || todayDate in includedDates) {
            for (h in 0..23) {
                if (todayLiveOpenHourlyMs.getOrElse(h) { 0L } > 0L) {
                    allDateHours.add(todayDate to h)
                }
            }
        }

        // Track dates that have detailed hourly records vs older daily-only records
        val datesWithHourlyRecords = HashSet<String>()
        val perHourTotalsMs = LongArray(24)
        for ((date, h) in allDateHours) {
            val committedDev = devByDateHour[date to h] ?: 0L
            val committedApp = appByDateHour[date to h] ?: 0L
            val liveOpen = if (date == todayDate && (includedDates == null || todayDate in includedDates)) {
                todayLiveOpenHourlyMs.getOrElse(h) { 0L }.coerceAtLeast(0L)
            } else 0L
            val effective = maxOf(committedDev + liveOpen, committedApp).coerceIn(0L, ONE_HOUR_MS)
            if (effective > 0L) {
                datesWithHourlyRecords.add(date)
                perHourTotalsMs[h] += effective
            }
        }

        val dailyOnlyDates = allDailyRecords.filter { d ->
            d.localDate <= todayDate &&
                (includedDates == null || d.localDate in includedDates) &&
                d.screenOnMs > 0L &&
                d.localDate !in datesWithHourlyRecords
        }

        // Count ONLY dates that actually have recorded data (ignore deleted/empty dates & install date without data)
        val activeDataDates = HashSet<String>(datesWithHourlyRecords.size + dailyOnlyDates.size)
        activeDataDates.addAll(datesWithHourlyRecords)
        for (d in dailyOnlyDates) {
            activeDataDates.add(d.localDate)
        }

        val startDate = activeDataDates.minOrNull() ?: includedDates?.minOrNull() ?: todayDate
        val endDate = activeDataDates.maxOrNull() ?: includedDates?.maxOrNull() ?: todayDate
        val totalCalendarDays = if (includedDates != null) includedDates.size else activeDataDates.size.coerceAtLeast(1)
        val divisorDays = totalCalendarDays.coerceAtLeast(1)

        val totalRecordedHourlyMs = perHourTotalsMs.sum()
        val avgDailyMs = if (activeDataDates.isNotEmpty()) totalRecordedHourlyMs / divisorDays else 0L

        var peakHour: Int? = null
        var peakAvgMs = 0L
        val buckets = (0..23).map { h ->
            val totalH = perHourTotalsMs[h]
            val avgH = totalH / divisorDays
            if (totalH > 0L && (peakHour == null || totalH > perHourTotalsMs[peakHour!!])) {
                peakHour = h
                peakAvgMs = avgH
            }
            val sharePct = if (totalRecordedHourlyMs > 0L) {
                (totalH.toDouble() / totalRecordedHourlyMs.toDouble()) * 100.0
            } else 0.0
            val barFrac60 = (avgH.toDouble() / ONE_HOUR_MS.toDouble()).coerceIn(0.0, 1.0).toFloat()
            ProfileHourBucket(
                hourOfDay = h,
                intervalLabel = formatClockHourInterval(h),
                totalRecordedMs = totalH,
                averageScreenOnMs = avgH,
                shareOfTotalPct = sharePct,
                barFractionOf60Min = barFrac60,
                isPeak = false // set after peak is identified
            )
        }

        val finalBuckets = buckets.map { b ->
            if (peakHour != null && b.hourOfDay == peakHour) b.copy(isPeak = true) else b
        }

        return TwentyFourHourProfile(
            startDate = startDate,
            endDate = endDate,
            totalCalendarDays = totalCalendarDays,
            averageDailyScreenOnMs = avgDailyMs,
            totalRecordedHourlyScreenOnMs = totalRecordedHourlyMs,
            peakHour = peakHour,
            peakHourIntervalLabel = peakHour?.let { formatClockHourInterval(it) },
            peakHourAverageMs = peakAvgMs,
            hours = finalBuckets,
            dailyOnlyDatesCount = dailyOnlyDates.size,
            detailedHourlyDaysCount = datesWithHourlyRecords.size
        )
    }

    /**
     * Part Two: Builds the chronological Total Hourly Timeline for a selected single date
     * or multi-day range [startDate..endDate].
     *
     * Always emits all 24 clock hours (00:00–01:00 through 23:00–00:00) with TOTAL recorded
     * screen-on duration (NOT average) and up to Top 3 apps with real recorded foreground,
     * attributed mAh (when available), and on-battery attribution duration (when available).
     */
    fun buildTotalHourlyTimeline(
        startDate: String,
        endDate: String,
        hourlyDeviceInRange: List<DateHourScreenRow>,
        hourlyAppsInRange: List<HourlyAppInRangeRow>,
        dailyRecordsInRange: List<DailyDateScreenRow>,
        todayDate: String,
        currentLocalHour: Int,
        todayLiveOpenHourlyMs: List<Long>,
        liveActivePkg: String?,
        liveActiveAppName: String?,
        liveActiveSessionElapsedMs: Long,
        liveActiveSessionOnBatMs: Long,
        liveActiveSessionMah: Double?,
        appLabelResolver: (String) -> String,
        tz: TimeZone = TimeZone.getDefault(),
        includedDates: Set<String>? = null
    ): TotalHourlyTimeline {
        val normStart = includedDates?.minOrNull() ?: if (startDate <= endDate) startDate else endDate
        val normEnd = includedDates?.maxOrNull() ?: if (startDate <= endDate) endDate else startDate
        val dayCount = if (includedDates != null) includedDates.size else countInclusiveCalendarDays(normStart, normEnd, tz)
        val scaleDayCount = dayCount.coerceAtLeast(1)
        val includesToday = if (includedDates != null) todayDate in includedDates else (todayDate >= normStart && todayDate <= normEnd)

        // Per-(date, hour) reconciliation so multi-day range sums exact daily hourly totals consistently
        val devByDateHour = HashMap<Pair<String, Int>, Long>()
        for (row in hourlyDeviceInRange) {
            if (row.hourOfDay in 0..23 && (includedDates == null || row.localDate in includedDates)) {
                val k = row.localDate to row.hourOfDay
                devByDateHour[k] = maxOf(devByDateHour[k] ?: 0L, row.screenOnMs.coerceIn(0L, ONE_HOUR_MS))
            }
        }

        // Aggregate per-hour device screen-on totals across all dates in range
        val devSumPerHour = LongArray(24)
        val datesWithHourly = HashSet<String>()
        for ((key, ms) in devByDateHour) {
            val (date, h) = key
            val liveOpen = if (date == todayDate && includesToday) todayLiveOpenHourlyMs.getOrElse(h) { 0L }.coerceAtLeast(0L) else 0L
            val dayHourMs = (ms + liveOpen).coerceIn(0L, ONE_HOUR_MS)
            devSumPerHour[h] += dayHourMs
            if (dayHourMs > 0L) datesWithHourly.add(date)
        }
        // Add live open hours for today if today wasn't already in devByDateHour for that hour
        if (includesToday) {
            for (h in 0..23) {
                if ((todayDate to h) !in devByDateHour) {
                    val liveOpen = todayLiveOpenHourlyMs.getOrElse(h) { 0L }.coerceIn(0L, ONE_HOUR_MS)
                    if (liveOpen > 0L) {
                        devSumPerHour[h] += liveOpen
                        datesWithHourly.add(todayDate)
                    }
                }
            }
        }

        // Group app rows by clock hour and merge live active foreground session if Today is included
        val appsByHour = Array(24) { mutableListOf<TimelineAppEntry>() }
        val appSumPerHour = LongArray(24)

        val rawGrouped = hourlyAppsInRange.groupBy { it.hourOfDay }
        for (h in 0..23) {
            val rowsForH = rawGrouped[h].orEmpty()
            val mergedMap = LinkedHashMap<String, TimelineAppEntry>()
            for (r in rowsForH) {
                if (r.totalForegroundMs <= 0L) continue
                mergedMap[r.packageName] = TimelineAppEntry(
                    packageName = r.packageName,
                    appName = r.appName?.takeIf { it.isNotBlank() } ?: appLabelResolver(r.packageName),
                    foregroundMs = r.totalForegroundMs,
                    attributedMah = r.attributedMah?.takeIf { it.isFinite() && it > 0.0 },
                    onBatteryMs = r.onBatteryForegroundMs.takeIf { it > 0L }
                )
            }

            if (includesToday && h == currentLocalHour && liveActivePkg != null && liveActiveSessionElapsedMs > 0L) {
                val existing = mergedMap[liveActivePkg]
                val liveMah = liveActiveSessionMah?.takeIf { it.isFinite() && it > 0.0 }
                val liveOnBat = liveActiveSessionOnBatMs.takeIf { it > 0L }
                if (existing != null) {
                    mergedMap[liveActivePkg] = existing.copy(
                        foregroundMs = (existing.foregroundMs + liveActiveSessionElapsedMs)
                            .coerceAtMost(dayCount * ONE_HOUR_MS),
                        attributedMah = when {
                            existing.attributedMah != null && liveMah != null -> existing.attributedMah + liveMah
                            existing.attributedMah != null -> existing.attributedMah
                            else -> liveMah
                        },
                        onBatteryMs = when {
                            existing.onBatteryMs != null && liveOnBat != null -> existing.onBatteryMs + liveOnBat
                            existing.onBatteryMs != null -> existing.onBatteryMs
                            else -> liveOnBat
                        }
                    )
                } else {
                    mergedMap[liveActivePkg] = TimelineAppEntry(
                        packageName = liveActivePkg,
                        appName = liveActiveAppName?.takeIf { it.isNotBlank() } ?: appLabelResolver(liveActivePkg),
                        foregroundMs = liveActiveSessionElapsedMs.coerceAtMost(ONE_HOUR_MS),
                        attributedMah = liveMah,
                        onBatteryMs = liveOnBat
                    )
                }
            }

            val sortedApps = mergedMap.values.sortedByDescending { it.foregroundMs }
            val sumAppMs = sortedApps.sumOf { it.foregroundMs }.coerceAtMost(scaleDayCount * ONE_HOUR_MS)
            appSumPerHour[h] = sumAppMs
            appsByHour[h].addAll(sortedApps.take(3))
        }

        val maxPossiblePerHourMs = scaleDayCount * ONE_HOUR_MS
        var totalTimelineScreenOnMs = 0L
        val entries = (0..23).map { h ->
            val totalHourMs = maxOf(devSumPerHour[h], appSumPerHour[h]).coerceIn(0L, maxPossiblePerHourMs)
            totalTimelineScreenOnMs += totalHourMs
            val isFutureHour = dayCount == 1 && normStart == todayDate && h > currentLocalHour
            TimelineHourEntry(
                hourOfDay = h,
                intervalLabel = formatClockHourInterval(h),
                totalScreenOnMs = totalHourMs,
                barFraction = (totalHourMs.toDouble() / maxPossiblePerHourMs.toDouble()).coerceIn(0.0, 1.0).toFloat(),
                topApps = appsByHour[h],
                isFutureHour = isFutureHour
            )
        }

        // Distinguish older daily-only records (have daily total > 0, zero hourly records)
        val dailyOnlyInRange = dailyRecordsInRange.filter { d ->
            (includedDates == null || d.localDate in includedDates) &&
                d.screenOnMs > 0L && d.localDate !in datesWithHourly && (d.localDate != todayDate || totalTimelineScreenOnMs == 0L)
        }
        val isDailyOnlySingleDate = dayCount == 1 && totalTimelineScreenOnMs == 0L && dailyOnlyInRange.isNotEmpty()
        val dailyOnlyRecordedTotalMs = dailyOnlyInRange.sumOf { it.screenOnMs }

        return TotalHourlyTimeline(
            startDate = normStart,
            endDate = normEnd,
            dayCount = dayCount,
            includesToday = includesToday,
            totalScreenOnMs = totalTimelineScreenOnMs,
            hours = entries,
            isDailyOnlyRecord = isDailyOnlySingleDate,
            dailyOnlyDatesCount = dailyOnlyInRange.size,
            dailyOnlyRecordedTotalMs = dailyOnlyRecordedTotalMs
        )
    }

    /**
     * Generic percentage contribution helper (never divides by zero or returns NaN/Infinity).
     */
    fun computePercentageShare(part: Double, total: Double): Double? {
        if (!part.isFinite() || !total.isFinite() || total <= 0.0) return null
        return ((part.coerceAtLeast(0.0) / total) * 100.0).coerceIn(0.0, 100.0)
    }

    /**
     * Aggregates per-date hourly app metrics across a selected set of dates [includedDates]
     * (or all dates when [includedDates] is null) into per-(hourOfDay, packageName) rows.
     */
    fun aggregateHourlyAppMetricsForDates(
        rows: List<DateHourAppMetricWithNameRow>,
        includedDates: Set<String>?
    ): List<HourlyAppMetricInRangeRow> {
        if (rows.isEmpty() || includedDates?.isEmpty() == true) return emptyList()
        val grouped = LinkedHashMap<Pair<Int, String>, MutableList<DateHourAppMetricWithNameRow>>()
        for (r in rows) {
            if (r.hourOfDay !in 0..23) continue
            if (includedDates != null && r.localDate !in includedDates) continue
            grouped.getOrPut(r.hourOfDay to r.packageName) { mutableListOf() }.add(r)
        }
        return grouped.entries.map { (key, list) ->
            var totalFg = 0L
            var onBatFg = 0L
            var sumMah = 0.0
            var hasMah = false
            var sumEnergy = 0.0
            var hasEnergy = false
            var wifiRx = 0L
            var hasWifiRx = false
            var wifiTx = 0L
            var hasWifiTx = false
            var mobRx = 0L
            var hasMobRx = false
            var mobTx = 0L
            var hasMobTx = false
            var name: String? = null
            for (r in list) {
                if (name.isNullOrBlank() && !r.appName.isNullOrBlank()) name = r.appName
                totalFg += r.totalForegroundMs
                onBatFg += r.onBatteryForegroundMs
                if (r.attributedMah != null) {
                    sumMah += r.attributedMah
                    hasMah = true
                }
                if (r.attributedEnergyJ != null) {
                    sumEnergy += r.attributedEnergyJ
                    hasEnergy = true
                }
                if (r.wifiRxBytes != null) {
                    wifiRx += r.wifiRxBytes
                    hasWifiRx = true
                }
                if (r.wifiTxBytes != null) {
                    wifiTx += r.wifiTxBytes
                    hasWifiTx = true
                }
                if (r.mobileRxBytes != null) {
                    mobRx += r.mobileRxBytes
                    hasMobRx = true
                }
                if (r.mobileTxBytes != null) {
                    mobTx += r.mobileTxBytes
                    hasMobTx = true
                }
            }
            HourlyAppMetricInRangeRow(
                hourOfDay = key.first,
                packageName = key.second,
                appName = name,
                totalForegroundMs = totalFg,
                onBatteryForegroundMs = onBatFg,
                attributedMah = if (hasMah) sumMah else null,
                attributedEnergyJ = if (hasEnergy) sumEnergy else null,
                wifiRxBytes = if (hasWifiRx) wifiRx else null,
                wifiTxBytes = if (hasWifiTx) wifiTx else null,
                mobileRxBytes = if (hasMobRx) mobRx else null,
                mobileTxBytes = if (hasMobTx) mobTx else null
            )
        }
    }

    /**
     * Metric-aware 24-Hour Profile across all recorded or selected [includedDates] days for TIME, BATTERY_USED, NETWORK_USED, or ALL.
     */
    fun buildMetricUsageProfile(
        metric: UsageMetricFilter,
        allHourlyDevice: List<DateHourDeviceMetricRow>,
        allHourlyAppTotals: List<DateHourAppMetricRow>,
        allDailyRecords: List<DailyDateMetricRow>,
        todayLiveOpenHourlyMs: List<Long>,
        todayDate: String,
        currentLocalHour: Int,
        liveActiveSessionMah: Double = 0.0,
        tz: TimeZone = TimeZone.getDefault(),
        includedDates: Set<String>? = null
    ): MetricTwentyFourHourProfile {
        if (metric == UsageMetricFilter.ALL) {
            val timeP = buildMetricUsageProfile(
                UsageMetricFilter.TIME, allHourlyDevice, allHourlyAppTotals, allDailyRecords,
                todayLiveOpenHourlyMs, todayDate, currentLocalHour, liveActiveSessionMah, tz, includedDates
            )
            val batP = buildMetricUsageProfile(
                UsageMetricFilter.BATTERY_USED, allHourlyDevice, allHourlyAppTotals, allDailyRecords,
                todayLiveOpenHourlyMs, todayDate, currentLocalHour, liveActiveSessionMah, tz, includedDates
            )
            val netP = buildMetricUsageProfile(
                UsageMetricFilter.NETWORK_USED, allHourlyDevice, allHourlyAppTotals, allDailyRecords,
                todayLiveOpenHourlyMs, todayDate, currentLocalHour, liveActiveSessionMah, tz, includedDates
            )
            val buckets = (0..23).map { h ->
                val tb = timeP.hours[h]
                val bb = batP.hours[h]
                val nb = netP.hours[h]
                tb.copy(
                    avgTimeMs = tb.averageValue,
                    avgBatteryMah = bb.averageValue,
                    avgNetworkBytes = nb.averageValue,
                    timeSharePct = tb.shareOfTotalPct,
                    batterySharePct = bb.shareOfTotalPct,
                    networkSharePct = nb.shareOfTotalPct
                )
            }
            return timeP.copy(
                metric = UsageMetricFilter.ALL,
                avgDailyTimeMs = timeP.averageDailyValue,
                avgDailyBatteryMah = batP.averageDailyValue,
                avgDailyNetworkBytes = netP.averageDailyValue,
                hours = buckets,
                activeRecordedDays = maxOf(timeP.activeRecordedDays, batP.activeRecordedDays, netP.activeRecordedDays),
                totalCalendarDays = maxOf(timeP.totalCalendarDays, batP.totalCalendarDays, netP.totalCalendarDays),
                detailedHourlyDaysCount = maxOf(timeP.detailedHourlyDaysCount, batP.detailedHourlyDaysCount, netP.detailedHourlyDaysCount),
                dailyOnlyDatesCount = maxOf(timeP.dailyOnlyDatesCount, batP.dailyOnlyDatesCount, netP.dailyOnlyDatesCount)
            )
        }
        val devByDateHour = HashMap<Pair<String, Int>, Double>(allHourlyDevice.size)
        for (row in allHourlyDevice) {
            if (row.hourOfDay in 0..23 && row.localDate <= todayDate && (includedDates == null || row.localDate in includedDates)) {
                val key = row.localDate to row.hourOfDay
                val v = when (metric) {
                    UsageMetricFilter.TIME, UsageMetricFilter.ALL -> row.screenOnMs.coerceIn(0L, ONE_HOUR_MS).toDouble()
                    UsageMetricFilter.BATTERY_USED -> maxOf(
                        row.wholeDeviceDischargeMah ?: 0.0,
                        row.appAttributedMah ?: 0.0
                    ).coerceAtLeast(0.0)
                    UsageMetricFilter.NETWORK_USED -> (
                        (row.wifiRxBytes ?: 0L) + (row.wifiTxBytes ?: 0L) +
                            (row.mobileRxBytes ?: 0L) + (row.mobileTxBytes ?: 0L)
                        ).coerceAtLeast(0L).toDouble()
                }
                devByDateHour[key] = maxOf(devByDateHour[key] ?: 0.0, v)
            }
        }

        val appByDateHour = HashMap<Pair<String, Int>, Double>(allHourlyAppTotals.size)
        for (row in allHourlyAppTotals) {
            if (row.hourOfDay in 0..23 && row.localDate <= todayDate && (includedDates == null || row.localDate in includedDates)) {
                val key = row.localDate to row.hourOfDay
                val v = when (metric) {
                    UsageMetricFilter.TIME, UsageMetricFilter.ALL -> row.totalForegroundMs.coerceIn(0L, ONE_HOUR_MS).toDouble()
                    UsageMetricFilter.BATTERY_USED -> (row.attributedMah ?: 0.0).coerceAtLeast(0.0)
                    UsageMetricFilter.NETWORK_USED -> (
                        (row.wifiRxBytes ?: 0L) + (row.wifiTxBytes ?: 0L) +
                            (row.mobileRxBytes ?: 0L) + (row.mobileTxBytes ?: 0L)
                        ).coerceAtLeast(0L).toDouble()
                }
                appByDateHour[key] = maxOf(appByDateHour[key] ?: 0.0, v)
            }
        }

        val includesToday = includedDates == null || todayDate in includedDates
        val allDateHours = HashSet<Pair<String, Int>>(devByDateHour.size + appByDateHour.size + 24)
        allDateHours.addAll(devByDateHour.keys)
        allDateHours.addAll(appByDateHour.keys)
        if (includesToday) {
            if (metric == UsageMetricFilter.TIME) {
                for (h in 0..23) {
                    if (todayLiveOpenHourlyMs.getOrElse(h) { 0L } > 0L) {
                        allDateHours.add(todayDate to h)
                    }
                }
            } else if (metric == UsageMetricFilter.BATTERY_USED && liveActiveSessionMah > 0.0 && currentLocalHour in 0..23) {
                allDateHours.add(todayDate to currentLocalHour)
            }
        }

        val datesWithHourlyRecords = HashSet<String>()
        val perHourTotals = DoubleArray(24)
        for ((date, h) in allDateHours) {
            val committedDev = devByDateHour[date to h] ?: 0.0
            val committedApp = appByDateHour[date to h] ?: 0.0
            val effective = when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> {
                    val liveOpen = if (date == todayDate && includesToday) todayLiveOpenHourlyMs.getOrElse(h) { 0L }.coerceAtLeast(0L).toDouble() else 0.0
                    maxOf(committedDev + liveOpen, committedApp).coerceIn(0.0, ONE_HOUR_MS.toDouble())
                }
                UsageMetricFilter.BATTERY_USED -> {
                    val liveMah = if (date == todayDate && includesToday && h == currentLocalHour) liveActiveSessionMah.coerceAtLeast(0.0) else 0.0
                    maxOf(committedDev, committedApp) + liveMah
                }
                UsageMetricFilter.NETWORK_USED -> maxOf(committedDev, committedApp)
            }
            if (effective > 0.0) {
                datesWithHourlyRecords.add(date)
                perHourTotals[h] += effective
            }
        }

        val dailyOnlyDates = allDailyRecords.filter { d ->
            val dailyVal = when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> d.screenOnMs.toDouble()
                UsageMetricFilter.BATTERY_USED -> maxOf(d.wholeDeviceDischargeMah ?: 0.0, d.appAttributedMah ?: 0.0)
                UsageMetricFilter.NETWORK_USED -> (
                    (d.wifiRxBytes ?: 0L) + (d.wifiTxBytes ?: 0L) +
                        (d.mobileRxBytes ?: 0L) + (d.mobileTxBytes ?: 0L)
                    ).toDouble()
            }
            d.localDate <= todayDate &&
                (includedDates == null || d.localDate in includedDates) &&
                dailyVal > 0.0 &&
                d.localDate !in datesWithHourlyRecords
        }

        val activeDataDates = HashSet<String>(datesWithHourlyRecords.size + dailyOnlyDates.size)
        activeDataDates.addAll(datesWithHourlyRecords)
        for (d in dailyOnlyDates) {
            activeDataDates.add(d.localDate)
        }

        val startDate = activeDataDates.minOrNull() ?: includedDates?.minOrNull() ?: todayDate
        val endDate = activeDataDates.maxOrNull() ?: includedDates?.maxOrNull() ?: todayDate
        val totalCalendarDays = if (includedDates != null) includedDates.size else activeDataDates.size.coerceAtLeast(1)
        val divisorDays = totalCalendarDays.coerceAtLeast(1)

        val totalRecordedHourly = perHourTotals.sum()
        val avgDaily = if (activeDataDates.isNotEmpty()) totalRecordedHourly / divisorDays else 0.0
        val avgPerHour = DoubleArray(24) { h -> perHourTotals[h] / divisorDays }
        val maxAvgHour = avgPerHour.maxOrNull() ?: 0.0

        var peakHour: Int? = null
        var peakAvg = 0.0
        for (h in 0..23) {
            if (perHourTotals[h] > 0.0 && (peakHour == null || perHourTotals[h] > perHourTotals[peakHour!!])) {
                peakHour = h
                peakAvg = avgPerHour[h]
            }
        }

        val scaleMax = when (metric) {
            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> ONE_HOUR_MS.toDouble()
            UsageMetricFilter.BATTERY_USED, UsageMetricFilter.NETWORK_USED -> maxAvgHour
        }

        val buckets = (0..23).map { h ->
            val totalH = perHourTotals[h]
            val avgH = avgPerHour[h]
            val sharePct = if (totalRecordedHourly > 0.0) (totalH / totalRecordedHourly) * 100.0 else 0.0
            val barFrac = if (scaleMax > 0.0) (avgH / scaleMax).toFloat().coerceIn(0f, 1f) else 0f
            MetricProfileHourBucket(
                hourOfDay = h,
                intervalLabel = formatClockHourInterval(h),
                totalRecordedValue = totalH,
                averageValue = avgH,
                shareOfTotalPct = sharePct,
                barFraction = barFrac,
                isPeak = peakHour != null && h == peakHour
            )
        }

        return MetricTwentyFourHourProfile(
            metric = metric,
            startDate = startDate,
            endDate = endDate,
            totalCalendarDays = totalCalendarDays,
            activeRecordedDays = activeDataDates.size,
            averageDailyValue = avgDaily,
            totalRecordedHourlyValue = totalRecordedHourly,
            peakHour = peakHour,
            peakHourIntervalLabel = peakHour?.let { formatClockHourInterval(it) },
            peakHourAverageValue = peakAvg,
            scaleMaxHourlyValue = scaleMax,
            hours = buckets,
            dailyOnlyDatesCount = dailyOnlyDates.size,
            detailedHourlyDaysCount = datesWithHourlyRecords.size
        )
    }

    /**
     * Metric-aware chronological Total Hourly Timeline for TIME, BATTERY_USED, or NETWORK_USED.
     */
    fun buildMetricHourlyTimeline(
        metric: UsageMetricFilter,
        startDate: String,
        endDate: String,
        hourlyDeviceInRange: List<DateHourDeviceMetricRow>,
        hourlyAppsInRange: List<HourlyAppMetricInRangeRow>,
        dailyRecordsInRange: List<DailyDateMetricRow>,
        todayDate: String,
        currentLocalHour: Int,
        todayLiveOpenHourlyMs: List<Long>,
        liveActivePkg: String?,
        liveActiveAppName: String?,
        liveActiveSessionElapsedMs: Long,
        liveActiveSessionOnBatMs: Long,
        liveActiveSessionMah: Double?,
        liveActiveSessionEnergyJ: Double?,
        appLabelResolver: (String) -> String,
        tz: TimeZone = TimeZone.getDefault(),
        includedDates: Set<String>? = null
    ): MetricTotalHourlyTimeline {
        if (metric == UsageMetricFilter.ALL) {
            val timeTl = buildMetricHourlyTimeline(
                UsageMetricFilter.TIME, startDate, endDate, hourlyDeviceInRange, hourlyAppsInRange,
                dailyRecordsInRange, todayDate, currentLocalHour, todayLiveOpenHourlyMs,
                liveActivePkg, liveActiveAppName, liveActiveSessionElapsedMs, liveActiveSessionOnBatMs,
                liveActiveSessionMah, liveActiveSessionEnergyJ, appLabelResolver, tz, includedDates
            )
            val batTl = buildMetricHourlyTimeline(
                UsageMetricFilter.BATTERY_USED, startDate, endDate, hourlyDeviceInRange, hourlyAppsInRange,
                dailyRecordsInRange, todayDate, currentLocalHour, todayLiveOpenHourlyMs,
                liveActivePkg, liveActiveAppName, liveActiveSessionElapsedMs, liveActiveSessionOnBatMs,
                liveActiveSessionMah, liveActiveSessionEnergyJ, appLabelResolver, tz, includedDates
            )
            val netTl = buildMetricHourlyTimeline(
                UsageMetricFilter.NETWORK_USED, startDate, endDate, hourlyDeviceInRange, hourlyAppsInRange,
                dailyRecordsInRange, todayDate, currentLocalHour, todayLiveOpenHourlyMs,
                liveActivePkg, liveActiveAppName, liveActiveSessionElapsedMs, liveActiveSessionOnBatMs,
                liveActiveSessionMah, liveActiveSessionEnergyJ, appLabelResolver, tz, includedDates
            )

            val normStart = timeTl.startDate
            val normEnd = timeTl.endDate
            val dayCount = timeTl.dayCount
            val scaleDayCount = dayCount.coerceAtLeast(1)
            val includesToday = timeTl.includesToday
            val rawGrouped = hourlyAppsInRange.groupBy { it.hourOfDay }

            val mergedEntries = (0..23).map { h ->
                val tHour = timeTl.hours[h]
                val bHour = batTl.hours[h]
                val nHour = netTl.hours[h]

                val mergedMap = LinkedHashMap<String, MetricTimelineAppEntry>()
                for (r in rawGrouped[h].orEmpty()) {
                    val wifiBytes = if (r.wifiRxBytes == null && r.wifiTxBytes == null) null
                    else (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L)
                    val mobileBytes = if (r.mobileRxBytes == null && r.mobileTxBytes == null) null
                    else (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
                    val totalNet = if (wifiBytes == null && mobileBytes == null) null
                    else (wifiBytes ?: 0L) + (mobileBytes ?: 0L)
                    val hasAny = r.totalForegroundMs > 0L || (r.attributedMah ?: 0.0) > 0.0 || (totalNet ?: 0L) > 0L
                    if (!hasAny) continue

                    mergedMap[r.packageName] = MetricTimelineAppEntry(
                        packageName = r.packageName,
                        appName = r.appName?.takeIf { it.isNotBlank() } ?: appLabelResolver(r.packageName),
                        foregroundMs = r.totalForegroundMs,
                        attributedMah = r.attributedMah?.takeIf { it.isFinite() && it > 0.0 },
                        attributedEnergyJ = r.attributedEnergyJ?.takeIf { it.isFinite() && it > 0.0 },
                        onBatteryMs = r.onBatteryForegroundMs.takeIf { it > 0L },
                        wifiBytes = wifiBytes,
                        mobileBytes = mobileBytes,
                        totalNetBytes = totalNet
                    )
                }

                if (includesToday && h == currentLocalHour && liveActivePkg != null && liveActiveSessionElapsedMs > 0L) {
                    val existing = mergedMap[liveActivePkg]
                    val liveMah = liveActiveSessionMah?.takeIf { it.isFinite() && it > 0.0 }
                    val liveEnergy = liveActiveSessionEnergyJ?.takeIf { it.isFinite() && it > 0.0 }
                    val liveOnBat = liveActiveSessionOnBatMs.takeIf { it > 0L }
                    if (existing != null) {
                        mergedMap[liveActivePkg] = existing.copy(
                            foregroundMs = (existing.foregroundMs + liveActiveSessionElapsedMs)
                                .coerceAtMost(scaleDayCount * ONE_HOUR_MS),
                            attributedMah = when {
                                existing.attributedMah != null && liveMah != null -> existing.attributedMah + liveMah
                                existing.attributedMah != null -> existing.attributedMah
                                else -> liveMah
                            },
                            attributedEnergyJ = when {
                                existing.attributedEnergyJ != null && liveEnergy != null -> existing.attributedEnergyJ + liveEnergy
                                existing.attributedEnergyJ != null -> existing.attributedEnergyJ
                                else -> liveEnergy
                            },
                            onBatteryMs = when {
                                existing.onBatteryMs != null && liveOnBat != null -> existing.onBatteryMs + liveOnBat
                                existing.onBatteryMs != null -> existing.onBatteryMs
                                else -> liveOnBat
                            }
                        )
                    } else {
                        mergedMap[liveActivePkg] = MetricTimelineAppEntry(
                            packageName = liveActivePkg,
                            appName = liveActiveAppName?.takeIf { it.isNotBlank() } ?: appLabelResolver(liveActivePkg),
                            foregroundMs = liveActiveSessionElapsedMs.coerceAtMost(ONE_HOUR_MS),
                            attributedMah = liveMah,
                            attributedEnergyJ = liveEnergy,
                            onBatteryMs = liveOnBat,
                            wifiBytes = null,
                            mobileBytes = null,
                            totalNetBytes = null
                        )
                    }
                }

                val sortedTop = mergedMap.values
                    .sortedWith(
                        compareByDescending<MetricTimelineAppEntry> { it.foregroundMs }
                            .thenByDescending { it.attributedMah ?: 0.0 }
                            .thenByDescending { it.totalNetBytes ?: 0L }
                    )
                    .take(3)

                tHour.copy(
                    topApps = sortedTop,
                    totalTimeMs = tHour.totalValue,
                    totalBatteryMah = bHour.totalValue,
                    totalNetworkBytes = nHour.totalValue
                )
            }

            return MetricTotalHourlyTimeline(
                metric = UsageMetricFilter.ALL,
                startDate = normStart,
                endDate = normEnd,
                dayCount = dayCount,
                includesToday = includesToday,
                totalValue = timeTl.totalValue,
                totalTimeMs = timeTl.totalValue,
                totalBatteryMah = batTl.totalValue,
                totalNetworkBytes = netTl.totalValue,
                hours = mergedEntries,
                isDailyOnlyRecord = timeTl.isDailyOnlyRecord && batTl.isDailyOnlyRecord && netTl.isDailyOnlyRecord,
                dailyOnlyDatesCount = maxOf(timeTl.dailyOnlyDatesCount, batTl.dailyOnlyDatesCount, netTl.dailyOnlyDatesCount),
                dailyOnlyRecordedTotalValue = timeTl.dailyOnlyRecordedTotalValue
            )
        }

        val normStart = includedDates?.minOrNull() ?: if (startDate <= endDate) startDate else endDate
        val normEnd = includedDates?.maxOrNull() ?: if (startDate <= endDate) endDate else startDate
        val dayCount = if (includedDates != null) includedDates.size else countInclusiveCalendarDays(normStart, normEnd, tz)
        val scaleDayCount = dayCount.coerceAtLeast(1)
        val includesToday = if (includedDates != null) todayDate in includedDates else (todayDate >= normStart && todayDate <= normEnd)

        val devByDateHour = HashMap<Pair<String, Int>, Double>()
        for (row in hourlyDeviceInRange) {
            if (row.hourOfDay in 0..23 && (includedDates == null || row.localDate in includedDates)) {
                val k = row.localDate to row.hourOfDay
                val v = when (metric) {
                    UsageMetricFilter.TIME, UsageMetricFilter.ALL -> row.screenOnMs.coerceIn(0L, ONE_HOUR_MS).toDouble()
                    UsageMetricFilter.BATTERY_USED -> maxOf(
                        row.wholeDeviceDischargeMah ?: 0.0,
                        row.appAttributedMah ?: 0.0
                    ).coerceAtLeast(0.0)
                    UsageMetricFilter.NETWORK_USED -> (
                        (row.wifiRxBytes ?: 0L) + (row.wifiTxBytes ?: 0L) +
                            (row.mobileRxBytes ?: 0L) + (row.mobileTxBytes ?: 0L)
                        ).coerceAtLeast(0L).toDouble()
                }
                devByDateHour[k] = maxOf(devByDateHour[k] ?: 0.0, v)
            }
        }

        val devSumPerHour = DoubleArray(24)
        val datesWithHourly = HashSet<String>()
        for ((key, v) in devByDateHour) {
            val (date, h) = key
            val dayHourVal = if (metric == UsageMetricFilter.TIME) {
                val liveOpen = if (date == todayDate && includesToday) todayLiveOpenHourlyMs.getOrElse(h) { 0L }.coerceAtLeast(0L).toDouble() else 0.0
                (v + liveOpen).coerceIn(0.0, ONE_HOUR_MS.toDouble())
            } else {
                v
            }
            devSumPerHour[h] += dayHourVal
            if (dayHourVal > 0.0) datesWithHourly.add(date)
        }
        if (includesToday && metric == UsageMetricFilter.TIME) {
            for (h in 0..23) {
                if ((todayDate to h) !in devByDateHour) {
                    val liveOpen = todayLiveOpenHourlyMs.getOrElse(h) { 0L }.coerceIn(0L, ONE_HOUR_MS).toDouble()
                    if (liveOpen > 0.0) {
                        devSumPerHour[h] += liveOpen
                        datesWithHourly.add(todayDate)
                    }
                }
            }
        }

        val appsByHour = Array(24) { mutableListOf<MetricTimelineAppEntry>() }
        val appSumPerHour = DoubleArray(24)
        val rawGrouped = hourlyAppsInRange.groupBy { it.hourOfDay }

        for (h in 0..23) {
            val rowsForH = rawGrouped[h].orEmpty()
            val mergedMap = LinkedHashMap<String, MetricTimelineAppEntry>()
            for (r in rowsForH) {
                val wifiBytes = if (r.wifiRxBytes == null && r.wifiTxBytes == null) null
                else (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L)
                val mobileBytes = if (r.mobileRxBytes == null && r.mobileTxBytes == null) null
                else (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
                val totalNet = if (wifiBytes == null && mobileBytes == null) null
                else (wifiBytes ?: 0L) + (mobileBytes ?: 0L)

                val hasForMetric = when (metric) {
                    UsageMetricFilter.TIME -> r.totalForegroundMs > 0L
                    UsageMetricFilter.BATTERY_USED -> (r.attributedMah ?: 0.0) > 0.0
                    UsageMetricFilter.NETWORK_USED -> (totalNet ?: 0L) > 0L
                    UsageMetricFilter.ALL -> r.totalForegroundMs > 0L || (r.attributedMah ?: 0.0) > 0.0 || (totalNet ?: 0L) > 0L
                }
                if (!hasForMetric) continue

                mergedMap[r.packageName] = MetricTimelineAppEntry(
                    packageName = r.packageName,
                    appName = r.appName?.takeIf { it.isNotBlank() } ?: appLabelResolver(r.packageName),
                    foregroundMs = r.totalForegroundMs,
                    attributedMah = r.attributedMah?.takeIf { it.isFinite() && it > 0.0 },
                    attributedEnergyJ = r.attributedEnergyJ?.takeIf { it.isFinite() && it > 0.0 },
                    onBatteryMs = r.onBatteryForegroundMs.takeIf { it > 0L },
                    wifiBytes = wifiBytes,
                    mobileBytes = mobileBytes,
                    totalNetBytes = totalNet
                )
            }

            if (includesToday && h == currentLocalHour && liveActivePkg != null && liveActiveSessionElapsedMs > 0L) {
                val existing = mergedMap[liveActivePkg]
                val liveMah = liveActiveSessionMah?.takeIf { it.isFinite() && it > 0.0 }
                val liveEnergy = liveActiveSessionEnergyJ?.takeIf { it.isFinite() && it > 0.0 }
                val liveOnBat = liveActiveSessionOnBatMs.takeIf { it > 0L }
                val shouldIncludeLive = when (metric) {
                    UsageMetricFilter.TIME, UsageMetricFilter.ALL -> true
                    UsageMetricFilter.BATTERY_USED -> liveMah != null || existing != null
                    UsageMetricFilter.NETWORK_USED -> false
                }
                if (shouldIncludeLive) {
                    if (existing != null) {
                        mergedMap[liveActivePkg] = existing.copy(
                            foregroundMs = (existing.foregroundMs + liveActiveSessionElapsedMs)
                                .coerceAtMost(scaleDayCount * ONE_HOUR_MS),
                            attributedMah = when {
                                existing.attributedMah != null && liveMah != null -> existing.attributedMah + liveMah
                                existing.attributedMah != null -> existing.attributedMah
                                else -> liveMah
                            },
                            attributedEnergyJ = when {
                                existing.attributedEnergyJ != null && liveEnergy != null -> existing.attributedEnergyJ + liveEnergy
                                existing.attributedEnergyJ != null -> existing.attributedEnergyJ
                                else -> liveEnergy
                            },
                            onBatteryMs = when {
                                existing.onBatteryMs != null && liveOnBat != null -> existing.onBatteryMs + liveOnBat
                                existing.onBatteryMs != null -> existing.onBatteryMs
                                else -> liveOnBat
                            }
                        )
                    } else if (metric != UsageMetricFilter.BATTERY_USED || liveMah != null) {
                        mergedMap[liveActivePkg] = MetricTimelineAppEntry(
                            packageName = liveActivePkg,
                            appName = liveActiveAppName?.takeIf { it.isNotBlank() } ?: appLabelResolver(liveActivePkg),
                            foregroundMs = liveActiveSessionElapsedMs.coerceAtMost(ONE_HOUR_MS),
                            attributedMah = liveMah,
                            attributedEnergyJ = liveEnergy,
                            onBatteryMs = liveOnBat,
                            wifiBytes = null,
                            mobileBytes = null,
                            totalNetBytes = null
                        )
                    }
                }
            }

            val sortedApps = when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> mergedMap.values.sortedByDescending { it.foregroundMs }
                UsageMetricFilter.BATTERY_USED -> mergedMap.values.sortedByDescending { it.attributedMah ?: 0.0 }
                UsageMetricFilter.NETWORK_USED -> mergedMap.values.sortedByDescending { it.totalNetBytes ?: 0L }
            }
            val sumVal = when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> sortedApps.sumOf { it.foregroundMs }.coerceAtMost(scaleDayCount * ONE_HOUR_MS).toDouble()
                UsageMetricFilter.BATTERY_USED -> sortedApps.sumOf { it.attributedMah ?: 0.0 }
                UsageMetricFilter.NETWORK_USED -> sortedApps.sumOf { it.totalNetBytes ?: 0L }.toDouble()
            }
            appSumPerHour[h] = sumVal
            appsByHour[h].addAll(sortedApps.take(3))
        }

        val maxPossibleTimeMs = (scaleDayCount * ONE_HOUR_MS).toDouble()
        val rawHourTotals = DoubleArray(24) { h ->
            val v = maxOf(devSumPerHour[h], appSumPerHour[h])
            if (metric == UsageMetricFilter.TIME || metric == UsageMetricFilter.ALL) v.coerceIn(0.0, maxPossibleTimeMs) else v.coerceAtLeast(0.0)
        }
        val maxHourInTimeline = when (metric) {
            UsageMetricFilter.TIME, UsageMetricFilter.ALL -> maxPossibleTimeMs
            UsageMetricFilter.BATTERY_USED, UsageMetricFilter.NETWORK_USED -> rawHourTotals.maxOrNull() ?: 0.0
        }

        val totalTimelineValue = rawHourTotals.sum()
        val entries = (0..23).map { h ->
            val totalHourVal = rawHourTotals[h]
            val isFutureHour = dayCount == 1 && normStart == todayDate && h > currentLocalHour
            val frac = if (maxHourInTimeline > 0.0) (totalHourVal / maxHourInTimeline).toFloat().coerceIn(0f, 1f) else 0f
            MetricTimelineHourEntry(
                hourOfDay = h,
                intervalLabel = formatClockHourInterval(h),
                totalValue = totalHourVal,
                barFraction = frac,
                topApps = appsByHour[h],
                isFutureHour = isFutureHour
            )
        }

        val dailyOnlyInRange = dailyRecordsInRange.filter { d ->
            val dv = when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> d.screenOnMs.toDouble()
                UsageMetricFilter.BATTERY_USED -> maxOf(d.wholeDeviceDischargeMah ?: 0.0, d.appAttributedMah ?: 0.0)
                UsageMetricFilter.NETWORK_USED -> (
                    (d.wifiRxBytes ?: 0L) + (d.wifiTxBytes ?: 0L) +
                        (d.mobileRxBytes ?: 0L) + (d.mobileTxBytes ?: 0L)
                    ).toDouble()
            }
            (includedDates == null || d.localDate in includedDates) &&
                dv > 0.0 && d.localDate !in datesWithHourly && (d.localDate != todayDate || totalTimelineValue == 0.0)
        }
        val isDailyOnlySingleDate = dayCount == 1 && totalTimelineValue == 0.0 && dailyOnlyInRange.isNotEmpty()
        val dailyOnlyRecordedTotal = dailyOnlyInRange.sumOf { d ->
            when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> d.screenOnMs.toDouble()
                UsageMetricFilter.BATTERY_USED -> maxOf(d.wholeDeviceDischargeMah ?: 0.0, d.appAttributedMah ?: 0.0)
                UsageMetricFilter.NETWORK_USED -> (
                    (d.wifiRxBytes ?: 0L) + (d.wifiTxBytes ?: 0L) +
                        (d.mobileRxBytes ?: 0L) + (d.mobileTxBytes ?: 0L)
                    ).toDouble()
            }
        }

        return MetricTotalHourlyTimeline(
            metric = metric,
            startDate = normStart,
            endDate = normEnd,
            dayCount = dayCount,
            includesToday = includesToday,
            totalValue = totalTimelineValue,
            hours = entries,
            isDailyOnlyRecord = isDailyOnlySingleDate,
            dailyOnlyDatesCount = dailyOnlyInRange.size,
            dailyOnlyRecordedTotalValue = dailyOnlyRecordedTotal
        )
    }

    /**
     * Location A (App Intelligence) helper: computes device-wide screen-on totals per clock hour
     * across all tracked device dates, plus the tracked device day count.
     */
    fun buildDeviceHourly24hContext(
        allHourlyDevice: List<DateHourScreenRow>,
        allHourlyAppTotals: List<DateHourAppTotalRow>,
        allDailyRecords: List<DailyDateScreenRow>,
        todayLiveOpenHourlyMs: List<Long>,
        todayDate: String
    ): DeviceHourly24hContext {
        val devByDateHour = HashMap<Pair<String, Int>, Long>(allHourlyDevice.size)
        for (row in allHourlyDevice) {
            if (row.hourOfDay in 0..23 && row.localDate <= todayDate) {
                val key = row.localDate to row.hourOfDay
                devByDateHour[key] = maxOf(devByDateHour[key] ?: 0L, row.screenOnMs.coerceIn(0L, ONE_HOUR_MS))
            }
        }
        val appByDateHour = HashMap<Pair<String, Int>, Long>(allHourlyAppTotals.size)
        for (row in allHourlyAppTotals) {
            if (row.hourOfDay in 0..23 && row.localDate <= todayDate) {
                val key = row.localDate to row.hourOfDay
                appByDateHour[key] = maxOf(appByDateHour[key] ?: 0L, row.totalForegroundMs.coerceIn(0L, ONE_HOUR_MS))
            }
        }
        val allDateHours = HashSet<Pair<String, Int>>(devByDateHour.size + appByDateHour.size + 24)
        allDateHours.addAll(devByDateHour.keys)
        allDateHours.addAll(appByDateHour.keys)
        for (h in 0..23) {
            if (todayLiveOpenHourlyMs.getOrElse(h) { 0L } > 0L) {
                allDateHours.add(todayDate to h)
            }
        }
        val perHourTotals = LongArray(24)
        val activeDates = HashSet<String>()
        for ((date, h) in allDateHours) {
            val committedDev = devByDateHour[date to h] ?: 0L
            val committedApp = appByDateHour[date to h] ?: 0L
            val liveOpen = if (date == todayDate) todayLiveOpenHourlyMs.getOrElse(h) { 0L }.coerceAtLeast(0L) else 0L
            val effective = maxOf(committedDev + liveOpen, committedApp).coerceIn(0L, ONE_HOUR_MS)
            if (effective > 0L) {
                activeDates.add(date)
                perHourTotals[h] += effective
            }
        }
        for (d in allDailyRecords) {
            if (d.localDate <= todayDate && d.screenOnMs > 0L) {
                activeDates.add(d.localDate)
            }
        }
        return DeviceHourly24hContext(
            hourlyDeviceTotalsMs = perHourTotals.toList(),
            trackedDeviceDays = activeDates.size.coerceAtLeast(1)
        )
    }

    /**
     * Builds the searchable list of selectable apps for the 24H Profile App Contribution picker.
     * Uses daily-aggregated records so even hundreds of apps resolve cleanly without scanning raw sessions.
     * Apps that exist in analytics history but have 0 usage in [includedDates] remain selectable.
     */
    fun buildSelectable24hApps(
        allAppDailyRecords: List<AppDailyRecordRow>,
        allIdentities: List<AppIdentityEntity> = emptyList(),
        includedDates: Set<String>?,
        todayDate: String,
        activeMetric: UsageMetricFilter,
        liveActivePkg: String? = null,
        liveActiveAppName: String? = null,
        liveActiveElapsedMs: Long = 0L,
        liveActiveMah: Double = 0.0,
        appLabelResolver: (String) -> String = { it }
    ): List<TwentyFourHourSelectableApp> {
        data class MutableAcc(
            val packageName: String,
            var appName: String?,
            var isSystemApp: Boolean,
            var fgInScope: Long = 0L,
            var mahInScope: Double = 0.0,
            var hasMahInScope: Boolean = false,
            var netInScope: Long = 0L,
            var hasNetInScope: Boolean = false,
            var lifetimeFg: Long = 0L
        )

        val map = LinkedHashMap<String, MutableAcc>(allAppDailyRecords.size.coerceAtLeast(32))
        for (id in allIdentities) {
            map[id.packageName] = MutableAcc(
                packageName = id.packageName,
                appName = id.appName.takeIf { it.isNotBlank() },
                isSystemApp = id.isSystemApp
            )
        }

        for (r in allAppDailyRecords) {
            if (r.localDate > todayDate) continue
            val acc = map.getOrPut(r.packageName) {
                MutableAcc(
                    packageName = r.packageName,
                    appName = r.appName?.takeIf { it.isNotBlank() },
                    isSystemApp = r.isSystemApp ?: false
                )
            }
            if (acc.appName.isNullOrBlank() && !r.appName.isNullOrBlank()) {
                acc.appName = r.appName
            }
            if (r.isSystemApp == true) {
                acc.isSystemApp = true
            }
            acc.lifetimeFg += r.totalForegroundMs.coerceAtLeast(0L)
            if (includedDates == null || r.localDate in includedDates) {
                acc.fgInScope += r.totalForegroundMs.coerceAtLeast(0L)
                r.attributedMah?.takeIf { it.isFinite() && it >= 0.0 }?.let { m ->
                    acc.mahInScope += m
                    acc.hasMahInScope = true
                }
                val hasNetRow = r.wifiRxBytes != null || r.wifiTxBytes != null || r.mobileRxBytes != null || r.mobileTxBytes != null
                if (hasNetRow) {
                    val netRow = ((r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L) + (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)).coerceAtLeast(0L)
                    acc.netInScope += netRow
                    acc.hasNetInScope = true
                }
            }
        }

        val includesToday = includedDates == null || todayDate in includedDates
        if (liveActivePkg != null && liveActiveElapsedMs > 0L) {
            val acc = map.getOrPut(liveActivePkg) {
                MutableAcc(
                    packageName = liveActivePkg,
                    appName = liveActiveAppName?.takeIf { it.isNotBlank() },
                    isSystemApp = false
                )
            }
            if (acc.appName.isNullOrBlank() && !liveActiveAppName.isNullOrBlank()) {
                acc.appName = liveActiveAppName
            }
            acc.lifetimeFg += liveActiveElapsedMs
            if (includesToday) {
                acc.fgInScope += liveActiveElapsedMs
                if (liveActiveMah > 0.0) {
                    acc.mahInScope += liveActiveMah
                    acc.hasMahInScope = true
                }
            }
        }

        val items = map.values
            .filter { it.lifetimeFg > 0L || it.hasMahInScope || it.hasNetInScope }
            .map { acc ->
                val resolvedName = acc.appName?.takeIf { it.isNotBlank() } ?: appLabelResolver(acc.packageName)
                val mahVal = if (acc.hasMahInScope) acc.mahInScope else null
                val netVal = if (acc.hasNetInScope) acc.netInScope else null
                val activeInScope = acc.fgInScope > 0L || (mahVal ?: 0.0) > 0.0 || (netVal ?: 0L) > 0L
                TwentyFourHourSelectableApp(
                    packageName = acc.packageName,
                    appName = resolvedName,
                    isSystemApp = acc.isSystemApp,
                    foregroundMsInScope = acc.fgInScope,
                    batteryMahInScope = mahVal,
                    networkBytesInScope = netVal,
                    lifetimeForegroundMs = acc.lifetimeFg,
                    hasActivityInSelectedDates = activeInScope
                )
            }

        return items.sortedWith(
            compareByDescending<TwentyFourHourSelectableApp> { app ->
                when (activeMetric) {
                    UsageMetricFilter.TIME, UsageMetricFilter.ALL -> if (app.foregroundMsInScope > 0L) 1 else 0
                    UsageMetricFilter.BATTERY_USED -> if ((app.batteryMahInScope ?: 0.0) > 0.0) 1 else 0
                    UsageMetricFilter.NETWORK_USED -> if ((app.networkBytesInScope ?: 0L) > 0L) 1 else 0
                }
            }.thenByDescending { app ->
                when (activeMetric) {
                    UsageMetricFilter.TIME, UsageMetricFilter.ALL -> app.foregroundMsInScope.toDouble()
                    UsageMetricFilter.BATTERY_USED -> app.batteryMahInScope ?: -1.0
                    UsageMetricFilter.NETWORK_USED -> (app.networkBytesInScope ?: -1L).toDouble()
                }
            }.thenByDescending { it.hasActivityInSelectedDates }
                .thenByDescending { it.lifetimeForegroundMs }
                .thenBy { it.appName.lowercase(Locale.US) }
        )
    }

    /**
     * Computes Location B's combined 24-hour App vs Other vs Total Device overlay and
     * dynamic Selected-App analytical summary for [selectedPackageName] using the exact
     * same participating-day denominator as [deviceProfile].
     */
    fun buildApp24hContributionAndSummary(
        selectedPackageName: String,
        metric: UsageMetricFilter,
        deviceProfile: MetricTwentyFourHourProfile,
        allHourlyAppMetricsWithName: List<DateHourAppMetricWithNameRow>,
        allAppDailyRecords: List<AppDailyRecordRow>,
        allDailyDeviceRecords: List<DailyDateMetricRow>,
        todayDate: String,
        currentLocalHour: Int,
        todayLiveOpenHourlyMs: List<Long> = emptyList(),
        liveActivePkg: String? = null,
        liveActiveAppName: String? = null,
        liveActiveElapsedMs: Long = 0L,
        liveIsCharging: Boolean = false,
        liveActiveMah: Double = 0.0,
        liveActiveEnergyJ: Double = 0.0,
        appLabelResolver: (String) -> String = { it },
        includedDates: Set<String>? = null
    ): Pair<App24hContributionOverlay, SelectedApp24hAnalyticsSummary> {
        val participatingDays = deviceProfile.totalCalendarDays.coerceAtLeast(1)
        val includesToday = includedDates == null || todayDate in includedDates

        val appHourTimeTotal = DoubleArray(24)
        val appHourBatTotal = DoubleArray(24)
        val appHourBatPresent = BooleanArray(24)
        val appHourNetTotal = DoubleArray(24)
        val appHourNetPresent = BooleanArray(24)

        var resolvedAppName: String? = null

        for (r in allHourlyAppMetricsWithName) {
            if (r.packageName != selectedPackageName) continue
            if (r.hourOfDay !in 0..23 || r.localDate > todayDate) continue
            if (includedDates != null && r.localDate !in includedDates) continue

            if (resolvedAppName.isNullOrBlank() && !r.appName.isNullOrBlank()) {
                resolvedAppName = r.appName
            }
            val h = r.hourOfDay
            val fg = r.totalForegroundMs.coerceIn(0L, ONE_HOUR_MS).toDouble()
            appHourTimeTotal[h] += fg
            if (r.attributedMah != null && r.attributedMah.isFinite() && r.attributedMah >= 0.0) {
                appHourBatTotal[h] += r.attributedMah
                appHourBatPresent[h] = true
            }
            val hasNet = r.wifiRxBytes != null || r.wifiTxBytes != null || r.mobileRxBytes != null || r.mobileTxBytes != null
            if (hasNet) {
                val net = ((r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L) + (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)).coerceAtLeast(0L).toDouble()
                appHourNetTotal[h] += net
                appHourNetPresent[h] = true
            }
        }

        if (includesToday && liveActivePkg == selectedPackageName && liveActiveElapsedMs > 0L && currentLocalHour in 0..23) {
            if (resolvedAppName.isNullOrBlank() && !liveActiveAppName.isNullOrBlank()) {
                resolvedAppName = liveActiveAppName
            }
            appHourTimeTotal[currentLocalHour] += liveActiveElapsedMs.toDouble()
            if (liveActiveMah > 0.0) {
                appHourBatTotal[currentLocalHour] += liveActiveMah
                appHourBatPresent[currentLocalHour] = true
            }
        }

        var totalTimeMs = 0L
        var onBatTimeMs = 0L
        var totalMahSum = 0.0
        var hasTotalMah = false
        var totalEnergySum = 0.0
        var hasTotalEnergy = false
        var totalWifi = 0L
        var hasWifi = false
        var totalMobile = 0L
        var hasMobile = false
        var totalSessions = 0
        var totalLaunches = 0

        data class DayAccum(
            var fgMs: Long = 0L,
            var mah: Double = 0.0,
            var hasMah: Boolean = false,
            var netBytes: Long = 0L,
            var hasNet: Boolean = false
        )
        val perDayMap = HashMap<String, DayAccum>()

        for (r in allAppDailyRecords) {
            if (r.packageName != selectedPackageName || r.localDate > todayDate) continue
            if (includedDates != null && r.localDate !in includedDates) continue
            if (resolvedAppName.isNullOrBlank() && !r.appName.isNullOrBlank()) {
                resolvedAppName = r.appName
            }
            val fg = r.totalForegroundMs.coerceAtLeast(0L)
            totalTimeMs += fg
            onBatTimeMs += r.onBatteryForegroundMs.coerceAtLeast(0L)
            totalSessions += r.sessionCount.coerceAtLeast(0)
            totalLaunches += r.launchCount.coerceAtLeast(0)

            val dayAcc = perDayMap.getOrPut(r.localDate) { DayAccum() }
            dayAcc.fgMs += fg

            r.attributedMah?.takeIf { it.isFinite() && it >= 0.0 }?.let { m ->
                totalMahSum += m
                hasTotalMah = true
                dayAcc.mah += m
                dayAcc.hasMah = true
            }
            r.attributedEnergyJ?.takeIf { it.isFinite() && it >= 0.0 }?.let { e ->
                totalEnergySum += e
                hasTotalEnergy = true
            }
            if (r.wifiRxBytes != null || r.wifiTxBytes != null) {
                val w = ((r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L)).coerceAtLeast(0L)
                totalWifi += w
                hasWifi = true
                dayAcc.netBytes += w
                dayAcc.hasNet = true
            }
            if (r.mobileRxBytes != null || r.mobileTxBytes != null) {
                val m = ((r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)).coerceAtLeast(0L)
                totalMobile += m
                hasMobile = true
                dayAcc.netBytes += m
                dayAcc.hasNet = true
            }
        }

        if (includesToday && liveActivePkg == selectedPackageName && liveActiveElapsedMs > 0L) {
            if (resolvedAppName.isNullOrBlank() && !liveActiveAppName.isNullOrBlank()) {
                resolvedAppName = liveActiveAppName
            }
            totalTimeMs += liveActiveElapsedMs
            if (!liveIsCharging) onBatTimeMs += liveActiveElapsedMs
            if (totalSessions == 0) totalSessions = 1
            if (totalLaunches == 0) totalLaunches = 1
            val todayAcc = perDayMap.getOrPut(todayDate) { DayAccum() }
            todayAcc.fgMs += liveActiveElapsedMs
            if (liveActiveMah > 0.0) {
                totalMahSum += liveActiveMah
                hasTotalMah = true
                todayAcc.mah += liveActiveMah
                todayAcc.hasMah = true
            }
            if (liveActiveEnergyJ > 0.0) {
                totalEnergySum += liveActiveEnergyJ
                hasTotalEnergy = true
            }
        }

        val finalAppName = resolvedAppName?.takeIf { it.isNotBlank() } ?: appLabelResolver(selectedPackageName)
        val activeDaysCount = perDayMap.values.count { acc ->
            acc.fgMs > 0L || (acc.hasMah && acc.mah > 0.0) || (acc.hasNet && acc.netBytes > 0L)
        }

        var appPeakHour: Int? = null
        var appPeakRawTotal = 0.0
        for (h in 0..23) {
            val v = when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> appHourTimeTotal[h]
                UsageMetricFilter.BATTERY_USED -> if (appHourBatPresent[h]) appHourBatTotal[h] else 0.0
                UsageMetricFilter.NETWORK_USED -> if (appHourNetPresent[h]) appHourNetTotal[h] else 0.0
            }
            if (v > 0.0 && (appPeakHour == null || v > appPeakRawTotal)) {
                appPeakHour = h
                appPeakRawTotal = v
            }
        }

        val scaleMax = deviceProfile.scaleMaxHourlyValue
        val overlayHours = (0..23).map { h ->
            val devBucket = deviceProfile.hours[h]
            val devTotalActive = devBucket.totalRecordedValue
            val devAvgActive = devBucket.averageValue

            val devTotalTime = if (metric == UsageMetricFilter.ALL) devBucket.avgTimeMs * participatingDays else devTotalActive
            val devAvgTime = if (metric == UsageMetricFilter.ALL) devBucket.avgTimeMs else devAvgActive
            val devTotalBat = if (metric == UsageMetricFilter.ALL) devBucket.avgBatteryMah * participatingDays else devTotalActive
            val devAvgBat = if (metric == UsageMetricFilter.ALL) devBucket.avgBatteryMah else devAvgActive
            val devTotalNet = if (metric == UsageMetricFilter.ALL) devBucket.avgNetworkBytes * participatingDays else devTotalActive
            val devAvgNet = if (metric == UsageMetricFilter.ALL) devBucket.avgNetworkBytes else devAvgActive

            val appTotalTime = appHourTimeTotal[h].coerceIn(0.0, devTotalTime)
            val appAvgTime = (appTotalTime / participatingDays).coerceIn(0.0, devAvgTime)
            val otherAvgTime = (devAvgTime - appAvgTime).coerceAtLeast(0.0)

            val appTotalBat = if (appHourBatPresent[h]) appHourBatTotal[h].coerceIn(0.0, devTotalBat) else null
            val appAvgBat = appTotalBat?.let { (it / participatingDays).coerceIn(0.0, devAvgBat) }
            val otherAvgBat = (devAvgBat - (appAvgBat ?: 0.0)).coerceAtLeast(0.0)

            val appTotalNet = if (appHourNetPresent[h]) appHourNetTotal[h].coerceIn(0.0, devTotalNet) else null
            val appAvgNet = appTotalNet?.let { (it / participatingDays).coerceIn(0.0, devAvgNet) }
            val otherAvgNet = (devAvgNet - (appAvgNet ?: 0.0)).coerceAtLeast(0.0)

            val (appTotalActive, appAvgActive, otherAvgActive, otherTotalActive) = when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> Quadruple(
                    appTotalTime,
                    appAvgTime,
                    otherAvgTime,
                    (devTotalTime - appTotalTime).coerceAtLeast(0.0)
                )
                UsageMetricFilter.BATTERY_USED -> {
                    val aTot = appTotalBat ?: 0.0
                    val aAvg = appAvgBat ?: 0.0
                    Quadruple(aTot, aAvg, otherAvgBat, (devTotalBat - aTot).coerceAtLeast(0.0))
                }
                UsageMetricFilter.NETWORK_USED -> {
                    val aTot = appTotalNet ?: 0.0
                    val aAvg = appAvgNet ?: 0.0
                    Quadruple(aTot, aAvg, otherAvgNet, (devTotalNet - aTot).coerceAtLeast(0.0))
                }
            }

            val totalFrac = devBucket.barFraction.coerceIn(0f, 1f)
            val appFrac = if (scaleMax > 0.0) {
                (appAvgActive / scaleMax).toFloat().coerceIn(0f, totalFrac)
            } else 0f
            val otherFrac = (totalFrac - appFrac).coerceAtLeast(0f)

            val appShareOfDevHour = computePercentageShare(appAvgActive, devAvgActive)
            val appShareOf60 = if (metric == UsageMetricFilter.TIME || metric == UsageMetricFilter.ALL) {
                ((appAvgTime / ONE_HOUR_MS.toDouble()) * 100.0).coerceIn(0.0, 100.0)
            } else null
            val devShareOf60 = if (metric == UsageMetricFilter.TIME || metric == UsageMetricFilter.ALL) {
                ((devAvgTime / ONE_HOUR_MS.toDouble()) * 100.0).coerceIn(0.0, 100.0)
            } else null

            App24hContributionHourBucket(
                hourOfDay = h,
                intervalLabel = devBucket.intervalLabel,
                deviceAverageValue = devAvgActive,
                appAverageValue = appAvgActive,
                otherAverageValue = otherAvgActive,
                deviceTotalRecordedValue = devTotalActive,
                appTotalRecordedValue = appTotalActive,
                otherTotalRecordedValue = otherTotalActive,
                appShareOfDeviceHourPct = appShareOfDevHour,
                appShareOf60MinPct = appShareOf60,
                deviceShareOf60MinPct = devShareOf60,
                totalBarFraction = totalFrac,
                appBarFraction = appFrac,
                otherBarFraction = otherFrac,
                isDevicePeak = devBucket.isPeak,
                isAppPeak = appPeakHour != null && h == appPeakHour,
                appAvgTimeMs = appAvgTime,
                deviceAvgTimeMs = devAvgTime,
                otherAvgTimeMs = otherAvgTime,
                appAvgBatteryMah = appAvgBat,
                deviceAvgBatteryMah = devAvgBat,
                otherAvgBatteryMah = otherAvgBat,
                appAvgNetworkBytes = appAvgNet,
                deviceAvgNetworkBytes = devAvgNet,
                otherAvgNetworkBytes = otherAvgNet
            )
        }

        val devHourlyTimeTotal = if (metric == UsageMetricFilter.ALL) {
            deviceProfile.avgDailyTimeMs * participatingDays
        } else if (metric == UsageMetricFilter.TIME) {
            deviceProfile.totalRecordedHourlyValue
        } else 0.0
        val devHourlyBatTotal = if (metric == UsageMetricFilter.ALL) {
            deviceProfile.avgDailyBatteryMah * participatingDays
        } else if (metric == UsageMetricFilter.BATTERY_USED) {
            deviceProfile.totalRecordedHourlyValue
        } else 0.0
        val devHourlyNetTotal = if (metric == UsageMetricFilter.ALL) {
            deviceProfile.avgDailyNetworkBytes * participatingDays
        } else if (metric == UsageMetricFilter.NETWORK_USED) {
            deviceProfile.totalRecordedHourlyValue
        } else 0.0

        val (deviceTimeTotalMs, deviceBatTotalMah, deviceNetTotalBytes) = if (metric == UsageMetricFilter.ALL) {
            Triple(devHourlyTimeTotal.toLong(), devHourlyBatTotal, devHourlyNetTotal.toLong())
        } else {
            val dailyFiltered = allDailyDeviceRecords.filter { d ->
                d.localDate <= todayDate && (includedDates == null || d.localDate in includedDates)
            }
            val dailySot = dailyFiltered.sumOf { it.screenOnMs } +
                (if (includesToday) todayLiveOpenHourlyMs.sum().coerceAtLeast(0L) else 0L)
            val dailyBat = dailyFiltered.sumOf { maxOf(it.wholeDeviceDischargeMah ?: 0.0, it.appAttributedMah ?: 0.0) }
            val dailyNet = dailyFiltered.sumOf {
                ((it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L) + (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L)).coerceAtLeast(0L)
            }
            Triple(
                maxOf(devHourlyTimeTotal.toLong(), dailySot),
                maxOf(devHourlyBatTotal, dailyBat),
                maxOf(devHourlyNetTotal.toLong(), dailyNet)
            )
        }

        val totalNetBytes = if (hasWifi || hasMobile) totalWifi + totalMobile else null
        val totalMahFinal = if (hasTotalMah) totalMahSum else null
        val avgPowerWatts = BatteryMathEngine.computeAveragePowerWatts(
            totalEnergyJ = if (hasTotalEnergy) totalEnergySum else null,
            onBatteryMs = onBatTimeMs
        )

        val longestDayEntry = perDayMap.entries.maxByOrNull { (_, acc) ->
            when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> acc.fgMs.toDouble()
                UsageMetricFilter.BATTERY_USED -> if (acc.hasMah) acc.mah else -1.0
                UsageMetricFilter.NETWORK_USED -> if (acc.hasNet) acc.netBytes.toDouble() else -1.0
            }
        }?.takeIf { (_, acc) ->
            when (metric) {
                UsageMetricFilter.TIME, UsageMetricFilter.ALL -> acc.fgMs > 0L
                UsageMetricFilter.BATTERY_USED -> acc.hasMah && acc.mah > 0.0
                UsageMetricFilter.NETWORK_USED -> acc.hasNet && acc.netBytes > 0L
            }
        }

        val peakBucket = appPeakHour?.let { overlayHours[it] }

        val overlay = App24hContributionOverlay(
            packageName = selectedPackageName,
            appName = finalAppName,
            metric = metric,
            participatingDaysCount = participatingDays,
            hours = overlayHours
        )

        val summary = SelectedApp24hAnalyticsSummary(
            packageName = selectedPackageName,
            appName = finalAppName,
            metric = metric,
            startDate = deviceProfile.startDate,
            endDate = deviceProfile.endDate,
            participatingDaysCount = participatingDays,
            appActiveDaysCount = activeDaysCount,
            totalTimeMs = totalTimeMs,
            avgDailyTimeMs = totalTimeMs / participatingDays,
            deviceTotalTimeMs = deviceTimeTotalMs,
            timeShareOfDevicePct = computePercentageShare(totalTimeMs.toDouble(), maxOf(deviceTimeTotalMs, totalTimeMs).toDouble()),
            totalBatteryMah = totalMahFinal,
            avgDailyBatteryMah = totalMahFinal?.let { it / participatingDays },
            deviceTotalBatteryMah = deviceBatTotalMah,
            batteryShareOfDevicePct = totalMahFinal?.let { computePercentageShare(it, maxOf(deviceBatTotalMah, it)) },
            avgPowerWatts = avgPowerWatts,
            totalNetworkBytes = totalNetBytes,
            wifiBytes = if (hasWifi) totalWifi else null,
            mobileBytes = if (hasMobile) totalMobile else null,
            avgDailyNetworkBytes = totalNetBytes?.let { it / participatingDays },
            deviceTotalNetworkBytes = deviceNetTotalBytes,
            networkShareOfDevicePct = totalNetBytes?.let { computePercentageShare(it.toDouble(), maxOf(deviceNetTotalBytes, it).toDouble()) },
            longestDayDate = longestDayEntry?.key,
            longestDayTimeMs = longestDayEntry?.value?.fgMs ?: 0L,
            longestDayBatteryMah = longestDayEntry?.value?.let { if (it.hasMah) it.mah else null },
            longestDayNetworkBytes = longestDayEntry?.value?.let { if (it.hasNet) it.netBytes else null },
            peakHour = appPeakHour,
            peakHourIntervalLabel = appPeakHour?.let { formatClockHourInterval(it) },
            peakHourAppAverageValue = peakBucket?.appAverageValue ?: 0.0,
            peakHourShareOfDevicePct = peakBucket?.appShareOfDeviceHourPct,
            totalSessions = totalSessions,
            totalLaunches = totalLaunches
        )

        return overlay to summary
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

data class ProfileHourBucket(
    val hourOfDay: Int,
    val intervalLabel: String,
    val totalRecordedMs: Long,
    val averageScreenOnMs: Long,
    val shareOfTotalPct: Double,
    val barFractionOf60Min: Float,
    val isPeak: Boolean
)

data class TwentyFourHourProfile(
    val startDate: String = "",
    val endDate: String = "",
    val totalCalendarDays: Int = 1,
    val averageDailyScreenOnMs: Long = 0L,
    val totalRecordedHourlyScreenOnMs: Long = 0L,
    val peakHour: Int? = null,
    val peakHourIntervalLabel: String? = null,
    val peakHourAverageMs: Long = 0L,
    val hours: List<ProfileHourBucket> = (0..23).map { h ->
        ProfileHourBucket(
            hourOfDay = h,
            intervalLabel = TwentyFourHourAnalyticsEngine.formatClockHourInterval(h),
            totalRecordedMs = 0L,
            averageScreenOnMs = 0L,
            shareOfTotalPct = 0.0,
            barFractionOf60Min = 0f,
            isPeak = false
        )
    },
    val dailyOnlyDatesCount: Int = 0,
    val detailedHourlyDaysCount: Int = 0
)

data class TimelineAppEntry(
    val packageName: String,
    val appName: String,
    val foregroundMs: Long,
    val attributedMah: Double?,
    val onBatteryMs: Long?
)

data class TimelineHourEntry(
    val hourOfDay: Int,
    val intervalLabel: String,
    val totalScreenOnMs: Long,
    val barFraction: Float,
    val topApps: List<TimelineAppEntry>,
    val isFutureHour: Boolean
)

data class TotalHourlyTimeline(
    val startDate: String = "",
    val endDate: String = "",
    val dayCount: Int = 1,
    val includesToday: Boolean = true,
    val totalScreenOnMs: Long = 0L,
    val hours: List<TimelineHourEntry> = (0..23).map { h ->
        TimelineHourEntry(
            hourOfDay = h,
            intervalLabel = TwentyFourHourAnalyticsEngine.formatClockHourInterval(h),
            totalScreenOnMs = 0L,
            barFraction = 0f,
            topApps = emptyList(),
            isFutureHour = false
        )
    },
    val isDailyOnlyRecord: Boolean = false,
    val dailyOnlyDatesCount: Int = 0,
    val dailyOnlyRecordedTotalMs: Long = 0L
)

data class MetricProfileHourBucket(
    val hourOfDay: Int,
    val intervalLabel: String,
    val totalRecordedValue: Double,
    val averageValue: Double,
    val shareOfTotalPct: Double,
    val barFraction: Float,
    val isPeak: Boolean,
    val avgTimeMs: Double = 0.0,
    val avgBatteryMah: Double = 0.0,
    val avgNetworkBytes: Double = 0.0,
    val timeSharePct: Double = 0.0,
    val batterySharePct: Double = 0.0,
    val networkSharePct: Double = 0.0
)

data class MetricTwentyFourHourProfile(
    val metric: UsageMetricFilter = UsageMetricFilter.TIME,
    val startDate: String = "",
    val endDate: String = "",
    val totalCalendarDays: Int = 1,
    val activeRecordedDays: Int = 0,
    val averageDailyValue: Double = 0.0,
    val totalRecordedHourlyValue: Double = 0.0,
    val peakHour: Int? = null,
    val peakHourIntervalLabel: String? = null,
    val peakHourAverageValue: Double = 0.0,
    val scaleMaxHourlyValue: Double = 0.0,
    val avgDailyTimeMs: Double = 0.0,
    val avgDailyBatteryMah: Double = 0.0,
    val avgDailyNetworkBytes: Double = 0.0,
    val hours: List<MetricProfileHourBucket> = (0..23).map { h ->
        MetricProfileHourBucket(
            hourOfDay = h,
            intervalLabel = TwentyFourHourAnalyticsEngine.formatClockHourInterval(h),
            totalRecordedValue = 0.0,
            averageValue = 0.0,
            shareOfTotalPct = 0.0,
            barFraction = 0f,
            isPeak = false
        )
    },
    val dailyOnlyDatesCount: Int = 0,
    val detailedHourlyDaysCount: Int = 0
)

data class MetricTimelineAppEntry(
    val packageName: String,
    val appName: String,
    val foregroundMs: Long,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val onBatteryMs: Long?,
    val wifiBytes: Long?,
    val mobileBytes: Long?,
    val totalNetBytes: Long?
)

data class MetricTimelineHourEntry(
    val hourOfDay: Int,
    val intervalLabel: String,
    val totalValue: Double,
    val barFraction: Float,
    val topApps: List<MetricTimelineAppEntry>,
    val isFutureHour: Boolean,
    val totalTimeMs: Double = 0.0,
    val totalBatteryMah: Double = 0.0,
    val totalNetworkBytes: Double = 0.0
)

data class MetricTotalHourlyTimeline(
    val metric: UsageMetricFilter = UsageMetricFilter.TIME,
    val startDate: String = "",
    val endDate: String = "",
    val dayCount: Int = 1,
    val includesToday: Boolean = true,
    val totalValue: Double = 0.0,
    val totalTimeMs: Double = 0.0,
    val totalBatteryMah: Double = 0.0,
    val totalNetworkBytes: Double = 0.0,
    val hours: List<MetricTimelineHourEntry> = (0..23).map { h ->
        MetricTimelineHourEntry(
            hourOfDay = h,
            intervalLabel = TwentyFourHourAnalyticsEngine.formatClockHourInterval(h),
            totalValue = 0.0,
            barFraction = 0f,
            topApps = emptyList(),
            isFutureHour = false
        )
    },
    val isDailyOnlyRecord: Boolean = false,
    val dailyOnlyDatesCount: Int = 0,
    val dailyOnlyRecordedTotalValue: Double = 0.0
)

data class DeviceHourly24hContext(
    val hourlyDeviceTotalsMs: List<Long> = List(24) { 0L },
    val trackedDeviceDays: Int = 1
)

data class TwentyFourHourSelectableApp(
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val foregroundMsInScope: Long,
    val batteryMahInScope: Double?,
    val networkBytesInScope: Long?,
    val lifetimeForegroundMs: Long,
    val hasActivityInSelectedDates: Boolean
)

data class App24hContributionHourBucket(
    val hourOfDay: Int,
    val intervalLabel: String,
    val deviceAverageValue: Double,
    val appAverageValue: Double,
    val otherAverageValue: Double,
    val deviceTotalRecordedValue: Double,
    val appTotalRecordedValue: Double,
    val otherTotalRecordedValue: Double,
    val appShareOfDeviceHourPct: Double?,
    val appShareOf60MinPct: Double?,
    val deviceShareOf60MinPct: Double?,
    val totalBarFraction: Float,
    val appBarFraction: Float,
    val otherBarFraction: Float,
    val isDevicePeak: Boolean,
    val isAppPeak: Boolean,
    val appAvgTimeMs: Double = 0.0,
    val deviceAvgTimeMs: Double = 0.0,
    val otherAvgTimeMs: Double = 0.0,
    val appAvgBatteryMah: Double? = null,
    val deviceAvgBatteryMah: Double = 0.0,
    val otherAvgBatteryMah: Double = 0.0,
    val appAvgNetworkBytes: Double? = null,
    val deviceAvgNetworkBytes: Double = 0.0,
    val otherAvgNetworkBytes: Double = 0.0
)

data class App24hContributionOverlay(
    val packageName: String,
    val appName: String,
    val metric: UsageMetricFilter,
    val participatingDaysCount: Int,
    val hours: List<App24hContributionHourBucket> = emptyList()
)

data class SelectedApp24hAnalyticsSummary(
    val packageName: String,
    val appName: String,
    val metric: UsageMetricFilter,
    val startDate: String,
    val endDate: String,
    val participatingDaysCount: Int,
    val appActiveDaysCount: Int,
    val totalTimeMs: Long,
    val avgDailyTimeMs: Long,
    val deviceTotalTimeMs: Long,
    val timeShareOfDevicePct: Double?,
    val totalBatteryMah: Double?,
    val avgDailyBatteryMah: Double?,
    val deviceTotalBatteryMah: Double,
    val batteryShareOfDevicePct: Double?,
    val avgPowerWatts: Double?,
    val totalNetworkBytes: Long?,
    val wifiBytes: Long?,
    val mobileBytes: Long?,
    val avgDailyNetworkBytes: Long?,
    val deviceTotalNetworkBytes: Long,
    val networkShareOfDevicePct: Double?,
    val longestDayDate: String?,
    val longestDayTimeMs: Long,
    val longestDayBatteryMah: Double?,
    val longestDayNetworkBytes: Long?,
    val peakHour: Int?,
    val peakHourIntervalLabel: String?,
    val peakHourAppAverageValue: Double,
    val peakHourShareOfDevicePct: Double?,
    val totalSessions: Int,
    val totalLaunches: Int
)
