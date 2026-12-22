package com.example.domain

import android.os.BatteryManager
import com.example.data.db.SessionTypes
import kotlin.math.abs

/**
 * Pure, deterministic state machine implementing the strict 2-minute (120-second)
 * Charging / Discharging Session Continuity Rule:
 * - Same direction returns within <= 120 seconds (measured strictly via timestamps):
 *   resume the original session retaining its exact ID and accumulated statistics,
 *   WITHOUT counting the opposite-direction interruption toward duration, mAh, or energy.
 * - Same direction returns after > 120 seconds:
 *   keep the previous session permanently completed and create a new session with a new ID.
 * - Repeated Android power-state broadcasts in the same direction NEVER create duplicate sessions.
 */
object SessionContinuityEngine {

    const val CONTINUITY_WINDOW_MS: Long = 120_000L

    enum class Action {
        RESUME_EXISTING,
        CREATE_NEW
    }

    data class TransitionDecision(
        val action: Action,
        val gapMs: Long
    )

    enum class StartupAction {
        /**
         * The unfinalized session in DB matches the current hardware direction AND
         * the unobserved gap since its last recorded sample is <= 120 seconds.
         * Keep the exact same session ID and accumulated statistics without counting the gap.
         */
        RESUME_UNFINALIZED_IN_PLACE,

        /**
         * Either the direction changed while the app/service was closed, OR the unobserved
         * gap exceeded 120 seconds. Finalize the stale session at its true lastObservedTimestampMs
         * (NOT nowMs) and then run normal evaluateTransition for the current direction.
         */
        FINALIZE_STALE_AND_EVALUATE
    }

    data class StartupRecoveryDecision(
        val action: StartupAction,
        val unobservedGapMs: Long
    )

    /**
     * Resolves whether the device is in CHARGING or DISCHARGING direction using Android
     * BatteryManager status and external power source (never relying solely on fuel-gauge
     * current sign, which varies across OEMs).
     */
    fun resolveChargingDirection(
        batteryStatus: Int,
        powerSource: String,
        currentMicroAmps: Long? = null,
        currentSessionType: String? = null,
        broadcastDirectionHint: String? = null
    ): String {
        if (broadcastDirectionHint == SessionTypes.CHARGING || broadcastDirectionHint == SessionTypes.DISCHARGING) {
            return broadcastDirectionHint
        }
        val externallyPowered = powerSource != "BATTERY" && powerSource.isNotBlank()
        return when (batteryStatus) {
            BatteryManager.BATTERY_STATUS_CHARGING,
            BatteryManager.BATTERY_STATUS_FULL -> SessionTypes.CHARGING
            BatteryManager.BATTERY_STATUS_DISCHARGING -> {
                if (externallyPowered && currentSessionType == SessionTypes.CHARGING && abs(currentMicroAmps ?: 0L) < 200_000L) {
                    SessionTypes.CHARGING
                } else {
                    SessionTypes.DISCHARGING
                }
            }
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> {
                if (externallyPowered) SessionTypes.CHARGING else SessionTypes.DISCHARGING
            }
            else -> {
                if (externallyPowered) {
                    SessionTypes.CHARGING
                } else {
                    currentSessionType ?: SessionTypes.DISCHARGING
                }
            }
        }
    }

    /**
     * Resolves the true last-observed timestamp for any battery session (finalized or unfinalized).
     * For finalized sessions, uses the recorded endTime.
     * For unfinalized sessions (endTime == null, e.g. after app close / process kill), derives the
     * last active timestamp from the latest raw sample or startTime + durationMs + totalGapMs,
     * clamped to [startTimeMs, nowMs], so continuity evaluation NEVER sees a null end timestamp.
     */
    fun resolveEffectiveLastTimestampMs(
        startTimeMs: Long,
        endTimeMs: Long?,
        durationMs: Long,
        totalGapMs: Long,
        latestSampleTimestampMs: Long?,
        nowMs: Long
    ): Long {
        if (endTimeMs != null && endTimeMs > 0L) {
            return endTimeMs
        }
        val estimatedEnd = startTimeMs + durationMs.coerceAtLeast(0L) + totalGapMs.coerceAtLeast(0L)
        val bestObserved = maxOf(latestSampleTimestampMs ?: 0L, estimatedEnd, startTimeMs)
        val upperBound = maxOf(startTimeMs, nowMs)
        return bestObserved.coerceIn(startTimeMs, upperBound)
    }

    /**
     * Evaluates an unfinalized session restored from SQLite after app/service restart or
     * process interruption using the exact same strict 120-second timestamp rule.
     */
    fun evaluateStartupRecovery(
        restoredSessionType: String,
        lastObservedTimestampMs: Long,
        currentDirection: String,
        nowMs: Long,
        continuityWindowMs: Long = CONTINUITY_WINDOW_MS
    ): StartupRecoveryDecision {
        val unobservedGapMs = (nowMs - lastObservedTimestampMs).coerceAtLeast(0L)
        return if (
            restoredSessionType == currentDirection &&
            lastObservedTimestampMs > 0L &&
            unobservedGapMs in 0L..continuityWindowMs
        ) {
            StartupRecoveryDecision(StartupAction.RESUME_UNFINALIZED_IN_PLACE, unobservedGapMs)
        } else {
            StartupRecoveryDecision(StartupAction.FINALIZE_STALE_AND_EVALUATE, unobservedGapMs)
        }
    }

    /**
     * Evaluates whether a newly entered direction should resume the latest session of the
     * same type (interruption gap <= 120,000 ms) or create a brand-new session (> 120,000 ms).
     */
    fun evaluateTransition(
        desiredType: String,
        latestSameTypeSessionId: Long?,
        latestSameTypeEndTimeMs: Long?,
        nowMs: Long,
        continuityWindowMs: Long = CONTINUITY_WINDOW_MS
    ): TransitionDecision {
        if (latestSameTypeSessionId == null || latestSameTypeEndTimeMs == null || latestSameTypeEndTimeMs <= 0L) {
            return TransitionDecision(Action.CREATE_NEW, 0L)
        }
        val gapMs = nowMs - latestSameTypeEndTimeMs
        return if (gapMs in 0L..continuityWindowMs) {
            TransitionDecision(Action.RESUME_EXISTING, gapMs)
        } else {
            TransitionDecision(Action.CREATE_NEW, gapMs.coerceAtLeast(0L))
        }
    }

    /**
     * Computes segment-isolated duration so opposite-direction interruptions are NEVER counted
     * toward the resumed session's duration.
     */
    fun computeSegmentIsolatedDurationMs(
        baseDurationMs: Long,
        segmentStartMs: Long,
        nowMs: Long
    ): Long {
        val currentSegMs = if (segmentStartMs > 0L && nowMs > segmentStartMs) {
            nowMs - segmentStartMs
        } else 0L
        return baseDurationMs.coerceAtLeast(0L) + currentSegMs
    }

    /**
     * Computes segment-isolated charge delta (mAh) so an opposite-direction interruption
     * (e.g., brief unplug during charging or brief plug-in during discharging) NEVER
     * subtracts from or contaminates the resumed session's accumulated mAh.
     */
    fun computeSegmentIsolatedDeltaMah(
        baseDeltaMah: Double?,
        segmentStartChargeMah: Double?,
        currentChargeMah: Double?,
        isCharging: Boolean,
        fallbackAccumulatedMah: Double?
    ): Double? {
        if (segmentStartChargeMah != null && currentChargeMah != null &&
            segmentStartChargeMah > 0.0 && currentChargeMah > 0.0
        ) {
            val segDelta = if (isCharging) {
                (currentChargeMah - segmentStartChargeMah).coerceAtLeast(0.0)
            } else {
                (segmentStartChargeMah - currentChargeMah).coerceAtLeast(0.0)
            }
            return (baseDeltaMah ?: 0.0).coerceAtLeast(0.0) + segDelta
        }
        return fallbackAccumulatedMah
    }
}
