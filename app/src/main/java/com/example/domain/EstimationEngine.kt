package com.example.domain

import com.example.data.db.AppEstimationProfileEntity
import com.example.data.db.DeviceEstimationProfileEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.EstimatedTrueBatteryAppEntity
import com.example.data.db.EstimatedTrueBatteryDeviceEntity
import com.example.data.db.EstimationSourceTiers
import com.example.data.db.EstimationStatuses
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.TrueBatteryHourlyAppEntity
import com.example.data.db.TrueBatteryHourlyDeviceEntity
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

data class EstimationConfig(
    val halfLifeDays: Double = 21.0,
    val shrinkageK: Double = 1.5,
    val minBaselineDays: Int = 1,
    val minBaselineFgHours: Double = 0.5,
    val minConfidence: Double = 0.25,
    val maxConfidence: Double = 1.0,
    val maxHourlyDischargeMultiplier: Double = 1.1,
    val profileChangeRelThreshold: Double = 0.01,
    val shareChangeAbsThresholdPct: Double = 0.25,
    val defaultVoltageMv: Double = 3850.0,
    val defaultJoulesPerMah: Double = 3.85 * 3.6, // 13.86 J/mAh
    val defaultScreenOnMahPerHour: Double = 450.0,
    val defaultScreenOffMahPerHour: Double = 45.0,
    val defaultCpuFrac: Double = 0.45,
    val defaultGpuFrac: Double = 0.15,
    val defaultNetworkFrac: Double = 0.18,
    val defaultWakelockFrac: Double = 0.08,
    val defaultOtherFrac: Double = 0.14
)

data class EstimationStatus(
    val status: String = EstimationStatuses.IDLE,
    val lastRunAtMs: Long = 0L,
    val appsProfiled: Int = 0,
    val rowsWritten: Int = 0,
    val avgConfidence: Double = 0.0,
    val lastTrigger: String = "",
    val lastError: String? = null
) {
    val confidenceLabel: String
        get() = when {
            avgConfidence >= 0.72 -> "High"
            avgConfidence >= 0.45 -> "Medium"
            else -> "Low"
        }
}

data class OsNetworkHourBytes(
    val wifiRxBytes: Long?,
    val wifiTxBytes: Long?,
    val mobileRxBytes: Long?,
    val mobileTxBytes: Long?
) {
    val hasAnyValue: Boolean
        get() = wifiRxBytes != null || wifiTxBytes != null || mobileRxBytes != null || mobileTxBytes != null
}

/**
 * OS-recovered network totals for one local hour from Android NetworkStatsManager
 * (queryDetails with querySummary fallback).
 * Stored per-UID and device-wide so shared UIDs are never double-counted and network
 * usage is NEVER statistically estimated.
 */
data class OsNetworkHourSnapshot(
    val deviceWifiRxBytes: Long?,
    val deviceWifiTxBytes: Long?,
    val deviceMobileRxBytes: Long?,
    val deviceMobileTxBytes: Long?,
    val byUid: Map<Int, OsNetworkHourBytes> = emptyMap(),
    val byPackage: Map<String, OsNetworkHourBytes> = emptyMap(),
    /** True only when the corresponding device-wide querySummaryForDevice call succeeded. */
    val hasAuthoritativeDeviceWifiTotals: Boolean = false,
    val hasAuthoritativeDeviceMobileTotals: Boolean = false,
    /** True only when the UID query completed for the entire hour/transport. */
    val hasCompleteWifiUidAttribution: Boolean = false,
    val hasCompleteMobileUidAttribution: Boolean = false
) {
    val hasDeviceBytes: Boolean
        get() = deviceWifiRxBytes != null || deviceWifiTxBytes != null ||
            deviceMobileRxBytes != null || deviceMobileTxBytes != null
}

data class MeasuredNetFields(
    val hasWifiRx: Boolean,
    val hasWifiTx: Boolean,
    val hasMobileRx: Boolean,
    val hasMobileTx: Boolean
)

data class EstimationBaselineInput(
    val measuredHourlyApps: List<HourlyAppAggregateEntity>,
    val measuredHourlyDevices: List<HourlyDeviceAggregateEntity>,
    val measuredTrueBatteryApps: List<TrueBatteryHourlyAppEntity>,
    val measuredTrueBatteryDevices: List<TrueBatteryHourlyDeviceEntity>,
    val capacityMahUsed: Double,
    val nowMs: Long,
    val packageCategories: Map<String, String> = emptyMap(),
    val packageUids: Map<String, Int> = emptyMap()
)

data class AppPrior(
    val mahPerFgHour: Double,
    val joulesPerMah: Double,
    val bgMahPerFgMah: Double,
    val cpuFrac: Double,
    val gpuFrac: Double,
    val networkFrac: Double,
    val wakelockFrac: Double,
    val otherFrac: Double,
    val cpuMsPerFgHour: Double,
    val wakelockMsPerFgHour: Double,
    val wifiRxPerFgHour: Double,
    val wifiTxPerFgHour: Double,
    val mobileRxPerFgHour: Double,
    val mobileTxPerFgHour: Double,
    val launchesPerSession: Double
)

data class EstimationProfileSet(
    val status: String,
    val appProfiles: Map<String, AppEstimationProfileEntity>,
    val deviceProfile: DeviceEstimationProfileEntity?,
    val globalPrior: AppPrior,
    val categoryPriors: Map<String, AppPrior>,
    val weightedFgHours: Double,
    val baselineDistinctDays: Int
)

data class EstimationHourResult(
    val appRows: List<EstimatedHourlyAppEntity>,
    val deviceRows: List<EstimatedHourlyDeviceEntity>,
    val tbAppRows: List<EstimatedTrueBatteryAppEntity>,
    val tbDeviceRows: List<EstimatedTrueBatteryDeviceEntity>,
    val dailyRows: List<EstimatedDailyEntity>
)

/**
 * Pure Kotlin, deterministic estimation engine for recovered screen-time periods.
 * Zero Android dependencies. Reads ONLY measured baseline tables and NEVER writes to them.
 */
object EstimationEngine {
    const val MODEL_VERSION = 2
    private const val ONE_HOUR_MS = 3_600_000.0
    private const val MS_PER_DAY = 86_400_000.0

    /**
     * Shared read-time battery percentage conversion for both measured and estimated mAh.
     * Battery percentage is NEVER stored in estimated tables.
     */
    fun computeBatteryPct(mah: Double?, capacityMah: Double?): Double? {
        if (mah == null || capacityMah == null || !mah.isFinite() || !capacityMah.isFinite()) return null
        if (capacityMah <= 0.0) return null
        return (mah.coerceAtLeast(0.0) / capacityMah) * 100.0
    }

    /**
     * Exponential recency decay weight: w = 0.5 ^ (ageDays / halfLifeDays).
     */
    fun recencyWeight(rowEpochMs: Long, nowMs: Long, halfLifeDays: Double): Double {
        val ageDays = ((nowMs - rowEpochMs).coerceAtLeast(0L)).toDouble() / MS_PER_DAY
        val safeHalfLife = halfLifeDays.coerceAtLeast(0.5)
        return 0.5.pow(ageDays / safeHalfLife)
    }

    /**
     * Deterministic confidence score: clamp(0.25 + 0.75 * min(1, sampleHours/3) * min(1, distinctDays/3), 0.25, 1.0).
     */
    fun computeConfidence(sampleHours: Double, distinctDays: Int, config: EstimationConfig = EstimationConfig()): Double {
        val hFactor = (sampleHours.coerceAtLeast(0.0) / 3.0).coerceIn(0.0, 1.0)
        val dFactor = (distinctDays.coerceAtLeast(0).toDouble() / 3.0).coerceIn(0.0, 1.0)
        return (config.minConfidence + (config.maxConfidence - config.minConfidence) * hFactor * dFactor)
            .coerceIn(config.minConfidence, config.maxConfidence)
    }

    /**
     * Bayesian shrinkage blend toward category or global prior:
     * rate = (n * appRate + k * prior) / (n + k)
     */
    fun shrinkTowardPrior(appRate: Double, prior: Double, weightedHoursN: Double, shrinkageK: Double): Double {
        val n = weightedHoursN.coerceAtLeast(0.0)
        val k = shrinkageK.coerceAtLeast(0.0)
        if (n + k <= 0.0) return prior
        return (n * appRate + k * prior) / (n + k)
    }

    fun normalizeFiveFractions(
        cpu: Double,
        gpu: Double,
        network: Double,
        wakelock: Double,
        other: Double,
        config: EstimationConfig = EstimationConfig()
    ): List<Double> {
        val c = cpu.coerceAtLeast(0.0)
        val g = gpu.coerceAtLeast(0.0)
        val n = network.coerceAtLeast(0.0)
        val w = wakelock.coerceAtLeast(0.0)
        val o = other.coerceAtLeast(0.0)
        val sum = c + g + n + w + o
        if (!sum.isFinite() || sum <= 1e-9) {
            val dSum = (config.defaultCpuFrac + config.defaultGpuFrac + config.defaultNetworkFrac +
                config.defaultWakelockFrac + config.defaultOtherFrac).coerceAtLeast(1e-9)
            return listOf(
                config.defaultCpuFrac / dSum,
                config.defaultGpuFrac / dSum,
                config.defaultNetworkFrac / dSum,
                config.defaultWakelockFrac / dSum,
                config.defaultOtherFrac / dSum
            )
        }
        return listOf(c / sum, g / sum, n / sum, w / sum, o / sum)
    }

    private fun isValidMeasuredQuality(q: String): Boolean =
        q != MeasurementQuality.UNAVAILABLE &&
            q != MeasurementQuality.RECOVERED &&
            q != MeasurementQuality.RECOVERY_ESTIMATED

    fun computeProfiles(
        input: EstimationBaselineInput,
        config: EstimationConfig = EstimationConfig()
    ): EstimationProfileSet {
        // Guard: NEVER include UNAVAILABLE, RECOVERED, RECOVERY_ESTIMATED, null/zero mAh, or > 1h/hr rows.
        val validApps = input.measuredHourlyApps.filter { row ->
            isValidMeasuredQuality(row.measurementQuality) &&
                row.totalForegroundMs in 1L..3_600_000L &&
                row.onBatteryForegroundMs in 1L..3_600_000L &&
                row.attributedMah != null &&
                row.attributedMah.isFinite() &&
                row.attributedMah > 0.0
        }

        val validDevices = input.measuredHourlyDevices.filter { row ->
            isValidMeasuredQuality(row.quality) &&
                row.screenOnMs in 0L..3_600_000L &&
                row.screenOffMs in 0L..3_600_000L
        }

        val tbAppsByPkg = input.measuredTrueBatteryApps
            .filter { isValidMeasuredQuality(it.measurementClassification) && it.totalMah.isFinite() && it.totalMah >= 0.0 }
            .groupBy { it.packageName }

        val validTbDevices = input.measuredTrueBatteryDevices.filter {
            isValidMeasuredQuality(it.measurementClassification) && it.avgVoltageMv != null && it.avgVoltageMv > 2500
        }

        var totalWeightedFgHours = 0.0
        val allBaselineDays = mutableSetOf<String>()

        class AppAccum {
            var rawFgMs = 0L
            var rawOnBatMs = 0L
            val distinctHours = mutableSetOf<Long>()
            val distinctDays = mutableSetOf<String>()
            var wOnBatHours = 0.0
            var wMah = 0.0
            var wEnergyJ = 0.0
            var wMahWithEnergy = 0.0
            var wWifiRx = 0.0
            var wWifiTx = 0.0
            var wMobileRx = 0.0
            var wMobileTx = 0.0
            var wHoursWithWifi = 0.0
            var wHoursWithMobile = 0.0
            var totalLaunches = 0.0
            var totalSessions = 0.0
        }

        val accumByPkg = sortedMapOf<String, AppAccum>()
        for (row in validApps) {
            val w = recencyWeight(row.hourStartEpoch, input.nowMs, config.halfLifeDays)
            val onBatHours = row.onBatteryForegroundMs.toDouble() / ONE_HOUR_MS
            val acc = accumByPkg.getOrPut(row.packageName) { AppAccum() }
            acc.rawFgMs += row.totalForegroundMs
            acc.rawOnBatMs += row.onBatteryForegroundMs
            acc.distinctHours.add(row.hourStartEpoch)
            acc.distinctDays.add(row.localDate)
            allBaselineDays.add(row.localDate)
            acc.wOnBatHours += w * onBatHours
            acc.wMah += w * (row.attributedMah ?: 0.0)
            if (row.attributedEnergyJ != null && row.attributedEnergyJ.isFinite() && row.attributedEnergyJ > 0.0) {
                acc.wEnergyJ += w * row.attributedEnergyJ
                acc.wMahWithEnergy += w * (row.attributedMah ?: 0.0)
            }
            acc.totalLaunches += w * row.launchCount.coerceAtLeast(0).toDouble()
            acc.totalSessions += w * row.sessionCount.coerceAtLeast(0).toDouble()
            totalWeightedFgHours += w * onBatHours
        }

        // Check baseline sufficiency (Prompt 3E)
        val hasEnoughDays = allBaselineDays.size >= config.minBaselineDays
        val hasEnoughHours = totalWeightedFgHours >= config.minBaselineFgHours
        val defaultGlobalPrior = AppPrior(
            mahPerFgHour = config.defaultScreenOnMahPerHour,
            joulesPerMah = config.defaultJoulesPerMah,
            bgMahPerFgMah = 0.08,
            cpuFrac = config.defaultCpuFrac,
            gpuFrac = config.defaultGpuFrac,
            networkFrac = config.defaultNetworkFrac,
            wakelockFrac = config.defaultWakelockFrac,
            otherFrac = config.defaultOtherFrac,
            cpuMsPerFgHour = 120_000.0,
            wakelockMsPerFgHour = 30_000.0,
            wifiRxPerFgHour = 0.0,
            wifiTxPerFgHour = 0.0,
            mobileRxPerFgHour = 0.0,
            mobileTxPerFgHour = 0.0,
            launchesPerSession = 1.0
        )

        if (!hasEnoughDays || !hasEnoughHours || accumByPkg.isEmpty()) {
            return EstimationProfileSet(
                status = EstimationStatuses.INSUFFICIENT_BASELINE,
                appProfiles = emptyMap(),
                deviceProfile = null,
                globalPrior = defaultGlobalPrior,
                categoryPriors = emptyMap(),
                weightedFgHours = totalWeightedFgHours,
                baselineDistinctDays = allBaselineDays.size
            )
        }

        // Raw device profile (Prompt 3D)
        var wScreenOnMah = 0.0
        var wScreenOnHours = 0.0
        var wScreenOffMah = 0.0
        var wScreenOffHours = 0.0
        var maxObservedHourlyMah = 0.0
        for (dev in validDevices) {
            val w = recencyWeight(dev.hourStartEpoch, input.nowMs, config.halfLifeDays)
            val onMah = dev.screenOnDischargeMah ?: dev.appAttributedMah
            if (dev.screenOnMs > 0L && onMah != null && onMah.isFinite() && onMah > 0.0) {
                wScreenOnMah += w * onMah
                wScreenOnHours += w * (dev.screenOnMs.toDouble() / ONE_HOUR_MS)
            }
            val offMah = dev.screenOffDischargeMah
            if (dev.screenOffMs > 0L && offMah != null && offMah.isFinite() && offMah >= 0.0) {
                wScreenOffMah += w * offMah
                wScreenOffHours += w * (dev.screenOffMs.toDouble() / ONE_HOUR_MS)
            }
            val whole = dev.wholeDeviceDischargeMah ?: ((onMah ?: 0.0) + (offMah ?: 0.0))
            if (whole.isFinite() && whole > maxObservedHourlyMah) {
                maxObservedHourlyMah = whole
            }
        }
        val totalWeightedAppMah = accumByPkg.values.sumOf { it.wMah }.coerceAtLeast(1e-6)
        val screenOnMahPerHour = if (wScreenOnHours > 0.01) {
            (wScreenOnMah / wScreenOnHours).coerceIn(10.0, 5_000.0)
        } else {
            (totalWeightedAppMah / totalWeightedFgHours.coerceAtLeast(0.01)).coerceIn(10.0, 5_000.0)
        }
        val screenOffMahPerHour = if (wScreenOffHours > 0.01) {
            (wScreenOffMah / wScreenOffHours).coerceIn(0.0, 1_500.0)
        } else {
            config.defaultScreenOffMahPerHour
        }
        val avgVoltageMv = if (validTbDevices.isNotEmpty()) {
            var wV = 0.0
            var wSum = 0.0
            for (d in validTbDevices) {
                val w = recencyWeight(d.hourStartEpoch, input.nowMs, config.halfLifeDays)
                wV += w * (d.avgVoltageMv ?: config.defaultVoltageMv.toInt()).toDouble()
                wSum += w
            }
            if (wSum > 0.0) (wV / wSum).coerceIn(3000.0, 4600.0) else config.defaultVoltageMv
        } else {
            val totalEnergy = accumByPkg.values.sumOf { it.wEnergyJ }
            val totalEnergyMah = accumByPkg.values.sumOf { it.wMahWithEnergy }
            if (totalEnergyMah > 0.0 && totalEnergy > 0.0) {
                ((totalEnergy / (totalEnergyMah * 3.6)) * 1000.0).coerceIn(3000.0, 4600.0)
            } else config.defaultVoltageMv
        }
        val effectiveMaxHourlyMah = if (maxObservedHourlyMah > 0.0) {
            maxObservedHourlyMah
        } else {
            maxOf(screenOnMahPerHour, totalWeightedAppMah / allBaselineDays.size.coerceAtLeast(1))
        }

        // Compute raw per-app stats before shrinkage
        data class RawAppRate(
            val pkg: String,
            val mahPerFgHour: Double,
            val joulesPerMah: Double,
            val bgMahPerFgMah: Double,
            val fracs: List<Double>,
            val cpuMsPerFgHour: Double,
            val wakelockMsPerFgHour: Double,
            val wifiRxPerFgHour: Double,
            val wifiTxPerFgHour: Double,
            val mobileRxPerFgHour: Double,
            val mobileTxPerFgHour: Double,
            val launchesPerSession: Double,
            val acc: AppAccum
        )

        val rawRates = sortedMapOf<String, RawAppRate>()
        for ((pkg, acc) in accumByPkg) {
            val mahRate = if (acc.wOnBatHours > 0.0) (acc.wMah / acc.wOnBatHours).coerceAtLeast(0.0) else 0.0
            val jPerMah = if (acc.wMahWithEnergy > 0.0 && acc.wEnergyJ > 0.0) {
                (acc.wEnergyJ / acc.wMahWithEnergy).coerceIn(10.0, 18.0)
            } else {
                (avgVoltageMv / 1000.0) * 3.6
            }
            val tbRows = tbAppsByPkg[pkg].orEmpty()
            var wFgMah = 0.0
            var wBgMah = 0.0
            var wCpu = 0.0
            var wGpu = 0.0
            var wNet = 0.0
            var wWake = 0.0
            var wOther = 0.0
            var wCpuMs = 0.0
            var wWakeMs = 0.0
            var wTbFgHours = 0.0
            for (tb in tbRows) {
                val w = recencyWeight(tb.hourStartEpoch, input.nowMs, config.halfLifeDays)
                wFgMah += w * tb.foregroundMah.coerceAtLeast(0.0)
                wBgMah += w * tb.backgroundMah.coerceAtLeast(0.0)
                wCpu += w * (tb.cpuMah ?: 0.0).coerceAtLeast(0.0)
                wGpu += w * (tb.gpuMah ?: 0.0).coerceAtLeast(0.0)
                wNet += w * (tb.networkMah ?: 0.0).coerceAtLeast(0.0)
                wWake += w * (tb.wakelockMah ?: 0.0).coerceAtLeast(0.0)
                wOther += w * (tb.otherResourceMah ?: 0.0).coerceAtLeast(0.0)
                if (tb.foregroundMs > 0L) {
                    val h = tb.foregroundMs.toDouble() / ONE_HOUR_MS
                    wTbFgHours += w * h
                    wCpuMs += w * (tb.cpuTimeMs ?: 0L).coerceAtLeast(0L).toDouble()
                    wWakeMs += w * (tb.wakelockMs ?: 0L).coerceAtLeast(0L).toDouble()
                }
            }
            val bgRatio = if (wFgMah > 1e-6) (wBgMah / wFgMah).coerceIn(0.0, 2.0) else 0.08
            val fracs = normalizeFiveFractions(wCpu, wGpu, wNet, wWake, wOther, config)
            val cpuMsHr = if (wTbFgHours > 0.001) wCpuMs / wTbFgHours else 120_000.0
            val wakeMsHr = if (wTbFgHours > 0.001) wWakeMs / wTbFgHours else 30_000.0
            val launchesPerSession = if (acc.totalSessions > 0.0) {
                (acc.totalLaunches / acc.totalSessions).coerceIn(0.5, 10.0)
            } else 1.0

            // Network usage is NEVER estimated (only recovered from Android NetworkStatsManager).
            rawRates[pkg] = RawAppRate(
                pkg = pkg,
                mahPerFgHour = mahRate,
                joulesPerMah = jPerMah,
                bgMahPerFgMah = bgRatio,
                fracs = fracs,
                cpuMsPerFgHour = cpuMsHr,
                wakelockMsPerFgHour = wakeMsHr,
                wifiRxPerFgHour = 0.0,
                wifiTxPerFgHour = 0.0,
                mobileRxPerFgHour = 0.0,
                mobileTxPerFgHour = 0.0,
                launchesPerSession = launchesPerSession,
                acc = acc
            )
        }

        fun buildPrior(group: List<RawAppRate>): AppPrior {
            if (group.isEmpty()) return defaultGlobalPrior
            val wSum = group.sumOf { it.acc.wOnBatHours }.coerceAtLeast(1e-9)
            val fracs = normalizeFiveFractions(
                group.sumOf { it.fracs[0] * it.acc.wOnBatHours },
                group.sumOf { it.fracs[1] * it.acc.wOnBatHours },
                group.sumOf { it.fracs[2] * it.acc.wOnBatHours },
                group.sumOf { it.fracs[3] * it.acc.wOnBatHours },
                group.sumOf { it.fracs[4] * it.acc.wOnBatHours },
                config
            )
            return AppPrior(
                mahPerFgHour = group.sumOf { it.mahPerFgHour * it.acc.wOnBatHours } / wSum,
                joulesPerMah = group.sumOf { it.joulesPerMah * it.acc.wOnBatHours } / wSum,
                bgMahPerFgMah = group.sumOf { it.bgMahPerFgMah * it.acc.wOnBatHours } / wSum,
                cpuFrac = fracs[0],
                gpuFrac = fracs[1],
                networkFrac = fracs[2],
                wakelockFrac = fracs[3],
                otherFrac = fracs[4],
                cpuMsPerFgHour = group.sumOf { it.cpuMsPerFgHour * it.acc.wOnBatHours } / wSum,
                wakelockMsPerFgHour = group.sumOf { it.wakelockMsPerFgHour * it.acc.wOnBatHours } / wSum,
                wifiRxPerFgHour = 0.0,
                wifiTxPerFgHour = 0.0,
                mobileRxPerFgHour = 0.0,
                mobileTxPerFgHour = 0.0,
                launchesPerSession = group.sumOf { it.launchesPerSession * it.acc.wOnBatHours } / wSum
            )
        }

        val globalPrior = buildPrior(rawRates.values.toList())
        val categoryPriors = sortedMapOf<String, AppPrior>()
        rawRates.values
            .groupBy { input.packageCategories[it.pkg]?.takeIf { c -> c.isNotBlank() } }
            .forEach { (cat, list) ->
                if (cat != null && list.isNotEmpty()) {
                    categoryPriors[cat] = buildPrior(list)
                }
            }

        val appProfiles = sortedMapOf<String, AppEstimationProfileEntity>()
        val totalDeviceDischargeDenom = maxOf(wScreenOnMah, totalWeightedAppMah).coerceAtLeast(1e-6)
        for ((pkg, raw) in rawRates) {
            val cat = input.packageCategories[pkg]?.takeIf { it.isNotBlank() }
            val prior = cat?.let { categoryPriors[it] } ?: globalPrior
            val n = raw.acc.wOnBatHours
            val k = config.shrinkageK

            val blendedMah = shrinkTowardPrior(raw.mahPerFgHour, prior.mahPerFgHour, n, k)
            val blendedJ = shrinkTowardPrior(raw.joulesPerMah, prior.joulesPerMah, n, k)
            val blendedBg = shrinkTowardPrior(raw.bgMahPerFgMah, prior.bgMahPerFgMah, n, k)
            val blendedFracs = normalizeFiveFractions(
                shrinkTowardPrior(raw.fracs[0], prior.cpuFrac, n, k),
                shrinkTowardPrior(raw.fracs[1], prior.gpuFrac, n, k),
                shrinkTowardPrior(raw.fracs[2], prior.networkFrac, n, k),
                shrinkTowardPrior(raw.fracs[3], prior.wakelockFrac, n, k),
                shrinkTowardPrior(raw.fracs[4], prior.otherFrac, n, k),
                config
            )
            val blendedCpuMs = shrinkTowardPrior(raw.cpuMsPerFgHour, prior.cpuMsPerFgHour, n, k)
            val blendedWakeMs = shrinkTowardPrior(raw.wakelockMsPerFgHour, prior.wakelockMsPerFgHour, n, k)
            val blendedLaunches = shrinkTowardPrior(raw.launchesPerSession, prior.launchesPerSession, n, k)
            val sharePct = ((raw.acc.wMah / totalDeviceDischargeDenom) * 100.0).coerceIn(0.0, 100.0)
            val conf = computeConfidence(raw.acc.wOnBatHours, raw.acc.distinctDays.size, config)
            val fp = computeAppFingerprint(
                mahPerFgHour = blendedMah,
                shareOfDeviceDischargePct = sharePct,
                baselineOnBatHours = raw.acc.rawOnBatMs.toDouble() / ONE_HOUR_MS,
                rowCount = raw.acc.distinctHours.size
            )
            appProfiles[pkg] = AppEstimationProfileEntity(
                packageName = pkg,
                baselineFgMs = raw.acc.rawFgMs,
                baselineOnBatteryFgMs = raw.acc.rawOnBatMs,
                baselineDistinctHours = raw.acc.distinctHours.size,
                baselineDistinctDays = raw.acc.distinctDays.size,
                mahPerFgHour = blendedMah,
                joulesPerMah = blendedJ,
                bgMahPerFgMah = blendedBg,
                cpuFrac = blendedFracs[0],
                gpuFrac = blendedFracs[1],
                networkFrac = blendedFracs[2],
                wakelockFrac = blendedFracs[3],
                otherFrac = blendedFracs[4],
                cpuMsPerFgHour = blendedCpuMs,
                wakelockMsPerFgHour = blendedWakeMs,
                wifiRxPerFgHour = 0.0,
                wifiTxPerFgHour = 0.0,
                mobileRxPerFgHour = 0.0,
                mobileTxPerFgHour = 0.0,
                launchesPerSession = blendedLaunches,
                shareOfDeviceDischargePct = sharePct,
                confidence = conf,
                fingerprint = fp,
                modelVersion = MODEL_VERSION,
                updatedAtMs = input.nowMs
            )
        }

        val devFp = computeDeviceFingerprint(
            screenOnMahPerHour = screenOnMahPerHour,
            screenOffMahPerHour = screenOffMahPerHour,
            avgVoltageMv = avgVoltageMv,
            maxObservedHourlyMah = effectiveMaxHourlyMah,
            baselineDays = allBaselineDays.size
        )
        val deviceProfile = DeviceEstimationProfileEntity(
            id = 1,
            screenOnMahPerHour = screenOnMahPerHour,
            screenOffMahPerHour = screenOffMahPerHour,
            avgVoltageMv = avgVoltageMv,
            maxObservedHourlyMah = effectiveMaxHourlyMah,
            capacityMahUsed = input.capacityMahUsed.coerceAtLeast(0.0),
            baselineDays = allBaselineDays.size,
            fingerprint = devFp,
            updatedAtMs = input.nowMs
        )

        return EstimationProfileSet(
            status = EstimationStatuses.IDLE,
            appProfiles = appProfiles,
            deviceProfile = deviceProfile,
            globalPrior = globalPrior,
            categoryPriors = categoryPriors,
            weightedFgHours = totalWeightedFgHours,
            baselineDistinctDays = allBaselineDays.size
        )
    }

    private fun Double.fmt4(): String = String.format(Locale.US, "%.4f", this)
    private fun Double.fmt1(): String = String.format(Locale.US, "%.1f", this)

    fun computeAppFingerprint(
        mahPerFgHour: Double,
        shareOfDeviceDischargePct: Double,
        baselineOnBatHours: Double,
        rowCount: Int,
        wifiRxHr: Double = 0.0,
        wifiTxHr: Double = 0.0,
        mobileRxHr: Double = 0.0,
        mobileTxHr: Double = 0.0
    ): String = listOf(
        mahPerFgHour.fmt4(),
        shareOfDeviceDischargePct.fmt4(),
        baselineOnBatHours.fmt1(),
        rowCount.toString()
    ).joinToString("|")

    fun computeDeviceFingerprint(
        screenOnMahPerHour: Double,
        screenOffMahPerHour: Double,
        avgVoltageMv: Double,
        maxObservedHourlyMah: Double,
        baselineDays: Int
    ): String = listOf(
        screenOnMahPerHour.fmt4(),
        screenOffMahPerHour.fmt4(),
        avgVoltageMv.fmt1(),
        maxObservedHourlyMah.fmt4(),
        baselineDays.toString()
    ).joinToString("|")

    fun hasAppProfileChangedMeaningfully(
        old: AppEstimationProfileEntity?,
        new: AppEstimationProfileEntity,
        config: EstimationConfig = EstimationConfig()
    ): Boolean {
        if (old == null) return true
        if (old.modelVersion != new.modelVersion) return true
        if (old.fingerprint == new.fingerprint) return false
        val relMah = relativeDiff(old.mahPerFgHour, new.mahPerFgHour)
        val shareDiff = abs(old.shareOfDeviceDischargePct - new.shareOfDeviceDischargePct)
        return relMah >= config.profileChangeRelThreshold ||
            shareDiff >= config.shareChangeAbsThresholdPct
    }

    fun hasDeviceProfileChangedMeaningfully(
        old: DeviceEstimationProfileEntity?,
        new: DeviceEstimationProfileEntity,
        config: EstimationConfig = EstimationConfig()
    ): Boolean {
        if (old == null) return true
        if (old.fingerprint == new.fingerprint) return false
        return relativeDiff(old.screenOnMahPerHour, new.screenOnMahPerHour) >= config.profileChangeRelThreshold ||
            relativeDiff(old.screenOffMahPerHour, new.screenOffMahPerHour) >= config.profileChangeRelThreshold ||
            relativeDiff(old.avgVoltageMv, new.avgVoltageMv) >= config.profileChangeRelThreshold ||
            old.baselineDays != new.baselineDays
    }

    private fun relativeDiff(a: Double, b: Double): Double {
        val denom = maxOf(abs(a), abs(b), 1e-9)
        return abs(a - b) / denom
    }

    /**
     * Estimates all recovered hours deterministically (Prompt 3F).
     * Never writes to measured tables. Never double-counts measured hours (uses recovered_* gaps only).
     */
    fun estimateRecoveredHours(
        profileSet: EstimationProfileSet,
        recoveredApps: List<RecoveredHourlyAppScreenEntity>,
        recoveredDevices: List<RecoveredHourlyDeviceScreenEntity>,
        osNetworkByAppHour: Map<Pair<String, Long>, OsNetworkHourBytes> = emptyMap(),
        osNetworkByHour: Map<Long, OsNetworkHourSnapshot> = emptyMap(),
        packageCategories: Map<String, String> = emptyMap(),
        packageUids: Map<String, Int> = emptyMap(),
        measuredHourEpochs: Set<Long> = emptySet(),
        nowMs: Long,
        config: EstimationConfig = EstimationConfig(),
        measuredWifiHours: Set<Long> = emptySet(),
        measuredMobileHours: Set<Long> = emptySet(),
        measuredDeviceOnByHour: Map<Long, Long> = emptyMap(),
        measuredAppSumByHour: Map<Long, Long> = emptyMap(),
        measuredWifiRxHours: Set<Long> = measuredWifiHours,
        measuredWifiTxHours: Set<Long> = measuredWifiHours,
        measuredMobileRxHours: Set<Long> = measuredMobileHours,
        measuredMobileTxHours: Set<Long> = measuredMobileHours,
        measuredAppNetByKey: Map<Pair<String, Long>, MeasuredNetFields> = emptyMap()
    ): EstimationHourResult {
        val devProfile = profileSet.deviceProfile
        if (profileSet.status == EstimationStatuses.INSUFFICIENT_BASELINE || devProfile == null) {
            return buildOsNetworkOnlyResult(
                recoveredApps = recoveredApps,
                recoveredDevices = recoveredDevices,
                osNetworkByAppHour = osNetworkByAppHour,
                osNetworkByHour = osNetworkByHour,
                packageUids = packageUids,
                measuredWifiRxHours = measuredWifiRxHours,
                measuredWifiTxHours = measuredWifiTxHours,
                measuredMobileRxHours = measuredMobileRxHours,
                measuredMobileTxHours = measuredMobileTxHours,
                measuredAppNetByKey = measuredAppNetByKey,
                nowMs = nowMs
            )
        }

        val uidToPkg = mutableMapOf<Int, String>()
        for ((pkg, uid) in packageUids) {
            if (uid >= 0 && uid !in uidToPkg) uidToPkg[uid] = pkg
        }

        val recAppsByHour = recoveredApps
            .filter { it.totalForegroundMs > 0L && it.hourStartEpoch !in measuredHourEpochs }
            .sortedWith(compareBy<RecoveredHourlyAppScreenEntity> { it.hourStartEpoch }.thenBy { it.packageName })
            .groupBy { it.hourStartEpoch }
        val recDevByHour = recoveredDevices
            .filter { it.hourStartEpoch !in measuredHourEpochs }
            .associateBy { it.hourStartEpoch }
        val networkOnlyHours = osNetworkByHour.keys.filter { h ->
            val snap = osNetworkByHour[h] ?: return@filter false
            val missingAnyField = h !in measuredWifiRxHours || h !in measuredWifiTxHours ||
                h !in measuredMobileRxHours || h !in measuredMobileTxHours
            missingAnyField && (snap.hasDeviceBytes || snap.byPackage.isNotEmpty() || snap.byUid.isNotEmpty())
        }
        val appNetOnlyHours = osNetworkByAppHour.keys.map { it.second }.distinct().filter { h ->
            h !in measuredWifiRxHours || h !in measuredWifiTxHours ||
                h !in measuredMobileRxHours || h !in measuredMobileTxHours
        }
        val allHours = (recAppsByHour.keys + recDevByHour.keys + networkOnlyHours + appNetOnlyHours).sorted()

        val estApps = mutableListOf<EstimatedHourlyAppEntity>()
        val estDevices = mutableListOf<EstimatedHourlyDeviceEntity>()
        val estTbApps = mutableListOf<EstimatedTrueBatteryAppEntity>()
        val estTbDevices = mutableListOf<EstimatedTrueBatteryDeviceEntity>()

        val globalJoulesPerMah = (devProfile.avgVoltageMv / 1000.0) * 3.6
        val maxAllowedHourlyMah = (devProfile.maxObservedHourlyMah * config.maxHourlyDischargeMultiplier)
            .coerceAtLeast(devProfile.screenOnMahPerHour * 0.5)

        for (hourStart in allHours) {
            val rawHourApps = recAppsByHour[hourStart].orEmpty()
            val hDev = recDevByHour[hourStart]
            val hourLen = ScreenTimeReconciler.hourLengthMs(hourStart)
            val fallbackSlice = if (hDev == null && rawHourApps.isEmpty()) {
                TimeAndFormatUtils.splitAcrossLocalHours(hourStart, hourStart + 1L).firstOrNull()
            } else null
            val localDate = hDev?.localDate ?: rawHourApps.firstOrNull()?.localDate ?: fallbackSlice?.localDate ?: continue
            val year = hDev?.year ?: rawHourApps.firstOrNull()?.year ?: fallbackSlice?.year ?: continue
            val month = hDev?.month ?: rawHourApps.firstOrNull()?.month ?: fallbackSlice?.month ?: continue
            val day = hDev?.dayOfMonth ?: rawHourApps.firstOrNull()?.dayOfMonth ?: fallbackSlice?.dayOfMonth ?: continue
            val hourOfDay = hDev?.hourOfDay ?: rawHourApps.firstOrNull()?.hourOfDay ?: fallbackSlice?.hourOfDay ?: continue

            val measuredOn = measuredDeviceOnByHour[hourStart] ?: 0L
            val measuredAppSum = measuredAppSumByHour[hourStart] ?: 0L
            val remainingDevOnMs = (hourLen - measuredOn).coerceAtLeast(0L)
            val recDevOnMs = (hDev?.screenOnMs ?: 0L).coerceIn(0L, remainingDevOnMs)
            val osCeilMs = (hDev?.osScreenOnMs ?: 0L).coerceIn(0L, hourLen)
            val effectiveFullScreenOnMs = if (osCeilMs > 0L) {
                maxOf(measuredOn, osCeilMs).coerceIn(0L, hourLen)
            } else if (hDev != null || measuredOn > 0L) {
                (measuredOn + recDevOnMs).coerceIn(0L, hourLen)
            } else {
                hourLen
            }
            val remainingAppBudgetMs = (effectiveFullScreenOnMs - measuredAppSum)
                .coerceIn(0L, (hourLen - measuredAppSum).coerceAtLeast(0L))
            val hApps = if (rawHourApps.isNotEmpty() && rawHourApps.sumOf { it.totalForegroundMs } > remainingAppBudgetMs) {
                val scaled = ScreenTimeReconciler.scaleAppsDownToScreenOn(
                    rawHourApps.associate { it.packageName to it.totalForegroundMs },
                    remainingAppBudgetMs
                ).appDurationsMs
                rawHourApps.mapNotNull { r ->
                    val newDur = scaled[r.packageName] ?: 0L
                    if (newDur <= 0L) null else r.copy(totalForegroundMs = newDur)
                }
            } else {
                rawHourApps
            }

            val appSumFgMs = hApps.sumOf { it.totalForegroundMs }
            val recoveredScreenOnMs = (hDev?.screenOnMs ?: if (measuredOn > 0L) 0L else appSumFgMs).coerceIn(0L, remainingDevOnMs)
            val recoveredScreenOffMs = (hDev?.screenOffMs ?: 0L).coerceIn(0L, (remainingDevOnMs - recoveredScreenOnMs).coerceAtLeast(0L))
            val recOnHours = recoveredScreenOnMs.toDouble() / ONE_HOUR_MS
            val recOffHours = recoveredScreenOffMs.toDouble() / ONE_HOUR_MS
            val wifiRxMeasuredHere = hourStart in measuredWifiRxHours
            val wifiTxMeasuredHere = hourStart in measuredWifiTxHours
            val mobileRxMeasuredHere = hourStart in measuredMobileRxHours
            val mobileTxMeasuredHere = hourStart in measuredMobileTxHours

            // Per-app raw estimates before device cap
            data class PendingApp(
                val src: RecoveredHourlyAppScreenEntity,
                val rawFgMah: Double,
                val bgRatio: Double,
                val joulesPerMah: Double,
                val fracs: List<Double>,
                val cpuMs: Long,
                val wakelockMs: Long,
                val wifiRx: Long?,
                val wifiTx: Long?,
                val mobileRx: Long?,
                val mobileTx: Long?,
                val launches: Int,
                val confidence: Double,
                val sourceTier: String
            )

            val hourNetSnapshot = osNetworkByHour[hourStart]
            val pending = hApps.map { r ->
                val fgHours = r.totalForegroundMs.toDouble() / ONE_HOUR_MS
                val profile = profileSet.appProfiles[r.packageName]
                val cat = packageCategories[r.packageName]?.takeIf { it.isNotBlank() }
                val catPrior = cat?.let { profileSet.categoryPriors[it] }
                val prior = catPrior ?: profileSet.globalPrior

                val baseTier = when {
                    profile != null -> EstimationSourceTiers.APP_PROFILE
                    catPrior != null -> EstimationSourceTiers.CATEGORY_PRIOR
                    else -> EstimationSourceTiers.GLOBAL_PRIOR
                }
                val rate = profile?.mahPerFgHour ?: prior.mahPerFgHour
                val jPerMah = profile?.joulesPerMah ?: prior.joulesPerMah
                val bgRatio = profile?.bgMahPerFgMah ?: prior.bgMahPerFgMah
                val fracs = if (profile != null) {
                    normalizeFiveFractions(profile.cpuFrac, profile.gpuFrac, profile.networkFrac, profile.wakelockFrac, profile.otherFrac, config)
                } else {
                    normalizeFiveFractions(prior.cpuFrac, prior.gpuFrac, prior.networkFrac, prior.wakelockFrac, prior.otherFrac, config)
                }
                val cpuMsHr = profile?.cpuMsPerFgHour ?: prior.cpuMsPerFgHour
                val wakeMsHr = profile?.wakelockMsPerFgHour ?: prior.wakelockMsPerFgHour
                val launchesPerSess = profile?.launchesPerSession ?: prior.launchesPerSession
                val conf = (profile?.confidence ?: config.minConfidence).coerceIn(config.minConfidence, config.maxConfidence)

                // Network usage is NEVER estimated — strictly recovered from Android NetworkStatsManager per field.
                val pkgUid = packageUids[r.packageName]
                val osNet = osNetworkByAppHour[r.packageName to hourStart]
                    ?: (if (pkgUid != null && pkgUid >= 0) hourNetSnapshot?.byUid?.get(pkgUid) else null)
                    ?: hourNetSnapshot?.byPackage?.get(r.packageName)
                val appNetMeasured = measuredAppNetByKey[r.packageName to hourStart]
                val wRx = if (wifiRxMeasuredHere || appNetMeasured?.hasWifiRx == true) null else osNet?.wifiRxBytes?.coerceAtLeast(0L)
                val wTx = if (wifiTxMeasuredHere || appNetMeasured?.hasWifiTx == true) null else osNet?.wifiTxBytes?.coerceAtLeast(0L)
                val mRx = if (mobileRxMeasuredHere || appNetMeasured?.hasMobileRx == true) null else osNet?.mobileRxBytes?.coerceAtLeast(0L)
                val mTx = if (mobileTxMeasuredHere || appNetMeasured?.hasMobileTx == true) null else osNet?.mobileTxBytes?.coerceAtLeast(0L)

                PendingApp(
                    src = r,
                    rawFgMah = (fgHours * rate).coerceAtLeast(0.0),
                    bgRatio = bgRatio,
                    joulesPerMah = jPerMah,
                    fracs = fracs,
                    cpuMs = (cpuMsHr * fgHours).roundToLong().coerceAtLeast(0L),
                    wakelockMs = (wakeMsHr * fgHours).roundToLong().coerceAtLeast(0L),
                    wifiRx = wRx,
                    wifiTx = wTx,
                    mobileRx = mRx,
                    mobileTx = mTx,
                    launches = (r.sessionCount.coerceAtLeast(1) * launchesPerSess).roundToInt().coerceAtLeast(1),
                    confidence = conf,
                    sourceTier = baseTier
                )
            }

            // Device cap using ScreenTimeReconciler.proportionalCapFactor (Prompt 3F.2).
            // When app time is recovered inside an already-measured device screen-on hour (recOnHours == 0),
            // cap against the recovered app duration itself so valid app estimates are never zeroed out.
            val rawFgSum = pending.sumOf { it.rawFgMah }
            val capHours = if (recOnHours > 0.0) recOnHours else (appSumFgMs.toDouble() / ONE_HOUR_MS)
            val capMah = (capHours * devProfile.screenOnMahPerHour).coerceAtLeast(0.0)
            val capScale = if (rawFgSum > capMah && rawFgSum > 0.0 && capMah > 0.0) {
                ScreenTimeReconciler.proportionalCapFactor(
                    totalMs = (rawFgSum * 1000.0).roundToLong().coerceAtLeast(1L),
                    capMs = (capMah * 1000.0).roundToLong().coerceAtLeast(0L)
                )
            } else if (capMah <= 0.0 && rawFgSum > 0.0) {
                0.0
            } else 1.0

            var hourAppAttributedMah = 0.0
            var hourFgEnergyJ = 0.0
            var confWeightedSum = 0.0
            var confWeightDenom = 0.0

            for (p in pending) {
                val fgMah = (p.rawFgMah * capScale).coerceAtLeast(0.0)
                val bgMah = (fgMah * p.bgRatio).coerceAtLeast(0.0)
                val totalMah = fgMah + bgMah
                val energyJ = (totalMah * p.joulesPerMah).coerceAtLeast(0.0)
                val fgEnergyJ = (fgMah * p.joulesPerMah).coerceAtLeast(0.0)
                val bgEnergyJ = (bgMah * p.joulesPerMah).coerceAtLeast(0.0)

                hourAppAttributedMah += fgMah
                hourFgEnergyJ += fgEnergyJ
                confWeightedSum += p.confidence * p.src.totalForegroundMs.toDouble()
                confWeightDenom += p.src.totalForegroundMs.toDouble()

                // Charging unknown for recovered periods -> assume discharging (Prompt 3F.4)
                estApps.add(
                    EstimatedHourlyAppEntity(
                        packageName = p.src.packageName,
                        hourStartEpoch = hourStart,
                        localDate = localDate,
                        year = year,
                        month = month,
                        dayOfMonth = day,
                        hourOfDay = hourOfDay,
                        totalForegroundMs = p.src.totalForegroundMs,
                        onBatteryForegroundMs = p.src.totalForegroundMs,
                        chargingForegroundMs = 0L,
                        sessionCount = p.src.sessionCount,
                        launchCount = p.launches,
                        attributedMah = fgMah,
                        attributedEnergyJ = fgEnergyJ,
                        wifiRxBytes = p.wifiRx,
                        wifiTxBytes = p.wifiTx,
                        mobileRxBytes = p.mobileRx,
                        mobileTxBytes = p.mobileTx,
                        measurementQuality = MeasurementQuality.RECOVERY_ESTIMATED,
                        confidence = p.confidence,
                        sourceTier = p.sourceTier,
                        modelVersion = MODEL_VERSION,
                        computedAtMs = nowMs
                    )
                )

                val recoveredWifiTotal = if (p.wifiRx != null || p.wifiTx != null) (p.wifiRx ?: 0L) + (p.wifiTx ?: 0L) else null
                val recoveredMobileTotal = if (p.mobileRx != null || p.mobileTx != null) (p.mobileRx ?: 0L) + (p.mobileTx ?: 0L) else null

                estTbApps.add(
                    EstimatedTrueBatteryAppEntity(
                        packageName = p.src.packageName,
                        uid = packageUids[p.src.packageName] ?: -1,
                        hourStartEpoch = hourStart,
                        hourEndEpoch = hourStart + hourLen,
                        localDate = localDate,
                        year = year,
                        month = month,
                        dayOfMonth = day,
                        hourOfDay = hourOfDay,
                        totalMah = totalMah,
                        foregroundMah = fgMah,
                        backgroundMah = bgMah,
                        totalEnergyJ = energyJ,
                        foregroundEnergyJ = fgEnergyJ,
                        backgroundEnergyJ = bgEnergyJ,
                        foregroundMs = p.src.totalForegroundMs,
                        backgroundActiveMs = 0L,
                        cpuMah = totalMah * p.fracs[0],
                        gpuMah = totalMah * p.fracs[1],
                        networkMah = totalMah * p.fracs[2],
                        wakelockMah = totalMah * p.fracs[3],
                        otherResourceMah = totalMah * p.fracs[4],
                        cpuTimeMs = p.cpuMs,
                        wakelockMs = p.wakelockMs,
                        wifiBytes = recoveredWifiTotal,
                        mobileBytes = recoveredMobileTotal,
                        measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED,
                        sourceTier = EstimationSourceTiers.RECOVERY_MODEL,
                        coverageRatio = p.confidence
                    )
                )
            }

            // Device row (Prompt 3F.3)
            // When device screen-on was already fully measured (recoveredScreenOnMs == 0 && measuredOn > 0),
            // do not emit duplicate whole-device discharge mAh/J on top of the measured device row.
            val deviceAlreadyMeasuredOnlyAppRecovered = recoveredScreenOnMs == 0L && measuredOn > 0L
            val rawScreenOnDischargeMah = if (deviceAlreadyMeasuredOnlyAppRecovered) 0.0 else maxOf(hourAppAttributedMah, recOnHours * devProfile.screenOnMahPerHour)
            val rawScreenOffDischargeMah = recOffHours * devProfile.screenOffMahPerHour
            val rawWhole = rawScreenOnDischargeMah + rawScreenOffDischargeMah
            val clampedWhole = rawWhole.coerceAtMost(maxAllowedHourlyMah)
            val devScale = if (rawWhole > 0.0 && clampedWhole < rawWhole) clampedWhole / rawWhole else 1.0
            val finalScreenOnMah = rawScreenOnDischargeMah * devScale
            val finalScreenOffMah = rawScreenOffDischargeMah * devScale
            val finalAppMah = if (deviceAlreadyMeasuredOnlyAppRecovered) 0.0 else minOf(hourAppAttributedMah * devScale, finalScreenOnMah)
            val unallocatedMah = (clampedWhole - finalAppMah - finalScreenOffMah).coerceAtLeast(0.0)
            // Physically consistent device energy (E = Q * V * 3.6) bounded within Li-ion [3.0V, 4.45V]
            val screenOffEnergyJ = finalScreenOffMah * globalJoulesPerMah
            val rawTotalEnergyJ = if (deviceAlreadyMeasuredOnlyAppRecovered) {
                screenOffEnergyJ
            } else {
                maxOf(hourFgEnergyJ * devScale + screenOffEnergyJ, clampedWhole * globalJoulesPerMah)
            }
            val totalEnergyJ = if (clampedWhole > 0.0) {
                rawTotalEnergyJ.coerceIn(clampedWhole * 3.0 * 3.6, clampedWhole * 4.45 * 3.6)
            } else {
                0.0
            }
            val devConf = if (confWeightDenom > 0.0) {
                (confWeightedSum / confWeightDenom).coerceIn(config.minConfidence, config.maxConfidence)
            } else config.minConfidence

            // Also recover background-only app OS network bytes (0ms foreground in this hour).
            val fgPkgsThisHour = pending.mapTo(mutableSetOf()) { it.src.packageName }
            val bgAppNetCandidates = collectAppNetCandidatesForHour(
                hourStart = hourStart,
                hourNetSnapshot = hourNetSnapshot,
                osNetworkByAppHour = osNetworkByAppHour,
                uidToPkg = uidToPkg,
                excludePackages = fgPkgsThisHour,
                wifiRxMeasuredHere = wifiRxMeasuredHere,
                wifiTxMeasuredHere = wifiTxMeasuredHere,
                mobileRxMeasuredHere = mobileRxMeasuredHere,
                mobileTxMeasuredHere = mobileTxMeasuredHere,
                measuredAppNetByKey = measuredAppNetByKey
            )
            for ((pkg, netBytes) in bgAppNetCandidates) {
                estApps.add(
                    EstimatedHourlyAppEntity(
                        packageName = pkg,
                        hourStartEpoch = hourStart,
                        localDate = localDate,
                        year = year,
                        month = month,
                        dayOfMonth = day,
                        hourOfDay = hourOfDay,
                        totalForegroundMs = 0L,
                        onBatteryForegroundMs = 0L,
                        chargingForegroundMs = 0L,
                        sessionCount = 0,
                        launchCount = 0,
                        attributedMah = null,
                        attributedEnergyJ = null,
                        wifiRxBytes = netBytes.wifiRxBytes,
                        wifiTxBytes = netBytes.wifiTxBytes,
                        mobileRxBytes = netBytes.mobileRxBytes,
                        mobileTxBytes = netBytes.mobileTxBytes,
                        measurementQuality = MeasurementQuality.RECOVERED,
                        confidence = 1.0,
                        sourceTier = EstimationSourceTiers.OS_NETWORK_HISTORY,
                        modelVersion = MODEL_VERSION,
                        computedAtMs = nowMs
                    )
                )
            }

            // Device network totals come strictly from OS NetworkStatsManager recovery per field (never fabricated).
            // Deduplicate shared UIDs so multiple packages sharing one Android UID never multiply device bytes.
            val uidDedupedPending = pending.distinctBy { p ->
                val uid = packageUids[p.src.packageName]
                if (uid != null && uid >= 0) "uid:$uid" else "pkg:${p.src.packageName}"
            }
            val uidDedupedBg = bgAppNetCandidates.entries.distinctBy { (pkg, _) ->
                val uid = packageUids[pkg]
                if (uid != null && uid >= 0) "uid:$uid" else "pkg:$pkg"
            }
            val devWifiRx = if (wifiRxMeasuredHere) null else {
                hourNetSnapshot?.takeIf { it.hasAuthoritativeDeviceWifiTotals }?.deviceWifiRxBytes
                    ?: (uidDedupedPending.mapNotNull { it.wifiRx } + uidDedupedBg.mapNotNull { it.value.wifiRxBytes })
                        .takeIf { it.isNotEmpty() }?.sum()
            }
            val devWifiTx = if (wifiTxMeasuredHere) null else {
                hourNetSnapshot?.takeIf { it.hasAuthoritativeDeviceWifiTotals }?.deviceWifiTxBytes
                    ?: (uidDedupedPending.mapNotNull { it.wifiTx } + uidDedupedBg.mapNotNull { it.value.wifiTxBytes })
                        .takeIf { it.isNotEmpty() }?.sum()
            }
            val devMobileRx = if (mobileRxMeasuredHere) null else {
                hourNetSnapshot?.takeIf { it.hasAuthoritativeDeviceMobileTotals }?.deviceMobileRxBytes
                    ?: (uidDedupedPending.mapNotNull { it.mobileRx } + uidDedupedBg.mapNotNull { it.value.mobileRxBytes })
                        .takeIf { it.isNotEmpty() }?.sum()
            }
            val devMobileTx = if (mobileTxMeasuredHere) null else {
                hourNetSnapshot?.takeIf { it.hasAuthoritativeDeviceMobileTotals }?.deviceMobileTxBytes
                    ?: (uidDedupedPending.mapNotNull { it.mobileTx } + uidDedupedBg.mapNotNull { it.value.mobileTxBytes })
                        .takeIf { it.isNotEmpty() }?.sum()
            }

            val hasAnyDevNetwork = devWifiRx != null || devWifiTx != null || devMobileRx != null || devMobileTx != null
            val isEmptyNetworkOnlyHour = hDev == null && hApps.isEmpty() && !hasAnyDevNetwork
            if (!isEmptyNetworkOnlyHour) {
                val adjustment = if (rawFgSum > capMah) rawFgSum - capMah else 0.0
                val isNetworkOnlyRow = hDev == null && hApps.isEmpty() && hasAnyDevNetwork
                estDevices.add(
                    EstimatedHourlyDeviceEntity(
                        hourStartEpoch = hourStart,
                        localDate = localDate,
                        year = year,
                        month = month,
                        dayOfMonth = day,
                        hourOfDay = hourOfDay,
                        screenOnMs = recoveredScreenOnMs,
                        screenOffMs = recoveredScreenOffMs,
                        wholeDeviceDischargeMah = if (isNetworkOnlyRow || deviceAlreadyMeasuredOnlyAppRecovered) null else clampedWhole,
                        screenOnDischargeMah = if (isNetworkOnlyRow || deviceAlreadyMeasuredOnlyAppRecovered) null else finalScreenOnMah,
                        screenOffDischargeMah = if (isNetworkOnlyRow) null else finalScreenOffMah,
                        appAttributedMah = if (isNetworkOnlyRow || deviceAlreadyMeasuredOnlyAppRecovered) null else finalAppMah,
                        unallocatedMah = if (isNetworkOnlyRow || deviceAlreadyMeasuredOnlyAppRecovered) null else unallocatedMah,
                        reconciliationAdjustmentMah = if (isNetworkOnlyRow || deviceAlreadyMeasuredOnlyAppRecovered) null else adjustment,
                        totalEnergyJ = if (isNetworkOnlyRow || (deviceAlreadyMeasuredOnlyAppRecovered && screenOffEnergyJ <= 0.0)) null else totalEnergyJ,
                        screenOffEnergyJ = if (isNetworkOnlyRow) null else screenOffEnergyJ,
                        wifiRxBytes = devWifiRx,
                        wifiTxBytes = devWifiTx,
                        mobileRxBytes = devMobileRx,
                        mobileTxBytes = devMobileTx,
                        quality = MeasurementQuality.RECOVERY_ESTIMATED,
                        confidence = devConf,
                        modelVersion = MODEL_VERSION,
                        computedAtMs = nowMs
                    )
                )

                if (!isNetworkOnlyRow && clampedWhole > 0.0) {
                    estTbDevices.add(
                        EstimatedTrueBatteryDeviceEntity(
                            hourStartEpoch = hourStart,
                            hourEndEpoch = hourStart + hourLen,
                            localDate = localDate,
                            year = year,
                            month = month,
                            dayOfMonth = day,
                            hourOfDay = hourOfDay,
                            wholeDeviceDischargeMah = clampedWhole,
                            displayExcludedMah = finalScreenOnMah * 0.25,
                            systemServicesMah = unallocatedMah * 0.5,
                            appAttributableMah = finalAppMah,
                            unattributableMah = unallocatedMah,
                            avgVoltageMv = devProfile.avgVoltageMv.roundToInt(),
                            measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED,
                            coverageRatio = devConf
                        )
                    )
                }
            }
        }

        val dailyRows = rebuildEstimatedDaily(estApps, estDevices)
        return EstimationHourResult(
            appRows = estApps,
            deviceRows = estDevices,
            tbAppRows = estTbApps,
            tbDeviceRows = estTbDevices,
            dailyRows = dailyRows
        )
    }

    /**
     * Collects per-package OS network byte totals for an hour (including background-only apps
     * with 0 ms foreground), respecting per-field measured flags independently.
     */
    private fun collectAppNetCandidatesForHour(
        hourStart: Long,
        hourNetSnapshot: OsNetworkHourSnapshot?,
        osNetworkByAppHour: Map<Pair<String, Long>, OsNetworkHourBytes>,
        uidToPkg: Map<Int, String>,
        excludePackages: Set<String>,
        wifiRxMeasuredHere: Boolean,
        wifiTxMeasuredHere: Boolean,
        mobileRxMeasuredHere: Boolean,
        mobileTxMeasuredHere: Boolean,
        measuredAppNetByKey: Map<Pair<String, Long>, MeasuredNetFields>
    ): Map<String, OsNetworkHourBytes> {
        val rawByPkg = sortedMapOf<String, OsNetworkHourBytes>()
        val wifiUidComplete = hourNetSnapshot?.hasCompleteWifiUidAttribution == true
        val mobileUidComplete = hourNetSnapshot?.hasCompleteMobileUidAttribution == true

        fun keepOnlyCompleteTransports(bytes: OsNetworkHourBytes): OsNetworkHourBytes = OsNetworkHourBytes(
            wifiRxBytes = if (wifiUidComplete) bytes.wifiRxBytes else null,
            wifiTxBytes = if (wifiUidComplete) bytes.wifiTxBytes else null,
            mobileRxBytes = if (mobileUidComplete) bytes.mobileRxBytes else null,
            mobileTxBytes = if (mobileUidComplete) bytes.mobileTxBytes else null
        )

        fun mergeMissing(primary: OsNetworkHourBytes?, fallback: OsNetworkHourBytes): OsNetworkHourBytes =
            OsNetworkHourBytes(
                wifiRxBytes = primary?.wifiRxBytes ?: fallback.wifiRxBytes,
                wifiTxBytes = primary?.wifiTxBytes ?: fallback.wifiTxBytes,
                mobileRxBytes = primary?.mobileRxBytes ?: fallback.mobileRxBytes,
                mobileTxBytes = primary?.mobileTxBytes ?: fallback.mobileTxBytes
            )

        if (hourNetSnapshot != null) {
            for ((pkg, bytes) in hourNetSnapshot.byPackage) {
                if (pkg !in excludePackages) {
                    val clean = keepOnlyCompleteTransports(bytes)
                    if (clean.hasAnyValue) rawByPkg[pkg] = clean
                }
            }
            for ((uid, bytes) in hourNetSnapshot.byUid) {
                val pkg = uidToPkg[uid] ?: continue
                if (pkg !in excludePackages) {
                    val clean = keepOnlyCompleteTransports(bytes)
                    if (clean.hasAnyValue && pkg !in rawByPkg) rawByPkg[pkg] = clean
                }
            }
        }
        // Individual per-app queries can safely fill transports omitted because a bulk UID
        // snapshot was incomplete; they do not need to replace already complete UID fields.
        for ((key, bytes) in osNetworkByAppHour) {
            if (key.second != hourStart || key.first in excludePackages) continue
            val merged = mergeMissing(rawByPkg[key.first], bytes)
            if (merged.hasAnyValue) rawByPkg[key.first] = merged
        }
        val filtered = linkedMapOf<String, OsNetworkHourBytes>()
        for ((pkg, bytes) in rawByPkg) {
            val appMeasured = measuredAppNetByKey[pkg to hourStart]
            val wRx = if (wifiRxMeasuredHere || appMeasured?.hasWifiRx == true) null else bytes.wifiRxBytes?.coerceAtLeast(0L)
            val wTx = if (wifiTxMeasuredHere || appMeasured?.hasWifiTx == true) null else bytes.wifiTxBytes?.coerceAtLeast(0L)
            val mRx = if (mobileRxMeasuredHere || appMeasured?.hasMobileRx == true) null else bytes.mobileRxBytes?.coerceAtLeast(0L)
            val mTx = if (mobileTxMeasuredHere || appMeasured?.hasMobileTx == true) null else bytes.mobileTxBytes?.coerceAtLeast(0L)
            val clean = OsNetworkHourBytes(wRx, wTx, mRx, mTx)
            if (clean.hasAnyValue) {
                filtered[pkg] = clean
            }
        }
        return filtered
    }

    /**
     * Recovers real OS Wi-Fi and mobile byte counts independently of battery baseline availability.
     * Battery mAh/J fields stay null.
     */
    fun buildOsNetworkOnlyResult(
        recoveredApps: List<RecoveredHourlyAppScreenEntity>,
        recoveredDevices: List<RecoveredHourlyDeviceScreenEntity>,
        osNetworkByAppHour: Map<Pair<String, Long>, OsNetworkHourBytes> = emptyMap(),
        osNetworkByHour: Map<Long, OsNetworkHourSnapshot> = emptyMap(),
        packageUids: Map<String, Int> = emptyMap(),
        measuredWifiRxHours: Set<Long> = emptySet(),
        measuredWifiTxHours: Set<Long> = emptySet(),
        measuredMobileRxHours: Set<Long> = emptySet(),
        measuredMobileTxHours: Set<Long> = emptySet(),
        measuredAppNetByKey: Map<Pair<String, Long>, MeasuredNetFields> = emptyMap(),
        nowMs: Long
    ): EstimationHourResult {
        val uidToPkg = mutableMapOf<Int, String>()
        for ((pkg, uid) in packageUids) {
            if (uid >= 0 && uid !in uidToPkg) uidToPkg[uid] = pkg
        }
        val recAppsByHour = recoveredApps.groupBy { it.hourStartEpoch }
        val recDevByHour = recoveredDevices.associateBy { it.hourStartEpoch }
        val allHours = (osNetworkByHour.keys + osNetworkByAppHour.keys.map { it.second }).distinct().sorted()
        val estApps = mutableListOf<EstimatedHourlyAppEntity>()
        val estDevices = mutableListOf<EstimatedHourlyDeviceEntity>()

        for (hourStart in allHours) {
            val wifiRxMeasuredHere = hourStart in measuredWifiRxHours
            val wifiTxMeasuredHere = hourStart in measuredWifiTxHours
            val mobileRxMeasuredHere = hourStart in measuredMobileRxHours
            val mobileTxMeasuredHere = hourStart in measuredMobileTxHours
            if (wifiRxMeasuredHere && wifiTxMeasuredHere && mobileRxMeasuredHere && mobileTxMeasuredHere) continue

            val hourNetSnapshot = osNetworkByHour[hourStart]
            val hDev = recDevByHour[hourStart]
            val hApps = recAppsByHour[hourStart].orEmpty()
            val fallbackSlice = if (hDev == null && hApps.isEmpty()) {
                TimeAndFormatUtils.splitAcrossLocalHours(hourStart, hourStart + 1L).firstOrNull()
            } else null
            val localDate = hDev?.localDate ?: hApps.firstOrNull()?.localDate ?: fallbackSlice?.localDate ?: continue
            val year = hDev?.year ?: hApps.firstOrNull()?.year ?: fallbackSlice?.year ?: continue
            val month = hDev?.month ?: hApps.firstOrNull()?.month ?: fallbackSlice?.month ?: continue
            val day = hDev?.dayOfMonth ?: hApps.firstOrNull()?.dayOfMonth ?: fallbackSlice?.dayOfMonth ?: continue
            val hourOfDay = hDev?.hourOfDay ?: hApps.firstOrNull()?.hourOfDay ?: fallbackSlice?.hourOfDay ?: continue

            val appCandidates = collectAppNetCandidatesForHour(
                hourStart = hourStart,
                hourNetSnapshot = hourNetSnapshot,
                osNetworkByAppHour = osNetworkByAppHour,
                uidToPkg = uidToPkg,
                excludePackages = emptySet(),
                wifiRxMeasuredHere = wifiRxMeasuredHere,
                wifiTxMeasuredHere = wifiTxMeasuredHere,
                mobileRxMeasuredHere = mobileRxMeasuredHere,
                mobileTxMeasuredHere = mobileTxMeasuredHere,
                measuredAppNetByKey = measuredAppNetByKey
            )
            val recAppByPkg = hApps.associateBy { it.packageName }
            for ((pkg, netBytes) in appCandidates) {
                val rec = recAppByPkg[pkg]
                estApps.add(
                    EstimatedHourlyAppEntity(
                        packageName = pkg,
                        hourStartEpoch = hourStart,
                        localDate = localDate,
                        year = year,
                        month = month,
                        dayOfMonth = day,
                        hourOfDay = hourOfDay,
                        totalForegroundMs = rec?.totalForegroundMs ?: 0L,
                        onBatteryForegroundMs = rec?.onBatteryForegroundMs ?: 0L,
                        chargingForegroundMs = rec?.chargingForegroundMs ?: 0L,
                        sessionCount = rec?.sessionCount ?: 0,
                        launchCount = rec?.launchCount ?: 0,
                        attributedMah = null,
                        attributedEnergyJ = null,
                        wifiRxBytes = netBytes.wifiRxBytes,
                        wifiTxBytes = netBytes.wifiTxBytes,
                        mobileRxBytes = netBytes.mobileRxBytes,
                        mobileTxBytes = netBytes.mobileTxBytes,
                        measurementQuality = MeasurementQuality.RECOVERED,
                        confidence = 1.0,
                        sourceTier = EstimationSourceTiers.OS_NETWORK_HISTORY,
                        modelVersion = MODEL_VERSION,
                        computedAtMs = nowMs
                    )
                )
            }

            val uidDeduped = appCandidates.entries.distinctBy { (pkg, _) ->
                val uid = packageUids[pkg]
                if (uid != null && uid >= 0) "uid:$uid" else "pkg:$pkg"
            }
            val devWifiRx = if (wifiRxMeasuredHere) null else {
                hourNetSnapshot?.takeIf { it.hasAuthoritativeDeviceWifiTotals }?.deviceWifiRxBytes
                    ?: uidDeduped.mapNotNull { it.value.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            }
            val devWifiTx = if (wifiTxMeasuredHere) null else {
                hourNetSnapshot?.takeIf { it.hasAuthoritativeDeviceWifiTotals }?.deviceWifiTxBytes
                    ?: uidDeduped.mapNotNull { it.value.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            }
            val devMobileRx = if (mobileRxMeasuredHere) null else {
                hourNetSnapshot?.takeIf { it.hasAuthoritativeDeviceMobileTotals }?.deviceMobileRxBytes
                    ?: uidDeduped.mapNotNull { it.value.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            }
            val devMobileTx = if (mobileTxMeasuredHere) null else {
                hourNetSnapshot?.takeIf { it.hasAuthoritativeDeviceMobileTotals }?.deviceMobileTxBytes
                    ?: uidDeduped.mapNotNull { it.value.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            }
            if (devWifiRx != null || devWifiTx != null || devMobileRx != null || devMobileTx != null) {
                estDevices.add(
                    EstimatedHourlyDeviceEntity(
                        hourStartEpoch = hourStart,
                        localDate = localDate,
                        year = year,
                        month = month,
                        dayOfMonth = day,
                        hourOfDay = hourOfDay,
                        screenOnMs = hDev?.screenOnMs ?: 0L,
                        screenOffMs = hDev?.screenOffMs ?: 0L,
                        wholeDeviceDischargeMah = null,
                        screenOnDischargeMah = null,
                        screenOffDischargeMah = null,
                        appAttributedMah = null,
                        unallocatedMah = null,
                        reconciliationAdjustmentMah = null,
                        totalEnergyJ = null,
                        screenOffEnergyJ = null,
                        wifiRxBytes = devWifiRx,
                        wifiTxBytes = devWifiTx,
                        mobileRxBytes = devMobileRx,
                        mobileTxBytes = devMobileTx,
                        quality = MeasurementQuality.RECOVERED,
                        confidence = 1.0,
                        modelVersion = MODEL_VERSION,
                        computedAtMs = nowMs
                    )
                )
            }
        }
        return EstimationHourResult(
            appRows = estApps,
            deviceRows = estDevices,
            tbAppRows = emptyList(),
            tbDeviceRows = emptyList(),
            dailyRows = rebuildEstimatedDaily(estApps, estDevices)
        )
    }

    /**
     * Always rebuildable from estimated hourly rows.
     */
    fun rebuildEstimatedDaily(
        appRows: List<EstimatedHourlyAppEntity>,
        deviceRows: List<EstimatedHourlyDeviceEntity>
    ): List<EstimatedDailyEntity> {
        val appsByDate = appRows.groupBy { it.localDate }
        val devsByDate = deviceRows.groupBy { it.localDate }
        val dates = (appsByDate.keys + devsByDate.keys).sorted()
        return dates.mapNotNull { date ->
            val parts = date.split("-")
            if (parts.size != 3) return@mapNotNull null
            val year = parts[0].toIntOrNull() ?: return@mapNotNull null
            val month = parts[1].toIntOrNull() ?: return@mapNotNull null
            val day = parts[2].toIntOrNull() ?: return@mapNotNull null
            val dApps = appsByDate[date].orEmpty()
            val dDevs = devsByDate[date].orEmpty()
            if (dApps.isEmpty() && dDevs.isEmpty()) return@mapNotNull null

            val dayLen = ScreenTimeReconciler.dayLengthMs(date)
            val screenOnMs = dDevs.sumOf { it.screenOnMs.coerceAtLeast(0L) }.coerceIn(0L, dayLen)
            val screenOffMs = dDevs.sumOf { it.screenOffMs.coerceAtLeast(0L) }.coerceIn(0L, (dayLen - screenOnMs).coerceAtLeast(0L))
            val devOnByHour = dDevs.associate {
                it.hourStartEpoch to it.screenOnMs.coerceIn(0L, ScreenTimeReconciler.hourLengthMs(it.hourStartEpoch))
            }
            val appsByHour = dApps.groupBy { it.hourStartEpoch }
            val combinedFgMs = appsByHour.entries.sumOf { (hEpoch, hApps) ->
                val rawHourSum = hApps.sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
                val cap = devOnByHour[hEpoch] ?: ScreenTimeReconciler.hourLengthMs(hEpoch)
                minOf(rawHourSum, cap)
            }.coerceIn(0L, screenOnMs)
            val appMah = dApps.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum()
            val offMah = dDevs.mapNotNull { it.screenOffDischargeMah }.takeIf { it.isNotEmpty() }?.sum()
            val wholeMah = dDevs.mapNotNull { it.wholeDeviceDischargeMah }.takeIf { it.isNotEmpty() }?.sum()
                ?: if (appMah != null || offMah != null) (appMah ?: 0.0) + (offMah ?: 0.0) else null
            val unallocated = if (wholeMah != null) (wholeMah - (appMah ?: 0.0) - (offMah ?: 0.0)).coerceAtLeast(0.0) else null
            val energyJ = dDevs.mapNotNull { it.totalEnergyJ }.takeIf { it.isNotEmpty() }?.sum()
                ?: dApps.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum()

            EstimatedDailyEntity(
                localDate = date,
                year = year,
                month = month,
                dayOfMonth = day,
                screenOnMs = screenOnMs,
                screenOffMs = screenOffMs,
                combinedAppForegroundMs = combinedFgMs,
                appsUsedCount = dApps.map { it.packageName }.distinct().size,
                totalSessions = dApps.sumOf { it.sessionCount },
                wholeDeviceDischargeMah = wholeMah,
                appAttributedMah = appMah,
                screenOffDischargeMah = offMah,
                unallocatedMah = unallocated,
                totalEnergyJ = energyJ,
                chargingSessionsCount = 0,
                wifiRxBytes = dDevs.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
                    ?: dApps.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                wifiTxBytes = dDevs.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
                    ?: dApps.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                mobileRxBytes = dDevs.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
                    ?: dApps.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                mobileTxBytes = dDevs.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
                    ?: dApps.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                usbConnectionsCount = 0
            )
        }
    }
}
