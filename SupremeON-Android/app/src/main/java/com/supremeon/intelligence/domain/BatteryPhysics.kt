package com.supremeon.intelligence.domain

import kotlin.math.abs

object BatteryPhysics {
    const val TWO_MINUTES_MS = 120_000L

    fun computePowerWatts(voltageV: Double, currentMa: Double): Double {
        if (voltageV <= 0.0) return 0.0
        return abs(voltageV * (currentMa / 1000.0))
    }

    fun computeScreenOffDischargeMah(
        remainingBeforeMah: Double?,
        remainingAfterMah: Double?,
        hadChargingInterruption: Boolean
    ): Double? {
        if (hadChargingInterruption || remainingBeforeMah == null || remainingAfterMah == null) return null
        val delta = remainingBeforeMah - remainingAfterMah
        return if (delta >= 0.0) delta else null
    }

    fun estimateCapacityMah(
        initialPct: Double,
        finalPct: Double,
        initialRemainingMah: Double?,
        finalRemainingMah: Double?,
        isCharging: Boolean
    ): Double? {
        if (initialRemainingMah == null || finalRemainingMah == null) return null
        val pctDelta = if (isCharging) finalPct - initialPct else initialPct - finalPct
        val mahDelta = if (isCharging) finalRemainingMah - initialRemainingMah else initialRemainingMah - finalRemainingMah
        if (abs(pctDelta) < 20.0 || pctDelta <= 0.0 || mahDelta <= 0.0) return null
        return (mahDelta / pctDelta) * 100.0
    }

    fun shouldContinueLogicalSession(
        prevType: String,
        prevEndTs: Long,
        nextType: String,
        nextStartTs: Long
    ): Boolean {
        return prevType == nextType && (nextStartTs - prevEndTs) in 0L..TWO_MINUTES_MS
    }

    fun estimateRemainingRuntimeSec(
        remainingMah: Double?,
        voltageV: Double,
        avgPowerW: Double?
    ): Long? {
        if (remainingMah == null || avgPowerW == null || remainingMah <= 0 || voltageV <= 0 || avgPowerW <= 0.05) {
            return null
        }
        val remainingEnergyJ = remainingMah * voltageV * 3.6
        return (remainingEnergyJ / avgPowerW).toLong()
    }

    fun formatDurationFull(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return when {
            h > 0 -> "${h}h ${m}m ${s}s"
            m > 0 -> "${m}m ${s}s"
            else -> "${s}s"
        }
    }

    fun formatTimerHms(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return "%02d:%02d:%02d".format(h, m, s)
    }
}
