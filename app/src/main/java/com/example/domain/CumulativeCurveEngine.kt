package com.example.domain

import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

enum class AppCumulativeMetric(val key: String, val label: String) {
    SCREEN_TIME("time", "Screen time"),
    DATA_USED("data", "Data used"),
    BATTERY_USED("battery", "Battery used")
}

data class CumulativeCurvePoint(
    val timestampMs: Long,
    val cumulativeValue: Double,
    val measuredCumulativeValue: Double = cumulativeValue,
    val recoveredCumulativeValue: Double = 0.0,
    val bucketDelta: Double = 0.0,
    val label: String = ""
)

data class CumulativeCurveSeries(
    val points: List<CumulativeCurvePoint>,
    val ghostPoints: List<CumulativeCurvePoint> = emptyList(),
    val startMs: Long,
    val endMs: Long,
    val totalValue: Double,
    val measuredTotalValue: Double = totalValue,
    val recoveredTotalValue: Double = 0.0,
    val previousTotalValue: Double? = null,
    val deltaPct: Double? = null,
    val isHourly: Boolean = false,
    val hasData: Boolean = true,
    val emptyMessage: String? = null
)

/**
 * Pure domain helpers for shared CumulativeCurveCard (App Intelligence & Network).
 * Zero Android dependencies so every axis tick, downsampling, live extension, and
 * previous-period delta rule is JVM unit-testable.
 */
object CumulativeCurveEngine {

    /**
     * Binary-searches [points] (assumed ascending by timestampMs) for the nearest point to [targetMs].
     */
    fun findNearestIndexByTimestamp(
        points: List<CumulativeCurvePoint>,
        targetMs: Long
    ): Int? {
        if (points.isEmpty()) return null
        if (points.size == 1) return 0
        if (targetMs <= points.first().timestampMs) return 0
        if (targetMs >= points.last().timestampMs) return points.lastIndex
        var lo = 0
        var hi = points.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val ts = points[mid].timestampMs
            when {
                ts < targetMs -> lo = mid + 1
                ts > targetMs -> hi = mid - 1
                else -> return mid
            }
        }
        val rightIdx = lo.coerceIn(0, points.lastIndex)
        val leftIdx = (lo - 1).coerceIn(0, points.lastIndex)
        val leftDiff = kotlin.math.abs(targetMs - points[leftIdx].timestampMs)
        val rightDiff = kotlin.math.abs(points[rightIdx].timestampMs - targetMs)
        return if (leftDiff <= rightDiff) leftIdx else rightIdx
    }

    fun computeDurationAxisTicks(
        peakMs: Long,
        stepCount: Int = 4
    ): Pair<Double, List<Double>> {
        val steps = stepCount.coerceIn(2, 8)
        val safePeak = peakMs.coerceAtLeast(0L)
        val effectivePeak = maxOf(safePeak.toDouble(), 60_000.0) // at least 1 min

        val unitMs: Double = when {
            effectivePeak >= 3_600_000.0 -> 3_600_000.0 // hours
            effectivePeak >= 60_000.0 -> 60_000.0 // minutes
            else -> 1_000.0 // seconds
        }
        val niceStep = computeNiceStep((effectivePeak / unitMs) / steps) * unitMs
        val axisMax = niceStep * steps
        val ticks = List(steps + 1) { idx -> (axisMax - idx * niceStep).coerceAtLeast(0.0) }
        return axisMax to ticks
    }

    fun computeMahAxisTicks(
        peakMah: Double,
        stepCount: Int = 4
    ): Pair<Double, List<Double>> {
        val steps = stepCount.coerceIn(2, 8)
        val safePeak = if (peakMah.isFinite() && peakMah > 0.0) peakMah else 0.0
        val effectivePeak = maxOf(safePeak, 4.0)
        val niceStep = computeNiceStep(effectivePeak / steps).coerceAtLeast(1.0)
        val axisMax = niceStep * steps
        val ticks = List(steps + 1) { idx -> (axisMax - idx * niceStep).coerceAtLeast(0.0) }
        return axisMax to ticks
    }

    private fun computeNiceStep(rawStep: Double): Double {
        val safe = rawStep.coerceAtLeast(1e-6)
        val exp = floor(log10(safe))
        val pow10 = 10.0.pow(exp)
        val norm = safe / pow10
        val niceNorm = when {
            norm <= 1.0 -> 1.0
            norm <= 1.25 -> 1.25
            norm <= 1.5 -> 1.5
            norm <= 2.0 -> 2.0
            norm <= 2.5 -> 2.5
            norm <= 3.0 -> 3.0
            norm <= 4.0 -> 4.0
            norm <= 5.0 -> 5.0
            norm <= 7.5 -> 7.5
            else -> 10.0
        }
        return niceNorm * pow10
    }

    fun formatAxisDuration(ms: Double): String {
        val safeMs = ms.toLong().coerceAtLeast(0L)
        if (safeMs == 0L) return "0m"
        val totalMin = safeMs / 60_000L
        val h = totalMin / 60L
        val m = totalMin % 60L
        return when {
            h >= 10L -> "${h}h"
            h > 0L && m == 0L -> "${h}h"
            h > 0L -> "${h}h ${m}m"
            totalMin > 0L -> "${totalMin}m"
            else -> "${safeMs / 1000L}s"
        }
    }

    fun formatAxisMah(mah: Double): String {
        val safe = mah.coerceAtLeast(0.0)
        if (safe == 0.0) return "0 mAh"
        return when {
            safe >= 1000.0 -> String.format(Locale.US, "%.1fk", safe / 1000.0)
            safe >= 10.0 -> String.format(Locale.US, "%.0f", safe)
            else -> String.format(Locale.US, "%.1f", safe)
        }
    }

    /**
     * Reuses the monotone timestamp-bucket downsampling invariant from
     * [AdvancedNetworkEngine.downsampleCumulativePoints] for general Double curves.
     */
    fun downsampleCurvePoints(
        points: List<CumulativeCurvePoint>,
        maxPoints: Int = 120
    ): List<CumulativeCurvePoint> {
        if (points.size <= maxPoints || maxPoints < 4) return points
        val startMs = points.first().timestampMs
        val endMs = points.last().timestampMs
        val spanMs = (endMs - startMs).coerceAtLeast(1L)
        val bucketMs = (spanMs / (maxPoints - 2).coerceAtLeast(1)).coerceAtLeast(1_000L)

        val out = ArrayList<CumulativeCurvePoint>(maxPoints)
        out.add(points.first())

        var currentBucket = Long.MIN_VALUE
        var bucketLast: CumulativeCurvePoint? = null
        var bucketDeltaSum = 0.0

        fun flushBucket() {
            val last = bucketLast ?: return
            val prev = out.last()
            out.add(
                CumulativeCurvePoint(
                    timestampMs = last.timestampMs,
                    cumulativeValue = maxOf(prev.cumulativeValue, last.cumulativeValue),
                    measuredCumulativeValue = maxOf(prev.measuredCumulativeValue, last.measuredCumulativeValue),
                    recoveredCumulativeValue = maxOf(prev.recoveredCumulativeValue, last.recoveredCumulativeValue),
                    bucketDelta = bucketDeltaSum.coerceAtLeast(0.0),
                    label = last.label
                )
            )
            bucketLast = null
            bucketDeltaSum = 0.0
        }

        for (idx in 1 until points.lastIndex) {
            val pt = points[idx]
            val bucketIdx = (pt.timestampMs - startMs).coerceAtLeast(0L) / bucketMs
            if (bucketIdx != currentBucket) {
                flushBucket()
                currentBucket = bucketIdx
            }
            bucketLast = pt
            bucketDeltaSum += pt.bucketDelta
        }
        flushBucket()

        val tail = points.last()
        val prev = out.last()
        out.add(
            tail.copy(
                cumulativeValue = maxOf(prev.cumulativeValue, tail.cumulativeValue),
                measuredCumulativeValue = maxOf(prev.measuredCumulativeValue, tail.measuredCumulativeValue),
                recoveredCumulativeValue = maxOf(prev.recoveredCumulativeValue, tail.recoveredCumulativeValue)
            )
        )
        return out
    }

    fun buildAppCumulativeCurveSeries(
        packageName: String,
        window: ResolvedTimeWindow,
        measuredHourly: List<HourlyAppAggregateEntity>,
        recoveredHourly: List<RecoveredHourlyAppScreenEntity>,
        metric: AppCumulativeMetric,
        dataSubMetric: CumulativeVolumeMetric = CumulativeVolumeMetric.COMBINED,
        transport: CumulativeTransportFilter = CumulativeTransportFilter.ALL,
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE,
        todayDate: String = TimeAndFormatUtils.todayLocalDate(),
        liveActivePkg: String? = null,
        liveActiveElapsedMs: Long = 0L,
        liveActiveMah: Double = 0.0,
        nowMs: Long = System.currentTimeMillis(),
        tz: TimeZone = TimeZone.getDefault()
    ): CumulativeCurveSeries {
        val isHourly = window.dayCount <= 3
        val startMs = window.startEpochMs
        val endMs = if (window.endDate == todayDate) {
            maxOf(startMs + 60_000L, minOf(window.endEpochMs, nowMs))
        } else {
            maxOf(startMs + 60_000L, window.endEpochMs)
        }

        val batteryNullOnly = metric == AppCumulativeMetric.BATTERY_USED &&
            measuredHourly.none { it.localDate in window.startDate..window.endDate && it.attributedMah != null } &&
            !(window.endDate == todayDate && liveActivePkg == packageName && liveActiveMah > 0.0)

        if (batteryNullOnly) {
            return CumulativeCurveSeries(
                points = emptyList(),
                startMs = startMs,
                endMs = endMs,
                totalValue = 0.0,
                isHourly = isHourly,
                hasData = false,
                emptyMessage = "No attributed battery data recorded in this window."
            )
        }

        if (metric == AppCumulativeMetric.DATA_USED && transport != CumulativeTransportFilter.ALL) {
            val transportTotal = measuredHourly
                .filter { it.localDate in window.startDate..window.endDate }
                .sumOf { extractMeasuredMetric(it, metric, dataSubMetric, transport) }
            if (transportTotal <= 0.0) {
                return CumulativeCurveSeries(
                    points = emptyList(),
                    startMs = startMs,
                    endMs = endMs,
                    totalValue = 0.0,
                    isHourly = isHourly,
                    hasData = false,
                    emptyMessage = "No ${transport.label} data recorded in this window."
                )
            }
        }

        fun buildSeriesForDateSpan(
            sDate: String,
            eDate: String,
            alignToStartMs: Long,
            alignToEndMs: Long,
            includeLive: Boolean
        ): Triple<List<CumulativeCurvePoint>, Double, Double> {
            val sStartMs = TimeAndFormatUtils.parseLocalDateStartMs(sDate, tz)
            val sEndMs = if (includeLive && eDate == todayDate) {
                maxOf(sStartMs + 60_000L, minOf(TimeAndFormatUtils.parseLocalDateEndMs(eDate, tz), nowMs))
            } else {
                maxOf(sStartMs + 60_000L, TimeAndFormatUtils.parseLocalDateEndMs(eDate, tz))
            }
            val origSpan = (sEndMs - sStartMs).coerceAtLeast(1L)
            val targetSpan = (alignToEndMs - alignToStartMs).coerceAtLeast(1L)

            fun mapTs(ts: Long): Long {
                val frac = ((ts - sStartMs).toDouble() / origSpan.toDouble()).coerceIn(0.0, 1.0)
                return alignToStartMs + (frac * targetSpan).toLong()
            }

            val mInRange = measuredHourly.filter { it.localDate in sDate..eDate }
            val rInRange = if (metric == AppCumulativeMetric.SCREEN_TIME && displayMode == ScreenTimeDisplayMode.FULL) {
                recoveredHourly.filter { it.localDate in sDate..eDate }
            } else emptyList()

            val fmtHour = SimpleDateFormat("MMM d HH:00", Locale.getDefault()).apply { timeZone = tz }
            val fmtDay = SimpleDateFormat("MMM d", Locale.getDefault()).apply { timeZone = tz }

            val rawBuckets = sortedMapOf<Long, Triple<Double, Double, String>>() // key -> (measured, recovered, label)

            if (isHourly) {
                for (h in mInRange) {
                    val v = extractMeasuredMetric(h, metric, dataSubMetric, transport)
                    val cur = rawBuckets[h.hourStartEpoch] ?: Triple(0.0, 0.0, fmtHour.format(Date(h.hourStartEpoch)))
                    rawBuckets[h.hourStartEpoch] = Triple(cur.first + v, cur.second, cur.third)
                }
                for (r in rInRange) {
                    val v = r.totalForegroundMs.coerceAtLeast(0L).toDouble()
                    val cur = rawBuckets[r.hourStartEpoch] ?: Triple(0.0, 0.0, fmtHour.format(Date(r.hourStartEpoch)))
                    rawBuckets[r.hourStartEpoch] = Triple(cur.first, cur.second + v, cur.third)
                }
                if (includeLive && liveActivePkg == packageName && eDate == todayDate) {
                    val liveExtra = when (metric) {
                        AppCumulativeMetric.SCREEN_TIME -> liveActiveElapsedMs.coerceAtLeast(0L).toDouble()
                        AppCumulativeMetric.BATTERY_USED -> liveActiveMah.coerceAtLeast(0.0)
                        AppCumulativeMetric.DATA_USED -> 0.0
                    }
                    if (liveExtra > 0.0) {
                        val hourTs = (nowMs / 3_600_000L) * 3_600_000L
                        val cur = rawBuckets[hourTs] ?: Triple(0.0, 0.0, fmtHour.format(Date(hourTs)))
                        rawBuckets[hourTs] = Triple(cur.first + liveExtra, cur.second, cur.third)
                    }
                }
                // Fill step endpoints cleanly
                if (rawBuckets.isEmpty()) {
                    return Triple(
                        listOf(
                            CumulativeCurvePoint(alignToStartMs, 0.0, 0.0, 0.0, 0.0, fmtHour.format(Date(sStartMs))),
                            CumulativeCurvePoint(alignToEndMs, 0.0, 0.0, 0.0, 0.0, fmtHour.format(Date(sEndMs)))
                        ),
                        0.0,
                        0.0
                    )
                }
            } else {
                val dates = WeeklyCalendarUtils.datesInInclusiveRange(sDate, eDate, tz)
                val mByDate = mInRange.groupBy { it.localDate }
                val rByDate = rInRange.groupBy { it.localDate }
                for (d in dates) {
                    val dMs = TimeAndFormatUtils.parseLocalDateStartMs(d, tz) + 43_200_000L
                    var mv = mByDate[d].orEmpty().sumOf { extractMeasuredMetric(it, metric, dataSubMetric, transport) }
                    val rv = rByDate[d].orEmpty().sumOf { it.totalForegroundMs.coerceAtLeast(0L).toDouble() }
                    if (includeLive && d == todayDate && liveActivePkg == packageName) {
                        mv += when (metric) {
                            AppCumulativeMetric.SCREEN_TIME -> liveActiveElapsedMs.coerceAtLeast(0L).toDouble()
                            AppCumulativeMetric.BATTERY_USED -> liveActiveMah.coerceAtLeast(0.0)
                            AppCumulativeMetric.DATA_USED -> 0.0
                        }
                    }
                    rawBuckets[dMs] = Triple(mv, rv, fmtDay.format(Date(dMs)))
                }
            }

            val rawPts = ArrayList<CumulativeCurvePoint>(rawBuckets.size + 2)
            rawPts.add(
                CumulativeCurvePoint(
                    timestampMs = alignToStartMs,
                    cumulativeValue = 0.0,
                    measuredCumulativeValue = 0.0,
                    recoveredCumulativeValue = 0.0,
                    bucketDelta = 0.0,
                    label = if (isHourly) fmtHour.format(Date(sStartMs)) else fmtDay.format(Date(sStartMs))
                )
            )
            var runM = 0.0
            var runR = 0.0
            for ((ts, triple) in rawBuckets) {
                runM += triple.first.coerceAtLeast(0.0)
                runR += triple.second.coerceAtLeast(0.0)
                val mapped = mapTs(ts.coerceIn(sStartMs, sEndMs))
                val lastTs = rawPts.last().timestampMs
                rawPts.add(
                    CumulativeCurvePoint(
                        timestampMs = maxOf(lastTs, mapped),
                        cumulativeValue = runM + runR,
                        measuredCumulativeValue = runM,
                        recoveredCumulativeValue = runR,
                        bucketDelta = (triple.first + triple.second).coerceAtLeast(0.0),
                        label = triple.third
                    )
                )
            }
            if (rawPts.last().timestampMs < alignToEndMs) {
                rawPts.add(
                    CumulativeCurvePoint(
                        timestampMs = alignToEndMs,
                        cumulativeValue = runM + runR,
                        measuredCumulativeValue = runM,
                        recoveredCumulativeValue = runR,
                        bucketDelta = 0.0,
                        label = if (isHourly) fmtHour.format(Date(sEndMs)) else fmtDay.format(Date(sEndMs))
                    )
                )
            }
            return Triple(downsampleCurvePoints(rawPts, maxPoints = 120), runM, runR)
        }

        val (mainPts, totalM, totalR) = buildSeriesForDateSpan(
            sDate = window.startDate,
            eDate = window.endDate,
            alignToStartMs = startMs,
            alignToEndMs = endMs,
            includeLive = window.endDate == todayDate
        )
        val total = totalM + totalR

        val prevStart = window.previousStartDate
        val prevEnd = window.previousEndDate
        var ghostPts: List<CumulativeCurvePoint> = emptyList()
        var prevTotal: Double? = null
        if (prevStart != null && prevEnd != null && prevStart <= prevEnd) {
            val hasPrev = measuredHourly.any { it.localDate in prevStart..prevEnd } ||
                (metric == AppCumulativeMetric.SCREEN_TIME && displayMode == ScreenTimeDisplayMode.FULL &&
                    recoveredHourly.any { it.localDate in prevStart..prevEnd })
            if (hasPrev) {
                val (gp, pM, pR) = buildSeriesForDateSpan(
                    sDate = prevStart,
                    eDate = prevEnd,
                    alignToStartMs = startMs,
                    alignToEndMs = endMs,
                    includeLive = false
                )
                ghostPts = gp
                prevTotal = pM + pR
            }
        }

        val deltaPct = if (prevTotal != null && prevTotal > 0.0) {
            ((total - prevTotal) / prevTotal) * 100.0
        } else null

        return CumulativeCurveSeries(
            points = mainPts,
            ghostPoints = ghostPts,
            startMs = startMs,
            endMs = endMs,
            totalValue = total,
            measuredTotalValue = totalM,
            recoveredTotalValue = totalR,
            previousTotalValue = prevTotal,
            deltaPct = deltaPct,
            isHourly = isHourly,
            hasData = true
        )
    }

    /**
     * Builds aligned cumulative device-total and selected-app curves sharing identical timestamps,
     * with app cumulative values clamped <= device total so "Other apps" is always non-negative.
     */
    fun buildDeviceVsAppSeries(
        window: ResolvedTimeWindow,
        deviceHourly: List<HourlyDeviceAggregateEntity>,
        appHourly: List<HourlyAppAggregateEntity>,
        selectedPackageName: String?,
        recoveredDeviceHourly: List<RecoveredHourlyDeviceScreenEntity> = emptyList(),
        recoveredAppHourly: List<RecoveredHourlyAppScreenEntity> = emptyList(),
        metric: AppCumulativeMetric,
        dataSubMetric: CumulativeVolumeMetric = CumulativeVolumeMetric.COMBINED,
        transport: CumulativeTransportFilter = CumulativeTransportFilter.ALL,
        displayMode: ScreenTimeDisplayMode = ScreenTimeDisplayMode.COMPLETE,
        todayDate: String = TimeAndFormatUtils.todayLocalDate(),
        nowMs: Long = System.currentTimeMillis(),
        tz: TimeZone = TimeZone.getDefault()
    ): Pair<CumulativeCurveSeries, CumulativeCurveSeries> {
        val isHourly = window.dayCount <= 3
        val startMs = window.startEpochMs
        val endMs = if (window.endDate == todayDate) {
            maxOf(startMs + 60_000L, minOf(window.endEpochMs, nowMs))
        } else {
            maxOf(startMs + 60_000L, window.endEpochMs)
        }
        val fmtHour = SimpleDateFormat("MMM d HH:00", Locale.getDefault()).apply { timeZone = tz }
        val fmtDay = SimpleDateFormat("MMM d", Locale.getDefault()).apply { timeZone = tz }

        val devInRange = deviceHourly.filter { it.localDate in window.startDate..window.endDate }
        val appInRange = if (!selectedPackageName.isNullOrBlank()) {
            appHourly.filter { it.packageName == selectedPackageName && it.localDate in window.startDate..window.endDate }
        } else emptyList()
        val recDevInRange = if (metric == AppCumulativeMetric.SCREEN_TIME && displayMode == ScreenTimeDisplayMode.FULL) {
            recoveredDeviceHourly.filter { it.localDate in window.startDate..window.endDate }
        } else emptyList()
        val recAppInRange = if (metric == AppCumulativeMetric.SCREEN_TIME && displayMode == ScreenTimeDisplayMode.FULL && !selectedPackageName.isNullOrBlank()) {
            recoveredAppHourly.filter { it.packageName == selectedPackageName && it.localDate in window.startDate..window.endDate }
        } else emptyList()

        fun deviceValue(h: HourlyDeviceAggregateEntity): Double = when (metric) {
            AppCumulativeMetric.SCREEN_TIME -> h.screenOnMs.coerceAtLeast(0L).toDouble()
            AppCumulativeMetric.BATTERY_USED -> h.wholeDeviceDischargeMah?.coerceAtLeast(0.0) ?: 0.0
            AppCumulativeMetric.DATA_USED -> extractDeviceNetwork(h, dataSubMetric, transport)
        }

        // Accumulate buckets on identical sorted timestamps
        val tsKeys = sortedSetOf<Long>()
        val devM = mutableMapOf<Long, Double>()
        val devR = mutableMapOf<Long, Double>()
        val appM = mutableMapOf<Long, Double>()
        val appR = mutableMapOf<Long, Double>()
        val labels = mutableMapOf<Long, String>()

        if (isHourly) {
            devInRange.forEach { h ->
                val ts = h.hourStartEpoch
                tsKeys.add(ts)
                devM[ts] = (devM[ts] ?: 0.0) + deviceValue(h)
                labels.putIfAbsent(ts, fmtHour.format(Date(ts)))
            }
            recDevInRange.forEach { r ->
                val ts = r.hourStartEpoch
                tsKeys.add(ts)
                devR[ts] = (devR[ts] ?: 0.0) + r.screenOnMs.coerceAtLeast(0L).toDouble()
                labels.putIfAbsent(ts, fmtHour.format(Date(ts)))
            }
            appInRange.forEach { h ->
                val ts = h.hourStartEpoch
                tsKeys.add(ts)
                appM[ts] = (appM[ts] ?: 0.0) + extractMeasuredMetric(h, metric, dataSubMetric, transport)
                labels.putIfAbsent(ts, fmtHour.format(Date(ts)))
            }
            recAppInRange.forEach { r ->
                val ts = r.hourStartEpoch
                tsKeys.add(ts)
                appR[ts] = (appR[ts] ?: 0.0) + r.totalForegroundMs.coerceAtLeast(0L).toDouble()
                labels.putIfAbsent(ts, fmtHour.format(Date(ts)))
            }
        } else {
            val dates = WeeklyCalendarUtils.datesInInclusiveRange(window.startDate, window.endDate, tz)
            val dByDate = devInRange.groupBy { it.localDate }
            val rdByDate = recDevInRange.groupBy { it.localDate }
            val aByDate = appInRange.groupBy { it.localDate }
            val raByDate = recAppInRange.groupBy { it.localDate }
            for (d in dates) {
                val ts = TimeAndFormatUtils.parseLocalDateStartMs(d, tz) + 43_200_000L
                tsKeys.add(ts)
                devM[ts] = dByDate[d].orEmpty().sumOf { deviceValue(it) }
                devR[ts] = rdByDate[d].orEmpty().sumOf { it.screenOnMs.coerceAtLeast(0L).toDouble() }
                appM[ts] = aByDate[d].orEmpty().sumOf { extractMeasuredMetric(it, metric, dataSubMetric, transport) }
                appR[ts] = raByDate[d].orEmpty().sumOf { it.totalForegroundMs.coerceAtLeast(0L).toDouble() }
                labels[ts] = fmtDay.format(Date(ts))
            }
        }

        val devPts = ArrayList<CumulativeCurvePoint>(tsKeys.size + 2)
        val appPts = ArrayList<CumulativeCurvePoint>(tsKeys.size + 2)
        val startLbl = if (isHourly) fmtHour.format(Date(startMs)) else fmtDay.format(Date(startMs))
        val endLbl = if (isHourly) fmtHour.format(Date(endMs)) else fmtDay.format(Date(endMs))

        devPts.add(CumulativeCurvePoint(startMs, 0.0, 0.0, 0.0, 0.0, startLbl))
        appPts.add(CumulativeCurvePoint(startMs, 0.0, 0.0, 0.0, 0.0, startLbl))

        var runDevM = 0.0
        var runDevR = 0.0
        var runAppM = 0.0
        var runAppR = 0.0

        for (ts in tsKeys) {
            val dm = (devM[ts] ?: 0.0).coerceAtLeast(0.0)
            val dr = (devR[ts] ?: 0.0).coerceAtLeast(0.0)
            val am = (appM[ts] ?: 0.0).coerceAtLeast(0.0)
            val ar = (appR[ts] ?: 0.0).coerceAtLeast(0.0)
            runDevM += dm
            runDevR += dr
            val devTotalSoFar = runDevM + runDevR
            runAppM += am
            runAppR += ar
            val appClamped = minOf(runAppM + runAppR, devTotalSoFar).coerceAtLeast(0.0)
            val appMClamped = minOf(runAppM, appClamped)
            val appRClamped = (appClamped - appMClamped).coerceAtLeast(0.0)
            val prevApp = appPts.last().cumulativeValue
            val clampedTs = maxOf(devPts.last().timestampMs, ts.coerceIn(startMs, endMs))
            val lbl = labels[ts].orEmpty()
            devPts.add(CumulativeCurvePoint(clampedTs, devTotalSoFar, runDevM, runDevR, dm + dr, lbl))
            appPts.add(CumulativeCurvePoint(clampedTs, appClamped, appMClamped, appRClamped, (appClamped - prevApp).coerceAtLeast(0.0), lbl))
        }
        if (devPts.last().timestampMs < endMs) {
            val dt = runDevM + runDevR
            val at = appPts.last().cumulativeValue
            devPts.add(CumulativeCurvePoint(endMs, dt, runDevM, runDevR, 0.0, endLbl))
            appPts.add(CumulativeCurvePoint(endMs, at, appPts.last().measuredCumulativeValue, appPts.last().recoveredCumulativeValue, 0.0, endLbl))
        }

        val devTotal = runDevM + runDevR
        val appTotal = appPts.last().cumulativeValue

        // Build aligned previous-period dashed grey ghost curve for device total
        val prevStart = window.previousStartDate
        val prevEnd = window.previousEndDate
        var devGhostPts: List<CumulativeCurvePoint> = emptyList()
        var devPrevTotal: Double? = null
        if (prevStart != null && prevEnd != null && prevStart <= prevEnd) {
            val prevDevInRange = deviceHourly.filter { it.localDate in prevStart..prevEnd }
            val prevRecDevInRange = if (metric == AppCumulativeMetric.SCREEN_TIME && displayMode == ScreenTimeDisplayMode.FULL) {
                recoveredDeviceHourly.filter { it.localDate in prevStart..prevEnd }
            } else emptyList()
            val hasPrevDev = prevDevInRange.isNotEmpty() || prevRecDevInRange.isNotEmpty()
            if (hasPrevDev) {
                val pStartMs = TimeAndFormatUtils.parseLocalDateStartMs(prevStart, tz)
                val pEndMs = maxOf(pStartMs + 60_000L, TimeAndFormatUtils.parseLocalDateEndMs(prevEnd, tz))
                val origSpan = (pEndMs - pStartMs).coerceAtLeast(1L)
                val targetSpan = (endMs - startMs).coerceAtLeast(1L)
                fun mapPrevTs(ts: Long): Long {
                    val frac = ((ts - pStartMs).toDouble() / origSpan.toDouble()).coerceIn(0.0, 1.0)
                    return startMs + (frac * targetSpan).toLong()
                }
                val rawPrevBuckets = sortedMapOf<Long, Triple<Double, Double, String>>()
                if (isHourly) {
                    prevDevInRange.forEach { h ->
                        val v = deviceValue(h)
                        val cur = rawPrevBuckets[h.hourStartEpoch] ?: Triple(0.0, 0.0, fmtHour.format(Date(h.hourStartEpoch)))
                        rawPrevBuckets[h.hourStartEpoch] = Triple(cur.first + v, cur.second, cur.third)
                    }
                    prevRecDevInRange.forEach { r ->
                        val v = r.screenOnMs.coerceAtLeast(0L).toDouble()
                        val cur = rawPrevBuckets[r.hourStartEpoch] ?: Triple(0.0, 0.0, fmtHour.format(Date(r.hourStartEpoch)))
                        rawPrevBuckets[r.hourStartEpoch] = Triple(cur.first, cur.second + v, cur.third)
                    }
                } else {
                    val pDates = WeeklyCalendarUtils.datesInInclusiveRange(prevStart, prevEnd, tz)
                    val pdByDate = prevDevInRange.groupBy { it.localDate }
                    val prdByDate = prevRecDevInRange.groupBy { it.localDate }
                    for (d in pDates) {
                        val dMs = TimeAndFormatUtils.parseLocalDateStartMs(d, tz) + 43_200_000L
                        val mv = pdByDate[d].orEmpty().sumOf { deviceValue(it) }
                        val rv = prdByDate[d].orEmpty().sumOf { it.screenOnMs.coerceAtLeast(0L).toDouble() }
                        rawPrevBuckets[dMs] = Triple(mv, rv, fmtDay.format(Date(dMs)))
                    }
                }
                val gpRaw = ArrayList<CumulativeCurvePoint>(rawPrevBuckets.size + 2)
                gpRaw.add(
                    CumulativeCurvePoint(
                        timestampMs = startMs,
                        cumulativeValue = 0.0,
                        measuredCumulativeValue = 0.0,
                        recoveredCumulativeValue = 0.0,
                        bucketDelta = 0.0,
                        label = if (isHourly) fmtHour.format(Date(pStartMs)) else fmtDay.format(Date(pStartMs))
                    )
                )
                var pRunM = 0.0
                var pRunR = 0.0
                for ((ts, triple) in rawPrevBuckets) {
                    pRunM += triple.first.coerceAtLeast(0.0)
                    pRunR += triple.second.coerceAtLeast(0.0)
                    val mapped = maxOf(gpRaw.last().timestampMs, mapPrevTs(ts.coerceIn(pStartMs, pEndMs)))
                    gpRaw.add(
                        CumulativeCurvePoint(
                            timestampMs = mapped,
                            cumulativeValue = pRunM + pRunR,
                            measuredCumulativeValue = pRunM,
                            recoveredCumulativeValue = pRunR,
                            bucketDelta = (triple.first + triple.second).coerceAtLeast(0.0),
                            label = triple.third
                        )
                    )
                }
                if (gpRaw.last().timestampMs < endMs) {
                    gpRaw.add(
                        CumulativeCurvePoint(
                            timestampMs = endMs,
                            cumulativeValue = pRunM + pRunR,
                            measuredCumulativeValue = pRunM,
                            recoveredCumulativeValue = pRunR,
                            bucketDelta = 0.0,
                            label = if (isHourly) fmtHour.format(Date(pEndMs)) else fmtDay.format(Date(pEndMs))
                        )
                    )
                }
                devPrevTotal = pRunM + pRunR
                if (devPrevTotal > 0.0 || gpRaw.size >= 2) {
                    devGhostPts = downsampleCurvePoints(gpRaw, 120)
                }
            }
        }
        val devDeltaPct = if (devPrevTotal != null && devPrevTotal > 0.0) {
            ((devTotal - devPrevTotal) / devPrevTotal) * 100.0
        } else null

        val emptyMsg = when {
            devTotal > 0.0 -> null
            metric == AppCumulativeMetric.DATA_USED && transport != CumulativeTransportFilter.ALL ->
                "No ${transport.label} data recorded in this window."
            metric == AppCumulativeMetric.BATTERY_USED ->
                "No battery discharge data recorded in this window."
            else -> "No activity recorded in this window."
        }
        val devSeries = CumulativeCurveSeries(
            points = downsampleCurvePoints(devPts, 120),
            ghostPoints = devGhostPts,
            startMs = startMs,
            endMs = endMs,
            totalValue = devTotal,
            measuredTotalValue = runDevM,
            recoveredTotalValue = runDevR,
            previousTotalValue = devPrevTotal,
            deltaPct = devDeltaPct,
            isHourly = isHourly,
            hasData = devTotal > 0.0,
            emptyMessage = emptyMsg
        )
        val appSeries = CumulativeCurveSeries(
            points = downsampleCurvePoints(appPts, 120),
            startMs = startMs,
            endMs = endMs,
            totalValue = appTotal,
            measuredTotalValue = appPts.last().measuredCumulativeValue,
            recoveredTotalValue = appPts.last().recoveredCumulativeValue,
            isHourly = isHourly,
            hasData = appTotal > 0.0,
            emptyMessage = if (selectedPackageName.isNullOrBlank()) "Pick an app to compare." else null
        )
        return devSeries to appSeries
    }

    private fun extractDeviceNetwork(
        h: HourlyDeviceAggregateEntity,
        dataSubMetric: CumulativeVolumeMetric,
        transport: CumulativeTransportFilter
    ): Double {
        val wRx = (h.wifiRxBytes ?: 0L).coerceAtLeast(0L)
        val wTx = (h.wifiTxBytes ?: 0L).coerceAtLeast(0L)
        val mRx = (h.mobileRxBytes ?: 0L).coerceAtLeast(0L)
        val mTx = (h.mobileTxBytes ?: 0L).coerceAtLeast(0L)
        val rx = when (transport) {
            CumulativeTransportFilter.ALL -> wRx + mRx
            CumulativeTransportFilter.WIFI -> wRx
            CumulativeTransportFilter.MOBILE -> mRx
        }
        val tx = when (transport) {
            CumulativeTransportFilter.ALL -> wTx + mTx
            CumulativeTransportFilter.WIFI -> wTx
            CumulativeTransportFilter.MOBILE -> mTx
        }
        return when (dataSubMetric) {
            CumulativeVolumeMetric.DOWNLOAD -> rx.toDouble()
            CumulativeVolumeMetric.UPLOAD -> tx.toDouble()
            CumulativeVolumeMetric.COMBINED -> (rx + tx).toDouble()
        }
    }

    private fun extractMeasuredMetric(
        h: HourlyAppAggregateEntity,
        metric: AppCumulativeMetric,
        dataSubMetric: CumulativeVolumeMetric,
        transport: CumulativeTransportFilter = CumulativeTransportFilter.ALL
    ): Double = when (metric) {
        AppCumulativeMetric.SCREEN_TIME -> h.totalForegroundMs.coerceAtLeast(0L).toDouble()
        AppCumulativeMetric.BATTERY_USED -> h.attributedMah?.coerceAtLeast(0.0) ?: 0.0
        AppCumulativeMetric.DATA_USED -> {
            val wRx = (h.wifiRxBytes ?: 0L).coerceAtLeast(0L)
            val wTx = (h.wifiTxBytes ?: 0L).coerceAtLeast(0L)
            val mRx = (h.mobileRxBytes ?: 0L).coerceAtLeast(0L)
            val mTx = (h.mobileTxBytes ?: 0L).coerceAtLeast(0L)
            val rx = when (transport) {
                CumulativeTransportFilter.ALL -> wRx + mRx
                CumulativeTransportFilter.WIFI -> wRx
                CumulativeTransportFilter.MOBILE -> mRx
            }
            val tx = when (transport) {
                CumulativeTransportFilter.ALL -> wTx + mTx
                CumulativeTransportFilter.WIFI -> wTx
                CumulativeTransportFilter.MOBILE -> mTx
            }
            when (dataSubMetric) {
                CumulativeVolumeMetric.DOWNLOAD -> rx.toDouble()
                CumulativeVolumeMetric.UPLOAD -> tx.toDouble()
                CumulativeVolumeMetric.COMBINED -> (rx + tx).toDouble()
            }
        }
    }
}
