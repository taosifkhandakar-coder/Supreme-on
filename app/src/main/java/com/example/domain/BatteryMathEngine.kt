package com.example.domain

import com.example.data.db.BatteryHealthRecordEntity
import com.example.data.db.BatterySessionEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.SessionTypes
import kotlin.math.abs

data class ScreenOffBatteryDelta(
    val dischargeMah: Double?,
    val quality: String,
    val note: String
)

data class CapacityEvaluation(
    val eligible: Boolean,
    val estimatedCapacityMah: Double?,
    val deltaMah: Double?,
    val deltaPct: Int,
    val reason: String
)

data class CapacityEstimateSummary(
    val estimatedCapacityMah: Double?,
    val healthPercent: Double?,
    val acceptedSessions: Int,
    val periodLabel: String,
    val quality: String,
    val confidenceStatus: String
)

data class CompressedSamplePoint(
    val relSec: Long,
    val pct: Int,
    val currentMa: Double,
    val powerW: Double,
    val voltageV: Double,
    val tempC: Double,
    val screenOn: Boolean
)

data class ChargingPowerBreakdown(
    val screenOnMinW: Double?,
    val screenOnAvgW: Double?,
    val screenOnMaxW: Double?,
    val screenOffMinW: Double?,
    val screenOffAvgW: Double?,
    val screenOffMaxW: Double?,
    val overallMinW: Double?,
    val overallAvgW: Double?,
    val overallMaxW: Double?,
    val plateauExcludedMs: Long,
    val plateauUncertain: Boolean,
    val activeEnergyJ: Double? = null,
    val activeCurrentMa: Double? = null,
    val activeCoveredMs: Long = 0L,
    val avgTempC: Double? = null,
    val screenOnMah: Double? = null,
    val screenOffMah: Double? = null,
    val screenOnEnergyJ: Double? = null,
    val screenOffEnergyJ: Double? = null,
    val screenOnCoveredMs: Long = 0L,
    val screenOffCoveredMs: Long = 0L,
    val screenOnRateMahPerHr: Double? = null,
    val screenOffRateMahPerHr: Double? = null,
    val minTempC: Double? = null,
    val maxTempC: Double? = null,
    val minVoltageV: Double? = null,
    val maxVoltageV: Double? = null,
    val peakCurrentMa: Double? = null
)

object BatteryMathEngine {
    const val SESSION_CONTINUATION_GAP_MS = 120_000L // 2 minutes
    const val MAX_VALID_INTEGRATION_GAP_MS = 120_000L
    const val MIN_CAPACITY_DELTA_PCT = 20
    const val MIN_PLAUSIBLE_CAPACITY_MAH = 500.0
    const val MAX_PLAUSIBLE_CAPACITY_MAH = 25_000.0

    /** Power (W) = Voltage (V) * Current (A). */
    fun computePowerWatts(voltageMv: Int?, currentMicroAmps: Long?): Double? {
        if (voltageMv == null || voltageMv <= 0 || currentMicroAmps == null) return null
        val voltageV = voltageMv / 1000.0
        val currentA = abs(currentMicroAmps) / 1_000_000.0
        return voltageV * currentA
    }

    /** Trapezoidal integration of power (W) over delta time (s), excluding unobserved gaps. */
    fun integrateEnergyJoules(
        p1Watts: Double?,
        p2Watts: Double?,
        deltaMs: Long,
        maxValidGapMs: Long = MAX_VALID_INTEGRATION_GAP_MS
    ): Double? {
        if (p1Watts == null || p2Watts == null || deltaMs <= 0L || deltaMs > maxValidGapMs) return null
        val dtSeconds = deltaMs / 1000.0
        return 0.5 * (abs(p1Watts) + abs(p2Watts)) * dtSeconds
    }

    /** Remaining Energy (J) = Remaining Battery Charge (mAh) * Voltage (V) * 3.6. */
    fun computeRemainingEnergyJoules(remainingMah: Double?, voltageV: Double?): Double? {
        if (remainingMah == null || remainingMah <= 0.0 || voltageV == null || voltageV <= 0.0) {
            return null
        }
        return remainingMah * voltageV * 3.6
    }

    /** Remaining Time (ms) = (Remaining Energy (J) / Average Power (W)) * 1000. */
    fun estimateRemainingRuntimeMs(
        remainingMah: Double?,
        voltageV: Double?,
        averagePowerWatts: Double?
    ): Long? {
        if (averagePowerWatts == null || averagePowerWatts <= 0.05) return null
        val energyJ = computeRemainingEnergyJoules(remainingMah, voltageV) ?: return null
        val seconds = energyJ / averagePowerWatts
        if (seconds.isNaN() || seconds.isInfinite() || seconds <= 0.0) return null
        // Cap absurd estimates at 14 days
        return (seconds.coerceAtMost(14.0 * 86400.0) * 1000.0).toLong()
    }

    /** Average Current (mA) = Total Attributed mAh / Total On-Battery Foreground Time (hours). */
    fun computeAverageCurrentMa(totalMah: Double?, onBatteryMs: Long): Double? {
        if (totalMah == null || onBatteryMs < 1000L) return null
        val hours = onBatteryMs / 3_600_000.0
        return if (hours > 0.0) totalMah / hours else null
    }

    /** Average Power (W) = Total Attributed Energy (J) / Total On-Battery Foreground Time (seconds). */
    fun computeAveragePowerWatts(totalEnergyJ: Double?, onBatteryMs: Long): Double? {
        if (totalEnergyJ == null || onBatteryMs < 1000L) return null
        val seconds = onBatteryMs / 1000.0
        return if (seconds > 0.0) totalEnergyJ / seconds else null
    }

    /**
     * Screen-off whole-device discharge from remaining charge boundary readings.
     * Formula: Remaining Charge Before Screen-Off (mAh) - Remaining Charge After Screen-On (mAh)
     */
    fun computeScreenOffBoundaryDischarge(
        startChargeUah: Long?,
        endChargeUah: Long?,
        startLevelPct: Int?,
        endLevelPct: Int?,
        hadChargingInterruption: Boolean
    ): ScreenOffBatteryDelta {
        if (hadChargingInterruption) {
            return ScreenOffBatteryDelta(
                dischargeMah = null,
                quality = MeasurementQuality.PARTIAL,
                note = "Charging occurred during screen-off interval"
            )
        }
        if (startChargeUah == null || endChargeUah == null || startChargeUah <= 0L || endChargeUah <= 0L) {
            return ScreenOffBatteryDelta(
                dischargeMah = null,
                quality = MeasurementQuality.UNAVAILABLE,
                note = "Charge counter boundary unavailable"
            )
        }
        val deltaMah = (startChargeUah - endChargeUah) / 1000.0
        if (deltaMah < -5.0) {
            return ScreenOffBatteryDelta(
                dischargeMah = null,
                quality = MeasurementQuality.UNAVAILABLE,
                note = "Inconsistent charge counter increase without charging"
            )
        }
        if (startLevelPct != null && endLevelPct != null && endLevelPct > startLevelPct + 1) {
            return ScreenOffBatteryDelta(
                dischargeMah = null,
                quality = MeasurementQuality.PARTIAL,
                note = "Battery percentage increased unexpectedly"
            )
        }
        return ScreenOffBatteryDelta(
            dischargeMah = deltaMah.coerceAtLeast(0.0),
            quality = MeasurementQuality.MEASURED,
            note = "Calculated from screen-off/on charge-counter boundaries"
        )
    }

    /**
     * Evaluates whether a charging/discharging session is eligible for battery capacity estimation.
     * Strict rule: absolute change >= 20 percentage points, valid start/end mAh, consistent direction.
     */
    fun evaluateSessionCapacity(
        isCharging: Boolean,
        initialPct: Int,
        finalPct: Int,
        initialChargeMah: Double?,
        finalChargeMah: Double?
    ): CapacityEvaluation {
        if (initialPct !in 0..100 || finalPct !in 0..100) {
            return CapacityEvaluation(false, null, null, 0, "Invalid battery percentage bounds")
        }
        if (initialChargeMah == null || finalChargeMah == null || initialChargeMah <= 0.0 || finalChargeMah <= 0.0) {
            return CapacityEvaluation(false, null, null, abs(finalPct - initialPct), "Missing charge-counter endpoints")
        }
        val signedPctDelta = finalPct - initialPct
        val signedMahDelta = finalChargeMah - initialChargeMah
        val absPct = abs(signedPctDelta)
        val absMah = abs(signedMahDelta)

        if (absPct < MIN_CAPACITY_DELTA_PCT) {
            return CapacityEvaluation(
                false,
                null,
                absMah,
                absPct,
                "Percentage change ($absPct pp) is below the 20 pp threshold"
            )
        }
        if (isCharging && (signedPctDelta <= 0 || signedMahDelta <= 0.0)) {
            return CapacityEvaluation(false, null, absMah, absPct, "Inconsistent charging direction")
        }
        if (!isCharging && (signedPctDelta >= 0 || signedMahDelta >= 0.0)) {
            return CapacityEvaluation(false, null, absMah, absPct, "Inconsistent discharging direction")
        }

        val estimated = (absMah / absPct.toDouble()) * 100.0
        if (estimated < MIN_PLAUSIBLE_CAPACITY_MAH || estimated > MAX_PLAUSIBLE_CAPACITY_MAH) {
            return CapacityEvaluation(
                false,
                null,
                absMah,
                absPct,
                "Estimated capacity (${estimated.toInt()} mAh) outside plausible physical bounds"
            )
        }
        return CapacityEvaluation(
            eligible = true,
            estimatedCapacityMah = estimated,
            deltaMah = absMah,
            deltaPct = absPct,
            reason = "Valid (${absPct} pp change)"
        )
    }

    /**
     * Computes statistically validated capacity summary (IQR outlier filtering) and health % vs design capacity.
     */
    fun summarizeCapacityEstimate(
        records: List<BatteryHealthRecordEntity>,
        designCapacityMah: Double,
        periodLabel: String
    ): CapacityEstimateSummary {
        val rawValues = records.filter { !it.isOutlier && it.estimatedCapacityMah > 0.0 }
            .map { it.estimatedCapacityMah }
            .sorted()
        if (rawValues.isEmpty()) {
            return CapacityEstimateSummary(
                estimatedCapacityMah = null,
                healthPercent = null,
                acceptedSessions = 0,
                periodLabel = periodLabel,
                quality = MeasurementQuality.UNAVAILABLE,
                confidenceStatus = "Insufficient eligible sessions (need >= 20 pp sessions)"
            )
        }

        val filtered = if (rawValues.size >= 4) {
            val q1 = rawValues[rawValues.size / 4]
            val q3 = rawValues[(rawValues.size * 3) / 4]
            val iqr = (q3 - q1).coerceAtLeast(150.0)
            val low = q1 - 1.5 * iqr
            val high = q3 + 1.5 * iqr
            rawValues.filter { it in low..high }.ifEmpty { rawValues }
        } else {
            rawValues
        }

        val meanCapacity = filtered.average()
        val healthPct = if (designCapacityMah > 0.0) (meanCapacity / designCapacityMah) * 100.0 else null
        val (quality, confidence) = when {
            filtered.size >= 20 -> MeasurementQuality.MEASURED to "High confidence (${filtered.size} sessions)"
            filtered.size >= 5 -> MeasurementQuality.ESTIMATED to "Moderate confidence (${filtered.size} sessions)"
            else -> MeasurementQuality.PARTIAL to "Low confidence (${filtered.size} session${if (filtered.size == 1) "" else "s"})"
        }

        return CapacityEstimateSummary(
            estimatedCapacityMah = meanCapacity,
            healthPercent = healthPct,
            acceptedSessions = filtered.size,
            periodLabel = periodLabel,
            quality = quality,
            confidenceStatus = confidence
        )
    }

    /**
     * Computes screen-on / screen-off min, avg, max power and time-weighted averages for a session.
     * For charging sessions, detects and excludes charging plateau time when:
     * - Battery reaches 100% and charging current/power drops to idle/trickle while still plugged in, OR
     * - Battery stops charging at a safety protection limit (>= 75%, e.g., 80%, 85%, 90%) and stays
     *   flat at low/zero power while still plugged in.
     * Excluded plateau intervals are omitted from all averages, active energy, and min/max power.
     */
    fun computeSessionPowerBreakdown(
        samples: List<RawBatterySampleEntity>,
        isCharging: Boolean
    ): ChargingPowerBreakdown {
        if (samples.isEmpty()) {
            return ChargingPowerBreakdown(
                null, null, null, null, null, null, null, null, null, 0L, isCharging
            )
        }
        val sorted = if (samples.size > 1) samples.sortedBy { it.timestamp } else samples
        val validTemps = sorted.mapNotNull { it.tempTenthsC?.div(10.0) }
        val avgTempC = if (validTemps.isNotEmpty()) validTemps.average() else null

        val nonNullPowers = sorted.mapNotNull { it.powerWatts?.takeIf { p -> p >= 0.0 } }
        if (nonNullPowers.isEmpty()) {
            return ChargingPowerBreakdown(
                null, null, null, null, null, null, null, null, null,
                plateauExcludedMs = 0L,
                plateauUncertain = isCharging,
                avgTempC = avgTempC
            )
        }

        val peakPowerW = nonNullPowers.maxOrNull() ?: 0.0
        val isPlateau = BooleanArray(sorted.size)
        var plateauExcludedMs = 0L
        var plateauUncertain = false

        if (isCharging) {
            val idleThresholdW = if (peakPowerW >= 1.5) {
                maxOf(0.9, peakPowerW * 0.16).coerceAtMost(2.5)
            } else {
                0.9
            }

            fun isLowPower(s: RawBatterySampleEntity): Boolean {
                val p = s.powerWatts
                return (p != null && p >= 0.0 && p <= idleThresholdW) ||
                    (p == null && s.currentMicroAmps == 0L)
            }

            // 1. Mark 100% full idle/trickle samples immediately
            for (i in sorted.indices) {
                val s = sorted[i]
                if (s.levelPct >= 100 && isLowPower(s)) {
                    isPlateau[i] = true
                }
            }

            // 2. Detect battery-safety charge-limit plateaus (>= 75%, e.g., 80% / 85% / 90%)
            var i = 0
            while (i < sorted.size) {
                val s = sorted[i]
                if (isPlateau[i] || s.levelPct < 75 || !isLowPower(s)) {
                    i++
                    continue
                }

                val basePct = s.levelPct
                var endIdx = i
                while (endIdx + 1 < sorted.size) {
                    val next = sorted[endIdx + 1]
                    if (next.levelPct in (basePct - 1)..(basePct + 1) && isLowPower(next)) {
                        endIdx++
                    } else {
                        break
                    }
                }

                val runDurationMs = (sorted[endIdx].timestamp - sorted[i].timestamp).coerceAtLeast(0L)
                val reachesEndOfSession = (endIdx == sorted.lastIndex)
                val startUah = sorted[i].chargeCounterUah
                val endUah = sorted[endIdx].chargeCounterUah
                val gainedMah = if (startUah != null && endUah != null) (endUah - startUah) / 1000.0 else 0.0
                val lastPower = sorted[endIdx].powerWatts ?: 0.0

                val isFinalZeroDrop = reachesEndOfSession &&
                    sorted.size >= 2 &&
                    peakPowerW >= 1.5 &&
                    lastPower <= 0.35 &&
                    gainedMah < 15.0

                val isEndSafetyPlateau = reachesEndOfSession &&
                    gainedMah < 15.0 &&
                    ((endIdx > i && runDurationMs >= 15_000L) ||
                        (lastPower <= 0.5 && endIdx >= i && peakPowerW >= 1.5))

                val isMidSessionPause = !reachesEndOfSession &&
                    runDurationMs >= 180_000L &&
                    gainedMah < 15.0 &&
                    ((sorted[i].powerWatts ?: 0.0) <= maxOf(0.5, peakPowerW * 0.10))

                if (isFinalZeroDrop || isEndSafetyPlateau || isMidSessionPause) {
                    for (k in i..endIdx) {
                        isPlateau[k] = true
                    }
                }
                i = endIdx + 1
            }

            for (idx in 1 until sorted.size) {
                if (isPlateau[idx] && isPlateau[idx - 1]) {
                    val dt = (sorted[idx].timestamp - sorted[idx - 1].timestamp)
                        .coerceIn(0L, MAX_VALID_INTEGRATION_GAP_MS)
                    plateauExcludedMs += dt
                }
            }
            if (sorted.size < 2) {
                plateauUncertain = true
            }
        }

        val onPowers = mutableListOf<Double>()
        val offPowers = mutableListOf<Double>()
        val allPowers = mutableListOf<Double>()
        for (idx in sorted.indices) {
            if (isPlateau[idx]) continue
            val s = sorted[idx]
            val p = s.powerWatts?.takeIf { it >= 0.0 } ?: continue
            allPowers.add(p)
            if (s.isScreenOn) onPowers.add(p) else offPowers.add(p)
        }

        val validVoltages = sorted.mapNotNull { it.voltageMv?.takeIf { v -> v > 0 }?.div(1000.0) }
        val nonPlateauCurrents = mutableListOf<Double>()

        // Integrate time-weighted active energy & current strictly over non-plateau consecutive intervals
        var activeEnergyJ = 0.0
        var activeCoveredMs = 0L
        var screenOnEnergyJ = 0.0
        var screenOnCoveredMs = 0L
        var screenOffEnergyJ = 0.0
        var screenOffCoveredMs = 0L
        var currentMahIntegrated = 0.0
        var currentCoveredMs = 0L
        var screenOnCurrentMah = 0.0
        var screenOnCurrentMs = 0L
        var screenOffCurrentMah = 0.0
        var screenOffCurrentMs = 0L

        for (idx in sorted.indices) {
            if (isPlateau[idx]) continue
            sorted[idx].currentMicroAmps?.let { nonPlateauCurrents.add(abs(it) / 1000.0) }
        }

        for (idx in 1 until sorted.size) {
            if (isPlateau[idx] || isPlateau[idx - 1]) continue
            val prev = sorted[idx - 1]
            val cur = sorted[idx]
            val dt = cur.timestamp - prev.timestamp
            if (dt <= 0L || dt > MAX_VALID_INTEGRATION_GAP_MS) continue

            val p1 = prev.powerWatts?.takeIf { it >= 0.0 }
            val p2 = cur.powerWatts?.takeIf { it >= 0.0 }
            var intervalEnergyJ: Double? = null
            if (p1 != null && p2 != null) {
                val eJ = 0.5 * (p1 + p2) * (dt / 1000.0)
                intervalEnergyJ = eJ
                activeEnergyJ += eJ
                activeCoveredMs += dt
                if (prev.isScreenOn) {
                    screenOnEnergyJ += eJ
                    screenOnCoveredMs += dt
                } else {
                    screenOffEnergyJ += eJ
                    screenOffCoveredMs += dt
                }
            }

            val i1 = prev.currentMicroAmps?.let { abs(it) / 1000.0 }
            val i2 = cur.currentMicroAmps?.let { abs(it) / 1000.0 }
            val stepMah = when {
                i1 != null && i2 != null -> 0.5 * (i1 + i2) * (dt / 3_600_000.0)
                intervalEnergyJ != null -> {
                    val avgV = listOfNotNull(
                        prev.voltageMv?.takeIf { it > 0 }?.div(1000.0),
                        cur.voltageMv?.takeIf { it > 0 }?.div(1000.0)
                    ).takeIf { it.isNotEmpty() }?.average()
                    if (avgV != null && avgV > 0.0) intervalEnergyJ / (avgV * 3.6) else null
                }
                else -> null
            }
            if (stepMah != null) {
                currentMahIntegrated += stepMah
                currentCoveredMs += dt
                if (prev.isScreenOn) {
                    screenOnCurrentMah += stepMah
                    screenOnCurrentMs += dt
                } else {
                    screenOffCurrentMah += stepMah
                    screenOffCurrentMs += dt
                }
            }
        }

        val overallAvgW = when {
            activeCoveredMs > 0L -> activeEnergyJ / (activeCoveredMs / 1000.0)
            allPowers.isNotEmpty() -> allPowers.average()
            else -> null
        }
        val screenOnAvgW = when {
            screenOnCoveredMs > 0L -> screenOnEnergyJ / (screenOnCoveredMs / 1000.0)
            onPowers.isNotEmpty() -> onPowers.average()
            else -> null
        }
        val screenOffAvgW = when {
            screenOffCoveredMs > 0L -> screenOffEnergyJ / (screenOffCoveredMs / 1000.0)
            offPowers.isNotEmpty() -> offPowers.average()
            else -> null
        }
        val activeCurrentMa = if (currentCoveredMs >= 1000L) {
            currentMahIntegrated / (currentCoveredMs / 3_600_000.0)
        } else null
        val screenOnRateMahPerHr = if (screenOnCurrentMs >= 1000L) {
            screenOnCurrentMah / (screenOnCurrentMs / 3_600_000.0)
        } else null
        val screenOffRateMahPerHr = if (screenOffCurrentMs >= 1000L) {
            screenOffCurrentMah / (screenOffCurrentMs / 3_600_000.0)
        } else null

        return ChargingPowerBreakdown(
            screenOnMinW = onPowers.minOrNull(),
            screenOnAvgW = screenOnAvgW,
            screenOnMaxW = onPowers.maxOrNull(),
            screenOffMinW = offPowers.minOrNull(),
            screenOffAvgW = screenOffAvgW,
            screenOffMaxW = offPowers.maxOrNull(),
            overallMinW = allPowers.minOrNull(),
            overallAvgW = overallAvgW,
            overallMaxW = allPowers.maxOrNull(),
            plateauExcludedMs = plateauExcludedMs,
            plateauUncertain = plateauUncertain,
            activeEnergyJ = if (activeCoveredMs > 0L) activeEnergyJ else null,
            activeCurrentMa = activeCurrentMa,
            activeCoveredMs = activeCoveredMs,
            avgTempC = avgTempC,
            screenOnMah = if (screenOnCurrentMs > 0L) screenOnCurrentMah else null,
            screenOffMah = if (screenOffCurrentMs > 0L) screenOffCurrentMah else null,
            screenOnEnergyJ = if (screenOnCoveredMs > 0L) screenOnEnergyJ else null,
            screenOffEnergyJ = if (screenOffCoveredMs > 0L) screenOffEnergyJ else null,
            screenOnCoveredMs = screenOnCoveredMs,
            screenOffCoveredMs = screenOffCoveredMs,
            screenOnRateMahPerHr = screenOnRateMahPerHr,
            screenOffRateMahPerHr = screenOffRateMahPerHr,
            minTempC = validTemps.minOrNull(),
            maxTempC = validTemps.maxOrNull(),
            minVoltageV = validVoltages.minOrNull(),
            maxVoltageV = validVoltages.maxOrNull(),
            peakCurrentMa = nonPlateauCurrents.maxOrNull()
        )
    }

    /**
     * Downsamples raw high-frequency battery samples into a compact permanent string profile
     * (max 120 points) so historical session charts stay fully functional after 24h raw cleanup.
     * Format per point: relSec,pct,currentMa,powerW,voltageV,tempC,screenOn(1|0) separated by ';'
     */
    fun compressSessionProfile(samples: List<RawBatterySampleEntity>, maxPoints: Int = 120): String {
        if (samples.isEmpty()) return ""
        val startMs = samples.first().timestamp
        val step = maxOf(1, samples.size / maxPoints)
        val picked = mutableListOf<RawBatterySampleEntity>()
        var idx = 0
        while (idx < samples.size) {
            picked.add(samples[idx])
            idx += step
        }
        if (picked.last().timestamp != samples.last().timestamp) {
            picked.add(samples.last())
        }
        return picked.joinToString(";") { s ->
            val relSec = ((s.timestamp - startMs) / 1000L).coerceAtLeast(0L)
            val ma = (s.currentMicroAmps ?: 0L) / 1000.0
            val pw = s.powerWatts ?: 0.0
            val vv = (s.voltageMv ?: 0) / 1000.0
            val tc = (s.tempTenthsC ?: 0) / 10.0
            val scr = if (s.isScreenOn) 1 else 0
            "$relSec,${s.levelPct},${"%.1f".format(ma)},${"%.2f".format(pw)},${"%.3f".format(vv)},${"%.1f".format(tc)},$scr"
        }
    }

    fun decompressSessionProfile(compressed: String): List<CompressedSamplePoint> {
        if (compressed.isBlank()) return emptyList()
        return compressed.split(";").mapNotNull { token ->
            val p = token.split(",")
            if (p.size < 7) return@mapNotNull null
            try {
                CompressedSamplePoint(
                    relSec = p[0].toLong(),
                    pct = p[1].toInt(),
                    currentMa = p[2].toDouble(),
                    powerW = p[3].toDouble(),
                    voltageV = p[4].toDouble(),
                    tempC = p[5].toDouble(),
                    screenOn = p[6] == "1"
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    /**
     * Exact overlap-weighted rolling average power (W) over [nowMs - windowMs, nowMs].
     * Optionally filters to a specific foreground package (excluding background intervals).
     * Requires at least [minCoverageMs] of valid observed intervals in the window.
     */
    fun computeRollingPowerWatts(
        intervals: List<RollingEnergyInterval>,
        nowMs: Long,
        windowMs: Long,
        packageFilter: String? = null,
        dischargingOnly: Boolean = true,
        screenOnOnly: Boolean = false,
        minCoverageMs: Long = 10_000L
    ): Double? {
        if (intervals.isEmpty() || windowMs <= 0L) return null
        val windowStart = nowMs - windowMs
        var totalEnergyJ = 0.0
        var totalCoveredMs = 0L
        for (iv in intervals) {
            if (iv.endMs <= windowStart || iv.startMs >= nowMs) continue
            if (dischargingOnly && iv.isCharging) continue
            if (screenOnOnly && !iv.isScreenOn) continue
            if (packageFilter != null && iv.packageName != packageFilter) continue
            val fullDt = iv.endMs - iv.startMs
            if (fullDt <= 0L) continue
            val overlapStart = maxOf(iv.startMs, windowStart)
            val overlapEnd = minOf(iv.endMs, nowMs)
            val overlapDt = overlapEnd - overlapStart
            if (overlapDt <= 0L) continue
            val fraction = overlapDt.toDouble() / fullDt.toDouble()
            totalEnergyJ += iv.energyJoules * fraction
            totalCoveredMs += overlapDt
        }
        if (totalCoveredMs < minCoverageMs || totalEnergyJ <= 0.0) return null
        val avgW = totalEnergyJ / (totalCoveredMs / 1000.0)
        return if (avgW.isFinite() && avgW > 0.0) avgW else null
    }

    /**
     * Strict Mode 3 (Discharge Session Meter) remaining time evaluation enforcing all 8 conditions:
     * 1. Active discharging state (not charging)
     * 2. Fresh telemetry <= 30s old
     * 3. Valid remaining charge (> 0 mAh)
     * 4. Valid battery voltage (> 0 V)
     * 5. Valid discharge ledger coverage >= 120s
     * 6. At least 2 valid discharge intervals
     * 7. Positive finite average discharge power >= 0.05 W
     * 8. Finite positive remaining duration
     */
    fun evaluateDischargeSessionRemaining(
        isCharging: Boolean,
        hasActiveDischargeSession: Boolean,
        remainingMah: Double?,
        voltageV: Double?,
        lastTelemetryEpochMs: Long,
        nowMs: Long,
        ledger: DischargePowerLedger
    ): StrictPredictionResult {
        if (isCharging) return StrictPredictionResult(null, "Charging")
        if (!hasActiveDischargeSession) return StrictPredictionResult(null, "Waiting for discharge")
        if (lastTelemetryEpochMs <= 0L || (nowMs - lastTelemetryEpochMs) > 30_000L) {
            return StrictPredictionResult(null, "—")
        }
        if (remainingMah == null || remainingMah <= 0.0 || voltageV == null || voltageV <= 0.0) {
            return StrictPredictionResult(null, "—")
        }
        if (ledger.coveredMs < 120_000L || ledger.validIntervals < 2) {
            return StrictPredictionResult(null, "Learning")
        }
        val avgPowerW = ledger.avgPowerW
        if (avgPowerW == null || !avgPowerW.isFinite() || avgPowerW < 0.05) {
            return StrictPredictionResult(null, "Learning")
        }
        val remMs = estimateRemainingRuntimeMs(remainingMah, voltageV, avgPowerW)
            ?: return StrictPredictionResult(null, "—")
        return StrictPredictionResult(remMs, null)
    }

    /**
     * Strict whole-device screen-on remaining runtime evaluation for Floating Timer & Info Window.
     */
    fun evaluateScreenOnRemaining(
        isCharging: Boolean,
        remainingMah: Double?,
        voltageV: Double?,
        lastTelemetryEpochMs: Long,
        nowMs: Long,
        screenOnEnergyJ: Double,
        screenOnCoveredMs: Long,
        screenOnValidIntervals: Int
    ): StrictPredictionResult {
        if (isCharging) return StrictPredictionResult(null, "Charging")
        if (lastTelemetryEpochMs <= 0L || (nowMs - lastTelemetryEpochMs) > 30_000L) {
            return StrictPredictionResult(null, "—")
        }
        if (remainingMah == null || remainingMah <= 0.0 || voltageV == null || voltageV <= 0.0) {
            return StrictPredictionResult(null, "—")
        }
        if (screenOnCoveredMs < 120_000L || screenOnValidIntervals < 2 || screenOnEnergyJ <= 0.0) {
            return StrictPredictionResult(null, "Learning")
        }
        val avgPowerW = screenOnEnergyJ / (screenOnCoveredMs / 1000.0)
        if (!avgPowerW.isFinite() || avgPowerW < 0.05) {
            return StrictPredictionResult(null, "Learning")
        }
        val remMs = estimateRemainingRuntimeMs(remainingMah, voltageV, avgPowerW)
            ?: return StrictPredictionResult(null, "—")
        return StrictPredictionResult(remMs, null)
    }

    /**
     * Strict current-app remaining runtime evaluation (requires >= 60s attributed foreground time
     * and >= 2 valid samples for current app today, plus fresh telemetry & valid power >= 0.05 W).
     */
    fun evaluateCurrentAppRemaining(
        isCharging: Boolean,
        hasCurrentApp: Boolean,
        remainingMah: Double?,
        voltageV: Double?,
        lastTelemetryEpochMs: Long,
        nowMs: Long,
        appTodayEnergyJ: Double,
        appTodayAttributedMs: Long,
        appValidSamples: Int
    ): StrictPredictionResult {
        if (isCharging) return StrictPredictionResult(null, "Charging")
        if (!hasCurrentApp) return StrictPredictionResult(null, "—")
        if (lastTelemetryEpochMs <= 0L || (nowMs - lastTelemetryEpochMs) > 30_000L) {
            return StrictPredictionResult(null, "—")
        }
        if (remainingMah == null || remainingMah <= 0.0 || voltageV == null || voltageV <= 0.0) {
            return StrictPredictionResult(null, "—")
        }
        if (appTodayAttributedMs < 60_000L || appValidSamples < 2 || appTodayEnergyJ <= 0.0) {
            return StrictPredictionResult(null, "Learning")
        }
        val avgPowerW = appTodayEnergyJ / (appTodayAttributedMs / 1000.0)
        if (!avgPowerW.isFinite() || avgPowerW < 0.05) {
            return StrictPredictionResult(null, "Learning")
        }
        val remMs = estimateRemainingRuntimeMs(remainingMah, voltageV, avgPowerW)
            ?: return StrictPredictionResult(null, "—")
        return StrictPredictionResult(remMs, null)
    }

    /**
     * Strict Mode 4 (Normalized mAh Meter) remaining runtime evaluation using whole-device
     * screen-on energy strictly accumulated since Mode 4 activation (or midnight roll).
     */
    fun evaluateMode4NormalizedRemaining(
        isCharging: Boolean,
        remainingMah: Double?,
        voltageV: Double?,
        lastTelemetryEpochMs: Long,
        nowMs: Long,
        mode4ScreenOnEnergyJ: Double,
        mode4ScreenOnCoveredMs: Long,
        mode4ValidIntervals: Int
    ): StrictPredictionResult {
        if (isCharging) return StrictPredictionResult(null, "Charging")
        if (lastTelemetryEpochMs <= 0L || (nowMs - lastTelemetryEpochMs) > 30_000L) {
            return StrictPredictionResult(null, "—")
        }
        if (remainingMah == null || remainingMah <= 0.0 || voltageV == null || voltageV <= 0.0) {
            return StrictPredictionResult(null, "—")
        }
        if (mode4ScreenOnCoveredMs < 60_000L || mode4ValidIntervals < 2 || mode4ScreenOnEnergyJ <= 0.0) {
            return StrictPredictionResult(null, "Learning")
        }
        val avgPowerW = mode4ScreenOnEnergyJ / (mode4ScreenOnCoveredMs / 1000.0)
        if (!avgPowerW.isFinite() || avgPowerW < 0.05) {
            return StrictPredictionResult(null, "Learning")
        }
        val remMs = estimateRemainingRuntimeMs(remainingMah, voltageV, avgPowerW)
            ?: return StrictPredictionResult(null, "—")
        return StrictPredictionResult(remMs, null)
    }

    /**
     * Computes all-time foreground power-streak average (W) for an app by joining consecutive
     * foreground sessions separated by gaps < 10 minutes (600,000 ms), excluding background time.
     * Falls back to total all-time app energy / foreground duration when raw sessions are pruned.
     */
    fun computeForegroundPowerStreakAvgW(
        recentSessionsAsc: List<ForegroundSessionPowerSlice>,
        liveSessionStartMs: Long?,
        liveSessionEndMs: Long?,
        liveSessionEnergyJ: Double,
        liveSessionDurationMs: Long,
        fallbackAllTimeEnergyJ: Double,
        fallbackAllTimeOnBatteryMs: Long,
        maxJoinGapMs: Long = 600_000L
    ): Double? {
        val allSlices = mutableListOf<ForegroundSessionPowerSlice>()
        for (s in recentSessionsAsc) {
            if (s.durationMs > 0L && s.energyJ > 0.0) allSlices.add(s)
        }
        if (liveSessionStartMs != null && liveSessionEndMs != null &&
            liveSessionDurationMs > 0L && liveSessionEnergyJ > 0.0
        ) {
            allSlices.add(
                ForegroundSessionPowerSlice(
                    startMs = liveSessionStartMs,
                    endMs = liveSessionEndMs,
                    durationMs = liveSessionDurationMs,
                    energyJ = liveSessionEnergyJ
                )
            )
        }
        if (allSlices.isNotEmpty()) {
            allSlices.sortBy { it.startMs }
            // Walk backward from most recent slice to build the active continuous foreground streak
            var streakEnergyJ = allSlices.last().energyJ
            var streakDurationMs = allSlices.last().durationMs
            var prevStart = allSlices.last().startMs
            for (i in allSlices.size - 2 downTo 0) {
                val cur = allSlices[i]
                val gap = (prevStart - cur.endMs).coerceAtLeast(0L)
                if (gap < maxJoinGapMs) {
                    streakEnergyJ += cur.energyJ
                    streakDurationMs += cur.durationMs
                    prevStart = cur.startMs
                } else {
                    break
                }
            }
            if (streakDurationMs >= 10_000L && streakEnergyJ > 0.0) {
                val streakW = streakEnergyJ / (streakDurationMs / 1000.0)
                if (streakW.isFinite() && streakW >= 0.05) return streakW
            }
        }
        if (fallbackAllTimeOnBatteryMs >= 10_000L && fallbackAllTimeEnergyJ > 0.0) {
            val allTimeW = fallbackAllTimeEnergyJ / (fallbackAllTimeOnBatteryMs / 1000.0)
            if (allTimeW.isFinite() && allTimeW >= 0.05) return allTimeW
        }
        return null
    }

    /**
     * Improve 1: Statistical Remaining Screen-On Time + Screen-On Time at 100% Charge.
     * Uses IQR-trimmed historical completed discharging sessions' screen-on power blended with
     * today's measured whole-device screen-on power (when available).
     * Never fabricates data: returns null when neither historical nor today screen-on power exists.
     */
    fun computeStatisticalScreenOnEstimates(
        historicalSessionScreenOnPowerW: List<Double>,
        todayScreenOnPowerW: Double?,
        todayScreenOnCoveredMs: Long,
        remainingMah: Double?,
        batteryPct: Int?,
        estimatedFullCapacityMah: Double?,
        designCapacityMah: Double,
        currentVoltageV: Double?
    ): StatisticalScreenOnEstimate {
        val cleanHistory = historicalSessionScreenOnPowerW
            .filter { it.isFinite() && it in 0.15..25.0 }
            .sorted()

        val trimmedHistory = if (cleanHistory.size >= 4) {
            val q1 = cleanHistory[cleanHistory.size / 4]
            val q3 = cleanHistory[(cleanHistory.size * 3) / 4]
            val iqr = (q3 - q1).coerceAtLeast(0.25)
            val low = q1 - 1.5 * iqr
            val high = q3 + 1.5 * iqr
            cleanHistory.filter { it in low..high }.ifEmpty { cleanHistory }
        } else {
            cleanHistory
        }

        val histAvgW = if (trimmedHistory.isNotEmpty()) trimmedHistory.average() else null
        val validTodayW = todayScreenOnPowerW?.takeIf { it.isFinite() && it in 0.15..25.0 && todayScreenOnCoveredMs >= 60_000L }

        val (blendedPowerW, basisLabel, confidenceLabel) = when {
            histAvgW != null && validTodayW != null -> {
                // Weight today's power smoothly from 20% (at 1 min) up to 45% (at >= 60 min)
                val todayWeight = (0.20 + 0.25 * (todayScreenOnCoveredMs / 3_600_000.0).coerceIn(0.0, 1.0))
                val blended = histAvgW * (1.0 - todayWeight) + validTodayW * todayWeight
                val conf = if (trimmedHistory.size >= 5) "High confidence" else "Moderate confidence"
                Triple(
                    blended,
                    "Blended (${trimmedHistory.size} past sessions + today)",
                    conf
                )
            }
            histAvgW != null -> {
                val conf = if (trimmedHistory.size >= 5) "High confidence" else "Moderate confidence"
                Triple(
                    histAvgW,
                    "Historical (${trimmedHistory.size} discharging session${if (trimmedHistory.size == 1) "" else "s"})",
                    conf
                )
            }
            validTodayW != null -> {
                Triple(
                    validTodayW,
                    "Today's screen-on power",
                    if (todayScreenOnCoveredMs >= 600_000L) "Moderate confidence" else "Learning today"
                )
            }
            else -> Triple(null, "Collecting screen-on power data", "Insufficient data")
        }

        val fullCapMah = when {
            estimatedFullCapacityMah != null && estimatedFullCapacityMah in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH ->
                estimatedFullCapacityMah
            designCapacityMah in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH ->
                designCapacityMah
            else -> null
        }

        // Reference nominal voltage for 100% charge estimate (3.85V typical Li-ion nominal, or measured if valid)
        val liveV = currentVoltageV?.takeIf { it in 3.0..4.6 } ?: 3.85
        val nominalFullV = 3.85

        val effectiveRemainingMah = when {
            remainingMah != null && remainingMah > 0.0 -> remainingMah
            fullCapMah != null && batteryPct != null && batteryPct in 1..100 ->
                fullCapMah * (batteryPct / 100.0)
            else -> null
        }

        val remainingSotMs = if (blendedPowerW != null && effectiveRemainingMah != null) {
            estimateRemainingRuntimeMs(effectiveRemainingMah, liveV, blendedPowerW)
        } else null

        val fullChargeSotMs = if (blendedPowerW != null && fullCapMah != null) {
            estimateRemainingRuntimeMs(fullCapMah, nominalFullV, blendedPowerW)
        } else null

        return StatisticalScreenOnEstimate(
            statisticalScreenOnPowerW = blendedPowerW,
            remainingScreenOnMs = remainingSotMs,
            fullChargeScreenOnMs = fullChargeSotMs,
            sampleSessionCount = trimmedHistory.size,
            basisLabel = basisLabel,
            confidenceLabel = confidenceLabel,
            capacityBasisMah = fullCapMah,
            usesEstimatedCapacity = estimatedFullCapacityMah != null && estimatedFullCapacityMah in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH
        )
    }

    /**
     * Resolves Screen-On vs Screen-Off charge/discharge amounts, hourly rates (mAh/h & %/h),
     * and electrical extrema for any session (live or historical). Never fabricates missing data.
     */
    fun computeSessionScreenSplit(
        session: BatterySessionEntity,
        designCapacityMah: Double,
        estimatedCapacityMah: Double? = null
    ): SessionScreenSplitSummary {
        val isCharging = session.sessionType == SessionTypes.CHARGING
        val rawDurMs = session.durationMs.coerceAtLeast(0L)
        val activeDurMs = if (isCharging && session.activeDurationMs > 0L) {
            session.activeDurationMs.coerceAtLeast(0L)
        } else {
            rawDurMs
        }

        val rawOnMs = session.screenOnMs.coerceAtLeast(0L)
        val rawOffMs = session.screenOffMs.coerceAtLeast(0L)
        val excessPlateauMs = if (isCharging && (rawOnMs + rawOffMs) > activeDurMs) {
            (rawOnMs + rawOffMs - activeDurMs).coerceAtLeast(0L)
        } else 0L
        val offDeduction = minOf(rawOffMs, excessPlateauMs)
        val onDeduction = (excessPlateauMs - offDeduction).coerceAtMost(rawOnMs)
        val activeOnMs = (rawOnMs - onDeduction).coerceAtLeast(0L)
        val activeOffMs = (rawOffMs - offDeduction).coerceAtLeast(0L)

        val totalMah = session.deltaMah?.takeIf { it.isFinite() && it >= 0.0 }
        val profilePoints = decompressSessionProfile(session.compressedProfileJson)

        // Boundary-delta screen-off reservations and unavailable flags apply strictly to DISCHARGING sessions.
        // Charging sessions stay actively sampled while screen is off, so always derive their split from
        // measured samples / compressed profile / power weights (also repairing legacy corrupted sessions).
        val effectiveBoundaryOffMah = if (isCharging) null else session.boundaryScreenOffMah
        val effectiveOffUnavailable = if (isCharging) false else session.screenOffMahUnavailable

        // Derive Screen-On vs Screen-Off mAh proportions cleanly from stored fields, profile, or power weights
        val (resolvedOnMah, resolvedOffMah) = when {
            activeOnMs == 0L && activeOffMs == 0L -> null to null
            totalMah != null && totalMah <= 0.0 -> {
                (if (activeOnMs > 0L) 0.0 else null) to (if (activeOffMs > 0L) 0.0 else null)
            }
            // Explicit boundary screen-OFF unavailable (discharging only): keep OFF null and NEVER shift OFF drain into screen-ON.
            effectiveOffUnavailable -> {
                val safeOn = session.screenOnMah?.takeIf { it >= 0.0 }?.let { stored ->
                    if (totalMah != null) minOf(stored, totalMah) else stored
                }
                safeOn to null
            }
            // Explicit reserved boundary screen-OFF mAh (discharging only): preserve exact boundary delta & prevent double-counting.
            effectiveBoundaryOffMah != null -> {
                resolveSessionBoundaryMahSplit(
                    totalSessionMah = totalMah,
                    sampleScreenOnMah = session.screenOnMah,
                    sampleScreenOffMah = null,
                    boundaryScreenOffMah = effectiveBoundaryOffMah,
                    screenOffMahUnavailable = false
                )
            }
            activeOnMs > 0L && activeOffMs == 0L -> {
                val m = session.screenOnMah?.takeIf { it > 0.0 }?.let { stored ->
                    if (totalMah != null) minOf(stored, totalMah) else stored
                } ?: totalMah
                m to null
            }
            activeOffMs > 0L && activeOnMs == 0L -> {
                val m = session.screenOffMah?.takeIf { it > 0.0 }?.let { stored ->
                    if (totalMah != null) minOf(stored, totalMah) else stored
                } ?: totalMah
                null to m
            }
            else -> {
                val storedOn = session.screenOnMah?.takeIf { it >= 0.0 }
                val storedOff = session.screenOffMah?.takeIf { it >= 0.0 }
                val storedSum = (storedOn ?: 0.0) + (storedOff ?: 0.0)
                val primarySplit: Pair<Double?, Double?>? = when {
                    storedOn != null && storedOff != null && (storedOn > 0.0 && storedOff > 0.0) -> {
                        if (totalMah != null && storedSum > 0.0) {
                            (totalMah * (storedOn / storedSum)) to (totalMah * (storedOff / storedSum))
                        } else {
                            storedOn to storedOff
                        }
                    }
                    profilePoints.size >= 2 -> {
                        var profOnMah = 0.0
                        var profOffMah = 0.0
                        for (i in 1 until profilePoints.size) {
                            val p0 = profilePoints[i - 1]
                            val p1 = profilePoints[i]
                            val dtSec = (p1.relSec - p0.relSec).coerceIn(0L, 120L)
                            if (dtSec <= 0L) continue
                            val avgMa = 0.5 * (abs(p0.currentMa) + abs(p1.currentMa))
                            val step = avgMa * (dtSec / 3600.0)
                            if (p0.screenOn) profOnMah += step else profOffMah += step
                        }
                        val profSum = profOnMah + profOffMah
                        if (profSum > 0.0 && totalMah != null) {
                            (totalMah * (profOnMah / profSum)) to (totalMah * (profOffMah / profSum))
                        } else if (profSum > 0.0) {
                            profOnMah to profOffMah
                        } else {
                            null
                        }
                    }
                    else -> null
                }
                primarySplit ?: run {
                    // Fallback to stored power/energy split or legacy on-battery screenOnMah subtraction
                    val onE = session.screenOnEnergyJ?.takeIf { it > 0.0 }
                        ?: session.screenOnAvgPowerW?.takeIf { it > 0.0 }?.let { it * (activeOnMs / 1000.0) }
                    val offE = session.screenOffEnergyJ?.takeIf { it > 0.0 }
                        ?: session.screenOffAvgPowerW?.takeIf { it > 0.0 }?.let { it * (activeOffMs / 1000.0) }
                    when {
                        onE != null && offE != null && (onE + offE) > 0.0 && totalMah != null -> {
                            val eSum = onE + offE
                            (totalMah * (onE / eSum)) to (totalMah * (offE / eSum))
                        }
                        storedOn != null && storedOn > 0.0 && totalMah != null -> {
                            val clampedOn = minOf(storedOn, totalMah)
                            clampedOn to (totalMah - clampedOn).coerceAtLeast(0.0)
                        }
                        else -> null to null
                    }
                }
            }
        }

        val overallRateMahPerHr = computeAverageCurrentMa(totalMah, activeDurMs)
            ?: session.avgCurrentMa?.takeIf { it.isFinite() && it >= 0.0 }
        val screenOnRateMahPerHr = if (activeOnMs >= 1000L && resolvedOnMah != null) {
            computeAverageCurrentMa(resolvedOnMah, activeOnMs)
        } else null
        val screenOffRateMahPerHr = if (activeOffMs >= 1000L && resolvedOffMah != null) {
            computeAverageCurrentMa(resolvedOffMah, activeOffMs)
        } else null

        val capBasis = session.estimatedCapacityMah?.takeIf { it in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH }
            ?: estimatedCapacityMah?.takeIf { it in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH }
            ?: designCapacityMah.takeIf { it in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH }

        val absPctDelta = abs(session.finalPct - session.initialPct)
        val overallRatePctPerHr = when {
            activeDurMs >= 1000L && absPctDelta > 0 -> absPctDelta / (activeDurMs / 3_600_000.0)
            overallRateMahPerHr != null && capBasis != null -> (overallRateMahPerHr / capBasis) * 100.0
            else -> null
        }
        val screenOnRatePctPerHr = if (screenOnRateMahPerHr != null && capBasis != null) {
            (screenOnRateMahPerHr / capBasis) * 100.0
        } else null
        val screenOffRatePctPerHr = if (screenOffRateMahPerHr != null && capBasis != null) {
            (screenOffRateMahPerHr / capBasis) * 100.0
        } else null

        val screenOnAvgW = session.screenOnAvgPowerW ?: computeAveragePowerWatts(session.screenOnEnergyJ, activeOnMs)
        val screenOffAvgW = session.screenOffAvgPowerW ?: computeAveragePowerWatts(session.screenOffEnergyJ, activeOffMs)

        // Restore missing charging screen-off/on energy strictly from measured total/avg power when legacy columns were cleared.
        val resolvedOnEnergyJ = session.screenOnEnergyJ?.takeIf { it.isFinite() && it >= 0.0 }
            ?: if (isCharging && activeOnMs > 0L) {
                session.screenOnAvgPowerW?.takeIf { it.isFinite() && it > 0.0 }?.let { it * (activeOnMs / 1000.0) }
            } else null
        val resolvedOffEnergyJ = when {
            effectiveOffUnavailable -> null
            session.screenOffEnergyJ != null && session.screenOffEnergyJ.isFinite() && session.screenOffEnergyJ >= 0.0 ->
                session.screenOffEnergyJ
            isCharging && activeOffMs > 0L -> {
                val totalE = session.totalEnergyJ?.takeIf { it.isFinite() && it > 0.0 }
                val onE = resolvedOnEnergyJ?.takeIf { it >= 0.0 }
                val remainingE = if (totalE != null && onE != null) (totalE - onE).takeIf { it >= 0.0 } else null
                val fromAvgPower = session.screenOffAvgPowerW?.takeIf { it.isFinite() && it > 0.0 }?.let { avgW ->
                    val raw = avgW * (activeOffMs / 1000.0)
                    if (totalE != null) raw.coerceAtMost(totalE) else raw
                }
                val fromProfile = if (profilePoints.size >= 2) {
                    var pOffE = 0.0
                    for (i in 1 until profilePoints.size) {
                        val p0 = profilePoints[i - 1]
                        val p1 = profilePoints[i]
                        val dtSec = (p1.relSec - p0.relSec).coerceIn(0L, 120L)
                        if (dtSec <= 0L || p0.screenOn) continue
                        pOffE += 0.5 * (abs(p0.powerW) + abs(p1.powerW)) * dtSec
                    }
                    pOffE.takeIf { it > 0.0 }
                } else null
                remainingE ?: fromProfile ?: fromAvgPower
            }
            else -> session.screenOffEnergyJ
        }

        val validProfileTemps = profilePoints.map { it.tempC }.filter { it > -40.0 && it < 120.0 }
        val validProfileVolts = profilePoints.map { it.voltageV }.filter { it in 2.0..6.0 }
        val peakCurrentMa = profilePoints.maxOfOrNull { abs(it.currentMa) }?.takeIf { it > 0.0 }

        return SessionScreenSplitSummary(
            totalMah = totalMah,
            totalEnergyJ = session.totalEnergyJ,
            durationMs = activeDurMs,
            overallRateMahPerHr = overallRateMahPerHr,
            overallRatePctPerHr = overallRatePctPerHr,
            screenOnMs = activeOnMs,
            screenOnMah = resolvedOnMah,
            screenOnRateMahPerHr = screenOnRateMahPerHr,
            screenOnRatePctPerHr = screenOnRatePctPerHr,
            screenOnAvgPowerW = screenOnAvgW,
            screenOnEnergyJ = resolvedOnEnergyJ,
            screenOffMs = activeOffMs,
            screenOffMah = resolvedOffMah,
            screenOffRateMahPerHr = screenOffRateMahPerHr,
            screenOffRatePctPerHr = screenOffRatePctPerHr,
            screenOffAvgPowerW = screenOffAvgW,
            screenOffEnergyJ = resolvedOffEnergyJ,
            minTempC = validProfileTemps.minOrNull(),
            maxTempC = validProfileTemps.maxOrNull(),
            minVoltageV = validProfileVolts.minOrNull(),
            maxVoltageV = validProfileVolts.maxOrNull(),
            peakCurrentMa = peakCurrentMa
        )
    }

    /**
     * Reconciles session Screen-ON vs Screen-OFF mAh while strictly preserving the user's
     * boundary-delta contract:
     * - If [screenOffMahUnavailable] is true (missing charge counter or charging interruption),
     *   screen-OFF mAh is returned as `null` (unavailable) and is NEVER shifted into screen-ON.
     * - If [boundaryScreenOffMah] is non-null, it is reserved directly as screen-OFF mAh
     *   (never overwritten by sample-integrated OFF mAh) and screen-ON is bounded so
     *   `ON + OFF <= totalSessionMah`.
     * - Otherwise falls back to proportional sample-integrated ON/OFF split.
     */
    fun resolveSessionBoundaryMahSplit(
        totalSessionMah: Double?,
        sampleScreenOnMah: Double?,
        sampleScreenOffMah: Double?,
        boundaryScreenOffMah: Double?,
        screenOffMahUnavailable: Boolean
    ): Pair<Double?, Double?> {
        val safeTotal = totalSessionMah?.takeIf { it.isFinite() && it >= 0.0 }
        if (safeTotal != null && safeTotal <= 0.0) {
            return 0.0 to (if (screenOffMahUnavailable) null else 0.0)
        }
        val cleanOnSample = sampleScreenOnMah?.takeIf { it.isFinite() && it >= 0.0 }
        val cleanOffSample = sampleScreenOffMah?.takeIf { it.isFinite() && it >= 0.0 }
        val cleanBoundaryOff = boundaryScreenOffMah?.takeIf { it.isFinite() && it >= 0.0 }

        if (screenOffMahUnavailable) {
            val cappedOn = cleanOnSample?.let { onVal ->
                if (safeTotal != null) minOf(onVal, safeTotal) else onVal
            }
            return cappedOn to null
        }

        if (cleanBoundaryOff != null) {
            val reservedOff = if (safeTotal != null) minOf(cleanBoundaryOff, safeTotal) else cleanBoundaryOff
            val onBudget = safeTotal?.let { (it - reservedOff).coerceAtLeast(0.0) }
            val resolvedOn = when {
                onBudget != null -> {
                    if (cleanOnSample != null) minOf(cleanOnSample, onBudget) else onBudget
                }
                else -> cleanOnSample
            }
            return resolvedOn to reservedOff
        }

        val pbSum = (cleanOnSample ?: 0.0) + (cleanOffSample ?: 0.0)
        val resolvedOn = cleanOnSample?.let { pbOn ->
            if (safeTotal != null) {
                if (pbSum > 0.0) safeTotal * (pbOn / pbSum) else 0.0
            } else pbOn
        }
        val resolvedOff = cleanOffSample?.let { pbOff ->
            if (safeTotal != null) {
                if (pbSum > 0.0) safeTotal * (pbOff / pbSum) else 0.0
            } else pbOff
        }
        return resolvedOn to resolvedOff
    }

    /**
     * Computes weighted Screen-On vs Screen-Off discharge and charge totals and hourly rates
     * across a list of recorded sessions.
     */
    fun computeAggregateChargeDischargeSummary(
        sessions: List<BatterySessionEntity>,
        designCapacityMah: Double,
        estimatedCapacityMah: Double? = null
    ): AggregateChargeDischargeSummary {
        val capBasis = estimatedCapacityMah?.takeIf { it in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH }
            ?: designCapacityMah.takeIf { it in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH }

        var dcgCount = 0
        var dcgTotalMah = 0.0
        var dcgTotalDurMs = 0L
        var dcgOnMs = 0L
        var dcgOnMah = 0.0
        var dcgOnEnergyJ = 0.0
        var dcgOnEnergyMs = 0L
        var dcgOffMs = 0L
        var dcgOffMah = 0.0
        var dcgOffEnergyJ = 0.0
        var dcgOffEnergyMs = 0L

        var chgCount = 0
        var chgTotalMah = 0.0
        var chgTotalDurMs = 0L
        var chgOnMs = 0L
        var chgOnMah = 0.0
        var chgOnEnergyJ = 0.0
        var chgOnEnergyMs = 0L
        var chgOffMs = 0L
        var chgOffMah = 0.0
        var chgOffEnergyJ = 0.0
        var chgOffEnergyMs = 0L

        for (sess in sessions) {
            val split = computeSessionScreenSplit(sess, designCapacityMah, estimatedCapacityMah)
            if (sess.sessionType == SessionTypes.DISCHARGING) {
                dcgCount++
                if (split.totalMah != null && split.totalMah > 0.0) {
                    dcgTotalMah += split.totalMah
                    dcgTotalDurMs += split.durationMs
                }
                if (split.screenOnMs > 0L && split.screenOnMah != null) {
                    dcgOnMs += split.screenOnMs
                    dcgOnMah += split.screenOnMah
                }
                val onE = split.screenOnEnergyJ ?: split.screenOnAvgPowerW?.let { it * (split.screenOnMs / 1000.0) }
                if (onE != null && onE > 0.0 && split.screenOnMs > 0L) {
                    dcgOnEnergyJ += onE
                    dcgOnEnergyMs += split.screenOnMs
                }
                if (split.screenOffMs > 0L && split.screenOffMah != null) {
                    dcgOffMs += split.screenOffMs
                    dcgOffMah += split.screenOffMah
                }
                val offE = split.screenOffEnergyJ ?: split.screenOffAvgPowerW?.let { it * (split.screenOffMs / 1000.0) }
                if (offE != null && offE > 0.0 && split.screenOffMs > 0L) {
                    dcgOffEnergyJ += offE
                    dcgOffEnergyMs += split.screenOffMs
                }
            } else if (sess.sessionType == SessionTypes.CHARGING) {
                chgCount++
                if (split.totalMah != null && split.totalMah > 0.0) {
                    chgTotalMah += split.totalMah
                    chgTotalDurMs += split.durationMs
                }
                if (split.screenOnMs > 0L && split.screenOnMah != null) {
                    chgOnMs += split.screenOnMs
                    chgOnMah += split.screenOnMah
                }
                val onE = split.screenOnEnergyJ ?: split.screenOnAvgPowerW?.let { it * (split.screenOnMs / 1000.0) }
                if (onE != null && onE > 0.0 && split.screenOnMs > 0L) {
                    chgOnEnergyJ += onE
                    chgOnEnergyMs += split.screenOnMs
                }
                if (split.screenOffMs > 0L && split.screenOffMah != null) {
                    chgOffMs += split.screenOffMs
                    chgOffMah += split.screenOffMah
                }
                val offE = split.screenOffEnergyJ ?: split.screenOffAvgPowerW?.let { it * (split.screenOffMs / 1000.0) }
                if (offE != null && offE > 0.0 && split.screenOffMs > 0L) {
                    chgOffEnergyJ += offE
                    chgOffEnergyMs += split.screenOffMs
                }
            }
        }

        val dcgOnRate = computeAverageCurrentMa(dcgOnMah.takeIf { dcgOnMs >= 1000L }, dcgOnMs)
        val dcgOffRate = computeAverageCurrentMa(dcgOffMah.takeIf { dcgOffMs >= 1000L }, dcgOffMs)
        val dcgOverallRate = computeAverageCurrentMa(dcgTotalMah.takeIf { dcgTotalDurMs >= 1000L }, dcgTotalDurMs)

        val chgOnRate = computeAverageCurrentMa(chgOnMah.takeIf { chgOnMs >= 1000L }, chgOnMs)
        val chgOffRate = computeAverageCurrentMa(chgOffMah.takeIf { chgOffMs >= 1000L }, chgOffMs)
        val chgOverallRate = computeAverageCurrentMa(chgTotalMah.takeIf { chgTotalDurMs >= 1000L }, chgTotalDurMs)

        return AggregateChargeDischargeSummary(
            dischargingSessionCount = dcgCount,
            dischargingTotalMah = dcgTotalMah,
            dischargingScreenOnMs = dcgOnMs,
            dischargingScreenOnMah = dcgOnMah,
            dischargingScreenOnRateMahPerHr = dcgOnRate,
            dischargingScreenOnRatePctPerHr = if (dcgOnRate != null && capBasis != null) (dcgOnRate / capBasis) * 100.0 else null,
            dischargingScreenOnAvgPowerW = computeAveragePowerWatts(dcgOnEnergyJ.takeIf { it > 0.0 }, dcgOnEnergyMs),
            dischargingScreenOffMs = dcgOffMs,
            dischargingScreenOffMah = dcgOffMah,
            dischargingScreenOffRateMahPerHr = dcgOffRate,
            dischargingScreenOffRatePctPerHr = if (dcgOffRate != null && capBasis != null) (dcgOffRate / capBasis) * 100.0 else null,
            dischargingScreenOffAvgPowerW = computeAveragePowerWatts(dcgOffEnergyJ.takeIf { it > 0.0 }, dcgOffEnergyMs),
            dischargingOverallRateMahPerHr = dcgOverallRate,
            chargingSessionCount = chgCount,
            chargingTotalMah = chgTotalMah,
            chargingScreenOnMs = chgOnMs,
            chargingScreenOnMah = chgOnMah,
            chargingScreenOnRateMahPerHr = chgOnRate,
            chargingScreenOnRatePctPerHr = if (chgOnRate != null && capBasis != null) (chgOnRate / capBasis) * 100.0 else null,
            chargingScreenOnAvgPowerW = computeAveragePowerWatts(chgOnEnergyJ.takeIf { it > 0.0 }, chgOnEnergyMs),
            chargingScreenOffMs = chgOffMs,
            chargingScreenOffMah = chgOffMah,
            chargingScreenOffRateMahPerHr = chgOffRate,
            chargingScreenOffRatePctPerHr = if (chgOffRate != null && capBasis != null) (chgOffRate / capBasis) * 100.0 else null,
            chargingScreenOffAvgPowerW = computeAveragePowerWatts(chgOffEnergyJ.takeIf { it > 0.0 }, chgOffEnergyMs),
            chargingOverallRateMahPerHr = chgOverallRate
        )
    }

    /**
     * Computes per-app battery drain rate in %/h while used on battery in the foreground.
     * Formula: ((attributedMah / onBatteryHours) / effectiveCapacityMah) * 100.
     */
    fun computeAppBatteryRatePctPerHr(
        attributedMah: Double?,
        onBatteryForegroundMs: Long,
        effectiveCapacityMah: Double?
    ): Double? {
        if (attributedMah == null || !attributedMah.isFinite() || attributedMah <= 0.0) return null
        if (onBatteryForegroundMs < 1000L) return null
        val cap = effectiveCapacityMah?.takeIf {
            it.isFinite() && it in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH
        } ?: return null
        val avgMa = computeAverageCurrentMa(attributedMah, onBatteryForegroundMs) ?: return null
        val pctPerHr = (avgMa / cap) * 100.0
        return pctPerHr.takeIf { it.isFinite() && it >= 0.0 }
    }

    /**
     * Predicts battery health degradation over time strictly from charging-based capacity
     * estimates (>= 20 pp sessions). Uses IQR outlier trimming followed by OLS linear regression
     * over elapsed days. Never fabricates degradation when history is insufficient or flat.
     */
    fun computeChargingDegradationPrediction(
        records: List<BatteryHealthRecordEntity>,
        designCapacityMah: Double,
        nowMs: Long = System.currentTimeMillis()
    ): BatteryDegradationPrediction {
        if (!designCapacityMah.isFinite() || designCapacityMah !in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH) {
            return BatteryDegradationPrediction(
                status = DegradationPredictionStatus.INSUFFICIENT_DATA,
                designCapacityMah = designCapacityMah,
                statusReason = "Set a valid battery design capacity to compute health degradation predictions."
            )
        }

        val valid = records
            .filter {
                it.sessionType == SessionTypes.CHARGING &&
                    !it.isOutlier &&
                    it.estimatedCapacityMah.isFinite() &&
                    it.estimatedCapacityMah in MIN_PLAUSIBLE_CAPACITY_MAH..MAX_PLAUSIBLE_CAPACITY_MAH
            }
            .sortedBy { it.timestamp }

        if (valid.isEmpty()) {
            return BatteryDegradationPrediction(
                status = DegradationPredictionStatus.INSUFFICIENT_DATA,
                designCapacityMah = designCapacityMah,
                statusReason = "Need at least 3 qualified charging sessions (>= 20 pp each) spanning 1+ day to predict degradation."
            )
        }

        val cleaned = if (valid.size >= 4) {
            val sortedCaps = valid.map { it.estimatedCapacityMah }.sorted()
            val q1 = sortedCaps[sortedCaps.size / 4]
            val q3 = sortedCaps[(sortedCaps.size * 3) / 4]
            val iqr = (q3 - q1).coerceAtLeast(150.0)
            val low = q1 - 1.5 * iqr
            val high = q3 + 1.5 * iqr
            valid.filter { it.estimatedCapacityMah in low..high }.ifEmpty { valid }
        } else {
            valid
        }

        val rejectedOutliers = (valid.size - cleaned.size).coerceAtLeast(0)
        val historyPoints = cleaned.map { r ->
            DegradationHistoryPoint(
                timestampMs = r.timestamp,
                capacityMah = r.estimatedCapacityMah,
                healthPct = ((r.estimatedCapacityMah / designCapacityMah) * 100.0).coerceIn(0.0, 120.0)
            )
        }

        if (cleaned.size < 3) {
            val latest = cleaned.last()
            return BatteryDegradationPrediction(
                status = DegradationPredictionStatus.INSUFFICIENT_DATA,
                sampleCount = cleaned.size,
                rejectedOutlierCount = rejectedOutliers,
                designCapacityMah = designCapacityMah,
                currentModeledCapacityMah = latest.estimatedCapacityMah,
                currentModeledHealthPct = (latest.estimatedCapacityMah / designCapacityMah) * 100.0,
                historyPoints = historyPoints,
                statusReason = "Recorded ${cleaned.size}/3 qualified charging sessions (>= 20 pp each). Complete ${3 - cleaned.size} more session(s) spanning 1+ day to unlock projections."
            )
        }

        val t0 = cleaned.first().timestamp
        val spanDays = (cleaned.last().timestamp - t0).coerceAtLeast(0L) / 86_400_000.0
        val avgCap = cleaned.map { it.estimatedCapacityMah }.average()

        if (spanDays < 1.0) {
            return BatteryDegradationPrediction(
                status = DegradationPredictionStatus.INSUFFICIENT_DATA,
                sampleCount = cleaned.size,
                rejectedOutlierCount = rejectedOutliers,
                observationSpanDays = spanDays,
                designCapacityMah = designCapacityMah,
                currentModeledCapacityMah = avgCap,
                currentModeledHealthPct = (avgCap / designCapacityMah) * 100.0,
                historyPoints = historyPoints,
                statusReason = "${cleaned.size} charging sessions span ${"%.1f".format(spanDays * 24.0)}h. Predictions activate once charging estimates span at least 1 day."
            )
        }

        val xs = cleaned.map { (it.timestamp - t0) / 86_400_000.0 }
        val ys = cleaned.map { it.estimatedCapacityMah }
        val meanX = xs.average()
        val meanY = ys.average()

        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for (i in xs.indices) {
            val dx = xs[i] - meanX
            val dy = ys[i] - meanY
            sxx += dx * dx
            sxy += dx * dy
            syy += dy * dy
        }

        if (sxx <= 1e-9) {
            return BatteryDegradationPrediction(
                status = DegradationPredictionStatus.INSUFFICIENT_DATA,
                sampleCount = cleaned.size,
                rejectedOutlierCount = rejectedOutliers,
                observationSpanDays = spanDays,
                designCapacityMah = designCapacityMah,
                currentModeledCapacityMah = avgCap,
                currentModeledHealthPct = (avgCap / designCapacityMah) * 100.0,
                historyPoints = historyPoints,
                statusReason = "Charging samples lack sufficient time separation to fit a degradation curve."
            )
        }

        val slopeMahPerDay = sxy / sxx
        val interceptMah = meanY - slopeMahPerDay * meanX
        var ssRes = 0.0
        for (i in xs.indices) {
            val pred = interceptMah + slopeMahPerDay * xs[i]
            val err = ys[i] - pred
            ssRes += err * err
        }
        val rSquared = if (syy > 1e-6) (1.0 - (ssRes / syy)).coerceIn(0.0, 1.0) else null

        val nowDays = maxOf(xs.last(), (nowMs - t0).coerceAtLeast(0L) / 86_400_000.0)
        val modeledCurrentMah = (interceptMah + slopeMahPerDay * nowDays)
            .coerceIn(MIN_PLAUSIBLE_CAPACITY_MAH, designCapacityMah * 1.15)
        val modeledCurrentPct = ((modeledCurrentMah / designCapacityMah) * 100.0).coerceIn(0.0, 115.0)
        val target80Mah = designCapacityMah * 0.80
        val alreadyBelow80 = modeledCurrentMah <= target80Mah

        val horizonDefs = listOf(
            "+3 Mo" to 91.3125,
            "+6 Mo" to 182.625,
            "+1 Yr" to 365.25,
            "+2 Yr" to 730.5
        )

        return if (slopeMahPerDay < -0.02) {
            val wearMahPerMonth = -slopeMahPerDay * 30.4375
            val wearPctPerMonth = (wearMahPerMonth / designCapacityMah) * 100.0
            val wearPctPerYear = wearPctPerMonth * 12.0

            val daysTo80 = if (alreadyBelow80) {
                0.0
            } else {
                ((target80Mah - modeledCurrentMah) / slopeMahPerDay).coerceAtLeast(0.0)
            }
            val eta80Ms = when {
                alreadyBelow80 -> nowMs
                daysTo80 <= 365.25 * 20.0 -> nowMs + (daysTo80 * 86_400_000.0).toLong()
                else -> null
            }

            val horizons = horizonDefs.map { (label, hDays) ->
                val pMah = (modeledCurrentMah + slopeMahPerDay * hDays).coerceIn(0.0, designCapacityMah * 1.15)
                val pPct = ((pMah / designCapacityMah) * 100.0).coerceIn(0.0, 115.0)
                DegradationHorizonForecast(
                    label = label,
                    horizonDays = hDays,
                    targetEpochMs = nowMs + (hDays * 86_400_000.0).toLong(),
                    predictedCapacityMah = pMah,
                    predictedHealthPct = pPct
                )
            }

            val status = if (cleaned.size >= 5 && spanDays >= 7.0) {
                DegradationPredictionStatus.RELIABLE_TREND
            } else {
                DegradationPredictionStatus.EARLY_TREND
            }

            BatteryDegradationPrediction(
                status = status,
                sampleCount = cleaned.size,
                rejectedOutlierCount = rejectedOutliers,
                observationSpanDays = spanDays,
                designCapacityMah = designCapacityMah,
                currentModeledCapacityMah = modeledCurrentMah,
                currentModeledHealthPct = modeledCurrentPct,
                wearRateMahPerMonth = wearMahPerMonth,
                wearRatePctPerMonth = wearPctPerMonth,
                wearRatePctPerYear = wearPctPerYear,
                rSquared = rSquared,
                daysTo80PctHealth = daysTo80,
                estimated80PctEpochMs = eta80Ms,
                alreadyBelow80Pct = alreadyBelow80,
                historyPoints = historyPoints,
                horizons = horizons,
                statusReason = if (status == DegradationPredictionStatus.RELIABLE_TREND) {
                    "Modeled from ${cleaned.size} charging sessions over ${"%.0f".format(spanDays)} days."
                } else {
                    "Early trend from ${cleaned.size} charging sessions (${"%.1f".format(spanDays)} days). Accuracy improves after 5+ sessions over 7+ days."
                }
            )
        } else {
            val horizons = horizonDefs.map { (label, hDays) ->
                DegradationHorizonForecast(
                    label = label,
                    horizonDays = hDays,
                    targetEpochMs = nowMs + (hDays * 86_400_000.0).toLong(),
                    predictedCapacityMah = modeledCurrentMah,
                    predictedHealthPct = modeledCurrentPct
                )
            }
            BatteryDegradationPrediction(
                status = DegradationPredictionStatus.STABLE_NO_WEAR,
                sampleCount = cleaned.size,
                rejectedOutlierCount = rejectedOutliers,
                observationSpanDays = spanDays,
                designCapacityMah = designCapacityMah,
                currentModeledCapacityMah = modeledCurrentMah,
                currentModeledHealthPct = modeledCurrentPct,
                wearRateMahPerMonth = 0.0,
                wearRatePctPerMonth = 0.0,
                wearRatePctPerYear = 0.0,
                rSquared = rSquared,
                daysTo80PctHealth = if (alreadyBelow80) 0.0 else null,
                estimated80PctEpochMs = if (alreadyBelow80) nowMs else null,
                alreadyBelow80Pct = alreadyBelow80,
                historyPoints = historyPoints,
                horizons = horizons,
                statusReason = "No measurable downward degradation across ${cleaned.size} charging sessions (${"%.1f".format(spanDays)} days); health appears stable."
            )
        }
    }
}

/** Single time-bounded energy interval stored in the in-memory rolling 6-minute buffer. */
data class RollingEnergyInterval(
    val startMs: Long,
    val endMs: Long,
    val energyJoules: Double,
    val isCharging: Boolean,
    val isScreenOn: Boolean,
    val packageName: String?
)

/**
 * Separate, strict discharge-session-only power ledger for Mode 3 (Discharge Session Meter).
 * Accepts ONLY consecutive finite positive power samples of the same physical discharge session
 * with interval duration strictly in 1 ms .. 10,000 ms using trapezoidal Wh integration.
 */
data class DischargePowerLedger(
    val sessionId: Long? = null,
    val totalEnergyWh: Double = 0.0,
    val coveredMs: Long = 0L,
    val validIntervals: Int = 0,
    val lastSampleEpochMs: Long = 0L,
    val lastSamplePowerW: Double? = null
) {
    val avgPowerW: Double?
        get() = if (coveredMs > 0L && validIntervals > 0 && totalEnergyWh > 0.0) {
            val hours = coveredMs / 3_600_000.0
            val w = totalEnergyWh / hours
            if (w.isFinite() && w > 0.0) w else null
        } else null

    fun recordSample(sessionId: Long, sampleEpochMs: Long, powerW: Double?): DischargePowerLedger {
        if (powerW == null || !powerW.isFinite() || powerW <= 0.0) {
            // Break continuity without wiping accumulated ledger for the same session
            return copy(lastSampleEpochMs = sampleEpochMs, lastSamplePowerW = null)
        }
        if (this.sessionId != sessionId) {
            return DischargePowerLedger(
                sessionId = sessionId,
                totalEnergyWh = 0.0,
                coveredMs = 0L,
                validIntervals = 0,
                lastSampleEpochMs = sampleEpochMs,
                lastSamplePowerW = powerW
            )
        }
        val prevPower = lastSamplePowerW
        val dtMs = sampleEpochMs - lastSampleEpochMs
        if (prevPower == null || dtMs < 1L || dtMs > 10_000L) {
            return copy(lastSampleEpochMs = sampleEpochMs, lastSamplePowerW = powerW)
        }
        val intervalWh = ((prevPower + powerW) / 2.0) * (dtMs.toDouble() / 3_600_000.0)
        return copy(
            totalEnergyWh = totalEnergyWh + intervalWh,
            coveredMs = coveredMs + dtMs,
            validIntervals = validIntervals + 1,
            lastSampleEpochMs = sampleEpochMs,
            lastSamplePowerW = powerW
        )
    }

    /** Called on session resume after a <= 120s interruption so the interruption gap is never integrated. */
    fun resetBoundaryForResume(resumeEpochMs: Long): DischargePowerLedger =
        copy(lastSampleEpochMs = resumeEpochMs, lastSamplePowerW = null)
}

data class StrictPredictionResult(
    val remainingMs: Long?,
    val statusText: String? // null when remainingMs is valid; otherwise "Learning", "Charging", "Waiting for discharge", or "—"
)

data class ForegroundSessionPowerSlice(
    val startMs: Long,
    val endMs: Long,
    val durationMs: Long,
    val energyJ: Double
)

data class StatisticalScreenOnEstimate(
    val statisticalScreenOnPowerW: Double? = null,
    val remainingScreenOnMs: Long? = null,
    val fullChargeScreenOnMs: Long? = null,
    val sampleSessionCount: Int = 0,
    val basisLabel: String = "Collecting screen-on power data",
    val confidenceLabel: String = "Insufficient data",
    val capacityBasisMah: Double? = null,
    val usesEstimatedCapacity: Boolean = false
)

data class SessionScreenSplitSummary(
    val totalMah: Double? = null,
    val totalEnergyJ: Double? = null,
    val durationMs: Long = 0L,
    val overallRateMahPerHr: Double? = null,
    val overallRatePctPerHr: Double? = null,
    val screenOnMs: Long = 0L,
    val screenOnMah: Double? = null,
    val screenOnRateMahPerHr: Double? = null,
    val screenOnRatePctPerHr: Double? = null,
    val screenOnAvgPowerW: Double? = null,
    val screenOnEnergyJ: Double? = null,
    val screenOffMs: Long = 0L,
    val screenOffMah: Double? = null,
    val screenOffRateMahPerHr: Double? = null,
    val screenOffRatePctPerHr: Double? = null,
    val screenOffAvgPowerW: Double? = null,
    val screenOffEnergyJ: Double? = null,
    val minTempC: Double? = null,
    val maxTempC: Double? = null,
    val minVoltageV: Double? = null,
    val maxVoltageV: Double? = null,
    val peakCurrentMa: Double? = null
)

data class AggregateChargeDischargeSummary(
    val dischargingSessionCount: Int = 0,
    val dischargingTotalMah: Double = 0.0,
    val dischargingScreenOnMs: Long = 0L,
    val dischargingScreenOnMah: Double = 0.0,
    val dischargingScreenOnRateMahPerHr: Double? = null,
    val dischargingScreenOnRatePctPerHr: Double? = null,
    val dischargingScreenOnAvgPowerW: Double? = null,
    val dischargingScreenOffMs: Long = 0L,
    val dischargingScreenOffMah: Double = 0.0,
    val dischargingScreenOffRateMahPerHr: Double? = null,
    val dischargingScreenOffRatePctPerHr: Double? = null,
    val dischargingScreenOffAvgPowerW: Double? = null,
    val dischargingOverallRateMahPerHr: Double? = null,
    val chargingSessionCount: Int = 0,
    val chargingTotalMah: Double = 0.0,
    val chargingScreenOnMs: Long = 0L,
    val chargingScreenOnMah: Double = 0.0,
    val chargingScreenOnRateMahPerHr: Double? = null,
    val chargingScreenOnRatePctPerHr: Double? = null,
    val chargingScreenOnAvgPowerW: Double? = null,
    val chargingScreenOffMs: Long = 0L,
    val chargingScreenOffMah: Double = 0.0,
    val chargingScreenOffRateMahPerHr: Double? = null,
    val chargingScreenOffRatePctPerHr: Double? = null,
    val chargingScreenOffAvgPowerW: Double? = null,
    val chargingOverallRateMahPerHr: Double? = null
)

enum class DegradationPredictionStatus {
    INSUFFICIENT_DATA,
    STABLE_NO_WEAR,
    EARLY_TREND,
    RELIABLE_TREND
}

data class DegradationHistoryPoint(
    val timestampMs: Long,
    val capacityMah: Double,
    val healthPct: Double
)

data class DegradationHorizonForecast(
    val label: String,
    val horizonDays: Double,
    val targetEpochMs: Long,
    val predictedCapacityMah: Double,
    val predictedHealthPct: Double
)

data class BatteryDegradationPrediction(
    val status: DegradationPredictionStatus = DegradationPredictionStatus.INSUFFICIENT_DATA,
    val sampleCount: Int = 0,
    val rejectedOutlierCount: Int = 0,
    val observationSpanDays: Double = 0.0,
    val designCapacityMah: Double = 5000.0,
    val currentModeledCapacityMah: Double? = null,
    val currentModeledHealthPct: Double? = null,
    val wearRateMahPerMonth: Double? = null,
    val wearRatePctPerMonth: Double? = null,
    val wearRatePctPerYear: Double? = null,
    val rSquared: Double? = null,
    val daysTo80PctHealth: Double? = null,
    val estimated80PctEpochMs: Long? = null,
    val alreadyBelow80Pct: Boolean = false,
    val historyPoints: List<DegradationHistoryPoint> = emptyList(),
    val horizons: List<DegradationHorizonForecast> = emptyList(),
    val statusReason: String = "Need at least 3 qualified charging sessions (>= 20 pp each) spanning 1+ day to predict degradation."
)


