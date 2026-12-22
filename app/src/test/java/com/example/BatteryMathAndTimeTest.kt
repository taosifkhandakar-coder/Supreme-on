package com.example

import android.os.BatteryManager
import com.example.data.db.DailyDateScreenRow
import com.example.data.db.DateHourAppTotalRow
import com.example.data.db.DateHourScreenRow
import com.example.data.db.HourlyAppInRangeRow
import com.example.data.db.MeasurementQuality
import com.example.data.db.RawBatterySampleEntity
import com.example.data.db.SessionTypes
import com.example.domain.BatteryMathEngine
import com.example.domain.DischargePowerLedger
import com.example.domain.ForegroundSessionPowerSlice
import com.example.domain.RollingEnergyInterval
import com.example.domain.SessionContinuityEngine
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TwentyFourHourAnalyticsEngine
import com.example.monitoring.InputMethodFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class BatteryMathAndTimeTest {

    @Test
    fun capacityEstimation_valid20ppSession_returnsExpectedMah() {
        val res = BatteryMathEngine.evaluateSessionCapacity(
            isCharging = true,
            initialPct = 40,
            finalPct = 60,
            initialChargeMah = 1200.0,
            finalChargeMah = 1800.0
        )
        assertTrue(res.eligible)
        assertEquals(3000.0, res.estimatedCapacityMah!!, 0.01)
        assertEquals(20, res.deltaPct)
    }

    @Test
    fun capacityEstimation_below20ppThreshold_isRejected() {
        val res = BatteryMathEngine.evaluateSessionCapacity(
            isCharging = true,
            initialPct = 65,
            finalPct = 84,
            initialChargeMah = 2000.0,
            finalChargeMah = 2600.0
        )
        assertFalse(res.eligible)
        assertNull(res.estimatedCapacityMah)
    }

    @Test
    fun screenOffBoundaryDischarge_handlesValidAndChargingInterruption() {
        val ok = BatteryMathEngine.computeScreenOffBoundaryDischarge(
            startChargeUah = 3_500_000L,
            endChargeUah = 3_420_000L,
            startLevelPct = 80,
            endLevelPct = 78,
            hadChargingInterruption = false
        )
        assertEquals(80.0, ok.dischargeMah!!, 0.01)
        assertEquals(MeasurementQuality.MEASURED, ok.quality)

        val interrupted = BatteryMathEngine.computeScreenOffBoundaryDischarge(
            startChargeUah = 3_500_000L,
            endChargeUah = 3_900_000L,
            startLevelPct = 80,
            endLevelPct = 90,
            hadChargingInterruption = true
        )
        assertNull(interrupted.dischargeMah)
        assertEquals(MeasurementQuality.PARTIAL, interrupted.quality)
    }

    @Test
    fun remainingRuntimePrediction_usesExactEnergyFormula() {
        // 1000 mAh * 4.0 V * 3.6 = 14,400 J; at 4.0 W -> 3,600 s = 3,600,000 ms
        val ms = BatteryMathEngine.estimateRemainingRuntimeMs(1000.0, 4.0, 4.0)
        assertNotNull(ms)
        assertEquals(3_600_000L, ms!!)
    }

    @Test
    fun splitAcrossLocalHours_respectsMidnightAndMultiHourBoundaries() {
        val tz = TimeZone.getTimeZone("UTC")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 14, 22, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        val end = start + 150 * 60 * 1000L // 2h 30m -> 01:00 next day

        val slices = TimeAndFormatUtils.splitAcrossLocalHours(start, end, tz)
        assertEquals(3, slices.size)
        assertEquals("2026-12-14", slices[0].localDate)
        assertEquals(22, slices[0].hourOfDay)
        assertEquals(30 * 60 * 1000L, slices[0].durationMs)

        assertEquals("2026-12-14", slices[1].localDate)
        assertEquals(23, slices[1].hourOfDay)
        assertEquals(60 * 60 * 1000L, slices[1].durationMs)

        assertEquals("2026-12-15", slices[2].localDate)
        assertEquals(0, slices[2].hourOfDay)
        assertEquals(60 * 60 * 1000L, slices[2].durationMs)

        assertTrue(slices.all { it.durationMs in 1L..3_600_000L })
    }

    @Test
    fun durationFormatting_precisionAndFloatingHybridFormats() {
        val dur = (1L * 3600L + 23L * 60L + 55L) * 1000L
        assertEquals("1h 23m 55s", TimeAndFormatUtils.formatDurationSeconds(dur))
        assertEquals("01:23:55", TimeAndFormatUtils.formatFloatingTimerDuration(dur, compact = false))
        assertEquals("1:23", TimeAndFormatUtils.formatFloatingTimerDuration(dur, compact = true))

        val subHour = (45L * 60L + 32L) * 1000L
        assertEquals("+45:32", TimeAndFormatUtils.formatFloatingTimerDuration(subHour, compact = true))
    }

    @Test
    fun keyboardFilter_detectsKeyboardsAndAllowsNormalApps() {
        assertTrue(InputMethodFilter.matchesKeyboardHeuristic("com.google.android.inputmethod.latin"))
        assertTrue(InputMethodFilter.matchesKeyboardHeuristic("com.samsung.android.honeyboard"))
        assertTrue(InputMethodFilter.matchesKeyboardHeuristic("com.touchtype.swiftkey"))
        assertTrue(InputMethodFilter.matchesKeyboardHeuristic("dev.patrickgold.florisboard"))
        assertTrue(InputMethodFilter.matchesKeyboardHeuristic("com.vendor.custom.ime.service"))

        assertFalse(InputMethodFilter.matchesKeyboardHeuristic("com.android.chrome"))
        assertFalse(InputMethodFilter.matchesKeyboardHeuristic("com.google.android.youtube"))
        assertFalse(InputMethodFilter.matchesKeyboardHeuristic("com.whatsapp"))
    }

    @Test
    fun sessionContinuity_strictTwoMinuteRuleAndSegmentIsolation() {
        val tEnd = 1_700_000_000_000L
        // Exactly 120 seconds -> RESUME_EXISTING
        val resumeDecision = SessionContinuityEngine.evaluateTransition(
            desiredType = SessionTypes.CHARGING,
            latestSameTypeSessionId = 42L,
            latestSameTypeEndTimeMs = tEnd,
            nowMs = tEnd + 120_000L
        )
        assertEquals(SessionContinuityEngine.Action.RESUME_EXISTING, resumeDecision.action)
        assertEquals(120_000L, resumeDecision.gapMs)

        // 120.001 seconds -> CREATE_NEW
        val newDecision = SessionContinuityEngine.evaluateTransition(
            desiredType = SessionTypes.CHARGING,
            latestSameTypeSessionId = 42L,
            latestSameTypeEndTimeMs = tEnd,
            nowMs = tEnd + 120_001L
        )
        assertEquals(SessionContinuityEngine.Action.CREATE_NEW, newDecision.action)

        // Direction resolution uses Android status & power source
        assertEquals(
            SessionTypes.CHARGING,
            SessionContinuityEngine.resolveChargingDirection(
                batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING,
                powerSource = "AC"
            )
        )
        assertEquals(
            SessionTypes.DISCHARGING,
            SessionContinuityEngine.resolveChargingDirection(
                batteryStatus = BatteryManager.BATTERY_STATUS_DISCHARGING,
                powerSource = "BATTERY"
            )
        )

        // Segment-isolated duration & mAh exclude opposite-direction interruption
        val isolatedDur = SessionContinuityEngine.computeSegmentIsolatedDurationMs(
            baseDurationMs = 600_000L, // 10 min before 90s unplug
            segmentStartMs = tEnd + 90_000L,
            nowMs = tEnd + 150_000L // +60s after reconnect
        )
        assertEquals(660_000L, isolatedDur)

        val isolatedMah = SessionContinuityEngine.computeSegmentIsolatedDeltaMah(
            baseDeltaMah = 500.0,
            segmentStartChargeMah = 2480.0, // lost 20 mAh during brief unplug
            currentChargeMah = 2580.0,      // gained 100 mAh after reconnect
            isCharging = true,
            fallbackAccumulatedMah = null
        )
        assertEquals(600.0, isolatedMah!!, 0.01)
    }

    @Test
    fun statisticalScreenOnEstimate_trimsOutliersBlendsTodayAndComputes100Pct() {
        val est = BatteryMathEngine.computeStatisticalScreenOnEstimates(
            // 20.0 W is an extreme outlier that IQR trimming removes
            historicalSessionScreenOnPowerW = listOf(2.0, 2.1, 1.9, 2.0, 2.0, 20.0),
            todayScreenOnPowerW = 2.0,
            todayScreenOnCoveredMs = 1_800_000L,
            remainingMah = 2500.0,
            batteryPct = 50,
            estimatedFullCapacityMah = 5000.0,
            designCapacityMah = 5000.0,
            currentVoltageV = 4.0
        )
        assertNotNull(est.statisticalScreenOnPowerW)
        assertEquals(2.0, est.statisticalScreenOnPowerW!!, 0.05)
        // Remaining: 2500 mAh * 4.0 V * 3.6 = 36,000 J / 2.0 W = 18,000 s = 5h
        assertEquals((5 * 3_600_000L).toDouble(), est.remainingScreenOnMs!!.toDouble(), 120_000.0)
        // 100% Charge: 5000 mAh * 3.85 V * 3.6 = 69,300 J / 2.0 W = 34,650 s = 9.625h
        assertEquals(34_650_000.0, est.fullChargeScreenOnMs!!.toDouble(), 300_000.0)

        // No data -> never fabricates
        val empty = BatteryMathEngine.computeStatisticalScreenOnEstimates(
            historicalSessionScreenOnPowerW = emptyList(),
            todayScreenOnPowerW = null,
            todayScreenOnCoveredMs = 0L,
            remainingMah = 2500.0,
            batteryPct = 50,
            estimatedFullCapacityMah = null,
            designCapacityMah = 5000.0,
            currentVoltageV = 4.0
        )
        assertNull(empty.statisticalScreenOnPowerW)
        assertNull(empty.remainingScreenOnMs)
        assertNull(empty.fullChargeScreenOnMs)
    }

    @Test
    fun dischargePowerLedger_enforcesStrict1MsTo10sIntervalAndMode3Eligibility() {
        val t0 = 1_700_000_000_000L
        var ledger = DischargePowerLedger()
        // Record 13 samples every 10s (12 valid 10s intervals = 120s coverage) at constant 2.0 W
        for (i in 0..12) {
            ledger = ledger.recordSample(sessionId = 7L, sampleEpochMs = t0 + i * 10_000L, powerW = 2.0)
        }
        assertEquals(12, ledger.validIntervals)
        assertEquals(120_000L, ledger.coveredMs)
        assertEquals(2.0, ledger.avgPowerW!!, 0.001)

        // Interval > 10,000 ms (e.g. 15,000 ms) must NOT be integrated
        ledger = ledger.recordSample(sessionId = 7L, sampleEpochMs = t0 + 135_000L, powerW = 8.0)
        assertEquals(12, ledger.validIntervals)
        assertEquals(120_000L, ledger.coveredMs)

        // Reset boundary on resume preserves history without integrating interruption
        ledger = ledger.resetBoundaryForResume(t0 + 200_000L)
        assertEquals(120_000L, ledger.coveredMs)

        // Mode 3 strict evaluation passes when all 8 conditions met
        val valid = BatteryMathEngine.evaluateDischargeSessionRemaining(
            isCharging = false,
            hasActiveDischargeSession = true,
            remainingMah = 1000.0,
            voltageV = 4.0,
            lastTelemetryEpochMs = t0 + 205_000L,
            nowMs = t0 + 210_000L,
            ledger = ledger
        )
        assertNull(valid.statusText)
        assertEquals(7_200_000L, valid.remainingMs!!)

        // Stale telemetry (> 30s) returns "—"
        val stale = BatteryMathEngine.evaluateDischargeSessionRemaining(
            isCharging = false,
            hasActiveDischargeSession = true,
            remainingMah = 1000.0,
            voltageV = 4.0,
            lastTelemetryEpochMs = t0 + 100_000L,
            nowMs = t0 + 210_000L,
            ledger = ledger
        )
        assertNull(stale.remainingMs)
        assertEquals("—", stale.statusText)

        // Charging returns "Charging"
        val charging = BatteryMathEngine.evaluateDischargeSessionRemaining(
            isCharging = true,
            hasActiveDischargeSession = true,
            remainingMah = 1000.0,
            voltageV = 4.0,
            lastTelemetryEpochMs = t0 + 205_000L,
            nowMs = t0 + 210_000L,
            ledger = ledger
        )
        assertEquals("Charging", charging.statusText)
    }

    @Test
    fun rollingPowerAndForegroundStreak_overlapWeightedAndGapJoined() {
        val now = 1_700_000_300_000L
        val intervals = listOf(
            // Half inside the 60s window: 30s inside, 60s total -> 180 J total -> 90 J inside
            RollingEnergyInterval(now - 90_000L, now - 30_000L, 180.0, false, true, "app.a"),
            // Fully inside 60s window: 30s, 30 J (1.0 W)
            RollingEnergyInterval(now - 30_000L, now, 30.0, false, true, "app.a")
        )
        // Over 60s window: (90 + 30) J / 60 s = 2.0 W
        val avg1m = BatteryMathEngine.computeRollingPowerWatts(intervals, now, 60_000L, "app.a")
        assertEquals(2.0, avg1m!!, 0.001)

        // Foreground power streak joins sessions separated by < 10 min and breaks at >= 10 min
        val slices = listOf(
            // Old session separated by 15 min -> excluded from active streak
            ForegroundSessionPowerSlice(now - 1_500_000L, now - 1_200_000L, 300_000L, 1500.0), // 5.0 W
            // Joined with live session (gap = 5 min < 10 min)
            ForegroundSessionPowerSlice(now - 360_000L, now - 330_000L, 30_000L, 60.0) // 2.0 W
        )
        val streakW = BatteryMathEngine.computeForegroundPowerStreakAvgW(
            recentSessionsAsc = slices,
            liveSessionStartMs = now - 30_000L,
            liveSessionEndMs = now,
            liveSessionEnergyJ = 60.0, // 2.0 W
            liveSessionDurationMs = 30_000L,
            fallbackAllTimeEnergyJ = 1620.0,
            fallbackAllTimeOnBatteryMs = 360_000L
        )
        assertEquals(2.0, streakW!!, 0.01)
    }

    @Test
    fun compressedProfile_roundTripsCleanly() {
        val base = 1_700_000_000_000L
        val samples = (0..10).map { i ->
            RawBatterySampleEntity(
                sessionId = 1L,
                timestamp = base + i * 10_000L,
                levelPct = 80 - i,
                chargeCounterUah = 3_000_000L - i * 20_000L,
                currentMicroAmps = -450_000L,
                voltageMv = 4000,
                powerWatts = 1.8,
                tempTenthsC = 325,
                isCharging = false,
                powerSource = "BATTERY",
                isScreenOn = i % 2 == 0,
                foregroundPackage = null
            )
        }
        val encoded = BatteryMathEngine.compressSessionProfile(samples)
        val decoded = BatteryMathEngine.decompressSessionProfile(encoded)
        assertEquals(samples.size, decoded.size)
        assertEquals(80, decoded.first().pct)
        assertEquals(70, decoded.last().pct)
        assertEquals(1.8, decoded.first().powerW, 0.01)
    }

    @Test
    fun appUsagePercentageOfScreenOnTime_exactFormulaAndZeroSafety() {
        // 30 min app / 2 hours SOT = 25.0%
        val pct = TwentyFourHourAnalyticsEngine.computeAppUsagePercentageOfSot(
            appForegroundMs = 1_800_000L,
            totalScreenOnMs = 7_200_000L
        )
        assertNotNull(pct)
        assertEquals(25.0, pct!!, 0.001)

        // Zero screen-on time returns null (never divides by zero)
        assertNull(TwentyFourHourAnalyticsEngine.computeAppUsagePercentageOfSot(60_000L, 0L))
    }

    @Test
    fun twentyFourHourProfileAndTimeline_exactAveragesTotalsAndDailyOnlyDistinction() {
        val tz = TimeZone.getTimeZone("UTC")
        // 4 inclusive calendar days: 2026-12-11, 2026-12-12, 2026-12-13, 2026-12-14
        val devRows = listOf(
            DateHourScreenRow("2026-12-12", 20, 3_600_000L), // 60m
            DateHourScreenRow("2026-12-13", 20, 3_600_000L), // 60m
            DateHourScreenRow("2026-12-14", 9, 1_200_000L)   // 20m
        )
        val dailyRows = listOf(
            // Daily-only historical date (no hourly rows)
            DailyDateScreenRow("2026-12-11", 5_400_000L),
            DailyDateScreenRow("2026-12-12", 3_600_000L),
            DailyDateScreenRow("2026-12-13", 3_600_000L),
            DailyDateScreenRow("2026-12-14", 1_200_000L)
        )

        val profile = TwentyFourHourAnalyticsEngine.buildUsageProfile(
            allHourlyDevice = devRows,
            allHourlyAppTotals = emptyList<DateHourAppTotalRow>(),
            allDailyRecords = dailyRows,
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-14",
            installEpochMs = 0L,
            tz = tz
        )
        assertEquals("2026-12-11", profile.startDate)
        assertEquals("2026-12-14", profile.endDate)
        assertEquals(4, profile.totalCalendarDays)
        assertEquals(1, profile.dailyOnlyDatesCount)
        assertEquals(20, profile.peakHour)
        assertEquals("20:00–21:00", profile.peakHourIntervalLabel)
        // Hour 20 total = 120m across 4 calendar days -> 30m average -> 0.50 of 60m bar!
        val h20 = profile.hours[20]
        assertTrue(h20.isPeak)
        assertEquals(1_800_000L, h20.averageScreenOnMs)
        assertEquals(0.5f, h20.barFractionOf60Min, 0.001f)

        // Part Two: Timeline for multi-day range (2026-12-12..2026-12-13) shows TOTAL 120m (not 60m avg) + Top 3 apps
        val appRows = (1..6).map { i ->
            HourlyAppInRangeRow(
                hourOfDay = 20,
                packageName = "com.app.$i",
                appName = "App $i",
                totalForegroundMs = (7 - i) * 100_000L,
                onBatteryForegroundMs = if (i <= 3) (7 - i) * 100_000L else 0L,
                attributedMah = if (i <= 2) i * 12.5 else null
            )
        }
        val timeline = TwentyFourHourAnalyticsEngine.buildTotalHourlyTimeline(
            startDate = "2026-12-12",
            endDate = "2026-12-13",
            hourlyDeviceInRange = devRows.filter { it.localDate in "2026-12-12".."2026-12-13" },
            hourlyAppsInRange = appRows,
            dailyRecordsInRange = dailyRows.filter { it.localDate in "2026-12-12".."2026-12-13" },
            todayDate = "2026-12-14",
            currentLocalHour = 10,
            todayLiveOpenHourlyMs = List(24) { 0L },
            liveActivePkg = null,
            liveActiveAppName = null,
            liveActiveSessionElapsedMs = 0L,
            liveActiveSessionOnBatMs = 0L,
            liveActiveSessionMah = null,
            appLabelResolver = { it },
            tz = tz
        )
        assertEquals(24, timeline.hours.size)
        assertEquals(2, timeline.dayCount)
        assertEquals(7_200_000L, timeline.hours[20].totalScreenOnMs)
        assertEquals(3, timeline.hours[20].topApps.size)
        assertNotNull(timeline.hours[20].topApps[0].attributedMah)
        assertNull(timeline.hours[20].topApps[2].attributedMah) // Never fabricates missing mAh!
        assertFalse(timeline.isDailyOnlyRecord)

        // Daily-only single date is transparently flagged without fabricating hourly durations
        val dailyOnlyTl = TwentyFourHourAnalyticsEngine.buildTotalHourlyTimeline(
            startDate = "2026-12-11",
            endDate = "2026-12-11",
            hourlyDeviceInRange = emptyList(),
            hourlyAppsInRange = emptyList(),
            dailyRecordsInRange = listOf(DailyDateScreenRow("2026-12-11", 5_400_000L)),
            todayDate = "2026-12-14",
            currentLocalHour = 10,
            todayLiveOpenHourlyMs = List(24) { 0L },
            liveActivePkg = null,
            liveActiveAppName = null,
            liveActiveSessionElapsedMs = 0L,
            liveActiveSessionOnBatMs = 0L,
            liveActiveSessionMah = null,
            appLabelResolver = { it },
            tz = tz
        )
        assertTrue(dailyOnlyTl.isDailyOnlyRecord)
        assertEquals(5_400_000L, dailyOnlyTl.dailyOnlyRecordedTotalMs)
        assertEquals(0L, dailyOnlyTl.totalScreenOnMs)
    }

    @Test
    fun sessionContinuity_startupRecoveryAfterAppClose_enforcesStrict120sRule() {
        val lastSeen = 1_700_000_000_000L

        // Same direction returns after 90s while app was closed -> RESUME_UNFINALIZED_IN_PLACE
        val resumeSame = SessionContinuityEngine.evaluateStartupRecovery(
            restoredSessionType = SessionTypes.CHARGING,
            lastObservedTimestampMs = lastSeen,
            currentDirection = SessionTypes.CHARGING,
            nowMs = lastSeen + 90_000L
        )
        assertEquals(SessionContinuityEngine.StartupAction.RESUME_UNFINALIZED_IN_PLACE, resumeSame.action)
        assertEquals(90_000L, resumeSame.unobservedGapMs)

        // Same direction returns after 121s while app was closed -> FINALIZE_STALE_AND_EVALUATE (new session)
        val staleSame = SessionContinuityEngine.evaluateStartupRecovery(
            restoredSessionType = SessionTypes.CHARGING,
            lastObservedTimestampMs = lastSeen,
            currentDirection = SessionTypes.CHARGING,
            nowMs = lastSeen + 121_000L
        )
        assertEquals(SessionContinuityEngine.StartupAction.FINALIZE_STALE_AND_EVALUATE, staleSame.action)

        // Direction flipped while app was closed (even 30s later) -> FINALIZE_STALE_AND_EVALUATE at lastSeen
        val flipped = SessionContinuityEngine.evaluateStartupRecovery(
            restoredSessionType = SessionTypes.CHARGING,
            lastObservedTimestampMs = lastSeen,
            currentDirection = SessionTypes.DISCHARGING,
            nowMs = lastSeen + 30_000L
        )
        assertEquals(SessionContinuityEngine.StartupAction.FINALIZE_STALE_AND_EVALUATE, flipped.action)

        // Broadcast direction hint overrides OEM sticky-intent lag
        assertEquals(
            SessionTypes.DISCHARGING,
            SessionContinuityEngine.resolveChargingDirection(
                batteryStatus = BatteryManager.BATTERY_STATUS_CHARGING,
                powerSource = "AC",
                broadcastDirectionHint = SessionTypes.DISCHARGING
            )
        )
    }

    @Test
    fun foregroundFilter_identifiesSystemUiAndLaunchersWhileAllowingRealApps() {
        assertTrue(InputMethodFilter.isIgnoredSystemUiPackage("com.android.systemui"))
        assertTrue(InputMethodFilter.isIgnoredSystemUiPackage("android"))
        assertFalse(InputMethodFilter.isIgnoredSystemUiPackage("com.aistudio.supremeon.kxqvzm"))

        assertTrue(InputMethodFilter.matchesLauncherHeuristic("com.google.android.apps.nexuslauncher"))
        assertTrue(InputMethodFilter.matchesLauncherHeuristic("com.sec.android.app.launcher"))
        assertTrue(InputMethodFilter.matchesLauncherHeuristic("com.miui.home"))
        assertTrue(InputMethodFilter.matchesLauncherHeuristic("com.android.launcher3"))
        assertFalse(InputMethodFilter.matchesLauncherHeuristic("com.aistudio.supremeon.kxqvzm"))
        assertFalse(InputMethodFilter.matchesLauncherHeuristic("com.google.android.youtube"))
    }

    @Test
    fun usbPortUsageCalculator_countsWiredChargingAndUsbPeripheralsExcludesWireless() {
        val usbEvents = listOf(
            com.example.data.db.UsbConnectionEventEntity(
                id = 1L,
                deviceKey = "usb_dac",
                attachedAt = 1000L,
                detachedAt = 5000L,
                localDate = "2026-12-14",
                durationMs = 4000L,
                isEstimatedDisconnect = false
            )
        )
        val powerEvents = listOf(
            com.example.data.db.ExternalPowerEventEntity(
                id = 10L,
                powerSource = com.example.data.db.PowerSources.AC,
                startTime = 2000L,
                endTime = 8000L,
                localDate = "2026-12-14",
                initialPct = 40,
                finalPct = 55,
                durationMs = 6000L,
                avgPowerW = 18.0,
                energyJ = 100.0
            ),
            com.example.data.db.ExternalPowerEventEntity(
                id = 11L,
                powerSource = com.example.data.db.PowerSources.USB,
                startTime = 9000L,
                endTime = null,
                localDate = "2026-12-14",
                initialPct = 55,
                finalPct = 60,
                durationMs = 1000L,
                avgPowerW = 5.0,
                energyJ = 5.0
            ),
            com.example.data.db.ExternalPowerEventEntity(
                id = 12L,
                powerSource = com.example.data.db.PowerSources.WIRELESS,
                startTime = 11000L,
                endTime = 15000L,
                localDate = "2026-12-14",
                initialPct = 60,
                finalPct = 70,
                durationMs = 4000L,
                avgPowerW = 10.0,
                energyJ = 40.0
            )
        )

        val summary = com.example.domain.UsbPortUsageCalculator.computeSummary(
            usbEvents = usbEvents,
            powerEvents = powerEvents,
            periodIndex = 0, // Today
            todayStartDate = "2026-12-14",
            weekStartDate = "2026-12-08",
            monthStartDate = "2026-12-01"
        )
        // 1 USB peripheral + 2 wired charging (AC + USB) = 3 physical USB port uses (wireless excluded)
        assertEquals(3, summary.filterTotalUses)
        assertEquals(2, summary.filterWiredChargingUses)
        assertEquals(1, summary.filterUsbPeripheralUses)
        assertEquals(1, summary.activeWiredChargingCount)
        assertEquals(0, summary.activeUsbPeripheralCount)
        assertEquals(1, summary.activeTotalCount)
    }

    @Test
    fun overlayDisplayFormatter_supportsValueOnlyValueUnitAndIconValueUnit() {
        val parts = com.example.overlay.FormattedMetricParts("2.14", " W")
        assertEquals(
            "2.14",
            com.example.overlay.OverlayDisplayFormatter.format("⚡", parts, com.example.overlay.InfoDisplayStyle.VALUE_ONLY)
        )
        assertEquals(
            "2.14 W",
            com.example.overlay.OverlayDisplayFormatter.format("⚡", parts, com.example.overlay.InfoDisplayStyle.VALUE_UNIT)
        )
        assertEquals(
            "⚡ 2.14 W",
            com.example.overlay.OverlayDisplayFormatter.format("⚡", parts, com.example.overlay.InfoDisplayStyle.ICON_VALUE_UNIT)
        )

        // Legacy style keys migrate safely
        assertEquals(com.example.overlay.InfoDisplayStyle.VALUE_UNIT, com.example.overlay.InfoDisplayStyle.fromKey("WORDS_VALUE"))
        assertEquals(com.example.overlay.InfoDisplayStyle.ICON_VALUE_UNIT, com.example.overlay.InfoDisplayStyle.fromKey("SYMBOL_VALUE"))
    }

    @Test
    fun sessionContinuity_unfinalizedSessionOnRestart_resumesWithin120sAndNeverSplits() {
        val startMs = 1_700_000_000_000L // e.g., 21:48:01
        val lastSampleMs = startMs + 27_000L // 21:48:28 (Dur 27s, unfinalized -> endTime == null)
        val reopenWithinWindowMs = lastSampleMs + 6_000L // 21:48:34 (6s later <= 120s)

        val effectiveEnd = SessionContinuityEngine.resolveEffectiveLastTimestampMs(
            startTimeMs = startMs,
            endTimeMs = null,
            durationMs = 27_000L,
            totalGapMs = 0L,
            latestSampleTimestampMs = lastSampleMs,
            nowMs = reopenWithinWindowMs
        )
        assertEquals(lastSampleMs, effectiveEnd)

        // Both startup recovery AND transition evaluation MUST resume the same session (never create new!)
        val startup = SessionContinuityEngine.evaluateStartupRecovery(
            restoredSessionType = SessionTypes.DISCHARGING,
            lastObservedTimestampMs = effectiveEnd,
            currentDirection = SessionTypes.DISCHARGING,
            nowMs = reopenWithinWindowMs
        )
        assertEquals(SessionContinuityEngine.StartupAction.RESUME_UNFINALIZED_IN_PLACE, startup.action)
        assertEquals(6_000L, startup.unobservedGapMs)

        val transition = SessionContinuityEngine.evaluateTransition(
            desiredType = SessionTypes.DISCHARGING,
            latestSameTypeSessionId = 99L,
            latestSameTypeEndTimeMs = effectiveEnd,
            nowMs = reopenWithinWindowMs
        )
        assertEquals(SessionContinuityEngine.Action.RESUME_EXISTING, transition.action)
        assertEquals(6_000L, transition.gapMs)

        // Reopen after 121s (> 120s) MUST finalize stale and create a new session
        val reopenAfterWindowMs = lastSampleMs + 121_000L
        val staleStartup = SessionContinuityEngine.evaluateStartupRecovery(
            restoredSessionType = SessionTypes.DISCHARGING,
            lastObservedTimestampMs = effectiveEnd,
            currentDirection = SessionTypes.DISCHARGING,
            nowMs = reopenAfterWindowMs
        )
        assertEquals(SessionContinuityEngine.StartupAction.FINALIZE_STALE_AND_EVALUATE, staleStartup.action)

        val staleTransition = SessionContinuityEngine.evaluateTransition(
            desiredType = SessionTypes.DISCHARGING,
            latestSameTypeSessionId = 99L,
            latestSameTypeEndTimeMs = effectiveEnd,
            nowMs = reopenAfterWindowMs
        )
        assertEquals(SessionContinuityEngine.Action.CREATE_NEW, staleTransition.action)

        // Previously resumed session without raw sample fallback still accounts for totalGapMs
        val fallbackEnd = SessionContinuityEngine.resolveEffectiveLastTimestampMs(
            startTimeMs = startMs,
            endTimeMs = null,
            durationMs = 60_000L,
            totalGapMs = 20_000L,
            latestSampleTimestampMs = null,
            nowMs = startMs + 90_000L
        )
        assertEquals(startMs + 80_000L, fallbackEnd)
    }

    @Test
    fun chargingPowerBreakdown_screenOffAndSafetyCap80And100PlateausExcludedFromAverages() {
        val t0 = 1_700_000_000_000L
        val samples80 = mutableListOf<RawBatterySampleEntity>()

        // Phase 1: 2 min screen-on charging at 10.0 W (40% -> 46%) every 10s (13 samples: 0..12)
        for (i in 0..12) {
            samples80.add(
                RawBatterySampleEntity(
                    sessionId = 10L,
                    timestamp = t0 + i * 10_000L,
                    levelPct = 40 + (i / 2),
                    chargeCounterUah = 1_600_000L + i * 20_000L,
                    currentMicroAmps = 2_500_000L,
                    voltageMv = 4000,
                    powerWatts = 10.0,
                    tempTenthsC = 320,
                    isCharging = true,
                    powerSource = "AC",
                    isScreenOn = true,
                    foregroundPackage = null
                )
            )
        }
        // Phase 2: 10 min screen-off active charging at 16.0 W (47% -> 80%) every 10s (60 samples: 13..72)
        val p2Start = t0 + 130_000L
        for (i in 0 until 60) {
            val pct = (47 + (i * 33) / 59).coerceAtMost(80)
            samples80.add(
                RawBatterySampleEntity(
                    sessionId = 10L,
                    timestamp = p2Start + i * 10_000L,
                    levelPct = pct,
                    chargeCounterUah = 1_860_000L + i * 22_000L,
                    currentMicroAmps = 4_000_000L,
                    voltageMv = 4000,
                    powerWatts = if (i % 2 == 0) 15.0 else 17.0,
                    tempTenthsC = 340,
                    isCharging = true,
                    powerSource = "AC",
                    isScreenOn = false,
                    foregroundPackage = null
                )
            )
        }
        // Phase 3: 10 min plugged-in at 80% battery safety cap (0.0 W / null with 0 mA / minor 79<->80% oscillation)
        val p3Start = p2Start + 600_000L
        for (i in 0..60) {
            samples80.add(
                RawBatterySampleEntity(
                    sessionId = 10L,
                    timestamp = p3Start + i * 10_000L,
                    levelPct = if (i % 15 == 0) 79 else 80,
                    chargeCounterUah = 3_158_000L,
                    currentMicroAmps = 0L,
                    voltageMv = 4150,
                    powerWatts = if (i % 5 == 0) null else 0.0,
                    tempTenthsC = 300,
                    isCharging = true,
                    powerSource = "AC",
                    isScreenOn = false,
                    foregroundPackage = null
                )
            )
        }

        val bd80 = BatteryMathEngine.computeSessionPowerBreakdown(samples80, isCharging = true)
        assertNotNull(bd80.screenOnAvgW)
        assertNotNull(bd80.screenOffMinW)
        assertNotNull(bd80.screenOffAvgW)
        assertNotNull(bd80.screenOffMaxW)
        // With interval-start ownership (prev.isScreenOn), [t0+120s, t0+130s] (10W->15W, avg 12.5W)
        // belongs to screen-ON: (12 * 10.0 + 1 * 12.5) / 13 = 10.1923 W
        assertEquals(132.5 / 13.0, bd80.screenOnAvgW!!, 0.05)
        assertEquals(15.0, bd80.screenOffMinW!!, 0.01)
        assertEquals(17.0, bd80.screenOffMaxW!!, 0.01)
        assertEquals(16.0, bd80.screenOffAvgW!!, 0.15)
        // Overall min/avg must exclude 0W plateau at 80%
        assertEquals(10.0, bd80.overallMinW!!, 0.01)
        assertTrue(bd80.overallAvgW!! > 14.0)
        assertTrue(bd80.plateauExcludedMs >= 590_000L)
        assertTrue((bd80.activeCurrentMa ?: 0.0) > 3_400.0)

        // 100% charged and still plugged in -> 100% low-power time excluded from averages
        val samples100 = mutableListOf<RawBatterySampleEntity>()
        for (i in 0 until 60) {
            samples100.add(
                RawBatterySampleEntity(
                    sessionId = 11L,
                    timestamp = t0 + i * 10_000L,
                    levelPct = (85 + i / 4).coerceAtMost(99),
                    chargeCounterUah = 3_400_000L + i * 10_000L,
                    currentMicroAmps = 3_000_000L,
                    voltageMv = 4000,
                    powerWatts = 12.0,
                    tempTenthsC = 320,
                    isCharging = true,
                    powerSource = "AC",
                    isScreenOn = false,
                    foregroundPackage = null
                )
            )
        }
        val p100Start = t0 + 600_000L
        for (i in 0..90) { // 15 min plugged in at 100% with 0.1 W trickle
            samples100.add(
                RawBatterySampleEntity(
                    sessionId = 11L,
                    timestamp = p100Start + i * 10_000L,
                    levelPct = 100,
                    chargeCounterUah = 4_000_000L,
                    currentMicroAmps = 25_000L,
                    voltageMv = 4200,
                    powerWatts = 0.105,
                    tempTenthsC = 290,
                    isCharging = true,
                    powerSource = "AC",
                    isScreenOn = false,
                    foregroundPackage = null
                )
            )
        }
        val bd100 = BatteryMathEngine.computeSessionPowerBreakdown(samples100, isCharging = true)
        assertTrue(bd100.plateauExcludedMs >= 890_000L)
        assertEquals(12.0, bd100.screenOffMinW!!, 0.01)
        assertEquals(12.0, bd100.screenOffAvgW!!, 0.05)
        assertEquals(12.0, bd100.overallAvgW!!, 0.05)

        // Slow active USB charging (76% -> 84%, gaining 300 mAh at 2.0 W) must NOT be excluded as plateau
        val slowUsb = (0..60).map { i ->
            RawBatterySampleEntity(
                sessionId = 12L,
                timestamp = t0 + i * 20_000L,
                levelPct = 76 + (i * 8) / 60,
                chargeCounterUah = 3_000_000L + i * 5_000L,
                currentMicroAmps = 500_000L,
                voltageMv = 4000,
                powerWatts = 2.0,
                tempTenthsC = 310,
                isCharging = true,
                powerSource = "USB",
                isScreenOn = false,
                foregroundPackage = null
            )
        }
        val bdSlow = BatteryMathEngine.computeSessionPowerBreakdown(slowUsb, isCharging = true)
        assertEquals(0L, bdSlow.plateauExcludedMs)
        assertEquals(2.0, bdSlow.screenOffAvgW!!, 0.01)
    }

    @Test
    fun sessionContinuity_safetyCapZeroCurrentWhilePluggedInStaysCharging() {
        assertEquals(
            SessionTypes.CHARGING,
            SessionContinuityEngine.resolveChargingDirection(
                batteryStatus = BatteryManager.BATTERY_STATUS_DISCHARGING,
                powerSource = "AC",
                currentMicroAmps = 0L,
                currentSessionType = SessionTypes.CHARGING
            )
        )
        assertEquals(
            SessionTypes.DISCHARGING,
            SessionContinuityEngine.resolveChargingDirection(
                batteryStatus = BatteryManager.BATTERY_STATUS_DISCHARGING,
                powerSource = "AC",
                currentMicroAmps = 0L,
                currentSessionType = SessionTypes.CHARGING,
                broadcastDirectionHint = SessionTypes.DISCHARGING
            )
        )
    }

    @Test
    fun floatingTimerDefaults_matchScreenshotAndModePrefixesABcd() {
        val defaults = com.example.data.prefs.SupremeSettings()
        assertEquals(com.example.overlay.InfoDisplayStyle.VALUE_ONLY.key, defaults.timerDisplayStyle)
        assertEquals(com.example.overlay.TimerTimeFormat.HYBRID.key, defaults.timerTimeFormat)
        assertTrue(defaults.timerCompactFormat)
        assertTrue(defaults.timerDischargeMeterEnabled)
        assertFalse(defaults.timerMahMeterEnabled)
        assertEquals(10f, defaults.timerTextSizeSp, 0.001f)
        assertEquals(1.0f, defaults.timerOpacity, 0.001f)
        assertTrue(defaults.timerBgEnabled)

        assertEquals(com.example.overlay.TimerRowField.WHOLE_DEVICE_DISCHARGE_TODAY.key, defaults.timerMode1Row1)
        assertEquals(com.example.overlay.TimerRowField.SCREEN_TIME_TODAY.key, defaults.timerMode1Row2)
        assertEquals(com.example.overlay.TimerRowField.AVG_TOTAL_POWER_TODAY_SCREEN_ON.key, defaults.timerMode1Row3)
        assertEquals(com.example.overlay.TimerRowField.EST_SCREEN_ON_REMAINING.key, defaults.timerMode1Row4)

        assertEquals(com.example.overlay.TimerRowField.CURRENT_APP_BATTERY_TODAY.key, defaults.timerMode2Row1)
        assertEquals(com.example.overlay.TimerRowField.CURRENT_APP_USAGE_TODAY.key, defaults.timerMode2Row2)
        assertEquals(com.example.overlay.TimerRowField.CURRENT_APP_AVG_POWER_TODAY.key, defaults.timerMode2Row3)
        assertEquals(com.example.overlay.TimerRowField.EST_CURRENT_APP_REMAINING.key, defaults.timerMode2Row4)

        assertEquals("a 959", com.example.overlay.OverlayDisplayFormatter.formatTimerRow1(1, "959"))
        assertEquals("b 184", com.example.overlay.OverlayDisplayFormatter.formatTimerRow1(2, "184"))
        assertEquals("c 147", com.example.overlay.OverlayDisplayFormatter.formatTimerRow1(3, "147"))
        assertEquals("d 62", com.example.overlay.OverlayDisplayFormatter.formatTimerRow1(4, "62"))
    }

    @Test
    fun autoCornerShift_usesExactZeroAndHundredPercentEdgePositions() {
        val screenW = 1080
        val screenH = 2400
        val winW = 280
        val winH = 220
        val availX = screenW - winW
        val availY = screenH - winH

        // Corner 0 (Bottom-Right) matches manual X=100%, Y=100%
        assertEquals(
            availX to availY,
            com.example.overlay.OverlayPositionCalculator.computeInfoWindowTargetPx(
                screenW, screenH, winW, winH,
                autoCornerShift = true, currentCorner = 0, manualPosXPct = 48, manualPosYPct = 34
            )
        )
        // Corner 1 (Top-Right) matches manual X=100%, Y=0%
        assertEquals(
            availX to 0,
            com.example.overlay.OverlayPositionCalculator.computeInfoWindowTargetPx(
                screenW, screenH, winW, winH,
                autoCornerShift = true, currentCorner = 1, manualPosXPct = 48, manualPosYPct = 34
            )
        )
        // Corner 2 (Top-Left) matches manual X=0%, Y=0%
        assertEquals(
            0 to 0,
            com.example.overlay.OverlayPositionCalculator.computeInfoWindowTargetPx(
                screenW, screenH, winW, winH,
                autoCornerShift = true, currentCorner = 2, manualPosXPct = 48, manualPosYPct = 34
            )
        )
        // Corner 3 (Bottom-Left) matches manual X=0%, Y=100%
        assertEquals(
            0 to availY,
            com.example.overlay.OverlayPositionCalculator.computeInfoWindowTargetPx(
                screenW, screenH, winW, winH,
                autoCornerShift = true, currentCorner = 3, manualPosXPct = 48, manualPosYPct = 34
            )
        )
    }

    @Test
    fun twentyFourHourProfile_excludesDeletedAndEmptyDates() {
        val tz = TimeZone.getTimeZone("UTC")
        // App installed yesterday (2026-12-14), user deleted yesterday and kept only 2026-12-15 (today),
        // plus an empty 0ms row for 2026-12-13.
        val installMs = TimeAndFormatUtils.parseLocalDateStartMs("2026-12-14", tz) + 3_600_000L
        val todaySotMs = 2_384_000L // 39m 44s
        val profile = TwentyFourHourAnalyticsEngine.buildUsageProfile(
            allHourlyDevice = listOf(
                DateHourScreenRow("2026-12-13", 10, 0L),
                DateHourScreenRow("2026-12-15", 0, todaySotMs)
            ),
            allHourlyAppTotals = emptyList(),
            allDailyRecords = listOf(
                DailyDateScreenRow("2026-12-13", 0L),
                DailyDateScreenRow("2026-12-15", todaySotMs)
            ),
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-15",
            installEpochMs = installMs,
            tz = tz
        )
        assertEquals("2026-12-15", profile.startDate)
        assertEquals("2026-12-15", profile.endDate)
        assertEquals(1, profile.totalCalendarDays)
        assertEquals(todaySotMs, profile.averageDailyScreenOnMs)
        assertEquals(todaySotMs, profile.hours[0].averageScreenOnMs)

        // Gap day between two active dates (2026-12-12 and 2026-12-15) must NOT be counted
        val gapProfile = TwentyFourHourAnalyticsEngine.buildUsageProfile(
            allHourlyDevice = listOf(
                DateHourScreenRow("2026-12-12", 8, 1_800_000L), // 30m
                DateHourScreenRow("2026-12-15", 8, 3_600_000L)  // 60m
            ),
            allHourlyAppTotals = emptyList(),
            allDailyRecords = listOf(
                DailyDateScreenRow("2026-12-12", 1_800_000L),
                DailyDateScreenRow("2026-12-13", 0L),
                DailyDateScreenRow("2026-12-15", 3_600_000L)
            ),
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-15",
            installEpochMs = installMs,
            tz = tz
        )
        assertEquals("2026-12-12", gapProfile.startDate)
        assertEquals("2026-12-15", gapProfile.endDate)
        assertEquals(2, gapProfile.totalCalendarDays)
        assertEquals(2_700_000L, gapProfile.averageDailyScreenOnMs) // (30m + 60m) / 2 = 45m
        assertEquals(2_700_000L, gapProfile.hours[8].averageScreenOnMs)
    }

    @Test
    fun metricBasedUsageProfileAndTimeline_adaptCleanlyForTimeBatteryAndNetwork() {
        val tz = TimeZone.getTimeZone("UTC")
        // Zero-safe percentage share
        assertNull(TwentyFourHourAnalyticsEngine.computePercentageShare(50.0, 0.0))
        assertEquals(25.0, TwentyFourHourAnalyticsEngine.computePercentageShare(25.0, 100.0)!!, 0.001)
        assertEquals(100.0, TwentyFourHourAnalyticsEngine.computePercentageShare(150.0, 100.0)!!, 0.001)

        val devRows = listOf(
            com.example.data.db.DateHourDeviceMetricRow(
                localDate = "2026-12-14",
                hourOfDay = 14,
                screenOnMs = 1_800_000L,
                wholeDeviceDischargeMah = 200.0,
                appAttributedMah = 180.0,
                totalEnergyJ = 2800.0,
                wifiRxBytes = 80_000_000L,
                wifiTxBytes = 20_000_000L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            ),
            com.example.data.db.DateHourDeviceMetricRow(
                localDate = "2026-12-15",
                hourOfDay = 14,
                screenOnMs = 3_600_000L,
                wholeDeviceDischargeMah = 400.0,
                appAttributedMah = 360.0,
                totalEnergyJ = 5600.0,
                wifiRxBytes = 150_000_000L,
                wifiTxBytes = 50_000_000L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            )
        )
        val dailyRows = listOf(
            com.example.data.db.DailyDateMetricRow("2026-12-14", 1_800_000L, 200.0, 180.0, 2800.0, 80_000_000L, 20_000_000L, 0L, 0L),
            com.example.data.db.DailyDateMetricRow("2026-12-15", 3_600_000L, 400.0, 360.0, 5600.0, 150_000_000L, 50_000_000L, 0L, 0L)
        )

        // Battery Used profile: total 600 mAh across 2 days -> avg 300 mAh/day, peak hour 14
        val batProfile = TwentyFourHourAnalyticsEngine.buildMetricUsageProfile(
            metric = com.example.domain.UsageMetricFilter.BATTERY_USED,
            allHourlyDevice = devRows,
            allHourlyAppTotals = emptyList(),
            allDailyRecords = dailyRows,
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-15",
            currentLocalHour = 15,
            tz = tz
        )
        assertEquals(2, batProfile.totalCalendarDays)
        assertEquals(300.0, batProfile.averageDailyValue, 0.01)
        assertEquals(14, batProfile.peakHour)
        assertEquals(300.0, batProfile.hours[14].averageValue, 0.01)
        assertEquals(100.0, batProfile.hours[14].shareOfTotalPct, 0.01)
        assertEquals(1.0f, batProfile.hours[14].barFraction, 0.001f)

        // Network Used profile: total 300 MB across 2 days -> avg 150 MB/day
        val netProfile = TwentyFourHourAnalyticsEngine.buildMetricUsageProfile(
            metric = com.example.domain.UsageMetricFilter.NETWORK_USED,
            allHourlyDevice = devRows,
            allHourlyAppTotals = emptyList(),
            allDailyRecords = dailyRows,
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-15",
            currentLocalHour = 15,
            tz = tz
        )
        assertEquals(150_000_000.0, netProfile.averageDailyValue, 1.0)
        assertEquals(14, netProfile.peakHour)

        // Timeline ranking adapts by metric: App A has more screen time, App B drains more battery, App C uses more network
        val appMetrics = listOf(
            com.example.data.db.HourlyAppMetricInRangeRow(
                hourOfDay = 14, packageName = "app.a", appName = "App A",
                totalForegroundMs = 1_500_000L, onBatteryForegroundMs = 1_500_000L,
                attributedMah = 50.0, attributedEnergyJ = 700.0,
                wifiRxBytes = 5_000_000L, wifiTxBytes = 1_000_000L, mobileRxBytes = 0L, mobileTxBytes = 0L
            ),
            com.example.data.db.HourlyAppMetricInRangeRow(
                hourOfDay = 14, packageName = "app.b", appName = "App B",
                totalForegroundMs = 600_000L, onBatteryForegroundMs = 600_000L,
                attributedMah = 280.0, attributedEnergyJ = 3900.0,
                wifiRxBytes = 10_000_000L, wifiTxBytes = 2_000_000L, mobileRxBytes = 0L, mobileTxBytes = 0L
            ),
            com.example.data.db.HourlyAppMetricInRangeRow(
                hourOfDay = 14, packageName = "app.c", appName = "App C",
                totalForegroundMs = 0L, onBatteryForegroundMs = 0L,
                attributedMah = null, attributedEnergyJ = null,
                wifiRxBytes = 120_000_000L, wifiTxBytes = 30_000_000L, mobileRxBytes = 0L, mobileTxBytes = 0L
            )
        )

        val batTimeline = TwentyFourHourAnalyticsEngine.buildMetricHourlyTimeline(
            metric = com.example.domain.UsageMetricFilter.BATTERY_USED,
            startDate = "2026-12-15",
            endDate = "2026-12-15",
            hourlyDeviceInRange = devRows.filter { it.localDate == "2026-12-15" },
            hourlyAppsInRange = appMetrics,
            dailyRecordsInRange = dailyRows.filter { it.localDate == "2026-12-15" },
            todayDate = "2026-12-15",
            currentLocalHour = 15,
            todayLiveOpenHourlyMs = List(24) { 0L },
            liveActivePkg = null,
            liveActiveAppName = null,
            liveActiveSessionElapsedMs = 0L,
            liveActiveSessionOnBatMs = 0L,
            liveActiveSessionMah = null,
            liveActiveSessionEnergyJ = null,
            appLabelResolver = { it },
            tz = tz
        )
        // App B ranks #1 in Battery mode; App C (0 mAh) is excluded from Battery ranking
        assertEquals(2, batTimeline.hours[14].topApps.size)
        assertEquals("app.b", batTimeline.hours[14].topApps[0].packageName)
        assertEquals(400.0, batTimeline.hours[14].totalValue, 0.01)

        val netTimeline = TwentyFourHourAnalyticsEngine.buildMetricHourlyTimeline(
            metric = com.example.domain.UsageMetricFilter.NETWORK_USED,
            startDate = "2026-12-15",
            endDate = "2026-12-15",
            hourlyDeviceInRange = devRows.filter { it.localDate == "2026-12-15" },
            hourlyAppsInRange = appMetrics,
            dailyRecordsInRange = dailyRows.filter { it.localDate == "2026-12-15" },
            todayDate = "2026-12-15",
            currentLocalHour = 15,
            todayLiveOpenHourlyMs = List(24) { 0L },
            liveActivePkg = null,
            liveActiveAppName = null,
            liveActiveSessionElapsedMs = 0L,
            liveActiveSessionOnBatMs = 0L,
            liveActiveSessionMah = null,
            liveActiveSessionEnergyJ = null,
            appLabelResolver = { it },
            tz = tz
        )
        // App C (background network app with 0ms screen time) ranks #1 in Network mode
        assertEquals(3, netTimeline.hours[14].topApps.size)
        assertEquals("app.c", netTimeline.hours[14].topApps[0].packageName)
        assertEquals(200_000_000.0, netTimeline.hours[14].totalValue, 1.0)

        // All mode preserves all three metric totals simultaneously and includes all active apps
        val allProfile = TwentyFourHourAnalyticsEngine.buildMetricUsageProfile(
            metric = com.example.domain.UsageMetricFilter.ALL,
            allHourlyDevice = devRows,
            allHourlyAppTotals = emptyList(),
            allDailyRecords = dailyRows,
            todayLiveOpenHourlyMs = List(24) { 0L },
            todayDate = "2026-12-15",
            currentLocalHour = 15,
            tz = tz
        )
        assertEquals(com.example.domain.UsageMetricFilter.ALL, allProfile.metric)
        assertEquals(2_700_000.0, allProfile.avgDailyTimeMs, 1.0)
        assertEquals(300.0, allProfile.avgDailyBatteryMah, 0.01)
        assertEquals(150_000_000.0, allProfile.avgDailyNetworkBytes, 1.0)
        assertEquals(2_700_000.0, allProfile.hours[14].avgTimeMs, 1.0)
        assertEquals(300.0, allProfile.hours[14].avgBatteryMah, 0.01)
        assertEquals(150_000_000.0, allProfile.hours[14].avgNetworkBytes, 1.0)

        val allTimeline = TwentyFourHourAnalyticsEngine.buildMetricHourlyTimeline(
            metric = com.example.domain.UsageMetricFilter.ALL,
            startDate = "2026-12-15",
            endDate = "2026-12-15",
            hourlyDeviceInRange = devRows.filter { it.localDate == "2026-12-15" },
            hourlyAppsInRange = appMetrics,
            dailyRecordsInRange = dailyRows.filter { it.localDate == "2026-12-15" },
            todayDate = "2026-12-15",
            currentLocalHour = 15,
            todayLiveOpenHourlyMs = List(24) { 0L },
            liveActivePkg = null,
            liveActiveAppName = null,
            liveActiveSessionElapsedMs = 0L,
            liveActiveSessionOnBatMs = 0L,
            liveActiveSessionMah = null,
            liveActiveSessionEnergyJ = null,
            appLabelResolver = { it },
            tz = tz
        )
        assertEquals(3_600_000.0, allTimeline.totalTimeMs, 1.0)
        assertEquals(400.0, allTimeline.totalBatteryMah, 0.01)
        assertEquals(200_000_000.0, allTimeline.totalNetworkBytes, 1.0)
        assertEquals(3, allTimeline.hours[14].topApps.size)
        assertEquals("app.a", allTimeline.hours[14].topApps[0].packageName) // primary sort: Time
        assertEquals(
            com.example.ui.viewmodel.UsageSortOption.FOREGROUND_TIME,
            com.example.ui.viewmodel.UsageSortOption.defaultFor(com.example.domain.UsageMetricFilter.ALL)
        )
        assertTrue(
            com.example.ui.viewmodel.UsageSortOption.optionsFor(com.example.domain.UsageMetricFilter.ALL).containsAll(
                listOf(
                    com.example.ui.viewmodel.UsageSortOption.FOREGROUND_TIME,
                    com.example.ui.viewmodel.UsageSortOption.BATTERY_MAH,
                    com.example.ui.viewmodel.UsageSortOption.NETWORK_TOTAL
                )
            )
        )
    }

    @Test
    fun testCurrentMaToPerSecondMahFormatting() {
        assertEquals(1.0, TimeAndFormatUtils.currentMaToMahPerSec(3600.0), 1e-9)
        assertEquals(317.0 / 3600.0, TimeAndFormatUtils.currentMaToMahPerSec(317.0), 1e-9)
        assertEquals("0.088 mAh", TimeAndFormatUtils.formatCurrentMa(317.0))
        assertEquals("0.061 mAh", TimeAndFormatUtils.formatCurrentMa(220.0))
        assertEquals("-0.088 mAh", TimeAndFormatUtils.formatCurrentMa(-317.0))
        assertEquals("1.000 mAh", TimeAndFormatUtils.formatCurrentMa(3600.0))
        assertEquals("0.000 mAh", TimeAndFormatUtils.formatCurrentMa(-0.5))
        assertEquals("Unavailable", TimeAndFormatUtils.formatCurrentMa(null))
        assertEquals("0.088", TimeAndFormatUtils.formatCurrentPerSecValue(317.0))
    }

    @Test
    fun testSessionPowerBreakdownAndScreenSplitRates() {
        val base = 1_700_000_000_000L
        // 30 minutes Screen-On @ 600 mA (300 mAh, 2.4 W), then 30 minutes Screen-Off @ 100 mA (50 mAh, 0.4 W)
        // Use 30s steps within MAX_VALID_INTEGRATION_GAP_MS (120s)
        val samples = mutableListOf<RawBatterySampleEntity>()
        for (i in 0..120) {
            val isScreenOn = i <= 60
            val currentUa = if (isScreenOn) -600_000L else -100_000L
            val powerW = if (isScreenOn) 2.4 else 0.4
            samples.add(
                RawBatterySampleEntity(
                    sessionId = 99L,
                    timestamp = base + i * 30_000L,
                    levelPct = 80 - (i / 15),
                    chargeCounterUah = 4_000_000L - i * 3_000L,
                    currentMicroAmps = currentUa,
                    voltageMv = 4000,
                    powerWatts = powerW,
                    tempTenthsC = if (isScreenOn) 340 else 280,
                    isCharging = false,
                    powerSource = "BATTERY",
                    isScreenOn = isScreenOn,
                    foregroundPackage = if (isScreenOn) "app.video" else null
                )
            )
        }

        val breakdown = BatteryMathEngine.computeSessionPowerBreakdown(samples, isCharging = false)
        assertNotNull(breakdown.screenOnMah)
        assertNotNull(breakdown.screenOffMah)
        assertEquals(300.0, breakdown.screenOnMah!!, 15.0)
        assertEquals(50.0, breakdown.screenOffMah!!, 15.0)
        assertEquals(600.0, breakdown.screenOnRateMahPerHr!!, 20.0)
        assertEquals(100.0, breakdown.screenOffRateMahPerHr!!, 20.0)
        assertEquals(28.0, breakdown.minTempC!!, 0.1)
        assertEquals(34.0, breakdown.maxTempC!!, 0.1)
        assertEquals(600.0, breakdown.peakCurrentMa!!, 0.1)

        val sess = com.example.data.db.BatterySessionEntity(
            id = 99L,
            sessionType = SessionTypes.DISCHARGING,
            startTime = base,
            endTime = base + 3_600_000L,
            localDate = "2026-12-15",
            initialPct = 80,
            finalPct = 72,
            initialChargeMah = 4000.0,
            finalChargeMah = 3650.0,
            deltaMah = 350.0,
            durationMs = 3_600_000L,
            activeDurationMs = 3_600_000L,
            screenOnMs = 1_800_000L,
            screenOffMs = 1_800_000L,
            screenOnMah = breakdown.screenOnMah,
            screenOffMah = breakdown.screenOffMah,
            screenOnEnergyJ = breakdown.screenOnEnergyJ,
            screenOffEnergyJ = breakdown.screenOffEnergyJ,
            powerSource = "BATTERY",
            avgCurrentMa = 350.0,
            avgPowerW = 1.4,
            minPowerW = breakdown.overallMinW,
            maxPowerW = breakdown.overallMaxW,
            screenOnMinPowerW = breakdown.screenOnMinW,
            screenOnAvgPowerW = breakdown.screenOnAvgW,
            screenOnMaxPowerW = breakdown.screenOnMaxW,
            screenOffMinPowerW = breakdown.screenOffMinW,
            screenOffAvgPowerW = breakdown.screenOffAvgW,
            screenOffMaxPowerW = breakdown.screenOffMaxW,
            totalEnergyJ = breakdown.activeEnergyJ,
            avgTempC = breakdown.avgTempC,
            sampleCount = samples.size,
            isFinalized = true
        )

        val split = BatteryMathEngine.computeSessionScreenSplit(sess, designCapacityMah = 5000.0)
        assertEquals(350.0, split.overallRateMahPerHr!!, 1.0)
        assertEquals(8.0, split.overallRatePctPerHr!!, 0.1)
        assertEquals(600.0, split.screenOnRateMahPerHr!!, 25.0)
        assertEquals(100.0, split.screenOffRateMahPerHr!!, 25.0)
        assertEquals(12.0, split.screenOnRatePctPerHr!!, 0.6)
        assertEquals(2.0, split.screenOffRatePctPerHr!!, 0.6)
    }

    @Test
    fun testAggregateChargeDischargeSummary() {
        val base = 1_700_000_000_000L
        val dcg = com.example.data.db.BatterySessionEntity(
            id = 1L,
            sessionType = SessionTypes.DISCHARGING,
            startTime = base,
            endTime = base + 3_600_000L,
            localDate = "2026-12-15",
            initialPct = 90,
            finalPct = 78,
            initialChargeMah = null,
            finalChargeMah = null,
            deltaMah = 600.0,
            durationMs = 3_600_000L,
            activeDurationMs = 3_600_000L,
            screenOnMs = 1_800_000L,  // 0.5 h -> 500 mAh -> 1000 mAh/h
            screenOffMs = 1_800_000L, // 0.5 h -> 100 mAh -> 200 mAh/h
            screenOnMah = 500.0,
            screenOffMah = 100.0,
            screenOnEnergyJ = 3600.0,
            screenOffEnergyJ = 720.0,
            powerSource = "BATTERY",
            avgCurrentMa = 600.0,
            avgPowerW = 1.2,
            minPowerW = 0.4,
            maxPowerW = 2.0,
            screenOnMinPowerW = 2.0,
            screenOnAvgPowerW = 2.0,
            screenOnMaxPowerW = 2.0,
            screenOffMinPowerW = 0.4,
            screenOffAvgPowerW = 0.4,
            screenOffMaxPowerW = 0.4,
            totalEnergyJ = 4320.0,
            avgTempC = 30.0,
            sampleCount = 60,
            isFinalized = true
        )
        val chg = com.example.data.db.BatterySessionEntity(
            id = 2L,
            sessionType = SessionTypes.CHARGING,
            startTime = base + 4_000_000L,
            endTime = base + 7_600_000L,
            localDate = "2026-12-15",
            initialPct = 20,
            finalPct = 80,
            initialChargeMah = null,
            finalChargeMah = null,
            deltaMah = 3000.0,
            durationMs = 3_600_000L,
            activeDurationMs = 3_600_000L,
            screenOnMs = 1_800_000L,  // 0.5 h -> 1200 mAh -> 2400 mAh/h
            screenOffMs = 1_800_000L, // 0.5 h -> 1800 mAh -> 3600 mAh/h
            screenOnMah = 1200.0,
            screenOffMah = 1800.0,
            screenOnEnergyJ = 9000.0,
            screenOffEnergyJ = 14400.0,
            powerSource = "AC",
            avgCurrentMa = 3000.0,
            avgPowerW = 6.5,
            minPowerW = 5.0,
            maxPowerW = 8.0,
            screenOnMinPowerW = 5.0,
            screenOnAvgPowerW = 5.0,
            screenOnMaxPowerW = 5.0,
            screenOffMinPowerW = 8.0,
            screenOffAvgPowerW = 8.0,
            screenOffMaxPowerW = 8.0,
            totalEnergyJ = 23400.0,
            avgTempC = 35.0,
            sampleCount = 60,
            isFinalized = true
        )

        val summary = BatteryMathEngine.computeAggregateChargeDischargeSummary(
            sessions = listOf(dcg, chg),
            designCapacityMah = 5000.0
        )
        assertEquals(1, summary.dischargingSessionCount)
        assertEquals(1000.0, summary.dischargingScreenOnRateMahPerHr!!, 0.5)
        assertEquals(20.0, summary.dischargingScreenOnRatePctPerHr!!, 0.1)
        assertEquals(200.0, summary.dischargingScreenOffRateMahPerHr!!, 0.5)
        assertEquals(4.0, summary.dischargingScreenOffRatePctPerHr!!, 0.1)

        assertEquals(1, summary.chargingSessionCount)
        assertEquals(2400.0, summary.chargingScreenOnRateMahPerHr!!, 0.5)
        assertEquals(48.0, summary.chargingScreenOnRatePctPerHr!!, 0.1)
        assertEquals(3600.0, summary.chargingScreenOffRateMahPerHr!!, 0.5)
        assertEquals(72.0, summary.chargingScreenOffRatePctPerHr!!, 0.1)
    }

    @Test
    fun testAppBatteryUseRatePctPerHr() {
        // 250 mAh over 30 min = 500 mA; on 5000 mAh battery -> 10.0 %/h
        val rate = BatteryMathEngine.computeAppBatteryRatePctPerHr(
            attributedMah = 250.0,
            onBatteryForegroundMs = 1_800_000L,
            effectiveCapacityMah = 5000.0
        )
        assertNotNull(rate)
        assertEquals(10.0, rate!!, 0.01)

        // Sub-second or zero usage returns null safely
        assertNull(BatteryMathEngine.computeAppBatteryRatePctPerHr(10.0, 500L, 5000.0))
        assertNull(BatteryMathEngine.computeAppBatteryRatePctPerHr(null, 60_000L, 5000.0))
        assertNull(BatteryMathEngine.computeAppBatteryRatePctPerHr(10.0, 60_000L, 0.0))
    }

    @Test
    fun testChargingDegradationPrediction() {
        val dayMs = 86_400_000L
        val t0 = 1_700_000_000_000L
        val design = 5000.0

        // Sparse (< 3 charging records) -> INSUFFICIENT_DATA, no fabricated horizons
        val sparse = BatteryMathEngine.computeChargingDegradationPrediction(
            records = listOf(
                com.example.data.db.BatteryHealthRecordEntity(
                    id = 1L, sessionId = 1L, sessionType = SessionTypes.CHARGING,
                    timestamp = t0, deltaMah = 1500.0, deltaPct = 30,
                    estimatedCapacityMah = 4800.0, quality = MeasurementQuality.MEASURED
                ),
                com.example.data.db.BatteryHealthRecordEntity(
                    id = 2L, sessionId = 2L, sessionType = SessionTypes.CHARGING,
                    timestamp = t0 + 5 * dayMs, deltaMah = 1500.0, deltaPct = 30,
                    estimatedCapacityMah = 4750.0, quality = MeasurementQuality.MEASURED
                )
            ),
            designCapacityMah = design,
            nowMs = t0 + 5 * dayMs
        )
        assertEquals(com.example.domain.DegradationPredictionStatus.INSUFFICIENT_DATA, sparse.status)
        assertTrue(sparse.horizons.isEmpty())

        // Linear decline: 5000 mAh at day 0 losing 2 mAh/day -> 4900 mAh at day 50;
        // also include a DISCHARGING record and an outlier CHARGING record that must be ignored/trimmed.
        val steadyRecords = listOf(
            com.example.data.db.BatteryHealthRecordEntity(
                id = 10L, sessionId = 10L, sessionType = SessionTypes.CHARGING,
                timestamp = t0, deltaMah = 1500.0, deltaPct = 30,
                estimatedCapacityMah = 5000.0, quality = MeasurementQuality.MEASURED
            ),
            com.example.data.db.BatteryHealthRecordEntity(
                id = 11L, sessionId = 11L, sessionType = SessionTypes.CHARGING,
                timestamp = t0 + 15 * dayMs, deltaMah = 1500.0, deltaPct = 30,
                estimatedCapacityMah = 4970.0, quality = MeasurementQuality.MEASURED
            ),
            com.example.data.db.BatteryHealthRecordEntity(
                id = 12L, sessionId = 12L, sessionType = SessionTypes.CHARGING,
                timestamp = t0 + 30 * dayMs, deltaMah = 1500.0, deltaPct = 30,
                estimatedCapacityMah = 4940.0, quality = MeasurementQuality.MEASURED
            ),
            com.example.data.db.BatteryHealthRecordEntity(
                id = 13L, sessionId = 13L, sessionType = SessionTypes.CHARGING,
                timestamp = t0 + 40 * dayMs, deltaMah = 1500.0, deltaPct = 30,
                estimatedCapacityMah = 4920.0, quality = MeasurementQuality.MEASURED
            ),
            com.example.data.db.BatteryHealthRecordEntity(
                id = 14L, sessionId = 14L, sessionType = SessionTypes.CHARGING,
                timestamp = t0 + 50 * dayMs, deltaMah = 1500.0, deltaPct = 30,
                estimatedCapacityMah = 4900.0, quality = MeasurementQuality.MEASURED
            ),
            // Extreme IQR outlier in charging
            com.example.data.db.BatteryHealthRecordEntity(
                id = 15L, sessionId = 15L, sessionType = SessionTypes.CHARGING,
                timestamp = t0 + 25 * dayMs, deltaMah = 1500.0, deltaPct = 30,
                estimatedCapacityMah = 9000.0, quality = MeasurementQuality.MEASURED
            ),
            // Discharging record must NOT affect charging-based prediction
            com.example.data.db.BatteryHealthRecordEntity(
                id = 16L, sessionId = 16L, sessionType = SessionTypes.DISCHARGING,
                timestamp = t0 + 50 * dayMs, deltaMah = 1000.0, deltaPct = 30,
                estimatedCapacityMah = 3200.0, quality = MeasurementQuality.MEASURED
            )
        )
        val pred = BatteryMathEngine.computeChargingDegradationPrediction(
            records = steadyRecords,
            designCapacityMah = design,
            nowMs = t0 + 50 * dayMs
        )
        assertEquals(com.example.domain.DegradationPredictionStatus.RELIABLE_TREND, pred.status)
        assertEquals(5, pred.sampleCount)
        assertEquals(1, pred.rejectedOutlierCount)
        assertEquals(4900.0, pred.currentModeledCapacityMah!!, 1.0)
        assertEquals(98.0, pred.currentModeledHealthPct!!, 0.1)
        assertEquals(4, pred.horizons.size)
        // At -2 mAh/day, 80% (4000 mAh) is 900 mAh away -> 450 days
        assertEquals(450.0, pred.daysTo80PctHealth!!, 2.0)
        // +1 Yr (365.25d): 4900 - 2 * 365.25 = 4169.5 mAh (83.39%)
        val oneYr = pred.horizons.first { it.label == "+1 Yr" }
        assertEquals(4169.5, oneYr.predictedCapacityMah, 3.0)
        assertEquals(83.39, oneYr.predictedHealthPct, 0.1)

        // Flat / slightly positive sensor variance -> STABLE_NO_WEAR (never predicts capacity growth)
        val flatRecords = listOf(0, 10, 20).mapIndexed { i, d ->
            com.example.data.db.BatteryHealthRecordEntity(
                id = 30L + i, sessionId = 30L + i, sessionType = SessionTypes.CHARGING,
                timestamp = t0 + d * dayMs, deltaMah = 1500.0, deltaPct = 30,
                estimatedCapacityMah = 4800.0 + i * 5.0, quality = MeasurementQuality.MEASURED
            )
        }
        val flat = BatteryMathEngine.computeChargingDegradationPrediction(
            records = flatRecords,
            designCapacityMah = design,
            nowMs = t0 + 20 * dayMs
        )
        assertEquals(com.example.domain.DegradationPredictionStatus.STABLE_NO_WEAR, flat.status)
        assertEquals(0.0, flat.wearRatePctPerYear!!, 0.001)
        assertNull(flat.daysTo80PctHealth)
        assertEquals(flat.currentModeledHealthPct!!, flat.horizons.last().predictedHealthPct, 0.01)
    }

    @Test
    fun testUsageTabAndAppDetailInsights_top10LongestDaysAndFiltering() {
        // 12 apps across multiple days + 1 system app with very high duration
        val records = mutableListOf<com.example.data.db.AppDailyRecordRow>()
        for (i in 1..12) {
            // Day 1 shorter than Day 2 for app i
            records += com.example.data.db.AppDailyRecordRow(
                packageName = "com.test.app$i",
                appName = "Test App $i",
                isSystemApp = false,
                localDate = "2026-12-01",
                totalForegroundMs = i * 300_000L, // smaller
                onBatteryForegroundMs = i * 250_000L,
                chargingForegroundMs = i * 50_000L,
                sessionCount = 4,
                launchCount = 4,
                attributedMah = i * 15.0,
                attributedEnergyJ = i * 200.0,
                wifiRxBytes = i * 1_000_000L,
                wifiTxBytes = i * 200_000L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            )
            records += com.example.data.db.AppDailyRecordRow(
                packageName = "com.test.app$i",
                appName = "Test App $i",
                isSystemApp = false,
                localDate = "2026-12-05",
                totalForegroundMs = i * 600_000L, // peak single day: app12 = 120m, ..., app3 = 30m
                onBatteryForegroundMs = i * 500_000L,
                chargingForegroundMs = i * 100_000L,
                sessionCount = 8,
                launchCount = 8,
                attributedMah = i * 35.0,
                attributedEnergyJ = i * 480.0,
                wifiRxBytes = i * 2_000_000L,
                wifiTxBytes = i * 500_000L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            )
        }
        // System app with huge duration (3 hours)
        records += com.example.data.db.AppDailyRecordRow(
            packageName = "com.android.sys",
            appName = "System Core",
            isSystemApp = true,
            localDate = "2026-12-05",
            totalForegroundMs = 10_800_000L,
            onBatteryForegroundMs = 10_800_000L,
            chargingForegroundMs = 0L,
            sessionCount = 20,
            launchCount = 20,
            attributedMah = 400.0,
            attributedEnergyJ = 5500.0,
            wifiRxBytes = null,
            wifiTxBytes = null,
            mobileRxBytes = null,
            mobileTxBytes = null
        )

        val sotByDate = mapOf(
            "2026-12-01" to 18_000_000L,
            "2026-12-05" to 28_800_000L // 8h SOT
        )

        val userOnlyBundle = com.example.domain.InsightsEngine.computeUsageTabInsights(
            allAppDailyRecords = records,
            dailyScreenOnByDate = sotByDate,
            effectiveCapacityMah = 5000.0,
            includeSystemApps = false,
            todayDate = "2026-12-15"
        )
        assertEquals(10, userOnlyBundle.top10LongestDayApps.size)
        assertEquals("com.test.app12", userOnlyBundle.top10LongestDayApps[0].packageName)
        assertEquals("2026-12-05", userOnlyBundle.top10LongestDayApps[0].localDate)
        assertEquals(7_200_000L, userOnlyBundle.top10LongestDayApps[0].foregroundMs)
        assertEquals(25.0, userOnlyBundle.top10LongestDayApps[0].pctOfDayScreenOn!!, 0.01) // 2h / 8h = 25%
        assertEquals("com.test.app3", userOnlyBundle.top10LongestDayApps[9].packageName)
        assertTrue(userOnlyBundle.facts.isNotEmpty())
        assertTrue(userOnlyBundle.topDrainRateApps.isNotEmpty())

        val withSysBundle = com.example.domain.InsightsEngine.computeUsageTabInsights(
            allAppDailyRecords = records,
            dailyScreenOnByDate = sotByDate,
            effectiveCapacityMah = 5000.0,
            includeSystemApps = true,
            todayDate = "2026-12-15"
        )
        assertEquals("com.android.sys", withSysBundle.top10LongestDayApps[0].packageName)

        // App-focused detailed insights across 13 distinct days -> must return Top 10 longest days sorted desc
        val appHistory = (1..13).map { d ->
            val dateStr = "2026-12-${"%02d".format(d)}"
            com.example.data.db.HourlyAppAggregateEntity(
                packageName = "com.example.video",
                hourStartEpoch = d * 86_400_000L,
                localDate = dateStr,
                year = 2026,
                month = 12,
                dayOfMonth = d,
                hourOfDay = if (d == 13) 21 else 20,
                totalForegroundMs = d * 600_000L, // day 13 = 130m, day 4 = 40m
                onBatteryForegroundMs = d * 500_000L,
                chargingForegroundMs = d * 100_000L,
                sessionCount = 5,
                launchCount = 5,
                attributedMah = d * 40.0,
                attributedEnergyJ = d * 560.0,
                wifiRxBytes = d * 10_000_000L,
                wifiTxBytes = d * 1_000_000L,
                mobileRxBytes = 0L,
                mobileTxBytes = 0L
            )
        }
        val appDetail = com.example.domain.InsightsEngine.computeAppDetailedInsights(
            packageName = "com.example.video",
            appLabel = "Video Player",
            hourlyHistory = appHistory,
            dailyScreenOnByDate = mapOf("2026-12-13" to 15_600_000L), // 260m -> 130m = 50%
            effectiveCapacityMah = 5000.0,
            todayDate = "2026-12-15",
            currentLocalHour = 10
        )
        assertEquals(13, appDetail.activeDaysCount)
        assertEquals(10, appDetail.top10LongestDays.size)
        assertEquals("2026-12-13", appDetail.top10LongestDays[0].localDate)
        assertEquals(7_800_000L, appDetail.top10LongestDays[0].foregroundMs)
        assertEquals(50.0, appDetail.top10LongestDays[0].pctOfDeviceDaySot!!, 0.01)
        assertEquals("2026-12-04", appDetail.top10LongestDays[9].localDate)
        assertEquals(20, appDetail.peakHour)
        assertNotNull(appDetail.drainRatePctPerHr)
        assertTrue(appDetail.facts.isNotEmpty())

        // Empty history safety
        val emptyApp = com.example.domain.InsightsEngine.computeAppDetailedInsights(
            packageName = "com.example.empty",
            appLabel = "Empty",
            hourlyHistory = emptyList(),
            dailyScreenOnByDate = emptyMap(),
            effectiveCapacityMah = 5000.0,
            todayDate = "2026-12-15",
            currentLocalHour = 10
        )
        assertEquals(0, emptyApp.activeDaysCount)
        assertTrue(emptyApp.top10LongestDays.isEmpty())
    }

    @Test
    fun deduplicateForegroundSessions_removesExactDuplicatesAndTrimsOverlaps() {
        val t0 = 1_765_836_000_000L // arbitrary epoch
        val duplicateA = com.example.data.db.RawForegroundSessionEntity(
            id = 1L,
            packageName = "com.openai.chatgpt",
            startTime = t0,
            endTime = t0 + 1_200_000L, // 20 min
            localDate = "2026-12-15",
            hourStartEpoch = t0,
            onBatteryDurationMs = 1_200_000L,
            chargingDurationMs = 0L,
            attributedMah = 200.0,
            attributedEnergyJ = 2808.0,
            sampleCount = 120,
            isAggregated = true
        )
        // Exact duplicate inserted by race/cancellation
        val duplicateB = duplicateA.copy(id = 2L)
        // Completely contained inside duplicateA
        val contained = duplicateA.copy(
            id = 3L,
            startTime = t0 + 120_000L,
            endTime = t0 + 600_000L,
            onBatteryDurationMs = 480_000L,
            attributedMah = 80.0,
            attributedEnergyJ = 1123.2
        )
        // Partially overlapping: starts 5 min before duplicateA ends, extends 15 min past (total 20m -> 15m kept = 75%)
        val partialOverlap = com.example.data.db.RawForegroundSessionEntity(
            id = 4L,
            packageName = "com.openai.chatgpt",
            startTime = t0 + 900_000L,
            endTime = t0 + 2_100_000L,
            localDate = "2026-12-15",
            hourStartEpoch = t0,
            onBatteryDurationMs = 1_200_000L,
            chargingDurationMs = 0L,
            attributedMah = 200.0,
            attributedEnergyJ = 2800.0,
            sampleCount = 120,
            isAggregated = true
        )
        // Invalid zero-duration row
        val zeroDur = duplicateA.copy(id = 5L, endTime = t0)

        val cleaned = com.example.domain.AggregationAndCleanupEngine.deduplicateForegroundSessions(
            listOf(partialOverlap, duplicateB, zeroDur, duplicateA, contained)
        )
        assertEquals(2, cleaned.size)
        // First interval: [t0, t0 + 20m]
        assertEquals(t0, cleaned[0].startTime)
        assertEquals(t0 + 1_200_000L, cleaned[0].endTime)
        assertEquals(200.0, cleaned[0].attributedMah!!, 0.01)

        // Second interval trimmed to [t0 + 20m, t0 + 35m] (75% of original 20m)
        assertEquals(t0 + 1_200_000L, cleaned[1].startTime)
        assertEquals(t0 + 2_100_000L, cleaned[1].endTime)
        assertEquals(900_000L, cleaned[1].onBatteryDurationMs)
        assertEquals(150.0, cleaned[1].attributedMah!!, 0.01)
        assertEquals(2100.0, cleaned[1].attributedEnergyJ!!, 0.01)

        // Total duration strictly equals 35 minutes (no overlap, never > 60m)
        val totalMs = cleaned.sumOf { it.endTime - it.startTime }
        assertEquals(2_100_000L, totalMs)
    }

    @Test
    fun sanitizeMahAgainstEnergy_repairsDoubleCountedMahAndPreservesValidReadings() {
        // Reproduces screenshot anomaly: 2333.2 mAh with 16,360 J (4.54 Wh) -> implied 1.948 V (< 2.8 V)
        val repaired = com.example.domain.AggregationAndCleanupEngine.sanitizeMahAgainstEnergy(
            mah = 2333.2,
            energyJ = 16_360.0
        )
        assertNotNull(repaired)
        // Expected: 16360 / (3.85 * 3.6) = 1180.375 mAh
        assertEquals(1180.38, repaired!!, 0.1)

        // Physically valid Li-ion reading: 400 mAh at 3.9 V = 5616 J -> left untouched
        val valid = com.example.domain.AggregationAndCleanupEngine.sanitizeMahAgainstEnergy(
            mah = 400.0,
            energyJ = 5616.0
        )
        assertEquals(400.0, valid!!, 0.001)

        // Null / negative / NaN handling
        assertNull(com.example.domain.AggregationAndCleanupEngine.sanitizeMahAgainstEnergy(null, 5000.0))
        assertEquals(0.0, com.example.domain.AggregationAndCleanupEngine.sanitizeMahAgainstEnergy(-10.0, 5000.0)!!, 0.001)
        assertEquals(0.0, com.example.domain.AggregationAndCleanupEngine.sanitizeMahAgainstEnergy(Double.NaN, 5000.0)!!, 0.001)
    }
}


