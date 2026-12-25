package com.example.domain

import com.example.data.db.AppDailyRecordRow
import com.example.data.db.AppUsageSummaryRow
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.EstimatedTrueBatteryAppEntity
import com.example.data.db.EstimatedTrueBatteryDeviceEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.TrueBatteryHourlyAppEntity
import com.example.data.db.TrueBatteryHourlyDeviceEntity

/**
 * Wraps a merged [AppUsageSummaryRow] with separate measured vs estimated breakdowns
 * so UI badges ("est.") and hatched amber bars never affect scoring or math.
 */
data class EffectiveAppUsageSummary(
    val row: AppUsageSummaryRow,
    val measuredForegroundMs: Long,
    val estimatedForegroundMs: Long,
    val measuredMah: Double?,
    val estimatedMah: Double?,
    val measuredEnergyJ: Double?,
    val estimatedEnergyJ: Double?,
    val measuredWifiBytes: Long?,
    val estimatedWifiBytes: Long?,
    val measuredMobileBytes: Long?,
    val estimatedMobileBytes: Long?,
    val hasEstimatedContribution: Boolean,
    val estimatedMahFraction: Float = 0f,
    val estimatedFgFraction: Float = 0f,
    val estimatedNetworkFraction: Float = 0f,
    val confidence: Double = 1.0,
    val measuredOnBatteryForegroundMs: Long = measuredForegroundMs,
    val estimatedOnBatteryForegroundMs: Long = estimatedForegroundMs,
    val measuredSessionCount: Int = 0,
    val estimatedSessionCount: Int = 0
)

/**
 * Pure Kotlin merger used by [EffectiveUsageRepository].
 *
 * Invariant (Rule 2):
 * When mode == [ScreenTimeDisplayMode.COMPLETE], every function returns the measured rows
 * verbatim with zero mutation, zero reordering, and zero estimated contributions.
 */
object UsageSummaryMerger {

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

    private fun frac(est: Double?, total: Double?): Float {
        if (est == null || est <= 0.0 || total == null || total <= 0.0) return 0f
        return (est / total).toFloat().coerceIn(0f, 1f)
    }

    private fun longFrac(est: Long?, total: Long?): Float {
        if (est == null || est <= 0L || total == null || total <= 0L) return 0f
        return (est.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Ensures Full mode includes recovered screen-time rows even when `estimated_*` tables are
     * empty (e.g., INSUFFICIENT_BASELINE), stale, or partially computed.
     * Reconciles per `(packageName, hourStartEpoch)` so estimated days are never double-counted
     * and unestimated days are never dropped. Never invents battery mAh, energy, or network bytes.
     */
    fun reconcileEstimatedHourlyAppsWithRecovered(
        estimated: List<EstimatedHourlyAppEntity>,
        recovered: List<RecoveredHourlyAppScreenEntity>
    ): List<EstimatedHourlyAppEntity> {
        if (recovered.isEmpty()) return estimated
        val map = linkedMapOf<Pair<String, Long>, EstimatedHourlyAppEntity>()
        for (e in estimated) {
            map[e.packageName to e.hourStartEpoch] = e
        }
        for (r in recovered) {
            val isInvalidSysUi = com.example.monitoring.InputMethodFilter.isInvalidRecoveredForegroundPackage(r.packageName)
            if (isInvalidSysUi) {
                val hasNet = r.wifiRxBytes != null || r.wifiTxBytes != null || r.mobileRxBytes != null || r.mobileTxBytes != null
                if (!hasNet) continue
                val key = r.packageName to r.hourStartEpoch
                val existing = map[key]
                if (existing == null) {
                    map[key] = EstimatedHourlyAppEntity(
                        id = -r.id.coerceAtLeast(1L),
                        packageName = r.packageName,
                        hourStartEpoch = r.hourStartEpoch,
                        localDate = r.localDate,
                        year = r.year,
                        month = r.month,
                        dayOfMonth = r.dayOfMonth,
                        hourOfDay = r.hourOfDay,
                        totalForegroundMs = 0L,
                        onBatteryForegroundMs = 0L,
                        chargingForegroundMs = 0L,
                        sessionCount = 0,
                        launchCount = 0,
                        attributedMah = null,
                        attributedEnergyJ = null,
                        wifiRxBytes = r.wifiRxBytes,
                        wifiTxBytes = r.wifiTxBytes,
                        mobileRxBytes = r.mobileRxBytes,
                        mobileTxBytes = r.mobileTxBytes,
                        confidence = 0.0,
                        modelVersion = 0,
                        computedAtMs = r.updatedAtMs
                    )
                }
                continue
            }
            if (r.totalForegroundMs <= 0L && r.sessionCount <= 0) continue
            val key = r.packageName to r.hourStartEpoch
            val existing = map[key]
            if (existing == null) {
                map[key] = EstimatedHourlyAppEntity(
                    id = -r.id.coerceAtLeast(1L),
                    packageName = r.packageName,
                    hourStartEpoch = r.hourStartEpoch,
                    localDate = r.localDate,
                    year = r.year,
                    month = r.month,
                    dayOfMonth = r.dayOfMonth,
                    hourOfDay = r.hourOfDay,
                    totalForegroundMs = r.totalForegroundMs,
                    onBatteryForegroundMs = r.totalForegroundMs,
                    chargingForegroundMs = 0L,
                    sessionCount = r.sessionCount,
                    launchCount = r.sessionCount,
                    attributedMah = null,
                    attributedEnergyJ = null,
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null,
                    confidence = 0.0,
                    modelVersion = 0,
                    computedAtMs = r.updatedAtMs
                )
            } else if (r.totalForegroundMs > existing.totalForegroundMs || r.sessionCount > existing.sessionCount) {
                val mergedFg = maxOf(existing.totalForegroundMs, r.totalForegroundMs)
                val mergedOnBat = maxOf(existing.onBatteryForegroundMs, r.totalForegroundMs).coerceAtMost(mergedFg)
                map[key] = existing.copy(
                    totalForegroundMs = mergedFg,
                    onBatteryForegroundMs = mergedOnBat,
                    sessionCount = maxOf(existing.sessionCount, r.sessionCount),
                    launchCount = maxOf(existing.launchCount, r.sessionCount)
                )
            }
        }
        return map.values.map { row ->
            if (com.example.monitoring.InputMethodFilter.isInvalidRecoveredForegroundPackage(row.packageName)) {
                row.copy(
                    totalForegroundMs = 0L,
                    onBatteryForegroundMs = 0L,
                    chargingForegroundMs = 0L,
                    sessionCount = 0,
                    launchCount = 0,
                    attributedMah = null,
                    attributedEnergyJ = null
                )
            } else row
        }
    }

    /**
     * Reconciles estimated hourly device rows with recovered hourly device rows per `hourStartEpoch`.
     * Preserves all battery/energy/network fields from [estimated]; only fills missing or smaller screen time.
     */
    fun reconcileEstimatedHourlyDevicesWithRecovered(
        estimated: List<EstimatedHourlyDeviceEntity>,
        recovered: List<RecoveredHourlyDeviceScreenEntity>
    ): List<EstimatedHourlyDeviceEntity> {
        if (recovered.isEmpty()) return estimated
        val map = linkedMapOf<Long, EstimatedHourlyDeviceEntity>()
        for (e in estimated) {
            map[e.hourStartEpoch] = e
        }
        for (r in recovered) {
            val hLen = ScreenTimeReconciler.hourLengthMs(r.hourStartEpoch)
            val recOn = r.screenOnMs.coerceIn(0L, hLen)
            val recOff = r.screenOffMs.coerceIn(0L, (hLen - recOn).coerceAtLeast(0L))
            if (recOn <= 0L && recOff <= 0L) continue
            val existing = map[r.hourStartEpoch]
            if (existing == null) {
                map[r.hourStartEpoch] = EstimatedHourlyDeviceEntity(
                    hourStartEpoch = r.hourStartEpoch,
                    localDate = r.localDate,
                    year = r.year,
                    month = r.month,
                    dayOfMonth = r.dayOfMonth,
                    hourOfDay = r.hourOfDay,
                    screenOnMs = recOn,
                    screenOffMs = recOff,
                    wholeDeviceDischargeMah = null,
                    screenOnDischargeMah = null,
                    screenOffDischargeMah = null,
                    appAttributedMah = null,
                    unallocatedMah = null,
                    reconciliationAdjustmentMah = null,
                    totalEnergyJ = null,
                    screenOffEnergyJ = null,
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null,
                    confidence = 0.0,
                    modelVersion = 0,
                    computedAtMs = r.updatedAtMs
                )
            } else if (recOn > existing.screenOnMs || recOff > existing.screenOffMs) {
                val mergedOn = maxOf(existing.screenOnMs, recOn).coerceAtMost(hLen)
                val mergedOff = maxOf(existing.screenOffMs, recOff).coerceAtMost((hLen - mergedOn).coerceAtLeast(0L))
                map[r.hourStartEpoch] = existing.copy(
                    screenOnMs = mergedOn,
                    screenOffMs = mergedOff
                )
            }
        }
        return map.values.sortedBy { it.hourStartEpoch }
    }

    /**
     * Reconciles estimated daily rows with recovered daily rows per `localDate`.
     * Preserves all battery/energy/network fields from [estimated]; only fills missing or smaller screen time.
     */
    fun reconcileEstimatedDailyWithRecovered(
        estimated: List<EstimatedDailyEntity>,
        recovered: List<RecoveredDailyScreenEntity>
    ): List<EstimatedDailyEntity> {
        if (recovered.isEmpty()) return estimated
        val map = linkedMapOf<String, EstimatedDailyEntity>()
        for (e in estimated) {
            map[e.localDate] = e
        }
        for (r in recovered) {
            if (r.screenOnMs <= 0L && r.screenOffMs <= 0L && r.combinedAppForegroundMs <= 0L) continue
            val dayLen = ScreenTimeReconciler.dayLengthMs(r.localDate)
            val existing = map[r.localDate]
            if (existing == null) {
                map[r.localDate] = EstimatedDailyEntity(
                    localDate = r.localDate,
                    year = r.year,
                    month = r.month,
                    dayOfMonth = r.dayOfMonth,
                    screenOnMs = r.screenOnMs.coerceIn(0L, dayLen),
                    screenOffMs = r.screenOffMs.coerceIn(0L, (dayLen - r.screenOnMs.coerceIn(0L, dayLen)).coerceAtLeast(0L)),
                    combinedAppForegroundMs = r.combinedAppForegroundMs.coerceIn(0L, r.screenOnMs.coerceIn(0L, dayLen)),
                    appsUsedCount = r.appsUsedCount,
                    totalSessions = r.totalSessions,
                    wholeDeviceDischargeMah = null,
                    appAttributedMah = null,
                    screenOffDischargeMah = null,
                    unallocatedMah = null,
                    totalEnergyJ = null,
                    chargingSessionsCount = 0,
                    wifiRxBytes = null,
                    wifiTxBytes = null,
                    mobileRxBytes = null,
                    mobileTxBytes = null,
                    usbConnectionsCount = 0
                )
            } else if (r.screenOnMs > existing.screenOnMs ||
                r.screenOffMs > existing.screenOffMs ||
                r.combinedAppForegroundMs > existing.combinedAppForegroundMs ||
                r.totalSessions > existing.totalSessions ||
                r.appsUsedCount > existing.appsUsedCount
            ) {
                val mergedOn = maxOf(existing.screenOnMs, r.screenOnMs).coerceIn(0L, dayLen)
                val mergedOff = maxOf(existing.screenOffMs, r.screenOffMs).coerceIn(0L, (dayLen - mergedOn).coerceAtLeast(0L))
                val mergedFg = maxOf(existing.combinedAppForegroundMs, r.combinedAppForegroundMs).coerceIn(0L, mergedOn)
                map[r.localDate] = existing.copy(
                    screenOnMs = mergedOn,
                    screenOffMs = mergedOff,
                    combinedAppForegroundMs = mergedFg,
                    appsUsedCount = maxOf(existing.appsUsedCount, r.appsUsedCount),
                    totalSessions = maxOf(existing.totalSessions, r.totalSessions)
                )
            }
        }
        return map.values.sortedBy { it.localDate }
    }

    /**
     * Aggregates reconciled [EstimatedHourlyAppEntity] rows into per-package [AppUsageSummaryRow]s,
     * preserving app metadata from measured/base summaries when available.
     */
    fun aggregateEstimatedHourlyAppsToSummaryRows(
        rows: List<EstimatedHourlyAppEntity>,
        metadataByPkg: Map<String, Pair<String?, Boolean?>> = emptyMap()
    ): List<AppUsageSummaryRow> {
        if (rows.isEmpty()) return emptyList()
        return rows.groupBy { it.packageName }.map { (pkg, list) ->
            val meta = metadataByPkg[pkg]
            AppUsageSummaryRow(
                packageName = pkg,
                appName = meta?.first,
                isSystemApp = meta?.second,
                totalForegroundMs = list.sumOf { it.totalForegroundMs.coerceAtLeast(0L) },
                onBatteryForegroundMs = list.sumOf { it.onBatteryForegroundMs.coerceAtLeast(0L) },
                chargingForegroundMs = list.sumOf { it.chargingForegroundMs.coerceAtLeast(0L) },
                sessionCount = list.sumOf { it.sessionCount.coerceAtLeast(0) },
                launchCount = list.sumOf { it.launchCount.coerceAtLeast(0) },
                attributedMah = list.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum(),
                attributedEnergyJ = list.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum(),
                wifiRxBytes = list.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                wifiTxBytes = list.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                mobileRxBytes = list.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                mobileTxBytes = list.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            )
        }.sortedByDescending { it.totalForegroundMs }
    }

    /**
     * Aggregates reconciled [EstimatedHourlyAppEntity] rows into per-(package, localDate) records.
     */
    fun aggregateEstimatedHourlyAppsToDailyRecords(
        rows: List<EstimatedHourlyAppEntity>,
        metadataByPkg: Map<String, Pair<String?, Boolean?>> = emptyMap()
    ): List<AppDailyRecordRow> {
        if (rows.isEmpty()) return emptyList()
        return rows.groupBy { it.packageName to it.localDate }.map { (key, list) ->
            val (pkg, date) = key
            val meta = metadataByPkg[pkg]
            AppDailyRecordRow(
                packageName = pkg,
                appName = meta?.first,
                isSystemApp = meta?.second,
                localDate = date,
                totalForegroundMs = list.sumOf { it.totalForegroundMs.coerceAtLeast(0L) },
                onBatteryForegroundMs = list.sumOf { it.onBatteryForegroundMs.coerceAtLeast(0L) },
                chargingForegroundMs = list.sumOf { it.chargingForegroundMs.coerceAtLeast(0L) },
                sessionCount = list.sumOf { it.sessionCount.coerceAtLeast(0) },
                launchCount = list.sumOf { it.launchCount.coerceAtLeast(0) },
                attributedMah = list.mapNotNull { it.attributedMah }.takeIf { it.isNotEmpty() }?.sum(),
                attributedEnergyJ = list.mapNotNull { it.attributedEnergyJ }.takeIf { it.isNotEmpty() }?.sum(),
                wifiRxBytes = list.mapNotNull { it.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                wifiTxBytes = list.mapNotNull { it.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                mobileRxBytes = list.mapNotNull { it.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum(),
                mobileTxBytes = list.mapNotNull { it.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            )
        }
    }

    /**
     * Merges measured and estimated summaries per package.
     * In COMPLETE mode, returns measured summaries verbatim.
     */
    fun mergeAppSummaries(
        measured: List<AppUsageSummaryRow>,
        estimated: List<AppUsageSummaryRow>,
        mode: ScreenTimeDisplayMode,
        confidenceByPackage: Map<String, Double> = emptyMap()
    ): List<EffectiveAppUsageSummary> {
        if (mode == ScreenTimeDisplayMode.COMPLETE || estimated.isEmpty()) {
            return measured.map { m ->
                val w = addNullableLong(m.wifiRxBytes, m.wifiTxBytes)
                val mob = addNullableLong(m.mobileRxBytes, m.mobileTxBytes)
                EffectiveAppUsageSummary(
                    row = m,
                    measuredForegroundMs = m.totalForegroundMs,
                    estimatedForegroundMs = 0L,
                    measuredMah = m.attributedMah,
                    estimatedMah = null,
                    measuredEnergyJ = m.attributedEnergyJ,
                    estimatedEnergyJ = null,
                    measuredWifiBytes = w,
                    estimatedWifiBytes = null,
                    measuredMobileBytes = mob,
                    estimatedMobileBytes = null,
                    hasEstimatedContribution = false,
                    confidence = 1.0,
                    measuredOnBatteryForegroundMs = m.onBatteryForegroundMs,
                    estimatedOnBatteryForegroundMs = 0L,
                    measuredSessionCount = m.sessionCount,
                    estimatedSessionCount = 0
                )
            }
        }

        val mMap = measured.associateBy { it.packageName }
        val eMap = estimated.mapNotNull { e ->
            if (com.example.monitoring.InputMethodFilter.isInvalidRecoveredForegroundPackage(e.packageName)) {
                val hasNet = e.wifiRxBytes != null || e.wifiTxBytes != null || e.mobileRxBytes != null || e.mobileTxBytes != null
                if (!hasNet) null else e.copy(
                    totalForegroundMs = 0L,
                    onBatteryForegroundMs = 0L,
                    chargingForegroundMs = 0L,
                    sessionCount = 0,
                    launchCount = 0,
                    attributedMah = null,
                    attributedEnergyJ = null
                )
            } else e
        }.associateBy { it.packageName }
        val allPkgs = (mMap.keys + eMap.keys).distinct()

        return allPkgs.map { pkg ->
            val m = mMap[pkg]
            val e = eMap[pkg]
            when {
                m != null && e == null -> {
                    val w = addNullableLong(m.wifiRxBytes, m.wifiTxBytes)
                    val mob = addNullableLong(m.mobileRxBytes, m.mobileTxBytes)
                    EffectiveAppUsageSummary(
                        row = m,
                        measuredForegroundMs = m.totalForegroundMs,
                        estimatedForegroundMs = 0L,
                        measuredMah = m.attributedMah,
                        estimatedMah = null,
                        measuredEnergyJ = m.attributedEnergyJ,
                        estimatedEnergyJ = null,
                        measuredWifiBytes = w,
                        estimatedWifiBytes = null,
                        measuredMobileBytes = mob,
                        estimatedMobileBytes = null,
                        hasEstimatedContribution = false,
                        confidence = 1.0,
                        measuredOnBatteryForegroundMs = m.onBatteryForegroundMs,
                        estimatedOnBatteryForegroundMs = 0L,
                        measuredSessionCount = m.sessionCount,
                        estimatedSessionCount = 0
                    )
                }
                m == null && e != null -> {
                    val w = addNullableLong(e.wifiRxBytes, e.wifiTxBytes)
                    val mob = addNullableLong(e.mobileRxBytes, e.mobileTxBytes)
                    EffectiveAppUsageSummary(
                        row = e,
                        measuredForegroundMs = 0L,
                        estimatedForegroundMs = e.totalForegroundMs,
                        measuredMah = null,
                        estimatedMah = e.attributedMah,
                        measuredEnergyJ = null,
                        estimatedEnergyJ = e.attributedEnergyJ,
                        measuredWifiBytes = null,
                        estimatedWifiBytes = w,
                        measuredMobileBytes = null,
                        estimatedMobileBytes = mob,
                        hasEstimatedContribution = true,
                        estimatedMahFraction = if ((e.attributedMah ?: 0.0) > 0.0) 1f else 0f,
                        estimatedFgFraction = if (e.totalForegroundMs > 0L) 1f else 0f,
                        estimatedNetworkFraction = if (((w ?: 0L) + (mob ?: 0L)) > 0L) 1f else 0f,
                        confidence = confidenceByPackage[pkg] ?: 0.25,
                        measuredOnBatteryForegroundMs = 0L,
                        estimatedOnBatteryForegroundMs = e.onBatteryForegroundMs,
                        measuredSessionCount = 0,
                        estimatedSessionCount = e.sessionCount
                    )
                }
                else -> {
                    val mm = m!!
                    val ee = e!!
                    val totalFg = mm.totalForegroundMs + ee.totalForegroundMs
                    val totalMah = addNullableDouble(mm.attributedMah, ee.attributedMah)
                    val totalEnergy = addNullableDouble(mm.attributedEnergyJ, ee.attributedEnergyJ)
                    val mWifi = addNullableLong(mm.wifiRxBytes, mm.wifiTxBytes)
                    val mMob = addNullableLong(mm.mobileRxBytes, mm.mobileTxBytes)
                    val mergedWifiRx = mm.wifiRxBytes ?: ee.wifiRxBytes
                    val mergedWifiTx = mm.wifiTxBytes ?: ee.wifiTxBytes
                    val mergedMobRx = mm.mobileRxBytes ?: ee.mobileRxBytes
                    val mergedMobTx = mm.mobileTxBytes ?: ee.mobileTxBytes
                    val eWifi = if (mm.wifiRxBytes == null && mm.wifiTxBytes == null) addNullableLong(ee.wifiRxBytes, ee.wifiTxBytes) else null
                    val eMob = if (mm.mobileRxBytes == null && mm.mobileTxBytes == null) addNullableLong(ee.mobileRxBytes, ee.mobileTxBytes) else null
                    val totalNet = addNullableLong(addNullableLong(mergedWifiRx, mergedWifiTx), addNullableLong(mergedMobRx, mergedMobTx))
                    val estNet = addNullableLong(eWifi, eMob)
                    val merged = AppUsageSummaryRow(
                        packageName = pkg,
                        appName = mm.appName ?: ee.appName,
                        isSystemApp = mm.isSystemApp ?: ee.isSystemApp,
                        totalForegroundMs = totalFg,
                        onBatteryForegroundMs = mm.onBatteryForegroundMs + ee.onBatteryForegroundMs,
                        chargingForegroundMs = mm.chargingForegroundMs + ee.chargingForegroundMs,
                        sessionCount = mm.sessionCount + ee.sessionCount,
                        launchCount = mm.launchCount + ee.launchCount,
                        attributedMah = totalMah,
                        attributedEnergyJ = totalEnergy,
                        wifiRxBytes = mergedWifiRx,
                        wifiTxBytes = mergedWifiTx,
                        mobileRxBytes = mergedMobRx,
                        mobileTxBytes = mergedMobTx
                    )
                    val hasEst = ee.totalForegroundMs > 0L || (ee.attributedMah ?: 0.0) > 0.0 || (estNet ?: 0L) > 0L
                    EffectiveAppUsageSummary(
                        row = merged,
                        measuredForegroundMs = mm.totalForegroundMs,
                        estimatedForegroundMs = ee.totalForegroundMs,
                        measuredMah = mm.attributedMah,
                        estimatedMah = ee.attributedMah,
                        measuredEnergyJ = mm.attributedEnergyJ,
                        estimatedEnergyJ = ee.attributedEnergyJ,
                        measuredWifiBytes = mWifi,
                        estimatedWifiBytes = eWifi,
                        measuredMobileBytes = mMob,
                        estimatedMobileBytes = eMob,
                        hasEstimatedContribution = hasEst,
                        estimatedMahFraction = frac(ee.attributedMah, totalMah),
                        estimatedFgFraction = longFrac(ee.totalForegroundMs, totalFg),
                        estimatedNetworkFraction = longFrac(estNet, totalNet),
                        confidence = confidenceByPackage[pkg] ?: 0.25,
                        measuredOnBatteryForegroundMs = mm.onBatteryForegroundMs,
                        estimatedOnBatteryForegroundMs = ee.onBatteryForegroundMs,
                        measuredSessionCount = mm.sessionCount,
                        estimatedSessionCount = ee.sessionCount
                    )
                }
            }
        }.sortedByDescending { it.row.totalForegroundMs }
    }

    fun mergeAppSummaryRows(
        measured: List<AppUsageSummaryRow>,
        estimated: List<AppUsageSummaryRow>,
        mode: ScreenTimeDisplayMode
    ): List<AppUsageSummaryRow> =
        if (mode == ScreenTimeDisplayMode.COMPLETE) measured
        else mergeAppSummaries(measured, estimated, mode).map { it.row }

    fun mergeAppDailyRecords(
        measured: List<AppDailyRecordRow>,
        estimated: List<AppDailyRecordRow>,
        mode: ScreenTimeDisplayMode
    ): List<AppDailyRecordRow> {
        if (mode == ScreenTimeDisplayMode.COMPLETE || estimated.isEmpty()) return measured
        val mMap = measured.associateBy { it.packageName to it.localDate }
        val eMap = estimated.mapNotNull { e ->
            if (com.example.monitoring.InputMethodFilter.isInvalidRecoveredForegroundPackage(e.packageName)) {
                val hasNet = e.wifiRxBytes != null || e.wifiTxBytes != null || e.mobileRxBytes != null || e.mobileTxBytes != null
                if (!hasNet) null else e.copy(
                    totalForegroundMs = 0L,
                    onBatteryForegroundMs = 0L,
                    chargingForegroundMs = 0L,
                    sessionCount = 0,
                    launchCount = 0,
                    attributedMah = null,
                    attributedEnergyJ = null
                )
            } else e
        }.associateBy { it.packageName to it.localDate }
        val keys = (mMap.keys + eMap.keys).distinct()
        return keys.map { key ->
            val m = mMap[key]
            val e = eMap[key]
            when {
                m != null && e == null -> m
                m == null && e != null -> e
                else -> {
                    val mm = m!!
                    val ee = e!!
                    mm.copy(
                        appName = mm.appName ?: ee.appName,
                        isSystemApp = mm.isSystemApp ?: ee.isSystemApp,
                        totalForegroundMs = mm.totalForegroundMs + ee.totalForegroundMs,
                        onBatteryForegroundMs = mm.onBatteryForegroundMs + ee.onBatteryForegroundMs,
                        chargingForegroundMs = mm.chargingForegroundMs + ee.chargingForegroundMs,
                        sessionCount = mm.sessionCount + ee.sessionCount,
                        launchCount = mm.launchCount + ee.launchCount,
                        attributedMah = addNullableDouble(mm.attributedMah, ee.attributedMah),
                        attributedEnergyJ = addNullableDouble(mm.attributedEnergyJ, ee.attributedEnergyJ),
                        wifiRxBytes = mm.wifiRxBytes ?: ee.wifiRxBytes,
                        wifiTxBytes = mm.wifiTxBytes ?: ee.wifiTxBytes,
                        mobileRxBytes = mm.mobileRxBytes ?: ee.mobileRxBytes,
                        mobileTxBytes = mm.mobileTxBytes ?: ee.mobileTxBytes
                    )
                }
            }
        }
    }

    fun mergeHourlyAppEntities(
        measured: List<HourlyAppAggregateEntity>,
        estimated: List<EstimatedHourlyAppEntity>,
        mode: ScreenTimeDisplayMode
    ): List<HourlyAppAggregateEntity> {
        if (mode == ScreenTimeDisplayMode.COMPLETE || estimated.isEmpty()) return measured
        val mMap = measured.associateBy { it.packageName to it.hourStartEpoch }
        val out = measured.toMutableList()
        for (rawE in estimated) {
            val isInvalidSysUi = com.example.monitoring.InputMethodFilter.isInvalidRecoveredForegroundPackage(rawE.packageName)
            val hasNet = rawE.wifiRxBytes != null || rawE.wifiTxBytes != null ||
                rawE.mobileRxBytes != null || rawE.mobileTxBytes != null
            if (isInvalidSysUi && !hasNet) continue
            val e = if (isInvalidSysUi) {
                rawE.copy(
                    totalForegroundMs = 0L,
                    onBatteryForegroundMs = 0L,
                    chargingForegroundMs = 0L,
                    sessionCount = 0,
                    launchCount = 0,
                    attributedMah = null,
                    attributedEnergyJ = null
                )
            } else rawE
            val key = e.packageName to e.hourStartEpoch
            val existing = mMap[key]
            if (existing == null) {
                out.add(
                    HourlyAppAggregateEntity(
                        id = -e.id,
                        packageName = e.packageName,
                        hourStartEpoch = e.hourStartEpoch,
                        localDate = e.localDate,
                        year = e.year,
                        month = e.month,
                        dayOfMonth = e.dayOfMonth,
                        hourOfDay = e.hourOfDay,
                        totalForegroundMs = e.totalForegroundMs,
                        onBatteryForegroundMs = e.onBatteryForegroundMs,
                        chargingForegroundMs = e.chargingForegroundMs,
                        sessionCount = e.sessionCount,
                        launchCount = e.launchCount,
                        attributedMah = e.attributedMah,
                        attributedEnergyJ = e.attributedEnergyJ,
                        wifiRxBytes = e.wifiRxBytes,
                        wifiTxBytes = e.wifiTxBytes,
                        mobileRxBytes = e.mobileRxBytes,
                        mobileTxBytes = e.mobileTxBytes,
                        measurementQuality = MeasurementQuality.RECOVERY_ESTIMATED
                    )
                )
            } else {
                // Gap-only invariant: only add estimated portion when measured row has remaining room in the hour
                val idx = out.indexOfFirst { it.packageName == existing.packageName && it.hourStartEpoch == existing.hourStartEpoch }
                if (idx >= 0) {
                    val hLen = ScreenTimeReconciler.hourLengthMs(e.hourStartEpoch)
                    val remainingFg = (hLen - existing.totalForegroundMs).coerceAtLeast(0L)
                    val addFg = e.totalForegroundMs.coerceAtMost(remainingFg)
                    val addRatio = if (e.totalForegroundMs > 0L) addFg.toDouble() / e.totalForegroundMs.toDouble() else 0.0
                    val combinedFg = (existing.totalForegroundMs + addFg).coerceAtMost(hLen)
                    val addOnBat = (e.onBatteryForegroundMs * addRatio).toLong().coerceAtLeast(0L)
                    out[idx] = existing.copy(
                        totalForegroundMs = combinedFg,
                        onBatteryForegroundMs = (existing.onBatteryForegroundMs + addOnBat).coerceAtMost(combinedFg),
                        chargingForegroundMs = existing.chargingForegroundMs,
                        sessionCount = existing.sessionCount + if (addFg > 0L) e.sessionCount else 0,
                        launchCount = existing.launchCount + if (addFg > 0L) e.launchCount else 0,
                        attributedMah = if (addFg > 0L) addNullableDouble(existing.attributedMah, e.attributedMah?.times(addRatio)) else existing.attributedMah,
                        attributedEnergyJ = if (addFg > 0L) addNullableDouble(existing.attributedEnergyJ, e.attributedEnergyJ?.times(addRatio)) else existing.attributedEnergyJ,
                        wifiRxBytes = existing.wifiRxBytes ?: e.wifiRxBytes,
                        wifiTxBytes = existing.wifiTxBytes ?: e.wifiTxBytes,
                        mobileRxBytes = existing.mobileRxBytes ?: e.mobileRxBytes,
                        mobileTxBytes = existing.mobileTxBytes ?: e.mobileTxBytes
                    )
                }
            }
        }
        return out.sortedByDescending { it.hourStartEpoch }
    }

    fun mergeHourlyDeviceEntities(
        measured: List<HourlyDeviceAggregateEntity>,
        estimated: List<EstimatedHourlyDeviceEntity>,
        mode: ScreenTimeDisplayMode
    ): List<HourlyDeviceAggregateEntity> {
        if (mode == ScreenTimeDisplayMode.COMPLETE || estimated.isEmpty()) return measured
        val mMap = measured.associateBy { it.hourStartEpoch }.toMutableMap()
        for (e in estimated) {
            val m = mMap[e.hourStartEpoch]
            if (m == null) {
                mMap[e.hourStartEpoch] = HourlyDeviceAggregateEntity(
                    hourStartEpoch = e.hourStartEpoch,
                    localDate = e.localDate,
                    year = e.year,
                    month = e.month,
                    dayOfMonth = e.dayOfMonth,
                    hourOfDay = e.hourOfDay,
                    screenOnMs = e.screenOnMs,
                    screenOffMs = e.screenOffMs,
                    wholeDeviceDischargeMah = e.wholeDeviceDischargeMah,
                    screenOnDischargeMah = e.screenOnDischargeMah,
                    screenOffDischargeMah = e.screenOffDischargeMah,
                    appAttributedMah = e.appAttributedMah,
                    unallocatedMah = e.unallocatedMah,
                    reconciliationAdjustmentMah = e.reconciliationAdjustmentMah,
                    totalEnergyJ = e.totalEnergyJ,
                    screenOffEnergyJ = e.screenOffEnergyJ,
                    wifiRxBytes = e.wifiRxBytes,
                    wifiTxBytes = e.wifiTxBytes,
                    mobileRxBytes = e.mobileRxBytes,
                    mobileTxBytes = e.mobileTxBytes,
                    quality = MeasurementQuality.RECOVERY_ESTIMATED
                )
            } else {
                val hLen = ScreenTimeReconciler.hourLengthMs(e.hourStartEpoch)
                val osCeil = m.osScreenOnMs.coerceIn(0L, hLen)
                val effectiveCap = if (osCeil > 0L) maxOf(m.screenOnMs, osCeil) else hLen
                val remainingOn = (effectiveCap - m.screenOnMs).coerceAtLeast(0L)
                val addOn = e.screenOnMs.coerceAtMost(remainingOn)
                val newOn = (m.screenOnMs + addOn).coerceAtMost(hLen)
                val remainingOff = (hLen - newOn - m.screenOffMs).coerceAtLeast(0L)
                val addOff = e.screenOffMs.coerceAtMost(remainingOff)
                val newOff = (m.screenOffMs + addOff).coerceAtMost((hLen - newOn).coerceAtLeast(0L))
                val onRatio = if (e.screenOnMs > 0L) addOn.toDouble() / e.screenOnMs.toDouble() else 0.0
                val offRatio = if (e.screenOffMs > 0L) addOff.toDouble() / e.screenOffMs.toDouble() else 0.0
                val addOnMah = e.screenOnDischargeMah?.times(onRatio)
                val addOffMah = e.screenOffDischargeMah?.times(offRatio)
                val addAppMah = e.appAttributedMah?.times(onRatio)
                val addUnalloc = e.unallocatedMah?.times(onRatio)
                val addWholeMah = if (addOnMah != null || addOffMah != null) (addOnMah ?: 0.0) + (addOffMah ?: 0.0) else null
                val addOffEnergy = e.screenOffEnergyJ?.times(offRatio)
                val addTotalEnergy = if (e.totalEnergyJ != null) {
                    val onEstEnergy = (e.totalEnergyJ - (e.screenOffEnergyJ ?: 0.0)).coerceAtLeast(0.0)
                    onEstEnergy * onRatio + (addOffEnergy ?: 0.0)
                } else null
                mMap[e.hourStartEpoch] = m.copy(
                    screenOnMs = newOn,
                    screenOffMs = newOff,
                    wholeDeviceDischargeMah = addNullableDouble(m.wholeDeviceDischargeMah, addWholeMah),
                    screenOnDischargeMah = addNullableDouble(m.screenOnDischargeMah, addOnMah),
                    screenOffDischargeMah = addNullableDouble(m.screenOffDischargeMah, addOffMah),
                    appAttributedMah = addNullableDouble(m.appAttributedMah, addAppMah),
                    unallocatedMah = addNullableDouble(m.unallocatedMah, addUnalloc),
                    totalEnergyJ = addNullableDouble(m.totalEnergyJ, addTotalEnergy),
                    screenOffEnergyJ = addNullableDouble(m.screenOffEnergyJ, addOffEnergy),
                    wifiRxBytes = m.wifiRxBytes ?: e.wifiRxBytes,
                    wifiTxBytes = m.wifiTxBytes ?: e.wifiTxBytes,
                    mobileRxBytes = m.mobileRxBytes ?: e.mobileRxBytes,
                    mobileTxBytes = m.mobileTxBytes ?: e.mobileTxBytes
                )
            }
        }
        return mMap.values.sortedBy { it.hourStartEpoch }
    }

    fun mergeDailyEntities(
        measured: List<DailyAggregateEntity>,
        estimated: List<EstimatedDailyEntity>,
        mode: ScreenTimeDisplayMode
    ): List<DailyAggregateEntity> {
        if (mode == ScreenTimeDisplayMode.COMPLETE || estimated.isEmpty()) return measured
        val mMap = measured.associateBy { it.localDate }.toMutableMap()
        for (e in estimated) {
            val m = mMap[e.localDate]
            if (m == null) {
                mMap[e.localDate] = DailyAggregateEntity(
                    localDate = e.localDate,
                    year = e.year,
                    month = e.month,
                    dayOfMonth = e.dayOfMonth,
                    screenOnMs = e.screenOnMs,
                    screenOffMs = e.screenOffMs,
                    combinedAppForegroundMs = e.combinedAppForegroundMs,
                    appsUsedCount = e.appsUsedCount,
                    totalSessions = e.totalSessions,
                    wholeDeviceDischargeMah = e.wholeDeviceDischargeMah,
                    appAttributedMah = e.appAttributedMah,
                    screenOffDischargeMah = e.screenOffDischargeMah,
                    unallocatedMah = e.unallocatedMah,
                    totalEnergyJ = e.totalEnergyJ,
                    chargingSessionsCount = 0,
                    wifiRxBytes = e.wifiRxBytes,
                    wifiTxBytes = e.wifiTxBytes,
                    mobileRxBytes = e.mobileRxBytes,
                    mobileTxBytes = e.mobileTxBytes,
                    usbConnectionsCount = 0
                )
            } else {
                val dayLen = ScreenTimeReconciler.dayLengthMs(e.localDate)
                val newOn = (m.screenOnMs + e.screenOnMs).coerceAtMost(dayLen)
                val newOff = (m.screenOffMs + e.screenOffMs).coerceAtMost((dayLen - newOn).coerceAtLeast(0L))
                mMap[e.localDate] = m.copy(
                    screenOnMs = newOn,
                    screenOffMs = newOff,
                    combinedAppForegroundMs = (m.combinedAppForegroundMs + e.combinedAppForegroundMs).coerceAtMost(newOn),
                    appsUsedCount = maxOf(m.appsUsedCount, e.appsUsedCount),
                    totalSessions = m.totalSessions + e.totalSessions,
                    wholeDeviceDischargeMah = addNullableDouble(m.wholeDeviceDischargeMah, e.wholeDeviceDischargeMah),
                    appAttributedMah = addNullableDouble(m.appAttributedMah, e.appAttributedMah),
                    screenOffDischargeMah = addNullableDouble(m.screenOffDischargeMah, e.screenOffDischargeMah),
                    unallocatedMah = addNullableDouble(m.unallocatedMah, e.unallocatedMah),
                    totalEnergyJ = addNullableDouble(m.totalEnergyJ, e.totalEnergyJ),
                    wifiRxBytes = m.wifiRxBytes ?: e.wifiRxBytes,
                    wifiTxBytes = m.wifiTxBytes ?: e.wifiTxBytes,
                    mobileRxBytes = m.mobileRxBytes ?: e.mobileRxBytes,
                    mobileTxBytes = m.mobileTxBytes ?: e.mobileTxBytes
                )
            }
        }
        return mMap.values.sortedBy { it.localDate }
    }

    private const val FULL_DAY_TRUE_BATTERY_MIN_SPAN_MS = 12L * 3_600_000L

    fun mergeTrueBatteryApps(
        measured: List<TrueBatteryHourlyAppEntity>,
        estimated: List<EstimatedTrueBatteryAppEntity>,
        mode: ScreenTimeDisplayMode
    ): List<TrueBatteryHourlyAppEntity> {
        if (mode == ScreenTimeDisplayMode.COMPLETE || estimated.isEmpty()) return measured
        val existingKeys = measured.map { it.packageName to it.hourStartEpoch }.toSet()
        // TrueBatteryCollector writes 1 full-day row per (package, localDate) at hourOfDay = 0.
        // Suppress hourly estimated rows on dates that already have a full-day measured row so
        // hours 01..23 are never double-counted on top of the daily measured total.
        val fullDayAppKeys = measured
            .filter { it.hourOfDay == 0 && (it.hourEndEpoch - it.hourStartEpoch) >= FULL_DAY_TRUE_BATTERY_MIN_SPAN_MS }
            .map { it.packageName to it.localDate }
            .toSet()
        val extra = estimated
            .filter {
                (it.packageName to it.hourStartEpoch) !in existingKeys &&
                    (it.packageName to it.localDate) !in fullDayAppKeys
            }
            .map { e ->
                TrueBatteryHourlyAppEntity(
                    id = -e.id,
                    packageName = e.packageName,
                    uid = e.uid,
                    hourStartEpoch = e.hourStartEpoch,
                    hourEndEpoch = e.hourEndEpoch,
                    localDate = e.localDate,
                    year = e.year,
                    month = e.month,
                    dayOfMonth = e.dayOfMonth,
                    hourOfDay = e.hourOfDay,
                    totalMah = e.totalMah,
                    foregroundMah = e.foregroundMah,
                    backgroundMah = e.backgroundMah,
                    totalEnergyJ = e.totalEnergyJ,
                    foregroundEnergyJ = e.foregroundEnergyJ,
                    backgroundEnergyJ = e.backgroundEnergyJ,
                    foregroundMs = e.foregroundMs,
                    backgroundActiveMs = e.backgroundActiveMs,
                    cpuMah = e.cpuMah,
                    gpuMah = e.gpuMah,
                    networkMah = e.networkMah,
                    wakelockMah = e.wakelockMah,
                    otherResourceMah = e.otherResourceMah,
                    cpuTimeMs = e.cpuTimeMs,
                    wakelockMs = e.wakelockMs,
                    wifiBytes = e.wifiBytes,
                    mobileBytes = e.mobileBytes,
                    measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED,
                    sourceTier = e.sourceTier,
                    coverageRatio = e.coverageRatio
                )
            }
        return (measured + extra).sortedBy { it.hourStartEpoch }
    }

    fun mergeTrueBatteryDevices(
        measured: List<TrueBatteryHourlyDeviceEntity>,
        estimated: List<EstimatedTrueBatteryDeviceEntity>,
        mode: ScreenTimeDisplayMode
    ): List<TrueBatteryHourlyDeviceEntity> {
        if (mode == ScreenTimeDisplayMode.COMPLETE || estimated.isEmpty()) return measured
        val existingHours = measured.map { it.hourStartEpoch }.toSet()
        val fullDayMeasuredDates = measured
            .filter { it.hourOfDay == 0 && (it.hourEndEpoch - it.hourStartEpoch) >= FULL_DAY_TRUE_BATTERY_MIN_SPAN_MS }
            .map { it.localDate }
            .toSet()
        val extra = estimated
            .filter { it.hourStartEpoch !in existingHours && it.localDate !in fullDayMeasuredDates }
            .map { e ->
                TrueBatteryHourlyDeviceEntity(
                    hourStartEpoch = e.hourStartEpoch,
                    hourEndEpoch = e.hourEndEpoch,
                    localDate = e.localDate,
                    year = e.year,
                    month = e.month,
                    dayOfMonth = e.dayOfMonth,
                    hourOfDay = e.hourOfDay,
                    wholeDeviceDischargeMah = e.wholeDeviceDischargeMah,
                    displayExcludedMah = e.displayExcludedMah,
                    systemServicesMah = e.systemServicesMah,
                    appAttributableMah = e.appAttributableMah,
                    unattributableMah = e.unattributableMah,
                    avgVoltageMv = e.avgVoltageMv,
                    measurementClassification = MeasurementQuality.RECOVERY_ESTIMATED,
                    coverageRatio = e.coverageRatio
                )
            }
        return (measured + extra).sortedBy { it.hourStartEpoch }
    }

    /**
     * Hourly-first Full Mode daily rollup:
     * - In COMPLETE mode, returns [measuredDaily] verbatim.
     * - In FULL mode, reconciles daily screen-on using per-hour `osScreenOnMs` ceilings
     *   via [ScreenTimeReconciler.resolveDayDisplayScreen] and aggregates network bytes
     *   per `(hour, transport)` (`measured ?: estimated` per hour, then summed across the day)
     *   so recovered bytes from missing hours are never dropped or double-counted.
     */
    fun mergeDailyEntitiesWithHourly(
        measuredDaily: List<DailyAggregateEntity>,
        estimatedDaily: List<EstimatedDailyEntity>,
        measuredHourlyDevices: List<HourlyDeviceAggregateEntity>,
        estimatedHourlyDevices: List<EstimatedHourlyDeviceEntity>,
        recoveredHourlyDevices: List<RecoveredHourlyDeviceScreenEntity>,
        mode: ScreenTimeDisplayMode
    ): List<DailyAggregateEntity> {
        if (mode == ScreenTimeDisplayMode.COMPLETE) return measuredDaily
        val reconciledEstHourly = reconcileEstimatedHourlyDevicesWithRecovered(
            estimated = estimatedHourlyDevices,
            recovered = recoveredHourlyDevices
        )
        val base = mergeDailyEntities(measuredDaily, estimatedDaily, mode)
            .associateBy { it.localDate }
            .toMutableMap()

        val mByDate = measuredHourlyDevices.groupBy { it.localDate }
        val eByDate = reconciledEstHourly.groupBy { it.localDate }
        val rByDate = recoveredHourlyDevices.groupBy { it.localDate }
        val hourlyDates = (mByDate.keys + eByDate.keys + rByDate.keys).sorted()

        for (date in hourlyDates) {
            val existing = base[date] ?: continue
            val mHours = mByDate[date].orEmpty().associateBy { it.hourStartEpoch }
            val eHours = eByDate[date].orEmpty().associateBy { it.hourStartEpoch }
            val rHours = rByDate[date].orEmpty().associateBy { it.hourStartEpoch }

            val measuredScreenMap = mHours.mapValues { it.value.screenOnMs }
            val allHourKeys = (mHours.keys + eHours.keys + rHours.keys)
            val recPairMap = allHourKeys.associateWith { h ->
                val estOn = eHours[h]?.screenOnMs ?: 0L
                val recRow = rHours[h]
                val mRow = mHours[h]
                val osCeil = maxOf(mRow?.osScreenOnMs ?: 0L, recRow?.osScreenOnMs ?: 0L).coerceAtLeast(0L)
                val rawRecOn = maxOf(estOn, recRow?.screenOnMs ?: 0L)
                val cappedRecOn = if (osCeil > 0L) {
                    val mOn = (mRow?.screenOnMs ?: 0L).coerceAtLeast(0L)
                    rawRecOn.coerceAtMost((osCeil - mOn).coerceAtLeast(0L))
                } else rawRecOn
                cappedRecOn to osCeil
            }
            val measuredFallback = measuredDaily.firstOrNull { it.localDate == date }?.screenOnMs ?: existing.screenOnMs
            val resolvedScreen = ScreenTimeReconciler.resolveDayDisplayScreen(
                localDate = date,
                measuredHourlyByEpoch = measuredScreenMap,
                recoveredHourlyByEpoch = recPairMap,
                fallbackMeasuredDailyMs = measuredFallback,
                tz = java.util.TimeZone.getDefault()
            )
            val dayLen = ScreenTimeReconciler.dayLengthMs(date)
            val finalOn = resolvedScreen.fullMs.coerceIn(0L, dayLen)
            val finalOff = existing.screenOffMs.coerceIn(0L, (dayLen - finalOn).coerceAtLeast(0L))
            val finalFg = existing.combinedAppForegroundMs.coerceIn(0L, finalOn)

            val allHours = (mHours.keys + eHours.keys).sorted()
            val wifiRx = allHours.mapNotNull { h -> mHours[h]?.wifiRxBytes ?: eHours[h]?.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val wifiTx = allHours.mapNotNull { h -> mHours[h]?.wifiTxBytes ?: eHours[h]?.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mobileRx = allHours.mapNotNull { h -> mHours[h]?.mobileRxBytes ?: eHours[h]?.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mobileTx = allHours.mapNotNull { h -> mHours[h]?.mobileTxBytes ?: eHours[h]?.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()

            base[date] = existing.copy(
                screenOnMs = finalOn,
                screenOffMs = finalOff,
                combinedAppForegroundMs = finalFg,
                wifiRxBytes = wifiRx ?: existing.wifiRxBytes,
                wifiTxBytes = wifiTx ?: existing.wifiTxBytes,
                mobileRxBytes = mobileRx ?: existing.mobileRxBytes,
                mobileTxBytes = mobileTx ?: existing.mobileTxBytes
            )
        }
        return base.values.sortedBy { it.localDate }
    }

    /**
     * Reconciles per-package summary network totals from hourly `(packageName, hourStartEpoch)`
     * pairs so recovered network bytes on missing hours are never dropped just because another
     * hour in the same date range had measured bytes. Same hour uses `measured ?: estimated`.
     */
    fun applyHourlyNetworkToAppSummaries(
        mergedSummaries: List<EffectiveAppUsageSummary>,
        measuredHourlyApps: List<HourlyAppAggregateEntity>,
        estimatedHourlyApps: List<EstimatedHourlyAppEntity>,
        mode: ScreenTimeDisplayMode
    ): List<EffectiveAppUsageSummary> {
        if (mode == ScreenTimeDisplayMode.COMPLETE || estimatedHourlyApps.isEmpty()) return mergedSummaries
        val mByPkg = measuredHourlyApps.groupBy { it.packageName }
        val eByPkg = estimatedHourlyApps.groupBy { it.packageName }
        return mergedSummaries.map { item ->
            val pkg = item.row.packageName
            val eRows = eByPkg[pkg].orEmpty()
            if (eRows.isEmpty()) return@map item
            val mMap = mByPkg[pkg].orEmpty().associateBy { it.hourStartEpoch }
            val eMap = eRows.associateBy { it.hourStartEpoch }
            val hours = (mMap.keys + eMap.keys).sorted()

            val mWifiRx = hours.mapNotNull { h -> mMap[h]?.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mWifiTx = hours.mapNotNull { h -> mMap[h]?.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mMobRx = hours.mapNotNull { h -> mMap[h]?.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mMobTx = hours.mapNotNull { h -> mMap[h]?.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()

            val eGapWifiRx = hours.mapNotNull { h -> if (mMap[h]?.wifiRxBytes == null) eMap[h]?.wifiRxBytes else null }.takeIf { it.isNotEmpty() }?.sum()
            val eGapWifiTx = hours.mapNotNull { h -> if (mMap[h]?.wifiTxBytes == null) eMap[h]?.wifiTxBytes else null }.takeIf { it.isNotEmpty() }?.sum()
            val eGapMobRx = hours.mapNotNull { h -> if (mMap[h]?.mobileRxBytes == null) eMap[h]?.mobileRxBytes else null }.takeIf { it.isNotEmpty() }?.sum()
            val eGapMobTx = hours.mapNotNull { h -> if (mMap[h]?.mobileTxBytes == null) eMap[h]?.mobileTxBytes else null }.takeIf { it.isNotEmpty() }?.sum()

            val mergedWifiRx = addNullableLong(mWifiRx, eGapWifiRx)
            val mergedWifiTx = addNullableLong(mWifiTx, eGapWifiTx)
            val mergedMobRx = addNullableLong(mMobRx, eGapMobRx)
            val mergedMobTx = addNullableLong(mMobTx, eGapMobTx)
            val mWifi = addNullableLong(mWifiRx, mWifiTx)
            val eWifi = addNullableLong(eGapWifiRx, eGapWifiTx)
            val mMob = addNullableLong(mMobRx, mMobTx)
            val eMob = addNullableLong(eGapMobRx, eGapMobTx)
            val totalNet = addNullableLong(addNullableLong(mergedWifiRx, mergedWifiTx), addNullableLong(mergedMobRx, mergedMobTx))
            val estNet = addNullableLong(eWifi, eMob)

            item.copy(
                row = item.row.copy(
                    wifiRxBytes = mergedWifiRx,
                    wifiTxBytes = mergedWifiTx,
                    mobileRxBytes = mergedMobRx,
                    mobileTxBytes = mergedMobTx
                ),
                measuredWifiBytes = mWifi,
                estimatedWifiBytes = eWifi,
                measuredMobileBytes = mMob,
                estimatedMobileBytes = eMob,
                hasEstimatedContribution = item.hasEstimatedContribution || (estNet ?: 0L) > 0L,
                estimatedNetworkFraction = longFrac(estNet, totalNet)
            )
        }
    }

    /**
     * Hourly-first network union for per-(packageName, localDate) daily records.
     */
    fun applyHourlyNetworkToAppDailyRecords(
        mergedRecords: List<AppDailyRecordRow>,
        measuredHourlyApps: List<HourlyAppAggregateEntity>,
        estimatedHourlyApps: List<EstimatedHourlyAppEntity>,
        mode: ScreenTimeDisplayMode
    ): List<AppDailyRecordRow> {
        if (mode == ScreenTimeDisplayMode.COMPLETE || estimatedHourlyApps.isEmpty()) return mergedRecords
        val mByKey = measuredHourlyApps.groupBy { it.packageName to it.localDate }
        val eByKey = estimatedHourlyApps.groupBy { it.packageName to it.localDate }
        return mergedRecords.map { rec ->
            val key = rec.packageName to rec.localDate
            val eRows = eByKey[key].orEmpty()
            if (eRows.isEmpty()) return@map rec
            val mMap = mByKey[key].orEmpty().associateBy { it.hourStartEpoch }
            val eMap = eRows.associateBy { it.hourStartEpoch }
            val hours = (mMap.keys + eMap.keys).sorted()
            val wifiRx = hours.mapNotNull { h -> mMap[h]?.wifiRxBytes ?: eMap[h]?.wifiRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val wifiTx = hours.mapNotNull { h -> mMap[h]?.wifiTxBytes ?: eMap[h]?.wifiTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mobRx = hours.mapNotNull { h -> mMap[h]?.mobileRxBytes ?: eMap[h]?.mobileRxBytes }.takeIf { it.isNotEmpty() }?.sum()
            val mobTx = hours.mapNotNull { h -> mMap[h]?.mobileTxBytes ?: eMap[h]?.mobileTxBytes }.takeIf { it.isNotEmpty() }?.sum()
            rec.copy(
                wifiRxBytes = wifiRx ?: rec.wifiRxBytes,
                wifiTxBytes = wifiTx ?: rec.wifiTxBytes,
                mobileRxBytes = mobRx ?: rec.mobileRxBytes,
                mobileTxBytes = mobTx ?: rec.mobileTxBytes
            )
        }
    }
}
