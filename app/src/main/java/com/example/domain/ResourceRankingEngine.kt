package com.example.domain

import com.example.data.db.AppUsageSummaryRow
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class ResourceScoringCoefficients(
    val a: Double = 1.0, // Screen-on time weight (seconds)
    val b: Double = 1.0, // Energy consumption weight (joules)
    val c: Double = 1.0, // Mobile data weight (MB)
    val d: Double = 1.0, // Wi-Fi data weight (MB)
    val e: Double = 1.0  // Final score multiplier
) {
    fun normalized(): ResourceScoringCoefficients = ResourceScoringCoefficients(
        a = if (a.isFinite() && a >= 0.0) a else 1.0,
        b = if (b.isFinite() && b >= 0.0) b else 1.0,
        c = if (c.isFinite() && c >= 0.0) c else 1.0,
        d = if (d.isFinite() && d >= 0.0) d else 1.0,
        e = if (e.isFinite() && e >= 0.0) e else 1.0
    )

    companion object {
        fun defaults(): ResourceScoringCoefficients = ResourceScoringCoefficients(1.0, 1.0, 1.0, 1.0, 1.0)
    }
}

data class RankingProfile(
    val id: String,
    val name: String,
    val isBuiltIn: Boolean,
    val coefficients: ResourceScoringCoefficients
)

enum class RankingPeriod(val label: String, val shortLabel: String) {
    TODAY("Today", "Today"),
    LAST_24_HOURS("Last 24 Hours", "24h"),
    LAST_7_DAYS("Last 7 Days", "7d"),
    LAST_30_DAYS("Last 30 Days", "30d"),
    MONTHLY("Monthly", "Monthly"),
    YEARLY("Yearly", "Yearly"),
    ALL_TIME("All Time", "All Time")
}

data class AppResourceMeasurement(
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val screenOnMs: Long,
    val energyJoules: Double?,
    val mobileBytes: Long?,
    val wifiBytes: Long?
)

data class RankedAppEntry(
    val rank: Int,
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    // Exact underlying quantities in required units (s, J, MB, MB)
    val screenTimeSeconds: Double,
    val energyJoules: Double,
    val energyAvailable: Boolean,
    val mobileDataMb: Double,
    val mobileDataAvailable: Boolean,
    val wifiDataMb: Double,
    val wifiDataAvailable: Boolean,
    // Exact contributions & formula components
    val screenTimeContribution: Double, // T * a
    val energyContribution: Double,     // E * b
    val mobileContribution: Double,     // M * c
    val wifiContribution: Double,       // W * d
    val weightedSubtotal: Double,       // T*a + E*b + M*c + W*d
    val multiplierE: Double,            // e
    val finalScore: Double              // (T*a + E*b + M*c + W*d) * e
)

data class ResourceChampionBadge(
    val categoryTitle: String,
    val packageName: String,
    val appName: String,
    val metricValueFormatted: String,
    val detailText: String
)

data class ResourceChampions(
    val overallChampion: ResourceChampionBadge? = null,
    val screenTimeChampion: ResourceChampionBadge? = null,
    val energyChampion: ResourceChampionBadge? = null,
    val mobileDataChampion: ResourceChampionBadge? = null,
    val wifiChampion: ResourceChampionBadge? = null
)

data class RankingAchievementBadge(
    val title: String,
    val packageName: String,
    val appName: String,
    val highlightValue: String,
    val subtitle: String
)

data class RankingAchievements(
    val dailyChampion: RankingAchievementBadge? = null,
    val weeklyChampion: RankingAchievementBadge? = null,
    val biggestClimber: RankingAchievementBadge? = null,
    val hallOfFame: RankingAchievementBadge? = null
)

sealed interface ResourceRankingUiState {
    data object Disabled : ResourceRankingUiState
    data class Enabled(
        val period: RankingPeriod,
        val coefficients: ResourceScoringCoefficients,
        val activeProfileId: String,
        val profiles: List<RankingProfile>,
        val rankedApps: List<RankedAppEntry>,
        val champions: ResourceChampions,
        val achievements: RankingAchievements,
        val totalEvaluatedApps: Int,
        val includeSystemApps: Boolean,
        val searchQuery: String
    ) : ResourceRankingUiState
}

enum class AppCategoryRankId(val label: String, val shortLabel: String) {
    FOREGROUND_TIME("Foreground Time", "Screen Time"),
    ON_BATTERY_TIME("On-Battery Time", "On Battery"),
    SESSIONS("Sessions", "Sessions"),
    BATTERY_MAH("Battery (mAh)", "Battery mAh"),
    BATTERY_RATE("Drain Rate (%/h)", "Drain Rate"),
    ENERGY_J("Energy (J)", "Energy"),
    AVG_POWER("Avg Power (W)", "Avg Power"),
    NETWORK_TOTAL("Total Data", "Total Data"),
    NETWORK_WIFI("Wi-Fi Data", "Wi-Fi"),
    NETWORK_MOBILE("Mobile Data", "Mobile"),
    RANKING_POINTS("Ranking Points", "Ranking Pts")
}

data class AppCategoryRankItem(
    val category: AppCategoryRankId,
    val rank: Int?,
    val totalRanked: Int,
    val formattedValue: String,
    val sharePct: Double?,
    val relativeFraction: Float,
    val isRateMetric: Boolean,
    val belowOnBatteryThreshold: Boolean = false,
    val totalUnranked: Int = 0
)

data class AppAllCategoryRankingsSnapshot(
    val packageName: String,
    val period: RankingPeriod,
    val totalEvaluatedApps: Int,
    val items: List<AppCategoryRankItem> = emptyList(),
    val rankingPointsValue: Double? = null,
    val rankingPointsRank: Int? = null,
    val rankingPointsTotal: Int = 0,
    val totalQualifiedApps: Int = 0,
    val totalUnrankedApps: Int = 0,
    val onBatteryForegroundMs: Long = 0L,
    val isQualifiedForRanking: Boolean = false,
    val minOnBatteryForegroundMs: Long = ResourceRankingEngine.MIN_ON_BATTERY_FOREGROUND_FOR_RANKING_MS
)

data class CategoryRankedAppEntry(
    val rank: Int?,
    val packageName: String,
    val appName: String,
    val isSystemApp: Boolean,
    val formattedValue: String,
    val sharePct: Double?,
    val relativeFraction: Float,
    val rawValue: Double,
    val isRateMetric: Boolean,
    val isRanked: Boolean = true,
    val onBatteryForegroundMs: Long = 0L
)

data class CategoryLeaderboardSnapshot(
    val category: AppCategoryRankId,
    val period: RankingPeriod,
    val apps: List<CategoryRankedAppEntry> = emptyList(),
    val formattedTotalValue: String? = null,
    val isRateMetric: Boolean = false,
    val rankedCount: Int = 0,
    val unrankedCount: Int = 0,
    val minOnBatteryForegroundMs: Long = ResourceRankingEngine.MIN_ON_BATTERY_FOREGROUND_FOR_RANKING_MS
)

object ResourceRankingEngine {
    /** Matches [TimeAndFormatUtils.formatBytes] where 1 MB = 1,048,576 bytes. */
    const val BYTES_PER_MB = 1_048_576.0

    /**
     * Minimum foreground time accumulated while on battery required for an app to qualify
     * for ranking across all 11 category leaderboards.
     */
    const val MIN_ON_BATTERY_FOREGROUND_FOR_RANKING_MS: Long = 10L * 60L * 1000L

    fun isQualifiedForCategoryRanking(
        onBatteryForegroundMs: Long,
        minThresholdMs: Long = MIN_ON_BATTERY_FOREGROUND_FOR_RANKING_MS
    ): Boolean = onBatteryForegroundMs >= minThresholdMs.coerceAtLeast(0L)

    val builtInProfiles: List<RankingProfile> = emptyList()

    fun parseAllProfiles(profilesJson: String, currentCustomCoefficients: ResourceScoringCoefficients? = null): List<RankingProfile> {
        val userProfiles = linkedMapOf<String, RankingProfile>()
        if (profilesJson.isNotBlank()) {
            runCatching {
                val arr = JSONArray(profilesJson)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    val coeff = ResourceScoringCoefficients(
                        a = obj.optDouble("a", 1.0),
                        b = obj.optDouble("b", 1.0),
                        c = obj.optDouble("c", 1.0),
                        d = obj.optDouble("d", 1.0),
                        e = obj.optDouble("e", 1.0)
                    ).normalized()
                    userProfiles[id] = RankingProfile(
                        id = id,
                        name = name,
                        isBuiltIn = false,
                        coefficients = coeff
                    )
                }
            }
        }
        return userProfiles.values.toList()
    }

    fun serializeCustomProfiles(profiles: List<RankingProfile>): String {
        val toPersist = profiles.filter { !it.isBuiltIn }
        val arr = JSONArray()
        toPersist.forEach { prof ->
            val obj = JSONObject().apply {
                put("id", prof.id)
                put("name", prof.name)
                put("a", prof.coefficients.a)
                put("b", prof.coefficients.b)
                put("c", prof.coefficients.c)
                put("d", prof.coefficients.d)
                put("e", prof.coefficients.e)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    /**
     * Exact formula without normalization, percentages, logarithms, or unit conversions:
     * Score = (T * a + E * b + M * c + W * d) * e
     * T in seconds (s), E in joules (J), M in megabytes (MB), W in megabytes (MB).
     */
    fun computeEntry(
        measurement: AppResourceMeasurement,
        coefficients: ResourceScoringCoefficients,
        rank: Int = 0
    ): RankedAppEntry {
        val coeff = coefficients.normalized()
        val tSec = measurement.screenOnMs.coerceAtLeast(0L).toDouble() / 1000.0
        val rawEnergy = measurement.energyJoules?.takeIf { it.isFinite() }
        val eAvailable = rawEnergy != null
        val eJoules = rawEnergy?.coerceAtLeast(0.0) ?: 0.0
        val rawMobile = measurement.mobileBytes
        val mAvailable = rawMobile != null
        val mMb = if (rawMobile != null) rawMobile.coerceAtLeast(0L).toDouble() / BYTES_PER_MB else 0.0
        val rawWifi = measurement.wifiBytes
        val wAvailable = rawWifi != null
        val wMb = if (rawWifi != null) rawWifi.coerceAtLeast(0L).toDouble() / BYTES_PER_MB else 0.0

        val screenContribution = if (coeff.a == 0.0) 0.0 else tSec * coeff.a
        val energyContribution = if (coeff.b == 0.0) 0.0 else eJoules * coeff.b
        val mobileContribution = if (coeff.c == 0.0) 0.0 else mMb * coeff.c
        val wifiContribution = if (coeff.d == 0.0) 0.0 else wMb * coeff.d

        val subtotal = screenContribution + energyContribution + mobileContribution + wifiContribution
        val finalScore = if (coeff.e == 0.0) 0.0 else subtotal * coeff.e

        return RankedAppEntry(
            rank = rank,
            packageName = measurement.packageName,
            appName = measurement.appName,
            isSystemApp = measurement.isSystemApp,
            screenTimeSeconds = tSec,
            energyJoules = eJoules,
            energyAvailable = eAvailable,
            mobileDataMb = mMb,
            mobileDataAvailable = mAvailable,
            wifiDataMb = wMb,
            wifiDataAvailable = wAvailable,
            screenTimeContribution = screenContribution,
            energyContribution = energyContribution,
            mobileContribution = mobileContribution,
            wifiContribution = wifiContribution,
            weightedSubtotal = subtotal,
            multiplierE = coeff.e,
            finalScore = finalScore
        )
    }

    fun rankMeasurements(
        measurements: List<AppResourceMeasurement>,
        coefficients: ResourceScoringCoefficients,
        includeSystemApps: Boolean = true,
        searchQuery: String = ""
    ): List<RankedAppEntry> {
        val filtered = measurements.filter { item ->
            val sysOk = includeSystemApps || !item.isSystemApp
            val hasAnyUsage = item.screenOnMs > 0L ||
                (item.energyJoules ?: 0.0) > 0.0 ||
                (item.mobileBytes ?: 0L) > 0L ||
                (item.wifiBytes ?: 0L) > 0L
            val queryOk = searchQuery.isBlank() ||
                item.appName.contains(searchQuery, ignoreCase = true) ||
                item.packageName.contains(searchQuery, ignoreCase = true)
            sysOk && hasAnyUsage && queryOk
        }

        val scored = filtered.map { computeEntry(it, coefficients, rank = 0) }
            .sortedWith(
                compareByDescending<RankedAppEntry> { it.finalScore }
                    .thenByDescending { it.screenTimeSeconds }
                    .thenByDescending { it.energyJoules }
                    .thenByDescending { it.mobileDataMb + it.wifiDataMb }
                    .thenBy { it.appName.lowercase(Locale.US) }
            )

        return scored.mapIndexed { index, entry ->
            entry.copy(rank = index + 1)
        }
    }

    /**
     * Independent resource champions for the active period:
     * - Overall Resource Champion follows the user-configured formula score (#1).
     * - Screen Time, Energy, Mobile Data, and Wi-Fi Champions reflect raw consumption in exact units.
     */
    fun computeChampions(entries: List<RankedAppEntry>): ResourceChampions {
        if (entries.isEmpty()) return ResourceChampions()

        val overall = entries.firstOrNull { it.finalScore > 0.0 }?.let { top ->
            ResourceChampionBadge(
                categoryTitle = "Overall Resource Champion",
                packageName = top.packageName,
                appName = top.appName,
                metricValueFormatted = formatScore(top.finalScore),
                detailText = "Rank #1 • ${formatSeconds(top.screenTimeSeconds)} • ${formatJoules(top.energyJoules)}"
            )
        }

        val screenLeader = entries
            .filter { it.screenTimeSeconds > 0.0 }
            .maxByOrNull { it.screenTimeSeconds }
            ?.let { top ->
                ResourceChampionBadge(
                    categoryTitle = "Screen Time Champion",
                    packageName = top.packageName,
                    appName = top.appName,
                    metricValueFormatted = formatSeconds(top.screenTimeSeconds),
                    detailText = "${TimeAndFormatUtils.formatDurationSeconds((top.screenTimeSeconds * 1000.0).toLong())} screen-on"
                )
            }

        val energyLeader = entries
            .filter { it.energyAvailable && it.energyJoules > 0.0 }
            .maxByOrNull { it.energyJoules }
            ?.let { top ->
                ResourceChampionBadge(
                    categoryTitle = "Energy Champion",
                    packageName = top.packageName,
                    appName = top.appName,
                    metricValueFormatted = formatJoules(top.energyJoules),
                    detailText = "Highest attributed discharge energy"
                )
            }

        val mobileLeader = entries
            .filter { it.mobileDataAvailable && it.mobileDataMb > 0.0 }
            .maxByOrNull { it.mobileDataMb }
            ?.let { top ->
                ResourceChampionBadge(
                    categoryTitle = "Mobile Data Champion",
                    packageName = top.packageName,
                    appName = top.appName,
                    metricValueFormatted = formatMb(top.mobileDataMb),
                    detailText = "Top cellular traffic consumer"
                )
            }

        val wifiLeader = entries
            .filter { it.wifiDataAvailable && it.wifiDataMb > 0.0 }
            .maxByOrNull { it.wifiDataMb }
            ?.let { top ->
                ResourceChampionBadge(
                    categoryTitle = "Wi-Fi Champion",
                    packageName = top.packageName,
                    appName = top.appName,
                    metricValueFormatted = formatMb(top.wifiDataMb),
                    detailText = "Top Wi-Fi traffic consumer"
                )
            }

        return ResourceChampions(
            overallChampion = overall,
            screenTimeChampion = screenLeader,
            energyChampion = energyLeader,
            mobileDataChampion = mobileLeader,
            wifiChampion = wifiLeader
        )
    }

    fun computeAchievements(
        todayEntries: List<RankedAppEntry>,
        yesterdayEntries: List<RankedAppEntry>,
        weeklyEntries: List<RankedAppEntry>,
        allTimeEntries: List<RankedAppEntry>
    ): RankingAchievements {
        val dailyChampion = todayEntries.firstOrNull { it.finalScore > 0.0 }?.let { top ->
            RankingAchievementBadge(
                title = "Daily Champion",
                packageName = top.packageName,
                appName = top.appName,
                highlightValue = "${formatScore(top.finalScore)} pts",
                subtitle = "Today's #1 ranked resource leader"
            )
        }

        val weeklyChampion = weeklyEntries.firstOrNull { it.finalScore > 0.0 }?.let { top ->
            RankingAchievementBadge(
                title = "Weekly Champion",
                packageName = top.packageName,
                appName = top.appName,
                highlightValue = "${formatScore(top.finalScore)} pts",
                subtitle = "Last 7 Days #1 resource leader"
            )
        }

        val biggestClimber = computeBiggestClimber(todayEntries, yesterdayEntries)

        val hallOfFame = allTimeEntries.firstOrNull { it.finalScore > 0.0 }?.let { top ->
            RankingAchievementBadge(
                title = "Hall of Fame",
                packageName = top.packageName,
                appName = top.appName,
                highlightValue = "${formatScore(top.finalScore)} pts",
                subtitle = "All-Time lifetime #1 resource leader"
            )
        }

        return RankingAchievements(
            dailyChampion = dailyChampion,
            weeklyChampion = weeklyChampion,
            biggestClimber = biggestClimber,
            hallOfFame = hallOfFame
        )
    }

    private fun computeBiggestClimber(
        todayEntries: List<RankedAppEntry>,
        yesterdayEntries: List<RankedAppEntry>
    ): RankingAchievementBadge? {
        if (todayEntries.isEmpty() || yesterdayEntries.isEmpty()) return null
        val yesterdayRankByPkg = yesterdayEntries.associate { it.packageName to it.rank }
        val yesterdayScoreByPkg = yesterdayEntries.associate { it.packageName to it.finalScore }
        val unrankedBaseline = yesterdayEntries.size + 1

        data class ClimbCandidate(
            val entry: RankedAppEntry,
            val rankDelta: Int,
            val prevRank: Int?,
            val scoreGain: Double
        )

        val candidates = todayEntries
            .filter { it.finalScore > 0.0 }
            .mapNotNull { cur ->
                val prevRank = yesterdayRankByPkg[cur.packageName]
                val prevScore = yesterdayScoreByPkg[cur.packageName] ?: 0.0
                val baselineRank = prevRank ?: unrankedBaseline
                val rankDelta = baselineRank - cur.rank
                val scoreGain = cur.finalScore - prevScore
                if (rankDelta > 0) {
                    ClimbCandidate(cur, rankDelta, prevRank, scoreGain)
                } else null
            }

        val best = candidates.maxWithOrNull(
            compareBy<ClimbCandidate> { it.rankDelta }
                .thenBy { it.scoreGain }
                .thenByDescending { it.entry.finalScore }
        ) ?: return null

        val fromLabel = best.prevRank?.let { "#$it" } ?: "Unranked"
        return RankingAchievementBadge(
            title = "Biggest Climber",
            packageName = best.entry.packageName,
            appName = best.entry.appName,
            highlightValue = "+${best.rankDelta} rank${if (best.rankDelta == 1) "" else "s"}",
            subtitle = "Rose $fromLabel → #${best.entry.rank} vs yesterday"
        )
    }

    fun resolvePeriodDateRange(
        period: RankingPeriod,
        installEpochMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): LocalDateRange? = when (period) {
        RankingPeriod.TODAY -> TimeAndFormatUtils.resolveDateRange(DateRangePreset.TODAY, installEpochMs = installEpochMs, nowMs = nowMs)
        RankingPeriod.LAST_24_HOURS -> null // Uses exact epoch bounds
        RankingPeriod.LAST_7_DAYS -> TimeAndFormatUtils.resolveDateRange(DateRangePreset.LAST_7_DAYS, installEpochMs = installEpochMs, nowMs = nowMs)
        RankingPeriod.LAST_30_DAYS -> TimeAndFormatUtils.resolveDateRange(DateRangePreset.LAST_30_DAYS, installEpochMs = installEpochMs, nowMs = nowMs)
        RankingPeriod.MONTHLY -> TimeAndFormatUtils.resolveDateRange(DateRangePreset.THIS_MONTH, installEpochMs = installEpochMs, nowMs = nowMs)
        RankingPeriod.YEARLY -> TimeAndFormatUtils.resolveDateRange(DateRangePreset.THIS_YEAR, installEpochMs = installEpochMs, nowMs = nowMs)
        RankingPeriod.ALL_TIME -> TimeAndFormatUtils.resolveDateRange(DateRangePreset.LIFETIME, installEpochMs = installEpochMs, nowMs = nowMs)
    }

    fun formatScore(score: Double): String {
        val safe = if (score.isFinite() && score >= 0.0) score else 0.0
        return when {
            safe >= 1000.0 -> String.format(Locale.US, "%,.1f", safe)
            safe >= 10.0 -> String.format(Locale.US, "%.2f", safe)
            else -> String.format(Locale.US, "%.3f", safe)
        }
    }

    fun formatCoeff(value: Double): String {
        val safe = if (value.isFinite() && value >= 0.0) value else 0.0
        return if (safe % 1.0 == 0.0) {
            String.format(Locale.US, "%.0f", safe)
        } else {
            val s = String.format(Locale.US, "%.4f", safe).trimEnd('0').trimEnd('.')
            if (s.isEmpty()) "0" else s
        }
    }

    fun formatSeconds(seconds: Double): String {
        val safe = if (seconds.isFinite() && seconds >= 0.0) seconds else 0.0
        return if (safe >= 1000.0) {
            String.format(Locale.US, "%,.0f s", safe)
        } else if (safe % 1.0 == 0.0) {
            String.format(Locale.US, "%.0f s", safe)
        } else {
            String.format(Locale.US, "%.1f s", safe)
        }
    }

    fun formatJoules(joules: Double): String {
        val safe = if (joules.isFinite() && joules >= 0.0) joules else 0.0
        return if (safe >= 1000.0) {
            String.format(Locale.US, "%,.1f J", safe)
        } else {
            String.format(Locale.US, "%.1f J", safe)
        }
    }

    fun formatMb(mb: Double): String {
        val safe = if (mb.isFinite() && mb >= 0.0) mb else 0.0
        return if (safe >= 100.0) {
            String.format(Locale.US, "%,.1f MB", safe)
        } else {
            String.format(Locale.US, "%.2f MB", safe)
        }
    }

    fun computeAllCategoryRankingsForApp(
        targetPackageName: String,
        period: RankingPeriod,
        rows: List<AppUsageSummaryRow>,
        coefficients: ResourceScoringCoefficients,
        effectiveCapacityMah: Double,
        includeSystemApps: Boolean = true,
        appLabelResolver: (String) -> String = { it },
        minOnBatteryForegroundMs: Long = MIN_ON_BATTERY_FOREGROUND_FOR_RANKING_MS
    ): AppAllCategoryRankingsSnapshot {
        val safeMinMs = minOnBatteryForegroundMs.coerceAtLeast(0L)
        val eligibleRows = rows.filter { r ->
            val sysOk = includeSystemApps || r.isSystemApp != true || r.packageName == targetPackageName
            val wifiBytes = if (r.wifiRxBytes == null && r.wifiTxBytes == null) 0L else (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L)
            val mobBytes = if (r.mobileRxBytes == null && r.mobileTxBytes == null) 0L else (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
            val hasActivity = r.totalForegroundMs > 0L ||
                r.onBatteryForegroundMs > 0L ||
                r.sessionCount > 0 ||
                (r.attributedMah ?: 0.0) > 0.0 ||
                (r.attributedEnergyJ ?: 0.0) > 0.0 ||
                wifiBytes > 0L ||
                mobBytes > 0L
            sysOk && (hasActivity || r.packageName == targetPackageName)
        }

        val targetRow = eligibleRows.firstOrNull { it.packageName == targetPackageName }
        val targetOnBatteryMs = targetRow?.onBatteryForegroundMs ?: 0L
        val targetQualified = isQualifiedForCategoryRanking(targetOnBatteryMs, safeMinMs)
        val totalQualifiedApps = eligibleRows.count { isQualifiedForCategoryRanking(it.onBatteryForegroundMs, safeMinMs) }
        val totalUnrankedApps = (eligibleRows.size - totalQualifiedApps).coerceAtLeast(0)
        val rankedEntryByPkg = eligibleRows.associate { r ->
            val wifiBytes = if (r.wifiRxBytes == null && r.wifiTxBytes == null) null else (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L)
            val mobBytes = if (r.mobileRxBytes == null && r.mobileTxBytes == null) null else (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
            val meas = AppResourceMeasurement(
                packageName = r.packageName,
                appName = r.appName?.takeIf { it.isNotBlank() } ?: appLabelResolver(r.packageName),
                isSystemApp = r.isSystemApp ?: false,
                screenOnMs = r.totalForegroundMs,
                energyJoules = r.attributedEnergyJ,
                mobileBytes = mobBytes,
                wifiBytes = wifiBytes
            )
            r.packageName to computeEntry(meas, coefficients, rank = 0)
        }

        val categoryComparator = compareByDescending<Pair<AppUsageSummaryRow, Double>> { it.second }
            .thenByDescending { it.first.totalForegroundMs }
            .thenBy { it.first.packageName }

        val categoryItems = AppCategoryRankId.entries.map { cat ->
            val isRate = cat == AppCategoryRankId.BATTERY_RATE || cat == AppCategoryRankId.AVG_POWER
            val withValues = eligibleRows.mapNotNull { r ->
                extractCategoryValue(r, cat, effectiveCapacityMah, rankedEntryByPkg[r.packageName]?.finalScore)?.let { v -> r to v }
            }
            val (qualifiedRaw, unrankedRaw) = withValues.partition { isQualifiedForCategoryRanking(it.first.onBatteryForegroundMs, safeMinMs) }
            val rankedList = qualifiedRaw.sortedWith(categoryComparator)
            val unrankedList = unrankedRaw.sortedWith(categoryComparator)

            val idx = rankedList.indexOfFirst { it.first.packageName == targetPackageName }
            val rank = if (idx >= 0) idx + 1 else null
            val unrankedIdx = unrankedList.indexOfFirst { it.first.packageName == targetPackageName }
            val belowThreshold = unrankedIdx >= 0
            val targetValue = when {
                idx >= 0 -> rankedList[idx].second
                unrankedIdx >= 0 -> unrankedList[unrankedIdx].second
                else -> targetRow?.let {
                    extractCategoryValue(it, cat, effectiveCapacityMah, rankedEntryByPkg[it.packageName]?.finalScore)
                }
            }
            val topValue = rankedList.firstOrNull()?.second ?: unrankedList.firstOrNull()?.second ?: 0.0
            val sumValue = withValues.sumOf { it.second }

            val sharePct = if (!isRate && targetValue != null && sumValue > 0.0) {
                (targetValue / sumValue) * 100.0
            } else null

            val relativeFraction = if (targetValue != null && topValue > 0.0) {
                (targetValue / topValue).toFloat().coerceIn(0f, 1f)
            } else 0f

            AppCategoryRankItem(
                category = cat,
                rank = rank,
                totalRanked = rankedList.size,
                formattedValue = formatCategoryValue(targetRow, cat, targetValue),
                sharePct = sharePct,
                relativeFraction = relativeFraction,
                isRateMetric = isRate,
                belowOnBatteryThreshold = belowThreshold,
                totalUnranked = unrankedList.size
            )
        }

        val ptsItem = categoryItems.firstOrNull { it.category == AppCategoryRankId.RANKING_POINTS }
        val targetPts = targetRow?.let { rankedEntryByPkg[it.packageName]?.finalScore }

        return AppAllCategoryRankingsSnapshot(
            packageName = targetPackageName,
            period = period,
            totalEvaluatedApps = eligibleRows.size,
            items = categoryItems,
            rankingPointsValue = targetPts,
            rankingPointsRank = ptsItem?.rank,
            rankingPointsTotal = ptsItem?.totalRanked ?: 0,
            totalQualifiedApps = totalQualifiedApps,
            totalUnrankedApps = totalUnrankedApps,
            onBatteryForegroundMs = targetOnBatteryMs,
            isQualifiedForRanking = targetQualified,
            minOnBatteryForegroundMs = safeMinMs
        )
    }

    fun computeCategoryLeaderboard(
        category: AppCategoryRankId,
        period: RankingPeriod,
        rows: List<AppUsageSummaryRow>,
        coefficients: ResourceScoringCoefficients,
        effectiveCapacityMah: Double,
        includeSystemApps: Boolean = true,
        appLabelResolver: (String) -> String = { it },
        minOnBatteryForegroundMs: Long = MIN_ON_BATTERY_FOREGROUND_FOR_RANKING_MS
    ): CategoryLeaderboardSnapshot {
        val safeMinMs = minOnBatteryForegroundMs.coerceAtLeast(0L)
        val eligibleRows = rows.filter { r ->
            val sysOk = includeSystemApps || r.isSystemApp != true
            val wifiBytes = if (r.wifiRxBytes == null && r.wifiTxBytes == null) 0L else (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L)
            val mobBytes = if (r.mobileRxBytes == null && r.mobileTxBytes == null) 0L else (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
            val hasActivity = r.totalForegroundMs > 0L ||
                r.onBatteryForegroundMs > 0L ||
                r.sessionCount > 0 ||
                (r.attributedMah ?: 0.0) > 0.0 ||
                (r.attributedEnergyJ ?: 0.0) > 0.0 ||
                wifiBytes > 0L ||
                mobBytes > 0L
            sysOk && hasActivity
        }

        val rankedEntryByPkg = if (category == AppCategoryRankId.RANKING_POINTS) {
            eligibleRows.associate { r ->
                val wifiBytes = if (r.wifiRxBytes == null && r.wifiTxBytes == null) null else (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L)
                val mobBytes = if (r.mobileRxBytes == null && r.mobileTxBytes == null) null else (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
                val meas = AppResourceMeasurement(
                    packageName = r.packageName,
                    appName = r.appName?.takeIf { it.isNotBlank() } ?: appLabelResolver(r.packageName),
                    isSystemApp = r.isSystemApp ?: false,
                    screenOnMs = r.totalForegroundMs,
                    energyJoules = r.attributedEnergyJ,
                    mobileBytes = mobBytes,
                    wifiBytes = wifiBytes
                )
                r.packageName to computeEntry(meas, coefficients, rank = 0)
            }
        } else emptyMap()

        val isRate = category == AppCategoryRankId.BATTERY_RATE || category == AppCategoryRankId.AVG_POWER
        val categoryComparator = compareByDescending<Pair<AppUsageSummaryRow, Double>> { it.second }
            .thenByDescending { it.first.totalForegroundMs }
            .thenBy { it.first.packageName }

        val withValues = eligibleRows.mapNotNull { r ->
            extractCategoryValue(r, category, effectiveCapacityMah, rankedEntryByPkg[r.packageName]?.finalScore)?.let { v -> r to v }
        }
        val (qualifiedRaw, unrankedRaw) = withValues.partition { isQualifiedForCategoryRanking(it.first.onBatteryForegroundMs, safeMinMs) }
        val rankedList = qualifiedRaw.sortedWith(categoryComparator)
        val unrankedList = unrankedRaw.sortedWith(categoryComparator)

        val topValue = rankedList.firstOrNull()?.second ?: unrankedList.firstOrNull()?.second ?: 0.0
        val sumValue = withValues.sumOf { it.second }

        val rankedEntries = rankedList.mapIndexed { idx, (row, rawVal) ->
            val resolvedName = row.appName?.takeIf { it.isNotBlank() } ?: appLabelResolver(row.packageName)
            val sharePct = if (!isRate && sumValue > 0.0) (rawVal / sumValue) * 100.0 else null
            val relFrac = if (topValue > 0.0) (rawVal / topValue).toFloat().coerceIn(0f, 1f) else 0f
            CategoryRankedAppEntry(
                rank = idx + 1,
                packageName = row.packageName,
                appName = resolvedName,
                isSystemApp = row.isSystemApp ?: false,
                formattedValue = formatCategoryValue(row, category, rawVal),
                sharePct = sharePct,
                relativeFraction = relFrac,
                rawValue = rawVal,
                isRateMetric = isRate,
                isRanked = true,
                onBatteryForegroundMs = row.onBatteryForegroundMs
            )
        }

        val unrankedEntries = unrankedList.map { (row, rawVal) ->
            val resolvedName = row.appName?.takeIf { it.isNotBlank() } ?: appLabelResolver(row.packageName)
            val sharePct = if (!isRate && sumValue > 0.0) (rawVal / sumValue) * 100.0 else null
            val relFrac = if (topValue > 0.0) (rawVal / topValue).toFloat().coerceIn(0f, 1f) else 0f
            CategoryRankedAppEntry(
                rank = null,
                packageName = row.packageName,
                appName = resolvedName,
                isSystemApp = row.isSystemApp ?: false,
                formattedValue = formatCategoryValue(row, category, rawVal),
                sharePct = sharePct,
                relativeFraction = relFrac,
                rawValue = rawVal,
                isRateMetric = isRate,
                isRanked = false,
                onBatteryForegroundMs = row.onBatteryForegroundMs
            )
        }

        val totalFormatted = if (!isRate && withValues.isNotEmpty()) {
            when (category) {
                AppCategoryRankId.FOREGROUND_TIME,
                AppCategoryRankId.ON_BATTERY_TIME -> TimeAndFormatUtils.formatDurationSeconds(sumValue.toLong())
                AppCategoryRankId.SESSIONS -> "${sumValue.toInt()}"
                AppCategoryRankId.BATTERY_MAH -> TimeAndFormatUtils.formatMah(sumValue)
                AppCategoryRankId.ENERGY_J -> TimeAndFormatUtils.formatEnergyJ(sumValue)
                AppCategoryRankId.NETWORK_TOTAL,
                AppCategoryRankId.NETWORK_WIFI,
                AppCategoryRankId.NETWORK_MOBILE -> TimeAndFormatUtils.formatBytes(sumValue.toLong())
                AppCategoryRankId.RANKING_POINTS -> "${formatScore(sumValue)} pts"
                AppCategoryRankId.BATTERY_RATE,
                AppCategoryRankId.AVG_POWER -> null
            }
        } else null

        return CategoryLeaderboardSnapshot(
            category = category,
            period = period,
            apps = rankedEntries + unrankedEntries,
            formattedTotalValue = totalFormatted,
            isRateMetric = isRate,
            rankedCount = rankedEntries.size,
            unrankedCount = unrankedEntries.size,
            minOnBatteryForegroundMs = safeMinMs
        )
    }

    private fun extractCategoryValue(
        r: AppUsageSummaryRow,
        category: AppCategoryRankId,
        effectiveCapacityMah: Double,
        rankingPointsScore: Double?
    ): Double? {
        val wifiBytes = if (r.wifiRxBytes == null && r.wifiTxBytes == null) null else (r.wifiRxBytes ?: 0L) + (r.wifiTxBytes ?: 0L)
        val mobBytes = if (r.mobileRxBytes == null && r.mobileTxBytes == null) null else (r.mobileRxBytes ?: 0L) + (r.mobileTxBytes ?: 0L)
        val totalBytes = if (wifiBytes == null && mobBytes == null) null else (wifiBytes ?: 0L) + (mobBytes ?: 0L)
        return when (category) {
            AppCategoryRankId.FOREGROUND_TIME -> r.totalForegroundMs.takeIf { it > 0L }?.toDouble()
            AppCategoryRankId.ON_BATTERY_TIME -> r.onBatteryForegroundMs.takeIf { it > 0L }?.toDouble()
            AppCategoryRankId.SESSIONS -> r.sessionCount.takeIf { it > 0 }?.toDouble()
            AppCategoryRankId.BATTERY_MAH -> r.attributedMah?.takeIf { it > 0.0 }
            AppCategoryRankId.BATTERY_RATE -> BatteryMathEngine.computeAppBatteryRatePctPerHr(
                r.attributedMah,
                r.onBatteryForegroundMs,
                effectiveCapacityMah
            )?.takeIf { it > 0.0 }
            AppCategoryRankId.ENERGY_J -> r.attributedEnergyJ?.takeIf { it > 0.0 }
            AppCategoryRankId.AVG_POWER -> BatteryMathEngine.computeAveragePowerWatts(
                r.attributedEnergyJ,
                r.onBatteryForegroundMs
            )?.takeIf { it > 0.0 }
            AppCategoryRankId.NETWORK_TOTAL -> totalBytes?.takeIf { it > 0L }?.toDouble()
            AppCategoryRankId.NETWORK_WIFI -> wifiBytes?.takeIf { it > 0L }?.toDouble()
            AppCategoryRankId.NETWORK_MOBILE -> mobBytes?.takeIf { it > 0L }?.toDouble()
            AppCategoryRankId.RANKING_POINTS -> rankingPointsScore?.takeIf { it > 0.0 }
        }
    }

    private fun formatCategoryValue(
        r: AppUsageSummaryRow?,
        category: AppCategoryRankId,
        rawVal: Double?
    ): String {
        if (r == null && rawVal == null) return "—"
        return when (category) {
            AppCategoryRankId.FOREGROUND_TIME -> TimeAndFormatUtils.formatDurationSeconds(r?.totalForegroundMs ?: 0L)
            AppCategoryRankId.ON_BATTERY_TIME -> TimeAndFormatUtils.formatDurationSeconds(r?.onBatteryForegroundMs ?: 0L)
            AppCategoryRankId.SESSIONS -> "${r?.sessionCount ?: 0}"
            AppCategoryRankId.BATTERY_MAH -> if (rawVal != null) TimeAndFormatUtils.formatMah(rawVal) else if (r?.attributedMah != null) TimeAndFormatUtils.formatMah(r.attributedMah) else "—"
            AppCategoryRankId.BATTERY_RATE -> TimeAndFormatUtils.formatPctPerHour(rawVal)
            AppCategoryRankId.ENERGY_J -> if (rawVal != null) TimeAndFormatUtils.formatEnergyJ(rawVal) else if (r?.attributedEnergyJ != null) TimeAndFormatUtils.formatEnergyJ(r.attributedEnergyJ) else "—"
            AppCategoryRankId.AVG_POWER -> if (rawVal != null) TimeAndFormatUtils.formatPowerW(rawVal) else "—"
            AppCategoryRankId.NETWORK_TOTAL -> {
                val wifi = if (r?.wifiRxBytes == null && r?.wifiTxBytes == null) null else (r?.wifiRxBytes ?: 0L) + (r?.wifiTxBytes ?: 0L)
                val mob = if (r?.mobileRxBytes == null && r?.mobileTxBytes == null) null else (r?.mobileRxBytes ?: 0L) + (r?.mobileTxBytes ?: 0L)
                val tot = if (wifi == null && mob == null) null else (wifi ?: 0L) + (mob ?: 0L)
                if (tot != null) TimeAndFormatUtils.formatBytes(tot) else "—"
            }
            AppCategoryRankId.NETWORK_WIFI -> {
                val wifi = if (r?.wifiRxBytes == null && r?.wifiTxBytes == null) null else (r?.wifiRxBytes ?: 0L) + (r?.wifiTxBytes ?: 0L)
                if (wifi != null) TimeAndFormatUtils.formatBytes(wifi) else "—"
            }
            AppCategoryRankId.NETWORK_MOBILE -> {
                val mob = if (r?.mobileRxBytes == null && r?.mobileTxBytes == null) null else (r?.mobileRxBytes ?: 0L) + (r?.mobileTxBytes ?: 0L)
                if (mob != null) TimeAndFormatUtils.formatBytes(mob) else "—"
            }
            AppCategoryRankId.RANKING_POINTS -> "${formatScore(rawVal ?: 0.0)} pts"
        }
    }
}
