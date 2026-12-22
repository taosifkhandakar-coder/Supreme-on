package com.example.domain

import com.example.data.db.BatterySampleWatermark
import com.example.data.db.BatterySessionCheckpointEntity
import com.example.data.db.RawBatterySampleEntity
import kotlin.math.abs

/**
 * Pure Kotlin, zero-Android-dependency incremental reducer for battery session metrics.
 *
 * Guarantees exact equivalence with [BatteryMathEngine.computeSessionPowerBreakdown] while
 * reducing per-tick live processing from O(N log N) to O(1):
 * - Discharging sessions: strictly O(1) on every sample (no plateau logic).
 * - Charging sessions: O(1) with a compact pending low-power run summary; triggers a single
 *   targeted rebuild ONLY when a later charging peak raises threshold/plateau predicates while
 *   a >= 75% low-power candidate sample exists in the session.
 * - Duplicate, missing, gap, and out-of-order timestamps are handled explicitly.
 */
object IncrementalBatteryReducer {

    const val DRIFT_EPSILON_W = 1e-3
    const val DRIFT_EPSILON_ENERGY_J = 1e-2
    const val DRIFT_EPSILON_MA = 1e-2

    enum class RebuildReason {
        OUT_OF_ORDER,
        PEAK_THRESHOLD_RAISED,
        CHECKPOINT_MISSING_OR_STALE,
        DIRECTION_MISMATCH
    }

    sealed class StepResult {
        data class Updated(val checkpoint: BatterySessionCheckpointEntity) : StepResult()
        data class IgnoredDuplicate(val checkpoint: BatterySessionCheckpointEntity) : StepResult()
        data class NeedsRebuild(val reason: RebuildReason) : StepResult()
    }

    data class DriftReport(
        val hasDrift: Boolean,
        val summary: String
    )

    fun emptyCheckpoint(
        sessionId: Long,
        isCharging: Boolean,
        nowMs: Long = 0L
    ): BatterySessionCheckpointEntity = BatterySessionCheckpointEntity(
        sessionId = sessionId,
        checkpointVersion = BatterySessionCheckpointEntity.CURRENT_VERSION,
        dirty = false,
        isCharging = isCharging,
        evaluatedThresholdW = 0.9,
        updatedAtMs = nowMs
    )

    fun isCheckpointValidForWatermark(
        checkpoint: BatterySessionCheckpointEntity?,
        watermark: BatterySampleWatermark,
        isCharging: Boolean
    ): Boolean {
        if (checkpoint == null) return false
        if (checkpoint.checkpointVersion != BatterySessionCheckpointEntity.CURRENT_VERSION) return false
        if (checkpoint.dirty) return false
        if (checkpoint.isCharging != isCharging) return false
        if (checkpoint.sampleCount != watermark.sampleCount) return false
        if (watermark.sampleCount == 0) return true
        val maxTs = watermark.maxTimestamp ?: return false
        val maxId = watermark.maxId ?: return false
        return checkpoint.lastSampleTimestamp == maxTs && checkpoint.lastSampleId == maxId
    }

    fun computeIdleThresholdW(peakPowerW: Double): Double =
        if (peakPowerW >= 1.5) maxOf(0.9, peakPowerW * 0.16).coerceAtMost(2.5) else 0.9

    private fun isLowPower(powerWatts: Double?, currentMicroAmps: Long?, thresholdW: Double): Boolean =
        (powerWatts != null && powerWatts >= 0.0 && powerWatts <= thresholdW) ||
            (powerWatts == null && currentMicroAmps == 0L)

    private fun isPotentialHighPctCandidate(
        levelPct: Int,
        powerWatts: Double?,
        currentMicroAmps: Long?
    ): Boolean = levelPct >= 75 && (
        (powerWatts != null && powerWatts >= 0.0 && powerWatts <= 2.5) ||
            (powerWatts == null && currentMicroAmps == 0L)
        )

    private fun minOpt(a: Double?, b: Double?): Double? = when {
        a == null -> b
        b == null -> a
        else -> minOf(a, b)
    }

    private fun maxOpt(a: Double?, b: Double?): Double? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }

    /**
     * Advances [checkpoint] by a single newly observed [sample].
     * Returns [StepResult.NeedsRebuild] when full re-evaluation is required to guarantee exactness.
     */
    fun advance(
        checkpoint: BatterySessionCheckpointEntity,
        sample: RawBatterySampleEntity,
        nowMs: Long = sample.timestamp,
        fixedPeakPowerW: Double? = null
    ): StepResult {
        if (checkpoint.dirty || checkpoint.checkpointVersion != BatterySessionCheckpointEntity.CURRENT_VERSION) {
            return StepResult.NeedsRebuild(RebuildReason.CHECKPOINT_MISSING_OR_STALE)
        }
        if (checkpoint.hasPrevSample) {
            if (sample.id != 0L && sample.id == checkpoint.lastSampleId && sample.timestamp == checkpoint.lastSampleTimestamp) {
                return StepResult.IgnoredDuplicate(checkpoint)
            }
            if (sample.timestamp < checkpoint.lastSampleTimestamp) {
                return StepResult.NeedsRebuild(RebuildReason.OUT_OF_ORDER)
            }
        }

        val curValidPower = sample.powerWatts?.takeIf { it >= 0.0 }
        val newPeakPowerW = if (fixedPeakPowerW != null) {
            fixedPeakPowerW
        } else {
            maxOf(checkpoint.peakPowerW, curValidPower ?: 0.0)
        }
        val newThresholdW = computeIdleThresholdW(newPeakPowerW)

        // Exact charging plateau guard: if a later sample raises peakPowerW in a way that can change
        // threshold or mid-session/end plateau predicates while any >=75% low-power candidate exists,
        // request a single targeted rebuild from SQLite.
        if (fixedPeakPowerW == null && checkpoint.isCharging && checkpoint.hasHighPctCandidateSample && newPeakPowerW > checkpoint.peakPowerW) {
            val thresholdRaised = newThresholdW > checkpoint.evaluatedThresholdW + 1e-6
            val crossedMinPeak = checkpoint.peakPowerW < 1.5 && newPeakPowerW >= 1.5
            val midPauseBandWidened = maxOf(0.5, newPeakPowerW * 0.10) > maxOf(0.5, checkpoint.peakPowerW * 0.10) + 1e-6
            if (thresholdRaised || crossedMinPeak || midPauseBandWidened) {
                return StepResult.NeedsRebuild(RebuildReason.PEAK_THRESHOLD_RAISED)
            }
        }

        return StepResult.Updated(
            applySampleWithFixedThreshold(
                state = checkpoint,
                sample = sample,
                peakPowerW = newPeakPowerW,
                thresholdW = newThresholdW,
                nowMs = nowMs
            )
        )
    }

    /**
     * Rebuilds an exact checkpoint from all raw samples of a session in one sorted pass.
     * Precomputes charging [peakPowerW] upfront so rebuilding never recurses.
     */
    fun rebuildFromSamples(
        sessionId: Long,
        samples: List<RawBatterySampleEntity>,
        isCharging: Boolean,
        nowMs: Long = samples.maxOfOrNull { it.timestamp } ?: 0L,
        boundaryScreenOffMah: Double? = null,
        boundaryScreenOffEnergyJ: Double? = null,
        screenOffMahUnavailable: Boolean = false,
        screenOffIntervalCount: Int = 0
    ): BatterySessionCheckpointEntity {
        if (samples.isEmpty()) {
            return emptyCheckpoint(sessionId, isCharging, nowMs).copy(
                boundaryScreenOffMah = boundaryScreenOffMah,
                boundaryScreenOffEnergyJ = boundaryScreenOffEnergyJ,
                screenOffMahUnavailable = screenOffMahUnavailable,
                screenOffIntervalCount = screenOffIntervalCount
            )
        }
        val sorted = if (samples.size > 1) {
            samples.sortedWith(compareBy<RawBatterySampleEntity> { it.timestamp }.thenBy { it.id })
        } else {
            samples
        }
        val peakPowerW = sorted.maxOfOrNull { it.powerWatts?.takeIf { p -> p >= 0.0 } ?: 0.0 } ?: 0.0
        val thresholdW = computeIdleThresholdW(peakPowerW)
        var state = emptyCheckpoint(sessionId, isCharging, nowMs).copy(
            peakPowerW = peakPowerW,
            evaluatedThresholdW = thresholdW,
            boundaryScreenOffMah = boundaryScreenOffMah,
            boundaryScreenOffEnergyJ = boundaryScreenOffEnergyJ,
            screenOffMahUnavailable = screenOffMahUnavailable,
            screenOffIntervalCount = screenOffIntervalCount
        )
        for (s in sorted) {
            state = applySampleWithFixedThreshold(
                state = state,
                sample = s,
                peakPowerW = peakPowerW,
                thresholdW = thresholdW,
                nowMs = nowMs
            )
        }
        return state
    }

    private fun applySampleWithFixedThreshold(
        state: BatterySessionCheckpointEntity,
        sample: RawBatterySampleEntity,
        peakPowerW: Double,
        thresholdW: Double,
        nowMs: Long
    ): BatterySessionCheckpointEntity {
        var s = state
        val tempC = sample.tempTenthsC?.div(10.0)
        val voltV = sample.voltageMv?.takeIf { it > 0 }?.div(1000.0)
        val curValidPower = sample.powerWatts?.takeIf { it >= 0.0 }
        val curAbsMa = sample.currentMicroAmps?.let { abs(it) / 1000.0 }

        // Always update all-sample metadata (matches BatteryMathEngine lines 310-311, 423)
        s = s.copy(
            sampleCount = s.sampleCount + 1,
            lastSampleId = maxOf(s.lastSampleId, sample.id),
            lastSampleTimestamp = maxOf(s.lastSampleTimestamp, sample.timestamp),
            minSampleTimestamp = if (s.minSampleTimestamp == 0L) sample.timestamp else minOf(s.minSampleTimestamp, sample.timestamp),
            firstChargeUah = s.firstChargeUah ?: sample.chargeCounterUah,
            tempSumC = if (tempC != null) s.tempSumC + tempC else s.tempSumC,
            tempCount = if (tempC != null) s.tempCount + 1 else s.tempCount,
            minTempC = minOpt(s.minTempC, tempC),
            maxTempC = maxOpt(s.maxTempC, tempC),
            minVoltageV = minOpt(s.minVoltageV, voltV),
            maxVoltageV = maxOpt(s.maxVoltageV, voltV),
            peakPowerW = peakPowerW,
            evaluatedThresholdW = thresholdW,
            hasHighPctCandidateSample = s.hasHighPctCandidateSample ||
                (s.isCharging && isPotentialHighPctCandidate(sample.levelPct, sample.powerWatts, sample.currentMicroAmps)),
            updatedAtMs = nowMs
        )

        if (!s.isCharging) {
            // Fast path: discharging sessions never use plateau classification.
            s = addActiveSingleSample(s, curValidPower, curAbsMa, sample.isScreenOn)
            if (s.hasPrevSample) {
                val interval = computeIntervalContribution(s, sample)
                s = addActiveInterval(s, interval)
            }
            return s.copy(
                hasPrevSample = true,
                prevTimestamp = sample.timestamp,
                prevLevelPct = sample.levelPct,
                prevChargeUah = sample.chargeCounterUah,
                prevCurrentUa = sample.currentMicroAmps,
                prevVoltageMv = sample.voltageMv,
                prevPowerW = sample.powerWatts,
                prevIsScreenOn = sample.isScreenOn,
                prevIsPlateau = false
            )
        }

        // Charging session path with exact plateau classification
        val lowPower = isLowPower(sample.powerWatts, sample.currentMicroAmps, thresholdW)
        val isRule1Plateau = sample.levelPct >= 100 && lowPower
        val isRule2Candidate = !isRule1Plateau && sample.levelPct >= 75 && lowPower

        if (isRule1Plateau) {
            if (s.pendingRunActive) {
                s = finalizePendingRun(s, reachesEndOfSession = false)
            }
            if (s.hasPrevSample && s.prevIsPlateau) {
                val dt = (sample.timestamp - s.prevTimestamp)
                    .coerceIn(0L, BatteryMathEngine.MAX_VALID_INTEGRATION_GAP_MS)
                s = s.copy(plateauExcludedMs = s.plateauExcludedMs + dt)
            }
            return s.copy(
                hasPrevSample = true,
                prevTimestamp = sample.timestamp,
                prevLevelPct = sample.levelPct,
                prevChargeUah = sample.chargeCounterUah,
                prevCurrentUa = sample.currentMicroAmps,
                prevVoltageMv = sample.voltageMv,
                prevPowerW = sample.powerWatts,
                prevIsScreenOn = sample.isScreenOn,
                prevIsPlateau = true
            )
        }

        if (isRule2Candidate) {
            val continuesRun = s.pendingRunActive &&
                sample.levelPct in (s.pendingRunBasePct - 1)..(s.pendingRunBasePct + 1)
            if (s.pendingRunActive && !continuesRun) {
                s = finalizePendingRun(s, reachesEndOfSession = false)
            }
            if (!s.pendingRunActive) {
                // Start a new pending low-power run
                val bridge = if (s.hasPrevSample) computeIntervalContribution(s, sample) else null
                val bridgeClampedDt = if (s.hasPrevSample) {
                    (sample.timestamp - s.prevTimestamp)
                        .coerceIn(0L, BatteryMathEngine.MAX_VALID_INTEGRATION_GAP_MS)
                } else 0L
                s = s.copy(
                    pendingRunActive = true,
                    pendingRunStartTs = sample.timestamp,
                    pendingRunLastTs = sample.timestamp,
                    pendingRunBasePct = sample.levelPct,
                    pendingRunStartUah = sample.chargeCounterUah,
                    pendingRunLastUah = sample.chargeCounterUah,
                    pendingRunStartPowerW = sample.powerWatts ?: 0.0,
                    pendingRunLastPowerW = sample.powerWatts ?: 0.0,
                    pendingRunCount = 1,
                    pendingRunPrevWasPlateau = s.hasPrevSample && s.prevIsPlateau,
                    pendingRunEntryBridgeDtMs = bridgeClampedDt,
                    pendingRunEntryBridgeEnergyJ = bridge?.energyJ ?: 0.0,
                    pendingRunEntryBridgeEnergyOn = bridge?.isScreenOn ?: false,
                    pendingRunEntryBridgeHasEnergy = bridge?.hasEnergy ?: false,
                    pendingRunEntryBridgeMah = bridge?.mah ?: 0.0,
                    pendingRunEntryBridgeHasMah = bridge?.hasMah ?: false,
                    pendingRunEntryBridgeMahOn = bridge?.isScreenOn ?: false,
                    pendingRunInternalPlateauMs = 0L,
                    pendingRunActiveEnergyJ = 0.0,
                    pendingRunActiveCoveredMs = 0L,
                    pendingRunScreenOnEnergyJ = 0.0,
                    pendingRunScreenOnCoveredMs = 0L,
                    pendingRunScreenOffEnergyJ = 0.0,
                    pendingRunScreenOffCoveredMs = 0L,
                    pendingRunCurrentMahIntegrated = 0.0,
                    pendingRunCurrentCoveredMs = 0L,
                    pendingRunScreenOnCurrentMah = 0.0,
                    pendingRunScreenOnCurrentMs = 0L,
                    pendingRunScreenOffCurrentMah = 0.0,
                    pendingRunScreenOffCurrentMs = 0L,
                    pendingRunOverallMinW = null,
                    pendingRunOverallMaxW = null,
                    pendingRunOverallPowerSum = 0.0,
                    pendingRunOverallPowerCount = 0,
                    pendingRunOnMinW = null,
                    pendingRunOnMaxW = null,
                    pendingRunOnPowerSum = 0.0,
                    pendingRunOnPowerCount = 0,
                    pendingRunOffMinW = null,
                    pendingRunOffMaxW = null,
                    pendingRunOffPowerSum = 0.0,
                    pendingRunOffPowerCount = 0,
                    pendingRunPeakCurrentMa = null
                )
                s = addPendingSingleSample(s, curValidPower, curAbsMa, sample.isScreenOn)
            } else {
                // Extend existing pending low-power run
                val interval = computeIntervalContribution(s, sample)
                val internalPlatDt = (sample.timestamp - s.prevTimestamp)
                    .coerceIn(0L, BatteryMathEngine.MAX_VALID_INTEGRATION_GAP_MS)
                s = addPendingSingleSample(s, curValidPower, curAbsMa, sample.isScreenOn)
                s = addPendingInterval(s, interval)
                s = s.copy(
                    pendingRunLastTs = sample.timestamp,
                    pendingRunLastUah = sample.chargeCounterUah,
                    pendingRunLastPowerW = sample.powerWatts ?: 0.0,
                    pendingRunCount = s.pendingRunCount + 1,
                    pendingRunInternalPlateauMs = s.pendingRunInternalPlateauMs + internalPlatDt
                )
            }
            return s.copy(
                hasPrevSample = true,
                prevTimestamp = sample.timestamp,
                prevLevelPct = sample.levelPct,
                prevChargeUah = sample.chargeCounterUah,
                prevCurrentUa = sample.currentMicroAmps,
                prevVoltageMv = sample.voltageMv,
                prevPowerW = sample.powerWatts,
                prevIsScreenOn = sample.isScreenOn,
                prevIsPlateau = false
            )
        }

        // Normal active charging sample
        if (s.pendingRunActive) {
            s = finalizePendingRun(s, reachesEndOfSession = false)
        }
        s = addActiveSingleSample(s, curValidPower, curAbsMa, sample.isScreenOn)
        if (s.hasPrevSample && !s.prevIsPlateau) {
            val interval = computeIntervalContribution(s, sample)
            s = addActiveInterval(s, interval)
        }
        return s.copy(
            hasPrevSample = true,
            prevTimestamp = sample.timestamp,
            prevLevelPct = sample.levelPct,
            prevChargeUah = sample.chargeCounterUah,
            prevCurrentUa = sample.currentMicroAmps,
            prevVoltageMv = sample.voltageMv,
            prevPowerW = sample.powerWatts,
            prevIsScreenOn = sample.isScreenOn,
            prevIsPlateau = false
        )
    }

    private fun isPendingRunPlateau(s: BatterySessionCheckpointEntity, reachesEndOfSession: Boolean): Boolean {
        val runDurationMs = (s.pendingRunLastTs - s.pendingRunStartTs).coerceAtLeast(0L)
        val gainedMah = if (s.pendingRunStartUah != null && s.pendingRunLastUah != null) {
            (s.pendingRunLastUah - s.pendingRunStartUah) / 1000.0
        } else 0.0
        val isFinalZeroDrop = reachesEndOfSession &&
            s.sampleCount >= 2 &&
            s.peakPowerW >= 1.5 &&
            s.pendingRunLastPowerW <= 0.35 &&
            gainedMah < 15.0
        val isEndSafetyPlateau = reachesEndOfSession &&
            gainedMah < 15.0 &&
            ((s.pendingRunCount > 1 && runDurationMs >= 15_000L) ||
                (s.pendingRunLastPowerW <= 0.5 && s.pendingRunCount >= 1 && s.peakPowerW >= 1.5))
        val isMidSessionPause = !reachesEndOfSession &&
            runDurationMs >= 180_000L &&
            gainedMah < 15.0 &&
            (s.pendingRunStartPowerW <= maxOf(0.5, s.peakPowerW * 0.10))
        return isFinalZeroDrop || isEndSafetyPlateau || isMidSessionPause
    }

    private fun clearPendingRun(s: BatterySessionCheckpointEntity, resolvedAsPlateau: Boolean): BatterySessionCheckpointEntity =
        s.copy(
            pendingRunActive = false,
            pendingRunStartTs = 0L,
            pendingRunLastTs = 0L,
            pendingRunBasePct = 0,
            pendingRunStartUah = null,
            pendingRunLastUah = null,
            pendingRunStartPowerW = 0.0,
            pendingRunLastPowerW = 0.0,
            pendingRunCount = 0,
            pendingRunPrevWasPlateau = false,
            pendingRunEntryBridgeDtMs = 0L,
            pendingRunEntryBridgeEnergyJ = 0.0,
            pendingRunEntryBridgeEnergyOn = false,
            pendingRunEntryBridgeHasEnergy = false,
            pendingRunEntryBridgeMah = 0.0,
            pendingRunEntryBridgeHasMah = false,
            pendingRunEntryBridgeMahOn = false,
            pendingRunInternalPlateauMs = 0L,
            pendingRunActiveEnergyJ = 0.0,
            pendingRunActiveCoveredMs = 0L,
            pendingRunScreenOnEnergyJ = 0.0,
            pendingRunScreenOnCoveredMs = 0L,
            pendingRunScreenOffEnergyJ = 0.0,
            pendingRunScreenOffCoveredMs = 0L,
            pendingRunCurrentMahIntegrated = 0.0,
            pendingRunCurrentCoveredMs = 0L,
            pendingRunScreenOnCurrentMah = 0.0,
            pendingRunScreenOnCurrentMs = 0L,
            pendingRunScreenOffCurrentMah = 0.0,
            pendingRunScreenOffCurrentMs = 0L,
            pendingRunOverallMinW = null,
            pendingRunOverallMaxW = null,
            pendingRunOverallPowerSum = 0.0,
            pendingRunOverallPowerCount = 0,
            pendingRunOnMinW = null,
            pendingRunOnMaxW = null,
            pendingRunOnPowerSum = 0.0,
            pendingRunOnPowerCount = 0,
            pendingRunOffMinW = null,
            pendingRunOffMaxW = null,
            pendingRunOffPowerSum = 0.0,
            pendingRunOffPowerCount = 0,
            pendingRunPeakCurrentMa = null,
            prevIsPlateau = resolvedAsPlateau
        )

    private fun finalizePendingRun(
        s: BatterySessionCheckpointEntity,
        reachesEndOfSession: Boolean
    ): BatterySessionCheckpointEntity {
        val asPlateau = isPendingRunPlateau(s, reachesEndOfSession)
        val updated = if (asPlateau) {
            val extraBridge = if (s.pendingRunPrevWasPlateau) s.pendingRunEntryBridgeDtMs else 0L
            s.copy(plateauExcludedMs = s.plateauExcludedMs + extraBridge + s.pendingRunInternalPlateauMs)
        } else {
            foldPendingRunAsActive(s)
        }
        return clearPendingRun(updated, resolvedAsPlateau = asPlateau)
    }

    private fun foldPendingRunAsActive(s: BatterySessionCheckpointEntity): BatterySessionCheckpointEntity {
        var out = s
        if (!s.pendingRunPrevWasPlateau) {
            val dt = s.pendingRunEntryBridgeDtMs
            if (dt > 0L && (s.pendingRunEntryBridgeHasEnergy || s.pendingRunEntryBridgeHasMah)) {
                out = addActiveInterval(
                    out,
                    IntervalContribution(
                        dtMs = dt,
                        isScreenOn = s.pendingRunEntryBridgeEnergyOn || s.pendingRunEntryBridgeMahOn,
                        hasEnergy = s.pendingRunEntryBridgeHasEnergy,
                        energyJ = s.pendingRunEntryBridgeEnergyJ,
                        hasMah = s.pendingRunEntryBridgeHasMah,
                        mah = s.pendingRunEntryBridgeMah
                    )
                )
            }
        }
        return out.copy(
            activeEnergyJ = out.activeEnergyJ + s.pendingRunActiveEnergyJ,
            activeCoveredMs = out.activeCoveredMs + s.pendingRunActiveCoveredMs,
            screenOnEnergyJ = out.screenOnEnergyJ + s.pendingRunScreenOnEnergyJ,
            screenOnCoveredMs = out.screenOnCoveredMs + s.pendingRunScreenOnCoveredMs,
            screenOffEnergyJ = out.screenOffEnergyJ + s.pendingRunScreenOffEnergyJ,
            screenOffCoveredMs = out.screenOffCoveredMs + s.pendingRunScreenOffCoveredMs,
            currentMahIntegrated = out.currentMahIntegrated + s.pendingRunCurrentMahIntegrated,
            currentCoveredMs = out.currentCoveredMs + s.pendingRunCurrentCoveredMs,
            screenOnCurrentMah = out.screenOnCurrentMah + s.pendingRunScreenOnCurrentMah,
            screenOnCurrentMs = out.screenOnCurrentMs + s.pendingRunScreenOnCurrentMs,
            screenOffCurrentMah = out.screenOffCurrentMah + s.pendingRunScreenOffCurrentMah,
            screenOffCurrentMs = out.screenOffCurrentMs + s.pendingRunScreenOffCurrentMs,
            overallMinW = minOpt(out.overallMinW, s.pendingRunOverallMinW),
            overallMaxW = maxOpt(out.overallMaxW, s.pendingRunOverallMaxW),
            overallPowerSum = out.overallPowerSum + s.pendingRunOverallPowerSum,
            overallPowerCount = out.overallPowerCount + s.pendingRunOverallPowerCount,
            onMinW = minOpt(out.onMinW, s.pendingRunOnMinW),
            onMaxW = maxOpt(out.onMaxW, s.pendingRunOnMaxW),
            onPowerSum = out.onPowerSum + s.pendingRunOnPowerSum,
            onPowerCount = out.onPowerCount + s.pendingRunOnPowerCount,
            offMinW = minOpt(out.offMinW, s.pendingRunOffMinW),
            offMaxW = maxOpt(out.offMaxW, s.pendingRunOffMaxW),
            offPowerSum = out.offPowerSum + s.pendingRunOffPowerSum,
            offPowerCount = out.offPowerCount + s.pendingRunOffPowerCount,
            peakCurrentMa = maxOpt(out.peakCurrentMa, s.pendingRunPeakCurrentMa)
        )
    }

    private data class IntervalContribution(
        val dtMs: Long,
        val isScreenOn: Boolean,
        val hasEnergy: Boolean,
        val energyJ: Double,
        val hasMah: Boolean,
        val mah: Double
    )

    private fun computeIntervalContribution(
        prevState: BatterySessionCheckpointEntity,
        cur: RawBatterySampleEntity
    ): IntervalContribution? {
        val dt = cur.timestamp - prevState.prevTimestamp
        if (dt <= 0L || dt > BatteryMathEngine.MAX_VALID_INTEGRATION_GAP_MS) return null
        val p1 = prevState.prevPowerW?.takeIf { it >= 0.0 }
        val p2 = cur.powerWatts?.takeIf { it >= 0.0 }
        val hasEnergy = p1 != null && p2 != null
        val eJ = if (hasEnergy) 0.5 * (p1 + p2) * (dt / 1000.0) else 0.0

        val i1 = prevState.prevCurrentUa?.let { abs(it) / 1000.0 }
        val i2 = cur.currentMicroAmps?.let { abs(it) / 1000.0 }
        val stepMah: Double? = when {
            i1 != null && i2 != null -> 0.5 * (i1 + i2) * (dt / 3_600_000.0)
            hasEnergy -> {
                val v1 = prevState.prevVoltageMv?.takeIf { it > 0 }?.div(1000.0)
                val v2 = cur.voltageMv?.takeIf { it > 0 }?.div(1000.0)
                val avgV = when {
                    v1 != null && v2 != null -> 0.5 * (v1 + v2)
                    v1 != null -> v1
                    v2 != null -> v2
                    else -> null
                }
                if (avgV != null && avgV > 0.0) eJ / (avgV * 3.6) else null
            }
            else -> null
        }
        return IntervalContribution(
            dtMs = dt,
            isScreenOn = prevState.prevIsScreenOn,
            hasEnergy = hasEnergy,
            energyJ = eJ,
            hasMah = stepMah != null,
            mah = stepMah ?: 0.0
        )
    }

    private fun addActiveSingleSample(
        s: BatterySessionCheckpointEntity,
        validPowerW: Double?,
        absMa: Double?,
        isScreenOn: Boolean
    ): BatterySessionCheckpointEntity {
        var out = s
        if (validPowerW != null) {
            out = out.copy(
                overallMinW = minOpt(out.overallMinW, validPowerW),
                overallMaxW = maxOpt(out.overallMaxW, validPowerW),
                overallPowerSum = out.overallPowerSum + validPowerW,
                overallPowerCount = out.overallPowerCount + 1,
                onMinW = if (isScreenOn) minOpt(out.onMinW, validPowerW) else out.onMinW,
                onMaxW = if (isScreenOn) maxOpt(out.onMaxW, validPowerW) else out.onMaxW,
                onPowerSum = if (isScreenOn) out.onPowerSum + validPowerW else out.onPowerSum,
                onPowerCount = if (isScreenOn) out.onPowerCount + 1 else out.onPowerCount,
                offMinW = if (!isScreenOn) minOpt(out.offMinW, validPowerW) else out.offMinW,
                offMaxW = if (!isScreenOn) maxOpt(out.offMaxW, validPowerW) else out.offMaxW,
                offPowerSum = if (!isScreenOn) out.offPowerSum + validPowerW else out.offPowerSum,
                offPowerCount = if (!isScreenOn) out.offPowerCount + 1 else out.offPowerCount
            )
        }
        if (absMa != null) {
            out = out.copy(peakCurrentMa = maxOpt(out.peakCurrentMa, absMa))
        }
        return out
    }

    private fun addPendingSingleSample(
        s: BatterySessionCheckpointEntity,
        validPowerW: Double?,
        absMa: Double?,
        isScreenOn: Boolean
    ): BatterySessionCheckpointEntity {
        var out = s
        if (validPowerW != null) {
            out = out.copy(
                pendingRunOverallMinW = minOpt(out.pendingRunOverallMinW, validPowerW),
                pendingRunOverallMaxW = maxOpt(out.pendingRunOverallMaxW, validPowerW),
                pendingRunOverallPowerSum = out.pendingRunOverallPowerSum + validPowerW,
                pendingRunOverallPowerCount = out.pendingRunOverallPowerCount + 1,
                pendingRunOnMinW = if (isScreenOn) minOpt(out.pendingRunOnMinW, validPowerW) else out.pendingRunOnMinW,
                pendingRunOnMaxW = if (isScreenOn) maxOpt(out.pendingRunOnMaxW, validPowerW) else out.pendingRunOnMaxW,
                pendingRunOnPowerSum = if (isScreenOn) out.pendingRunOnPowerSum + validPowerW else out.pendingRunOnPowerSum,
                pendingRunOnPowerCount = if (isScreenOn) out.pendingRunOnPowerCount + 1 else out.pendingRunOnPowerCount,
                pendingRunOffMinW = if (!isScreenOn) minOpt(out.pendingRunOffMinW, validPowerW) else out.pendingRunOffMinW,
                pendingRunOffMaxW = if (!isScreenOn) maxOpt(out.pendingRunOffMaxW, validPowerW) else out.pendingRunOffMaxW,
                pendingRunOffPowerSum = if (!isScreenOn) out.pendingRunOffPowerSum + validPowerW else out.pendingRunOffPowerSum,
                pendingRunOffPowerCount = if (!isScreenOn) out.pendingRunOffPowerCount + 1 else out.pendingRunOffPowerCount
            )
        }
        if (absMa != null) {
            out = out.copy(pendingRunPeakCurrentMa = maxOpt(out.pendingRunPeakCurrentMa, absMa))
        }
        return out
    }

    private fun addActiveInterval(
        s: BatterySessionCheckpointEntity,
        interval: IntervalContribution?
    ): BatterySessionCheckpointEntity {
        if (interval == null) return s
        var out = s
        if (interval.hasEnergy) {
            out = out.copy(
                activeEnergyJ = out.activeEnergyJ + interval.energyJ,
                activeCoveredMs = out.activeCoveredMs + interval.dtMs,
                screenOnEnergyJ = if (interval.isScreenOn) out.screenOnEnergyJ + interval.energyJ else out.screenOnEnergyJ,
                screenOnCoveredMs = if (interval.isScreenOn) out.screenOnCoveredMs + interval.dtMs else out.screenOnCoveredMs,
                screenOffEnergyJ = if (!interval.isScreenOn) out.screenOffEnergyJ + interval.energyJ else out.screenOffEnergyJ,
                screenOffCoveredMs = if (!interval.isScreenOn) out.screenOffCoveredMs + interval.dtMs else out.screenOffCoveredMs
            )
        }
        if (interval.hasMah) {
            out = out.copy(
                currentMahIntegrated = out.currentMahIntegrated + interval.mah,
                currentCoveredMs = out.currentCoveredMs + interval.dtMs,
                screenOnCurrentMah = if (interval.isScreenOn) out.screenOnCurrentMah + interval.mah else out.screenOnCurrentMah,
                screenOnCurrentMs = if (interval.isScreenOn) out.screenOnCurrentMs + interval.dtMs else out.screenOnCurrentMs,
                screenOffCurrentMah = if (!interval.isScreenOn) out.screenOffCurrentMah + interval.mah else out.screenOffCurrentMah,
                screenOffCurrentMs = if (!interval.isScreenOn) out.screenOffCurrentMs + interval.dtMs else out.screenOffCurrentMs
            )
        }
        return out
    }

    private fun addPendingInterval(
        s: BatterySessionCheckpointEntity,
        interval: IntervalContribution?
    ): BatterySessionCheckpointEntity {
        if (interval == null) return s
        var out = s
        if (interval.hasEnergy) {
            out = out.copy(
                pendingRunActiveEnergyJ = out.pendingRunActiveEnergyJ + interval.energyJ,
                pendingRunActiveCoveredMs = out.pendingRunActiveCoveredMs + interval.dtMs,
                pendingRunScreenOnEnergyJ = if (interval.isScreenOn) out.pendingRunScreenOnEnergyJ + interval.energyJ else out.pendingRunScreenOnEnergyJ,
                pendingRunScreenOnCoveredMs = if (interval.isScreenOn) out.pendingRunScreenOnCoveredMs + interval.dtMs else out.pendingRunScreenOnCoveredMs,
                pendingRunScreenOffEnergyJ = if (!interval.isScreenOn) out.pendingRunScreenOffEnergyJ + interval.energyJ else out.pendingRunScreenOffEnergyJ,
                pendingRunScreenOffCoveredMs = if (!interval.isScreenOn) out.pendingRunScreenOffCoveredMs + interval.dtMs else out.pendingRunScreenOffCoveredMs
            )
        }
        if (interval.hasMah) {
            out = out.copy(
                pendingRunCurrentMahIntegrated = out.pendingRunCurrentMahIntegrated + interval.mah,
                pendingRunCurrentCoveredMs = out.pendingRunCurrentCoveredMs + interval.dtMs,
                pendingRunScreenOnCurrentMah = if (interval.isScreenOn) out.pendingRunScreenOnCurrentMah + interval.mah else out.pendingRunScreenOnCurrentMah,
                pendingRunScreenOnCurrentMs = if (interval.isScreenOn) out.pendingRunScreenOnCurrentMs + interval.dtMs else out.pendingRunScreenOnCurrentMs,
                pendingRunScreenOffCurrentMah = if (!interval.isScreenOn) out.pendingRunScreenOffCurrentMah + interval.mah else out.pendingRunScreenOffCurrentMah,
                pendingRunScreenOffCurrentMs = if (!interval.isScreenOn) out.pendingRunScreenOffCurrentMs + interval.dtMs else out.pendingRunScreenOffCurrentMs
            )
        }
        return out
    }

    /**
     * Materializes the exact [ChargingPowerBreakdown] snapshot corresponding to [checkpoint],
     * applying end-of-session plateau rules to any active pending charging run without mutating
     * committed state.
     */
    fun toBreakdown(checkpoint: BatterySessionCheckpointEntity): ChargingPowerBreakdown {
        val avgTempC = if (checkpoint.tempCount > 0) checkpoint.tempSumC / checkpoint.tempCount else null
        if (checkpoint.sampleCount == 0) {
            return ChargingPowerBreakdown(
                null, null, null, null, null, null, null, null, null,
                plateauExcludedMs = 0L,
                plateauUncertain = checkpoint.isCharging
            )
        }

        val resolved = if (checkpoint.pendingRunActive) {
            finalizePendingRun(checkpoint, reachesEndOfSession = true)
        } else {
            checkpoint
        }

        val hasAnyNonNullPower = resolved.overallPowerCount > 0 ||
            checkpoint.overallPowerCount > 0 ||
            checkpoint.pendingRunOverallPowerCount > 0 ||
            checkpoint.peakPowerW > 0.0 ||
            (checkpoint.isCharging && checkpoint.prevIsPlateau && checkpoint.prevPowerW != null && checkpoint.prevPowerW >= 0.0)
        if (!hasAnyNonNullPower) {
            return ChargingPowerBreakdown(
                null, null, null, null, null, null, null, null, null,
                plateauExcludedMs = 0L,
                plateauUncertain = checkpoint.isCharging,
                avgTempC = avgTempC
            )
        }

        val overallAvgW = when {
            resolved.activeCoveredMs > 0L -> resolved.activeEnergyJ / (resolved.activeCoveredMs / 1000.0)
            resolved.overallPowerCount > 0 -> resolved.overallPowerSum / resolved.overallPowerCount
            else -> null
        }
        val screenOnAvgW = when {
            resolved.screenOnCoveredMs > 0L -> resolved.screenOnEnergyJ / (resolved.screenOnCoveredMs / 1000.0)
            resolved.onPowerCount > 0 -> resolved.onPowerSum / resolved.onPowerCount
            else -> null
        }
        val screenOffAvgW = when {
            resolved.screenOffCoveredMs > 0L -> resolved.screenOffEnergyJ / (resolved.screenOffCoveredMs / 1000.0)
            resolved.offPowerCount > 0 -> resolved.offPowerSum / resolved.offPowerCount
            else -> null
        }
        val activeCurrentMa = if (resolved.currentCoveredMs >= 1000L) {
            resolved.currentMahIntegrated / (resolved.currentCoveredMs / 3_600_000.0)
        } else null
        val screenOnRateMahPerHr = if (resolved.screenOnCurrentMs >= 1000L) {
            resolved.screenOnCurrentMah / (resolved.screenOnCurrentMs / 3_600_000.0)
        } else null
        val screenOffRateMahPerHr = if (resolved.screenOffCurrentMs >= 1000L) {
            resolved.screenOffCurrentMah / (resolved.screenOffCurrentMs / 3_600_000.0)
        } else null

        return ChargingPowerBreakdown(
            screenOnMinW = resolved.onMinW,
            screenOnAvgW = screenOnAvgW,
            screenOnMaxW = resolved.onMaxW,
            screenOffMinW = resolved.offMinW,
            screenOffAvgW = screenOffAvgW,
            screenOffMaxW = resolved.offMaxW,
            overallMinW = resolved.overallMinW,
            overallAvgW = overallAvgW,
            overallMaxW = resolved.overallMaxW,
            plateauExcludedMs = resolved.plateauExcludedMs,
            plateauUncertain = checkpoint.isCharging && checkpoint.sampleCount < 2,
            activeEnergyJ = if (resolved.activeCoveredMs > 0L) resolved.activeEnergyJ else null,
            activeCurrentMa = activeCurrentMa,
            activeCoveredMs = resolved.activeCoveredMs,
            avgTempC = avgTempC,
            screenOnMah = if (resolved.screenOnCurrentMs > 0L) resolved.screenOnCurrentMah else null,
            screenOffMah = if (resolved.screenOffCurrentMs > 0L) resolved.screenOffCurrentMah else null,
            screenOnEnergyJ = if (resolved.screenOnCoveredMs > 0L) resolved.screenOnEnergyJ else null,
            screenOffEnergyJ = if (resolved.screenOffCoveredMs > 0L) resolved.screenOffEnergyJ else null,
            screenOnCoveredMs = resolved.screenOnCoveredMs,
            screenOffCoveredMs = resolved.screenOffCoveredMs,
            screenOnRateMahPerHr = screenOnRateMahPerHr,
            screenOffRateMahPerHr = screenOffRateMahPerHr,
            minTempC = resolved.minTempC,
            maxTempC = resolved.maxTempC,
            minVoltageV = resolved.minVoltageV,
            maxVoltageV = resolved.maxVoltageV,
            peakCurrentMa = resolved.peakCurrentMa
        )
    }

    /**
     * Compares incremental breakdown vs full-scan verifier breakdown on session finalize.
     */
    fun compareWithFullScan(
        incremental: ChargingPowerBreakdown,
        fullScan: ChargingPowerBreakdown
    ): DriftReport {
        val diffs = mutableListOf<String>()
        fun checkDouble(label: String, a: Double?, b: Double?, eps: Double) {
            if (a == null && b == null) return
            if (a == null || b == null || abs(a - b) > eps) {
                diffs.add("$label(inc=$a, full=$b)")
            }
        }
        checkDouble("overallAvgW", incremental.overallAvgW, fullScan.overallAvgW, DRIFT_EPSILON_W)
        checkDouble("activeEnergyJ", incremental.activeEnergyJ, fullScan.activeEnergyJ, DRIFT_EPSILON_ENERGY_J)
        checkDouble("screenOnEnergyJ", incremental.screenOnEnergyJ, fullScan.screenOnEnergyJ, DRIFT_EPSILON_ENERGY_J)
        checkDouble("screenOffEnergyJ", incremental.screenOffEnergyJ, fullScan.screenOffEnergyJ, DRIFT_EPSILON_ENERGY_J)
        checkDouble("activeCurrentMa", incremental.activeCurrentMa, fullScan.activeCurrentMa, DRIFT_EPSILON_MA)
        if (incremental.plateauExcludedMs != fullScan.plateauExcludedMs) {
            diffs.add("plateauExcludedMs(inc=${incremental.plateauExcludedMs}, full=${fullScan.plateauExcludedMs})")
        }
        return DriftReport(
            hasDrift = diffs.isNotEmpty(),
            summary = if (diffs.isEmpty()) "exact" else diffs.joinToString(", ")
        )
    }
}
