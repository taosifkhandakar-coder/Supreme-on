package com.example.domain

import com.example.data.db.MeasurementQuality
import com.example.data.db.TrueBatteryCheckpointEntity
import com.example.data.db.TrueBatteryHourlyAppEntity
import com.example.data.db.TrueBatteryHourlyDeviceEntity
import com.example.data.db.TrueBatterySourceTiers
import kotlin.math.roundToLong

enum class TrueBatteryMode {
    COMBINED,
    FOREGROUND_ONLY,
    BACKGROUND_ONLY
}

enum class TrueBatterySortOption(val label: String) {
    TOTAL_MAH("Total mAh"),
    ENERGY_J("Energy (J)"),
    MAH_PER_HOUR("mAh/h"),
    FG_MAH("FG mAh"),
    BG_MAH("BG mAh"),
    ACTIVE_TIME("Duration")
}

data class UidObservedActivity(
    val uid: Int,
    val packageName: String,
    val fgMs: Long,
    val bgServiceMs: Long,
    val wifiBytesTotal: Long,
    val mobileBytesTotal: Long
)

data class ComputedAppHourSlice(
    val packageName: String,
    val uid: Int,
    val hourStartEpoch: Long,
    val hourEndEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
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
    val cpuTimeMs: Long?,
    val wakelockMs: Long?,
    val wifiBytes: Long?,
    val mobileBytes: Long?,
    val classification: String,
    val sourceTier: String,
    val coverageRatio: Double
)

data class TrueBatteryDeltaBatch(
    val appSlices: List<ComputedAppHourSlice>,
    val deviceSlices: List<TrueBatteryHourlyDeviceEntity>,
    val nextCheckpoints: List<TrueBatteryCheckpointEntity>,
    val isFirstBaseline: Boolean,
    val sourceTier: String,
    val classification: String
)

/**
 * Pure Kotlin math & attribution engine for True Battery Use.
 *
 * Core mathematical invariants:
 * - Zero display/screen-on power is ever assigned to any app.
 * - OS/kernel/system UIDs (< 10000) stay strictly isolated in device baseline (`systemServicesMah`).
 * - Unattributable device drain is never smeared onto apps.
 * - Multi-app concurrent FG + BG consumption is summed independently without cross-app interference.
 * - First observation after install establishes a clean checkpoint (`delta = 0`) so pre-install counters are never imported.
 */
object TrueBatteryMathEngine {

    private const val DEFAULT_VOLTAGE_MV = 3850
    private const val ONE_HOUR_MS = 3_600_000.0
    private const val MAX_PLAUSIBLE_TIER1_APP_MA = 5500.0

    fun mahToJoules(mah: Double, voltageMv: Int?): Double {
        val v = (voltageMv?.takeIf { it in 2500..5200 } ?: DEFAULT_VOLTAGE_MV) / 1000.0
        return (mah.coerceAtLeast(0.0) * v * 3.6)
    }

    /**
     * Computes measured daily slices (1 aggregate per app per local day, and 1 device slice per day)
     * from a privileged `dumpsys batterystats` snapshot via Shizuku or ADB.
     *
     * Key protections against mAh inflation:
     * - Counter reset is detected strictly globally (bootCount, resetToken, sourceTier, or realtime rollback),
     *   never per-UID when Android's smeared components dip slightly between dumps.
     * - Newly discovered UIDs after an initial baseline with implausible 1-tick history are seeded at delta = 0.
     * - High-water marks are maintained in checkpoints so minor downward jitter never re-bills on recovery.
     */
    fun computeTier1Delta(
        parsed: ParsedBatteryStatsSnapshot,
        uidToPackage: Map<Int, String>,
        activityByUid: Map<Int, UidObservedActivity>,
        previousCheckpoints: Map<Int, TrueBatteryCheckpointEntity>,
        windowStartMs: Long,
        windowEndMs: Long,
        bootCount: Long,
        voltageMv: Int?,
        wholeDeviceDeltaMah: Double?,
        sourceTier: String,
        isKeyboardPackage: (String) -> Boolean = { false },
        keyboardFocusWeightsByPkg: Map<String, Long> = emptyMap()
    ): TrueBatteryDeltaBatch {
        val appSlices = mutableListOf<ComputedAppHourSlice>()
        val nextCheckpoints = mutableMapOf<Int, TrueBatteryCheckpointEntity>()

        // Establish a clean baseline on first privileged sample OR when switching privileged tier / migrating from old estimation checkpoints
        val devPrev = previousCheckpoints[-1]
        val needsBaseline = previousCheckpoints.isEmpty() ||
            devPrev == null ||
            (devPrev.sourceTier != TrueBatterySourceTiers.SHIZUKU_CHECKIN &&
                devPrev.sourceTier != TrueBatterySourceTiers.ADB_BATTERY_STATS) ||
            devPrev.sourceTier != sourceTier

        if (needsBaseline) {
            for ((uid, stat) in parsed.uidStats) {
                val pkg = uidToPackage[uid] ?: continue
                val act = activityByUid[uid]
                nextCheckpoints[uid] = checkpointFromTier1(
                    uid = uid,
                    packageName = pkg,
                    bootCount = bootCount,
                    resetToken = parsed.resetToken,
                    nowMs = windowEndMs,
                    stat = stat,
                    wifiBytes = act?.wifiBytesTotal ?: stat.wifiBytes,
                    mobileBytes = act?.mobileBytesTotal ?: stat.mobileBytes,
                    sourceTier = sourceTier
                )
            }
            nextCheckpoints[-1] = TrueBatteryCheckpointEntity(
                uid = -1,
                packageName = "__device_global__",
                bootCount = bootCount,
                resetToken = parsed.resetToken,
                capturedAtEpochMs = windowEndMs,
                cumTotalMah = parsed.wholeDeviceActualMah ?: parsed.wholeDeviceComputedMah ?: 0.0,
                cumCpuMah = 0.0,
                cumGpuMah = 0.0,
                cumWifiMah = 0.0,
                cumRadioMah = 0.0,
                cumWakelockMah = 0.0,
                cumOtherMah = parsed.displayExcludedMah ?: 0.0,
                cumCpuTimeMs = ((parsed.systemServicesMah ?: 0.0) * 1000.0).roundToLong(),
                cumWakelockMs = parsed.batteryRealtimeMs.coerceAtLeast(0L),
                cumWifiBytes = 0L,
                cumMobileBytes = 0L,
                cumFgMs = 0L,
                cumBgMs = 0L,
                sourceTier = sourceTier
            )
            return TrueBatteryDeltaBatch(
                appSlices = emptyList(),
                deviceSlices = emptyList(),
                nextCheckpoints = nextCheckpoints.values.toList(),
                isFirstBaseline = true,
                sourceTier = sourceTier,
                classification = MeasurementQuality.MEASURED
            )
        }

        if (windowEndMs <= windowStartMs) {
            return TrueBatteryDeltaBatch(
                emptyList(),
                emptyList(),
                previousCheckpoints.values.toList(),
                false,
                sourceTier,
                MeasurementQuality.MEASURED
            )
        }

        nextCheckpoints.putAll(previousCheckpoints)

        val windowDays = TimeAndFormatUtils.splitAcrossLocalDays(windowStartMs, windowEndMs)
        val totalWindowMs = (windowEndMs - windowStartMs).coerceAtLeast(1L)
        val dtHours = (totalWindowMs / ONE_HOUR_MS).coerceAtLeast(1.0 / 3600.0)
        // Strict physical per-app cap for a single delta window (no 120 mAh fixed floor!)
        val maxPlausibleTickAppMah = (dtHours * MAX_PLAUSIBLE_TIER1_APP_MA).coerceAtLeast(2.0)

        val globalReset = devPrev.bootCount != bootCount ||
            devPrev.resetToken != parsed.resetToken ||
            devPrev.sourceTier != sourceTier ||
            (parsed.batteryRealtimeMs > 0L && devPrev.cumWakelockMs > 0L && parsed.batteryRealtimeMs + 10_000L < devPrev.cumWakelockMs)

        val prevDisp = devPrev.cumOtherMah
        val deltaDisplayExcludedMah = parsed.displayExcludedMah?.let { curScr ->
            if (globalReset) curScr.coerceAtLeast(0.0)
            else (curScr - prevDisp).coerceAtLeast(0.0)
        }
        val prevSys = devPrev.cumCpuTimeMs / 1000.0
        val deltaSystemMah = parsed.systemServicesMah?.let { curSys ->
            if (globalReset) curSys.coerceAtLeast(0.0)
            else (curSys - prevSys).coerceAtLeast(0.0)
        }

        val nextDispHwm = parsed.displayExcludedMah?.let { if (globalReset) it else maxOf(prevDisp, it) } ?: prevDisp
        val nextSysHwm = parsed.systemServicesMah?.let { if (globalReset) it else maxOf(prevSys, it) } ?: prevSys

        nextCheckpoints[-1] = TrueBatteryCheckpointEntity(
            uid = -1,
            packageName = "__device_global__",
            bootCount = bootCount,
            resetToken = parsed.resetToken,
            capturedAtEpochMs = windowEndMs,
            cumTotalMah = parsed.wholeDeviceActualMah ?: parsed.wholeDeviceComputedMah ?: 0.0,
            cumCpuMah = 0.0,
            cumGpuMah = 0.0,
            cumWifiMah = 0.0,
            cumRadioMah = 0.0,
            cumWakelockMah = 0.0,
            cumOtherMah = nextDispHwm,
            cumCpuTimeMs = (nextSysHwm * 1000.0).roundToLong(),
            cumWakelockMs = if (parsed.batteryRealtimeMs > 0L) parsed.batteryRealtimeMs else devPrev.cumWakelockMs,
            cumWifiBytes = 0L,
            cumMobileBytes = 0L,
            cumFgMs = 0L,
            cumBgMs = 0L,
            sourceTier = sourceTier
        )

        val appMahByDay = mutableMapOf<Long, Double>()
        val focusMsByNonKbPkg = mutableMapOf<String, Long>()
        val uidByNonKbPkg = mutableMapOf<String, Int>()
        val sliceIndexByPkgAndDay = mutableMapOf<Pair<String, Long>, Int>()

        var kbPooledTotalMah = 0.0
        var kbPooledCpuMah = 0.0
        var kbPooledGpuMah = 0.0
        var kbPooledNetMah = 0.0
        var kbPooledWlMah = 0.0
        var kbPooledOtherMah = 0.0
        var kbPooledHasComps = false
        var kbPooledCpuTimeMs = 0L
        var kbPooledWlMs = 0L

        for ((uid, stat) in parsed.uidStats) {
            val pkg = uidToPackage[uid] ?: continue
            val prev = previousCheckpoints[uid]
            val act = activityByUid[uid]

            val useResetValues = globalReset ||
                prev == null ||
                prev.bootCount != bootCount ||
                prev.resetToken != parsed.resetToken ||
                prev.sourceTier != sourceTier

            var deltaTotalMah: Double
            var deltaCpuMah: Double
            var deltaGpuMah: Double
            var deltaWifiMah: Double
            var deltaRadioMah: Double
            var deltaWlMah: Double
            var deltaOtherMah: Double
            var deltaCpuTimeMs: Long
            var deltaWlMs: Long
            var deltaFgFromStatsMs: Long
            var deltaBgFromStatsMs: Long
            var deltaWifiBytes: Long
            var deltaMobBytes: Long

            val curWifi = act?.wifiBytesTotal ?: stat.wifiBytes
            val curMob = act?.mobileBytesTotal ?: stat.mobileBytes

            if (useResetValues) {
                val newUidPreExisting = !globalReset && prev == null && stat.totalAppMah > maxOf(3.0, maxPlausibleTickAppMah)
                if (newUidPreExisting || stat.totalAppMah > maxPlausibleTickAppMah) {
                    deltaTotalMah = 0.0
                    deltaCpuMah = 0.0
                    deltaGpuMah = 0.0
                    deltaWifiMah = 0.0
                    deltaRadioMah = 0.0
                    deltaWlMah = 0.0
                    deltaOtherMah = 0.0
                    deltaCpuTimeMs = 0L
                    deltaWlMs = 0L
                    deltaFgFromStatsMs = 0L
                    deltaBgFromStatsMs = 0L
                    deltaWifiBytes = 0L
                    deltaMobBytes = 0L
                } else {
                    deltaTotalMah = stat.totalAppMah.coerceAtLeast(0.0)
                    deltaCpuMah = stat.cpuMah.coerceAtLeast(0.0)
                    deltaGpuMah = stat.gpuMah.coerceAtLeast(0.0)
                    deltaWifiMah = stat.wifiMah.coerceAtLeast(0.0)
                    deltaRadioMah = stat.radioMah.coerceAtLeast(0.0)
                    deltaWlMah = stat.wakelockMah.coerceAtLeast(0.0)
                    deltaOtherMah = stat.otherResourceMah.coerceAtLeast(0.0)
                    deltaCpuTimeMs = if (!globalReset && prev == null) 0L else stat.cpuTimeMs
                    deltaWlMs = if (!globalReset && prev == null) 0L else stat.wakelockTimeMs
                    deltaFgFromStatsMs = if (!globalReset && prev == null) 0L else stat.fgTimeMs
                    deltaBgFromStatsMs = if (!globalReset && prev == null) 0L else maxOf(stat.bgTimeMs, stat.fgsTimeMs)
                    deltaWifiBytes = if (prev == null) 0L else curWifi
                    deltaMobBytes = if (prev == null) 0L else curMob
                }

                nextCheckpoints[uid] = checkpointFromTier1(
                    uid = uid,
                    packageName = pkg,
                    bootCount = bootCount,
                    resetToken = parsed.resetToken,
                    nowMs = windowEndMs,
                    stat = stat,
                    wifiBytes = curWifi,
                    mobileBytes = curMob,
                    sourceTier = sourceTier
                )
            } else {
                val rawDeltaTotal = (stat.totalAppMah - prev!!.cumTotalMah).coerceAtLeast(0.0)
                if (rawDeltaTotal > maxPlausibleTickAppMah) {
                    deltaTotalMah = 0.0
                    deltaCpuMah = 0.0
                    deltaGpuMah = 0.0
                    deltaWifiMah = 0.0
                    deltaRadioMah = 0.0
                    deltaWlMah = 0.0
                    deltaOtherMah = 0.0
                    deltaCpuTimeMs = 0L
                    deltaWlMs = 0L
                    deltaFgFromStatsMs = 0L
                    deltaBgFromStatsMs = 0L
                    deltaWifiBytes = 0L
                    deltaMobBytes = 0L
                } else {
                    deltaTotalMah = rawDeltaTotal
                    deltaCpuMah = (stat.cpuMah - prev.cumCpuMah).coerceAtLeast(0.0)
                    deltaGpuMah = (stat.gpuMah - prev.cumGpuMah).coerceAtLeast(0.0)
                    deltaWifiMah = (stat.wifiMah - prev.cumWifiMah).coerceAtLeast(0.0)
                    deltaRadioMah = (stat.radioMah - prev.cumRadioMah).coerceAtLeast(0.0)
                    deltaWlMah = (stat.wakelockMah - prev.cumWakelockMah).coerceAtLeast(0.0)
                    deltaOtherMah = (stat.otherResourceMah - prev.cumOtherMah).coerceAtLeast(0.0)
                    deltaCpuTimeMs = (stat.cpuTimeMs - prev.cumCpuTimeMs).coerceAtLeast(0L)
                    deltaWlMs = (stat.wakelockTimeMs - prev.cumWakelockMs).coerceAtLeast(0L)
                    deltaFgFromStatsMs = (stat.fgTimeMs - prev.cumFgMs).coerceAtLeast(0L)
                    deltaBgFromStatsMs = (maxOf(stat.bgTimeMs, stat.fgsTimeMs) - prev.cumBgMs).coerceAtLeast(0L)
                    deltaWifiBytes = (curWifi - prev.cumWifiBytes).coerceAtLeast(0L)
                    deltaMobBytes = (curMob - prev.cumMobileBytes).coerceAtLeast(0L)
                }

                nextCheckpoints[uid] = TrueBatteryCheckpointEntity(
                    uid = uid,
                    packageName = pkg,
                    bootCount = bootCount,
                    resetToken = parsed.resetToken,
                    capturedAtEpochMs = windowEndMs,
                    cumTotalMah = maxOf(prev.cumTotalMah, stat.totalAppMah),
                    cumCpuMah = maxOf(prev.cumCpuMah, stat.cpuMah),
                    cumGpuMah = maxOf(prev.cumGpuMah, stat.gpuMah),
                    cumWifiMah = maxOf(prev.cumWifiMah, stat.wifiMah),
                    cumRadioMah = maxOf(prev.cumRadioMah, stat.radioMah),
                    cumWakelockMah = maxOf(prev.cumWakelockMah, stat.wakelockMah),
                    cumOtherMah = maxOf(prev.cumOtherMah, stat.otherResourceMah),
                    cumCpuTimeMs = maxOf(prev.cumCpuTimeMs, stat.cpuTimeMs),
                    cumWakelockMs = maxOf(prev.cumWakelockMs, stat.wakelockTimeMs),
                    cumWifiBytes = maxOf(prev.cumWifiBytes, curWifi),
                    cumMobileBytes = maxOf(prev.cumMobileBytes, curMob),
                    cumFgMs = maxOf(prev.cumFgMs, stat.fgTimeMs),
                    cumBgMs = maxOf(prev.cumBgMs, maxOf(stat.bgTimeMs, stat.fgsTimeMs)),
                    sourceTier = sourceTier
                )
            }

            if (isKeyboardPackage(pkg)) {
                if (deltaTotalMah > 0.0001) {
                    kbPooledTotalMah += deltaTotalMah
                    val netMah = deltaWifiMah + deltaRadioMah
                    if (stat.hasComponentBreakdown &&
                        (deltaCpuMah + deltaGpuMah + netMah + deltaWlMah + deltaOtherMah) > 0.0
                    ) {
                        kbPooledHasComps = true
                        kbPooledCpuMah += deltaCpuMah
                        kbPooledGpuMah += deltaGpuMah
                        kbPooledNetMah += netMah
                        kbPooledWlMah += deltaWlMah
                        kbPooledOtherMah += deltaOtherMah
                    }
                    kbPooledCpuTimeMs += deltaCpuTimeMs
                    kbPooledWlMs += deltaWlMs
                }
                continue
            }

            uidByNonKbPkg.putIfAbsent(pkg, uid)

            // Observed focus & BG activity durations inside [windowStartMs, windowEndMs]
            val deltaFgMs = (act?.fgMs?.takeIf { it > 0L } ?: deltaFgFromStatsMs).coerceIn(0L, totalWindowMs)
            if (deltaFgMs > 0L) {
                focusMsByNonKbPkg[pkg] = maxOf(focusMsByNonKbPkg[pkg] ?: 0L, deltaFgMs)
            }
            val deltaBgMs = maxOf(act?.bgServiceMs ?: 0L, maxOf(deltaBgFromStatsMs, deltaWlMs))
                .coerceIn(0L, totalWindowMs)

            if (deltaTotalMah <= 0.0001) {
                continue
            }

            // Independent FG vs BG mAh split without display power or other-app interference
            val (fgMahTotal, bgMahTotal) = splitForegroundVsBackgroundMah(
                totalMah = deltaTotalMah,
                gpuMah = deltaGpuMah,
                fgMs = deltaFgMs,
                bgMs = deltaBgMs
            )

            val totalEnergyJ = mahToJoules(deltaTotalMah, voltageMv)
            val fgEnergyJ = mahToJoules(fgMahTotal, voltageMv)
            val bgEnergyJ = (totalEnergyJ - fgEnergyJ).coerceAtLeast(0.0)

            val netMahTotal = deltaWifiMah + deltaRadioMah
            val hasComps = stat.hasComponentBreakdown &&
                (deltaCpuMah + deltaGpuMah + netMahTotal + deltaWlMah + deltaOtherMah) > 0.0

            // Daily aggregation: allocate proportionally across local calendar days (typically 1 day, or 2 if crossing midnight)
            for (daySlice in windowDays) {
                val frac = (daySlice.durationMs.toDouble() / totalWindowMs.toDouble()).coerceIn(0.0, 1.0)
                val sliceFgMs = (deltaFgMs * frac).roundToLong()
                val sliceBgMs = (deltaBgMs * frac).roundToLong()
                val sTotalMah = deltaTotalMah * frac
                if (sTotalMah <= 0.0001) continue

                appMahByDay[daySlice.dayStartEpoch] = (appMahByDay[daySlice.dayStartEpoch] ?: 0.0) + sTotalMah
                sliceIndexByPkgAndDay[pkg to daySlice.dayStartEpoch] = appSlices.size

                appSlices.add(
                    ComputedAppHourSlice(
                        packageName = pkg,
                        uid = uid,
                        hourStartEpoch = daySlice.dayStartEpoch,
                        hourEndEpoch = daySlice.endMs,
                        localDate = daySlice.localDate,
                        year = daySlice.year,
                        month = daySlice.month,
                        dayOfMonth = daySlice.dayOfMonth,
                        hourOfDay = 0,
                        totalMah = sTotalMah,
                        foregroundMah = fgMahTotal * frac,
                        backgroundMah = bgMahTotal * frac,
                        totalEnergyJ = totalEnergyJ * frac,
                        foregroundEnergyJ = fgEnergyJ * frac,
                        backgroundEnergyJ = bgEnergyJ * frac,
                        foregroundMs = sliceFgMs,
                        backgroundActiveMs = sliceBgMs,
                        cpuMah = if (hasComps) deltaCpuMah * frac else null,
                        gpuMah = if (hasComps) deltaGpuMah * frac else null,
                        networkMah = if (hasComps) netMahTotal * frac else null,
                        wakelockMah = if (hasComps) deltaWlMah * frac else null,
                        otherResourceMah = if (hasComps) deltaOtherMah * frac else null,
                        cpuTimeMs = (deltaCpuTimeMs * frac).roundToLong(),
                        wakelockMs = (deltaWlMs * frac).roundToLong(),
                        wifiBytes = (deltaWifiBytes * frac).roundToLong(),
                        mobileBytes = (deltaMobBytes * frac).roundToLong(),
                        classification = MeasurementQuality.MEASURED,
                        sourceTier = sourceTier,
                        coverageRatio = 1.0
                    )
                )
            }
        }

        // Include any focused non-keyboard apps from observed timeline/IME weights even if missing from parsed.uidStats or having 0 own mAh
        for ((_, act) in activityByUid) {
            if (!isKeyboardPackage(act.packageName) && act.fgMs > 0L) {
                uidByNonKbPkg.putIfAbsent(act.packageName, act.uid)
                focusMsByNonKbPkg[act.packageName] = maxOf(focusMsByNonKbPkg[act.packageName] ?: 0L, act.fgMs.coerceIn(0L, totalWindowMs))
            }
        }

        // Reassign 100% of excluded keyboard mAh and energy strictly to focused app(s)
        if (kbPooledTotalMah > 0.0001) {
            val filteredImeWeights = keyboardFocusWeightsByPkg
                .filterKeys { pkg -> !isKeyboardPackage(pkg) }
                .filterValues { it > 0L }
            val explicitWeightSum = filteredImeWeights.values.sum()
            val targetWeights: Map<String, Double> = when {
                explicitWeightSum > 0L -> filteredImeWeights.mapValues { (_, w) -> w.toDouble() / explicitWeightSum.toDouble() }
                focusMsByNonKbPkg.values.sum() > 0L -> {
                    val fgSum = focusMsByNonKbPkg.values.sum().toDouble()
                    focusMsByNonKbPkg.mapValues { (_, fg) -> fg.toDouble() / fgSum }
                }
                else -> emptyMap()
            }

            if (targetWeights.isNotEmpty()) {
                val kbTotalEnergyJ = mahToJoules(kbPooledTotalMah, voltageMv)
                for ((targetPkg, share) in targetWeights) {
                    if (share <= 0.0) continue
                    val targetUid = uidByNonKbPkg[targetPkg]
                        ?: activityByUid.values.firstOrNull { it.packageName == targetPkg }?.uid
                        ?: 10_000
                    for (daySlice in windowDays) {
                        val dayFrac = (daySlice.durationMs.toDouble() / totalWindowMs.toDouble()).coerceIn(0.0, 1.0)
                        val addMah = kbPooledTotalMah * share * dayFrac
                        if (addMah <= 0.0001) continue
                        val addEnergyJ = kbTotalEnergyJ * share * dayFrac
                        appMahByDay[daySlice.dayStartEpoch] = (appMahByDay[daySlice.dayStartEpoch] ?: 0.0) + addMah

                        val existingIdx = sliceIndexByPkgAndDay[targetPkg to daySlice.dayStartEpoch]
                        if (existingIdx != null) {
                            val cur = appSlices[existingIdx]
                            appSlices[existingIdx] = cur.copy(
                                totalMah = cur.totalMah + addMah,
                                foregroundMah = cur.foregroundMah + addMah,
                                totalEnergyJ = cur.totalEnergyJ + addEnergyJ,
                                foregroundEnergyJ = cur.foregroundEnergyJ + addEnergyJ,
                                cpuMah = if (kbPooledHasComps) (cur.cpuMah ?: 0.0) + kbPooledCpuMah * share * dayFrac else cur.cpuMah,
                                gpuMah = if (kbPooledHasComps) (cur.gpuMah ?: 0.0) + kbPooledGpuMah * share * dayFrac else cur.gpuMah,
                                networkMah = if (kbPooledHasComps) (cur.networkMah ?: 0.0) + kbPooledNetMah * share * dayFrac else cur.networkMah,
                                wakelockMah = if (kbPooledHasComps) (cur.wakelockMah ?: 0.0) + kbPooledWlMah * share * dayFrac else cur.wakelockMah,
                                otherResourceMah = if (kbPooledHasComps) (cur.otherResourceMah ?: 0.0) + kbPooledOtherMah * share * dayFrac else cur.otherResourceMah,
                                cpuTimeMs = addNullableLong(cur.cpuTimeMs, (kbPooledCpuTimeMs * share * dayFrac).roundToLong()),
                                wakelockMs = addNullableLong(cur.wakelockMs, (kbPooledWlMs * share * dayFrac).roundToLong())
                            )
                        } else {
                            val focusMsForTarget = ((focusMsByNonKbPkg[targetPkg] ?: 0L) * dayFrac).roundToLong()
                            sliceIndexByPkgAndDay[targetPkg to daySlice.dayStartEpoch] = appSlices.size
                            appSlices.add(
                                ComputedAppHourSlice(
                                    packageName = targetPkg,
                                    uid = targetUid,
                                    hourStartEpoch = daySlice.dayStartEpoch,
                                    hourEndEpoch = daySlice.endMs,
                                    localDate = daySlice.localDate,
                                    year = daySlice.year,
                                    month = daySlice.month,
                                    dayOfMonth = daySlice.dayOfMonth,
                                    hourOfDay = 0,
                                    totalMah = addMah,
                                    foregroundMah = addMah,
                                    backgroundMah = 0.0,
                                    totalEnergyJ = addEnergyJ,
                                    foregroundEnergyJ = addEnergyJ,
                                    backgroundEnergyJ = 0.0,
                                    foregroundMs = focusMsForTarget,
                                    backgroundActiveMs = 0L,
                                    cpuMah = if (kbPooledHasComps) kbPooledCpuMah * share * dayFrac else null,
                                    gpuMah = if (kbPooledHasComps) kbPooledGpuMah * share * dayFrac else null,
                                    networkMah = if (kbPooledHasComps) kbPooledNetMah * share * dayFrac else null,
                                    wakelockMah = if (kbPooledHasComps) kbPooledWlMah * share * dayFrac else null,
                                    otherResourceMah = if (kbPooledHasComps) kbPooledOtherMah * share * dayFrac else null,
                                    cpuTimeMs = (kbPooledCpuTimeMs * share * dayFrac).roundToLong(),
                                    wakelockMs = (kbPooledWlMs * share * dayFrac).roundToLong(),
                                    wifiBytes = 0L,
                                    mobileBytes = 0L,
                                    classification = MeasurementQuality.MEASURED,
                                    sourceTier = sourceTier,
                                    coverageRatio = 1.0
                                )
                            )
                        }
                    }
                }
            }
        }

        val deviceSlices = windowDays.map { daySlice ->
            val frac = (daySlice.durationMs.toDouble() / totalWindowMs.toDouble()).coerceIn(0.0, 1.0)
            val appDayMah = appMahByDay[daySlice.dayStartEpoch] ?: 0.0
            val wholeSliceMah = wholeDeviceDeltaMah?.times(frac)
            val dispSliceMah = deltaDisplayExcludedMah?.times(frac)
            val sysSliceMah = deltaSystemMah?.times(frac)
            val unattr = wholeSliceMah?.let { whole ->
                (whole - appDayMah - (dispSliceMah ?: 0.0) - (sysSliceMah ?: 0.0)).coerceAtLeast(0.0)
            }
            TrueBatteryHourlyDeviceEntity(
                hourStartEpoch = daySlice.dayStartEpoch,
                hourEndEpoch = daySlice.endMs,
                localDate = daySlice.localDate,
                year = daySlice.year,
                month = daySlice.month,
                dayOfMonth = daySlice.dayOfMonth,
                hourOfDay = 0,
                wholeDeviceDischargeMah = wholeSliceMah,
                displayExcludedMah = dispSliceMah,
                systemServicesMah = sysSliceMah,
                appAttributableMah = appDayMah,
                unattributableMah = unattr,
                avgVoltageMv = voltageMv,
                measurementClassification = MeasurementQuality.MEASURED,
                coverageRatio = 1.0
            )
        }

        return TrueBatteryDeltaBatch(
            appSlices = appSlices,
            deviceSlices = deviceSlices,
            nextCheckpoints = nextCheckpoints.values.toList(),
            isFirstBaseline = false,
            sourceTier = sourceTier,
            classification = MeasurementQuality.MEASURED
        )
    }

    /**
     * Merges an incremental [slice] cleanly into an existing [TrueBatteryHourlyAppEntity] row
     * stored at unique `(packageName, hourStartEpoch)`. Preserves DST 23h/25h hour keys identically.
     */
    fun mergeIntoHourlyAppEntity(
        existing: TrueBatteryHourlyAppEntity?,
        slice: ComputedAppHourSlice
    ): TrueBatteryHourlyAppEntity {
        if (existing == null) {
            return TrueBatteryHourlyAppEntity(
                packageName = slice.packageName,
                uid = slice.uid,
                hourStartEpoch = slice.hourStartEpoch,
                hourEndEpoch = slice.hourEndEpoch,
                localDate = slice.localDate,
                year = slice.year,
                month = slice.month,
                dayOfMonth = slice.dayOfMonth,
                hourOfDay = slice.hourOfDay,
                totalMah = slice.totalMah,
                foregroundMah = slice.foregroundMah,
                backgroundMah = slice.backgroundMah,
                totalEnergyJ = slice.totalEnergyJ,
                foregroundEnergyJ = slice.foregroundEnergyJ,
                backgroundEnergyJ = slice.backgroundEnergyJ,
                foregroundMs = slice.foregroundMs,
                backgroundActiveMs = slice.backgroundActiveMs,
                cpuMah = slice.cpuMah,
                gpuMah = slice.gpuMah,
                networkMah = slice.networkMah,
                wakelockMah = slice.wakelockMah,
                otherResourceMah = slice.otherResourceMah,
                cpuTimeMs = slice.cpuTimeMs,
                wakelockMs = slice.wakelockMs,
                wifiBytes = slice.wifiBytes,
                mobileBytes = slice.mobileBytes,
                measurementClassification = slice.classification,
                sourceTier = slice.sourceTier,
                coverageRatio = slice.coverageRatio
            )
        }

        val combinedClassification = combineClassification(existing.measurementClassification, slice.classification)
        val combinedTier = if (existing.sourceTier == slice.sourceTier) slice.sourceTier
        else if (existing.sourceTier == TrueBatterySourceTiers.SHIZUKU_CHECKIN || slice.sourceTier == TrueBatterySourceTiers.SHIZUKU_CHECKIN) {
            TrueBatterySourceTiers.SHIZUKU_CHECKIN
        } else if (existing.sourceTier == TrueBatterySourceTiers.ADB_BATTERY_STATS || slice.sourceTier == TrueBatterySourceTiers.ADB_BATTERY_STATS) {
            TrueBatterySourceTiers.ADB_BATTERY_STATS
        } else slice.sourceTier

        return existing.copy(
            uid = slice.uid,
            hourEndEpoch = maxOf(existing.hourEndEpoch, slice.hourEndEpoch),
            totalMah = existing.totalMah + slice.totalMah,
            foregroundMah = existing.foregroundMah + slice.foregroundMah,
            backgroundMah = existing.backgroundMah + slice.backgroundMah,
            totalEnergyJ = existing.totalEnergyJ + slice.totalEnergyJ,
            foregroundEnergyJ = existing.foregroundEnergyJ + slice.foregroundEnergyJ,
            backgroundEnergyJ = existing.backgroundEnergyJ + slice.backgroundEnergyJ,
            foregroundMs = existing.foregroundMs + slice.foregroundMs,
            backgroundActiveMs = existing.backgroundActiveMs + slice.backgroundActiveMs,
            cpuMah = addNullableDouble(existing.cpuMah, slice.cpuMah),
            gpuMah = addNullableDouble(existing.gpuMah, slice.gpuMah),
            networkMah = addNullableDouble(existing.networkMah, slice.networkMah),
            wakelockMah = addNullableDouble(existing.wakelockMah, slice.wakelockMah),
            otherResourceMah = addNullableDouble(existing.otherResourceMah, slice.otherResourceMah),
            cpuTimeMs = addNullableLong(existing.cpuTimeMs, slice.cpuTimeMs),
            wakelockMs = addNullableLong(existing.wakelockMs, slice.wakelockMs),
            wifiBytes = addNullableLong(existing.wifiBytes, slice.wifiBytes),
            mobileBytes = addNullableLong(existing.mobileBytes, slice.mobileBytes),
            measurementClassification = combinedClassification,
            sourceTier = combinedTier,
            coverageRatio = ((existing.coverageRatio + slice.coverageRatio) / 2.0).coerceIn(0.0, 1.0)
        )
    }

    fun mergeIntoHourlyDeviceEntity(
        existing: TrueBatteryHourlyDeviceEntity?,
        slice: TrueBatteryHourlyDeviceEntity
    ): TrueBatteryHourlyDeviceEntity {
        if (existing == null) return slice
        val newWhole = addNullableDouble(existing.wholeDeviceDischargeMah, slice.wholeDeviceDischargeMah)
        val newDisp = addNullableDouble(existing.displayExcludedMah, slice.displayExcludedMah)
        val newSys = addNullableDouble(existing.systemServicesMah, slice.systemServicesMah)
        val newApp = existing.appAttributableMah + slice.appAttributableMah
        val newUnattr = newWhole?.let { (it - newApp - (newDisp ?: 0.0) - (newSys ?: 0.0)).coerceAtLeast(0.0) }
            ?: addNullableDouble(existing.unattributableMah, slice.unattributableMah)

        return existing.copy(
            hourEndEpoch = maxOf(existing.hourEndEpoch, slice.hourEndEpoch),
            wholeDeviceDischargeMah = newWhole,
            displayExcludedMah = newDisp,
            systemServicesMah = newSys,
            appAttributableMah = newApp,
            unattributableMah = newUnattr,
            avgVoltageMv = slice.avgVoltageMv ?: existing.avgVoltageMv,
            measurementClassification = combineClassification(existing.measurementClassification, slice.measurementClassification),
            coverageRatio = ((existing.coverageRatio + slice.coverageRatio) / 2.0).coerceIn(0.0, 1.0)
        )
    }

    fun splitForegroundVsBackgroundMah(
        totalMah: Double,
        gpuMah: Double,
        fgMs: Long,
        bgMs: Long
    ): Pair<Double, Double> {
        if (totalMah <= 0.0) return 0.0 to 0.0
        val clampedGpu = gpuMah.coerceIn(0.0, totalMah)
        val remainder = (totalMah - clampedGpu).coerceAtLeast(0.0)

        return when {
            fgMs > 0L && bgMs <= 0L -> totalMah to 0.0
            fgMs <= 0L -> {
                // App was not foregrounded: even minor render energy shouldn't leak into FG if fgMs == 0
                0.0 to totalMah
            }
            else -> {
                val fgWeight = fgMs * 1.35
                val bgWeight = bgMs * 1.0
                val fgShare = (fgWeight / (fgWeight + bgWeight)).coerceIn(0.0, 1.0)
                val fgMah = (clampedGpu + remainder * fgShare).coerceIn(0.0, totalMah)
                fgMah to (totalMah - fgMah).coerceAtLeast(0.0)
            }
        }
    }

    fun combineClassification(a: String, b: String): String {
        if (a == b) return a
        if (a == MeasurementQuality.UNAVAILABLE || b == MeasurementQuality.UNAVAILABLE) return MeasurementQuality.PARTIAL
        return MeasurementQuality.PARTIAL
    }

    private fun checkpointFromTier1(
        uid: Int,
        packageName: String,
        bootCount: Long,
        resetToken: String,
        nowMs: Long,
        stat: ParsedUidBatteryStats,
        wifiBytes: Long,
        mobileBytes: Long,
        sourceTier: String
    ): TrueBatteryCheckpointEntity = TrueBatteryCheckpointEntity(
        uid = uid,
        packageName = packageName,
        bootCount = bootCount,
        resetToken = resetToken,
        capturedAtEpochMs = nowMs,
        cumTotalMah = stat.totalAppMah,
        cumCpuMah = stat.cpuMah,
        cumGpuMah = stat.gpuMah,
        cumWifiMah = stat.wifiMah,
        cumRadioMah = stat.radioMah,
        cumWakelockMah = stat.wakelockMah,
        cumOtherMah = stat.otherResourceMah,
        cumCpuTimeMs = stat.cpuTimeMs,
        cumWakelockMs = stat.wakelockTimeMs,
        cumWifiBytes = wifiBytes,
        cumMobileBytes = mobileBytes,
        cumFgMs = stat.fgTimeMs,
        cumBgMs = maxOf(stat.bgTimeMs, stat.fgsTimeMs),
        sourceTier = sourceTier
    )

    private fun addNullableDouble(a: Double?, b: Double?): Double? = when {
        a == null && b == null -> null
        a == null -> b
        b == null -> a
        else -> a + b
    }

    private fun addNullableLong(a: Long?, b: Long?): Long? = when {
        a == null && b == null -> null
        a == null -> b
        b == null -> a
        else -> a + b
    }
}
