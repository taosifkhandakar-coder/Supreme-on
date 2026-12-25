package com.example

import com.example.data.db.DailyAggregateEntity
import com.example.data.db.MeasuredCoverageHourEntity
import com.example.data.db.MeasurementQuality
import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.domain.AuthoritativeDayStatus
import com.example.domain.LiveTodayOverlay
import com.example.domain.MonitoringMode
import com.example.domain.ProvenanceDuration
import com.example.domain.RecoveryComputationInput
import com.example.domain.RecoveryComputationOutput
import com.example.domain.ScreenTimeDisplayMode
import com.example.domain.ScreenTimeRecoveryCalculator
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeIntervalUtils
import com.example.domain.TimeSpan
import com.example.domain.WeeklyAnalyticsEngine
import com.example.monitoring.RawUsageEventRecord
import com.example.monitoring.UsageEventTimelineParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ScreenTimeRecoveryAndProvenanceTest {

    @Test
    fun timeIntervalUtils_mergeSubtractIntersectAndCompactCodec() {
        val merged = TimeIntervalUtils.mergeSpans(
            listOf(TimeSpan(100, 300), TimeSpan(250, 500), TimeSpan(600, 700), TimeSpan(800, 800))
        )
        assertEquals(listOf(TimeSpan(100, 500), TimeSpan(600, 700)), merged)

        val gaps = TimeIntervalUtils.subtractSpans(
            TimeSpan(0, 1000),
            listOf(TimeSpan(100, 400), TimeSpan(600, 900))
        )
        assertEquals(listOf(TimeSpan(0, 100), TimeSpan(400, 600), TimeSpan(900, 1000)), gaps)

        val inter = TimeIntervalUtils.intersectSpans(
            listOf(TimeSpan(100, 500), TimeSpan(700, 900)),
            listOf(TimeSpan(300, 800))
        )
        assertEquals(listOf(TimeSpan(300, 500), TimeSpan(700, 800)), inter)

        val hourStart = 1_700_000_000_000L
        val encoded = TimeIntervalUtils.encodeRelativeOffsets(
            hourStartEpoch = hourStart,
            spans = listOf(
                TimeSpan(hourStart - 5_000L, hourStart + 60_000L),
                TimeSpan(hourStart + 30_000L, hourStart + 120_000L),
                TimeSpan(hourStart + 3_500_000L, hourStart + 4_000_000L)
            )
        )
        val decoded = TimeIntervalUtils.decodeRelativeOffsets(hourStart, encoded)
        assertEquals(
            listOf(
                TimeSpan(hourStart, hourStart + 120_000L),
                TimeSpan(hourStart + 3_500_000L, hourStart + 3_600_000L)
            ),
            decoded
        )

        val mergedEncoded = TimeIntervalUtils.mergeEncodedHourOffsets(
            hourStart,
            encoded,
            listOf(TimeSpan(hourStart + 110_000L, hourStart + 200_000L))
        )
        assertEquals(
            listOf(
                TimeSpan(hourStart, hourStart + 200_000L),
                TimeSpan(hourStart + 3_500_000L, hourStart + 3_600_000L)
            ),
            TimeIntervalUtils.decodeRelativeOffsets(hourStart, mergedEncoded)
        )
    }

    @Test
    fun parser_apiGuards_ignoreScreenShutdownStartupEventsBelowMinApi() {
        val base = 1_700_000_000_000L
        val events = listOf(
            RawUsageEventRecord(base + 1_000, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
            RawUsageEventRecord(base + 2_000, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.a", "Main"),
            RawUsageEventRecord(base + 10_000, UsageEventTimelineParser.EVENT_DEVICE_SHUTDOWN, "android"),
            RawUsageEventRecord(base + 20_000, UsageEventTimelineParser.EVENT_DEVICE_STARTUP, "android"),
            RawUsageEventRecord(base + 30_000, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.a", "Main"),
            RawUsageEventRecord(base + 40_000, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android")
        )

        // API 25: no shutdown (26), no startup (27), no screen events (28)
        val parsed25 = UsageEventTimelineParser.parse(events, base, base + 60_000, sdkInt = 25)
        assertFalse(parsed25.sawDeviceScreenEvents)
        assertTrue(parsed25.deviceScreenOnIntervals.isEmpty())
        assertEquals(1, parsed25.appIntervals.size)
        assertEquals(28_000L, parsed25.appIntervals[0].endTime - parsed25.appIntervals[0].startTime)

        // API 28: shutdown closes app & screen-on, startup does NOT bridge
        val parsed28 = UsageEventTimelineParser.parse(events, base, base + 60_000, sdkInt = 28)
        assertTrue(parsed28.sawDeviceScreenEvents)
        assertEquals(listOf(TimeSpan(base + 1_000, base + 10_000)), parsed28.deviceScreenOnIntervals)
        assertEquals(1, parsed28.appIntervals.size)
        assertEquals(base + 2_000, parsed28.appIntervals[0].startTime)
        assertEquals(base + 10_000, parsed28.appIntervals[0].endTime)
    }

    @Test
    fun parser_multiResumeOrphanCloseSub500msAndOpenAtEnd() {
        val base = 1_700_000_000_000L
        val events = listOf(
            // Orphan close at start -> ignored
            RawUsageEventRecord(base + 500, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.orphan", "A"),
            // Sub-100ms blip (50ms) -> dropped
            RawUsageEventRecord(base + 800, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.flap", "A"),
            RawUsageEventRecord(base + 850, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.flap", "A"),
            // 300ms quick switch -> recovered under 100ms threshold
            RawUsageEventRecord(base + 1_000, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.blip", "A"),
            RawUsageEventRecord(base + 1_300, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.blip", "A"),
            // Ignored package (keyboard/systemui) -> ignored
            RawUsageEventRecord(base + 2_000, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.android.systemui", "Shade"),
            // Multi-resume split-screen stack
            RawUsageEventRecord(base + 5_000, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.left", "L"),
            RawUsageEventRecord(base + 8_000, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.right", "R"),
            RawUsageEventRecord(base + 12_000, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.right", "R"),
            // Left stays open until end (confirmed open only when passed explicitly)
            RawUsageEventRecord(base + 14_000, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.left", "L"),
            // Open session at end
            RawUsageEventRecord(base + 20_000, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.open", "M")
        )

        val unconfirmed = UsageEventTimelineParser.parse(
            events = events,
            windowStartMs = base,
            windowEndMs = base + 30_000,
            sdkInt = 34,
            confirmedOpenPackageAtEnd = null,
            shouldIgnoreAppEvent = { pkg, _ -> pkg == "com.android.systemui" }
        )
        assertEquals(4, unconfirmed.appIntervals.size)
        assertEquals("com.blip", unconfirmed.appIntervals[0].packageName)
        assertEquals("com.app.left", unconfirmed.appIntervals[1].packageName)
        assertEquals("com.app.right", unconfirmed.appIntervals[2].packageName)
        assertEquals("com.app.left", unconfirmed.appIntervals[3].packageName)

        val confirmed = UsageEventTimelineParser.parse(
            events = events,
            windowStartMs = base,
            windowEndMs = base + 30_000,
            sdkInt = 34,
            confirmedOpenPackageAtEnd = "com.app.open",
            isScreenOnAtEnd = true,
            shouldIgnoreAppEvent = { pkg, _ -> pkg == "com.android.systemui" }
        )
        assertEquals(5, confirmed.appIntervals.size)
        assertEquals("com.app.open", confirmed.appIntervals.last().packageName)
        assertEquals(10_000L, confirmed.appIntervals.last().endTime - confirmed.appIntervals.last().startTime)
    }

    @Test
    fun calculator_gapOnly_launcherLedgerBlocksInvention_andCapsAt60MinutesPerHour() {
        val tz = TimeZone.getDefault()
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 18, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val h10 = cal.timeInMillis
        val h11 = h10 + 3_600_000L

        // In hour 10: measured device screen-on covers 00:00..20:00 and measured app ledger covers 00:00..15:00.
        // Timeline reports app.x foreground 00:00..40:00 and device screen-on 00:00..40:00.
        // Expected recovered device screen-on = 20:00..40:00 (20m).
        // Expected recovered app.x = independent of already-measured device screen-on => 15:00..40:00 (25m),
        // keeping combined 15m measured + 25m recovered == 40m OS screen-on ceiling.
        val ledger10 = MeasuredCoverageHourEntity(
            hourStartEpoch = h10,
            localDate = TimeAndFormatUtils.formatLocalDate(h10, tz),
            measuredScreenIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(
                h10, listOf(TimeSpan(h10, h10 + 20 * 60_000L))
            ),
            measuredAppIntervalsCompact = TimeIntervalUtils.encodeRelativeOffsets(
                h10, listOf(TimeSpan(h10, h10 + 15 * 60_000L))
            ),
            measuredScreenOnMs = 20 * 60_000L,
            measuredAppMs = 15 * 60_000L,
            hasMeasuredDeviceCoverage = true,
            hasMeasuredAppCoverage = true,
            updatedAtMs = h10
        )

        // In hour 11: 50m already measured for app -> recovered 30m must be capped to 10m so total <= 60m.
        val input = RecoveryComputationInput(
            timeline = UsageEventTimelineParser.parse(
                events = listOf(
                    RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                    RawUsageEventRecord(h10, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.x", "M"),
                    RawUsageEventRecord(h10 + 40 * 60_000L, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.x", "M"),
                    RawUsageEventRecord(h10 + 40 * 60_000L, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android"),
                    RawUsageEventRecord(h11, UsageEventTimelineParser.EVENT_SCREEN_INTERACTIVE, "android"),
                    RawUsageEventRecord(h11, UsageEventTimelineParser.EVENT_MOVE_TO_FOREGROUND, "com.app.y", "M"),
                    RawUsageEventRecord(h11 + 30 * 60_000L, UsageEventTimelineParser.EVENT_MOVE_TO_BACKGROUND, "com.app.y", "M"),
                    RawUsageEventRecord(h11 + 30 * 60_000L, UsageEventTimelineParser.EVENT_SCREEN_NON_INTERACTIVE, "android")
                ),
                windowStartMs = h10,
                windowEndMs = h11 + 3_600_000L,
                sdkInt = 34
            ),
            measuredAppHours = mapOf(h10 to 15 * 60_000L, h11 to 50 * 60_000L),
            measuredDeviceScreenOnHours = mapOf(h10 to 20 * 60_000L, h11 to 50 * 60_000L),
            measuredDeviceScreenOffHours = emptyMap(),
            coverageLedger = mapOf(h10 to ledger10),
            retainedRawAppSpansByHour = emptyMap(),
            retainedRawScreenOnSpansByHour = emptyMap(),
            windowStartMs = h10,
            windowEndMs = h11 + 3_600_000L,
            nowMs = h11 + 3_600_000L
        )

        val out1 = ScreenTimeRecoveryCalculator.compute(input)
        val out2 = ScreenTimeRecoveryCalculator.compute(input) // idempotency check
        assertEquals(out1.totalRecoveredAppMs, out2.totalRecoveredAppMs)
        assertEquals(out1.totalRecoveredDeviceScreenOnMs, out2.totalRecoveredDeviceScreenOnMs)

        val app10 = out1.hourlyAppRows.first { it.hourStartEpoch == h10 && it.packageName == "com.app.x" }
        assertEquals(25 * 60_000L, app10.totalForegroundMs)
        // Under Task 2 invariant I5, hour 11 has 50m measured and only 30m OS evidence -> 0m recovered (never double-counted).
        assertTrue(out1.hourlyAppRows.none { it.hourStartEpoch == h11 && it.packageName == "com.app.y" })
        val dev10 = out1.hourlyDeviceRows.first { it.hourStartEpoch == h10 }
        assertEquals(20 * 60_000L, dev10.screenOnMs)
        val dev11 = out1.hourlyDeviceRows.firstOrNull { it.hourStartEpoch == h11 }
        assertEquals(0L, dev11?.screenOnMs ?: 0L)
        if (dev11 != null) {
            assertEquals(30 * 60_000L, dev11.osScreenOnMs)
        }
    }

    @Test
    fun provenanceAndWeeklyModes_completeMatchesBaseline_fullPromotesMissing_andSurfacesConfirmedZeroConflict() {
        val pd = ProvenanceDuration(measuredMs = 3_600_000L, recoveredMs = 1_200_000L)
        assertEquals(3_600_000L, pd.displayMs(ScreenTimeDisplayMode.COMPLETE))
        assertEquals(4_800_000L, pd.displayMs(ScreenTimeDisplayMode.FULL))
        assertEquals(0f, pd.recoveredFraction(ScreenTimeDisplayMode.COMPLETE), 0.0001f)
        assertEquals(0.25f, pd.recoveredFraction(ScreenTimeDisplayMode.FULL), 0.0001f)

        val missingDate = "2026-12-10"
        val zeroDate = "2026-12-11"
        val today = "2026-12-18"
        val recMap = mapOf(
            missingDate to RecoveredDailyScreenEntity(
                localDate = missingDate,
                year = 2026,
                month = 12,
                dayOfMonth = 10,
                screenOnMs = 5_400_000L,
                screenOffMs = 0L,
                combinedAppForegroundMs = 4_000_000L,
                appsUsedCount = 2,
                totalSessions = 3,
                hasConflictWithConfirmedZero = false,
                updatedAtMs = 1L
            ),
            zeroDate to RecoveredDailyScreenEntity(
                localDate = zeroDate,
                year = 2026,
                month = 12,
                dayOfMonth = 11,
                screenOnMs = 1_800_000L,
                screenOffMs = 0L,
                combinedAppForegroundMs = 1_200_000L,
                appsUsedCount = 1,
                totalSessions = 1,
                hasConflictWithConfirmedZero = true,
                updatedAtMs = 1L
            )
        )
        val dailyMap = mapOf(
            zeroDate to DailyAggregateEntity(
                localDate = zeroDate,
                year = 2026,
                month = 12,
                dayOfMonth = 11,
                screenOnMs = 0L,
                screenOffMs = 3_600_000L,
                combinedAppForegroundMs = 0L,
                appsUsedCount = 0,
                totalSessions = 0,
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
        )

        // Complete mode ignores recovered completely
        val missComplete = WeeklyAnalyticsEngine.buildAuthoritativeDayRecord(
            missingDate, today, dailyMap, emptySet(), LiveTodayOverlay(today),
            recoveredDailyMap = recMap, displayMode = ScreenTimeDisplayMode.COMPLETE
        )
        assertEquals(AuthoritativeDayStatus.MISSING, missComplete.status)
        assertNull(missComplete.screenOnMs)

        // Full mode promotes MISSING -> RECOVERED with null energy/mAh
        val missFull = WeeklyAnalyticsEngine.buildAuthoritativeDayRecord(
            missingDate, today, dailyMap, emptySet(), LiveTodayOverlay(today),
            recoveredDailyMap = recMap, displayMode = ScreenTimeDisplayMode.FULL
        )
        assertEquals(AuthoritativeDayStatus.RECOVERED, missFull.status)
        assertEquals(5_400_000L, missFull.screenOnMs)
        assertEquals(5_400_000L, missFull.recoveredScreenOnMs)
        assertNull(missFull.wholeDeviceDischargeMah)
        assertNull(missFull.totalEnergyJ)
        assertTrue(missFull.isEligibleObservation)

        // CONFIRMED_ZERO stays CONFIRMED_ZERO with conflict flag surfaced (never silently overwritten)
        val zeroFull = WeeklyAnalyticsEngine.buildAuthoritativeDayRecord(
            zeroDate, today, dailyMap, setOf(zeroDate), LiveTodayOverlay(today),
            recoveredDailyMap = recMap, displayMode = ScreenTimeDisplayMode.FULL
        )
        assertEquals(AuthoritativeDayStatus.CONFIRMED_ZERO, zeroFull.status)
        assertEquals(0L, zeroFull.screenOnMs)
        assertTrue(zeroFull.hasRecoveredConflict)
    }

    @Test
    fun monitoringMode_fromTransportToggles_matchesIndependentWifiAndMobileRules() {
        assertEquals(MonitoringMode.KEEP_ON, MonitoringMode.fromTransportToggles(wifiEnabled = true, mobileEnabled = true))
        assertEquals(MonitoringMode.WIFI_ONLY, MonitoringMode.fromTransportToggles(wifiEnabled = true, mobileEnabled = false))
        assertEquals(MonitoringMode.MOBILE_ONLY, MonitoringMode.fromTransportToggles(wifiEnabled = false, mobileEnabled = true))
        assertEquals(MonitoringMode.OFF, MonitoringMode.fromTransportToggles(wifiEnabled = false, mobileEnabled = false))
    }

    @Test
    fun mergeWithExistingRecovered_preservesExpiredHistory_andIsIdempotent() {
        val tz = TimeZone.getDefault()
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 10, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val h14 = cal.timeInMillis
        val date = TimeAndFormatUtils.formatLocalDate(h14, tz)

        val existingApp = RecoveredHourlyAppScreenEntity(
            id = 42L,
            packageName = "com.app.reader",
            hourStartEpoch = h14,
            localDate = date,
            year = 2026,
            month = 12,
            dayOfMonth = 10,
            hourOfDay = 14,
            totalForegroundMs = 20 * 60_000L,
            sessionCount = 2,
            measurementQuality = MeasurementQuality.RECOVERED,
            updatedAtMs = h14
        )
        val existingDev = RecoveredHourlyDeviceScreenEntity(
            hourStartEpoch = h14,
            localDate = date,
            year = 2026,
            month = 12,
            dayOfMonth = 10,
            hourOfDay = 14,
            screenOnMs = 25 * 60_000L,
            screenOffMs = 5 * 60_000L,
            quality = MeasurementQuality.RECOVERED,
            updatedAtMs = h14,
            osScreenOnMs = 25 * 60_000L
        )

        // Case 1: Android UsageEvents buffer expired -> fresh scan is completely empty
        val emptyFresh = RecoveryComputationOutput(
            hourlyAppRows = emptyList(),
            hourlyDeviceRows = emptyList(),
            touchedHourStarts = emptySet(),
            touchedDates = emptySet(),
            totalRecoveredAppMs = 0L,
            totalRecoveredDeviceScreenOnMs = 0L
        )
        val preserved = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = emptyFresh,
            existingApps = listOf(existingApp),
            existingDevices = listOf(existingDev),
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h14 + 86_400_000L
        )
        assertTrue(preserved.appIdsToDelete.isEmpty())
        assertTrue(preserved.deviceHoursToDelete.isEmpty())
        assertTrue(preserved.appRowsToUpsert.isEmpty())
        assertTrue(preserved.deviceRowsToUpsert.isEmpty())
        assertEquals(0L, preserved.newlyAddedAppMs)
        assertEquals(0L, preserved.newlyAddedDeviceScreenOnMs)
        assertEquals(20 * 60_000L, preserved.totalStoredAppMs)
        assertEquals(25 * 60_000L, preserved.totalStoredDeviceScreenOnMs)

        // Case 2: Re-running recovery on the exact same gap is idempotent (zero double-counting)
        val sameFresh = RecoveryComputationOutput(
            hourlyAppRows = listOf(existingApp.copy(id = 0L, updatedAtMs = h14 + 3_600_000L)),
            hourlyDeviceRows = listOf(existingDev.copy(updatedAtMs = h14 + 3_600_000L)),
            touchedHourStarts = setOf(h14),
            touchedDates = setOf(date),
            totalRecoveredAppMs = 20 * 60_000L,
            totalRecoveredDeviceScreenOnMs = 25 * 60_000L
        )
        val idempotent = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = sameFresh,
            existingApps = listOf(existingApp),
            existingDevices = listOf(existingDev),
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h14 + 3_600_000L
        )
        assertTrue(idempotent.appRowsToUpsert.isEmpty())
        assertTrue(idempotent.deviceRowsToUpsert.isEmpty())
        assertEquals(0L, idempotent.newlyAddedAppMs)
        assertEquals(0L, idempotent.newlyAddedDeviceScreenOnMs)
        assertEquals(20 * 60_000L, idempotent.totalStoredAppMs)
        assertEquals(25 * 60_000L, idempotent.totalStoredDeviceScreenOnMs)
    }

    @Test
    fun mergeWithExistingRecovered_addsOnlyNewDelta_andShrinksOrDeletesWhenMeasuredArrives() {
        val tz = TimeZone.getDefault()
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.DECEMBER, 18, 15, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val h15 = cal.timeInMillis
        val date = TimeAndFormatUtils.formatLocalDate(h15, tz)

        val existingApp = RecoveredHourlyAppScreenEntity(
            id = 77L,
            packageName = "com.app.video",
            hourStartEpoch = h15,
            localDate = date,
            year = 2026,
            month = 12,
            dayOfMonth = 18,
            hourOfDay = 15,
            totalForegroundMs = 15 * 60_000L,
            sessionCount = 1,
            measurementQuality = MeasurementQuality.RECOVERED,
            updatedAtMs = h15
        )
        val existingDev = RecoveredHourlyDeviceScreenEntity(
            hourStartEpoch = h15,
            localDate = date,
            year = 2026,
            month = 12,
            dayOfMonth = 18,
            hourOfDay = 15,
            screenOnMs = 15 * 60_000L,
            screenOffMs = 0L,
            quality = MeasurementQuality.RECOVERED,
            updatedAtMs = h15,
            osScreenOnMs = 15 * 60_000L
        )

        // Case 1: Newly missing gap expands same hour from 15m -> 35m (delta = +20m, preserves id=77)
        val biggerFresh = RecoveryComputationOutput(
            hourlyAppRows = listOf(existingApp.copy(id = 0L, totalForegroundMs = 35 * 60_000L, sessionCount = 3)),
            hourlyDeviceRows = listOf(existingDev.copy(screenOnMs = 35 * 60_000L, osScreenOnMs = 35 * 60_000L)),
            touchedHourStarts = setOf(h15),
            touchedDates = setOf(date),
            totalRecoveredAppMs = 35 * 60_000L,
            totalRecoveredDeviceScreenOnMs = 35 * 60_000L
        )
        val expanded = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = biggerFresh,
            existingApps = listOf(existingApp),
            existingDevices = listOf(existingDev),
            measuredAppHours = emptyMap(),
            measuredDeviceScreenOnHours = emptyMap(),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h15 + 3_600_000L
        )
        assertEquals(20 * 60_000L, expanded.newlyAddedAppMs)
        assertEquals(20 * 60_000L, expanded.newlyAddedDeviceScreenOnMs)
        assertEquals(35 * 60_000L, expanded.totalStoredAppMs)
        assertEquals(35 * 60_000L, expanded.totalStoredDeviceScreenOnMs)
        assertEquals(77L, expanded.appRowsToUpsert.single().id)
        assertEquals(3, expanded.appRowsToUpsert.single().sessionCount)

        // Case 2a: New measured data later covers 50m WITHOUT interval proof while OS ceiling is only 15m ->
        // conservative duration-only fallback max(50m, 15m) = 50m, so recovered drops to 0 (NEVER adds 50+10=60!).
        val emptyFresh = RecoveryComputationOutput(emptyList(), emptyList(), emptySet(), emptySet(), 0L, 0L)
        val shrunkDurationOnly = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = emptyFresh,
            existingApps = listOf(existingApp),
            existingDevices = listOf(existingDev),
            measuredAppHours = mapOf(h15 to 50 * 60_000L),
            measuredDeviceScreenOnHours = mapOf(h15 to 50 * 60_000L),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h15 + 7_200_000L
        )
        assertEquals(listOf(77L), shrunkDurationOnly.appIdsToDelete)
        assertTrue(shrunkDurationOnly.appRowsToUpsert.isEmpty())
        assertEquals(0L, shrunkDurationOnly.deviceRowsToUpsert.single().screenOnMs)
        assertEquals(15 * 60_000L, shrunkDurationOnly.deviceRowsToUpsert.single().osScreenOnMs)
        assertEquals(0L, shrunkDurationOnly.newlyAddedAppMs)
        assertEquals(0L, shrunkDurationOnly.newlyAddedDeviceScreenOnMs)

        // Case 2b: When interval proof exists (measured [0..50m], recovered [45..60m]), overlap [45..50m] is
        // subtracted and recovered shrinks cleanly from 15m to 10m [50..60m] (total = 60m, zero double-counting).
        val measuredSpan50 = listOf(TimeSpan(h15, h15 + 50 * 60_000L))
        val recSpan15 = listOf(TimeSpan(h15 + 45 * 60_000L, h15 + 60 * 60_000L))
        val shrunkWithSpans = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = emptyFresh,
            existingApps = listOf(existingApp),
            existingDevices = listOf(existingDev),
            measuredAppHours = mapOf(h15 to 50 * 60_000L),
            measuredDeviceScreenOnHours = mapOf(h15 to 50 * 60_000L),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h15 + 7_200_000L,
            existingAppSpans = mapOf((existingApp.packageName to h15) to recSpan15),
            existingScreenOnSpans = mapOf(h15 to recSpan15),
            measuredAppSpansByHour = mapOf(h15 to measuredSpan50),
            measuredScreenOnSpansByHour = mapOf(h15 to measuredSpan50)
        )
        assertEquals(77L, shrunkWithSpans.appRowsToUpsert.single().id)
        assertEquals(10 * 60_000L, shrunkWithSpans.appRowsToUpsert.single().totalForegroundMs)
        assertEquals(10 * 60_000L, shrunkWithSpans.deviceRowsToUpsert.single().screenOnMs)
        assertEquals(0L, shrunkWithSpans.newlyAddedAppMs)
        assertEquals(0L, shrunkWithSpans.newlyAddedDeviceScreenOnMs)

        // Case 3: New measured data covers all 60m -> recovered app row deleted, device screenOnMs drops to 0 (keeps osScreenOnMs)
        val fullyMeasured = ScreenTimeRecoveryCalculator.mergeWithExistingRecovered(
            fresh = emptyFresh,
            existingApps = listOf(existingApp),
            existingDevices = listOf(existingDev),
            measuredAppHours = mapOf(h15 to 60 * 60_000L),
            measuredDeviceScreenOnHours = mapOf(h15 to 60 * 60_000L),
            measuredDeviceScreenOffHours = emptyMap(),
            sawDeviceScreenEvents = true,
            nowMs = h15 + 10_800_000L
        )
        assertEquals(listOf(77L), fullyMeasured.appIdsToDelete)
        assertTrue(fullyMeasured.appRowsToUpsert.isEmpty())
        assertEquals(0L, fullyMeasured.deviceRowsToUpsert.single().screenOnMs)
        assertEquals(15 * 60_000L, fullyMeasured.deviceRowsToUpsert.single().osScreenOnMs)
        assertEquals(0L, fullyMeasured.totalStoredAppMs)
        assertEquals(0L, fullyMeasured.totalStoredDeviceScreenOnMs)
    }
}
