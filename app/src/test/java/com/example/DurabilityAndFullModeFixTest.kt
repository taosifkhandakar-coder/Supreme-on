package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.BatterySessionEntity
import com.example.data.db.DailyAggregateEntity
import com.example.data.db.EstimatedDailyEntity
import com.example.data.db.EstimatedHourlyAppEntity
import com.example.data.db.EstimatedHourlyDeviceEntity
import com.example.data.db.HourlyAppAggregateEntity
import com.example.data.db.HourlyDeviceAggregateEntity
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.PowerSources
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.RawForegroundSessionEntity
import com.example.data.db.RawScreenSessionEntity
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.SessionTypes
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.BackupDataset
import com.example.domain.IntelligentBackupMergeEngine
import com.example.domain.TimeAndFormatUtils
import com.example.domain.UsageSummaryMerger
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DurabilityAndFullModeFixTest {

    private lateinit var context: Context
    private lateinit var db: SupremeOnDatabase
    private lateinit var settingsStore: SettingsStore
    private lateinit var engine: AggregationAndCleanupEngine
    private val oneHourMs = 3_600_000L
    private val oneDayMs = 24L * oneHourMs

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SupremeOnDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsStore = SettingsStore(context)
        engine = AggregationAndCleanupEngine(db, settingsStore)
    }

    @After
    fun tearDown() {
        kotlinx.coroutines.runBlocking { settingsStore.resetForTesting() }
        db.close()
    }

    private fun localHourEpoch(year: Int, month: Int, day: Int, hour: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault())
        cal.set(year, month - 1, day, hour, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private fun appRow(
        pkg: String,
        hourStart: Long,
        fgMs: Long,
        mah: Double? = null,
        energyJ: Double? = null,
        wifiRx: Long? = null,
        wifiTx: Long? = null,
        mobileRx: Long? = null,
        mobileTx: Long? = null,
        quality: String = MeasurementQuality.MEASURED,
        id: Long = 0L
    ): HourlyAppAggregateEntity {
        val cal = Calendar.getInstance().apply { timeInMillis = hourStart }
        return HourlyAppAggregateEntity(
            id = id,
            packageName = pkg,
            hourStartEpoch = hourStart,
            localDate = TimeAndFormatUtils.formatLocalDate(hourStart),
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            totalForegroundMs = fgMs,
            onBatteryForegroundMs = fgMs,
            chargingForegroundMs = 0L,
            sessionCount = 1,
            launchCount = 1,
            attributedMah = mah,
            attributedEnergyJ = energyJ,
            wifiRxBytes = wifiRx,
            wifiTxBytes = wifiTx,
            mobileRxBytes = mobileRx,
            mobileTxBytes = mobileTx,
            measurementQuality = quality
        )
    }

    private fun devRow(
        hourStart: Long,
        onMs: Long,
        offMs: Long = 0L,
        wholeMah: Double? = null,
        totalJ: Double? = null,
        wifiRx: Long? = null,
        quality: String = MeasurementQuality.MEASURED
    ): HourlyDeviceAggregateEntity {
        val cal = Calendar.getInstance().apply { timeInMillis = hourStart }
        return HourlyDeviceAggregateEntity(
            hourStartEpoch = hourStart,
            localDate = TimeAndFormatUtils.formatLocalDate(hourStart),
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
            hourOfDay = cal.get(Calendar.HOUR_OF_DAY),
            screenOnMs = onMs,
            screenOffMs = offMs,
            wholeDeviceDischargeMah = wholeMah,
            screenOnDischargeMah = wholeMah,
            screenOffDischargeMah = null,
            appAttributedMah = wholeMah,
            unallocatedMah = null,
            reconciliationAdjustmentMah = null,
            totalEnergyJ = totalJ,
            screenOffEnergyJ = null,
            wifiRxBytes = wifiRx,
            wifiTxBytes = null,
            mobileRxBytes = null,
            mobileTxBytes = null,
            quality = quality
        )
    }

    // -------------------------------------------------------------------------
    // 1. Usage Full mode totals reconcile recovered screen time cleanly
    // -------------------------------------------------------------------------
    @Test
    fun fullModeReconciliation_includesRecoveredWithoutEstimated_andNeverDoubleCountsOrInventsPower() {
        val h10 = localHourEpoch(2026, 12, 17, 10)
        val h11 = localHourEpoch(2026, 12, 17, 11)
        val date1 = TimeAndFormatUtils.formatLocalDate(h10)
        val date2 = TimeAndFormatUtils.formatLocalDate(localHourEpoch(2026, 12, 18, 10))

        // Day 1 h10 has estimated row (20m, 40mAh, 500J, 1000B); h11 has recovered-only (30m)
        val estimatedApps = listOf(
            EstimatedHourlyAppEntity(
                id = 1L, packageName = "com.example.chat", hourStartEpoch = h10, localDate = date1,
                year = 2026, month = 12, dayOfMonth = 17, hourOfDay = 10,
                totalForegroundMs = 1_200_000L, onBatteryForegroundMs = 1_200_000L, chargingForegroundMs = 0L,
                sessionCount = 2, launchCount = 2,
                attributedMah = 40.0, attributedEnergyJ = 500.0,
                wifiRxBytes = 1000L, wifiTxBytes = 200L, mobileRxBytes = null, mobileTxBytes = null,
                confidence = 0.8, modelVersion = 1, computedAtMs = 100L
            )
        )
        val recoveredApps = listOf(
            // Same hour & package with smaller duration -> must NOT double-count or overwrite power/bytes
            RecoveredHourlyAppScreenEntity(
                id = 10L, packageName = "com.example.chat", hourStartEpoch = h10, localDate = date1,
                year = 2026, month = 12, dayOfMonth = 17, hourOfDay = 10,
                totalForegroundMs = 900_000L, sessionCount = 1, updatedAtMs = 200L
            ),
            // Unestimated hour -> MUST be included in Full mode with NULL battery/energy/network
            RecoveredHourlyAppScreenEntity(
                id = 11L, packageName = "com.example.chat", hourStartEpoch = h11, localDate = date1,
                year = 2026, month = 12, dayOfMonth = 17, hourOfDay = 11,
                totalForegroundMs = 1_800_000L, sessionCount = 3, updatedAtMs = 200L
            )
        )

        val mergedApps = UsageSummaryMerger.reconcileEstimatedHourlyAppsWithRecovered(estimatedApps, recoveredApps)
        assertEquals(2, mergedApps.size)
        val r10 = mergedApps.first { it.hourStartEpoch == h10 }
        assertEquals(1_200_000L, r10.totalForegroundMs)
        assertEquals(40.0, r10.attributedMah!!, 0.01)
        assertEquals(500.0, r10.attributedEnergyJ!!, 0.01)
        assertEquals(1000L, r10.wifiRxBytes)
        val r11 = mergedApps.first { it.hourStartEpoch == h11 }
        assertEquals(1_800_000L, r11.totalForegroundMs)
        assertNull(r11.attributedMah)
        assertNull(r11.attributedEnergyJ)
        assertNull(r11.wifiRxBytes)

        // Device hourly reconciliation when estimated list is completely empty (e.g. INSUFFICIENT_BASELINE)
        val recDevices = listOf(
            RecoveredHourlyDeviceScreenEntity(
                hourStartEpoch = h11, localDate = date1,
                year = 2026, month = 12, dayOfMonth = 17, hourOfDay = 11,
                screenOnMs = 1_800_000L, screenOffMs = 600_000L, updatedAtMs = 200L
            )
        )
        val mergedDevices = UsageSummaryMerger.reconcileEstimatedHourlyDevicesWithRecovered(emptyList(), recDevices)
        assertEquals(1, mergedDevices.size)
        assertEquals(1_800_000L, mergedDevices.first().screenOnMs)
        assertNull(mergedDevices.first().wholeDeviceDischargeMah)

        // Daily reconciliation: Day 1 estimated preserved, Day 2 recovered-only added
        val estDaily = listOf(
            EstimatedDailyEntity(
                localDate = date1, year = 2026, month = 12, dayOfMonth = 17,
                screenOnMs = 2_000_000L, screenOffMs = 1_000_000L, combinedAppForegroundMs = 1_800_000L,
                appsUsedCount = 5, totalSessions = 10,
                wholeDeviceDischargeMah = 300.0, appAttributedMah = 220.0, screenOffDischargeMah = 30.0,
                unallocatedMah = 50.0, totalEnergyJ = 4000.0,
                chargingSessionsCount = 0,
                wifiRxBytes = 5000L, wifiTxBytes = 1000L, mobileRxBytes = null, mobileTxBytes = null,
                usbConnectionsCount = 0
            )
        )
        val recDaily = listOf(
            RecoveredDailyScreenEntity(
                localDate = date1, year = 2026, month = 12, dayOfMonth = 17,
                screenOnMs = 1_500_000L, screenOffMs = 500_000L, combinedAppForegroundMs = 1_200_000L,
                appsUsedCount = 3, totalSessions = 5, updatedAtMs = 200L
            ),
            RecoveredDailyScreenEntity(
                localDate = date2, year = 2026, month = 12, dayOfMonth = 18,
                screenOnMs = 3_600_000L, screenOffMs = 0L, combinedAppForegroundMs = 3_000_000L,
                appsUsedCount = 4, totalSessions = 8, updatedAtMs = 200L
            )
        )
        val mergedDaily = UsageSummaryMerger.reconcileEstimatedDailyWithRecovered(estDaily, recDaily)
        assertEquals(2, mergedDaily.size)
        assertEquals(2_000_000L, mergedDaily.first { it.localDate == date1 }.screenOnMs)
        assertEquals(300.0, mergedDaily.first { it.localDate == date1 }.wholeDeviceDischargeMah!!, 0.01)
        val day2 = mergedDaily.first { it.localDate == date2 }
        assertEquals(3_600_000L, day2.screenOnMs)
        assertNull(day2.wholeDeviceDischargeMah)
    }

    // -------------------------------------------------------------------------
    // 2. Coverage ledger deletion scoped strictly to Complete delete date range
    // -------------------------------------------------------------------------
    @Test
    fun deleteCoverageHoursInDateRange_deletesOnlyRequestedRange() = runTest {
        val hDec16 = localHourEpoch(2026, 12, 16, 10)
        val hDec17 = localHourEpoch(2026, 12, 17, 10)
        val hDec18 = localHourEpoch(2026, 12, 18, 10)
        db.recoveredScreenDao().upsertCoverageHours(
            listOf(
                MeasuredCoverageHourEntity(hDec16, "2026-12-16", 600_000L, 600_000L, "0-600000", "0-600000", true, true, 1L),
                MeasuredCoverageHourEntity(hDec17, "2026-12-17", 600_000L, 600_000L, "0-600000", "0-600000", true, true, 1L),
                MeasuredCoverageHourEntity(hDec18, "2026-12-18", 600_000L, 600_000L, "0-600000", "0-600000", true, true, 1L)
            )
        )
        assertEquals(1, db.recoveredScreenDao().countCoverageHoursInDateRange("2026-12-17", "2026-12-17"))
        val deleted = db.recoveredScreenDao().deleteCoverageHoursInDateRange("2026-12-17", "2026-12-17")
        assertEquals(1, deleted)
        val remainingDates = db.recoveredScreenDao().getAllCoverageHoursSync().map { it.localDate }
        assertEquals(listOf("2026-12-16", "2026-12-18"), remainingDates)
    }

    // -------------------------------------------------------------------------
    // 3. 10-day raw retention for sessions AND raw battery samples
    // -------------------------------------------------------------------------
    @Test
    fun retentionSplit_keeps5DaySessions_deletes11DaySessionsAfterLedgerFlush_andRetains10DayBatterySamples() = runTest {
        val nowMs = localHourEpoch(2026, 12, 20, 12)
        val oldSessionHour = nowMs - 11 * oneDayMs
        val recentSessionHour = nowMs - 5 * oneDayMs

        db.usageDao().insertRawForegroundSession(
            RawForegroundSessionEntity(
                packageName = "com.old.app", startTime = oldSessionHour, endTime = oldSessionHour + 600_000L,
                localDate = TimeAndFormatUtils.formatLocalDate(oldSessionHour), hourStartEpoch = oldSessionHour,
                onBatteryDurationMs = 600_000L, chargingDurationMs = 0L,
                attributedMah = 10.0, attributedEnergyJ = 38.5 * 3.6, sampleCount = 1, isAggregated = true
            )
        )
        db.usageDao().insertRawForegroundSession(
            RawForegroundSessionEntity(
                packageName = "com.recent.app", startTime = recentSessionHour, endTime = recentSessionHour + 600_000L,
                localDate = TimeAndFormatUtils.formatLocalDate(recentSessionHour), hourStartEpoch = recentSessionHour,
                onBatteryDurationMs = 600_000L, chargingDurationMs = 0L,
                attributedMah = 10.0, attributedEnergyJ = 38.5 * 3.6, sampleCount = 1, isAggregated = true
            )
        )
        db.usageDao().insertRawScreenSession(
            RawScreenSessionEntity(
                type = SessionTypes.SCREEN_ON, startTime = oldSessionHour, endTime = oldSessionHour + 600_000L,
                localDate = TimeAndFormatUtils.formatLocalDate(oldSessionHour),
                startChargeUah = null, endChargeUah = null, startLevelPct = 80, endLevelPct = 79,
                deviceDischargeMah = 10.0, deviceEnergyJ = 38.5 * 3.6, isAggregated = true
            )
        )
        db.usageDao().insertRawScreenSession(
            RawScreenSessionEntity(
                type = SessionTypes.SCREEN_ON, startTime = recentSessionHour, endTime = recentSessionHour + 600_000L,
                localDate = TimeAndFormatUtils.formatLocalDate(recentSessionHour),
                startChargeUah = null, endChargeUah = null, startLevelPct = 80, endLevelPct = 79,
                deviceDischargeMah = 10.0, deviceEnergyJ = 38.5 * 3.6, isAggregated = true
            )
        )

        val oldSid = db.batteryDao().insertSession(
            BatterySessionEntity(
                sessionType = "DISCHARGING", startTime = nowMs - 11 * oneDayMs - oneHourMs, endTime = nowMs - 11 * oneDayMs,
                localDate = TimeAndFormatUtils.formatLocalDate(nowMs - 11 * oneDayMs),
                initialPct = 90, finalPct = 80, initialChargeMah = null, finalChargeMah = null, deltaMah = 400.0,
                durationMs = oneHourMs, activeDurationMs = oneHourMs, screenOnMs = 0L, screenOffMs = 0L,
                screenOnMah = null, screenOffMah = null, screenOnEnergyJ = null, screenOffEnergyJ = null,
                powerSource = PowerSources.BATTERY, avgCurrentMa = null, avgPowerW = null,
                minPowerW = null, maxPowerW = null, screenOnMinPowerW = null, screenOnAvgPowerW = null,
                screenOnMaxPowerW = null, screenOffMinPowerW = null, screenOffAvgPowerW = null, screenOffMaxPowerW = null,
                totalEnergyJ = null, avgTempC = null, sampleCount = 1, isFinalized = true,
                compressedProfileJson = "[]"
            )
        )
        val recentSid = db.batteryDao().insertSession(
            BatterySessionEntity(
                sessionType = "DISCHARGING", startTime = nowMs - 32 * oneHourMs, endTime = nowMs - 12 * oneHourMs,
                localDate = TimeAndFormatUtils.formatLocalDate(nowMs - 32 * oneHourMs),
                initialPct = 80, finalPct = 50, initialChargeMah = null, finalChargeMah = null, deltaMah = 1000.0,
                durationMs = 20 * oneHourMs, activeDurationMs = 20 * oneHourMs, screenOnMs = 0L, screenOffMs = 0L,
                screenOnMah = null, screenOffMah = null, screenOnEnergyJ = null, screenOffEnergyJ = null,
                powerSource = PowerSources.BATTERY, avgCurrentMa = null, avgPowerW = null,
                minPowerW = null, maxPowerW = null, screenOnMinPowerW = null, screenOnAvgPowerW = null,
                screenOnMaxPowerW = null, screenOffMinPowerW = null, screenOffAvgPowerW = null, screenOffMaxPowerW = null,
                totalEnergyJ = null, avgTempC = null, sampleCount = 2, isFinalized = true,
                compressedProfileJson = "[]"
            )
        )
        db.batteryDao().insertSample(
            RawBatterySampleEntity(
                sessionId = oldSid, timestamp = nowMs - 11 * oneDayMs, levelPct = 85,
                chargeCounterUah = null, currentMicroAmps = null, voltageMv = 3900, powerWatts = null,
                tempTenthsC = 300, isCharging = false, powerSource = PowerSources.BATTERY,
                isScreenOn = true, foregroundPackage = "com.old.app"
            )
        )
        db.batteryDao().insertSample(
            RawBatterySampleEntity(
                sessionId = recentSid, timestamp = nowMs - 30 * oneHourMs, levelPct = 75,
                chargeCounterUah = null, currentMicroAmps = null, voltageMv = 3880, powerWatts = null,
                tempTenthsC = 300, isCharging = false, powerSource = PowerSources.BATTERY,
                isScreenOn = true, foregroundPackage = "com.recent.app"
            )
        )
        db.batteryDao().insertSample(
            RawBatterySampleEntity(
                sessionId = recentSid, timestamp = nowMs - 12 * oneHourMs, levelPct = 70,
                chargeCounterUah = null, currentMicroAmps = null, voltageMv = 3850, powerWatts = null,
                tempTenthsC = 300, isCharging = false, powerSource = PowerSources.BATTERY,
                isScreenOn = true, foregroundPackage = "com.recent.app"
            )
        )

        val deletedTotal = engine.runSafe24HourCleanup(nowMs = nowMs)
        // Expected deleted: 1 old fg + 1 old screen + 1 11-day battery sample = 3; 30h & 12h samples retained
        assertEquals(3, deletedTotal)
        assertEquals(1, db.usageDao().countRawForegroundSessions())
        assertEquals(1, db.usageDao().countRawScreenSessions())
        assertEquals(2, db.batteryDao().getAllRawBatterySamplesSync().size)
        // Coverage ledger MUST have been flushed before deleting the 11-day-old raw sessions
        val ledger = db.recoveredScreenDao().getCoverageHour(oldSessionHour)
        assertTrue(ledger != null && ledger.hasMeasuredAppCoverage && ledger.hasMeasuredDeviceCoverage)
    }

    // -------------------------------------------------------------------------
    // 4. Monotonic seal watermark ordering, SEALED_SKIP logging, sanitize guard
    // -------------------------------------------------------------------------
    @Test
    fun sealWatermark_advancesInOrder_isMonotonic_skipsLateRawAndSanitizeOnSealedHours() = runTest {
        val nowMs = localHourEpoch(2026, 12, 20, 12)
        val expectedTarget = TimeAndFormatUtils.startOfLocalDay(nowMs - AggregationAndCleanupEngine.RAW_SESSION_RETENTION_MS)
        val sealedHour = expectedTarget - 2 * oneHourMs

        // Seed a deliberately oversized row in a hour that is about to be sealed
        db.usageDao().upsertHourlyAppAggregate(appRow("com.seal.app", sealedHour, 75 * 60_000L, mah = 50.0))

        val steps = mutableListOf<String>()
        val advanced = engine.tryAdvanceSealWatermark(
            nowMs = nowMs,
            runRecovery = { steps.add("recovery"); true },
            runEstimation = { steps.add("estimation"); true }
        )
        assertTrue(advanced)
        assertEquals(listOf("recovery", "estimation"), steps)
        val afterSeal = settingsStore.getCurrent()
        assertEquals(expectedTarget, afterSeal.sealedUntilEpochMs)
        assertTrue(afterSeal.sealInitialSanitizeDone)
        // Initial one-time sanitize ran BEFORE sealing -> clamped 75m down to 60m
        assertEquals(60 * 60_000L, db.usageDao().getHourlyAppAggregate("com.seal.app", sealedHour)!!.totalForegroundMs)

        // Calling again with same/earlier timestamp must NOT advance or go backward
        assertFalse(engine.tryAdvanceSealWatermark(nowMs = nowMs))
        assertFalse(engine.tryAdvanceSealWatermark(nowMs = nowMs - 3 * oneDayMs))
        assertEquals(expectedTarget, settingsStore.getCurrent().sealedUntilEpochMs)

        // After sealing, sanitizeCorruptedHourlyAggregates must NOT touch sealed hours
        db.usageDao().upsertHourlyAppAggregate(appRow("com.seal.app", sealedHour, 80 * 60_000L, mah = 50.0))
        engine.sanitizeCorruptedHourlyAggregates()
        assertEquals(80 * 60_000L, db.usageDao().getHourlyAppAggregate("com.seal.app", sealedHour)!!.totalForegroundMs)

        // Late raw session hitting a sealed hour must be skipped (not added to aggregate) and logged as SEALED_SKIP
        db.usageDao().insertRawForegroundSession(
            RawForegroundSessionEntity(
                packageName = "com.late.app", startTime = sealedHour, endTime = sealedHour + 300_000L,
                localDate = TimeAndFormatUtils.formatLocalDate(sealedHour), hourStartEpoch = sealedHour,
                onBatteryDurationMs = 300_000L, chargingDurationMs = 0L,
                attributedMah = 5.0, attributedEnergyJ = 20.0, sampleCount = 1, isAggregated = false
            )
        )
        engine.runAggregation()
        assertNull(db.usageDao().getHourlyAppAggregate("com.late.app", sealedHour))
        val events = db.monitoringEventDao().getAllEventsSync()
        assertTrue(events.any { it.category == "SEAL" })
        assertTrue(events.any { it.category == "SEALED_SKIP" })
    }

    // -------------------------------------------------------------------------
    // 5. Restore merge: idempotent, Network NULL-fill restores bytes, live-only preserved, sealed NULL-fill only
    // -------------------------------------------------------------------------
    @Test
    fun restoreMerge_isIdempotent_restoresNullNetworkWithoutChangingForeground_andSealsReadOnlyExceptNulls() {
        val sealedHour = localHourEpoch(2026, 12, 1, 10)
        val openHour = localHourEpoch(2026, 12, 18, 10)
        val sealedUntil = localHourEpoch(2026, 12, 10, 0)

        val liveAppOpen = appRow(
            pkg = "com.net.app", hourStart = openHour, fgMs = 1_200_000L,
            mah = 80.0, energyJ = 1100.0, wifiRx = null, wifiTx = null, mobileRx = null, mobileTx = null, id = 10L
        )
        val liveOnlyApp = appRow(
            pkg = "com.live.only", hourStart = openHour, fgMs = 600_000L,
            mah = 30.0, energyJ = 400.0, wifiRx = 50_000L, id = 11L
        )
        val liveAppSealed = appRow(
            pkg = "com.sealed.app", hourStart = sealedHour, fgMs = 1_000_000L,
            mah = 60.0, energyJ = null, wifiRx = null, id = 12L
        )
        val liveDailySealed = DailyAggregateEntity(
            localDate = "2026-12-01", year = 2026, month = 12, dayOfMonth = 1,
            screenOnMs = 1_000_000L, screenOffMs = 500_000L, combinedAppForegroundMs = 1_000_000L,
            appsUsedCount = 1, totalSessions = 1,
            wholeDeviceDischargeMah = 60.0, appAttributedMah = 60.0, screenOffDischargeMah = null,
            unallocatedMah = null, totalEnergyJ = null, chargingSessionsCount = 0,
            wifiRxBytes = null, wifiTxBytes = null, mobileRxBytes = null, mobileTxBytes = null, usbConnectionsCount = 0
        )

        val backupAppOpen = appRow(
            pkg = "com.net.app", hourStart = openHour, fgMs = 900_000L, // smaller foreground than live!
            mah = 50.0, energyJ = 700.0, wifiRx = 200_000L, wifiTx = 40_000L, mobileRx = 10_000L, mobileTx = 2_000L
        )
        val backupAppSealed = appRow(
            pkg = "com.sealed.app", hourStart = sealedHour, fgMs = 2_500_000L, // MUST NOT replace sealed 1_000_000L!
            mah = 190.0, energyJ = 800.0, wifiRx = 99_000L
        )
        val backupDevOpen = devRow(openHour, onMs = 900_000L, wholeMah = 50.0, totalJ = 700.0, wifiRx = 200_000L)
        val backupDevSealed = devRow(sealedHour, onMs = 2_500_000L, wholeMah = 190.0, totalJ = 800.0, wifiRx = 99_000L)
        val backupDailySealed = liveDailySealed.copy(screenOnMs = 9_000_000L, totalEnergyJ = 800.0, wifiRxBytes = 99_000L)

        val existing = BackupDataset(
            hourlyAppAggregates = listOf(liveAppOpen, liveOnlyApp, liveAppSealed),
            hourlyDeviceAggregates = listOf(
                devRow(openHour, onMs = 1_200_000L, wholeMah = 80.0, totalJ = 1100.0, wifiRx = null),
                devRow(sealedHour, onMs = 1_000_000L, wholeMah = 60.0, totalJ = null, wifiRx = null)
            ),
            dailyAggregates = listOf(liveDailySealed)
        )
        val incoming = BackupDataset(
            hourlyAppAggregates = listOf(backupAppOpen, backupAppSealed),
            hourlyDeviceAggregates = listOf(backupDevOpen, backupDevSealed),
            dailyAggregates = listOf(backupDailySealed)
        )

        val firstPlan = IntelligentBackupMergeEngine.planMerge(existing, incoming, sealedUntilEpochMs = sealedUntil)
        val mergedOpen = firstPlan.hourlyAppToInsert.first { it.packageName == "com.net.app" }
        // Foreground unchanged (1_200_000L), mAh/J unchanged from larger fg row, NULL network bytes restored!
        assertEquals(1_200_000L, mergedOpen.totalForegroundMs)
        assertEquals(80.0, mergedOpen.attributedMah!!, 0.01)
        assertEquals(1100.0, mergedOpen.attributedEnergyJ!!, 0.01)
        assertEquals(200_000L, mergedOpen.wifiRxBytes)
        assertEquals(40_000L, mergedOpen.wifiTxBytes)
        assertEquals(10_000L, mergedOpen.mobileRxBytes)
        assertEquals(2_000L, mergedOpen.mobileTxBytes)
        // Live-only package untouched
        assertTrue(firstPlan.hourlyAppToInsert.none { it.packageName == "com.live.only" })

        // Sealed hour filled ONLY NULL columns (energyJ & wifiRxBytes), never replaced fg/mAh!
        val mergedSealed = firstPlan.hourlyAppToInsert.first { it.packageName == "com.sealed.app" }
        assertEquals(1_000_000L, mergedSealed.totalForegroundMs)
        assertEquals(60.0, mergedSealed.attributedMah!!, 0.01)
        assertEquals(800.0, mergedSealed.attributedEnergyJ!!, 0.01)
        assertEquals(99_000L, mergedSealed.wifiRxBytes)

        // Sealed daily filled ONLY NULL columns
        val mergedDaily = firstPlan.dailyToInsert.first()
        assertEquals(1_000_000L, mergedDaily.screenOnMs)
        assertEquals(800.0, mergedDaily.totalEnergyJ!!, 0.01)
        assertEquals(99_000L, mergedDaily.wifiRxBytes)

        // Restoring the exact same backup a second time yields ZERO changes (100% idempotent)
        val afterFirst = BackupDataset(
            hourlyAppAggregates = listOf(mergedOpen, liveOnlyApp, mergedSealed),
            hourlyDeviceAggregates = firstPlan.hourlyDeviceToInsert,
            dailyAggregates = listOf(mergedDaily)
        )
        val secondPlan = IntelligentBackupMergeEngine.planMerge(afterFirst, incoming, sealedUntilEpochMs = sealedUntil)
        assertEquals(0, secondPlan.hourlyAppToInsert.size)
        assertEquals(0, secondPlan.hourlyDeviceToInsert.size)
        assertEquals(0, secondPlan.dailyToInsert.size)
    }
}
