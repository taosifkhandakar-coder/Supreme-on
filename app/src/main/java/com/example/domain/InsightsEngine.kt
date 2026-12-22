package com.example.domain

import com.example.data.db.AppDailyRecordRow
import com.example.data.db.AppUsageSummaryRow
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class InsightCategory { USAGE, BATTERY, NETWORK }
enum class InsightSeverity { INFO, POSITIVE, WARNING }

data class DeviceInsight(
    val category: InsightCategory,
    val severity: InsightSeverity,
    val title: String,
    val detail: String,
    val basisLabel: String = "Measured", // Kept for metadata compatibility
    val highlightValue: String = ""
)

data class PeakAppDayRecord(
    val rank: Int,
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val localDate: String,
    val foregroundMs: Long,
    val onBatteryMs: Long,
    val chargingMs: Long,
    val sessionCount: Int,
    val attributedMah: Double?,
    val batteryRatePctPerHr: Double?,
    val networkBytes: Long?,
    val pctOfDayScreenOn: Double?
)

data class AppDrainRateHighlight(
    val rank: Int,
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val ratePctPerHr: Double,
    val totalMah: Double,
    val onBatteryMs: Long,
    val avgPowerW: Double?
)

data class AppCumulativeHighlight(
    val rank: Int,
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val totalForegroundMs: Long,
    val activeDays: Int,
    val avgDailyForegroundMs: Long,
    val avgSessionMs: Long,
    val sessionCount: Int,
    val totalMah: Double?,
    val totalNetworkBytes: Long?,
    val shareOfTotalFgPct: Double?
)

data class UsageTabInsightsBundle(
    val top10LongestDayApps: List<PeakAppDayRecord> = emptyList(),
    val top10CumulativeApps: List<AppCumulativeHighlight> = emptyList(),
    val topDrainRateApps: List<AppDrainRateHighlight> = emptyList(),
    val peakDeviceDayDate: String? = null,
    val peakDeviceDaySotMs: Long = 0L,
    val totalTrackedDays: Int = 0,
    val totalAppsObserved: Int = 0,
    val avgDailyScreenOnMs: Long = 0L,
    val top3ConcentrationPct: Double? = null,
    val onBatterySharePct: Double? = null,
    val totalForegroundMs: Long = 0L,
    val totalSessions: Int = 0,
    val avgSessionDurationMs: Long = 0L,
    val facts: List<DeviceInsight> = emptyList()
)

data class AppDayHighlight(
    val rank: Int,
    val localDate: String,
    val foregroundMs: Long,
    val onBatteryMs: Long,
    val chargingMs: Long,
    val sessionCount: Int,
    val launchCount: Int,
    val attributedMah: Double?,
    val attributedEnergyJ: Double?,
    val batteryRatePctPerHr: Double?,
    val networkBytes: Long?,
    val pctOfDeviceDaySot: Double?
)

data class AppRecentDayPoint(
    val localDate: String,
    val dayShort: String,
    val foregroundMs: Long,
    val attributedMah: Double?,
    val networkBytes: Long?,
    val deviceScreenOnMs: Long = 0L
)

data class AppWeekdayAverageEntry(
    val calendarDayOfWeek: Int,
    val weekdayName: String,
    val weekdayShort: String,
    val occurrenceCount: Int,
    val activeDayCount: Int,
    val totalForegroundMs: Long,
    val averageMs: Long?,
    val isHighestAverage: Boolean = false,
    val deviceAverageMs: Long? = null,
    val isHighestDeviceAverage: Boolean = false
)

data class AppWeekdayAverageResult(
    val startDate: String,
    val endDate: String,
    val totalDatesEvaluated: Int,
    val entries: List<AppWeekdayAverageEntry> = emptyList()
)

data class AppDetailedInsightsBundle(
    val packageName: String,
    val totalForegroundMs: Long = 0L,
    val onBatteryForegroundMs: Long = 0L,
    val chargingForegroundMs: Long = 0L,
    val recoveredForegroundMs: Long = 0L,
    val totalSessions: Int = 0,
    val totalLaunches: Int = 0,
    val avgSessionMs: Long = 0L,
    val activeDaysCount: Int = 0,
    val dailyAvgWhenActiveMs: Long = 0L,
    val firstDate: String? = null,
    val lastDate: String? = null,
    val shareOfTrackedSotPct: Double? = null,
    val totalAttributedMah: Double? = null,
    val totalEnergyJ: Double? = null,
    val avgPowerW: Double? = null,
    val drainRatePctPerHr: Double? = null,
    val wifiRxBytes: Long? = null,
    val wifiTxBytes: Long? = null,
    val mobileRxBytes: Long? = null,
    val mobileTxBytes: Long? = null,
    val totalWifiBytes: Long? = null,
    val totalMobileBytes: Long? = null,
    val totalNetworkBytes: Long? = null,
    val totalDownloadBytes: Long? = null,
    val totalUploadBytes: Long? = null,
    val hourlyForeground24h: List<Long> = List(24) { 0L },
    val peakHour: Int? = null,
    val peakHourForegroundMs: Long = 0L,
    val timeOfDayLabel: String? = null,
    val top10LongestDays: List<AppDayHighlight> = emptyList(),
    val recent7DayAvgMs: Long? = null,
    val prev7DayAvgMs: Long? = null,
    val recent7DayDeltaPct: Int? = null,
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val trackedWindowDays: Int = 0,
    val activeDayRatioPct: Double? = null,
    val weekdayAvgMs: Long? = null,
    val weekendAvgMs: Long? = null,
    val medianDailyMs: Long? = null,
    val launchesPerSession: Double? = null,
    val avgMahPerSession: Double? = null,
    val avgEnergyJPerSession: Double? = null,
    val avgNetBytesPerSession: Long? = null,
    val chargingSharePct: Double? = null,
    val recent14DayPoints: List<AppRecentDayPoint> = emptyList(),
    val appDurationBands1h: List<DurationBandRow> = emptyList(),
    val appCumulativeThresholds1h: List<CumulativeThresholdRow> = emptyList(),
    val appOver12hDaysCount: Int = 0,
    val facts: List<DeviceInsight> = emptyList()
)

object InsightsEngine {
    fun generateInsights(
        today: DailyAggregateEntity?,
        recentDays: List<DailyAggregateEntity>,
        todayHours: List<HourlyDeviceAggregateEntity>,
        topApps: List<AppUsageSummaryRow>,
        monthlyMobileAllowanceGb: Double,
        monthlyMobileUsedBytes: Long?,
        batteryHealthPct: Double?
    ): List<DeviceInsight> {
        val list = mutableListOf<DeviceInsight>()

        // 1. Most-used application
        val topApp = topApps.maxByOrNull { it.totalForegroundMs }
        if (topApp != null && topApp.totalForegroundMs >= 60_000L) {
            val totalFg = topApps.sumOf { it.totalForegroundMs }.coerceAtLeast(1L)
            val share = (topApp.totalForegroundMs * 100.0 / totalFg).toInt()
            val visitsLabel = if (topApp.sessionCount == 1) "1 visit" else "${topApp.sessionCount} visits"
            list.add(
                DeviceInsight(
                    category = InsightCategory.USAGE,
                    severity = InsightSeverity.INFO,
                    title = "Most Used Today",
                    highlightValue = TimeAndFormatUtils.formatDurationSeconds(topApp.totalForegroundMs),
                    detail = "${topApp.appName ?: topApp.packageName} • $share% share • $visitsLabel",
                    basisLabel = "Measured"
                )
            )
        }

        // 2. Daily vs 7-day average screen-time comparison
        val pastDays = recentDays.filter { it.localDate != today?.localDate && it.screenOnMs > 0L }
        if (today != null && pastDays.isNotEmpty()) {
            val avgPastMs = pastDays.map { it.screenOnMs }.average().toLong()
            if (avgPastMs > 60_000L) {
                val deltaPct = (((today.screenOnMs - avgPastMs) * 100.0) / avgPastMs).toInt()
                val sign = if (deltaPct >= 0) "+" else ""
                list.add(
                    DeviceInsight(
                        category = InsightCategory.USAGE,
                        severity = if (deltaPct > 25) InsightSeverity.WARNING else if (deltaPct < -10) InsightSeverity.POSITIVE else InsightSeverity.INFO,
                        title = "Screen Time vs Avg",
                        highlightValue = "$sign$deltaPct%",
                        detail = "${TimeAndFormatUtils.formatDurationSeconds(today.screenOnMs)} today • ${TimeAndFormatUtils.formatDurationSeconds(avgPastMs)} ${pastDays.size}d avg",
                        basisLabel = "Measured"
                    )
                )
            }
        }

        // 3. Peak active hour today
        val peakHour = todayHours.maxByOrNull { it.screenOnMs }
        if (peakHour != null && peakHour.screenOnMs >= 60_000L) {
            val hStart = "%02d:00".format(peakHour.hourOfDay)
            val hEnd = "%02d:00".format((peakHour.hourOfDay + 1) % 24)
            list.add(
                DeviceInsight(
                    category = InsightCategory.USAGE,
                    severity = InsightSeverity.INFO,
                    title = "Busiest Hour Today",
                    highlightValue = TimeAndFormatUtils.formatDurationSeconds(peakHour.screenOnMs),
                    detail = "$hStart–$hEnd",
                    basisLabel = "Measured"
                )
            )
        }

        // 4. Highest battery-consuming app
        val topDrainApp = topApps.filter { (it.attributedMah ?: 0.0) > 0.5 }.maxByOrNull { it.attributedMah ?: 0.0 }
        if (topDrainApp != null) {
            val avgW = BatteryMathEngine.computeAveragePowerWatts(
                topDrainApp.attributedEnergyJ,
                topDrainApp.onBatteryForegroundMs
            )
            val powerPart = avgW?.let { " • ${TimeAndFormatUtils.formatPowerW(it)} avg" }.orEmpty()
            list.add(
                DeviceInsight(
                    category = InsightCategory.BATTERY,
                    severity = InsightSeverity.WARNING,
                    title = "Top Battery User",
                    highlightValue = TimeAndFormatUtils.formatMah(topDrainApp.attributedMah),
                    detail = "${topDrainApp.appName ?: topDrainApp.packageName}$powerPart",
                    basisLabel = "Estimated"
                )
            )
        }

        // 5. Screen-on vs screen-off discharge ratio
        if (today != null && (today.screenOffDischargeMah ?: 0.0) > 1.0 && (today.wholeDeviceDischargeMah ?: 0.0) > 1.0) {
            val offShare = ((today.screenOffDischargeMah!! / today.wholeDeviceDischargeMah!!) * 100.0).toInt().coerceIn(0, 100)
            list.add(
                DeviceInsight(
                    category = InsightCategory.BATTERY,
                    severity = if (offShare > 35) InsightSeverity.WARNING else InsightSeverity.POSITIVE,
                    title = "Standby Drain",
                    highlightValue = "$offShare%",
                    detail = "${TimeAndFormatUtils.formatMah(today.screenOffDischargeMah)} screen-off / ${TimeAndFormatUtils.formatMah(today.wholeDeviceDischargeMah)} total",
                    basisLabel = "Measured"
                )
            )
        }

        // 6. Battery health status
        if (batteryHealthPct != null) {
            val statusPhrase = when {
                batteryHealthPct >= 85.0 -> "Healthy condition"
                batteryHealthPct >= 75.0 -> "Moderate wear"
                else -> "Noticeable wear"
            }
            list.add(
                DeviceInsight(
                    category = InsightCategory.BATTERY,
                    severity = when {
                        batteryHealthPct >= 85.0 -> InsightSeverity.POSITIVE
                        batteryHealthPct >= 75.0 -> InsightSeverity.INFO
                        else -> InsightSeverity.WARNING
                    },
                    title = "Battery Health",
                    highlightValue = "${"%.1f".format(batteryHealthPct)}%",
                    detail = "$statusPhrase • vs design capacity",
                    basisLabel = "Estimated"
                )
            )
        }

        // 7. Network Wi-Fi vs Mobile & allowance check
        if (today != null) {
            val wifi = (today.wifiRxBytes ?: 0L) + (today.wifiTxBytes ?: 0L)
            val mobile = (today.mobileRxBytes ?: 0L) + (today.mobileTxBytes ?: 0L)
            if (wifi + mobile > 0L) {
                val wifiPct = (wifi * 100L / (wifi + mobile)).toInt()
                val mobilePct = 100 - wifiPct
                val dominantBadge = if (wifiPct >= mobilePct) "$wifiPct% Wi-Fi" else "$mobilePct% Mobile"
                list.add(
                    DeviceInsight(
                        category = InsightCategory.NETWORK,
                        severity = InsightSeverity.INFO,
                        title = "Today's Data Mix",
                        highlightValue = dominantBadge,
                        detail = "Wi-Fi ${TimeAndFormatUtils.formatBytes(wifi)} • Mobile ${TimeAndFormatUtils.formatBytes(mobile)}",
                        basisLabel = "Measured"
                    )
                )
            }
        }

        if (monthlyMobileUsedBytes != null && monthlyMobileAllowanceGb > 0.0) {
            val allowanceBytes = (monthlyMobileAllowanceGb * 1_073_741_824.0).toLong()
            val pct = ((monthlyMobileUsedBytes * 100.0) / allowanceBytes).toInt()
            if (pct >= 70) {
                list.add(
                    DeviceInsight(
                        category = InsightCategory.NETWORK,
                        severity = InsightSeverity.WARNING,
                        title = "Mobile Data Plan",
                        highlightValue = "$pct%",
                        detail = "${TimeAndFormatUtils.formatBytes(monthlyMobileUsedBytes)} / ${"%.1f".format(monthlyMobileAllowanceGb)} GB limit",
                        basisLabel = "Measured"
                    )
                )
            }
        }

        return list
    }

    /**
     * Computes rich cross-day Usage Insights across all recorded history:
     * - Top 10 apps used longest in any single day
     * - Top 10 cumulative apps, highest drain-rate apps (%/h), habit concentration & facts
     */
    fun computeUsageTabInsights(
        allAppDailyRecords: List<AppDailyRecordRow>,
        dailyScreenOnByDate: Map<String, Long>,
        effectiveCapacityMah: Double,
        includeSystemApps: Boolean,
        todayDate: String,
        liveActivePkg: String? = null,
        liveActiveAppName: String? = null,
        liveActiveElapsedMs: Long = 0L,
        liveIsCharging: Boolean = false,
        liveActiveMah: Double = 0.0,
        liveActiveEnergyJ: Double = 0.0,
        todayLiveScreenOnMs: Long = 0L,
        deviceInsights: List<DeviceInsight> = emptyList(),
        appLabelResolver: (String) -> String = { it }
    ): UsageTabInsightsBundle {
        // Merge live foreground session into today's daily record
        val mergedRecords = if (liveActivePkg != null && liveActiveElapsedMs > 0L) {
            val idx = allAppDailyRecords.indexOfFirst { it.packageName == liveActivePkg && it.localDate == todayDate }
            if (idx >= 0) {
                allAppDailyRecords.mapIndexed { i, r ->
                    if (i != idx) r else r.copy(
                        totalForegroundMs = r.totalForegroundMs + liveActiveElapsedMs,
                        onBatteryForegroundMs = if (!liveIsCharging) r.onBatteryForegroundMs + liveActiveElapsedMs else r.onBatteryForegroundMs,
                        chargingForegroundMs = if (liveIsCharging) r.chargingForegroundMs + liveActiveElapsedMs else r.chargingForegroundMs,
                        attributedMah = if (r.attributedMah != null || liveActiveMah > 0.0) (r.attributedMah ?: 0.0) + liveActiveMah else null,
                        attributedEnergyJ = if (r.attributedEnergyJ != null || liveActiveEnergyJ > 0.0) (r.attributedEnergyJ ?: 0.0) + liveActiveEnergyJ else null
                    )
                }
            } else {
                allAppDailyRecords + AppDailyRecordRow(
                    packageName = liveActivePkg,
                    appName = liveActiveAppName ?: appLabelResolver(liveActivePkg),
                    isSystemApp = false,
                    localDate = todayDate,
                    totalForegroundMs = liveActiveElapsedMs,
                    onBatteryForegroundMs = if (!liveIsCharging) liveActiveElapsedMs else 0L,
                    chargingForegroundMs = if (liveIsCharging) liveActiveElapsedMs else 0L,
                    sessionCount = 1,
                    launchCount = 1,
                    attributedMah = liveActiveMah.takeIf { it > 0.0 },
                    attributedEnergyJ = liveActiveEnergyJ.takeIf { it > 0.0 },
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null
                )
            }
        } else {
            allAppDailyRecords
        }

        val mergedDailySot = dailyScreenOnByDate.toMutableMap()
        if (todayLiveScreenOnMs > 0L) {
            mergedDailySot[todayDate] = maxOf(mergedDailySot[todayDate] ?: 0L, todayLiveScreenOnMs)
        }

        val filtered = mergedRecords.filter { row ->
            (includeSystemApps || row.isSystemApp != true) &&
                (row.totalForegroundMs > 0L || (row.attributedMah ?: 0.0) > 0.0 || sumRowNet(row) > 0L)
        }

        // Top 10 apps with the longest single-day foreground usage across all recorded dates
        val byPkg = filtered.groupBy { it.packageName }
        val peakRecords = byPkg.values.mapNotNull { rows ->
            val peak = rows
                .filter { it.totalForegroundMs > 0L }
                .maxWithOrNull(compareBy<AppDailyRecordRow> { it.totalForegroundMs }.thenBy { it.localDate })
                ?: return@mapNotNull null
            val daySot = mergedDailySot[peak.localDate] ?: 0L
            val net = sumRowNetNullable(peak)
            val rate = BatteryMathEngine.computeAppBatteryRatePctPerHr(
                attributedMah = peak.attributedMah,
                onBatteryForegroundMs = peak.onBatteryForegroundMs,
                effectiveCapacityMah = effectiveCapacityMah
            )
            PeakAppDayRecord(
                rank = 0,
                packageName = peak.packageName,
                appName = peak.appName ?: appLabelResolver(peak.packageName),
                isSystemApp = peak.isSystemApp == true,
                localDate = peak.localDate,
                foregroundMs = peak.totalForegroundMs,
                onBatteryMs = peak.onBatteryForegroundMs,
                chargingMs = peak.chargingForegroundMs,
                sessionCount = peak.sessionCount,
                attributedMah = peak.attributedMah,
                batteryRatePctPerHr = rate,
                networkBytes = net,
                pctOfDayScreenOn = TwentyFourHourAnalyticsEngine.computeAppUsagePercentageOfSot(
                    appForegroundMs = peak.totalForegroundMs,
                    totalScreenOnMs = daySot
                )
            )
        }.sortedWith(
            compareByDescending<PeakAppDayRecord> { it.foregroundMs }
                .thenByDescending { it.localDate }
        ).take(10).mapIndexed { index, rec -> rec.copy(rank = index + 1) }

        val totalFgMs = filtered.sumOf { it.totalForegroundMs }
        val totalOnBatMs = filtered.sumOf { it.onBatteryForegroundMs }
        val totalSessions = filtered.sumOf { it.sessionCount }
        val avgSessionMs = if (totalSessions > 0) totalFgMs / totalSessions else 0L

        val cumulativeApps = byPkg.entries.mapNotNull { (pkg, rows) ->
            val pkgFg = rows.sumOf { it.totalForegroundMs }
            if (pkgFg <= 0L) return@mapNotNull null
            val activeDays = rows.count { it.totalForegroundMs > 0L }.coerceAtLeast(1)
            val sess = rows.sumOf { it.sessionCount }
            val mah = rows.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
            val net = rows.mapNotNull { sumRowNetNullable(it) }.takeIf { it.isNotEmpty() }?.sum()
            val name = rows.firstNotNullOfOrNull { it.appName } ?: appLabelResolver(pkg)
            val isSys = rows.any { it.isSystemApp == true }
            AppCumulativeHighlight(
                rank = 0,
                packageName = pkg,
                appName = name,
                isSystemApp = isSys,
                totalForegroundMs = pkgFg,
                activeDays = activeDays,
                avgDailyForegroundMs = pkgFg / activeDays,
                avgSessionMs = if (sess > 0) pkgFg / sess else pkgFg,
                sessionCount = sess,
                totalMah = mah,
                totalNetworkBytes = net,
                shareOfTotalFgPct = TwentyFourHourAnalyticsEngine.computePercentageShare(pkgFg.toDouble(), totalFgMs.toDouble())
            )
        }.sortedByDescending { it.totalForegroundMs }
            .take(10)
            .mapIndexed { idx, item -> item.copy(rank = idx + 1) }

        val topDrainRateApps = byPkg.entries.mapNotNull { (pkg, rows) ->
            val onBatMs = rows.sumOf { it.onBatteryForegroundMs }
            val mah = rows.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum() ?: return@mapNotNull null
            if (onBatMs < 300_000L || mah <= 0.5) return@mapNotNull null // require >=5m on-battery for stable %/h
            val rate = BatteryMathEngine.computeAppBatteryRatePctPerHr(mah, onBatMs, effectiveCapacityMah)
                ?: return@mapNotNull null
            val energyJ = rows.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum()
            val avgW = BatteryMathEngine.computeAveragePowerWatts(energyJ, onBatMs)
            AppDrainRateHighlight(
                rank = 0,
                packageName = pkg,
                appName = rows.firstNotNullOfOrNull { it.appName } ?: appLabelResolver(pkg),
                isSystemApp = rows.any { it.isSystemApp == true },
                ratePctPerHr = rate,
                totalMah = mah,
                onBatteryMs = onBatMs,
                avgPowerW = avgW
            )
        }.sortedByDescending { it.ratePctPerHr }
            .take(5)
            .mapIndexed { idx, item -> item.copy(rank = idx + 1) }

        val activeSotEntries = mergedDailySot.filter { it.value > 0L }
        val peakDeviceDay = activeSotEntries.maxByOrNull { it.value }
        val avgDailySot = if (activeSotEntries.isNotEmpty()) {
            activeSotEntries.values.sum() / activeSotEntries.size
        } else 0L

        val top3ConcentrationPct = if (totalFgMs > 0L && cumulativeApps.isNotEmpty()) {
            val top3Sum = cumulativeApps.take(3).sumOf { it.totalForegroundMs }
            TwentyFourHourAnalyticsEngine.computePercentageShare(top3Sum.toDouble(), totalFgMs.toDouble())
        } else null

        val onBatterySharePct = if (totalFgMs > 0L) {
            TwentyFourHourAnalyticsEngine.computePercentageShare(totalOnBatMs.toDouble(), totalFgMs.toDouble())
        } else null

        val facts = mutableListOf<DeviceInsight>()

        // Fact 1: All-time Single-Day App Record
        peakRecords.firstOrNull()?.let { top ->
            val sotSuffix = top.pctOfDayScreenOn?.let {
                " • ${String.format(Locale.US, "%.1f%%", it)} of day"
            }.orEmpty()
            facts.add(
                DeviceInsight(
                    category = InsightCategory.USAGE,
                    severity = InsightSeverity.INFO,
                    title = "Longest Day Run",
                    highlightValue = TimeAndFormatUtils.formatDurationSeconds(top.foregroundMs),
                    detail = "${top.appName} • ${top.localDate}$sotSuffix",
                    basisLabel = "Measured"
                )
            )
        }

        // Fact 2: Top-3 Concentration Habit
        if (top3ConcentrationPct != null && cumulativeApps.size >= 3) {
            val names = cumulativeApps.take(3).joinToString(", ") { it.appName }
            facts.add(
                DeviceInsight(
                    category = InsightCategory.USAGE,
                    severity = if (top3ConcentrationPct >= 75.0) InsightSeverity.WARNING else InsightSeverity.POSITIVE,
                    title = "Top 3 Apps Share",
                    highlightValue = String.format(Locale.US, "%.0f%%", top3ConcentrationPct),
                    detail = names,
                    basisLabel = "Measured"
                )
            )
        }

        // Fact 3: Deep-Focus vs Frequent-Check App
        val deepFocus = cumulativeApps.filter { it.totalForegroundMs >= 300_000L }.maxByOrNull { it.avgSessionMs }
        if (deepFocus != null && deepFocus.avgSessionMs >= 60_000L) {
            val visitsLabel = if (deepFocus.sessionCount == 1) "1 visit" else "${deepFocus.sessionCount} visits"
            facts.add(
                DeviceInsight(
                    category = InsightCategory.USAGE,
                    severity = InsightSeverity.INFO,
                    title = "Longest Avg Session",
                    highlightValue = TimeAndFormatUtils.formatDurationSeconds(deepFocus.avgSessionMs),
                    detail = "${deepFocus.appName} • $visitsLabel",
                    basisLabel = "Measured"
                )
            )
        }

        // Fact 4: Peak Device Day
        if (peakDeviceDay != null) {
            facts.add(
                DeviceInsight(
                    category = InsightCategory.USAGE,
                    severity = InsightSeverity.INFO,
                    title = "Heaviest Day",
                    highlightValue = TimeAndFormatUtils.formatDurationSeconds(peakDeviceDay.value),
                    detail = "${peakDeviceDay.key} • avg ${TimeAndFormatUtils.formatDurationSeconds(avgDailySot)}/day",
                    basisLabel = "Measured"
                )
            )
        }

        // Fact 5: Charging vs On-Battery Usage Habit
        if (onBatterySharePct != null && totalFgMs >= 600_000L) {
            val chgPct = (100.0 - onBatterySharePct).coerceAtLeast(0.0)
            facts.add(
                DeviceInsight(
                    category = InsightCategory.BATTERY,
                    severity = if (chgPct >= 30.0) InsightSeverity.WARNING else InsightSeverity.POSITIVE,
                    title = "On-Battery Usage",
                    highlightValue = String.format(Locale.US, "%.0f%%", onBatterySharePct),
                    detail = "${String.format(Locale.US, "%.0f%%", chgPct)} charging (${TimeAndFormatUtils.formatDurationSeconds(totalFgMs - totalOnBatMs)})",
                    basisLabel = "Measured"
                )
            )
        }

        // Fact 6: Highest Drain Intensity (%/h)
        topDrainRateApps.firstOrNull()?.let { drainer ->
            facts.add(
                DeviceInsight(
                    category = InsightCategory.BATTERY,
                    severity = if (drainer.ratePctPerHr >= 20.0) InsightSeverity.WARNING else InsightSeverity.INFO,
                    title = "Fastest Drain Rate",
                    highlightValue = TimeAndFormatUtils.formatPctPerHour(drainer.ratePctPerHr),
                    detail = "${drainer.appName} • ${TimeAndFormatUtils.formatPowerW(drainer.avgPowerW)} • ${TimeAndFormatUtils.formatMah(drainer.totalMah)}",
                    basisLabel = "Estimated"
                )
            )
        }

        // Fact 7: Highest Network App across all recorded days
        val topNet = cumulativeApps.filter { (it.totalNetworkBytes ?: 0L) > 0L }.maxByOrNull { it.totalNetworkBytes ?: 0L }
        if (topNet != null) {
            val daysLabel = if (topNet.activeDays == 1) "1 day" else "${topNet.activeDays} days"
            facts.add(
                DeviceInsight(
                    category = InsightCategory.NETWORK,
                    severity = InsightSeverity.INFO,
                    title = "Top Data Consumer",
                    highlightValue = TimeAndFormatUtils.formatBytes(topNet.totalNetworkBytes),
                    detail = "${topNet.appName} • $daysLabel",
                    basisLabel = "Measured"
                )
            )
        }

        // Append non-duplicating device insights (e.g. standby drain, battery health, mobile cap)
        deviceInsights.forEach { d ->
            val duplicate = facts.any { it.title == d.title }
            if (!duplicate) facts.add(d)
        }

        return UsageTabInsightsBundle(
            top10LongestDayApps = peakRecords,
            top10CumulativeApps = cumulativeApps,
            topDrainRateApps = topDrainRateApps,
            peakDeviceDayDate = peakDeviceDay?.key,
            peakDeviceDaySotMs = peakDeviceDay?.value ?: 0L,
            totalTrackedDays = maxOf(activeSotEntries.size, filtered.map { it.localDate }.distinct().size),
            totalAppsObserved = byPkg.size,
            avgDailyScreenOnMs = avgDailySot,
            top3ConcentrationPct = top3ConcentrationPct,
            onBatterySharePct = onBatterySharePct,
            totalForegroundMs = totalFgMs,
            totalSessions = totalSessions,
            avgSessionDurationMs = avgSessionMs,
            facts = facts
        )
    }

    /**
     * Computes focused per-app telemetry and Top 10 longest usage days for App Details.
     */
    fun computeAppDetailedInsights(
        packageName: String,
        appLabel: String,
        hourlyHistory: List<HourlyAppAggregateEntity>,
        dailyScreenOnByDate: Map<String, Long>,
        effectiveCapacityMah: Double,
        todayDate: String,
        currentLocalHour: Int,
        liveActivePkg: String? = null,
        liveActiveElapsedMs: Long = 0L,
        liveIsCharging: Boolean = false,
        liveActiveMah: Double = 0.0,
        liveActiveEnergyJ: Double = 0.0,
        todayLiveScreenOnMs: Long = 0L,
        recoveredHourly: List<com.example.data.db.RecoveredHourlyAppScreenEntity> = emptyList(),
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE
    ): AppDetailedInsightsBundle {
        val mergedHistory = if (liveActivePkg == packageName && liveActiveElapsedMs > 0L) {
            val idx = hourlyHistory.indexOfFirst { it.localDate == todayDate && it.hourOfDay == currentLocalHour }
            if (idx >= 0) {
                hourlyHistory.mapIndexed { i, h ->
                    if (i != idx) h else h.copy(
                        totalForegroundMs = h.totalForegroundMs + liveActiveElapsedMs,
                        onBatteryForegroundMs = if (!liveIsCharging) h.onBatteryForegroundMs + liveActiveElapsedMs else h.onBatteryForegroundMs,
                        chargingForegroundMs = if (liveIsCharging) h.chargingForegroundMs + liveActiveElapsedMs else h.chargingForegroundMs,
                        attributedMah = if (h.attributedMah != null || liveActiveMah > 0.0) (h.attributedMah ?: 0.0) + liveActiveMah else null,
                        attributedEnergyJ = if (h.attributedEnergyJ != null || liveActiveEnergyJ > 0.0) (h.attributedEnergyJ ?: 0.0) + liveActiveEnergyJ else null
                    )
                }
            } else {
                val dateParts = todayDate.split("-")
                val yr = dateParts.getOrNull(0)?.toIntOrNull() ?: 2026
                val mo = dateParts.getOrNull(1)?.toIntOrNull() ?: 1
                val dy = dateParts.getOrNull(2)?.toIntOrNull() ?: 1
                hourlyHistory + HourlyAppAggregateEntity(
                    packageName = packageName,
                    hourStartEpoch = 0L,
                    localDate = todayDate,
                    year = yr,
                    month = mo,
                    dayOfMonth = dy,
                    hourOfDay = currentLocalHour.coerceIn(0, 23),
                    totalForegroundMs = liveActiveElapsedMs,
                    onBatteryForegroundMs = if (!liveIsCharging) liveActiveElapsedMs else 0L,
                    chargingForegroundMs = if (liveIsCharging) liveActiveElapsedMs else 0L,
                    sessionCount = 1,
                    launchCount = 1,
                    attributedMah = liveActiveMah.takeIf { it > 0.0 },
                    attributedEnergyJ = liveActiveEnergyJ.takeIf { it > 0.0 },
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null
                )
            }
        } else {
            hourlyHistory
        }

        val activeRecovered = if (displayMode == ScreenTimeDisplayMode.FULL) {
            recoveredHourly.filter { it.packageName == packageName && it.totalForegroundMs > 0L }
        } else emptyList()

        if (mergedHistory.isEmpty() && activeRecovered.isEmpty()) {
            return AppDetailedInsightsBundle(packageName = packageName)
        }

        val mergedDailySot = dailyScreenOnByDate.toMutableMap()
        if (todayLiveScreenOnMs > 0L) {
            mergedDailySot[todayDate] = maxOf(mergedDailySot[todayDate] ?: 0L, todayLiveScreenOnMs)
        }

        val measuredFg = mergedHistory.sumOf { it.totalForegroundMs }
        val recoveredFg = activeRecovered.sumOf { it.totalForegroundMs }
        val totalFg = measuredFg + recoveredFg
        val onBatFg = mergedHistory.sumOf { it.onBatteryForegroundMs }
        val chgFg = mergedHistory.sumOf { it.chargingForegroundMs }
        val powerTrackedFg = (onBatFg + chgFg).coerceAtLeast(0L)
        val totalSess = mergedHistory.sumOf { it.sessionCount } + activeRecovered.sumOf { it.sessionCount }
        val totalLaunches = mergedHistory.sumOf { it.launchCount }
        val avgSessMs = if (totalSess > 0) totalFg / totalSess else 0L

        val totalMah = mergedHistory.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
        val totalEnergyJ = mergedHistory.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum()
        val avgPowerW = BatteryMathEngine.computeAveragePowerWatts(totalEnergyJ, onBatFg)
        val drainRatePctPerHr = BatteryMathEngine.computeAppBatteryRatePctPerHr(
            attributedMah = totalMah,
            onBatteryForegroundMs = onBatFg,
            effectiveCapacityMah = effectiveCapacityMah
        )

        val wifiRx = mergedHistory.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val wifiTx = mergedHistory.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val mobRx = mergedHistory.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val mobTx = mergedHistory.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
        val totalWifi = if (wifiRx == null && wifiTx == null) null else (wifiRx ?: 0L) + (wifiTx ?: 0L)
        val totalMobile = if (mobRx == null && mobTx == null) null else (mobRx ?: 0L) + (mobTx ?: 0L)
        val totalNet = if (totalWifi == null && totalMobile == null) null else (totalWifi ?: 0L) + (totalMobile ?: 0L)
        val totalDown = if (wifiRx == null && mobRx == null) null else (wifiRx ?: 0L) + (mobRx ?: 0L)
        val totalUp = if (wifiTx == null && mobTx == null) null else (wifiTx ?: 0L) + (mobTx ?: 0L)

        // 24-Hour distribution for this app
        val hourlyBuckets = LongArray(24)
        mergedHistory.forEach { h ->
            if (h.hourOfDay in 0..23) {
                hourlyBuckets[h.hourOfDay] += h.totalForegroundMs
            }
        }
        activeRecovered.forEach { r ->
            if (r.hourOfDay in 0..23) {
                hourlyBuckets[r.hourOfDay] += r.totalForegroundMs
            }
        }
        val hourlyList = hourlyBuckets.toList()
        val peakHourIdx = hourlyBuckets.indices.maxByOrNull { hourlyBuckets[it] }?.takeIf { hourlyBuckets[it] > 0L }
        val peakHourMs = peakHourIdx?.let { hourlyBuckets[it] } ?: 0L

        val timeOfDayLabel = run {
            val morning = (6..11).sumOf { hourlyBuckets[it] }
            val afternoon = (12..17).sumOf { hourlyBuckets[it] }
            val evening = (18..22).sumOf { hourlyBuckets[it] }
            val night = (0..5).sumOf { hourlyBuckets[it] } + hourlyBuckets[23]
            val pairs = listOf(
                "Morning (06–12)" to morning,
                "Afternoon (12–18)" to afternoon,
                "Evening (18–23)" to evening,
                "Late Night (23–06)" to night
            )
            pairs.maxByOrNull { it.second }?.takeIf { it.second > 0L }?.first
        }

        // Daily aggregation for Top 10 longest days (include recovered time-only in Full mode)
        val byDate = mergedHistory.groupBy { it.localDate }
        val recByDate = activeRecovered.groupBy { it.localDate }
        val allDates = (byDate.keys + recByDate.keys)
        val dayHighlightsAll = allDates.mapNotNull { date ->
            val rows = byDate[date].orEmpty()
            val recRows = recByDate[date].orEmpty()
            val fg = rows.sumOf { it.totalForegroundMs } + recRows.sumOf { it.totalForegroundMs }
            val onBat = rows.sumOf { it.onBatteryForegroundMs }
            val chg = rows.sumOf { it.chargingForegroundMs }
            val sess = rows.sumOf { it.sessionCount } + recRows.sumOf { it.sessionCount }
            val launches = rows.sumOf { it.launchCount }
            val mah = rows.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
            val energy = rows.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum()
            val wBytes = rows.mapNotNull {
                if (it.wifiRxBytes == null && it.wifiTxBytes == null) null
                else (it.wifiRxBytes ?: 0L) + (it.wifiTxBytes ?: 0L)
            }.takeIf { it.isNotEmpty() }?.sum()
            val mBytes = rows.mapNotNull {
                if (it.mobileRxBytes == null && it.mobileTxBytes == null) null
                else (it.mobileRxBytes ?: 0L) + (it.mobileTxBytes ?: 0L)
            }.takeIf { it.isNotEmpty() }?.sum()
            val netBytes = if (wBytes == null && mBytes == null) null else (wBytes ?: 0L) + (mBytes ?: 0L)
            if (fg <= 0L && (mah ?: 0.0) <= 0.0 && (netBytes ?: 0L) <= 0L) return@mapNotNull null

            val daySot = mergedDailySot[date] ?: 0L
            AppDayHighlight(
                rank = 0,
                localDate = date,
                foregroundMs = fg,
                onBatteryMs = onBat,
                chargingMs = chg,
                sessionCount = sess,
                launchCount = launches,
                attributedMah = mah,
                attributedEnergyJ = energy,
                batteryRatePctPerHr = BatteryMathEngine.computeAppBatteryRatePctPerHr(mah, onBat, effectiveCapacityMah),
                networkBytes = netBytes,
                pctOfDeviceDaySot = TwentyFourHourAnalyticsEngine.computeAppUsagePercentageOfSot(fg, daySot)
            )
        }

        val activeFgDays = dayHighlightsAll.filter { it.foregroundMs > 0L }
        val activeDaysCount = activeFgDays.size.coerceAtLeast(dayHighlightsAll.size)
        val dailyAvgMs = if (activeFgDays.isNotEmpty()) totalFg / activeFgDays.size else 0L
        val sortedDates = dayHighlightsAll.map { it.localDate }.sorted()
        val firstDate = sortedDates.firstOrNull()
        val lastDate = sortedDates.lastOrNull()

        val top10Days = activeFgDays
            .sortedWith(compareByDescending<AppDayHighlight> { it.foregroundMs }.thenByDescending { it.localDate })
            .take(10)
            .mapIndexed { idx, d -> d.copy(rank = idx + 1) }

        val totalTrackedDeviceSot = mergedDailySot.values.sum()
        val shareOfTrackedSot = TwentyFourHourAnalyticsEngine.computeAppUsagePercentageOfSot(
            appForegroundMs = totalFg,
            totalScreenOnMs = totalTrackedDeviceSot
        )

        val recent7Cutoff = TwentyFourHourAnalyticsEngine.shiftLocalDate(todayDate, -6)
        val recent7Days = activeFgDays.filter { it.localDate in recent7Cutoff..todayDate }
        val recent7AvgMs = if (recent7Days.isNotEmpty()) {
            recent7Days.sumOf { it.foregroundMs } / recent7Days.size
        } else null

        val prev7Start = TwentyFourHourAnalyticsEngine.shiftLocalDate(todayDate, -13)
        val prev7End = TwentyFourHourAnalyticsEngine.shiftLocalDate(todayDate, -7)
        val prev7Days = activeFgDays.filter { it.localDate in prev7Start..prev7End }
        val prev7AvgMs = if (prev7Days.isNotEmpty()) {
            prev7Days.sumOf { it.foregroundMs } / prev7Days.size
        } else null

        val trendBaselineMs = prev7AvgMs ?: dailyAvgMs.takeIf { activeFgDays.size >= 4 }
        val recent7DeltaPct = if (recent7AvgMs != null && trendBaselineMs != null && trendBaselineMs > 60_000L) {
            (((recent7AvgMs - trendBaselineMs) * 100.0) / trendBaselineMs).toInt()
        } else null

        // Streaks & consistency across recorded active days
        val activeDateSet = activeFgDays.map { it.localDate }.toSet()
        val currentStreakDays = run {
            val startOffset = when {
                todayDate in activeDateSet -> 0
                TwentyFourHourAnalyticsEngine.shiftLocalDate(todayDate, -1) in activeDateSet -> 1
                else -> -1
            }
            if (startOffset < 0) 0 else {
                var streak = 0
                var cursor = TwentyFourHourAnalyticsEngine.shiftLocalDate(todayDate, -startOffset)
                while (cursor in activeDateSet) {
                    streak++
                    cursor = TwentyFourHourAnalyticsEngine.shiftLocalDate(cursor, -1)
                }
                streak
            }
        }
        val longestStreakDays = run {
            val sortedActive = activeDateSet.sorted()
            var best = 0
            var cur = 0
            var prev: String? = null
            for (d in sortedActive) {
                if (prev != null && TwentyFourHourAnalyticsEngine.shiftLocalDate(prev, 1) == d) {
                    cur++
                } else {
                    cur = 1
                }
                if (cur > best) best = cur
                prev = d
            }
            best
        }
        val trackedWindowDays = if (firstDate != null) {
            val upper = maxOf(lastDate ?: todayDate, todayDate)
            val spanMs = TimeAndFormatUtils.parseLocalDateStartMs(upper) - TimeAndFormatUtils.parseLocalDateStartMs(firstDate)
            ((spanMs + 43_200_000L) / 86_400_000L).toInt().coerceAtLeast(1) + 1
        } else 0
        val activeDayRatioPct = if (trackedWindowDays > 0) {
            (activeDaysCount * 100.0 / trackedWindowDays).coerceIn(0.0, 100.0)
        } else null

        val weekdayValues = activeFgDays.filter {
            val idx = WeeklyCalendarUtils.weekdayIndexSatToFri(it.localDate)
            idx in 2..6
        }.map { it.foregroundMs }
        val weekendValues = activeFgDays.filter {
            val idx = WeeklyCalendarUtils.weekdayIndexSatToFri(it.localDate)
            idx == 0 || idx == 1
        }.map { it.foregroundMs }
        val weekdayAvgMs = weekdayValues.takeIf { it.isNotEmpty() }?.let { it.sum() / it.size }
        val weekendAvgMs = weekendValues.takeIf { it.isNotEmpty() }?.let { it.sum() / it.size }

        val sortedFgValues = activeFgDays.map { it.foregroundMs }.sorted()
        val medianDailyMs = if (sortedFgValues.isNotEmpty()) {
            val mid = sortedFgValues.size / 2
            if (sortedFgValues.size % 2 == 1) sortedFgValues[mid]
            else (sortedFgValues[mid - 1] + sortedFgValues[mid]) / 2L
        } else null

        // Efficiency & charging mix metrics
        val launchesPerSession = if (totalSess > 0) totalLaunches.toDouble() / totalSess.toDouble() else null
        val avgMahPerSession = if (totalSess > 0 && totalMah != null) totalMah / totalSess.toDouble() else null
        val avgEnergyJPerSession = if (totalSess > 0 && totalEnergyJ != null) totalEnergyJ / totalSess.toDouble() else null
        val avgNetBytesPerSession = if (totalSess > 0 && totalNet != null) totalNet / totalSess.toLong() else null
        val chargingSharePct = if (powerTrackedFg > 0L) (chgFg * 100.0 / powerTrackedFg).coerceIn(0.0, 100.0) else null

        val highlightByDate = dayHighlightsAll.associateBy { it.localDate }
        val dayShortNames = listOf("Sa", "Su", "Mo", "Tu", "We", "Th", "Fr")
        val recent14Points = (-13..0).map { offset ->
            val d = TwentyFourHourAnalyticsEngine.shiftLocalDate(todayDate, offset)
            val rec = highlightByDate[d]
            val devSot = maxOf(mergedDailySot[d] ?: 0L, rec?.foregroundMs ?: 0L)
            val wIdx = WeeklyCalendarUtils.weekdayIndexSatToFri(d).coerceIn(0, 6)
            AppRecentDayPoint(
                localDate = d,
                dayShort = dayShortNames[wIdx],
                foregroundMs = rec?.foregroundMs ?: 0L,
                attributedMah = rec?.attributedMah,
                networkBytes = rec?.networkBytes,
                deviceScreenOnMs = devSot
            )
        }

        val appDuration1h = WeeklyStatisticsEngine.computeAppDurationDistribution1h(
            activeDailyRecords = activeFgDays.map { it.localDate to it.foregroundMs }
        )

        // Generate focused app facts
        val facts = mutableListOf<DeviceInsight>()

        // 1. Peak Day Record
        top10Days.firstOrNull()?.let { peak ->
            val multText = if (dailyAvgMs > 60_000L) {
                val mult = peak.foregroundMs.toDouble() / dailyAvgMs.toDouble()
                " • ${String.format(Locale.US, "%.1fx", mult)} avg"
            } else ""
            val sotText = peak.pctOfDeviceDaySot?.let {
                " • ${String.format(Locale.US, "%.1f%%", it)} of day"
            }.orEmpty()
            facts.add(
                DeviceInsight(
                    category = InsightCategory.USAGE,
                    severity = InsightSeverity.INFO,
                    title = "Peak Day",
                    highlightValue = TimeAndFormatUtils.formatDurationSeconds(peak.foregroundMs),
                    detail = "${peak.localDate}$multText$sotText",
                    basisLabel = "Measured"
                )
            )
        }

        // 2. Peak Hour & Time-of-Day Habit
        if (peakHourIdx != null && peakHourMs >= 60_000L && totalFg > 0L) {
            val hShare = ((peakHourMs * 100.0) / totalFg).toInt()
            val hLabel = "%02d:00–%02d:00".format(peakHourIdx, (peakHourIdx + 1) % 24)
            facts.add(
                DeviceInsight(
                    category = InsightCategory.USAGE,
                    severity = InsightSeverity.INFO,
                    title = "Most Active Hour",
                    highlightValue = hLabel,
                    detail = "${TimeAndFormatUtils.formatDurationSeconds(peakHourMs)} • $hShare% of $appLabel time",
                    basisLabel = "Measured"
                )
            )
        }

        // 3. Session Behavior
        if (totalSess > 0 && totalFg > 0L) {
            val style = when {
                avgSessMs >= 15 * 60_000L -> "Deep-Focus Sessions"
                avgSessMs >= 3 * 60_000L -> "Moderate Sessions"
                else -> "Quick Check Sessions"
            }
            val sessLabel = if (totalSess == 1) "1 visit" else "$totalSess visits"
            val daysLabel = if (activeDaysCount == 1) "1 day" else "$activeDaysCount days"
            facts.add(
                DeviceInsight(
                    category = InsightCategory.USAGE,
                    severity = InsightSeverity.INFO,
                    title = style,
                    highlightValue = "${TimeAndFormatUtils.formatDurationSeconds(avgSessMs)}/visit",
                    detail = "$sessLabel • $daysLabel",
                    basisLabel = "Measured"
                )
            )
        }

        // 4. Recent 7-Day vs Overall Avg Trend
        if (recent7AvgMs != null && dailyAvgMs > 60_000L && activeFgDays.size >= 4) {
            val deltaPct = (((recent7AvgMs - dailyAvgMs) * 100.0) / dailyAvgMs).toInt()
            if (kotlin.math.abs(deltaPct) >= 10) {
                val sign = if (deltaPct > 0) "+" else ""
                facts.add(
                    DeviceInsight(
                        category = InsightCategory.USAGE,
                        severity = if (deltaPct > 25) InsightSeverity.WARNING else InsightSeverity.POSITIVE,
                        title = "7-Day Trend",
                        highlightValue = "$sign$deltaPct%",
                        detail = "${TimeAndFormatUtils.formatDurationSeconds(recent7AvgMs)}/day recent • ${TimeAndFormatUtils.formatDurationSeconds(dailyAvgMs)}/day avg",
                        basisLabel = "Measured"
                    )
                )
            }
        }

        // 5. Battery Use Rate & Efficiency
        if (drainRatePctPerHr != null || totalMah != null) {
            val sev = when {
                (drainRatePctPerHr ?: 0.0) >= 20.0 -> InsightSeverity.WARNING
                (drainRatePctPerHr ?: 99.0) <= 8.0 -> InsightSeverity.POSITIVE
                else -> InsightSeverity.INFO
            }
            val heroVal = drainRatePctPerHr?.let { TimeAndFormatUtils.formatPctPerHour(it) }
                ?: TimeAndFormatUtils.formatMah(totalMah)
            facts.add(
                DeviceInsight(
                    category = InsightCategory.BATTERY,
                    severity = sev,
                    title = "Battery Drain",
                    highlightValue = heroVal,
                    detail = "${TimeAndFormatUtils.formatMah(totalMah)} • ${TimeAndFormatUtils.formatPowerW(avgPowerW)} avg • ${TimeAndFormatUtils.formatDurationSeconds(onBatFg)}",
                    basisLabel = "Estimated"
                )
            )
        }

        // 6. On-Battery vs Charging Usage Habit (measured-only denominator; recovered stays separate)
        if (powerTrackedFg >= 120_000L) {
            val onBatPct = ((onBatFg * 100.0) / powerTrackedFg).toInt().coerceIn(0, 100)
            val chgPct = 100 - onBatPct
            val recSuffix = if (recoveredFg > 0L) " • ${TimeAndFormatUtils.formatDurationSeconds(recoveredFg)} recovered" else ""
            facts.add(
                DeviceInsight(
                    category = InsightCategory.BATTERY,
                    severity = if (chgPct >= 35) InsightSeverity.WARNING else InsightSeverity.POSITIVE,
                    title = "On-Battery Share",
                    highlightValue = "$onBatPct%",
                    detail = "${TimeAndFormatUtils.formatDurationSeconds(onBatFg)} battery • ${TimeAndFormatUtils.formatDurationSeconds(chgFg)} charging$recSuffix",
                    basisLabel = "Measured"
                )
            )
        }

        // 7. Network Profile (use measured foreground denominator for MB/hr rate)
        if (totalNet != null && totalNet > 0L) {
            val wifiPct = (((totalWifi ?: 0L) * 100.0) / totalNet).toInt().coerceIn(0, 100)
            val mbPerHrText = if (measuredFg >= 60_000L) {
                val bytesPerHr = (totalNet.toDouble() / (measuredFg / 3_600_000.0)).toLong()
                " • ${TimeAndFormatUtils.formatBytes(bytesPerHr)}/hr"
            } else ""
            facts.add(
                DeviceInsight(
                    category = InsightCategory.NETWORK,
                    severity = if (100 - wifiPct >= 50) InsightSeverity.WARNING else InsightSeverity.INFO,
                    title = "Network Usage",
                    highlightValue = TimeAndFormatUtils.formatBytes(totalNet),
                    detail = "$wifiPct% Wi-Fi • ${100 - wifiPct}% Mobile$mbPerHrText",
                    basisLabel = "Measured"
                )
            )
        }

        return AppDetailedInsightsBundle(
            packageName = packageName,
            totalForegroundMs = totalFg,
            onBatteryForegroundMs = onBatFg,
            chargingForegroundMs = chgFg,
            recoveredForegroundMs = recoveredFg,
            totalSessions = totalSess,
            totalLaunches = totalLaunches,
            avgSessionMs = avgSessMs,
            activeDaysCount = activeDaysCount,
            dailyAvgWhenActiveMs = dailyAvgMs,
            firstDate = firstDate,
            lastDate = lastDate,
            shareOfTrackedSotPct = shareOfTrackedSot,
            totalAttributedMah = totalMah,
            totalEnergyJ = totalEnergyJ,
            avgPowerW = avgPowerW,
            drainRatePctPerHr = drainRatePctPerHr,
            wifiRxBytes = wifiRx,
            wifiTxBytes = wifiTx,
            mobileRxBytes = mobRx,
            mobileTxBytes = mobTx,
            totalWifiBytes = totalWifi,
            totalMobileBytes = totalMobile,
            totalNetworkBytes = totalNet,
            totalDownloadBytes = totalDown,
            totalUploadBytes = totalUp,
            hourlyForeground24h = hourlyList,
            peakHour = peakHourIdx,
            peakHourForegroundMs = peakHourMs,
            timeOfDayLabel = timeOfDayLabel,
            top10LongestDays = top10Days,
            recent7DayAvgMs = recent7AvgMs,
            prev7DayAvgMs = prev7AvgMs,
            recent7DayDeltaPct = recent7DeltaPct,
            currentStreakDays = currentStreakDays,
            longestStreakDays = longestStreakDays,
            trackedWindowDays = trackedWindowDays,
            activeDayRatioPct = activeDayRatioPct,
            weekdayAvgMs = weekdayAvgMs,
            weekendAvgMs = weekendAvgMs,
            medianDailyMs = medianDailyMs,
            launchesPerSession = launchesPerSession,
            avgMahPerSession = avgMahPerSession,
            avgEnergyJPerSession = avgEnergyJPerSession,
            avgNetBytesPerSession = avgNetBytesPerSession,
            chargingSharePct = chargingSharePct,
            recent14DayPoints = recent14Points,
            appDurationBands1h = appDuration1h.bands,
            appCumulativeThresholds1h = appDuration1h.cumulativeThresholds,
            appOver12hDaysCount = appDuration1h.over12hDates.size,
            facts = facts
        )
    }

    /**
     * Groups all tracked dates in the selected filter range independently by calendar weekday
     * (Sunday .. Saturday) regardless of week boundaries:
     * Average(weekday) = Sum(app foreground across all occurrences of weekday in range) / Count(occurrences in range).
     */
    fun computeAppWeekdayAverages(
        packageName: String,
        hourlyHistory: List<HourlyAppAggregateEntity>,
        dailyScreenOnByDate: Map<String, Long>,
        todayDate: String,
        filter: DistributionHistoryFilter = DistributionHistoryFilter.ALL_TIME,
        customStart: String = "",
        customEnd: String = "",
        liveActivePkg: String? = null,
        liveActiveElapsedMs: Long = 0L,
        todayLiveScreenOnMs: Long = 0L,
        tz: TimeZone = TimeZone.getDefault()
    ): AppWeekdayAverageResult {
        val appFgByDate = LinkedHashMap<String, Long>()
        for (h in hourlyHistory) {
            if (h.localDate <= todayDate) {
                appFgByDate[h.localDate] = (appFgByDate[h.localDate] ?: 0L) + h.totalForegroundMs.coerceAtLeast(0L)
            }
        }
        if (liveActivePkg == packageName && liveActiveElapsedMs > 0L) {
            appFgByDate[todayDate] = (appFgByDate[todayDate] ?: 0L) + liveActiveElapsedMs
        }

        val mergedDeviceSot = LinkedHashMap<String, Long>()
        for ((d, sot) in dailyScreenOnByDate) {
            if (d <= todayDate) mergedDeviceSot[d] = sot.coerceAtLeast(0L)
        }
        if (todayLiveScreenOnMs > 0L) {
            mergedDeviceSot[todayDate] = maxOf(mergedDeviceSot[todayDate] ?: 0L, todayLiveScreenOnMs)
        }

        val allTrackedDates = LinkedHashSet<String>()
        mergedDeviceSot.keys.forEach { allTrackedDates.add(it) }
        allTrackedDates.addAll(appFgByDate.keys)

        val earliestTracked = allTrackedDates.minOrNull() ?: todayDate
        val (startDate, endDate) = when (filter) {
            DistributionHistoryFilter.ALL_TIME -> earliestTracked to todayDate
            DistributionHistoryFilter.LAST_7_DAYS -> WeeklyCalendarUtils.shiftLocalDate(todayDate, -6, tz) to todayDate
            DistributionHistoryFilter.LAST_30_DAYS -> WeeklyCalendarUtils.shiftLocalDate(todayDate, -29, tz) to todayDate
            DistributionHistoryFilter.LAST_90_DAYS -> WeeklyCalendarUtils.shiftLocalDate(todayDate, -89, tz) to todayDate
            DistributionHistoryFilter.LAST_6_MONTHS -> WeeklyCalendarUtils.shiftLocalMonths(todayDate, -6, tz) to todayDate
            DistributionHistoryFilter.LAST_1_YEAR -> WeeklyCalendarUtils.shiftLocalMonths(todayDate, -12, tz) to todayDate
            DistributionHistoryFilter.CUSTOM -> {
                val s = customStart.takeIf { it.length == 10 } ?: earliestTracked
                val e = customEnd.takeIf { it.length == 10 } ?: todayDate
                val clampedEnd = minOf(e, todayDate)
                if (s <= clampedEnd) s to clampedEnd else clampedEnd to s
            }
        }

        val scopedDates = allTrackedDates.filter { it in startDate..endDate }.sorted()
        val groupedByDow = scopedDates.groupBy { date ->
            WeeklyCalendarUtils.calendarForLocalDate(date, tz).get(Calendar.DAY_OF_WEEK)
        }

        val weekdayOrder = listOf(
            Triple(Calendar.SUNDAY, "Sunday", "Sun"),
            Triple(Calendar.MONDAY, "Monday", "Mon"),
            Triple(Calendar.TUESDAY, "Tuesday", "Tue"),
            Triple(Calendar.WEDNESDAY, "Wednesday", "Wed"),
            Triple(Calendar.THURSDAY, "Thursday", "Thu"),
            Triple(Calendar.FRIDAY, "Friday", "Fri"),
            Triple(Calendar.SATURDAY, "Saturday", "Sat")
        )

        val rawEntries = weekdayOrder.map { (dow, name, shortName) ->
            val dates = groupedByDow[dow].orEmpty()
            val occ = dates.size
            val totalMs = dates.sumOf { appFgByDate[it] ?: 0L }
            val devTotalMs = dates.sumOf { maxOf(mergedDeviceSot[it] ?: 0L, appFgByDate[it] ?: 0L) }
            val activeCount = dates.count { (appFgByDate[it] ?: 0L) > 0L }
            val avgMs = if (occ > 0) totalMs / occ.toLong() else null
            val devAvgMs = if (occ > 0) devTotalMs / occ.toLong() else null
            AppWeekdayAverageEntry(
                calendarDayOfWeek = dow,
                weekdayName = name,
                weekdayShort = shortName,
                occurrenceCount = occ,
                activeDayCount = activeCount,
                totalForegroundMs = totalMs,
                averageMs = avgMs,
                deviceAverageMs = devAvgMs
            )
        }

        val maxAvgMs = rawEntries.mapNotNull { it.averageMs }.filter { it > 0L }.maxOrNull()
        val maxDevAvgMs = rawEntries.mapNotNull { it.deviceAverageMs }.filter { it > 0L }.maxOrNull()
        val entries = rawEntries.map { entry ->
            entry.copy(
                isHighestAverage = maxAvgMs != null && entry.averageMs == maxAvgMs,
                isHighestDeviceAverage = maxDevAvgMs != null && entry.deviceAverageMs == maxDevAvgMs
            )
        }

        return AppWeekdayAverageResult(
            startDate = startDate,
            endDate = endDate,
            totalDatesEvaluated = scopedDates.size,
            entries = entries
        )
    }

    /**
     * Builds the 14-day daily screen-time trend for Weekly -> Distribution, supporting both full-device mode
     * (when [selectedAppPkg] is null) and selected-app vs other-apps breakdown (when [selectedAppPkg] is non-null).
     */
    fun computeDistribution14DayTrend(
        selectedAppPkg: String?,
        todayDate: String,
        deviceDaySotByDate: Map<String, Long>,
        deviceDayMahByDate: Map<String, Double?>,
        deviceDayNetByDate: Map<String, Long?>,
        allAppDailyRecords: List<AppDailyRecordRow>
    ): Triple<List<AppRecentDayPoint>, Long?, Int?> {
        val appByDate = if (selectedAppPkg != null) {
            allAppDailyRecords.filter { it.packageName == selectedAppPkg }.groupBy { it.localDate }
        } else emptyMap()

        val dayShortNames = listOf("Sa", "Su", "Mo", "Tu", "We", "Th", "Fr")
        val points = (-13..0).map { offset ->
            val d = TwentyFourHourAnalyticsEngine.shiftLocalDate(todayDate, offset)
            val wIdx = WeeklyCalendarUtils.weekdayIndexSatToFri(d).coerceIn(0, 6)
            val rawDevSot = deviceDaySotByDate[d] ?: 0L
            if (selectedAppPkg != null) {
                val rows = appByDate[d].orEmpty()
                val appFg = rows.sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
                val mah = rows.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
                val net = rows.mapNotNull { sumRowNetNullable(it) }.takeIf { it.isNotEmpty() }?.sum()
                AppRecentDayPoint(
                    localDate = d,
                    dayShort = dayShortNames[wIdx],
                    foregroundMs = appFg,
                    attributedMah = mah,
                    networkBytes = net,
                    deviceScreenOnMs = maxOf(rawDevSot, appFg)
                )
            } else {
                AppRecentDayPoint(
                    localDate = d,
                    dayShort = dayShortNames[wIdx],
                    foregroundMs = rawDevSot,
                    attributedMah = deviceDayMahByDate[d],
                    networkBytes = deviceDayNetByDate[d],
                    deviceScreenOnMs = rawDevSot
                )
            }
        }

        val last7Active = points.takeLast(7).filter { it.foregroundMs > 0L }
        val prior7Active = points.take(7).filter { it.foregroundMs > 0L }
        val last7Avg = if (last7Active.isNotEmpty()) last7Active.sumOf { it.foregroundMs } / last7Active.size else null
        val prior7Avg = if (prior7Active.isNotEmpty()) prior7Active.sumOf { it.foregroundMs } / prior7Active.size else null
        val deltaPct = if (last7Avg != null && prior7Avg != null && prior7Avg > 60_000L) {
            (((last7Avg - prior7Avg) * 100.0) / prior7Avg).toInt()
        } else null

        return Triple(points, last7Avg, deltaPct)
    }

    /**
     * Groups all eligible dates inside [startDate]..[endDate] by weekday (Sunday..Saturday)
     * for Weekly -> Distribution, supporting full-device and selected-app Combined vs App Only views.
     */
    fun computeDistributionWeekdayAverages(
        selectedAppPkg: String?,
        startDate: String,
        endDate: String,
        eligibleDates: List<String>,
        deviceDaySotByDate: Map<String, Long>,
        allAppDailyRecords: List<AppDailyRecordRow>,
        tz: TimeZone = TimeZone.getDefault()
    ): AppWeekdayAverageResult {
        val appFgByDate = LinkedHashMap<String, Long>()
        if (selectedAppPkg != null) {
            for (r in allAppDailyRecords) {
                if (r.packageName == selectedAppPkg && r.localDate in startDate..endDate) {
                    appFgByDate[r.localDate] = (appFgByDate[r.localDate] ?: 0L) + r.totalForegroundMs.coerceAtLeast(0L)
                }
            }
        }

        val scopedDates = eligibleDates.filter { it in startDate..endDate }.distinct().sorted()
        val groupedByDow = scopedDates.groupBy { date ->
            WeeklyCalendarUtils.calendarForLocalDate(date, tz).get(Calendar.DAY_OF_WEEK)
        }
        val weekdayOrder = listOf(
            Triple(Calendar.SUNDAY, "Sunday", "Sun"),
            Triple(Calendar.MONDAY, "Monday", "Mon"),
            Triple(Calendar.TUESDAY, "Tuesday", "Tue"),
            Triple(Calendar.WEDNESDAY, "Wednesday", "Wed"),
            Triple(Calendar.THURSDAY, "Thursday", "Thu"),
            Triple(Calendar.FRIDAY, "Friday", "Fri"),
            Triple(Calendar.SATURDAY, "Saturday", "Sat")
        )

        val rawEntries = weekdayOrder.map { (dow, name, shortName) ->
            val dates = groupedByDow[dow].orEmpty()
            val occ = dates.size
            val devTotalMs = dates.sumOf { maxOf(deviceDaySotByDate[it] ?: 0L, appFgByDate[it] ?: 0L) }
            val totalMs = if (selectedAppPkg != null) {
                dates.sumOf { appFgByDate[it] ?: 0L }
            } else {
                devTotalMs
            }
            val activeCount = if (selectedAppPkg != null) {
                dates.count { (appFgByDate[it] ?: 0L) > 0L }
            } else {
                dates.count { (deviceDaySotByDate[it] ?: 0L) > 0L }
            }
            val avgMs = if (occ > 0) totalMs / occ.toLong() else null
            val devAvgMs = if (occ > 0) devTotalMs / occ.toLong() else null
            AppWeekdayAverageEntry(
                calendarDayOfWeek = dow,
                weekdayName = name,
                weekdayShort = shortName,
                occurrenceCount = occ,
                activeDayCount = activeCount,
                totalForegroundMs = totalMs,
                averageMs = avgMs,
                deviceAverageMs = devAvgMs
            )
        }

        val maxAvgMs = rawEntries.mapNotNull { it.averageMs }.filter { it > 0L }.maxOrNull()
        val maxDevAvgMs = rawEntries.mapNotNull { it.deviceAverageMs }.filter { it > 0L }.maxOrNull()
        val entries = rawEntries.map { entry ->
            entry.copy(
                isHighestAverage = maxAvgMs != null && entry.averageMs == maxAvgMs,
                isHighestDeviceAverage = maxDevAvgMs != null && entry.deviceAverageMs == maxDevAvgMs
            )
        }

        return AppWeekdayAverageResult(
            startDate = startDate,
            endDate = endDate,
            totalDatesEvaluated = scopedDates.size,
            entries = entries
        )
    }

    private fun sumRowNet(row: AppDailyRecordRow): Long =
        (row.wifiRxBytes ?: 0L) + (row.wifiTxBytes ?: 0L) +
            (row.mobileRxBytes ?: 0L) + (row.mobileTxBytes ?: 0L)

    private fun sumRowNetNullable(row: AppDailyRecordRow): Long? {
        if (row.wifiRxBytes == null && row.wifiTxBytes == null &&
            row.mobileRxBytes == null && row.mobileTxBytes == null
        ) return null
        return sumRowNet(row)
    }
}

