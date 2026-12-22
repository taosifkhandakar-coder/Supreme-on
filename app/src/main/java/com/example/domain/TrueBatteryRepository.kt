package com.example.domain

import com.example.data.db.AppIdentityEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.TrueBatteryDao
import com.example.data.db.TrueBatteryHourlyAppEntity
import com.example.data.db.TrueBatteryHourlyDeviceEntity
import com.example.data.db.TrueBatterySourceTiers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.Calendar
import java.util.Locale

enum class TrueBatteryFilterPreset(val label: String) {
    TODAY("Today"),
    YESTERDAY("Yesterday"),
    LAST_7_DAYS("7d"),
    LAST_30_DAYS("30d"),
    LAST_90_DAYS("90d"),
    THIS_WEEK("This Week"),
    THIS_MONTH("This Month"),
    ALL_TIME("All Time"),
    CUSTOM("Custom")
}

enum class TrueBatteryTrendGranularity(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly")
}

data class TrueBatteryAppSummary(
    val packageName: String,
    val appName: String,
    val uid: Int,
    val isSystemApp: Boolean,
    val totalMah: Double,
    val foregroundMah: Double,
    val backgroundMah: Double,
    val totalEnergyJ: Double,
    val foregroundEnergyJ: Double,
    val backgroundEnergyJ: Double,
    val foregroundMs: Long,
    val backgroundActiveMs: Long,
    val cpuMah: Double?,
    val gpuMah: Double?,
    val networkMah: Double?,
    val wakelockMah: Double?,
    val otherResourceMah: Double?,
    val wifiBytes: Long?,
    val mobileBytes: Long?,
    val classification: String,
    val sourceTier: String,
    val coverageRatio: Double,
    val shareOfAttributablePct: Double
) {
    val activeDurationMs: Long get() = foregroundMs + backgroundActiveMs
    val mahPerHour: Double?
        get() = if (activeDurationMs >= 30_000L && totalMah > 0.0) {
            totalMah / (activeDurationMs / 3_600_000.0)
        } else null
    val fgMahPerHour: Double?
        get() = if (foregroundMs >= 30_000L && foregroundMah > 0.0) {
            foregroundMah / (foregroundMs / 3_600_000.0)
        } else null
    val bgMahPerHour: Double?
        get() = if (backgroundActiveMs >= 30_000L && backgroundMah > 0.0) {
            backgroundMah / (backgroundActiveMs / 3_600_000.0)
        } else null
}

data class TrueBatteryOverviewSummary(
    val totalAttributableMah: Double,
    val totalForegroundMah: Double,
    val totalBackgroundMah: Double,
    val totalEnergyJ: Double,
    val activeAppsCount: Int,
    val totalActiveDurationMs: Long,
    val averageMahPerHour: Double?,
    val wholeDeviceDischargeMah: Double?,
    val displayExcludedMah: Double?,
    val systemServicesMah: Double?,
    val unattributableMah: Double?,
    val measuredSharePct: Double,
    val cpuMah: Double?,
    val gpuMah: Double?,
    val networkMah: Double?,
    val wakelockMah: Double?,
    val otherResourceMah: Double?,
    val dominantClassification: String
)

data class TrueBatteryTrendPoint(
    val key: String,
    val label: String,
    val startEpochMs: Long,
    val totalMah: Double,
    val foregroundMah: Double,
    val backgroundMah: Double,
    val totalEnergyJ: Double,
    val cpuMah: Double?,
    val gpuMah: Double?,
    val networkMah: Double?,
    val wakelockMah: Double?,
    val otherResourceMah: Double?,
    val wholeDeviceDischargeMah: Double?,
    val displayExcludedMah: Double?,
    val systemServicesMah: Double?,
    val unattributableMah: Double?,
    val classification: String
)

data class TrueBatteryRangeBundle(
    val overview: TrueBatteryOverviewSummary,
    val apps: List<TrueBatteryAppSummary>,
    val appsByPackage: Map<String, TrueBatteryAppSummary>,
    val rawHourlyApps: List<TrueBatteryHourlyAppEntity>,
    val rawHourlyDevices: List<TrueBatteryHourlyDeviceEntity>
)

data class TrueBatteryAppHistoryBucket(
    val key: String,
    val label: String,
    val totalMah: Double,
    val foregroundMah: Double,
    val backgroundMah: Double,
    val totalEnergyJ: Double,
    val foregroundMs: Long,
    val backgroundActiveMs: Long,
    val classification: String
)

/**
 * Shared single-source-of-truth repository feeding:
 * 1) Battery -> True Battery Use tab
 * 2) Battery -> Apps tab
 * 3) Usage -> By App tab
 * 4) App Detail Profile (Overview + History)
 *
 * Guaranteeing identical numbers across all four views.
 */
class TrueBatteryRepository(private val trueBatteryDao: TrueBatteryDao) {

    fun observeAllAppsAndDevices(): Flow<Pair<List<TrueBatteryHourlyAppEntity>, List<TrueBatteryHourlyDeviceEntity>>> =
        combine(
            trueBatteryDao.observeAllHourlyApps(),
            trueBatteryDao.observeAllHourlyDevices()
        ) { apps, devs -> apps to devs }

    fun observeAppLifetimeHourly(packageName: String): Flow<List<TrueBatteryHourlyAppEntity>> =
        trueBatteryDao.observeAppLifetimeHourlyHistory(packageName)

    companion object {

        fun filterEntitiesForPreset(
            allApps: List<TrueBatteryHourlyAppEntity>,
            allDevices: List<TrueBatteryHourlyDeviceEntity>,
            preset: TrueBatteryFilterPreset,
            customStartDate: String = "",
            customEndDate: String = "",
            installEpochMs: Long = 0L,
            nowMs: Long = System.currentTimeMillis()
        ): Pair<List<TrueBatteryHourlyAppEntity>, List<TrueBatteryHourlyDeviceEntity>> {
            val mappedPreset = when (preset) {
                TrueBatteryFilterPreset.TODAY -> DateRangePreset.TODAY
                TrueBatteryFilterPreset.YESTERDAY -> DateRangePreset.YESTERDAY
                TrueBatteryFilterPreset.LAST_7_DAYS -> DateRangePreset.LAST_7_DAYS
                TrueBatteryFilterPreset.LAST_30_DAYS -> DateRangePreset.LAST_30_DAYS
                TrueBatteryFilterPreset.LAST_90_DAYS -> {
                    val cal = Calendar.getInstance().apply {
                        timeInMillis = nowMs
                        add(Calendar.DAY_OF_MONTH, -89)
                    }
                    val start90 = TimeAndFormatUtils.formatLocalDate(cal.timeInMillis)
                    val end90 = TimeAndFormatUtils.todayLocalDate(nowMs)
                    return allApps.filter { it.localDate in start90..end90 } to
                        allDevices.filter { it.localDate in start90..end90 }
                }
                TrueBatteryFilterPreset.THIS_WEEK -> DateRangePreset.THIS_WEEK
                TrueBatteryFilterPreset.THIS_MONTH -> DateRangePreset.THIS_MONTH
                TrueBatteryFilterPreset.ALL_TIME -> DateRangePreset.LIFETIME
                TrueBatteryFilterPreset.CUSTOM -> DateRangePreset.CUSTOM
            }
            val range = TimeAndFormatUtils.resolveDateRange(
                preset = mappedPreset,
                customStartDate = customStartDate,
                customEndDate = customEndDate,
                installEpochMs = installEpochMs,
                nowMs = nowMs
            )
            return allApps.filter { it.localDate in range.startDate..range.endDate } to
                allDevices.filter { it.localDate in range.startDate..range.endDate }
        }

        fun filterEntitiesForDateRangePreset(
            allApps: List<TrueBatteryHourlyAppEntity>,
            allDevices: List<TrueBatteryHourlyDeviceEntity>,
            preset: DateRangePreset,
            customStartDate: String = "",
            customEndDate: String = "",
            installEpochMs: Long = 0L,
            nowMs: Long = System.currentTimeMillis()
        ): Pair<List<TrueBatteryHourlyAppEntity>, List<TrueBatteryHourlyDeviceEntity>> {
            val range = TimeAndFormatUtils.resolveDateRange(
                preset = preset,
                customStartDate = customStartDate,
                customEndDate = customEndDate,
                installEpochMs = installEpochMs,
                nowMs = nowMs
            )
            return allApps.filter { it.localDate in range.startDate..range.endDate } to
                allDevices.filter { it.localDate in range.startDate..range.endDate }
        }

        fun buildRangeBundle(
            hourlyApps: List<TrueBatteryHourlyAppEntity>,
            hourlyDevices: List<TrueBatteryHourlyDeviceEntity>,
            identitiesByPackage: Map<String, AppIdentityEntity>
        ): TrueBatteryRangeBundle {
            val grouped = hourlyApps.groupBy { it.packageName }
            val totalAttributableMah = hourlyApps.sumOf { it.totalMah }

            val appSummaries = grouped.entries.map { (pkg, rows) ->
                val id = identitiesByPackage[pkg]
                val totalMah = rows.sumOf { it.totalMah }
                val fgMah = rows.sumOf { it.foregroundMah }
                val bgMah = rows.sumOf { it.backgroundMah }
                val totalJ = rows.sumOf { it.totalEnergyJ }
                val fgJ = rows.sumOf { it.foregroundEnergyJ }
                val bgJ = rows.sumOf { it.backgroundEnergyJ }
                val fgMs = rows.sumOf { it.foregroundMs }
                val bgMs = rows.sumOf { it.backgroundActiveMs }

                val cpu = sumNullableDoubles(rows.map { it.cpuMah })
                val gpu = sumNullableDoubles(rows.map { it.gpuMah })
                val net = sumNullableDoubles(rows.map { it.networkMah })
                val wkl = sumNullableDoubles(rows.map { it.wakelockMah })
                val other = sumNullableDoubles(rows.map { it.otherResourceMah })
                val wifiB = sumNullableLongs(rows.map { it.wifiBytes })
                val mobB = sumNullableLongs(rows.map { it.mobileBytes })

                val measuredEnergyWeight = rows
                    .filter { it.measurementClassification == MeasurementQuality.MEASURED }
                    .sumOf { it.totalMah }
                val cls = when {
                    rows.isEmpty() -> MeasurementQuality.UNAVAILABLE
                    measuredEnergyWeight >= totalMah * 0.85 && rows.all { it.measurementClassification == MeasurementQuality.MEASURED } ->
                        MeasurementQuality.MEASURED
                    measuredEnergyWeight > 0.0 -> MeasurementQuality.PARTIAL
                    else -> rows.first().measurementClassification
                }
                val tier = when {
                    rows.any { it.sourceTier == TrueBatterySourceTiers.SHIZUKU_CHECKIN } -> TrueBatterySourceTiers.SHIZUKU_CHECKIN
                    rows.any { it.sourceTier == TrueBatterySourceTiers.ADB_BATTERY_STATS } -> TrueBatterySourceTiers.ADB_BATTERY_STATS
                    else -> TrueBatterySourceTiers.UNAVAILABLE
                }
                val share = if (totalAttributableMah > 0.0) (totalMah / totalAttributableMah) * 100.0 else 0.0

                TrueBatteryAppSummary(
                    packageName = pkg,
                    appName = id?.appName ?: pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() },
                    uid = rows.firstOrNull()?.uid ?: (id?.uid ?: -1),
                    isSystemApp = id?.isSystemApp ?: (pkg.startsWith("com.android.") || pkg == "android"),
                    totalMah = totalMah,
                    foregroundMah = fgMah,
                    backgroundMah = bgMah,
                    totalEnergyJ = totalJ,
                    foregroundEnergyJ = fgJ,
                    backgroundEnergyJ = bgJ,
                    foregroundMs = fgMs,
                    backgroundActiveMs = bgMs,
                    cpuMah = cpu,
                    gpuMah = gpu,
                    networkMah = net,
                    wakelockMah = wkl,
                    otherResourceMah = other,
                    wifiBytes = wifiB,
                    mobileBytes = mobB,
                    classification = cls,
                    sourceTier = tier,
                    coverageRatio = rows.map { it.coverageRatio }.average().takeIf { !it.isNaN() } ?: 1.0,
                    shareOfAttributablePct = share
                )
            }.sortedByDescending { it.totalMah }

            val totalFgMah = appSummaries.sumOf { it.foregroundMah }
            val totalBgMah = appSummaries.sumOf { it.backgroundMah }
            val totalEnergyJ = appSummaries.sumOf { it.totalEnergyJ }
            val totalActiveMs = appSummaries.sumOf { it.activeDurationMs }
            val avgMahPerHr = if (totalActiveMs >= 60_000L && totalAttributableMah > 0.0) {
                totalAttributableMah / (totalActiveMs / 3_600_000.0)
            } else null

            val wholeDevMah = sumNullableDoubles(hourlyDevices.map { it.wholeDeviceDischargeMah })
            val dispExclMah = sumNullableDoubles(hourlyDevices.map { it.displayExcludedMah })
            val sysServMah = sumNullableDoubles(hourlyDevices.map { it.systemServicesMah })
            val unattrMah = wholeDevMah?.let { whole ->
                (whole - totalAttributableMah - (dispExclMah ?: 0.0) - (sysServMah ?: 0.0)).coerceAtLeast(0.0)
            }

            val measuredMah = hourlyApps
                .filter { it.measurementClassification == MeasurementQuality.MEASURED }
                .sumOf { it.totalMah }
            val measuredShare = if (totalAttributableMah > 0.0) (measuredMah / totalAttributableMah) * 100.0 else 0.0

            val overviewCls = when {
                hourlyApps.isEmpty() -> MeasurementQuality.UNAVAILABLE
                measuredShare >= 95.0 -> MeasurementQuality.MEASURED
                measuredShare > 0.0 -> MeasurementQuality.PARTIAL
                else -> MeasurementQuality.UNAVAILABLE
            }

            val overview = TrueBatteryOverviewSummary(
                totalAttributableMah = totalAttributableMah,
                totalForegroundMah = totalFgMah,
                totalBackgroundMah = totalBgMah,
                totalEnergyJ = totalEnergyJ,
                activeAppsCount = appSummaries.size,
                totalActiveDurationMs = totalActiveMs,
                averageMahPerHour = avgMahPerHr,
                wholeDeviceDischargeMah = wholeDevMah,
                displayExcludedMah = dispExclMah,
                systemServicesMah = sysServMah,
                unattributableMah = unattrMah,
                measuredSharePct = measuredShare,
                cpuMah = sumNullableDoubles(appSummaries.map { it.cpuMah }),
                gpuMah = sumNullableDoubles(appSummaries.map { it.gpuMah }),
                networkMah = sumNullableDoubles(appSummaries.map { it.networkMah }),
                wakelockMah = sumNullableDoubles(appSummaries.map { it.wakelockMah }),
                otherResourceMah = sumNullableDoubles(appSummaries.map { it.otherResourceMah }),
                dominantClassification = overviewCls
            )

            return TrueBatteryRangeBundle(
                overview = overview,
                apps = appSummaries,
                appsByPackage = appSummaries.associateBy { it.packageName },
                rawHourlyApps = hourlyApps,
                rawHourlyDevices = hourlyDevices
            )
        }

        fun buildTrends(
            hourlyApps: List<TrueBatteryHourlyAppEntity>,
            hourlyDevices: List<TrueBatteryHourlyDeviceEntity>,
            granularity: TrueBatteryTrendGranularity
        ): List<TrueBatteryTrendPoint> {
            val cal = Calendar.getInstance()
            fun bucketKeyAndLabel(hourStartEpoch: Long, localDate: String): Triple<String, String, Long> {
                return when (granularity) {
                    TrueBatteryTrendGranularity.DAILY -> Triple(
                        localDate,
                        localDate.substring(5),
                        TimeAndFormatUtils.parseLocalDateStartMs(localDate)
                    )
                    TrueBatteryTrendGranularity.WEEKLY -> {
                        cal.timeInMillis = hourStartEpoch
                        val yr = cal.get(Calendar.YEAR)
                        val wk = cal.get(Calendar.WEEK_OF_YEAR)
                        cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
                        val wStart = TimeAndFormatUtils.startOfLocalDay(cal.timeInMillis)
                        Triple("$yr-W$wk", "W$wk", wStart)
                    }
                    TrueBatteryTrendGranularity.MONTHLY -> {
                        cal.timeInMillis = hourStartEpoch
                        val yr = cal.get(Calendar.YEAR)
                        val mo = cal.get(Calendar.MONTH) + 1
                        cal.set(Calendar.DAY_OF_MONTH, 1)
                        val mStart = TimeAndFormatUtils.startOfLocalDay(cal.timeInMillis)
                        val k = String.format(Locale.US, "%04d-%02d", yr, mo)
                        val lbl = "${TimeAndFormatUtils.monthName(mo).take(3)} ${yr % 100}"
                        Triple(k, lbl, mStart)
                    }
                }
            }

            val appsByKey = hourlyApps.groupBy { bucketKeyAndLabel(it.hourStartEpoch, it.localDate).first }
            val devsByKey = hourlyDevices.groupBy { bucketKeyAndLabel(it.hourStartEpoch, it.localDate).first }
            val allKeys = (appsByKey.keys + devsByKey.keys).distinct()

            return allKeys.mapNotNull { k ->
                val aRows = appsByKey[k].orEmpty()
                val dRows = devsByKey[k].orEmpty()
                val sampleHour = aRows.firstOrNull()?.hourStartEpoch ?: dRows.firstOrNull()?.hourStartEpoch ?: return@mapNotNull null
                val sampleDate = aRows.firstOrNull()?.localDate ?: dRows.firstOrNull()?.localDate ?: return@mapNotNull null
                val (_, label, sortStart) = bucketKeyAndLabel(sampleHour, sampleDate)

                val measuredRatio = if (aRows.isNotEmpty()) {
                    aRows.count { it.measurementClassification == MeasurementQuality.MEASURED }.toDouble() / aRows.size
                } else 0.0
                val cls = when {
                    aRows.isEmpty() && dRows.isEmpty() -> MeasurementQuality.UNAVAILABLE
                    measuredRatio >= 0.9 -> MeasurementQuality.MEASURED
                    measuredRatio > 0.0 -> MeasurementQuality.PARTIAL
                    else -> MeasurementQuality.UNAVAILABLE
                }

                TrueBatteryTrendPoint(
                    key = k,
                    label = label,
                    startEpochMs = sortStart,
                    totalMah = aRows.sumOf { it.totalMah },
                    foregroundMah = aRows.sumOf { it.foregroundMah },
                    backgroundMah = aRows.sumOf { it.backgroundMah },
                    totalEnergyJ = aRows.sumOf { it.totalEnergyJ },
                    cpuMah = sumNullableDoubles(aRows.map { it.cpuMah }),
                    gpuMah = sumNullableDoubles(aRows.map { it.gpuMah }),
                    networkMah = sumNullableDoubles(aRows.map { it.networkMah }),
                    wakelockMah = sumNullableDoubles(aRows.map { it.wakelockMah }),
                    otherResourceMah = sumNullableDoubles(aRows.map { it.otherResourceMah }),
                    wholeDeviceDischargeMah = sumNullableDoubles(dRows.map { it.wholeDeviceDischargeMah }),
                    displayExcludedMah = sumNullableDoubles(dRows.map { it.displayExcludedMah }),
                    systemServicesMah = sumNullableDoubles(dRows.map { it.systemServicesMah }),
                    unattributableMah = sumNullableDoubles(dRows.map { it.unattributableMah }),
                    classification = cls
                )
            }.sortedBy { it.startEpochMs }
        }

        fun buildAppHistoryBuckets(
            appRows: List<TrueBatteryHourlyAppEntity>,
            granularity: AppDetailHistoryGranularity
        ): List<TrueBatteryAppHistoryBucket> {
            // True Battery aggregates strictly per day; never inject synthetic 00:00 buckets into Hourly usage view
            if (granularity == AppDetailHistoryGranularity.HOURLY) return emptyList()
            val grouped = when (granularity) {
                AppDetailHistoryGranularity.HOURLY -> return emptyList()
                AppDetailHistoryGranularity.DAILY -> appRows.groupBy { it.localDate }
                AppDetailHistoryGranularity.MONTHLY -> appRows.groupBy {
                    String.format(Locale.US, "%04d-%02d", it.year, it.month)
                }
                AppDetailHistoryGranularity.YEARLY -> appRows.groupBy { it.year.toString() }
            }

            return grouped.entries
                .sortedByDescending { entry -> entry.value.maxOf { it.hourStartEpoch } }
                .map { (k, rows) ->
                    val lbl = when (granularity) {
                        AppDetailHistoryGranularity.MONTHLY -> {
                            val first = rows.first()
                            "${TimeAndFormatUtils.monthName(first.month)} ${first.year}"
                        }
                        else -> k
                    }
                    val allMeasured = rows.all { it.measurementClassification == MeasurementQuality.MEASURED }
                    val anyMeasured = rows.any { it.measurementClassification == MeasurementQuality.MEASURED }
                    TrueBatteryAppHistoryBucket(
                        key = k,
                        label = lbl,
                        totalMah = rows.sumOf { it.totalMah },
                        foregroundMah = rows.sumOf { it.foregroundMah },
                        backgroundMah = rows.sumOf { it.backgroundMah },
                        totalEnergyJ = rows.sumOf { it.totalEnergyJ },
                        foregroundMs = rows.sumOf { it.foregroundMs },
                        backgroundActiveMs = rows.sumOf { it.backgroundActiveMs },
                        classification = when {
                            allMeasured -> MeasurementQuality.MEASURED
                            anyMeasured -> MeasurementQuality.PARTIAL
                            else -> MeasurementQuality.UNAVAILABLE
                        }
                    )
                }
        }

        private fun sumNullableDoubles(values: List<Double?>): Double? {
            val nonNull = values.filterNotNull()
            return if (nonNull.isEmpty()) null else nonNull.sum()
        }

        private fun sumNullableLongs(values: List<Long?>): Long? {
            val nonNull = values.filterNotNull()
            return if (nonNull.isEmpty()) null else nonNull.sum()
        }
    }
}

enum class AppDetailHistoryGranularity(val label: String) {
    HOURLY("Hourly"),
    DAILY("Daily"),
    MONTHLY("Monthly"),
    YEARLY("Yearly")
}
