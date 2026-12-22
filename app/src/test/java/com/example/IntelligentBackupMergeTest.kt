package com.example

import com.example.data.db.BatteryHealthRecordEntity
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.MonitoringIntervalAppUsageEntity
import com.example.data.db.MonitoringSampleEntity
import com.example.data.db.MonitoringSessionAppUsageEntity
import com.example.data.db.MonitoringSessionEntity
import com.example.data.db.PowerSources
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.SessionTypes
import com.example.domain.BackupDataset
import com.example.domain.BatteryMathEngine
import com.example.domain.IntelligentBackupMergeEngine
import com.example.domain.TimeAndFormatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntelligentBackupMergeTest {

    private val baseEpoch = 1_765_706_400_000L // 2025-12-14 10:00:00 UTC-ish fixed aligned timestamp
    private val hourMs = 3_600_000L

    private fun makeBatterySession(
        id: Long,
        start: Long,
        end: Long,
        initPct: Int = 80,
        finalPct: Int = 70,
        compressed: String = ""
    ): BatterySessionEntity {
        val localDate = TimeAndFormatUtils.formatLocalDate(start)
        return BatterySessionEntity(
            id = id,
            sessionType = SessionTypes.DISCHARGING,
            startTime = start,
            endTime = end,
            localDate = localDate,
            initialPct = initPct,
            finalPct = finalPct,
            initialChargeMah = 4000.0,
            finalChargeMah = 3500.0,
            deltaMah = 500.0,
            durationMs = end - start,
            activeDurationMs = end - start,
            screenOnMs = end - start,
            screenOffMs = 0L,
            screenOnMah = null,
            screenOffMah = null,
            screenOnEnergyJ = null,
            screenOffEnergyJ = null,
            powerSource = PowerSources.BATTERY,
            avgCurrentMa = 500.0,
            avgPowerW = 2.0,
            minPowerW = 1.8,
            maxPowerW = 2.2,
            screenOnMinPowerW = 1.8,
            screenOnAvgPowerW = 2.0,
            screenOnMaxPowerW = 2.2,
            screenOffMinPowerW = null,
            screenOffAvgPowerW = null,
            screenOffMaxPowerW = null,
            totalEnergyJ = ((end - start) / 1000.0) * 2.0,
            avgTempC = 32.0,
            sampleCount = 10,
            compressedProfileJson = compressed,
            isFinalized = true
        )
    }

    private fun makeSamples(
        sessionId: Long,
        start: Long,
        end: Long,
        stepMs: Long = 300_000L, // every 5 min
        includeChargeCounter: Boolean = true
    ): List<RawBatterySampleEntity> {
        val out = mutableListOf<RawBatterySampleEntity>()
        var ts = start
        var idx = 0
        while (ts <= end) {
            out.add(
                RawBatterySampleEntity(
                    id = idx.toLong() + 1L,
                    sessionId = sessionId,
                    timestamp = ts,
                    levelPct = (90 - idx).coerceIn(5, 100),
                    chargeCounterUah = if (includeChargeCounter) 4_000_000L - idx * 40_000L else null,
                    currentMicroAmps = -500_000L,
                    voltageMv = 4000,
                    powerWatts = 2.0,
                    tempTenthsC = 320,
                    isCharging = false,
                    powerSource = PowerSources.BATTERY,
                    isScreenOn = true,
                    foregroundPackage = "com.example.app"
                )
            )
            idx++
            ts += stepMs
        }
        return out
    }

    @Test
    fun scenarioA_missingMiddleTimeline_insertsWithoutReplacingExisting() {
        val t10 = baseEpoch
        val t11 = t10 + hourMs
        val t13 = t10 + 3 * hourMs
        val t14 = t10 + 4 * hourMs

        val existing = BackupDataset(
            batterySessions = listOf(
                makeBatterySession(1L, t10, t11, 90, 85),
                makeBatterySession(2L, t13, t14, 75, 70)
            ),
            rawScreenSessions = listOf(
                RawScreenSessionEntity(
                    id = 1L,
                    type = SessionTypes.SCREEN_ON,
                    startTime = t10,
                    endTime = t11,
                    localDate = TimeAndFormatUtils.formatLocalDate(t10),
                    startChargeUah = null, endChargeUah = null, startLevelPct = 90, endLevelPct = 85,
                    deviceDischargeMah = 200.0, deviceEnergyJ = 2800.0
                ),
                RawScreenSessionEntity(
                    id = 2L,
                    type = SessionTypes.SCREEN_ON,
                    startTime = t13,
                    endTime = t14,
                    localDate = TimeAndFormatUtils.formatLocalDate(t13),
                    startChargeUah = null, endChargeUah = null, startLevelPct = 75, endLevelPct = 70,
                    deviceDischargeMah = 200.0, deviceEnergyJ = 2800.0
                )
            )
        )

        val backupSamples = makeSamples(99L, t11, t13)
        val backup = BackupDataset(
            batterySessions = listOf(makeBatterySession(99L, t11, t13, 85, 75)),
            rawBatterySamples = backupSamples,
            rawScreenSessions = listOf(
                RawScreenSessionEntity(
                    id = 50L,
                    type = SessionTypes.SCREEN_ON,
                    startTime = t11,
                    endTime = t13,
                    localDate = TimeAndFormatUtils.formatLocalDate(t11),
                    startChargeUah = null, endChargeUah = null, startLevelPct = 85, endLevelPct = 75,
                    deviceDischargeMah = 400.0, deviceEnergyJ = 5600.0
                )
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, backup)
        assertEquals(1, plan.batterySessionImports.size)
        assertEquals(0, plan.preview.splitIntervalsToImport)
        assertEquals(0, plan.preview.conflictingRecordsDetected)
        assertEquals(t11, plan.batterySessionImports.first().session.startTime)
        assertEquals(t13, plan.batterySessionImports.first().session.endTime)
        assertEquals(backupSamples.size, plan.batterySessionImports.first().samples.size)
        assertEquals(1, plan.rawScreenToInsert.size)
        assertEquals(existing.totalRecordCount(), plan.preview.existingRecordsToPreserve)
    }

    @Test
    fun scenarioB_partialOverlap_preservesExistingAndSplitsNonOverlappingWithoutFabrication() {
        val t10 = baseEpoch
        val t11 = t10 + hourMs
        val t12 = t10 + 2 * hourMs
        val t13 = t10 + 3 * hourMs

        val existing = BackupDataset(
            batterySessions = listOf(makeBatterySession(1L, t10, t12, 95, 85)),
            rawScreenSessions = listOf(
                RawScreenSessionEntity(
                    id = 1L,
                    type = SessionTypes.SCREEN_ON,
                    startTime = t10,
                    endTime = t12,
                    localDate = TimeAndFormatUtils.formatLocalDate(t10),
                    startChargeUah = null, endChargeUah = null, startLevelPct = 95, endLevelPct = 85,
                    deviceDischargeMah = 450.0, deviceEnergyJ = 6000.0
                )
            ),
            rawForegroundSessions = listOf(
                RawForegroundSessionEntity(
                    id = 1L,
                    packageName = "com.existing.app",
                    startTime = t10,
                    endTime = t12,
                    localDate = TimeAndFormatUtils.formatLocalDate(t10),
                    hourStartEpoch = TimeAndFormatUtils.startOfLocalHour(t10),
                    onBatteryDurationMs = 2 * hourMs,
                    chargingDurationMs = 0L,
                    attributedMah = 400.0,
                    attributedEnergyJ = 5600.0,
                    sampleCount = 60
                )
            )
        )

        // Backup spans 11:00..13:00 (overlaps 11:00..12:00, missing portion is 12:00..13:00)
        val backupSamples = makeSamples(77L, t11, t13, stepMs = 300_000L, includeChargeCounter = false)
        val backup = BackupDataset(
            batterySessions = listOf(makeBatterySession(77L, t11, t13, 90, 80)),
            rawBatterySamples = backupSamples,
            rawScreenSessions = listOf(
                RawScreenSessionEntity(
                    id = 10L,
                    type = SessionTypes.SCREEN_ON,
                    startTime = t11,
                    endTime = t13,
                    localDate = TimeAndFormatUtils.formatLocalDate(t11),
                    startChargeUah = 3_600_000L, endChargeUah = 3_200_000L,
                    startLevelPct = 90, endLevelPct = 80,
                    deviceDischargeMah = 400.0, deviceEnergyJ = 5400.0
                )
            ),
            rawForegroundSessions = listOf(
                RawForegroundSessionEntity(
                    id = 20L,
                    packageName = "com.backup.app",
                    startTime = t11,
                    endTime = t13,
                    localDate = TimeAndFormatUtils.formatLocalDate(t11),
                    hourStartEpoch = TimeAndFormatUtils.startOfLocalHour(t11),
                    onBatteryDurationMs = 2 * hourMs,
                    chargingDurationMs = 0L,
                    attributedMah = 300.0,
                    attributedEnergyJ = 4200.0,
                    sampleCount = 40
                )
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, backup)
        // Battery session split cleanly at 12:00..13:00
        assertEquals(1, plan.batterySessionImports.size)
        val splitBat = plan.batterySessionImports.first()
        assertEquals(t12, splitBat.session.startTime)
        assertEquals(t13, splitBat.session.endTime)
        assertTrue(splitBat.samples.all { it.timestamp in t12..t13 })
        // ChargeCounter absent on raw samples -> deltaMah MUST stay null (never fabricated!)
        assertNull(splitBat.session.deltaMah)
        assertNotNull(splitBat.session.avgPowerW)

        // Screen session split at 12:00..13:00 without fabricating split boundary discharge mAh
        assertEquals(1, plan.rawScreenToInsert.size)
        assertEquals(t12, plan.rawScreenToInsert.first().startTime)
        assertEquals(t13, plan.rawScreenToInsert.first().endTime)
        assertNull(plan.rawScreenToInsert.first().deviceDischargeMah)
        assertEquals(MeasurementQuality.PARTIAL, plan.rawScreenToInsert.first().quality)

        // Foreground app session split proportionally at 12:00..13:00 (50% of 2h = 1h, 150 mAh)
        assertEquals(1, plan.rawForegroundToInsert.size)
        val splitFg = plan.rawForegroundToInsert.first()
        assertEquals(t12, splitFg.startTime)
        assertEquals(t13, splitFg.endTime)
        assertEquals(hourMs, splitFg.onBatteryDurationMs)
        assertEquals(150.0, splitFg.attributedMah!!, 0.5)
        assertEquals(3, plan.preview.splitIntervalsToImport)
    }

    @Test
    fun scenarioB_insufficientSamplesInMissingSlice_doesNotFabricateAndReportsConflict() {
        val t10 = baseEpoch
        val t11 = t10 + hourMs
        val t12 = t10 + 2 * hourMs
        val t13 = t10 + 3 * hourMs

        val existing = BackupDataset(
            batterySessions = listOf(makeBatterySession(1L, t10, t12))
        )
        // Backup covers 11:00..13:00 with NO raw samples and NO compressed profile points
        val backup = BackupDataset(
            batterySessions = listOf(makeBatterySession(2L, t11, t13, compressed = ""))
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, backup)
        assertEquals(0, plan.batterySessionImports.size)
        assertEquals(1, plan.preview.conflictingRecordsDetected)
    }

    @Test
    fun scenarioB_compressedProfileFallback_splitsReliablyWithoutRawSamples() {
        val t10 = baseEpoch
        val t11 = t10 + hourMs
        val t12 = t10 + 2 * hourMs
        val t13 = t10 + 3 * hourMs

        val rawSamplesForCompress = makeSamples(55L, t11, t13, stepMs = 300_000L)
        val compressed = BatteryMathEngine.compressSessionProfile(rawSamplesForCompress)

        val existing = BackupDataset(
            batterySessions = listOf(makeBatterySession(1L, t10, t12))
        )
        val backup = BackupDataset(
            batterySessions = listOf(makeBatterySession(55L, t11, t13, compressed = compressed))
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, backup)
        assertEquals(1, plan.batterySessionImports.size)
        assertEquals(t12, plan.batterySessionImports.first().session.startTime)
        assertEquals(t13, plan.batterySessionImports.first().session.endTime)
        assertEquals(1, plan.preview.splitIntervalsToImport)
    }

    @Test
    fun scenarioC_and_repeatedIdempotentRestores_zeroDuplicates() {
        val t10 = baseEpoch
        val t12 = t10 + 2 * hourMs
        val t15 = t10 + 5 * hourMs
        val t17 = t10 + 7 * hourMs

        val existing = BackupDataset(
            batterySessions = listOf(makeBatterySession(1L, t10, t12)),
            dailyAggregates = listOf(
                DailyAggregateEntity(
                    localDate = "2025-12-10",
                    year = 2025, month = 12, dayOfMonth = 10,
                    screenOnMs = 3_600_000L, screenOffMs = 7_200_000L,
                    combinedAppForegroundMs = 3_500_000L, appsUsedCount = 5, totalSessions = 8,
                    wholeDeviceDischargeMah = 400.0, appAttributedMah = 320.0,
                    screenOffDischargeMah = 80.0, unallocatedMah = 0.0,
                    totalEnergyJ = 5000.0, chargingSessionsCount = 1,
                    wifiRxBytes = 1024L, wifiTxBytes = 512L, mobileRxBytes = null, mobileTxBytes = null,
                    usbConnectionsCount = 0
                )
            )
        )

        val backup = BackupDataset(
            batterySessions = listOf(
                makeBatterySession(1L, t10, t12), // exact duplicate of existing
                makeBatterySession(2L, t15, t17)  // disjoint Scenario C
            ),
            dailyAggregates = listOf(
                existing.dailyAggregates.first(), // duplicate
                existing.dailyAggregates.first().copy(localDate = "2025-12-11", dayOfMonth = 11)
            )
        )

        val firstPlan = IntelligentBackupMergeEngine.planMerge(existing, backup)
        assertEquals(1, firstPlan.batterySessionImports.size)
        assertEquals(1, firstPlan.dailyToInsert.size)
        assertEquals(2, firstPlan.preview.duplicateRecordsToSkip)

        // Simulate merged DB state and apply the exact same backup a second time -> idempotent!
        val mergedAfterFirst = existing.copy(
            batterySessions = existing.batterySessions + firstPlan.batterySessionImports.map { it.session.copy(id = 10L) },
            dailyAggregates = existing.dailyAggregates + firstPlan.dailyToInsert
        )
        val secondPlan = IntelligentBackupMergeEngine.planMerge(mergedAfterFirst, backup)
        assertEquals(0, secondPlan.preview.newRecordsToImport)
        assertEquals(0, secondPlan.preview.conflictingRecordsDetected)
        assertEquals(4, secondPlan.preview.duplicateRecordsToSkip)
    }

    @Test
    fun validation_invalidRecordsAreRejectedAndCountedSafely() {
        val invalidBackup = BackupDataset(
            batterySessions = listOf(
                makeBatterySession(1L, baseEpoch + 1000L, baseEpoch, initPct = 80, finalPct = 70), // end < start
                makeBatterySession(2L, baseEpoch, baseEpoch + 60_000L, initPct = 150, finalPct = 70) // pct > 100
            ),
            hourlyDeviceAggregates = listOf(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = -10L,
                    localDate = "bad-date",
                    year = 2025, month = 12, dayOfMonth = 14, hourOfDay = 25,
                    screenOnMs = 0L, screenOffMs = 0L,
                    wholeDeviceDischargeMah = null, screenOnDischargeMah = null,
                    screenOffDischargeMah = null, appAttributedMah = null,
                    unallocatedMah = null, reconciliationAdjustmentMah = null,
                    totalEnergyJ = null, screenOffEnergyJ = null,
                    wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
                )
            ),
            batteryHealthRecords = listOf(
                BatteryHealthRecordEntity(
                    id = 1L,
                    sessionId = 999L, // orphan missing session
                    sessionType = SessionTypes.DISCHARGING,
                    timestamp = baseEpoch,
                    deltaMah = 500.0,
                    deltaPct = 20,
                    estimatedCapacityMah = 2500.0,
                    quality = MeasurementQuality.MEASURED
                )
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(BackupDataset(), invalidBackup)
        assertEquals(0, plan.preview.newRecordsToImport)
        assertEquals(4, plan.preview.invalidOrUnsupportedRecords)
    }

    @Test
    fun networkMonitoringSessionsSamplesAndAppUsage_mergeIdempotentlyAndFilterOneSecondRows() {
        val sessExisting = MonitoringSessionEntity(
            sessionId = "net_ex",
            startTimeMs = baseEpoch,
            endTimeMs = baseEpoch + 60_000L,
            status = "FINALIZED",
            monitoringMode = "KEEP_ON",
            graceStartedAtMs = null,
            graceDeadlineMs = null,
            graceReason = null,
            lastVerifiedSampleAtMs = baseEpoch + 60_000L,
            lastActiveTransport = "WIFI",
            createdAtMs = baseEpoch,
            updatedAtMs = baseEpoch + 60_000L
        )
        val sessBackupNew = sessExisting.copy(
            sessionId = "net_new",
            startTimeMs = baseEpoch + 120_000L,
            endTimeMs = baseEpoch + 180_000L,
            lastVerifiedSampleAtMs = baseEpoch + 180_000L
        )
        val sampleValid60s = MonitoringSampleEntity(
            id = 1L,
            sessionId = "net_new",
            timestampMs = baseEpoch + 180_000L,
            intervalStartMs = baseEpoch + 120_000L,
            intervalEndMs = baseEpoch + 180_000L,
            actualDurationMs = 60_000L,
            configuredIntervalSec = 60,
            downloadedBytes = 800_000L,
            uploadedBytes = 100_000L,
            wifiRxBytes = 800_000L,
            wifiTxBytes = 100_000L,
            mobileRxBytes = null,
            mobileTxBytes = null,
            transportType = "WIFI",
            integrityStatus = "VALID",
            networkKey = "WIFI:test",
            wifiSsid = null,
            isPostRecovery = false,
            isInitialBucket = false,
            bucketLabel = null
        )
        val sampleInvalid1s = sampleValid60s.copy(
            id = 2L,
            intervalStartMs = baseEpoch + 120_000L,
            intervalEndMs = baseEpoch + 121_000L,
            actualDurationMs = 1_000L,
            configuredIntervalSec = 1
        )
        val sessApp = MonitoringSessionAppUsageEntity(
            sessionId = "net_new",
            uid = 10500,
            packageName = "com.example.stream",
            appName = "Stream",
            isSystemApp = false,
            wifiRxBytes = 800_000L,
            wifiTxBytes = 100_000L,
            mobileRxBytes = 0L,
            mobileTxBytes = 0L,
            updatedAtMs = baseEpoch + 180_000L
        )
        val intApp = MonitoringIntervalAppUsageEntity(
            id = 1L,
            sessionId = "net_new",
            intervalStartMs = baseEpoch + 120_000L,
            intervalEndMs = baseEpoch + 180_000L,
            uid = 10500,
            packageName = "com.example.stream",
            appName = "Stream",
            isSystemApp = false,
            wifiRxBytes = 800_000L,
            wifiTxBytes = 100_000L,
            mobileRxBytes = 0L,
            mobileTxBytes = 0L
        )

        val existing = BackupDataset(monitoringSessions = listOf(sessExisting))
        val backup = BackupDataset(
            monitoringSessions = listOf(sessExisting, sessBackupNew),
            monitoringSamples = listOf(sampleValid60s, sampleInvalid1s),
            monitoringSessionAppUsage = listOf(sessApp),
            monitoringIntervalAppUsage = listOf(intApp)
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, backup)
        assertEquals(1, plan.monitoringSessionsToInsert.size)
        assertEquals(1, plan.monitoringSamplesToInsert.size)
        assertEquals(1, plan.monitoringSessionAppUsageToInsert.size)
        assertEquals(1, plan.monitoringIntervalAppUsageToInsert.size)
        assertEquals(1, plan.preview.duplicateRecordsToSkip)
        assertEquals(1, plan.preview.invalidOrUnsupportedRecords)
    }

    @Test
    fun overlappingHours_priority1_reEvaluatesFromCombinedRawWithoutDoubleCountingAndIsIdempotent() {
        val h10 = TimeAndFormatUtils.startOfLocalHour(baseEpoch)
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = h10 }
        val localDate = TimeAndFormatUtils.formatLocalDate(h10)
        val year = cal.get(java.util.Calendar.YEAR)
        val month = cal.get(java.util.Calendar.MONTH) + 1
        val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)

        // Existing has 10:00..10:30 (30m) for AppA + ScreenOn 30m
        val exEnd = h10 + 1_800_000L
        val existing = BackupDataset(
            rawScreenSessions = listOf(
                RawScreenSessionEntity(
                    id = 1L,
                    type = SessionTypes.SCREEN_ON,
                    startTime = h10,
                    endTime = exEnd,
                    localDate = localDate,
                    startChargeUah = null, endChargeUah = null, startLevelPct = 90, endLevelPct = 85,
                    deviceDischargeMah = 150.0, deviceEnergyJ = 2100.0,
                    isAggregated = true
                )
            ),
            rawForegroundSessions = listOf(
                RawForegroundSessionEntity(
                    id = 1L,
                    packageName = "com.example.a",
                    startTime = h10,
                    endTime = exEnd,
                    localDate = localDate,
                    hourStartEpoch = h10,
                    onBatteryDurationMs = 1_800_000L,
                    chargingDurationMs = 0L,
                    attributedMah = 150.0,
                    attributedEnergyJ = 2100.0,
                    sampleCount = 30,
                    isAggregated = true
                )
            ),
            hourlyAppAggregates = listOf(
                HourlyAppAggregateEntity(
                    id = 1L, packageName = "com.example.a", hourStartEpoch = h10,
                    localDate = localDate, year = year, month = month, dayOfMonth = day, hourOfDay = hour,
                    totalForegroundMs = 1_800_000L, onBatteryForegroundMs = 1_800_000L, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 150.0, attributedEnergyJ = 2100.0,
                    wifiRxBytes = 500_000L, wifiTxBytes = 100_000L, mobileRxBytes = null, mobileTxBytes = null
                )
            ),
            hourlyDeviceAggregates = listOf(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h10, localDate = localDate, year = year, month = month, dayOfMonth = day, hourOfDay = hour,
                    screenOnMs = 1_800_000L, screenOffMs = 0L, wholeDeviceDischargeMah = 150.0,
                    screenOnDischargeMah = 150.0, screenOffDischargeMah = null, appAttributedMah = 150.0,
                    unallocatedMah = 0.0, reconciliationAdjustmentMah = null, totalEnergyJ = 2100.0, screenOffEnergyJ = null,
                    wifiRxBytes = 500_000L, wifiTxBytes = 100_000L, mobileRxBytes = null, mobileTxBytes = null
                )
            )
        )

        // Incoming has 10:15..10:45 (30m, overlapping 10:15..10:30!) for AppB + ScreenOn 30m
        val incStart = h10 + 900_000L
        val incEnd = h10 + 2_700_000L
        val incoming = BackupDataset(
            rawScreenSessions = listOf(
                RawScreenSessionEntity(
                    id = 5L,
                    type = SessionTypes.SCREEN_ON,
                    startTime = incStart,
                    endTime = incEnd,
                    localDate = localDate,
                    startChargeUah = null, endChargeUah = null, startLevelPct = 88, endLevelPct = 82,
                    deviceDischargeMah = 150.0, deviceEnergyJ = 2100.0,
                    isAggregated = false
                )
            ),
            rawForegroundSessions = listOf(
                RawForegroundSessionEntity(
                    id = 5L,
                    packageName = "com.example.b",
                    startTime = incStart,
                    endTime = incEnd,
                    localDate = localDate,
                    hourStartEpoch = h10,
                    onBatteryDurationMs = 1_800_000L,
                    chargingDurationMs = 0L,
                    attributedMah = 120.0,
                    attributedEnergyJ = 1680.0,
                    sampleCount = 30,
                    isAggregated = false
                )
            ),
            hourlyAppAggregates = listOf(
                HourlyAppAggregateEntity(
                    id = 5L, packageName = "com.example.b", hourStartEpoch = h10,
                    localDate = localDate, year = year, month = month, dayOfMonth = day, hourOfDay = hour,
                    totalForegroundMs = 1_800_000L, onBatteryForegroundMs = 1_800_000L, chargingForegroundMs = 0L,
                    sessionCount = 1, launchCount = 1, attributedMah = 120.0, attributedEnergyJ = 1680.0,
                    wifiRxBytes = 800_000L, wifiTxBytes = 200_000L, mobileRxBytes = null, mobileTxBytes = null
                )
            ),
            hourlyDeviceAggregates = listOf(
                HourlyDeviceAggregateEntity(
                    hourStartEpoch = h10, localDate = localDate, year = year, month = month, dayOfMonth = day, hourOfDay = hour,
                    screenOnMs = 1_800_000L, screenOffMs = 0L, wholeDeviceDischargeMah = 150.0,
                    screenOnDischargeMah = 150.0, screenOffDischargeMah = null, appAttributedMah = 120.0,
                    unallocatedMah = 30.0, reconciliationAdjustmentMah = null, totalEnergyJ = 2100.0, screenOffEnergyJ = null,
                    wifiRxBytes = 800_000L, wifiTxBytes = 200_000L, mobileRxBytes = null, mobileTxBytes = null
                )
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, incoming)
        // Priority 1 updates hour h10 with deduplicated combined raw: AppA = 30m, AppB = 15m (45m total, NOT 60m!)
        assertEquals(2, plan.hourlyAppToInsert.size)
        val appA = plan.hourlyAppToInsert.first { it.packageName == "com.example.a" }
        val appB = plan.hourlyAppToInsert.first { it.packageName == "com.example.b" }
        assertEquals(1_800_000L, appA.totalForegroundMs)
        assertEquals(900_000L, appB.totalForegroundMs)
        // Raw slices inside Priority 1 hour must be marked aggregated so runAggregation() doesn't double-count
        assertTrue(plan.rawForegroundToInsert.all { it.isAggregated })
        assertTrue(plan.rawScreenToInsert.all { it.isAggregated })
        assertEquals(false, plan.hasUnaggregatedRaw)

        // Device hourly aggregate is rebuilt from combined raw screen sessions -> 45m screenOnMs
        assertEquals(1, plan.hourlyDeviceToInsert.size)
        assertEquals(2_700_000L, plan.hourlyDeviceToInsert.first().screenOnMs)

        // Idempotent second restore produces 0 changes and duplicates skipped
        val mergedState = BackupDataset(
            rawScreenSessions = existing.rawScreenSessions + plan.rawScreenToInsert.mapIndexed { idx, s -> s.copy(id = 10L + idx) },
            rawForegroundSessions = existing.rawForegroundSessions + plan.rawForegroundToInsert.mapIndexed { idx, f -> f.copy(id = 10L + idx) },
            hourlyAppAggregates = plan.hourlyAppToInsert.mapIndexed { idx, a -> a.copy(id = 10L + idx) },
            hourlyDeviceAggregates = plan.hourlyDeviceToInsert
        )
        val secondPlan = IntelligentBackupMergeEngine.planMerge(mergedState, incoming)
        assertEquals(0, secondPlan.hourlyAppToInsert.size)
        assertEquals(0, secondPlan.hourlyDeviceToInsert.size)
        assertTrue(secondPlan.preview.duplicateRecordsToSkip > 0)
    }

    @Test
    fun overlappingHours_withoutRaw_usesIdempotentUnionNeverSummingAndPreservesLiveOnlyPackages() {
        val h10 = TimeAndFormatUtils.startOfLocalHour(baseEpoch)
        val h11 = h10 + hourMs
        val h12 = h10 + 2 * hourMs
        val cal10 = java.util.Calendar.getInstance().apply { timeInMillis = h10 }
        val cal11 = java.util.Calendar.getInstance().apply { timeInMillis = h11 }
        val cal12 = java.util.Calendar.getInstance().apply { timeInMillis = h12 }

        fun makeAppRow(pkg: String, h: Long, cal: java.util.Calendar, fgMs: Long, mah: Double) =
            HourlyAppAggregateEntity(
                packageName = pkg,
                hourStartEpoch = h,
                localDate = TimeAndFormatUtils.formatLocalDate(h),
                year = cal.get(java.util.Calendar.YEAR),
                month = cal.get(java.util.Calendar.MONTH) + 1,
                dayOfMonth = cal.get(java.util.Calendar.DAY_OF_MONTH),
                hourOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY),
                totalForegroundMs = fgMs,
                onBatteryForegroundMs = fgMs,
                chargingForegroundMs = 0L,
                sessionCount = 1,
                launchCount = 1,
                attributedMah = mah,
                attributedEnergyJ = mah * 14.0,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
            )

        fun makeDevRow(h: Long, cal: java.util.Calendar, onMs: Long, mah: Double) =
            HourlyDeviceAggregateEntity(
                hourStartEpoch = h,
                localDate = TimeAndFormatUtils.formatLocalDate(h),
                year = cal.get(java.util.Calendar.YEAR),
                month = cal.get(java.util.Calendar.MONTH) + 1,
                dayOfMonth = cal.get(java.util.Calendar.DAY_OF_MONTH),
                hourOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY),
                screenOnMs = onMs,
                screenOffMs = 0L,
                wholeDeviceDischargeMah = mah,
                screenOnDischargeMah = mah,
                screenOffDischargeMah = null,
                appAttributedMah = mah,
                unallocatedMah = 0.0,
                reconciliationAdjustmentMah = null,
                totalEnergyJ = mah * 14.0,
                screenOffEnergyJ = null,
                wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
            )

        // No raw sessions in either source -> idempotent per-(packageName, hourStartEpoch) union:
        // h10: same package, live=20m/100mAh vs backup=25m/120mAh -> max(20,25)=25m, mAh from larger fg=120mAh (NOT 45m/220mAh!)
        //      plus live-only package com.ex.only is preserved untouched!
        // h11: existing=30m/150mAh, incoming=45m/220mAh -> max=45m, mAh=220mAh
        // h12: existing=40m/200mAh, incoming=35m/175mAh -> keep existing (40m, 200mAh), 0 inserts
        val existing = BackupDataset(
            hourlyAppAggregates = listOf(
                makeAppRow("com.same.a", h10, cal10, 1_200_000L, 100.0).copy(id = 1L),
                makeAppRow("com.ex.only", h10, cal10, 300_000L, 20.0).copy(id = 2L),
                makeAppRow("com.same.b", h11, cal11, 1_800_000L, 150.0).copy(id = 3L),
                makeAppRow("com.same.c", h12, cal12, 2_400_000L, 200.0).copy(id = 4L)
            ),
            hourlyDeviceAggregates = listOf(
                makeDevRow(h10, cal10, 1_200_000L, 100.0),
                makeDevRow(h11, cal11, 1_800_000L, 150.0),
                makeDevRow(h12, cal12, 2_400_000L, 200.0)
            )
        )
        val incoming = BackupDataset(
            hourlyAppAggregates = listOf(
                makeAppRow("com.same.a", h10, cal10, 1_500_000L, 120.0),
                makeAppRow("com.same.b", h11, cal11, 2_700_000L, 220.0),
                makeAppRow("com.same.c", h12, cal12, 2_100_000L, 175.0)
            ),
            hourlyDeviceAggregates = listOf(
                makeDevRow(h10, cal10, 1_500_000L, 120.0),
                makeDevRow(h11, cal11, 2_700_000L, 220.0),
                makeDevRow(h12, cal12, 2_100_000L, 175.0)
            )
        )

        val plan = IntelligentBackupMergeEngine.planMerge(existing, incoming)
        val h10Apps = plan.hourlyAppToInsert.filter { it.hourStartEpoch == h10 }
        assertEquals(1, h10Apps.size)
        assertEquals("com.same.a", h10Apps.first().packageName)
        assertEquals(1_500_000L, h10Apps.first().totalForegroundMs)
        assertEquals(120.0, h10Apps.first().attributedMah!!, 0.01)
        assertEquals(1L, h10Apps.first().id)

        val h11Apps = plan.hourlyAppToInsert.filter { it.hourStartEpoch == h11 }
        assertEquals(1, h11Apps.size)
        assertEquals("com.same.b", h11Apps.first().packageName)
        assertEquals(2_700_000L, h11Apps.first().totalForegroundMs)
        assertEquals(220.0, h11Apps.first().attributedMah!!, 0.01)

        assertTrue(plan.hourlyAppToInsert.none { it.hourStartEpoch == h12 })

        val h10Dev = plan.hourlyDeviceToInsert.first { it.hourStartEpoch == h10 }
        assertEquals(1_500_000L, h10Dev.screenOnMs)
        assertEquals(120.0, h10Dev.wholeDeviceDischargeMah!!, 0.01)

        val h11Dev = plan.hourlyDeviceToInsert.first { it.hourStartEpoch == h11 }
        assertEquals(2_700_000L, h11Dev.screenOnMs)
        assertEquals(220.0, h11Dev.wholeDeviceDischargeMah!!, 0.01)

        assertTrue(plan.hourlyDeviceToInsert.none { it.hourStartEpoch == h12 })
    }

    @Test
    fun recoveredMerge_neverOverwritesMeasured_neverDuplicatesRecovered_andAllowsLegacyEmptyBackup() {
        val h10 = baseEpoch
        val date = TimeAndFormatUtils.formatLocalDate(h10)
        val measuredDev = HourlyDeviceAggregateEntity(
            hourStartEpoch = h10, localDate = date, year = 2025, month = 12, dayOfMonth = 14, hourOfDay = 10,
            screenOnMs = 1_800_000L, screenOffMs = 1_800_000L,
            wholeDeviceDischargeMah = 100.0, screenOnDischargeMah = null, screenOffDischargeMah = null,
            appAttributedMah = 100.0, unallocatedMah = 0.0,
            reconciliationAdjustmentMah = null, totalEnergyJ = 1400.0, screenOffEnergyJ = null,
            wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null
        )
        val recApp = com.example.data.db.RecoveredHourlyAppScreenEntity(
            packageName = "com.rec.a", hourStartEpoch = h10, localDate = date,
            year = 2025, month = 12, dayOfMonth = 14, hourOfDay = 10,
            totalForegroundMs = 600_000L, sessionCount = 1,
            measurementQuality = MeasurementQuality.RECOVERED, updatedAtMs = h10
        )
        val recDev = com.example.data.db.RecoveredHourlyDeviceScreenEntity(
            hourStartEpoch = h10, localDate = date, year = 2025, month = 12, dayOfMonth = 14, hourOfDay = 10,
            screenOnMs = 600_000L, screenOffMs = 0L,
            quality = MeasurementQuality.RECOVERED, updatedAtMs = h10, osScreenOnMs = 2_400_000L
        )
        val existing = BackupDataset(
            hourlyDeviceAggregates = listOf(measuredDev),
            recoveredHourlyAppScreen = listOf(recApp),
            recoveredHourlyDeviceScreen = listOf(recDev)
        )
        // Re-importing the exact same recovered rows must not duplicate them or overwrite measured
        val incomingDup = BackupDataset(
            recoveredHourlyAppScreen = listOf(recApp),
            recoveredHourlyDeviceScreen = listOf(recDev)
        )
        val planDup = IntelligentBackupMergeEngine.planMerge(existing, incomingDup)
        assertTrue(planDup.recoveredHourlyAppToInsert.isEmpty())
        assertTrue(planDup.recoveredHourlyDeviceToInsert.isEmpty())
        assertTrue(planDup.hourlyDeviceToInsert.isEmpty())

        // Legacy v1-v4 backup (no recovered rows at all) imports measured-only cleanly
        val legacyIncoming = BackupDataset(
            hourlyDeviceAggregates = listOf(measuredDev.copy(hourStartEpoch = h10 + hourMs))
        )
        val planLegacy = IntelligentBackupMergeEngine.planMerge(existing, legacyIncoming)
        assertEquals(1, planLegacy.hourlyDeviceToInsert.size)
        assertTrue(planLegacy.recoveredHourlyAppToInsert.isEmpty())
        assertTrue(planLegacy.recoveredHourlyDeviceToInsert.isEmpty())
    }
}

