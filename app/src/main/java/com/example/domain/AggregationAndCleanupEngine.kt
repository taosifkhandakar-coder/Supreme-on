package com.example.domain

import androidx.room.withTransaction
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.MonitoringEventEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToLong

data class StorageStatsSnapshot(
    val dbSizeBytes: Long,
    val rawForegroundCount: Int,
    val rawScreenCount: Int,
    val rawBatterySampleCount: Int,
    val hourlyAppAggregateCount: Int,
    val hourlyDeviceAggregateCount: Int,
    val dailyAggregateCount: Int,
    val batterySessionCount: Int,
    val lastAggregationEpochMs: Long,
    val lastBackupEpochMs: Long,
    val lastCleanupEpochMs: Long,
    val lastCleanupDeletedRows: Int,
    val trueBatteryHourlyCount: Int = 0,
    val estimatedHourlyAppCount: Int = 0,
    val estimatedHourlyDeviceCount: Int = 0,
    val estimatedDailyCount: Int = 0,
    val estimatedTrueBatteryCount: Int = 0,
    val appProfileCount: Int = 0,
    val operationReportCount: Int = 0
)

data class SealResult(
    val cutoffMs: Long,
    val cutoffDate: String,
    val newlySealedAppRows: Int,
    val newlySealedDeviceRows: Int,
    val watermarkAdvanced: Boolean
) {
    val totalNewlySealed: Int get() = newlySealedAppRows + newlySealedDeviceRows
}

data class SealStatusSnapshot(
    val sealedUntilEpochMs: Long,
    val sealedCutoffDate: String?,
    val sealedAppRows: Int,
    val sealedDeviceRows: Int,
    val unsealedOverTenDaysAppRows: Int,
    val unsealedOverTenDaysDeviceRows: Int,
    val earliestSealedDate: String?,
    val latestSealedDate: String?
) {
    val totalSealedRows: Int get() = sealedAppRows + sealedDeviceRows
    val totalUnsealedOverTenDaysRows: Int get() = unsealedOverTenDaysAppRows + unsealedOverTenDaysDeviceRows
}

class AggregationAndCleanupEngine(
    private val db: SupremeOnDatabase,
    private val settingsStore: SettingsStore
) {
    private val aggregationMutex = Mutex()
    @Volatile
    var onMeasuredDataChanged: ((reason: String) -> Unit)? = null

    companion object {
        const val RAW_SESSION_RETENTION_MS = 10L * 24L * 60L * 60L * 1000L // 10 days for raw foreground & screen sessions
        const val RAW_BATTERY_SAMPLE_RETENTION_MS = 10L * 24L * 60L * 60L * 1000L // 10 days for raw battery samples
        const val ONE_HOUR_MS = 3_600_000L
        // Minimum physically plausible Li-ion cell voltage (V) for verifying mAh vs measured Joules.
        // A 2x mAh double-counting bug produces implied voltage ~1.9V (< 2.8V).
        const val MIN_PLAUSIBLE_LIION_VOLTAGE_V = 2.8
        const val NOMINAL_LIION_VOLTAGE_V = 3.85

        /**
         * Ensures attributed mAh is physically consistent with measured energy (J):
         * E (J) = Q (mAh) * V (V) * 3.6  =>  impliedV = E / (Q * 3.6).
         * If impliedV < 2.8V (impossible for Li-ion; caused by legacy charge-counter + current double-counting),
         * converts the accurately integrated Joules using nominal Li-ion voltage (3.85V).
         */
        fun sanitizeMahAgainstEnergy(mah: Double?, energyJ: Double?): Double? {
            if (mah == null) return null
            if (!mah.isFinite() || mah < 0.0) return 0.0
            if (energyJ != null && energyJ.isFinite() && energyJ > 0.0 && mah > 0.0) {
                val impliedV = energyJ / (mah * 3.6)
                if (impliedV < MIN_PLAUSIBLE_LIION_VOLTAGE_V) {
                    return energyJ / (NOMINAL_LIION_VOLTAGE_V * 3.6)
                }
            }
            return mah
        }

        /**
         * Deduplicates and trims overlapping raw foreground intervals so the timeline is strictly
         * single-app and non-overlapping (protecting against duplicate inserts or clock jitter).
         */
        fun deduplicateForegroundSessions(
            sessions: List<RawForegroundSessionEntity>
        ): List<RawForegroundSessionEntity> {
            if (sessions.size <= 1) return sessions.filter { it.endTime > it.startTime }
            val sorted = sessions
                .filter { it.endTime > it.startTime }
                .sortedWith(compareBy<RawForegroundSessionEntity> { it.startTime }.thenByDescending { it.endTime })

            val result = mutableListOf<RawForegroundSessionEntity>()
            var cursorEnd = Long.MIN_VALUE
            for (s in sorted) {
                if (s.endTime <= cursorEnd) {
                    // Completely covered duplicate / overlapping session
                    continue
                }
                val origDur = (s.endTime - s.startTime).coerceAtLeast(1L)
                val effectiveStart = if (cursorEnd > s.startTime) cursorEnd else s.startTime
                val effectiveDur = s.endTime - effectiveStart
                if (effectiveDur <= 0L) continue

                if (effectiveStart == s.startTime) {
                    result.add(s)
                } else {
                    val ratio = effectiveDur.toDouble() / origDur.toDouble()
                    val scaledOnBat = (s.onBatteryDurationMs * ratio).roundToLong().coerceAtMost(effectiveDur)
                    val scaledChg = (s.chargingDurationMs * ratio).roundToLong().coerceAtMost(effectiveDur - scaledOnBat)
                    result.add(
                        s.copy(
                            startTime = effectiveStart,
                            localDate = TimeAndFormatUtils.formatLocalDate(effectiveStart),
                            hourStartEpoch = TimeAndFormatUtils.startOfLocalHour(effectiveStart),
                            onBatteryDurationMs = scaledOnBat,
                            chargingDurationMs = scaledChg,
                            attributedMah = s.attributedMah?.times(ratio),
                            attributedEnergyJ = s.attributedEnergyJ?.times(ratio)
                        )
                    )
                }
                cursorEnd = s.endTime
            }
            return result
        }

        /**
         * Ensures raw SCREEN_ON and SCREEN_OFF sessions are independently non-overlapping
         * so restart recovery or duplicate transitions can never double-count SOT or drain.
         */
        fun deduplicateScreenSessions(
            sessions: List<RawScreenSessionEntity>
        ): List<RawScreenSessionEntity> {
            if (sessions.size <= 1) return sessions.filter { it.endTime > it.startTime }
            val result = mutableListOf<RawScreenSessionEntity>()
            val byType = sessions.filter { it.endTime > it.startTime }.groupBy { it.type }
            for ((_, group) in byType) {
                val sorted = group.sortedWith(
                    compareBy<RawScreenSessionEntity> { it.startTime }.thenByDescending { it.endTime }
                )
                var cursorEnd = Long.MIN_VALUE
                for (s in sorted) {
                    if (s.endTime <= cursorEnd) continue
                    val origDur = (s.endTime - s.startTime).coerceAtLeast(1L)
                    val effectiveStart = if (cursorEnd > s.startTime) cursorEnd else s.startTime
                    val effectiveDur = s.endTime - effectiveStart
                    if (effectiveDur <= 0L) continue
                    if (effectiveStart == s.startTime) {
                        result.add(s)
                    } else {
                        val ratio = effectiveDur.toDouble() / origDur.toDouble()
                        result.add(
                            s.copy(
                                startTime = effectiveStart,
                                localDate = TimeAndFormatUtils.formatLocalDate(effectiveStart),
                                deviceDischargeMah = s.deviceDischargeMah?.times(ratio),
                                deviceEnergyJ = s.deviceEnergyJ?.times(ratio)
                            )
                        )
                    }
                    cursorEnd = s.endTime
                }
            }
            return result.sortedBy { it.startTime }
        }

        private fun qualityRank(quality: String): Int = when (quality) {
            MeasurementQuality.MEASURED -> 4
            MeasurementQuality.PARTIAL -> 3
            MeasurementQuality.ESTIMATED -> 2
            MeasurementQuality.RECOVERED -> 1
            MeasurementQuality.RECOVERY_ESTIMATED -> 0
            MeasurementQuality.RECOVERY_ONLY -> -1
            else -> -1
        }

        fun preferQuality(existing: String, incoming: String): String =
            if (existing == MeasurementQuality.RECOVERY_ONLY || qualityRank(incoming) >= qualityRank(existing)) incoming else existing

        /**
         * Per-hour network rollup for daily aggregates: for each hour present in either
         * [devRows] or [appRows], takes the device bucket value if non-null, otherwise falls
         * back to the sum of non-null app bucket values for that exact hour.
         * Prevents a single non-null device hour from dropping app network traffic in other hours.
         */
        data class DailyNetworkRollup(
            val wifiRxBytes: Long?,
            val wifiTxBytes: Long?,
            val mobileRxBytes: Long?,
            val mobileTxBytes: Long?
        )

        fun reconcileDailyNetworkRollup(
            devRows: List<HourlyDeviceAggregateEntity>,
            appRows: List<HourlyAppAggregateEntity>
        ): DailyNetworkRollup {
            val devByHour = devRows.associateBy { it.hourStartEpoch }
            val appsByHour = appRows.groupBy { it.hourStartEpoch }
            val allHours = devByHour.keys + appsByHour.keys

            fun rollupTransport(
                devSelector: (HourlyDeviceAggregateEntity) -> Long?,
                appSelector: (HourlyAppAggregateEntity) -> Long?
            ): Long? {
                var sum = 0L
                var sawAny = false
                for (h in allHours) {
                    val devVal = devByHour[h]?.let(devSelector)
                    val hourVal = if (devVal != null) {
                        devVal
                    } else {
                        val appVals = appsByHour[h]?.mapNotNull(appSelector).orEmpty()
                        if (appVals.isNotEmpty()) appVals.sum() else null
                    }
                    if (hourVal != null) {
                        sum += hourVal.coerceAtLeast(0L)
                        sawAny = true
                    }
                }
                return if (sawAny) sum else null
            }

            return DailyNetworkRollup(
                wifiRxBytes = rollupTransport({ it.wifiRxBytes }, { it.wifiRxBytes }),
                wifiTxBytes = rollupTransport({ it.wifiTxBytes }, { it.wifiTxBytes }),
                mobileRxBytes = rollupTransport({ it.mobileRxBytes }, { it.mobileRxBytes }),
                mobileTxBytes = rollupTransport({ it.mobileTxBytes }, { it.mobileTxBytes })
            )
        }
    }

    /**
     * Serializes external aggregate writers (such as periodic network bucket syncs) with
     * foreground/screen aggregation so read-modify-write upserts never race or overwrite each other.
     */
    suspend fun <T> withAggregationLock(block: suspend () -> T): T = aggregationMutex.withLock {
        block()
    }

    /**
     * Transaction-safe, mutex-serialized, strictly idempotent aggregation of unaggregated raw
     * foreground and screen sessions into permanent hourly_app_aggregates, hourly_device_aggregates,
     * and daily_aggregates.
     */
    suspend fun runAggregation(): Int = withContext(Dispatchers.IO) {
        aggregationMutex.withLock {
            val usageDao = db.usageDao()
            val batteryDao = db.batteryDao()
            val usbDao = db.usbAndPowerDao()
            val eventDao = db.monitoringEventDao()

            val affectedDates = mutableSetOf<String>()
            var processedFgCount = 0
            var processedScreenCount = 0
            var skippedSealedFgSlices = 0
            var skippedSealedScreenSlices = 0
            val sealedUntilMs = settingsStore.getCurrent().sealedUntilEpochMs

            db.withTransaction {
                // CRITICAL: Read unaggregated rows INSIDE the transaction (and under aggregationMutex)
                // so concurrent callers can NEVER read and double-aggregate the same raw sessions.
                val unaggregatedFg = usageDao.getUnaggregatedForegroundSessions()
                val unaggregatedScreen = usageDao.getUnaggregatedScreenSessions()

                if (unaggregatedFg.isEmpty() && unaggregatedScreen.isEmpty()) {
                    return@withTransaction
                }

                processedFgCount = unaggregatedFg.size
                processedScreenCount = unaggregatedScreen.size

                // Mark ALL fetched raw foreground IDs as aggregated (including any trimmed duplicates or sealed skips)
                val fgIds = unaggregatedFg.map { it.id }
                val cleanFg = deduplicateForegroundSessions(unaggregatedFg)
                val nowLedgerTs = System.currentTimeMillis()
                val coverageAppSpansByHour = mutableMapOf<Long, Pair<String, MutableList<TimeSpan>>>()
                val coverageScreenSpansByHour = mutableMapOf<Long, Pair<String, MutableList<TimeSpan>>>()

                // 1. Aggregate deduplicated foreground app sessions across strict local hour/midnight boundaries
                for (session in cleanFg) {
                    val totalDur = (session.endTime - session.startTime).coerceAtLeast(1L)
                    val safeSessionMah = sanitizeMahAgainstEnergy(session.attributedMah, session.attributedEnergyJ)
                    val slices = TimeAndFormatUtils.splitAcrossLocalHours(session.startTime, session.endTime)
                    for ((sliceIndex, slice) in slices.withIndex()) {
                        if (sealedUntilMs > 0L && slice.hourStartEpoch < sealedUntilMs) {
                            skippedSealedFgSlices++
                            continue
                        }
                        affectedDates.add(slice.localDate)
                        // Record measured coverage ledger only for non-recovered raw sessions
                        if (session.measurementQuality != MeasurementQuality.RECOVERED) {
                            coverageAppSpansByHour.getOrPut(slice.hourStartEpoch) {
                                slice.localDate to mutableListOf()
                            }.second.add(TimeSpan(slice.startMs, slice.endMs))
                        }
                        val hLen = ScreenTimeReconciler.hourLengthMs(slice.hourStartEpoch)
                        val hourApps = usageDao.getAppsForSpecificHour(slice.hourStartEpoch)
                        val existingHourTotalFgMs = hourApps.sumOf { it.totalForegroundMs }
                        val remainingHourBudgetMs = (hLen - existingHourTotalFgMs).coerceAtLeast(0L)
                        if (remainingHourBudgetMs <= 0L) continue

                        val effectiveSliceMs = slice.durationMs.coerceAtMost(remainingHourBudgetMs)
                        val fraction = effectiveSliceMs.toDouble() / totalDur.toDouble()
                        val onBatSlice = (session.onBatteryDurationMs * fraction).roundToLong()
                            .coerceIn(0L, effectiveSliceMs)
                        val chgSlice = (session.chargingDurationMs * fraction).roundToLong()
                            .coerceIn(0L, effectiveSliceMs - onBatSlice)
                        val mahSlice = safeSessionMah?.times(fraction)
                        val energySlice = session.attributedEnergyJ?.times(fraction)
                        val addSessionCount = if (sliceIndex == 0) 1 else 0

                        val existing = hourApps.firstOrNull { it.packageName == session.packageName }
                            ?: usageDao.getHourlyAppAggregate(session.packageName, slice.hourStartEpoch)
                        if (existing?.isSealed == true) {
                            skippedSealedFgSlices++
                            continue
                        }
                        val updated = if (existing == null) {
                            HourlyAppAggregateEntity(
                                packageName = session.packageName,
                                hourStartEpoch = slice.hourStartEpoch,
                                localDate = slice.localDate,
                                year = slice.year,
                                month = slice.month,
                                dayOfMonth = slice.dayOfMonth,
                                hourOfDay = slice.hourOfDay,
                                totalForegroundMs = effectiveSliceMs,
                                onBatteryForegroundMs = onBatSlice,
                                chargingForegroundMs = chgSlice,
                                sessionCount = addSessionCount,
                                launchCount = addSessionCount,
                                attributedMah = mahSlice,
                                attributedEnergyJ = energySlice,
                                wifiRxBytes = null,
                                wifiTxBytes = null,
                                mobileRxBytes = null,
                                mobileTxBytes = null,
                                measurementQuality = session.measurementQuality
                            )
                        } else {
                            val newTotalFg = (existing.totalForegroundMs + effectiveSliceMs).coerceAtMost(hLen)
                            val newOnBat = (existing.onBatteryForegroundMs + onBatSlice).coerceAtMost(newTotalFg)
                            val newChg = (existing.chargingForegroundMs + chgSlice).coerceAtMost(newTotalFg - newOnBat)
                            existing.copy(
                                totalForegroundMs = newTotalFg,
                                onBatteryForegroundMs = newOnBat,
                                chargingForegroundMs = newChg,
                                sessionCount = existing.sessionCount + addSessionCount,
                                launchCount = existing.launchCount + addSessionCount,
                                attributedMah = addNullableDouble(existing.attributedMah, mahSlice),
                                attributedEnergyJ = addNullableDouble(existing.attributedEnergyJ, energySlice),
                                measurementQuality = preferQuality(existing.measurementQuality, session.measurementQuality),
                                sourceTier = if (existing.hasMeasuredData) existing.sourceTier else MeasurementQuality.MEASURED,
                                confidence = if (existing.hasMeasuredData) existing.confidence else 1.0
                            )
                        }
                        usageDao.upsertMeasuredHourlyAppPreservingRecovered(updated)

                        // Reconcile app-attributed discharge into hourly device aggregate
                        val existingDev = usageDao.getHourlyDeviceAggregate(slice.hourStartEpoch)
                        if (existingDev?.isSealed == true) continue
                        val updatedDev = if (existingDev == null) {
                            HourlyDeviceAggregateEntity(
                                hourStartEpoch = slice.hourStartEpoch,
                                localDate = slice.localDate,
                                year = slice.year,
                                month = slice.month,
                                dayOfMonth = slice.dayOfMonth,
                                hourOfDay = slice.hourOfDay,
                                screenOnMs = 0L,
                                screenOffMs = 0L,
                                wholeDeviceDischargeMah = mahSlice,
                                screenOnDischargeMah = mahSlice,
                                screenOffDischargeMah = null,
                                appAttributedMah = mahSlice,
                                unallocatedMah = null,
                                reconciliationAdjustmentMah = null,
                                totalEnergyJ = energySlice,
                                screenOffEnergyJ = null,
                                wifiRxBytes = null,
                                wifiTxBytes = null,
                                mobileRxBytes = null,
                                mobileTxBytes = null,
                                quality = session.measurementQuality
                            )
                        } else {
                            val newAppMah = addNullableDouble(existingDev.appAttributedMah, mahSlice)
                            val newScreenOnMah = addNullableDouble(existingDev.screenOnDischargeMah, mahSlice)
                            val newWholeMah = reconcileWholeDeviceDischarge(
                                existingDev.wholeDeviceDischargeMah,
                                newScreenOnMah,
                                existingDev.screenOffDischargeMah
                            )
                            val newUnallocated = if (newWholeMah != null && newAppMah != null) {
                                (newWholeMah - newAppMah - (existingDev.screenOffDischargeMah ?: 0.0)).coerceAtLeast(0.0)
                            } else existingDev.unallocatedMah

                            existingDev.copy(
                                appAttributedMah = newAppMah,
                                screenOnDischargeMah = newScreenOnMah,
                                wholeDeviceDischargeMah = newWholeMah,
                                unallocatedMah = newUnallocated,
                                totalEnergyJ = addNullableDouble(existingDev.totalEnergyJ, energySlice),
                                quality = preferQuality(existingDev.quality, session.measurementQuality),
                                confidence = if (existingDev.hasMeasuredData) existingDev.confidence else 1.0
                            )
                        }
                        usageDao.upsertMeasuredHourlyDevicePreservingRecovered(updatedDev)
                    }
                }
                if (fgIds.isNotEmpty()) {
                    usageDao.markForegroundSessionsAggregated(fgIds)
                }

                // 2. Aggregate deduplicated screen-on and screen-off device intervals
                val screenIds = unaggregatedScreen.map { it.id }
                val cleanScreen = deduplicateScreenSessions(unaggregatedScreen)
                for (scr in cleanScreen) {
                    val totalDur = (scr.endTime - scr.startTime).coerceAtLeast(1L)
                    val slices = TimeAndFormatUtils.splitAcrossLocalHours(scr.startTime, scr.endTime)
                    for (slice in slices) {
                        if (sealedUntilMs > 0L && slice.hourStartEpoch < sealedUntilMs) {
                            skippedSealedScreenSlices++
                            continue
                        }
                        affectedDates.add(slice.localDate)
                        val fraction = slice.durationMs.toDouble() / totalDur.toDouble()
                        val isScreenOn = scr.type == SessionTypes.SCREEN_ON
                        if (isScreenOn && scr.quality != MeasurementQuality.RECOVERED) {
                            coverageScreenSpansByHour.getOrPut(slice.hourStartEpoch) {
                                slice.localDate to mutableListOf()
                            }.second.add(TimeSpan(slice.startMs, slice.endMs))
                        }
                        val offMahSlice = if (!isScreenOn) scr.deviceDischargeMah?.times(fraction) else null
                        val offEnergySlice = if (!isScreenOn) scr.deviceEnergyJ?.times(fraction) else null

                        val hLen = ScreenTimeReconciler.hourLengthMs(slice.hourStartEpoch)
                        val existingDev = usageDao.getHourlyDeviceAggregate(slice.hourStartEpoch)
                        if (existingDev?.isSealed == true) {
                            skippedSealedScreenSlices++
                            continue
                        }
                        val updatedDev = if (existingDev == null) {
                            HourlyDeviceAggregateEntity(
                                hourStartEpoch = slice.hourStartEpoch,
                                localDate = slice.localDate,
                                year = slice.year,
                                month = slice.month,
                                dayOfMonth = slice.dayOfMonth,
                                hourOfDay = slice.hourOfDay,
                                screenOnMs = if (isScreenOn) slice.durationMs.coerceAtMost(hLen) else 0L,
                                screenOffMs = if (!isScreenOn) slice.durationMs.coerceAtMost(hLen) else 0L,
                                wholeDeviceDischargeMah = offMahSlice,
                                screenOnDischargeMah = null,
                                screenOffDischargeMah = offMahSlice,
                                appAttributedMah = null,
                                unallocatedMah = null,
                                reconciliationAdjustmentMah = null,
                                totalEnergyJ = offEnergySlice,
                                screenOffEnergyJ = offEnergySlice,
                                wifiRxBytes = null,
                                wifiTxBytes = null,
                                mobileRxBytes = null,
                                mobileTxBytes = null,
                                quality = scr.quality
                            )
                        } else {
                            val newScreenOffMah = addNullableDouble(existingDev.screenOffDischargeMah, offMahSlice)
                            val newWholeMah = reconcileWholeDeviceDischarge(
                                existingDev.wholeDeviceDischargeMah,
                                existingDev.screenOnDischargeMah,
                                newScreenOffMah
                            )
                            val newUnallocated = if (newWholeMah != null && existingDev.appAttributedMah != null) {
                                (newWholeMah - existingDev.appAttributedMah - (newScreenOffMah ?: 0.0)).coerceAtLeast(0.0)
                            } else existingDev.unallocatedMah
                            val nextOn = (existingDev.screenOnMs + if (isScreenOn) slice.durationMs else 0L)
                                .coerceAtMost(hLen)
                            val nextOff = (existingDev.screenOffMs + if (!isScreenOn) slice.durationMs else 0L)
                                .coerceAtMost((hLen - nextOn).coerceAtLeast(0L))
                            existingDev.copy(
                                screenOnMs = nextOn,
                                screenOffMs = nextOff,
                                screenOffDischargeMah = newScreenOffMah,
                                wholeDeviceDischargeMah = newWholeMah,
                                unallocatedMah = newUnallocated,
                                screenOffEnergyJ = addNullableDouble(existingDev.screenOffEnergyJ, offEnergySlice),
                                totalEnergyJ = addNullableDouble(existingDev.totalEnergyJ, offEnergySlice),
                                quality = preferQuality(existingDev.quality, scr.quality),
                                confidence = if (existingDev.hasMeasuredData) existingDev.confidence else 1.0
                            )
                        }
                        usageDao.upsertMeasuredHourlyDevicePreservingRecovered(updatedDev)
                    }
                }
                if (screenIds.isNotEmpty()) {
                    usageDao.markScreenSessionsAggregated(screenIds)
                }

                // 3. Persist compact measured coverage ledger (survives 24h raw cleanup)
                val ledgerDao = db.recoveredScreenDao()
                val allLedgerHours = coverageAppSpansByHour.keys + coverageScreenSpansByHour.keys
                for (hourStart in allLedgerHours) {
                    val appEntry = coverageAppSpansByHour[hourStart]
                    val scrEntry = coverageScreenSpansByHour[hourStart]
                    val dateStr = appEntry?.first ?: scrEntry?.first ?: continue
                    ledgerDao.mergeMeasuredCoverage(
                        hourStartEpoch = hourStart,
                        localDate = dateStr,
                        newAppSpans = appEntry?.second.orEmpty(),
                        newScreenOnSpans = scrEntry?.second.orEmpty(),
                        updatedAtMs = nowLedgerTs
                    )
                }

                // 4. Immediately clamp/shrink any existing recovered rows in the newly measured hours
                //    so recovered + measured stay synchronized without waiting for the next 30-min recovery scan.
                if (allLedgerHours.isNotEmpty()) {
                    shrinkRecoveredRowsForMeasuredHours(
                        affectedHours = allLedgerHours,
                        nowMs = nowLedgerTs,
                        usageDao = usageDao,
                        sealedUntilMs = sealedUntilMs
                    )
                }

                // 5. Recompute daily aggregates deterministically from permanent hourly buckets
                for (date in affectedDates) {
                    rebuildDailyAggregateForDate(date, usageDao, batteryDao, usbDao)
                }
            }

            if (processedFgCount == 0 && processedScreenCount == 0) {
                return@withLock 0
            }

            val now = System.currentTimeMillis()
            if (skippedSealedFgSlices > 0 || skippedSealedScreenSlices > 0) {
                val sealedDate = TimeAndFormatUtils.formatLocalDate(sealedUntilMs)
                eventDao.insert(
                    MonitoringEventEntity(
                        timestamp = now,
                        category = "SEALED_SKIP",
                        status = "WARN",
                        message = "Skipped late raw session slice(s) in sealed hours (< $sealedDate): $skippedSealedFgSlices app, $skippedSealedScreenSlices screen."
                    )
                )
            }
            if (affectedDates.isNotEmpty()) {
                settingsStore.update { it.copy(lastAggregationEpochMs = now) }
                eventDao.insert(
                    MonitoringEventEntity(
                        timestamp = now,
                        category = "AGGREGATION",
                        status = "OK",
                        message = "Aggregated $processedFgCount app and $processedScreenCount screen records across ${affectedDates.size} day(s)."
                    )
                )
                onMeasuredDataChanged?.invoke("aggregation")
            }
            processedFgCount + processedScreenCount
        }
    }

    /**
     * Strictly idempotent integrity repair for any historical hourly buckets that were previously
     * corrupted by the concurrent double-aggregation race (> 60 minutes in a single clock hour)
     * or by the legacy 2x charge-counter + current stepMah double-counting (implied Li-ion voltage < 2.8V).
     *
     * When deduplicated raw foreground sessions for a corrupted hour are still retained (< 24h),
     * rebuilds that hour's foreground duration & energy cleanly from the non-overlapping raw timeline
     * while preserving all network byte counters. Otherwise scales the overflowing hour down cleanly
     * to <= 60 minutes and repairs physically impossible mAh values from measured Joules.
     */
    suspend fun sanitizeCorruptedHourlyAggregates(): Int = withContext(Dispatchers.IO) {
        aggregationMutex.withLock {
            val usageDao = db.usageDao()
            val batteryDao = db.batteryDao()
            val usbDao = db.usbAndPowerDao()

            var repairedHours = 0
            val affectedDates = mutableSetOf<String>()
            val sealedUntilMs = settingsStore.getCurrent().sealedUntilEpochMs

            db.withTransaction {
                val allHourlyApps = usageDao.getAllHourlyAppAggregatesSync()
                val allHourlyDevs = usageDao.getAllHourlyDeviceAggregatesSync()
                val allRecAppsCheck = db.recoveredScreenDao().getAllRecoveredHourlyAppsSync()
                if (allHourlyApps.isEmpty() && allHourlyDevs.isEmpty() && allRecAppsCheck.isEmpty()) return@withTransaction

                val allRawFg = if (allHourlyApps.isNotEmpty()) {
                    deduplicateForegroundSessions(
                        usageDao.getAllRawForegroundSessionsSync().filter { it.isAggregated }
                    )
                } else emptyList()

                // Index deduplicated raw slices by (hourStartEpoch, packageName)
                data class RawHourAccum(
                    var fgMs: Long = 0L,
                    var onBatMs: Long = 0L,
                    var chgMs: Long = 0L,
                    var sessions: Int = 0,
                    var mah: Double = 0.0,
                    var hasMah: Boolean = false,
                    var energyJ: Double = 0.0,
                    var hasEnergy: Boolean = false
                )

                val rawByHour = mutableMapOf<Long, MutableMap<String, RawHourAccum>>()
                for (session in allRawFg) {
                    val totalDur = (session.endTime - session.startTime).coerceAtLeast(1L)
                    val safeMah = sanitizeMahAgainstEnergy(session.attributedMah, session.attributedEnergyJ)
                    val slices = TimeAndFormatUtils.splitAcrossLocalHours(session.startTime, session.endTime)
                    for ((idx, slice) in slices.withIndex()) {
                        val frac = slice.durationMs.toDouble() / totalDur.toDouble()
                        val pkgMap = rawByHour.getOrPut(slice.hourStartEpoch) { mutableMapOf() }
                        val acc = pkgMap.getOrPut(session.packageName) { RawHourAccum() }
                        acc.fgMs += slice.durationMs
                        acc.onBatMs += (session.onBatteryDurationMs * frac).roundToLong()
                        acc.chgMs += (session.chargingDurationMs * frac).roundToLong()
                        if (idx == 0) acc.sessions += 1
                        if (safeMah != null) {
                            acc.mah += safeMah * frac
                            acc.hasMah = true
                        }
                        if (session.attributedEnergyJ != null) {
                            acc.energyJ += session.attributedEnergyJ * frac
                            acc.hasEnergy = true
                        }
                    }
                }

                val appsByHour = allHourlyApps.groupBy { it.hourStartEpoch }
                for ((hourStart, allHourRows) in appsByHour) {
                    if (sealedUntilMs > 0L && hourStart < sealedUntilMs) continue
                    val hourRows = allHourRows.filter { !it.isSealed }
                    if (hourRows.isEmpty()) continue
                    val hLen = ScreenTimeReconciler.hourLengthMs(hourStart)
                    val hourTotalFg = allHourRows.sumOf { it.totalForegroundMs }
                    val hasDurationOverflow = hourTotalFg > hLen ||
                        hourRows.any { it.totalForegroundMs > hLen || it.onBatteryForegroundMs > it.totalForegroundMs }
                    val hasMahPhysicsCorruption = hourRows.any { row ->
                        val e = row.attributedEnergyJ
                        val m = row.attributedMah
                        e != null && e > 0.0 && m != null && m > 0.0 &&
                            (e / (m * 3.6)) < MIN_PLAUSIBLE_LIION_VOLTAGE_V
                    }

                    if (!hasDurationOverflow && !hasMahPhysicsCorruption) continue

                    val rawForHour = rawByHour[hourStart]
                    val repairedRows: List<HourlyAppAggregateEntity> = if (hasDurationOverflow && !rawForHour.isNullOrEmpty()) {
                        // Rebuild this hour's foreground durations & energy cleanly from deduplicated raw sessions,
                        // preserving existing network counters.
                        val rebuilt = hourRows.map { row ->
                            val rawAcc = rawForHour[row.packageName]
                            if (rawAcc != null) {
                                val cappedFg = rawAcc.fgMs.coerceAtMost(hLen)
                                val cappedOnBat = rawAcc.onBatMs.coerceIn(0L, cappedFg)
                                val cappedChg = rawAcc.chgMs.coerceIn(0L, cappedFg - cappedOnBat)
                                val cleanEnergy = if (rawAcc.hasEnergy) rawAcc.energyJ else row.attributedEnergyJ
                                val cleanMah = sanitizeMahAgainstEnergy(
                                    if (rawAcc.hasMah) rawAcc.mah else row.attributedMah,
                                    cleanEnergy
                                )
                                row.copy(
                                    totalForegroundMs = cappedFg,
                                    onBatteryForegroundMs = cappedOnBat,
                                    chargingForegroundMs = cappedChg,
                                    sessionCount = rawAcc.sessions.coerceAtLeast(if (cappedFg > 0L) 1 else 0),
                                    launchCount = rawAcc.sessions.coerceAtLeast(if (cappedFg > 0L) 1 else 0),
                                    attributedMah = cleanMah,
                                    attributedEnergyJ = cleanEnergy
                                )
                            } else {
                                // Package has no raw session in this hour (e.g., network-only or already-pruned)
                                val cleanMah = sanitizeMahAgainstEnergy(row.attributedMah, row.attributedEnergyJ)
                                row.copy(attributedMah = cleanMah)
                            }
                        }
                        enforceHourCap(rebuilt, capMs = hLen, maxHourMs = hLen)
                    } else {
                        val mahCleaned = hourRows.map { row ->
                            val cleanMah = sanitizeMahAgainstEnergy(row.attributedMah, row.attributedEnergyJ)
                            val clampedFg = row.totalForegroundMs.coerceAtLeast(0L)
                            val clampedOnBat = row.onBatteryForegroundMs.coerceIn(0L, clampedFg)
                            val clampedChg = row.chargingForegroundMs.coerceIn(0L, clampedFg - clampedOnBat)
                            row.copy(
                                totalForegroundMs = clampedFg,
                                onBatteryForegroundMs = clampedOnBat,
                                chargingForegroundMs = clampedChg,
                                attributedMah = cleanMah
                            )
                        }
                        if (hasDurationOverflow) enforceHourCap(mahCleaned, capMs = hLen, maxHourMs = hLen) else mahCleaned
                    }

                    for (r in repairedRows) {
                        usageDao.upsertMeasuredHourlyAppPreservingRecovered(r)
                    }

                    // Reconcile HourlyDeviceAggregateEntity without clipping valid measured app time down
                    // to a potentially partial screenOnMs (when a screen-on event was missed).
                    val existingDev = usageDao.getHourlyDeviceAggregate(hourStart)
                    if (existingDev != null && !existingDev.isSealed) {
                        val repairedAppMah = sumNullableDoubles(repairedRows.map { it.attributedMah })
                        val repairedAppEnergyJ = sumNullableDoubles(repairedRows.map { it.attributedEnergyJ })
                        val offMah = existingDev.screenOffDischargeMah
                        val offEnergyJ = existingDev.screenOffEnergyJ
                        val repairedSumEnergy = addNullableDouble(repairedAppEnergyJ, offEnergyJ)
                        val existingWhole = existingDev.wholeDeviceDischargeMah
                        val existingEnergy = existingDev.totalEnergyJ
                        // Preserve legitimate unallocatedMah unless existing whole-device mAh itself violates Li-ion physics.
                        val existingWholeCorrupt = existingWhole != null && existingEnergy != null &&
                            existingEnergy > 0.0 && existingWhole > 0.0 &&
                            (existingEnergy / (existingWhole * 3.6)) < MIN_PLAUSIBLE_LIION_VOLTAGE_V
                        val safeExistingWhole = if (existingWholeCorrupt) {
                            sanitizeMahAgainstEnergy(existingWhole, existingEnergy)
                        } else {
                            existingWhole
                        }
                        val newWholeMah = reconcileWholeDeviceDischarge(safeExistingWhole, repairedAppMah, offMah)
                        val newUnallocated = if (newWholeMah != null && repairedAppMah != null) {
                            (newWholeMah - repairedAppMah - (offMah ?: 0.0)).coerceAtLeast(0.0)
                        } else {
                            existingDev.unallocatedMah
                        }
                        val newTotalEnergyJ = when {
                            repairedSumEnergy == null -> existingEnergy
                            existingEnergy == null -> repairedSumEnergy
                            else -> max(repairedSumEnergy, existingEnergy)
                        }
                        val newScreenOnMs = existingDev.screenOnMs.coerceIn(0L, hLen)
                        usageDao.upsertMeasuredHourlyDevicePreservingRecovered(
                            existingDev.copy(
                                screenOnMs = newScreenOnMs,
                                appAttributedMah = repairedAppMah,
                                screenOnDischargeMah = repairedAppMah,
                                wholeDeviceDischargeMah = newWholeMah,
                                unallocatedMah = newUnallocated,
                                totalEnergyJ = newTotalEnergyJ
                            )
                        )
                    }

                    repairedHours++
                    affectedDates.add(hourRows.first().localDate)
                }

                // Also repair any hourly_device_aggregates rows with screenOnMs/screenOffMs overflow
                // and clip apps DOWN to fit screenOnMs (never raising screenOnMs to match apps).
                if (allHourlyDevs.isNotEmpty()) {
                    val rawScreenOnByHour = mutableMapOf<Long, Long>()
                    val rawScreenOffByHour = mutableMapOf<Long, Long>()
                    val allRawScreen = deduplicateScreenSessions(
                        usageDao.getAllRawScreenSessionsSync().filter { it.isAggregated }
                    )
                    for (scr in allRawScreen) {
                        val slices = TimeAndFormatUtils.splitAcrossLocalHours(scr.startTime, scr.endTime)
                        for (slice in slices) {
                            if (scr.type == SessionTypes.SCREEN_ON) {
                                rawScreenOnByHour[slice.hourStartEpoch] =
                                    (rawScreenOnByHour[slice.hourStartEpoch] ?: 0L) + slice.durationMs
                            } else {
                                rawScreenOffByHour[slice.hourStartEpoch] =
                                    (rawScreenOffByHour[slice.hourStartEpoch] ?: 0L) + slice.durationMs
                            }
                        }
                    }
                    for (dev in usageDao.getAllHourlyDeviceAggregatesSync()) {
                        if (dev.isSealed || (sealedUntilMs > 0L && dev.hourStartEpoch < sealedUntilMs)) continue
                        val hLen = ScreenTimeReconciler.hourLengthMs(dev.hourStartEpoch)
                        val hasDevOverflow = dev.screenOnMs < 0L || dev.screenOffMs < 0L ||
                            dev.screenOnMs > hLen || dev.screenOffMs > hLen ||
                            (dev.screenOnMs + dev.screenOffMs) > hLen
                        if (!hasDevOverflow) continue

                        val fixedOn = (rawScreenOnByHour[dev.hourStartEpoch] ?: dev.screenOnMs).coerceIn(0L, hLen)
                        val fixedOff = (rawScreenOffByHour[dev.hourStartEpoch] ?: dev.screenOffMs)
                            .coerceIn(0L, (hLen - fixedOn).coerceAtLeast(0L))
                        usageDao.upsertMeasuredHourlyDevicePreservingRecovered(
                            dev.copy(screenOnMs = fixedOn, screenOffMs = fixedOff)
                        )
                        repairedHours++
                        affectedDates.add(dev.localDate)
                    }
                }

                // Scrub legacy System UI recovered foreground/session rows on unsealed hours while keeping OS network bytes.
                val recDao = db.recoveredScreenDao()
                val scrubbedRecDates = mutableSetOf<String>()
                val allRecApps = recDao.getAllRecoveredHourlyAppsSync()
                val invalidIdsToDelete = mutableListOf<Long>()
                val invalidRowsToZero = mutableListOf<com.example.data.db.RecoveredHourlyAppScreenEntity>()
                for (rec in allRecApps) {
                    if (rec.isSealed || (sealedUntilMs > 0L && rec.hourStartEpoch < sealedUntilMs)) continue
                    if (!com.example.monitoring.InputMethodFilter.isInvalidRecoveredForegroundPackage(rec.packageName)) continue
                    val hasNet = rec.wifiRxBytes != null || rec.wifiTxBytes != null ||
                        rec.mobileRxBytes != null || rec.mobileTxBytes != null
                    if (hasNet) {
                        if (rec.totalForegroundMs > 0L || rec.sessionCount > 0 || rec.attributedMah != null || rec.attributedEnergyJ != null) {
                            invalidRowsToZero.add(
                                rec.copy(
                                    totalForegroundMs = 0L,
                                    onBatteryForegroundMs = 0L,
                                    chargingForegroundMs = 0L,
                                    sessionCount = 0,
                                    launchCount = 0,
                                    attributedMah = null,
                                    attributedEnergyJ = null,
                                    updatedAtMs = System.currentTimeMillis()
                                )
                            )
                            scrubbedRecDates.add(rec.localDate)
                            affectedDates.add(rec.localDate)
                            repairedHours++
                        }
                    } else if (rec.id != 0L) {
                        invalidIdsToDelete.add(rec.id)
                        scrubbedRecDates.add(rec.localDate)
                        affectedDates.add(rec.localDate)
                        repairedHours++
                    }
                }
                if (invalidIdsToDelete.isNotEmpty()) {
                    invalidIdsToDelete.chunked(500).forEach { chunk ->
                        recDao.deleteRecoveredHourlyAppsByIds(chunk)
                    }
                }
                if (invalidRowsToZero.isNotEmpty()) {
                    recDao.upsertRecoveredHourlyApps(invalidRowsToZero)
                }
                for (date in scrubbedRecDates) {
                    ScreenTimeRecoveryEngine.rebuildRecoveredDailyForDate(
                        date = date,
                        recDao = recDao,
                        usageDao = usageDao,
                        sawDeviceScreenEvents = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P,
                        nowMs = System.currentTimeMillis()
                    )
                }

                for (date in affectedDates) {
                    rebuildDailyAggregateForDate(date, usageDao, batteryDao, usbDao)
                }
            }

            if (repairedHours > 0) {
                db.monitoringEventDao().insert(
                    MonitoringEventEntity(
                        timestamp = System.currentTimeMillis(),
                        category = "INTEGRITY",
                        status = "OK",
                        message = "Repaired $repairedHours corrupted hourly bucket(s) across ${affectedDates.size} day(s)."
                    )
                )
                onMeasuredDataChanged?.invoke("integrity_repair")
            }
            repairedHours
        }
    }

    /**
     * Reconciles and shrinks existing unsealed recovered rows (`recovered_hourly_*`,
     * `recovered_coverage_*`, and `recovered_daily_screen`) against the current measured
     * hourly aggregates and `measured_coverage_hours` for the given local dates.
     * Never modifies sealed rows (`isSealed = true` or `hourStartEpoch < sealedUntilEpochMs`).
     */
    suspend fun reconcileUnsealedRecoveredForDates(
        dates: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): Int = withContext(Dispatchers.IO) {
        if (dates.isEmpty()) return@withContext 0
        aggregationMutex.withLock {
            val sealedUntilMs = settingsStore.getCurrent().sealedUntilEpochMs
            val sealedDateBoundary = if (sealedUntilMs > 0L) {
                TimeAndFormatUtils.formatLocalDate(sealedUntilMs)
            } else null
            val targetDates = dates.filter { sealedDateBoundary == null || it >= sealedDateBoundary }.sorted()
            if (targetDates.isEmpty()) return@withLock 0

            var touchedCount = 0
            db.withTransaction {
                val usageDao = db.usageDao()
                val recDao = db.recoveredScreenDao()
                val affectedHours = mutableSetOf<Long>()
                for (date in targetDates) {
                    val startMs = TimeAndFormatUtils.parseLocalDateStartMs(date)
                    val endMs = TimeAndFormatUtils.parseLocalDateEndMs(date)
                    val startHour = TimeAndFormatUtils.startOfLocalHour(startMs)
                    val endHour = TimeAndFormatUtils.startOfLocalHour(endMs)
                    recDao.getRecoveredHourlyAppsInEpochRangeSync(startHour, endHour)
                        .filter { !it.isSealed && (sealedUntilMs <= 0L || it.hourStartEpoch >= sealedUntilMs) }
                        .forEach { affectedHours.add(it.hourStartEpoch) }
                    recDao.getRecoveredHourlyDeviceInEpochRangeSync(startHour, endHour)
                        .filter { !it.isSealed && (sealedUntilMs <= 0L || it.hourStartEpoch >= sealedUntilMs) }
                        .forEach { affectedHours.add(it.hourStartEpoch) }
                    recDao.getRecoveredCoverageHoursInEpochRange(startHour, endHour)
                        .filter { sealedUntilMs <= 0L || it.hourStartEpoch >= sealedUntilMs }
                        .forEach { affectedHours.add(it.hourStartEpoch) }
                    recDao.getRecoveredAppCoverageInEpochRange(startHour, endHour)
                        .filter { sealedUntilMs <= 0L || it.hourStartEpoch >= sealedUntilMs }
                        .forEach { affectedHours.add(it.hourStartEpoch) }
                }
                if (affectedHours.isNotEmpty()) {
                    touchedCount = affectedHours.size
                    shrinkRecoveredRowsForMeasuredHours(
                        affectedHours = affectedHours,
                        nowMs = nowMs,
                        usageDao = usageDao,
                        sealedUntilMs = sealedUntilMs
                    )
                    val estDao = db.estimationDao()
                    val unsealedDateRows = targetDates.filter { sealedDateBoundary == null || it > sealedDateBoundary }
                    if (unsealedDateRows.isNotEmpty()) {
                        estDao.deleteEstimatedHourlyAppsInRange(unsealedDateRows.first(), unsealedDateRows.last())
                        estDao.deleteEstimatedHourlyDevicesInRange(unsealedDateRows.first(), unsealedDateRows.last())
                        estDao.deleteEstimatedDailyInRange(unsealedDateRows.first(), unsealedDateRows.last())
                    }
                    if (sealedDateBoundary != null && sealedDateBoundary in targetDates) {
                        estDao.deleteUnsealedEstimatedData(sealedUntilMs, sealedDateBoundary)
                    }
                }
            }
            touchedCount
        }
    }

    private suspend fun shrinkRecoveredRowsForMeasuredHours(
        affectedHours: Set<Long>,
        nowMs: Long,
        usageDao: com.example.data.db.UsageDao,
        sealedUntilMs: Long = 0L
    ) {
        val unsealedAffectedHours = if (sealedUntilMs > 0L) {
            affectedHours.filter { it >= sealedUntilMs }.toSet()
        } else affectedHours
        if (unsealedAffectedHours.isEmpty()) return
        val minHour = unsealedAffectedHours.minOrNull() ?: return
        val maxHour = unsealedAffectedHours.maxOrNull() ?: return
        val recDao = db.recoveredScreenDao()
        val existingRecApps = recDao.getRecoveredHourlyAppsInEpochRangeSync(minHour, maxHour)
            .filter { it.hourStartEpoch in unsealedAffectedHours }
        val existingRecDevs = recDao.getRecoveredHourlyDeviceInEpochRangeSync(minHour, maxHour)
            .filter { it.hourStartEpoch in unsealedAffectedHours }
        val existingRecCov = recDao.getRecoveredCoverageHoursInEpochRange(minHour, maxHour)
            .filter { it.hourStartEpoch in unsealedAffectedHours }
        val existingRecAppCov = recDao.getRecoveredAppCoverageInEpochRange(minHour, maxHour)
            .filter { it.hourStartEpoch in unsealedAffectedHours }
        if (existingRecApps.isEmpty() && existingRecDevs.isEmpty() &&
            existingRecCov.isEmpty() && existingRecAppCov.isEmpty()
        ) return

        val measuredApps = usageDao.getHourlyAppAggregatesInEpochRange(minHour, maxHour)
            .filter { it.hourStartEpoch in unsealedAffectedHours }
            .groupBy { it.hourStartEpoch }
            .mapValues { (_, list) -> list.sumOf { it.totalForegroundMs } }
        val measuredDevs = usageDao.getHourlyDeviceAggregatesInEpochRange(minHour, maxHour)
            .filter { it.hourStartEpoch in unsealedAffectedHours }
        val measuredDevOn = measuredDevs.associate { it.hourStartEpoch to it.screenOnMs }
        val measuredDevOff = measuredDevs.associate { it.hourStartEpoch to it.screenOffMs }

        val measuredCovMap = recDao.getCoverageHoursInEpochRange(minHour, maxHour)
            .filter { it.hourStartEpoch in unsealedAffectedHours }
            .associateBy { it.hourStartEpoch }
        val measuredAppSpansByHour = measuredCovMap.mapValues { (h, cov) ->
            TimeIntervalUtils.decodeRelativeOffsets(h, cov.measuredAppIntervalsCompact)
        }
        val measuredScreenOnSpansByHour = measuredCovMap.mapValues { (h, cov) ->
            TimeIntervalUtils.decodeRelativeOffsets(h, cov.measuredScreenIntervalsCompact)
        }
        val existingScreenOnSpans = existingRecCov.associate { row ->
            row.hourStartEpoch to TimeIntervalUtils.decodeRelativeOffsets(row.hourStartEpoch, row.recoveredScreenIntervalsCompact)
        }
        val existingScreenOffSpans = existingRecCov.associate { row ->
            row.hourStartEpoch to TimeIntervalUtils.decodeRelativeOffsets(row.hourStartEpoch, row.recoveredScreenOffIntervalsCompact)
        }
        val existingAppSpans = existingRecAppCov.associate { row ->
            (row.packageName to row.hourStartEpoch) to TimeIntervalUtils.decodeRelativeOffsets(row.hourStartEpoch, row.recoveredIntervalsCompact)
        }

        val emptyFresh = RecoveryComputationOutput(
            hourlyAppRows = emptyList(),
            hourlyDeviceRows = emptyList(),
            touchedHourStarts = emptySet(),
            touchedDates = emptySet(),
            totalRecoveredAppMs = 0L,
            totalRecoveredDeviceScreenOnMs = 0L
        )
        val durationOnlyMeasuredHours = buildSet {
            for (h in (measuredDevOn.keys + measuredCovMap.keys)) {
                val mOn = measuredDevOn[h] ?: 0L
                val cov = measuredCovMap[h]
                val mSpans = measuredScreenOnSpansByHour[h].orEmpty()
                if (mOn > 0L && !ScreenTimeReconciler.hasCompleteMeasuredCoverage(
                        measuredOnMs = mOn,
                        measuredSpans = mSpans,
                        isDurationOnly = cov?.durationOnly == true
                    )
                ) {
                    add(h)
                }
            }
        }
        val reconciled = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = emptyFresh,
            existingApps = existingRecApps,
            existingDevices = existingRecDevs,
            measuredAppHours = measuredApps,
            measuredDeviceScreenOnHours = measuredDevOn,
            measuredDeviceScreenOffHours = measuredDevOff,
            sawDeviceScreenEvents = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P,
            nowMs = nowMs,
            existingAppSpans = existingAppSpans,
            existingScreenOnSpans = existingScreenOnSpans,
            existingScreenOffSpans = existingScreenOffSpans,
            measuredAppSpansByHour = measuredAppSpansByHour,
            measuredScreenOnSpansByHour = measuredScreenOnSpansByHour,
            durationOnlyMeasuredHours = durationOnlyMeasuredHours
        )

        val sealedAppIds = existingRecApps
            .filter { it.isSealed || (sealedUntilMs > 0L && it.hourStartEpoch < sealedUntilMs) }
            .map { it.id }
            .toSet()
        val sealedDevHours = existingRecDevs
            .filter { it.isSealed || (sealedUntilMs > 0L && it.hourStartEpoch < sealedUntilMs) }
            .map { it.hourStartEpoch }
            .toSet()

        val appIdsToDelete = reconciled.appIdsToDelete.filter { it !in sealedAppIds }
        if (appIdsToDelete.isNotEmpty()) {
            appIdsToDelete.chunked(500).forEach { chunk ->
                recDao.deleteRecoveredHourlyAppsByIds(chunk)
            }
        }
        for (h in reconciled.deviceHoursToDelete) {
            if (h !in sealedDevHours) {
                recDao.deleteRecoveredHourlyDeviceForHour(h)
            }
        }
        val appRowsToUpsert = reconciled.appRowsToUpsert.filter { row ->
            existingRecApps.none { it.packageName == row.packageName && it.hourStartEpoch == row.hourStartEpoch && it.isSealed }
        }
        if (appRowsToUpsert.isNotEmpty()) {
            recDao.upsertRecoveredHourlyApps(appRowsToUpsert)
        }
        val devRowsToUpsert = reconciled.deviceRowsToUpsert.filter { it.hourStartEpoch !in sealedDevHours }
        if (devRowsToUpsert.isNotEmpty()) {
            recDao.upsertRecoveredHourlyDevices(devRowsToUpsert)
        }
        val sealedAppKeys = existingRecApps.filter { it.isSealed }.map { it.packageName to it.hourStartEpoch }.toSet()
        val appCovToUpsert = reconciled.appCoverageToUpsert.filter { (it.packageName to it.hourStartEpoch) !in sealedAppKeys }
        if (appCovToUpsert.isNotEmpty()) {
            recDao.upsertRecoveredAppCoverage(appCovToUpsert)
        }
        for ((pkg, h) in reconciled.appCoverageKeysToDelete) {
            if ((pkg to h) !in sealedAppKeys) {
                recDao.deleteRecoveredAppCoverage(pkg, h)
            }
        }
        val devCovToUpsert = reconciled.deviceCoverageToUpsert.filter { it.hourStartEpoch !in sealedDevHours }
        if (devCovToUpsert.isNotEmpty()) {
            recDao.upsertRecoveredCoverageHours(devCovToUpsert)
        }
        for (h in reconciled.deviceCoverageHoursToDelete) {
            if (h !in sealedDevHours) {
                recDao.deleteRecoveredCoverageHour(h)
            }
        }

        val sealedDateBoundary = if (sealedUntilMs > 0L) {
            TimeAndFormatUtils.formatLocalDate(sealedUntilMs)
        } else null
        if (reconciled.touchedDates.isNotEmpty()) {
            for (date in reconciled.touchedDates) {
                if (sealedDateBoundary != null && date < sealedDateBoundary) continue
                ScreenTimeRecoveryEngine.rebuildRecoveredDailyForDate(
                    date = date,
                    recDao = recDao,
                    usageDao = usageDao,
                    sawDeviceScreenEvents = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P,
                    nowMs = nowMs
                )
            }
        }
    }

    private fun enforceHourCap(
        rows: List<HourlyAppAggregateEntity>,
        capMs: Long = ONE_HOUR_MS,
        maxHourMs: Long = ONE_HOUR_MS
    ): List<HourlyAppAggregateEntity> {
        val safeCap = capMs.coerceIn(0L, maxHourMs)
        val total = rows.sumOf { it.totalForegroundMs }
        if (total <= safeCap) return rows
        val scaledMap = ScreenTimeReconciler.scaleAppsDownToScreenOn(
            rows.associate { it.packageName to it.totalForegroundMs },
            safeCap
        ).appDurationsMs
        val scale = ScreenTimeReconciler.proportionalCapFactor(total, safeCap)
        return rows.map { row ->
            val newFg = (scaledMap[row.packageName] ?: 0L).coerceIn(0L, safeCap)
            val newOnBat = (row.onBatteryForegroundMs * scale).roundToLong().coerceIn(0L, newFg)
            val newChg = (row.chargingForegroundMs * scale).roundToLong().coerceIn(0L, newFg - newOnBat)
            val newEnergy = row.attributedEnergyJ?.times(scale)
            val newMah = sanitizeMahAgainstEnergy(row.attributedMah?.times(scale), newEnergy)
            row.copy(
                totalForegroundMs = newFg,
                onBatteryForegroundMs = newOnBat,
                chargingForegroundMs = newChg,
                attributedMah = newMah,
                attributedEnergyJ = newEnergy
            )
        }
    }

    suspend fun rebuildDailyAggregateForDate(
        localDate: String,
        usageDao: com.example.data.db.UsageDao = db.usageDao(),
        batteryDao: com.example.data.db.BatteryDao = db.batteryDao(),
        usbDao: com.example.data.db.UsbAndPowerDao = db.usbAndPowerDao()
    ) {
        val parts = localDate.split("-")
        if (parts.size != 3) return
        val year = parts[0].toIntOrNull() ?: return
        val month = parts[1].toIntOrNull() ?: return
        val day = parts[2].toIntOrNull() ?: return

        val sealedUntilMs = settingsStore.getCurrent().sealedUntilEpochMs
        val sealedDateBoundary = if (sealedUntilMs > 0L) TimeAndFormatUtils.formatLocalDate(sealedUntilMs) else null
        if (sealedDateBoundary != null && localDate < sealedDateBoundary) {
            return
        }

        val appRows = usageDao.getHourlyAppAggregatesForDate(localDate)
        val devRows = usageDao.getHourlyDeviceAggregatesForDateSync(localDate)

        // Never overwrite or delete a date whose existing hourly rows are completely sealed.
        val hasAnySealed = appRows.any { it.isSealed } || devRows.any { it.isSealed }
        val hasAnyUnsealed = appRows.any { !it.isSealed } || devRows.any { !it.isSealed }
        if (hasAnySealed && !hasAnyUnsealed) {
            return
        }

        val dayLen = ScreenTimeReconciler.dayLengthMs(localDate)
        // Invariant I3: Screen-on is the single source of truth; apps NEVER raise screen-on.
        val screenOnMs = devRows.sumOf { it.screenOnMs.coerceIn(0L, ScreenTimeReconciler.hourLengthMs(it.hourStartEpoch)) }
            .coerceIn(0L, dayLen)
        val screenOffMs = devRows.sumOf { it.screenOffMs.coerceAtLeast(0L) }
            .coerceIn(0L, (dayLen - screenOnMs).coerceAtLeast(0L))
        // Per-hour clip apps down to that hour's screenOn when screenOn > 0
        val appsByHour = appRows.groupBy { it.hourStartEpoch }
        val devOnByHour = devRows.associate { it.hourStartEpoch to it.screenOnMs.coerceIn(0L, ScreenTimeReconciler.hourLengthMs(it.hourStartEpoch)) }
        val combinedFgMs = appsByHour.entries.sumOf { (hEpoch, hApps) ->
            val hourRawSum = hApps.sumOf { it.totalForegroundMs.coerceAtLeast(0L) }
            val hourCap = devOnByHour[hEpoch] ?: 0L
            if (hourCap > 0L) minOf(hourRawSum, hourCap) else minOf(hourRawSum, ScreenTimeReconciler.hourLengthMs(hEpoch))
        }.coerceIn(0L, screenOnMs)
        val appsUsed = appRows.map { it.packageName }.distinct().size
        val totalSessions = appRows.sumOf { it.sessionCount }

        val appMah = sumNullableDoubles(appRows.map { it.attributedMah })
        val screenOffMah = sumNullableDoubles(devRows.map { it.screenOffDischargeMah })
        val wholeMah = sumNullableDoubles(devRows.map { it.wholeDeviceDischargeMah })
            ?: addNullableDouble(appMah, screenOffMah)
        val unallocatedMah = if (wholeMah != null) {
            (wholeMah - (appMah ?: 0.0) - (screenOffMah ?: 0.0)).coerceAtLeast(0.0)
        } else null
        val totalEnergy = sumNullableDoubles(devRows.map { it.totalEnergyJ })
            ?: sumNullableDoubles(appRows.map { it.attributedEnergyJ })

        val netRollup = reconcileDailyNetworkRollup(devRows, appRows)
        val wifiRx = netRollup.wifiRxBytes
        val wifiTx = netRollup.wifiTxBytes
        val mobileRx = netRollup.mobileRxBytes
        val mobileTx = netRollup.mobileTxBytes

        val chargingCount = batteryDao.countChargingSessionsForDate(localDate)
        val usbCount = usbDao.countUsbConnectionsForDate(localDate)

        if (appRows.isEmpty() && devRows.isEmpty() && chargingCount == 0 && usbCount == 0) {
            usageDao.deleteDailyAggregatesInRange(localDate, localDate)
            return
        }

        usageDao.upsertDailyAggregate(
            DailyAggregateEntity(
                localDate = localDate,
                year = year,
                month = month,
                dayOfMonth = day,
                screenOnMs = screenOnMs,
                screenOffMs = screenOffMs,
                combinedAppForegroundMs = combinedFgMs,
                appsUsedCount = appsUsed,
                totalSessions = totalSessions,
                wholeDeviceDischargeMah = wholeMah,
                appAttributedMah = appMah,
                screenOffDischargeMah = screenOffMah,
                unallocatedMah = unallocatedMah,
                totalEnergyJ = totalEnergy,
                chargingSessionsCount = chargingCount,
                wifiRxBytes = wifiRx,
                wifiTxBytes = wifiTx,
                mobileRxBytes = mobileRx,
                mobileTxBytes = mobileTx,
                usbConnectionsCount = usbCount
            )
        )
    }

    /**
     * Flushes retained non-recovered raw foreground and screen intervals strictly before [cutoffMs]
     * into `measured_coverage_hours` without deleting raw rows.
     */
    suspend fun flushCoverageLedgerBefore(
        cutoffMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        aggregationMutex.withLock {
            db.withTransaction {
                flushCoverageLedgerBeforeLocked(cutoffMs, nowMs)
            }
        }
    }

    private suspend fun flushCoverageLedgerBeforeLocked(cutoffMs: Long, nowMs: Long) {
        val ledgerDao = db.recoveredScreenDao()
        val expiringFg = db.usageDao().getExpiringRawForegroundSessions(cutoffMs)
        val expiringScr = db.usageDao().getExpiringRawScreenSessions(cutoffMs)
        val appSpansByHour = mutableMapOf<Long, Pair<String, MutableList<TimeSpan>>>()
        for (s in expiringFg) {
            for (slice in TimeAndFormatUtils.splitAcrossLocalHours(s.startTime, s.endTime)) {
                appSpansByHour.getOrPut(slice.hourStartEpoch) {
                    slice.localDate to mutableListOf()
                }.second.add(TimeSpan(slice.startMs, slice.endMs))
            }
        }
        val scrSpansByHour = mutableMapOf<Long, Pair<String, MutableList<TimeSpan>>>()
        for (s in expiringScr) {
            for (slice in TimeAndFormatUtils.splitAcrossLocalHours(s.startTime, s.endTime)) {
                scrSpansByHour.getOrPut(slice.hourStartEpoch) {
                    slice.localDate to mutableListOf()
                }.second.add(TimeSpan(slice.startMs, slice.endMs))
            }
        }
        for (hourStart in (appSpansByHour.keys + scrSpansByHour.keys)) {
            val ae = appSpansByHour[hourStart]
            val se = scrSpansByHour[hourStart]
            val dateStr = ae?.first ?: se?.first ?: continue
            ledgerDao.mergeMeasuredCoverage(
                hourStartEpoch = hourStart,
                localDate = dateStr,
                newAppSpans = ae?.second.orEmpty(),
                newScreenOnSpans = se?.second.orEmpty(),
                updatedAtMs = nowMs
            )
        }
    }

    /**
     * Advances the monotonic seal watermark to `startOfLocalDay(nowMs - 10 days)` ONLY after,
     * in strict order:
     * 1. (first-ever seal only) `sanitizeCorruptedHourlyAggregates()` once
     * 2. `runAggregation()`
     * 3. screen-time recovery for the window
     * 4. coverage-ledger flush before the target seal timestamp
     * 5. estimation recalculation
     *
     * Never moves backward. Returns true if the watermark actually advanced.
     */
    suspend fun tryAdvanceSealWatermark(
        nowMs: Long = System.currentTimeMillis(),
        runRecovery: (suspend () -> Boolean)? = null,
        runEstimation: (suspend () -> Boolean)? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val target = TimeAndFormatUtils.startOfLocalDay(nowMs - RAW_SESSION_RETENTION_MS)
        val settings = settingsStore.getCurrent()
        if (target <= settings.sealedUntilEpochMs) return@withContext false

        val ranInitialSanitize = if (!settings.sealInitialSanitizeDone) {
            sanitizeCorruptedHourlyAggregates()
            true
        } else {
            false
        }

        runAggregation()
        val recoveryOk = if (runRecovery != null) runRecovery.invoke() else true
        if (!recoveryOk) {
            db.monitoringEventDao().insert(
                MonitoringEventEntity(
                    timestamp = nowMs,
                    category = "SEAL",
                    status = "DEFERRED",
                    message = "Deferred seal watermark advancement to ${TimeAndFormatUtils.formatLocalDate(target)}: recovery did not complete cleanly."
                )
            )
            return@withContext false
        }

        flushCoverageLedgerBefore(target, nowMs)

        val estimationOk = if (runEstimation != null) runEstimation.invoke() else true
        if (!estimationOk) {
            db.monitoringEventDao().insert(
                MonitoringEventEntity(
                    timestamp = nowMs,
                    category = "SEAL",
                    status = "DEFERRED",
                    message = "Deferred seal watermark advancement to ${TimeAndFormatUtils.formatLocalDate(target)}: estimation failed."
                )
            )
            return@withContext false
        }

        val sealResult = sealAggregatedDataOlderThanTenDays(
            nowMs = nowMs,
            targetOverrideMs = target,
            markInitialSanitizeDone = ranInitialSanitize
        )
        sealResult.watermarkAdvanced
    }

    /**
     * Reads current sealing watermark and sealed/overdue row counts from the database.
     */
    suspend fun getSealStatus(
        nowMs: Long = System.currentTimeMillis()
    ): SealStatusSnapshot = withContext(Dispatchers.IO) {
        val tenDayCutoffMs = TimeAndFormatUtils.startOfLocalDay(nowMs - RAW_SESSION_RETENTION_MS)
        val sealedUntilMs = settingsStore.getCurrent().sealedUntilEpochMs
        val uDao = db.usageDao()
        SealStatusSnapshot(
            sealedUntilEpochMs = sealedUntilMs,
            sealedCutoffDate = if (sealedUntilMs > 0L) TimeAndFormatUtils.formatLocalDate(sealedUntilMs) else null,
            sealedAppRows = uDao.countSealedHourlyApps(),
            sealedDeviceRows = uDao.countSealedHourlyDevices(),
            unsealedOverTenDaysAppRows = uDao.countUnsealedHourlyAppsBefore(tenDayCutoffMs),
            unsealedOverTenDaysDeviceRows = uDao.countUnsealedHourlyDevicesBefore(tenDayCutoffMs),
            earliestSealedDate = uDao.minSealedDeviceDate(),
            latestSealedDate = uDao.maxSealedDeviceDate()
        )
    }

    /**
     * Unconditionally stamps `isSealed = 1` on all unified hourly app and device aggregate rows
     * (both Measured M and Recovered H) strictly older than 10 days
     * (`hourStartEpoch < startOfLocalDay(nowMs - 10 days)`), and monotonically advances the
     * persistent `sealedUntilEpochMs` watermark.
     *
     * Sealed rows cannot be modified, deleted, repaired, or recalculated afterward.
     */
    suspend fun sealAggregatedDataOlderThanTenDays(
        nowMs: Long = System.currentTimeMillis(),
        targetOverrideMs: Long? = null,
        markInitialSanitizeDone: Boolean = false
    ): SealResult = withContext(Dispatchers.IO) {
        val cutoffMs = targetOverrideMs ?: TimeAndFormatUtils.startOfLocalDay(nowMs - RAW_SESSION_RETENTION_MS)
        val cutoffDate = TimeAndFormatUtils.formatLocalDate(cutoffMs)
        var newlySealedApps = 0
        var newlySealedDevs = 0
        var advanced = false

        aggregationMutex.withLock {
            db.withTransaction {
                val uDao = db.usageDao()
                newlySealedApps = uDao.sealMeasuredHourlyAppsBefore(cutoffMs, nowMs)
                newlySealedDevs = uDao.sealMeasuredHourlyDevicesBefore(cutoffMs, nowMs)
            }
            advanced = settingsStore.advanceSealedUntil(
                newEpochMs = cutoffMs,
                markInitialSanitizeDone = markInitialSanitizeDone
            )
            if (advanced || newlySealedApps > 0 || newlySealedDevs > 0) {
                db.monitoringEventDao().insert(
                    MonitoringEventEntity(
                        timestamp = nowMs,
                        category = "SEAL",
                        status = "OK",
                        message = "Sealed history older than 10 days (< $cutoffDate): locked $newlySealedApps app row(s) and $newlySealedDevs device row(s)."
                    )
                )
            }
        }

        SealResult(
            cutoffMs = cutoffMs,
            cutoffDate = cutoffDate,
            newlySealedAppRows = newlySealedApps,
            newlySealedDeviceRows = newlySealedDevs,
            watermarkAdvanced = advanced
        )
    }

    /**
     * Safely deletes expired temporary raw rows ONLY after aggregation and coverage-ledger flush:
     * - Raw foreground & screen sessions: retained 10 days (`RAW_SESSION_RETENTION_MS`)
     * - Raw battery samples: retained 10 days (`RAW_BATTERY_SAMPLE_RETENTION_MS`)
     * When [maxSessionCutoffMs] is supplied (e.g., sealing was deferred), raw session deletion is
     * clamped so unsealed expiring sessions are never removed before recovery/estimation succeed.
     * Never deletes permanent hourly/daily aggregates, battery sessions, or USB/charging history.
     */
    suspend fun runSafe24HourCleanup(
        nowMs: Long = System.currentTimeMillis(),
        maxSessionCutoffMs: Long? = null
    ): Int = withContext(Dispatchers.IO) {
        // Always aggregate pending raw records first before considering cleanup
        runAggregation()

        val rawRetentionCutoff = nowMs - RAW_SESSION_RETENTION_MS
        val sessionCutoff = if (maxSessionCutoffMs != null) {
            minOf(rawRetentionCutoff, maxSessionCutoffMs.coerceAtLeast(0L))
        } else {
            rawRetentionCutoff
        }
        val batterySampleCutoff = nowMs - RAW_BATTERY_SAMPLE_RETENTION_MS
        var deletedTotal = 0
        aggregationMutex.withLock {
            db.withTransaction {
                // Flush measured coverage ledger for any expiring raw rows BEFORE deletion
                // so gap-only recovery never treats previously measured launcher/app time as missing.
                if (sessionCutoff > 0L) {
                    flushCoverageLedgerBeforeLocked(sessionCutoff, nowMs)
                    deletedTotal += db.usageDao().deleteExpiredRawForegroundSessions(sessionCutoff)
                    deletedTotal += db.usageDao().deleteExpiredRawScreenSessions(sessionCutoff)
                }
                deletedTotal += db.batteryDao().deleteExpiredRawBatterySamples(batterySampleCutoff)
            }
        }

        settingsStore.update {
            it.copy(
                lastCleanupEpochMs = nowMs,
                lastCleanupDeletedRows = deletedTotal
            )
        }
        if (deletedTotal > 0) {
            db.monitoringEventDao().insert(
                MonitoringEventEntity(
                    timestamp = nowMs,
                    category = "CLEANUP",
                    status = "OK",
                    message = "Cleaned up $deletedTotal expired temporary raw rows (>10d sessions, >10d battery samples). Permanent summaries preserved."
                )
            )
        }
        deletedTotal
    }

    private fun addNullableDouble(a: Double?, b: Double?): Double? = when {
        a == null && b == null -> null
        a == null -> b
        b == null -> a
        else -> a + b
    }

    private fun sumNullableDoubles(values: List<Double?>): Double? {
        val nonNull = values.filterNotNull()
        return if (nonNull.isEmpty()) null else nonNull.sum()
    }

    private fun sumNullableLongs(values: List<Long?>): Long? {
        val nonNull = values.filterNotNull()
        return if (nonNull.isEmpty()) null else nonNull.sum()
    }

    private fun reconcileWholeDeviceDischarge(
        existingWhole: Double?,
        screenOnMah: Double?,
        screenOffMah: Double?
    ): Double? {
        val sumParts = addNullableDouble(screenOnMah, screenOffMah)
        return when {
            existingWhole == null -> sumParts
            sumParts == null -> existingWhole
            else -> max(existingWhole, sumParts)
        }
    }
}
