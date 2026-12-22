package com.example.domain

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

enum class ConfidenceIntervalMethod(val label: String) {
    STUDENT_T("95% t-Interval"),
    BOOTSTRAP("95% Bootstrap CI"),
    SUPPRESSED("Insufficient sample")
}

data class ConfidenceInterval95(
    val lower: Double,
    val upper: Double,
    val method: ConfidenceIntervalMethod,
    val note: String
)

data class DescriptiveStats(
    val sampleCount: Int,
    val sum: Double,
    val mean: Double?,
    val median: Double?,
    val min: Double?,
    val max: Double?,
    val q1: Double?,
    val q3: Double?,
    val iqr: Double?,
    val sampleStdDev: Double?,
    val coefficientOfVariationPct: Double?,
    val skewness: Double?,
    val confidenceInterval95: ConfidenceInterval95?,
    val reliabilityLabel: String,
    val isSufficientForVariation: Boolean,
    val isSufficientForInference: Boolean
)

enum class TrendDirection(val label: String) {
    INCREASING("Increasing"),
    DECREASING("Decreasing"),
    STABLE("Little linear change"),
    INSUFFICIENT("Insufficient complete weeks")
}

data class LinearTrendResult(
    val completeWeeksUsed: Int,
    val slopePerWeek: Double?,      // in same units as y (e.g. ms/day per week)
    val intercept: Double?,
    val rSquared: Double?,
    val direction: TrendDirection,
    val isWeakTrend: Boolean,
    val cautionNote: String?
)

enum class UnusualUsageFlag(val label: String) {
    UNUSUALLY_HIGH("Unusually high"),
    UNUSUALLY_LOW("Unusually low"),
    NORMAL("Within typical range"),
    INSUFFICIENT("Insufficient baseline")
}

data class WeekdayDeviationResult(
    val actualMs: Long,
    val historicalMeanMs: Double?,
    val historicalMedianMs: Double?,
    val historicalStdDevMs: Double?,
    val historicalSampleCount: Int,
    val deltaMs: Double?,
    val zScore: Double?,
    val lowerFenceMs: Double?,
    val upperFenceMs: Double?,
    val unusualFlag: UnusualUsageFlag
)

data class DurationBandRow(
    val bandIndex: Int,      // 0..11
    val label: String,       // "0–2h", "Above 2–4h", ...
    val lowerBoundMs: Long,
    val upperBoundMs: Long,
    val dayCount: Int,
    val averageDurationMs: Long,
    val percentageOfEligible: Double
)

data class CumulativeThresholdRow(
    val thresholdHours: Int,
    val label: String,
    val dayCount: Int,
    val percentageOfEligible: Double
)

data class DurationDistributionResult(
    val eligibleDaysCount: Int,
    val activeDaysCount: Int,
    val confirmedZeroDaysCount: Int,
    val missingDaysCount: Int,
    val totalScreenOnMs: Long,
    val averagePerEligibleDayMs: Double?,
    val medianDailyMs: Double?,
    val highestDayDate: String?,
    val highestDayMs: Long?,
    val lowestDayDate: String?,
    val lowestDayMs: Long?,
    val stats: DescriptiveStats,
    val bands: List<DurationBandRow>,
    val cumulativeThresholds: List<CumulativeThresholdRow>,
    val invalidOver24hDates: List<String>
)

data class AppDurationDistribution1hResult(
    val activeDaysCount: Int,
    val bands: List<DurationBandRow>,
    val cumulativeThresholds: List<CumulativeThresholdRow>,
    val over12hDates: List<String>
)

data class MovingAveragePoint(
    val weekStartDate: String,
    val weekEndDate: String,
    val isCompleteWeek: Boolean,
    val eligibleDaysInWeek: Int,
    val actualAvgDailyMs: Double?,
    val ma4Ms: Double?,
    val ma8Ms: Double?,
    val ma12Ms: Double?,
    val ma4WeeksUsed: Int,
    val ma8WeeksUsed: Int,
    val ma12WeeksUsed: Int
)

/**
 * Pure Kotlin statistical analysis engine for Supreme ON Weekly Analytics.
 *
 * Conventions enforced consistently throughout the application:
 * - Unrounded source values used in all formulas; round only at UI formatting time.
 * - Percentiles (Q1, Median, Q3): Standard linear interpolation (R-7: index = p * (n - 1)).
 * - Sample Standard Deviation: Bessel-corrected denominator (n - 1); requires n >= 2.
 * - Coefficient of Variation (CV): (s / mean) * 100; requires n >= 2 and mean > 0.
 * - 95% Confidence Interval: Student's t critical value for moderate skew (n >= 5),
 *   or deterministic seeded percentile bootstrap (1,000 resamples) when strongly skewed;
 *   suppressed for n < 5.
 * - Linear Regression: Ordinary least squares on complete chronological weeks (n >= 6).
 * - IQR Outlier Fences: [Q1 - 1.5 * IQR, Q3 + 1.5 * IQR] (informational only; never alters records).
 */
object WeeklyStatisticsEngine {

    const val ONE_HOUR_MS = 3_600_000L
    const val ONE_DAY_MS = 24L * ONE_HOUR_MS
    const val MIN_WEEKS_FOR_LINEAR_TREND = 6
    const val MIN_SAMPLES_FOR_CI = 5
    const val MIN_SAMPLES_FOR_IQR_FENCE = 4
    const val MIN_SAMPLES_FOR_ZSCORE = 3

    val DURATION_BAND_LABELS = listOf(
        "0–2 hours",
        "Above 2–4 hours",
        "Above 4–6 hours",
        "Above 6–8 hours",
        "Above 8–10 hours",
        "Above 10–12 hours",
        "Above 12–14 hours",
        "Above 14–16 hours",
        "Above 16–18 hours",
        "Above 18–20 hours",
        "Above 20–22 hours",
        "Above 22–24 hours"
    )

    val CUMULATIVE_THRESHOLD_HOURS = listOf(2, 4, 6, 8, 10, 12, 14, 16, 18, 20, 22, 24)

    val APP_DURATION_BAND_LABELS_1H = listOf(
        "0–1 hour",
        "Above 1–2 hours",
        "Above 2–3 hours",
        "Above 3–4 hours",
        "Above 4–5 hours",
        "Above 5–6 hours",
        "Above 6–7 hours",
        "Above 7–8 hours",
        "Above 8–9 hours",
        "Above 9–10 hours",
        "Above 10–11 hours",
        "Above 11–12 hours"
    )

    val APP_CUMULATIVE_THRESHOLD_HOURS_1H = (1..12).toList()

    // Exact two-tailed 95% Student's t critical values (t_{0.975, df}) for df = 1..30,
    // plus interpolated anchors up to df = 120 and z = 1.959964 beyond.
    private val tCrit95Table = mapOf(
        1 to 12.7062, 2 to 4.3027, 3 to 3.1824, 4 to 2.7764, 5 to 2.5706,
        6 to 2.4469, 7 to 2.3646, 8 to 2.3060, 9 to 2.2622, 10 to 2.2281,
        11 to 2.2010, 12 to 2.1788, 13 to 2.1604, 14 to 2.1448, 15 to 2.1314,
        16 to 2.1199, 17 to 2.1098, 18 to 2.1009, 19 to 2.0930, 20 to 2.0860,
        21 to 2.0796, 22 to 2.0739, 23 to 2.0687, 24 to 2.0639, 25 to 2.0595,
        26 to 2.0555, 27 to 2.0518, 28 to 2.0484, 29 to 2.0452, 30 to 2.0423,
        40 to 2.0211, 50 to 2.0086, 60 to 2.0003, 80 to 1.9901, 100 to 1.9840,
        120 to 1.9799
    )

    fun studentTCritical95(df: Int): Double {
        if (df <= 0) return Double.NaN
        tCrit95Table[df]?.let { return it }
        if (df > 120) return 1.959964
        val anchors = intArrayOf(30, 40, 50, 60, 80, 100, 120)
        for (i in 0 until anchors.size - 1) {
            val lo = anchors[i]
            val hi = anchors[i + 1]
            if (df in lo..hi) {
                val tLo = tCrit95Table.getValue(lo)
                val tHi = tCrit95Table.getValue(hi)
                val frac = (df - lo).toDouble() / (hi - lo).toDouble()
                return tLo + (tHi - tLo) * frac
            }
        }
        return 1.959964
    }

    /**
     * Standard R-7 linear interpolation percentile on an already-sorted non-empty list.
     * p in [0.0, 1.0]. For p = 0.5, matches exact textbook median (middle element for odd n,
     * average of two middle elements for even n).
     */
    fun percentileSorted(sorted: List<Double>, p: Double): Double? {
        if (sorted.isEmpty()) return null
        if (sorted.size == 1) return sorted[0]
        val clampedP = p.coerceIn(0.0, 1.0)
        val idx = clampedP * (sorted.size - 1)
        val lo = floor(idx).toInt().coerceIn(0, sorted.size - 1)
        val hi = (lo + 1).coerceIn(0, sorted.size - 1)
        val weight = idx - lo
        return sorted[lo] + (sorted[hi] - sorted[lo]) * weight
    }

    fun computeDescriptiveStats(values: List<Double>): DescriptiveStats {
        val clean = values.filter { it.isFinite() }
        val n = clean.size
        if (n == 0) {
            return DescriptiveStats(
                sampleCount = 0,
                sum = 0.0,
                mean = null,
                median = null,
                min = null,
                max = null,
                q1 = null,
                q3 = null,
                iqr = null,
                sampleStdDev = null,
                coefficientOfVariationPct = null,
                skewness = null,
                confidenceInterval95 = null,
                reliabilityLabel = "No eligible observations",
                isSufficientForVariation = false,
                isSufficientForInference = false
            )
        }
        val sorted = clean.sorted()
        val sum = sorted.sum()
        val mean = sum / n.toDouble()
        val median = percentileSorted(sorted, 0.5)
        val minVal = sorted.first()
        val maxVal = sorted.last()
        val q1 = if (n >= 2) percentileSorted(sorted, 0.25) else null
        val q3 = if (n >= 2) percentileSorted(sorted, 0.75) else null
        val iqr = if (q1 != null && q3 != null) (q3 - q1).coerceAtLeast(0.0) else null

        val sampleStdDev = if (n >= 2) {
            var sumSq = 0.0
            for (v in sorted) {
                val d = v - mean
                sumSq += d * d
            }
            sqrt(sumSq / (n - 1).toDouble())
        } else null

        val cvPct = if (sampleStdDev != null && mean > 0.0) {
            (sampleStdDev / mean) * 100.0
        } else null

        val skewness = if (n >= 3 && sampleStdDev != null && sampleStdDev > 0.0) {
            var sumCube = 0.0
            for (v in sorted) {
                sumCube += ((v - mean) / sampleStdDev).pow(3.0)
            }
            (n.toDouble() / ((n - 1).toDouble() * (n - 2).toDouble())) * sumCube
        } else null

        val ci95 = computeConfidenceInterval95(sorted, mean, sampleStdDev, skewness)
        val reliability = when {
            n < 2 -> "Very small sample (n = $n)"
            n < MIN_SAMPLES_FOR_CI -> "Small sample (n = $n)"
            n < 12 -> "Moderate sample (n = $n)"
            else -> "Strong sample (n = $n)"
        }

        return DescriptiveStats(
            sampleCount = n,
            sum = sum,
            mean = mean,
            median = median,
            min = minVal,
            max = maxVal,
            q1 = q1,
            q3 = q3,
            iqr = iqr,
            sampleStdDev = sampleStdDev,
            coefficientOfVariationPct = cvPct,
            skewness = skewness,
            confidenceInterval95 = ci95,
            reliabilityLabel = reliability,
            isSufficientForVariation = n >= 2,
            isSufficientForInference = n >= MIN_SAMPLES_FOR_CI
        )
    }

    private fun computeConfidenceInterval95(
        sorted: List<Double>,
        mean: Double,
        sampleStdDev: Double?,
        skewness: Double?
    ): ConfidenceInterval95? {
        val n = sorted.size
        if (n < MIN_SAMPLES_FOR_CI || sampleStdDev == null) return null
        if (sampleStdDev == 0.0) {
            return ConfidenceInterval95(
                lower = mean,
                upper = mean,
                method = ConfidenceIntervalMethod.STUDENT_T,
                note = "All $n observations are identical; zero variance around the sample mean."
            )
        }
        val stronglySkewed = skewness != null && abs(skewness) > 1.0
        return if (!stronglySkewed) {
            val t = studentTCritical95(n - 1)
            val margin = t * (sampleStdDev / sqrt(n.toDouble()))
            ConfidenceInterval95(
                lower = (mean - margin).coerceAtLeast(0.0),
                upper = mean + margin,
                method = ConfidenceIntervalMethod.STUDENT_T,
                note = "95% Student's t interval for the estimated mean (n = $n). Describes uncertainty around the average, not a guaranteed future range."
            )
        } else {
            // Deterministic percentile bootstrap (fixed seed, 600 resamples) for skewed distributions
            val resamples = 600
            val means = DoubleArray(resamples)
            var state = 0x5EED1234L xor (n.toLong() shl 17)
            for (b in 0 until resamples) {
                var acc = 0.0
                for (i in 0 until n) {
                    // xorshift64*
                    state = state xor (state shl 13)
                    state = state xor (state ushr 7)
                    state = state xor (state shl 17)
                    val idx = ((state and Long.MAX_VALUE) % n.toLong()).toInt()
                    acc += sorted[idx]
                }
                means[b] = acc / n.toDouble()
            }
            val bootSorted = means.sorted()
            val lo = percentileSorted(bootSorted, 0.025) ?: mean
            val hi = percentileSorted(bootSorted, 0.975) ?: mean
            ConfidenceInterval95(
                lower = lo.coerceAtLeast(0.0),
                upper = hi,
                method = ConfidenceIntervalMethod.BOOTSTRAP,
                note = "95% bootstrap interval used because the $n observations are skewed. Describes uncertainty around the estimated mean."
            )
        }
    }

    /**
     * Classifies an unrounded daily screen-on duration (ms) into the exact 12 mutually exclusive
     * 2-hour bands defined in Section 5.4:
     * - Band 0: [0, 2h]
     * - Band 1: (2h, 4h]
     * ...
     * - Band 11: (22h, 24h]
     * Returns -1 if negative or > 24h (flagged for validation, never silently forced into Band 11).
     */
    fun classifyDurationBandIndex(durationMs: Long): Int {
        if (durationMs < 0L || durationMs > ONE_DAY_MS) return -1
        if (durationMs <= 2L * ONE_HOUR_MS) return 0
        val twoHourMs = 2L * ONE_HOUR_MS
        // Subtract 1ms so exact multiples (4h, 6h, ..., 24h) stay in the lower inclusive band
        val idx = ((durationMs - 1L) / twoHourMs).toInt()
        return idx.coerceIn(0, 11)
    }

    /**
     * Reusable 12-band daily duration distribution engine shared by Section 5.4 (independent filter)
     * and Section 6.3 (general Total Usage period), always using strictly separate date scopes.
     */
    fun computeDurationDistribution(
        eligibleDailyRecords: List<Pair<String, Long>>, // (localDate, unroundedScreenOnMs)
        confirmedZeroCount: Int,
        missingDaysCount: Int
    ): DurationDistributionResult {
        val uniqueByDate = LinkedHashMap<String, Long>()
        for ((date, ms) in eligibleDailyRecords) {
            uniqueByDate[date] = ms
        }
        val invalidOver24h = mutableListOf<String>()
        val validEntries = mutableListOf<Pair<String, Long>>()
        for ((date, ms) in uniqueByDate) {
            if (ms > ONE_DAY_MS || ms < 0L) {
                invalidOver24h.add(date)
            } else {
                validEntries.add(date to ms)
            }
        }

        val bandCounts = IntArray(12)
        val bandSums = LongArray(12)
        var totalMs = 0L
        var activeDays = 0
        var highest: Pair<String, Long>? = null
        var lowest: Pair<String, Long>? = null

        for ((date, ms) in validEntries) {
            totalMs += ms
            if (ms > 0L) activeDays++
            if (highest == null || ms > highest.second) highest = date to ms
            if (lowest == null || ms < lowest.second) lowest = date to ms
            val band = classifyDurationBandIndex(ms)
            if (band in 0..11) {
                bandCounts[band]++
                bandSums[band] += ms
            }
        }

        val eligibleCount = validEntries.size
        val bands = (0 until 12).map { i ->
            val count = bandCounts[i]
            val avgMs = if (count > 0) (bandSums[i].toDouble() / count.toDouble()).roundToLong() else 0L
            val pct = if (eligibleCount > 0) (count.toDouble() / eligibleCount.toDouble()) * 100.0 else 0.0
            DurationBandRow(
                bandIndex = i,
                label = DURATION_BAND_LABELS[i],
                lowerBoundMs = i * 2L * ONE_HOUR_MS,
                upperBoundMs = (i + 1) * 2L * ONE_HOUR_MS,
                dayCount = count,
                averageDurationMs = avgMs,
                percentageOfEligible = pct
            )
        }

        val cumulative = CUMULATIVE_THRESHOLD_HOURS.map { h ->
            val thresholdMs = h * ONE_HOUR_MS
            val count = validEntries.count { it.second >= thresholdMs }
            val pct = if (eligibleCount > 0) (count.toDouble() / eligibleCount.toDouble()) * 100.0 else 0.0
            CumulativeThresholdRow(
                thresholdHours = h,
                label = "At least $h hours",
                dayCount = count,
                percentageOfEligible = pct
            )
        }

        val stats = computeDescriptiveStats(validEntries.map { it.second.toDouble() })
        return DurationDistributionResult(
            eligibleDaysCount = eligibleCount,
            activeDaysCount = activeDays,
            confirmedZeroDaysCount = confirmedZeroCount,
            missingDaysCount = missingDaysCount,
            totalScreenOnMs = totalMs,
            averagePerEligibleDayMs = stats.mean,
            medianDailyMs = stats.median,
            highestDayDate = highest?.first,
            highestDayMs = highest?.second,
            lowestDayDate = if (eligibleCount >= 2) lowest?.first else highest?.first,
            lowestDayMs = if (eligibleCount >= 2) lowest?.second else highest?.second,
            stats = stats,
            bands = bands,
            cumulativeThresholds = cumulative,
            invalidOver24hDates = invalidOver24h
        )
    }

    /**
     * Classifies a single app's daily foreground duration (ms) into 12 mutually exclusive
     * 1-hour bands (1h to 12h):
     * - Band 0: [0, 1h]
     * - Band 1: (1h, 2h]
     * ...
     * - Band 11: (11h, 12h]
     * Returns -1 if negative or > 12h.
     */
    fun classifyAppDurationBandIndex1h(durationMs: Long): Int {
        if (durationMs < 0L || durationMs > 12L * ONE_HOUR_MS) return -1
        if (durationMs <= ONE_HOUR_MS) return 0
        val idx = ((durationMs - 1L) / ONE_HOUR_MS).toInt()
        return idx.coerceIn(0, 11)
    }

    /**
     * Computes 12 mutually exclusive 1-hour daily duration categories (0–1h .. Above 11–12h)
     * and cumulative usage thresholds (At least 1 hour .. At least 12 hours) for a single app.
     */
    fun computeAppDurationDistribution1h(
        activeDailyRecords: List<Pair<String, Long>> // (localDate, foregroundMs)
    ): AppDurationDistribution1hResult {
        val uniqueByDate = LinkedHashMap<String, Long>()
        for ((date, ms) in activeDailyRecords) {
            if (ms > 0L) {
                uniqueByDate[date] = ms
            }
        }
        val validEntries = uniqueByDate.entries
            .filter { it.value in 1L..ONE_DAY_MS }
            .map { it.key to it.value }

        val bandCounts = IntArray(12)
        val bandSums = LongArray(12)
        val over12hDates = mutableListOf<String>()

        for ((date, ms) in validEntries) {
            val band = classifyAppDurationBandIndex1h(ms)
            if (band in 0..11) {
                bandCounts[band]++
                bandSums[band] += ms
            } else if (ms > 12L * ONE_HOUR_MS) {
                over12hDates.add(date)
            }
        }

        val totalActiveDays = validEntries.size
        val bands = (0 until 12).map { i ->
            val count = bandCounts[i]
            val avgMs = if (count > 0) (bandSums[i].toDouble() / count.toDouble()).roundToLong() else 0L
            val pct = if (totalActiveDays > 0) (count.toDouble() / totalActiveDays.toDouble()) * 100.0 else 0.0
            DurationBandRow(
                bandIndex = i,
                label = APP_DURATION_BAND_LABELS_1H[i],
                lowerBoundMs = i * ONE_HOUR_MS,
                upperBoundMs = (i + 1) * ONE_HOUR_MS,
                dayCount = count,
                averageDurationMs = avgMs,
                percentageOfEligible = pct
            )
        }

        val cumulative = APP_CUMULATIVE_THRESHOLD_HOURS_1H.map { h ->
            val thresholdMs = h * ONE_HOUR_MS
            val count = validEntries.count { it.second >= thresholdMs }
            val pct = if (totalActiveDays > 0) (count.toDouble() / totalActiveDays.toDouble()) * 100.0 else 0.0
            CumulativeThresholdRow(
                thresholdHours = h,
                label = if (h == 1) "At least 1 hour" else "At least $h hours",
                dayCount = count,
                percentageOfEligible = pct
            )
        }

        return AppDurationDistribution1hResult(
            activeDaysCount = totalActiveDays,
            bands = bands,
            cumulativeThresholds = cumulative,
            over12hDates = over12hDates
        )
    }

    /**
     * Computes historical weekday deviation, leave-one-out Z-score, and IQR outlier fences.
     * Caller MUST pass historical same-weekday values strictly excluding the target week's observation.
     */
    fun computeWeekdayDeviation(
        actualMs: Long,
        historicalSameWeekdayExcludingTargetMs: List<Long>
    ): WeekdayDeviationResult {
        val baseline = historicalSameWeekdayExcludingTargetMs.map { it.toDouble() }
        val stats = computeDescriptiveStats(baseline)
        val mean = stats.mean
        val sd = stats.sampleStdDev
        val delta = mean?.let { actualMs.toDouble() - it }
        val z = if (stats.sampleCount >= MIN_SAMPLES_FOR_ZSCORE && mean != null && sd != null && sd > 0.0) {
            (actualMs.toDouble() - mean) / sd
        } else null

        val lowerFence: Double?
        val upperFence: Double?
        val flag: UnusualUsageFlag
        if (stats.sampleCount >= MIN_SAMPLES_FOR_IQR_FENCE && stats.q1 != null && stats.q3 != null && stats.iqr != null) {
            lowerFence = (stats.q1 - 1.5 * stats.iqr).coerceAtLeast(0.0)
            upperFence = stats.q3 + 1.5 * stats.iqr
            flag = when {
                actualMs.toDouble() > upperFence -> UnusualUsageFlag.UNUSUALLY_HIGH
                actualMs.toDouble() < lowerFence -> UnusualUsageFlag.UNUSUALLY_LOW
                else -> UnusualUsageFlag.NORMAL
            }
        } else {
            lowerFence = null
            upperFence = null
            flag = UnusualUsageFlag.INSUFFICIENT
        }

        return WeekdayDeviationResult(
            actualMs = actualMs,
            historicalMeanMs = mean,
            historicalMedianMs = stats.median,
            historicalStdDevMs = sd,
            historicalSampleCount = stats.sampleCount,
            deltaMs = delta,
            zScore = z,
            lowerFenceMs = lowerFence,
            upperFenceMs = upperFence,
            unusualFlag = flag
        )
    }

    /**
     * Ordinary Least Squares linear regression y_t = a + b*t over chronological complete weeks.
     * Uses weekly average daily usage (ms/day). Never interpolates missing weeks.
     * Requires at least [MIN_WEEKS_FOR_LINEAR_TREND] (6) complete weeks.
     */
    fun computeLinearTrend(chronologicalCompleteWeekAvgDailyMs: List<Pair<Int, Double>>): LinearTrendResult {
        val valid = chronologicalCompleteWeekAvgDailyMs.filter { it.second.isFinite() }
        val n = valid.size
        if (n < MIN_WEEKS_FOR_LINEAR_TREND) {
            return LinearTrendResult(
                completeWeeksUsed = n,
                slopePerWeek = null,
                intercept = null,
                rSquared = null,
                direction = TrendDirection.INSUFFICIENT,
                isWeakTrend = true,
                cautionNote = "At least $MIN_WEEKS_FOR_LINEAR_TREND complete weeks are recommended before displaying a linear trend ($n available)."
            )
        }

        val meanX = valid.map { it.first.toDouble() }.average()
        val meanY = valid.map { it.second }.average()
        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for ((t, y) in valid) {
            val dx = t.toDouble() - meanX
            val dy = y - meanY
            sxx += dx * dx
            sxy += dx * dy
            syy += dy * dy
        }
        if (sxx <= 0.0) {
            return LinearTrendResult(
                completeWeeksUsed = n,
                slopePerWeek = 0.0,
                intercept = meanY,
                rSquared = 0.0,
                direction = TrendDirection.STABLE,
                isWeakTrend = true,
                cautionNote = "Unable to fit linear slope across identical week indices."
            )
        }
        val slope = sxy / sxx
        val intercept = meanY - slope * meanX
        val rSquared = if (syy > 0.0) ((sxy * sxy) / (sxx * syy)).coerceIn(0.0, 1.0) else 0.0

        // Treat slope within +/- 2 min/day/week as little linear change
        val slopeMinPerDayPerWeek = slope / 60_000.0
        val direction = when {
            abs(slopeMinPerDayPerWeek) < 2.0 -> TrendDirection.STABLE
            slope > 0.0 -> TrendDirection.INCREASING
            else -> TrendDirection.DECREASING
        }
        val isWeak = rSquared < 0.25 || direction == TrendDirection.STABLE
        val caution = when {
            rSquared < 0.25 -> "Weak linear fit (R² = ${"%.2f".format(rSquared)}): week-to-week variation explains most changes rather than a steady trend."
            n < 10 -> "Based on $n complete weeks; interpret trend direction cautiously until more weeks accrue."
            else -> null
        }

        return LinearTrendResult(
            completeWeeksUsed = n,
            slopePerWeek = slope,
            intercept = intercept,
            rSquared = rSquared,
            direction = direction,
            isWeakTrend = isWeak,
            cautionNote = caution
        )
    }

    /**
     * Chronological 4w, 8w, and 12w moving averages over weekly average daily screen-on time.
     * Uses complete weeks by default; never fabricates missing weeks.
     */
    fun computeMovingAverages(
        chronologicalWeeks: List<MovingAveragePoint>
    ): List<MovingAveragePoint> {
        if (chronologicalWeeks.isEmpty()) return emptyList()
        return chronologicalWeeks.mapIndexed { idx, pt ->
            fun trailingAvg(window: Int): Pair<Double?, Int> {
                val start = (idx - window + 1).coerceAtLeast(0)
                val slice = chronologicalWeeks.subList(start, idx + 1)
                    .filter { it.isCompleteWeek && it.actualAvgDailyMs != null }
                if (slice.size < 2) return null to slice.size
                val avg = slice.map { it.actualAvgDailyMs!! }.average()
                return avg to slice.size
            }
            val (ma4, c4) = trailingAvg(4)
            val (ma8, c8) = trailingAvg(8)
            val (ma12, c12) = trailingAvg(12)
            pt.copy(
                ma4Ms = if (c4 >= 2) ma4 else null,
                ma8Ms = if (c8 >= 4) ma8 else null,
                ma12Ms = if (c12 >= 6) ma12 else null,
                ma4WeeksUsed = c4,
                ma8WeeksUsed = c8,
                ma12WeeksUsed = c12
            )
        }
    }
}
