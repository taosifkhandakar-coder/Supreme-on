package com.example.domain

/**
 * Pure Kotlin parser for Android `dumpsys batterystats --checkin` (with `--charged` Estimated Power cross-check).
 *
 * Strictly enforces attribution isolation:
 * - Explicitly separates Display / Screen-on drain (`displayExcludedMah`) and never attributes it to apps.
 * - Explicitly segregates Android OS / root / system daemon UIDs (`uid < 10000`, e.g. 0, 1000) into
 *   [ParsedBatteryStatsSnapshot.systemServicesMah], never assigning them to user/app rows.
 * - Keeps foreground/background and hardware component counters (`cpu`, `gpu`, `wifi`, `radio`, `wakelock`, `other`)
 *   isolated per UID without cross-app contamination.
 */
data class ParsedUidBatteryStats(
    val uid: Int,
    val totalAppMah: Double,
    val cpuMah: Double,
    val gpuMah: Double,
    val wifiMah: Double,
    val radioMah: Double,
    val wakelockMah: Double,
    val otherResourceMah: Double,
    val hasComponentBreakdown: Boolean,
    val cpuTimeMs: Long,
    val wakelockTimeMs: Long,
    val fgTimeMs: Long,
    val fgsTimeMs: Long,
    val bgTimeMs: Long,
    val wifiBytes: Long,
    val mobileBytes: Long
) {
    val networkMah: Double get() = wifiMah + radioMah
}

data class ParsedBatteryStatsSnapshot(
    val uidStats: Map<Int, ParsedUidBatteryStats>,
    val wholeDeviceComputedMah: Double?,
    val wholeDeviceActualMah: Double?,
    val displayExcludedMah: Double?,
    val systemServicesMah: Double?,
    val resetToken: String,
    val batteryRealtimeMs: Long
)

object BatteryStatsCheckinParser {

    fun parse(rawDump: String): ParsedBatteryStatsSnapshot {
        val sections = rawDump.split("---HUMAN_POWER_SECTION---", limit = 2)
        val checkinText = sections[0]
        val humanPowerText = sections.getOrNull(1).orEmpty()

        class MutableUidAcc(val uid: Int) {
            var pwiUidMah: Double = 0.0
            var hasPwiUid: Boolean = false
            var pwiScreenMah: Double = 0.0
            var cpuMah: Double = 0.0
            var gpuMah: Double = 0.0
            var wifiMah: Double = 0.0
            var radioMah: Double = 0.0
            var wakelockMah: Double = 0.0
            var otherMah: Double = 0.0
            var hasComponents: Boolean = false
            var cpuTimeMs: Long = 0L
            var wakelockMs: Long = 0L
            var fgTimeMs: Long = 0L
            var fgsTimeMs: Long = 0L
            var bgTimeMs: Long = 0L
            var wifiBytes: Long = 0L
            var mobileBytes: Long = 0L

            // Cross-check values from Estimated power use block if checkin lacks pwi
            var humanTotalMah: Double = 0.0
            var hasHumanTotal: Boolean = false
            var humanScreenMah: Double = 0.0
            var humanCpuMah: Double = 0.0
            var humanGpuMah: Double = 0.0
            var humanWifiMah: Double = 0.0
            var humanRadioMah: Double = 0.0
            var humanWakelockMah: Double = 0.0
            var humanOtherMah: Double = 0.0
            var hasHumanComponents: Boolean = false
        }

        val uidMap = linkedMapOf<Int, MutableUidAcc>()
        fun accFor(uid: Int): MutableUidAcc = uidMap.getOrPut(uid) { MutableUidAcc(uid) }

        var globalComputedMah: Double? = null
        var globalMinDischargeMah: Double? = null
        var globalMaxDischargeMah: Double? = null
        var globalScreenMah = 0.0
        var hasGlobalScreen = false
        var globalIdleMah = 0.0
        var hasGlobalIdle = false
        var startClockToken = "0"
        var batteryRealtimeMs = 0L

        val linesBySection = linkedMapOf<String, MutableList<List<String>>>()
        val sectionsWithPwi = linkedSetOf<String>()

        checkinText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || !line.startsWith("9,")) return@forEach
            val parts = line.split(',')
            if (parts.size < 4) return@forEach

            parts[1].toIntOrNull() ?: return@forEach
            val section = parts[2]
            if (section != "l" && section != "c" && section != "u") return@forEach
            linesBySection.getOrPut(section) { mutableListOf() }.add(parts)
            if (parts[3] == "pwi") {
                sectionsWithPwi.add(section)
            }
        }

        // Select strictly ONE checkin report section in priority order:
        // "l" (SINCE_CHARGED) > "u" (SINCE_UNPLUGGED) > "c" (CURRENT)
        // Mixing l + c + u causes 2x–3x component power summation on every refresh.
        val chosenSection = when {
            "l" in sectionsWithPwi -> "l"
            "u" in sectionsWithPwi -> "u"
            "c" in sectionsWithPwi -> "c"
            "l" in linesBySection -> "l"
            "u" in linesBySection -> "u"
            "c" in linesBySection -> "c"
            else -> null
        }

        linesBySection[chosenSection]?.forEach { parts ->
            val uid = parts[1].toInt()
            val tag = parts[3]

            when {
                uid == 0 && tag == "bt" -> {
                    // 9,0,l,bt,<startCount>,<batRealtime>,<batUptime>,<totRealtime>,<totUptime>,<startClock>,...
                    batteryRealtimeMs = parts.getOrNull(5)?.toLongOrNull() ?: batteryRealtimeMs
                    val clock = parts.getOrNull(9)?.takeIf { it.isNotBlank() }
                    val startCount = parts.getOrNull(4)?.takeIf { it.isNotBlank() } ?: "0"
                    if (clock != null) {
                        startClockToken = "${startCount}_$clock"
                    }
                }
                uid == 0 && tag == "pws" -> {
                    // 9,0,l,pws,<batCapacityMah>,<computedTotalMah>,<minActualDrainMah>,<maxActualDrainMah>
                    globalComputedMah = parts.getOrNull(5)?.toDoubleOrNull() ?: globalComputedMah
                    globalMinDischargeMah = parts.getOrNull(6)?.toDoubleOrNull() ?: globalMinDischargeMah
                    globalMaxDischargeMah = parts.getOrNull(7)?.toDoubleOrNull() ?: globalMaxDischargeMah
                }
                uid == 0 && tag == "dc" -> {
                    // 9,0,l,dc,<screenOffUah>,<screenOnUah>,<screenDozeUah>,<batRealtimeMah>,...
                    val screenOff = parts.getOrNull(4)?.toDoubleOrNull()
                    val screenOn = parts.getOrNull(5)?.toDoubleOrNull()
                    if (globalMinDischargeMah == null && screenOff != null && screenOn != null) {
                        globalMinDischargeMah = (screenOff + screenOn).coerceAtLeast(0.0)
                    }
                }
                tag == "pwi" && parts.size >= 6 -> {
                    val component = parts[4].lowercase()
                    val mah = parts[5].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return@forEach
                    if (uid == 0) {
                        when {
                            component == "scrn" || component == "screen" || component == "display" -> {
                                globalScreenMah += mah
                                hasGlobalScreen = true
                            }
                            component == "idle" || component == "unaccounted" || component == "overcounted" -> {
                                if (component == "idle") {
                                    globalIdleMah += mah
                                    hasGlobalIdle = true
                                }
                            }
                        }
                    } else {
                        val acc = accFor(uid)
                        when {
                            component == "uid" -> {
                                acc.pwiUidMah = maxOf(acc.pwiUidMah, mah)
                                acc.hasPwiUid = true
                            }
                            component == "scrn" || component == "screen" || component == "display" || component == "smeared" -> {
                                acc.pwiScreenMah += mah
                            }
                            component == "cpu" -> {
                                acc.cpuMah += mah
                                acc.hasComponents = true
                            }
                            component == "gpu" -> {
                                acc.gpuMah += mah
                                acc.hasComponents = true
                            }
                            component == "wifi" -> {
                                acc.wifiMah += mah
                                acc.hasComponents = true
                            }
                            component == "radio" || component == "cell" || component == "mobile_radio" || component == "phone" -> {
                                acc.radioMah += mah
                                acc.hasComponents = true
                            }
                            component == "wl" || component == "wakelock" || component == "wkl" -> {
                                acc.wakelockMah += mah
                                acc.hasComponents = true
                            }
                            else -> {
                                // sensor, bluetooth, camera, flashlight, audio, video, gnss, gps, reattribution-safe non-screen misc
                                acc.otherMah += mah
                                acc.hasComponents = true
                            }
                        }
                    }
                }
                uid > 0 && tag == "cpu" -> {
                    val acc = accFor(uid)
                    val userMs = parts.getOrNull(4)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val sysMs = parts.getOrNull(5)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    acc.cpuTimeMs = maxOf(acc.cpuTimeMs, userMs + sysMs)
                }
                uid > 0 && (tag == "wl" || tag == "wkl") -> {
                    val acc = accFor(uid)
                    // 9,uid,l,wl,<name>,<fullMs>,f,<fullCount>,<partialMs>,p,<partialCount>,<windowMs>,w,<windowCount>
                    val fullMs = parts.getOrNull(5)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val partialMs = parts.getOrNull(8)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    // Avoid double-counting overlapping full and partial wakelocks on the same tag
                    acc.wakelockMs += maxOf(partialMs, fullMs)
                }
                uid > 0 && tag == "nt" -> {
                    val acc = accFor(uid)
                    val mobRx = parts.getOrNull(4)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val mobTx = parts.getOrNull(5)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val wifiRx = parts.getOrNull(6)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val wifiTx = parts.getOrNull(7)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    acc.mobileBytes += (mobRx + mobTx)
                    acc.wifiBytes += (wifiRx + wifiTx)
                }
                uid > 0 && tag == "fg" -> {
                    val acc = accFor(uid)
                    val fgMs = parts.getOrNull(4)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    acc.fgTimeMs = maxOf(acc.fgTimeMs, fgMs)
                }
                uid > 0 && tag == "fgs" -> {
                    val acc = accFor(uid)
                    val fgsMs = parts.getOrNull(4)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    acc.fgsTimeMs = maxOf(acc.fgsTimeMs, fgsMs)
                }
                uid > 0 && tag == "st" -> {
                    val acc = accFor(uid)
                    // 9,uid,l,st,<topMs>,<fgServiceMs>,<fgMs>,<bgMs>,<topSleepingMs>,<heavyMs>,<cachedMs>
                    val topMs = parts.getOrNull(4)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val fgsMs = parts.getOrNull(5)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val fgMs = parts.getOrNull(6)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    val bgMs = parts.getOrNull(7)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    acc.fgTimeMs = maxOf(acc.fgTimeMs, topMs)
                    acc.fgsTimeMs = maxOf(acc.fgsTimeMs, fgsMs)
                    // Keep fgMs out of background active time (only true background + foreground service)
                    acc.bgTimeMs = maxOf(acc.bgTimeMs, bgMs + fgsMs + (fgMs - topMs).coerceAtLeast(0L))
                }
            }
        }

        // Parse optional human-readable Estimated power use block (fills Xiaomi/HyperOS & Android 12-15 formats if needed)
        if (humanPowerText.isNotBlank()) {
            val uidLineRegex = Regex(
                """^\s*Uid\s+([^\s:(]+)(?:\s*\([^)]*\))?\s*:\s*([0-9.]+)(?:\s*mAh)?(?:\s*\((.*)\))?""",
                RegexOption.IGNORE_CASE
            )
            val globalScreenRegex = Regex("""^\s*(?:Screen|Display|ambient_display)\s*:\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
            val globalIdleRegex = Regex("""^\s*(?:Idle|system_services)\s*:\s*([0-9.]+)""", RegexOption.IGNORE_CASE)
            val componentRegex = Regex("""([a-zA-Z0-9_]+)\s*=\s*([0-9.]+)""")
            val capComputedRegex = Regex("""Computed drain:\s*([0-9.]+)\s*,\s*actual drain:\s*([0-9.]+)(?:\s*-\s*([0-9.]+))?""", RegexOption.IGNORE_CASE)
            val seenHumanUids = mutableSetOf<Int>()

            humanPowerText.lineSequence().forEach { rawLine ->
                capComputedRegex.find(rawLine)?.let { m ->
                    val comp = m.groupValues[1].toDoubleOrNull()
                    val act1 = m.groupValues[2].toDoubleOrNull()
                    val act2 = m.groupValues.getOrNull(3)?.toDoubleOrNull()
                    if (globalComputedMah == null && comp != null) globalComputedMah = comp
                    if (globalMinDischargeMah == null && act1 != null) {
                        globalMinDischargeMah = if (act2 != null) (act1 + act2) / 2.0 else act1
                    }
                }
                globalScreenRegex.find(rawLine)?.let { m ->
                    val sMah = m.groupValues[1].toDoubleOrNull()
                    if (!hasGlobalScreen && sMah != null) {
                        globalScreenMah = sMah
                        hasGlobalScreen = true
                    }
                }
                globalIdleRegex.find(rawLine)?.let { m ->
                    val iMah = m.groupValues[1].toDoubleOrNull()
                    if (!hasGlobalIdle && iMah != null) {
                        globalIdleMah += iMah
                        hasGlobalIdle = true
                    }
                }
                uidLineRegex.find(rawLine)?.let { m ->
                    val uidStr = m.groupValues[1]
                    val uid = parseAndroidUidString(uidStr) ?: return@forEach
                    if (!seenHumanUids.add(uid)) return@forEach
                    val total = m.groupValues[2].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return@forEach
                    val inner = m.groupValues.getOrNull(3).orEmpty()
                    val acc = accFor(uid)
                    acc.humanTotalMah = maxOf(acc.humanTotalMah, total)
                    acc.hasHumanTotal = true
                    componentRegex.findAll(inner).forEach { cm ->
                        val k = cm.groupValues[1].lowercase()
                        val v = cm.groupValues[2].toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return@forEach
                        when {
                            k == "screen" || k == "scrn" || k == "display" || k == "smeared" -> acc.humanScreenMah += v
                            k == "cpu" -> { acc.humanCpuMah += v; acc.hasHumanComponents = true }
                            k == "gpu" -> { acc.humanGpuMah += v; acc.hasHumanComponents = true }
                            k == "wifi" -> { acc.humanWifiMah += v; acc.hasHumanComponents = true }
                            k == "radio" || k == "cell" || k == "mobile_radio" || k == "phone" -> {
                                acc.humanRadioMah += v; acc.hasHumanComponents = true
                            }
                            k == "wakelock" || k == "wl" || k == "wkl" -> {
                                acc.humanWakelockMah += v; acc.hasHumanComponents = true
                            }
                            else -> { acc.humanOtherMah += v; acc.hasHumanComponents = true }
                        }
                    }
                }
            }
        }

        // Separate OS / Kernel / System daemon UIDs (< 10000) cleanly from application UIDs (>= 10000)
        var systemServicesTotalMah = if (hasGlobalIdle) globalIdleMah else 0.0
        var hasSystemServices = hasGlobalIdle
        val resolvedUids = linkedMapOf<Int, ParsedUidBatteryStats>()

        for ((uid, acc) in uidMap) {
            val useCheckin = acc.hasPwiUid || acc.hasComponents
            val cpu = if (acc.hasComponents) acc.cpuMah else if (acc.hasHumanComponents) acc.humanCpuMah else 0.0
            val gpu = if (acc.hasComponents) acc.gpuMah else if (acc.hasHumanComponents) acc.humanGpuMah else 0.0
            val wifi = if (acc.hasComponents) acc.wifiMah else if (acc.hasHumanComponents) acc.humanWifiMah else 0.0
            val radio = if (acc.hasComponents) acc.radioMah else if (acc.hasHumanComponents) acc.humanRadioMah else 0.0
            val wl = if (acc.hasComponents) acc.wakelockMah else if (acc.hasHumanComponents) acc.humanWakelockMah else 0.0
            val other = if (acc.hasComponents) acc.otherMah else if (acc.hasHumanComponents) acc.humanOtherMah else 0.0
            val hasComps = acc.hasComponents || acc.hasHumanComponents

            val compSum = cpu + gpu + wifi + radio + wl + other
            val rawUidTotal = when {
                useCheckin && acc.hasPwiUid -> (acc.pwiUidMah - acc.pwiScreenMah).coerceAtLeast(0.0)
                useCheckin -> compSum
                acc.hasHumanTotal -> (acc.humanTotalMah - acc.humanScreenMah).coerceAtLeast(0.0)
                acc.hasHumanComponents -> compSum
                else -> 0.0
            }
            val safeTotal = if (hasComps && rawUidTotal < compSum - 0.01) compSum else rawUidTotal

            if (uid < 10_000) {
                if (safeTotal > 0.0) {
                    systemServicesTotalMah += safeTotal
                    hasSystemServices = true
                }
                continue
            }

            if (safeTotal <= 0.0 && acc.cpuTimeMs == 0L && acc.wakelockMs == 0L &&
                acc.fgTimeMs == 0L && acc.bgTimeMs == 0L && acc.wifiBytes == 0L && acc.mobileBytes == 0L
            ) {
                continue
            }

            // Reconcile any uncategorized hardware residue into "other" only when components exist and total >= compSum
            val leftoverOther = if (hasComps && safeTotal > compSum) (safeTotal - compSum) else 0.0

            resolvedUids[uid] = ParsedUidBatteryStats(
                uid = uid,
                totalAppMah = safeTotal,
                cpuMah = cpu,
                gpuMah = gpu,
                wifiMah = wifi,
                radioMah = radio,
                wakelockMah = wl,
                otherResourceMah = other + leftoverOther,
                hasComponentBreakdown = hasComps,
                cpuTimeMs = acc.cpuTimeMs,
                wakelockTimeMs = acc.wakelockMs,
                fgTimeMs = acc.fgTimeMs,
                fgsTimeMs = acc.fgsTimeMs,
                bgTimeMs = acc.bgTimeMs,
                wifiBytes = acc.wifiBytes,
                mobileBytes = acc.mobileBytes
            )
        }

        val actualDischarge = when {
            globalMinDischargeMah != null && globalMaxDischargeMah != null ->
                (globalMinDischargeMah + globalMaxDischargeMah) / 2.0
            else -> globalMinDischargeMah ?: globalMaxDischargeMah
        }

        return ParsedBatteryStatsSnapshot(
            uidStats = resolvedUids,
            wholeDeviceComputedMah = globalComputedMah,
            wholeDeviceActualMah = actualDischarge,
            displayExcludedMah = if (hasGlobalScreen) globalScreenMah else null,
            systemServicesMah = if (hasSystemServices) systemServicesTotalMah else null,
            resetToken = startClockToken,
            batteryRealtimeMs = batteryRealtimeMs
        )
    }

    /**
     * Converts Android UID formatting (e.g., "10234", "u0a234", "u0s1000", "u10a45", "1000") into integer UID.
     */
    fun parseAndroidUidString(token: String): Int? {
        token.toIntOrNull()?.let { return it }
        val lower = token.lowercase().trim()
        val appMatch = Regex("""^u(\d+)a(\d+)$""").find(lower)
        if (appMatch != null) {
            val userId = appMatch.groupValues[1].toIntOrNull() ?: return null
            val appId = appMatch.groupValues[2].toIntOrNull() ?: return null
            return userId * 100_000 + 10_000 + appId
        }
        val sysMatch = Regex("""^u(\d+)s(\d+)$""").find(lower)
        if (sysMatch != null) {
            val userId = sysMatch.groupValues[1].toIntOrNull() ?: return null
            val sysId = sysMatch.groupValues[2].toIntOrNull() ?: return null
            return userId * 100_000 + sysId
        }
        if (lower == "root") return 0
        if (lower == "system") return 1000
        return null
    }
}
